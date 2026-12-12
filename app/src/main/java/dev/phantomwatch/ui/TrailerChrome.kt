package dev.phantomwatch.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class TrailerChrome(
    val progress: Boolean = true,
    val topInset: Dp = 0.dp,
    val bottomInset: Dp = 0.dp,
    val muteOverPlay: Boolean = false,
    val controls: Boolean = true,
    val prewarm: Boolean = false,
    val paused: Boolean = false,
)

internal val LocalTrailerChrome = compositionLocalOf { TrailerChrome() }

internal val LocalTrailerAspect = compositionLocalOf<((Float) -> Unit)?> { null }
