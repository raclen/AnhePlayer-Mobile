package com.dd3boh.outertune.updates

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatePolicyTest {
    private val minute = 60_000L
    private val hour = 60 * minute

    @Test
    fun firstLaunchChecksImmediately() {
        assertTrue(isAutomaticCheckDue(hour, 0, 0, "", "2.0.67"))
    }

    @Test
    fun sameVersionIsThrottledForTwentyFourHours() {
        val attemptedAt = 10 * hour
        assertFalse(isAutomaticCheckDue(attemptedAt + 24 * hour - minute, attemptedAt, attemptedAt, "2.0.67", "2.0.67"))
        assertTrue(isAutomaticCheckDue(attemptedAt + 24 * hour, attemptedAt, attemptedAt, "2.0.67", "2.0.67"))
    }

    @Test
    fun appUpgradeBypassesThrottle() {
        val attemptedAt = 10 * hour
        assertTrue(isAutomaticCheckDue(attemptedAt + minute, attemptedAt, attemptedAt, "2.0.66", "2.0.67"))
    }

    @Test
    fun failedCheckRetriesAfterTenMinutes() {
        val failedAt = 10 * hour
        assertFalse(isAutomaticCheckDue(failedAt + 10 * minute - minute, failedAt, 9 * hour, "2.0.67", "2.0.67"))
        assertTrue(isAutomaticCheckDue(failedAt + 10 * minute, failedAt, 9 * hour, "2.0.67", "2.0.67"))
    }

    @Test
    fun clockRollbackAllowsRetry() {
        val attemptedAt = 10 * hour
        assertTrue(isAutomaticCheckDue(attemptedAt - minute, attemptedAt, attemptedAt, "2.0.67", "2.0.67"))
    }
}
