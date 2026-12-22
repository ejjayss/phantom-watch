package dev.phantomwatch.player

internal const val SEEK_SETTLE_MS = 250L

// dead provider stack bans every host, past this many swaps loop is not recovering
internal const val MAX_SWAPS = 3

internal fun burstSeconds(prevSide: SeekSide?, side: SeekSide, deltaMs: Long, prevTotal: Int, stepSec: Int): Int =
    if (prevSide == side && deltaMs < 1000) prevTotal + stepSec else stepSec

internal fun isDoubleTap(prevSide: ZoneTap?, prevAt: Long, now: Long, side: ZoneTap): Boolean =
    prevSide == side && now - prevAt < 320
