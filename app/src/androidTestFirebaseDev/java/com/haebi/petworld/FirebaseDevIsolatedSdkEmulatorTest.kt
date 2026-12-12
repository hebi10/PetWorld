package com.haebi.petworld

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.haebi.petworld.auth.FirebaseDevAccountMemoryCache
import com.haebi.petworld.auth.FirebaseDevAccountSdkSessions
import com.haebi.petworld.auth.FirebaseDevSdkBinding
import com.haebi.petworld.data.account.AccountCacheTransitionEvidence
import com.haebi.petworld.data.account.AccountSdkRouteGate
import com.haebi.petworld.data.account.LocalAccountScope
import com.haebi.petworld.data.account.drainAndCloseIsolatedSdk
import java.util.UUID
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith

/**
 * All Firebase SDK calls are against an explicitly named, test-only demo project.
 * The app's default FirebaseApp is never authenticated or used for fixture data.
 * Run only with the dedicated local Emulator Suite workflow.
 */
@RunWith(AndroidJUnit4::class)
class FirebaseDevIsolatedSdkEmulatorTest {
    companion object {
        private const val PROJECT = "demo-petworld-sdk-qa"
        private const val HOST = "10.0.2.2"
        private const val AUTH_PORT = 9099
        private const val FIRESTORE_PORT = 8080
    }

    private class Fixture(context: Context, val label: String, memory: Boolean) {
        private val options = FirebaseOptions.Builder()
            .setProjectId(PROJECT)
            .setApplicationId("1:1234567890:android:1111111111111111")
            .setApiKey("fake-ci-key")
            .build()
        val app = FirebaseApp.initializeApp(context, options, "sdk-qa-" + label + "-" + UUID.randomUUID())
        val auth = FirebaseAuth.getInstance(app)
        val db = FirebaseFirestore.getInstance(app)

        init {
            check(app.name.startsWith("sdk-qa-") && app.options.projectId == PROJECT &&
                app.name != FirebaseApp.DEFAULT_APP_NAME)
            auth.useEmulator(HOST, AUTH_PORT)
            db.useEmulator(HOST, FIRESTORE_PORT)
            db.firestoreSettings = if (memory) {
                FirebaseDevAccountMemoryCache.settings(db.firestoreSettings)
            } else {
                FirebaseFirestoreSettings.Builder(db.firestoreSettings)
                    .setLocalCacheSettings(PersistentCacheSettings.newBuilder().build())
                    .build()
            }
            check(db.firestoreSettings.host == "$HOST:$FIRESTORE_PORT" && !db.firestoreSettings.isSslEnabled)
            check(if (memory) db.firestoreSettings.cacheSettings is MemoryCacheSettings
                else db.firestoreSettings.cacheSettings is PersistentCacheSettings)
        }

        suspend fun signIn(subject: String): String {
            check(app.options.projectId == PROJECT)
            // Firebase's documented synthetic IDP token format, accepted by Auth emulator only.
            val mock = JSONObject().put("sub",subject).put("email","$subject@example.invalid")
                .put("email_verified",true).toString()
            val result = auth.signInWithCredential(GoogleAuthProvider.getCredential(mock,null)).awaitQa()
            val user = requireNotNull(result.user)
            check(user.providerData.any { it.providerId == "google.com" })
            check(!user.getIdToken(true).awaitQa().token.isNullOrBlank())
            return user.uid
        }

        suspend fun finish(terminated: Boolean = false) {
            if (!terminated) runCatching { db.enableNetwork().awaitQa(); db.terminate().awaitQa() }
            auth.signOut()
            // Auth may still have internal callbacks referencing this named app.
            // Keep it alive until the disposable instrumentation process exits.
        }
    }

    private fun fixtureContext(): Context {
        val inst = InstrumentationRegistry.getInstrumentation()
        // A normal Firebase UI smoke run must never execute the local-only test suite.
        assumeTrue("Dedicated demo-project SDK QA only",
            InstrumentationRegistry.getArguments().getString("petworldLocalSdkQa") == "true")
        return inst.targetContext
    }

