package com.haebi.petworld.data.sync

import com.haebi.petworld.data.account.FirebaseTarget
import com.haebi.petworld.data.account.LocalAccountScope
import org.junit.Assert.*
import org.junit.Test

class SyncReadinessTest {
    private val prod = FirebaseTarget.PROD
    private val dev = FirebaseTarget.DEV
    private val a = LocalAccountScope.fromFirebaseUid("qa-a") as LocalAccountScope.SignedIn
    private val b = LocalAccountScope.fromFirebaseUid("qa-b") as LocalAccountScope.SignedIn
    private val baseline = mapOf("createdAtMs" to 12L, "revision" to 0L,
        "schemaVersion" to 1L, "migrationState" to "ready")

    @Test fun productionRequiresTheExactPackageProjectAndStorageBucket() {
        for (target in FirebaseTarget.entries) {
            assertEquals(target, FirebaseTarget.match(target.packageName, target.project, target.bucket))
            val other = if (target == prod) dev else prod
            assertNull(FirebaseTarget.match(other.packageName, target.project, target.bucket))
            assertNull(FirebaseTarget.match(target.packageName, other.project, target.bucket))
            assertNull(FirebaseTarget.match(target.packageName, target.project, other.bucket))
        }
        assertNull(FirebaseTarget.match(prod.packageName, prod.project, null))
        assertNull(FirebaseTarget.match(prod.packageName, null, prod.bucket))
    }

    @Test fun deploymentApprovalNeverCrossesEnvironmentsOrRuleRevisions() {
        val digest = "d".repeat(64)
        val data = mapOf("protocol" to 1L, "project" to prod.project, "bucket" to prod.bucket,
            "rulesDigest" to digest, "liveServerQaPassed" to true)
        assertTrue(verifiedDeployment(prod, digest, data))
        assertFalse(verifiedDeployment(dev, digest, data))
        assertFalse(verifiedDeployment(prod, "e".repeat(64), data))
        assertFalse(verifiedDeployment(prod, digest, null))
        for (field in data.keys) assertFalse(verifiedDeployment(prod, digest, data - field))
        assertFalse(verifiedDeployment(prod, digest, data + ("liveServerQaPassed" to false)))
        assertFalse(verifiedDeployment(prod, digest, data + ("liveServerQaPassed" to "true")))
    }

    @Test fun incompleteOrInterruptedMigrationIsNeverImplicitlyApproved() {
        val digest = requireNotNull(verifiedBaseline(prod, a, baseline))
        assertEquals(64, digest.length)
        assertNotEquals(digest, verifiedBaseline(dev, a, baseline))
        assertNotEquals(digest, verifiedBaseline(prod, b, baseline))
        assertNotEquals(digest, verifiedBaseline(prod, a, baseline + ("revision" to 2L)))
        for (state in listOf("pending", "paused", "unknown"))
            assertNull(verifiedBaseline(prod, a, baseline + ("migrationState" to state)))
        for (field in baseline.keys) assertNull(verifiedBaseline(prod, a, baseline - field))
        assertNull(verifiedBaseline(prod, a, baseline + ("revision" to -1L)))
        assertNull(verifiedBaseline(prod, a, baseline + ("createdAtMs" to 0L)))
        assertNull(verifiedBaseline(prod, a, baseline + ("schemaVersion" to 2L)))
    }
}
