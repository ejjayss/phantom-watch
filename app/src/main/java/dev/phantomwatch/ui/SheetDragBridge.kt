package dev.phantomwatch.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// host reads offsetPx/slidePx to move own layout with drag and open
// maxUpPx 0 keeps player sheet anchored
internal class SheetDragBridge {
    var offsetPx by mutableFloatStateOf(0f)
    var slidePx by mutableFloatStateOf(0f)
    var maxUpPx by mutableFloatStateOf(0f)
    var closing by mutableStateOf(false)
    var closeSignal by mutableStateOf(0)
}

internal val LocalSheetDragBridge = compositionLocalOf { SheetDragBridge() }