    @Test
    fun sameAccountBindingAndRealRulesRejectOtherAccountAndGuest() = runBlocking {
        val context = fixtureContext()
        val primary = Fixture(context,"legacy",false)
        val named = Fixture(context,"named-a",true)
        val other = Fixture(context,"named-b",true)
        try {
            val subject = "qa-" + UUID.randomUUID()
            val a = primary.signIn(subject)
            assertEquals(a,named.signIn(subject))
            val subjectB = "qa-" + UUID.randomUUID()
            val b = other.signIn(subjectB)
            assertNotEquals(a,b)
            val sa = LocalAccountScope.fromFirebaseUid(a) as LocalAccountScope.SignedIn
            val sb = LocalAccountScope.fromFirebaseUid(b) as LocalAccountScope.SignedIn
            val gate = AccountSdkRouteGate()
            val lease = requireNotNull(gate.reserve(sa))
            assertTrue(gate.activate(lease))
            val binding = FirebaseDevSdkBinding(named.app,named.auth,
                { gate.permits(lease,it) },primary.auth,named.db)
            assertEquals(a,binding.currentUid(sa))
            assertNull(binding.currentUid(sb))
            assertNull(FirebaseDevAccountSdkSessions.open(context,sa,named.app,
                AccountCacheTransitionEvidence(sa)))
            named.db.document("users/$a").set(userDoc()).awaitQa()
            other.db.document("users/$b").set(userDoc()).awaitQa()
            assertTrue(named.db.document("users/$a").get(Source.SERVER).awaitQa().exists())
            assertTrue(other.db.document("users/$b").get(Source.SERVER).awaitQa().exists())
            assertDenied { named.db.document("users/$b").get(Source.SERVER).awaitQa() }
            assertDenied { other.db.document("users/$a").get(Source.SERVER).awaitQa() }

            // This client has never cached B's document. A cache miss must not reveal it.
            try {
                assertFalse(named.db.document("users/$b").get(Source.CACHE).awaitQa().exists())
            } catch (failure: FirebaseFirestoreException) {
                assertEquals(FirebaseFirestoreException.Code.UNAVAILABLE,failure.code)
            }

            primary.auth.signOut()
            assertNull(binding.currentUid(sa))
            assertDenied { primary.db.document("users/$a").get(Source.SERVER).awaitQa() }
            assertEquals(b,primary.signIn(subjectB))
            assertNull(binding.currentUid(sa))
            gate.retire(lease)
            assertFalse(gate.permitsLegacy(sa))
            assertEquals(0L,other.db.document("users/$b").get(Source.SERVER).awaitQa().getLong("revision"))
        } finally {
            named.finish()
            other.finish()
            primary.finish()
        }
    }

