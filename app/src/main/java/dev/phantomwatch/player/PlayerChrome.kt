package dev.phantomwatch.player

import androidx.compose.runtime.compositionLocalOf
import dev.phantomwatch.provider.TorrentStage

internal data class PlayerChrome(
    val controlsEnabled: Boolean = true,
    val controlsAlpha: Float = 1f,
    val torrentStage: TorrentStage? = null,
    val torrentStarted: Boolean = false,
    val torrentRetrying: Boolean = false,
    val resolvingProviders: Boolean = false,
)

internal val LocalPlayerChrome = compositionLocalOf { PlayerChrome() }
