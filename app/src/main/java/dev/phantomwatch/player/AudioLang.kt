package dev.phantomwatch.player

import androidx.media3.common.C
import androidx.media3.common.Tracks

internal fun audioTrackLanguage(tracks: Tracks): String? {
    val g = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return null
    return g.getTrackFormat((0 until g.length).firstOrNull { g.isTrackSelected(it) } ?: 0).language
        ?.takeIf { it.isNotBlank() && it != "und" }
}