    @Test
    fun pendingWritesMustBeAcknowledgedBeforeMemorySessionClosesAndLegacyDataStays() = runBlocking {
        val context = fixtureContext()
        val primary = Fixture(context,"legacy-a",false)
        val named = Fixture(context,"memory-a",true)
        val other = Fixture(context,"legacy-b",false)
        var terminated = false
        var pinnedA: ListenerRegistration? = null
        try {
            val subject = "qa-" + UUID.randomUUID()
            val a = primary.signIn(subject)
            assertEquals(a,named.signIn(subject))
            val b = other.signIn("qa-" + UUID.randomUUID())
            primary.db.document("users/$a").set(userDoc()).awaitQa()
            other.db.document("users/$b").set(userDoc()).awaitQa()
            val bRef = other.db.document("users/$b")
            bRef.get(Source.SERVER).awaitQa()
            other.db.disableNetwork().awaitQa()
            val bWrite = bRef.update(mapOf("migrationState" to "paused","revision" to 1L))
            val bCached = cached(bRef, "B persistent offline write")
            assertTrue(bCached.metadata.hasPendingWrites())
            assertFalse(bWrite.isComplete)
            val target = named.db.document("users/$a")
            // The default eager memory GC may evict a document immediately after
            // a one-shot server read. Keep an active query until A is acknowledged.
            pinnedA = pinServerDocument(target)
            named.db.disableNetwork().awaitQa()
            val write = target.update(mapOf("migrationState" to "ready","revision" to 1L))
            val local = cached(target, "A memory offline write")
            assertTrue(local.metadata.hasPendingWrites())
            assertFalse(write.isComplete)

            fun sameAccount() = primary.auth.currentUser?.uid == a && named.auth.currentUser?.uid == a
            val waiting = named.db.waitForPendingWrites()
            val unresolved = withTimeoutOrNull(300L) {
                drainAndCloseIsolatedSdk(
                    sameAccount = ::sameAccount,
                    drain = { true },
                    acknowledgeWrites = { waiting.awaitCompletion() },
                    stillDrained = { true },
                    terminate = { error("Must not terminate with a pending write") },
                    signOut = { error("Must not sign out with a pending write") },
                )
            }
            assertNull(unresolved)
            assertFalse(waiting.isComplete)
            assertTrue(sameAccount())

            named.db.enableNetwork().awaitQa()
            write.awaitQa()
            waiting.awaitQa()
            val acknowledged = target.get(Source.SERVER).awaitQa()
            assertEquals(1L,acknowledged.getLong("revision"))
            assertFalse(acknowledged.metadata.hasPendingWrites())
            pinnedA?.remove()
            pinnedA = null
            val closed = withTimeout(20_000L) {
                drainAndCloseIsolatedSdk(
                    sameAccount = ::sameAccount,
                    drain = { true },
                    acknowledgeWrites = { named.db.waitForPendingWrites().awaitCompletion() },
                    stillDrained = { true },
                    terminate = { named.db.terminate().awaitCompletion(); terminated = true },
                    signOut = { named.auth.signOut(); named.auth.currentUser == null },
                )
            }
            assertTrue(closed)
            assertEquals(a,primary.auth.currentUser?.uid)
            assertEquals(1L,primary.db.document("users/$a").get(Source.SERVER).awaitQa().getLong("revision"))
            val preserved = cached(bRef, "B persistent cache after A shutdown")
            assertEquals(bCached.data,preserved.data)
            assertTrue(preserved.metadata.hasPendingWrites())
            assertFalse(bWrite.isComplete)
            other.db.enableNetwork().awaitQa()
            bWrite.awaitQa()
            other.db.waitForPendingWrites().awaitQa()
            assertEquals(bCached.data,bRef.get(Source.SERVER).awaitQa().data)
            assertTrue(primary.db.firestoreSettings.cacheSettings is PersistentCacheSettings)
            assertTrue(other.db.firestoreSettings.cacheSettings is PersistentCacheSettings)
        } finally {
            pinnedA?.remove()
            named.finish(terminated)
            primary.finish()
            other.finish()
        }
    }

    private suspend fun pinServerDocument(ref: DocumentReference): ListenerRegistration {
        val ready = CompletableDeferred<Unit>()
        val registration = ref.addSnapshotListener(Executor { it.run() }, MetadataChanges.INCLUDE) { snapshot, failure ->
            if (failure != null) ready.completeExceptionally(failure)
            else if (snapshot != null && snapshot.exists() && !snapshot.metadata.isFromCache &&
                !snapshot.metadata.hasPendingWrites()) ready.complete(Unit)
        }
        try {
            withTimeout(20_000L) { ready.await() }
            return registration
        } catch (failure: Throwable) {
            registration.remove()
            throw failure
        }
    }

    private suspend fun cached(ref: DocumentReference, stage: String) = try {
        ref.get(Source.CACHE).awaitQa()
    } catch (failure: FirebaseFirestoreException) {
        throw AssertionError("Cache verification failed at " + stage + ": " + failure.code).apply {
            initCause(failure)
        }
    }

