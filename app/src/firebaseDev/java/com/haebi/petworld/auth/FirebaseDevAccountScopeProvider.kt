package com.haebi.petworld.auth

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.haebi.petworld.data.account.LocalAccountScope
import com.haebi.petworld.data.account.LocalAccountScopeResolver
import com.haebi.petworld.sync.FirebaseSyncActivation

class FirebaseDevAccountScopeProvider : ContentProvider() {
    private val authObserver = FirebaseAuth.AuthStateListener { auth ->
        val app = context?.applicationContext ?: return@AuthStateListener
        val resolved = auth.currentUser?.uid?.let(LocalAccountScope::fromFirebaseUid)
            ?: LocalAccountScope.Guest
        FirebaseSyncActivation.onAccountChanged(app, resolved)
    }
    private var observing = false

    override fun onCreate(): Boolean {
        LocalAccountScopeResolver.install(PetWorldAccountActivity::class.java) { appContext ->
            val firebase = FirebaseApp.getApps(appContext)
                .firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
                ?: error("Firebase app is not initialized.")
            check(firebase.target(appContext) != null) {
                "Unexpected Firebase project."
            }
            val auth = FirebaseAuth.getInstance(firebase)
            synchronized(this) {
                if (!observing) {
                    auth.addAuthStateListener(authObserver)
                    observing = true
                }
            }
            val firebaseUser = auth.currentUser
            check(firebaseUser == null || (!firebaseUser.isAnonymous &&
                firebaseUser.providerData.any { it.providerId == "google.com" }))
            val resolved = firebaseUser?.uid?.let(LocalAccountScope::fromFirebaseUid)
                ?: LocalAccountScope.Guest
            FirebaseSyncActivation.onAccountChanged(appContext, resolved)
            if (resolved is LocalAccountScope.SignedIn) {
                FirebaseSyncActivation.foreground(appContext, resolved)
            }
            resolved
        }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
