package com.haebi.petworld.data.account

import android.content.Context
import android.content.Intent

object LocalAccountScopeResolver {
    private class Provider(
        val screen: Class<*>,
        val resolve: (Context) -> LocalAccountScope,
    )

    @Volatile private var provider: Provider? = null

    internal fun install(screen: Class<*>, resolve: (Context) -> LocalAccountScope) {
        provider = Provider(screen, resolve)
    }

    internal fun accountIntent(context: Context): Intent? =
        provider?.let { Intent(context, it.screen) }

    fun resolve(context: Context): LocalAccountScope {
        provider?.let { return it.resolve(context) }
        check(context.packageName != FirebaseTarget.DEV.packageName) {
            "The development account scope provider is unavailable."
        }
        return LocalAccountScope.Guest
    }
}
