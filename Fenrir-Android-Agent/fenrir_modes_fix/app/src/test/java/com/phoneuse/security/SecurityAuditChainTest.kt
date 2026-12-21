package com.phoneuse.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class SecurityAuditChainTest {
    private val key = "fenrir-test-only-key".toByteArray()

    private fun row(id: Long, previous: String): SecurityAuditRecord {
        val unsigned = SecurityAuditRecord(
            id = id, at = 1_700_000_000_000L + id, action = "tap", outcome = "declined",
            packageName = "com.example.app", thirdPartySeen = true,
            previousHash = previous, hash = "",
        )
        return unsigned.copy(hash = SecurityAuditChain.sign(key, unsigned))
    }

    @Test fun validChainVerifies() {
        val first = row(1, SecurityAuditChain.GENESIS)
        val second = row(2, first.hash)
        assertNull(SecurityAuditChain.firstBroken(key, listOf(first, second)))
    }

    @Test fun modifiedRowIsDetected() {
        val first = row(1, SecurityAuditChain.GENESIS)
        val second = row(2, first.hash)
        val modified = second.copy(outcome = "returned")
        assertEquals(2L, SecurityAuditChain.firstBroken(key, listOf(first, modified)))
    }

    @Test fun checkpointIsBoundToBothTheKeyAndTheDatabaseHead() {
        val signingKey = SecretKeySpec(key, "HmacSHA256")
        val first = row(1, SecurityAuditChain.GENESIS)
        val signature = SecurityAuditChain.signCheckpoint(signingKey, first.id, first.hash)

        assertEquals(signature, SecurityAuditChain.signCheckpoint(signingKey, first.id, first.hash))
        assertEquals(false, signature == SecurityAuditChain.signCheckpoint(signingKey, 0L, first.hash))
        assertEquals(false, signature == SecurityAuditChain.signCheckpoint(signingKey, first.id, SecurityAuditChain.GENESIS))
        assertEquals(false, signature == SecurityAuditChain.signCheckpoint(SecretKeySpec("other-key".toByteArray(), "HmacSHA256"), first.id, first.hash))
    }

    @Test fun signedCheckpointDetectsDeletedTailButAllowsCrashRecoveryFromAValidPrefix() {
        val first = row(1, SecurityAuditChain.GENESIS)
        val second = row(2, first.hash)
        val third = row(3, second.hash)

        // If the process crashed after appending third but before updating the checkpoint, the older prefix is valid.
        assertEquals(true, SecurityAuditChain.checkpointMatches(listOf(first, second, third), 2L, second.hash))
        // If someone deletes the tail while retaining the checkpoint, the database is behind its signed anchor.
        assertEquals(false, SecurityAuditChain.checkpointMatches(listOf(first, second), 3L, third.hash))
        assertEquals(false, SecurityAuditChain.checkpointMatches(listOf(first, second), 2L, first.hash))
    }

    @Test fun reorderedOrDetachedChainIsDetected() {
        val first = row(1, SecurityAuditChain.GENESIS)
        val second = row(2, first.hash)
        assertEquals(2L, SecurityAuditChain.firstBroken(key, listOf(second, first)))
    }
}
