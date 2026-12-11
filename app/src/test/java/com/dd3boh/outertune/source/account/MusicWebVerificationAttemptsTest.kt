package com.dd3boh.outertune.source.account

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicWebVerificationAttemptsTest {
    @Test
    fun waitsForStableCandidateAndRetriesTheSameSnapshotAtMostTwice() {
        val attempts = MusicWebVerificationAttempts()
        val cookie = MusicWebCookie("synthetic-cookie-a", "synthetic-key")
        val candidates = listOf(cookie)
        assertNull(attempts.take(candidates, now = 0, manual = false))
        assertNull(attempts.take(candidates, now = 500, manual = false))
        assertSame(cookie, attempts.take(candidates, now = 600, manual = false))
        assertSame(cookie, attempts.take(candidates, now = 1_800, manual = false))
        assertFalse(attempts.canRetry(candidates))
        assertNull(attempts.take(candidates, now = 3_000, manual = false))
    }

    @Test
    fun newerSnapshotWithTheSameKeyAndOtherOriginsGetTheirOwnValidation() {
        val attempts = MusicWebVerificationAttempts()
        val partial = MusicWebCookie("initial-uid-and-type", "synthetic-key")
        val updated = MusicWebCookie("updated-uid-and-type", "synthetic-key")
        assertSame(partial, attempts.take(listOf(partial), now = 0, manual = true))
        assertNull(attempts.take(listOf(partial, updated), now = 1_200, manual = false))
        assertSame(updated, attempts.take(listOf(partial, updated), now = 2_400, manual = false))
    }

    @Test
    fun stopsAfterBoundedRetriesEvenWhenTheCandidateKeepsChanging() {
        val attempts = MusicWebVerificationAttempts()
        repeat(6) { i ->
            val candidate = MusicWebCookie("snapshot-$i", "synthetic-key")
            assertSame(candidate, attempts.take(listOf(candidate), now = i.toLong(), manual = true))
        }
        val last = MusicWebCookie("another-snapshot", "synthetic-key")
        assertFalse(attempts.canRetry(listOf(last)))
        attempts.reset()
        assertSame(last, attempts.take(listOf(last), now = 7, manual = true))
    }

    @Test
    fun onlyChangesToTheSelectedSnapshotOrNewAccountInvalidateAVerification() {
        val selected = MusicWebCookie("selected-fixture", "key-a", "account-a", "source-y")
        val duplicate = selected.at("source-u")
        val anotherScope = MusicWebCookie("initial-secondary", "key-secondary", "account-a", "source-c")
        val snapshot = MusicWebVerificationSnapshot(selected, listOf(selected, duplicate, anotherScope))

        val updatedScope = MusicWebCookie("updated-secondary", "rotated-key", "account-a", "source-c")
        assertTrue(snapshot.isCurrent(sequenceOf(selected, duplicate, updatedScope)))
        assertFalse(snapshot.isCurrent(sequenceOf(duplicate, updatedScope)))

        val switched = MusicWebCookie("new-account-fixture", "key-b", "account-b", "source-c")
        assertFalse(snapshot.isCurrent(sequenceOf(selected, duplicate, switched)))
    }
}
