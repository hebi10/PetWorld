package com.haebi.petworld.data.sync

import com.haebi.petworld.data.account.FirebaseTarget
import com.haebi.petworld.data.account.LocalAccountScope
import java.security.MessageDigest

/** Only a server read of the reviewed deployment can satisfy the QA condition. */
internal fun verifiedDeployment(
    target: FirebaseTarget,
    rulesDigest: String,
    fields: Map<String, Any>?,
): Boolean = rulesDigest.matches(Regex("[a-f0-9]{64}")) && fields != null &&
    fields["project"] == target.project && fields["bucket"] == target.bucket &&
    fields["protocol"] == 1L && fields["rulesDigest"] == rulesDigest &&
    fields["liveServerQaPassed"] == true

internal fun verifiedBaseline(
    target: FirebaseTarget,
    account: LocalAccountScope.SignedIn,
    fields: Map<String, Any>,
): String? {
    if (fields["migrationState"] != "ready" || fields["schemaVersion"] != 1L) return null
    val created = fields["createdAtMs"] as? Long ?: return null
    val revision = fields["revision"] as? Long ?: return null
    if (created <= 0 || revision < 0 || fields.size != 4) return null
    val identity = "1|${target.project}|${account.key}|$created|$revision"
    return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
