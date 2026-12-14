package dev.phantomwatch.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControllerTest {

    @Test
    fun burstStartsAtOneStep() {
        assertEquals(10, burstSeconds(null, SeekSide.Right, 5_000L, 0, 10))
    }

    @Test
    fun burstAccumulatesInsideOneSecond() {
        assertEquals(20, burstSeconds(SeekSide.Right, SeekSide.Right, 999L, 10, 10))
    }

    @Test
    fun burstResetsAtOneSecond() {
        assertEquals(10, burstSeconds(SeekSide.Right, SeekSide.Right, 1_000L, 30, 10))
    }

    @Test
    fun burstResetsOnSideSwitch() {
        assertEquals(10, burstSeconds(SeekSide.Left, SeekSide.Right, 100L, 30, 10))
    }

    @Test
    fun doubleTapInsideWindow() {
        assertTrue(isDoubleTap(ZoneTap.Left, 1_000L, 1_319L, ZoneTap.Left))
    }

    @Test
    fun doubleTapExpiresAtWindowEnd() {
        assertFalse(isDoubleTap(ZoneTap.Left, 1_000L, 1_320L, ZoneTap.Left))
    }

    @Test
    fun doubleTapNeedsSameZone() {
        assertFalse(isDoubleTap(ZoneTap.Center, 1_000L, 1_100L, ZoneTap.Left))
        assertFalse(isDoubleTap(null, 0L, 100L, ZoneTap.Center))
    }
}