    @Test
    fun twentyOfflineRecordsReachSecondClientWithoutOverwriteOrCrossAccountRead() = runBlocking {
        val context = fixtureContext()
        val writer = Fixture(context, "offline-writer", true)
        val reader = Fixture(context, "online-reader", true)
        try {
            val subject = "qa-" + UUID.randomUUID()
            val uid = writer.signIn(subject)
            assertEquals(uid, reader.signIn(subject))
            val now = 1_700_000_000_000L
            writer.db.document("users/$uid").set(userDoc()).awaitQa()
            val path = "users/$uid/pets/cat"
            val pet = mapOf(
                "id" to "cat", "schemaVersion" to 1L, "revision" to 0L,
                "name" to "나비", "species" to "CAT", "isArchived" to false,
                "createdAtMs" to now, "updatedAtMs" to now,
                "vaccinationHistoryChecked" to true, "nextVaccinationDate" to "2027-01-20",
                "firstCheckupBooked" to true, "clinicName" to "동물병원", "clinicPhone" to "02-123-4567",
            )
            writer.db.document(path).set(pet).awaitQa()
            val remotePet = reader.db.document(path)
            assertEquals(pet, remotePet.get(Source.SERVER).awaitQa().data)
            val records = reader.db.collection("$path/records")
            writer.db.disableNetwork().awaitQa()
            val offline = (0 until 20).associate { i ->
                val id = "record-$i"
                val fields = mapOf<String, Any>(
                    "id" to id, "petId" to "cat", "schemaVersion" to 1L, "revision" to 0L,
                    "type" to "ELIMINATION", "eliminationKind" to "STOOL",
                    "stoolCondition" to if (i % 2 == 0) "FORMED" else "SOFT", "eliminationCount" to 1L,
                    "occurredAtMs" to now + i, "timezoneId" to "Asia/Seoul",
                    "note" to "검증 $i", "createdAtMs" to now + i, "updatedAtMs" to now + i,
                )
                id to fields
            }
            val pending = offline.map { (id, fields) -> writer.db.document("$path/records/$id").set(fields) }
            assertTrue(pending.none { it.isComplete })
            assertTrue(records.get(Source.SERVER).awaitQa().documents.isEmpty())
            val stale = writer.db.document(path).update(mapOf("revision" to 1L, "name" to "오프라인 변경"))
            remotePet.update(mapOf("revision" to 1L, "name" to "먼저 저장")).awaitQa()
            writer.db.enableNetwork().awaitQa()
            pending.forEach { it.awaitQa() }
            assertDenied { stale.awaitQa() }
            writer.db.waitForPendingWrites().awaitQa()
            assertEquals("먼저 저장", remotePet.get(Source.SERVER).awaitQa().getString("name"))
            val actual = records.get(Source.SERVER).awaitQa().documents
            assertEquals(20, actual.size)
            assertEquals(offline, actual.associate { it.id to it.data })
            reader.auth.signOut()
            assertDenied { records.get(Source.SERVER).awaitQa() }
            assertTrue(uid != reader.signIn("qa-" + UUID.randomUUID()))
            assertDenied { records.get(Source.SERVER).awaitQa() }
        } finally {
            writer.finish()
            reader.finish()
        }
    }

    private fun userDoc() = mapOf("schemaVersion" to 1L,"createdAtMs" to 1_700_000_000_000L,
        "migrationState" to "pending","revision" to 0L)

    private suspend fun assertDenied(action: suspend () -> Any?) {
        try {
            action()
            fail("Expected Firestore permission denial")
        } catch (failure: FirebaseFirestoreException) {
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,failure.code)
        }
    }
}

private suspend fun <T> Task<T>.awaitQa(): T = withTimeout(20_000L) { awaitCompletion() }
private suspend fun <T> Task<T>.awaitCompletion(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener(Executor { it.run() }) { task ->
        if (!continuation.isActive) return@addOnCompleteListener
        if (task.isSuccessful) continuation.resume(task.result)
        else continuation.resumeWithException(task.exception ?: IllegalStateException("SDK task failed"))
    }
}
