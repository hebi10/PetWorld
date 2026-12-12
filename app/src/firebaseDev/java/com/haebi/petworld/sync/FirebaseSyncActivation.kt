package com.haebi.petworld.sync

import android.content.Context
import com.google.firebase.firestore.Source
import com.haebi.petworld.BuildConfig
import com.haebi.petworld.auth.FirebaseDevAccountSdkSessions
import com.haebi.petworld.auth.FirebaseDevCloudWork
import com.haebi.petworld.auth.FirebaseDevSdkBinding
import com.haebi.petworld.auth.awaitTrackedFirebaseTask
import com.haebi.petworld.auth.target
import com.haebi.petworld.data.account.AccountDeletionJournal
import com.haebi.petworld.data.account.LocalAccountScope
import com.haebi.petworld.data.backup.PetWorldRecoveryJournal
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.sync.SyncWorkLease
import com.haebi.petworld.data.sync.VerifiedSyncSession
import com.haebi.petworld.data.sync.verifiedBaseline
import com.haebi.petworld.data.sync.verifiedDeployment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun deploymentReady(
    context: Context,
    account: LocalAccountScope.SignedIn,
    binding: FirebaseDevSdkBinding,
    permitted: () -> Boolean,
): Boolean {
    val target = binding.app.target(context) ?: return false
    if (binding.app.options.storageBucket != target.bucket) return false
    val snapshot = awaitTrackedFirebaseTask(account, permitted = permitted) {
        binding.firestore.document("serviceStatus/androidSync").get(Source.SERVER)
    }
    return permitted() && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites() &&
        verifiedDeployment(target, BuildConfig.FIREBASE_RULES_DIGEST, snapshot.data)
}

/** The only durable value is the user's choice. Authentication, baseline and QA are always rechecked. */
internal object FirebaseSyncActivation {
    private const val CONSENT = "approved_account_v1"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activating = Mutex()
    private val lock = Any()
    private var generation = 0L
    private var observer: Job? = null
    private var resumeJob: Job? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("petworld_cloud_sync", Context.MODE_PRIVATE)

    fun requested(context: Context, account: LocalAccountScope.SignedIn): Boolean =
        prefs(context).getString(CONSENT, null) == account.key

    fun stop(context: Context): Boolean = synchronized(lock) {
        generation++
        resumeJob?.cancel()
        observer?.cancel()
        FirebaseDevSyncWork.revoke(context)
        prefs(context).edit().remove(CONSENT).commit()
    }

    fun onAccountChanged(context: Context, resolved: LocalAccountScope) {
        val key = (resolved as? LocalAccountScope.SignedIn)?.key
        val previous = prefs(context).getString(CONSENT, null)
        if (previous != null && previous != key) stop(context)
        FirebaseDevSyncWork.revokeUnlessAccount(context, resolved)
    }

    fun foreground(context: Context, account: LocalAccountScope.SignedIn) {
        if (!requested(context, account)) return
        val app = context.applicationContext
        synchronized(lock) {
            if (resumeJob?.isActive == true) return
            resumeJob = scope.launch {
                for (wait in listOf(0L, 5_000L, 30_000L, 120_000L)) {
                    delay(wait)
                    if (!requested(app, account) || FirebaseDevSyncWork.account(app) != account) return@launch
                    val current = FirebaseDevSyncWork.gate.activeLease.value
                    if (current != null && FirebaseDevSyncWork.allowed(app, current, account)) {
                        runCatching { FirebaseDevSyncWork.enqueue(app, current) }
                        return@launch
                    }
                    if (activate(app, account, userConfirmed = false)) return@launch
                }
            }
        }
    }

    suspend fun activate(
        context: Context,
        account: LocalAccountScope.SignedIn,
        userConfirmed: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        val epoch = synchronized(lock) { generation }
        try {
            activating.withLock {
                withTimeoutOrNull(35_000) {
                    val binding = FirebaseDevAccountSdkSessions.binding(context)
                    val target = binding.app.target(context) ?: return@withTimeoutOrNull false
                    val uid = binding.currentUid(account) ?: return@withTimeoutOrNull false
                    val user = binding.auth.currentUser ?: return@withTimeoutOrNull false
                    val journal = AccountDeletionJournal(context)
                    val recovery = PetWorldRecoveryJournal(context)
                    fun permitted() = synchronized(lock) { generation == epoch } &&
                        (userConfirmed || requested(context, account)) &&
                        user.uid == uid && binding.currentUid(account) == uid &&
                        FirebaseDevSyncWork.account(context) == account &&
                        FirebaseDevCloudWork.tracker.snapshot(account).let { !it.blocked && it.imports == 0 } &&
                        !journal.blocksCloud(account) && !recovery.hasPending()
                    if (!permitted()) return@withTimeoutOrNull false
                    val token = awaitTrackedFirebaseTask(account, permitted = ::permitted) { user.getIdToken(true) }
                    if (token.token.isNullOrBlank()) return@withTimeoutOrNull false
                    val ready = deploymentReady(context, account, binding, ::permitted)
                    if (!ready) return@withTimeoutOrNull false
                    val owner = binding.firestore.collection("users").document(uid)
                    // A returning device never recreates an absent or deleted account.
                    if (userConfirmed) {
                        awaitTrackedFirebaseTask(account, permitted = ::permitted) {
                            binding.firestore.runTransaction { tx ->
                                val current = tx.get(owner)
                                check(permitted())
                                if (!current.exists()) {
                                    tx.set(owner, mapOf("schemaVersion" to 1L, "revision" to 0L,
                                        "createdAtMs" to System.currentTimeMillis(), "migrationState" to "ready"))
                                }
                                true
                            }
                        }
                    }
                    val server = awaitTrackedFirebaseTask(account, permitted = ::permitted) { owner.get(Source.SERVER) }
                    if (server.metadata.isFromCache || server.metadata.hasPendingWrites()) return@withTimeoutOrNull false
                    val digest = verifiedBaseline(target, account, server.data ?: return@withTimeoutOrNull false)
                        ?: return@withTimeoutOrNull false
                    synchronized(lock) {
                        if (!permitted()) return@synchronized false
                        if (userConfirmed && !prefs(context).edit().putString(CONSENT, account.key).commit())
                            return@synchronized false
                        val session = VerifiedSyncSession(account, digest, requested(context, account), ready)
                        FirebaseDevSyncWork.revoke(context)
                        val lease = FirebaseDevSyncWork.gate.activate(session) ?: return@synchronized false
                        observer?.cancel()
                        observeChanges(context.applicationContext, account, lease)
                        true
                    }
                } == true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun observeChanges(app: Context, account: LocalAccountScope.SignedIn, lease: SyncWorkLease) {
        observer = scope.launch {
            try {
                if (!FirebaseDevSyncWork.allowed(app, lease, account)) return@launch
                val db = PetWorldDatabase.get(app, account)
                // The initial emission also drains work saved before a process restart.
                db.syncOutboxDao().observeCount(account.key).distinctUntilChanged().conflate().collect {
                    delay(350)
                    if (!FirebaseDevSyncWork.enqueue(app, lease, afterMutation = true)) invalidate(app, lease)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                invalidate(app, lease)
            }
        }
    }

    fun invalidate(app: Context, lease: SyncWorkLease) = synchronized(lock) {
        if (FirebaseDevSyncWork.gate.activeLease.value == lease) {
            observer?.cancel()
            FirebaseDevSyncWork.revoke(app)
        }
    }
}
