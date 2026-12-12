package com.haebi.petworld.auth

import android.content.Context
import com.google.firebase.FirebaseApp
import com.haebi.petworld.data.account.FirebaseTarget

internal fun FirebaseApp.target(context: Context): FirebaseTarget? =
    FirebaseTarget.match(context.applicationContext.packageName, options.projectId, options.storageBucket)
