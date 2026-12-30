package dev.phantomwatch.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackWatchdogTest {
    @Test
    fun aResumeNearTheEndCountsAsUnplayable() {
        assertTrue(resumeIsPastTail(started = false, positionMs = 1_390_000, durationMs = 1_400_000))
    }

    @Test
    fun aResumeMidFileIsJustSlow() {
        assertFalse(resumeIsPastTail(started = false, positionMs = 700_000, durationMs = 1_400_000))
    }

    @Test
    fun playbackThatAlreadyStartedIsNeverRewound() {
        assertFalse(resumeIsPastTail(started = true, positionMs = 1_390_000, durationMs = 1_400_000))
    }

    @Test
    fun anUnknownDurationIsNotATail() {
        assertFalse(resumeIsPastTail(started = false, positionMs = 1_390_000, durationMs = 0))
    }

    @Test
    fun localTorrentStartRotatesFasterThanAProvider() {
        assertTrue(watchdogTimeoutMs(started = false, loopback = true) < watchdogTimeoutMs(started = false, loopback = false))
        assertEquals(watchdogTimeoutMs(started = true, loopback = false), watchdogTimeoutMs(started = true, loopback = true))
    }

    @Test
    fun sparseTorrentResumeGetsLongerWait() {
        assertEquals(12_000L, watchdogTimeoutMs(started = false, loopback = true))
        assertEquals(24_000L, watchdogTimeoutMs(started = false, loopback = true, resume = true))
    }
}
