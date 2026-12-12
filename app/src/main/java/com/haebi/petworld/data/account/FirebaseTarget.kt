package com.haebi.petworld.data.account

/** Local-only builds never install the account provider, even with the production package. */
internal enum class FirebaseTarget(val packageName: String, val project: String) {
    DEV("com.haebi.petworld.dev", "petworld-dev"),
    PROD("com.haebi.petworld", "petworld-prod-3b5c5");

    val bucket: String get() = "$project.firebasestorage.app"

    companion object {
        fun match(packageName: String, project: String?, bucket: String?): FirebaseTarget? =
            entries.singleOrNull {
                it.packageName == packageName && it.project == project &&
                    (it.bucket == bucket || (it == DEV && bucket == null))
            }
    }
}
