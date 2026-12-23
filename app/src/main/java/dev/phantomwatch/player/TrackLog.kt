package dev.phantomwatch.player

import androidx.media3.common.C
import androidx.media3.common.Tracks
import dev.phantomwatch.core.AppLog

internal fun audioNeedsFallback(supported: List<Boolean>): Boolean =
    supported.isNotEmpty() && supported.none { it }

internal fun logTracks(tracks: Tracks) {
    val audios = tracks.groups
        .filter { it.type == C.TRACK_TYPE_AUDIO }
        .mapNotNull { g ->
            if (g.length == 0) return@mapNotNull null
            val f = g.getTrackFormat(0)
            "${f.language}:${f.sampleMimeType?.substringAfterLast('/')} ${f.channelCount}ch" +
                "${if (g.isSelected) "*" else ""}${if (!g.isSupported) " UNSUP" else ""}"
        }
    AppLog.d("audio [${audios.joinToString()}]")
    val texts = tracks.groups
        .filter { it.type == C.TRACK_TYPE_TEXT }
        .mapNotNull { g ->
            if (g.length == 0) return@mapNotNull null
            val f = g.getTrackFormat(0)
            "${f.language}:${f.label}${if (g.isSelected) "*" else ""}"
        }
    if (texts.isNotEmpty()) {
        AppLog.d("embed subs [${texts.joinToString()}]")
    }
    val videos = tracks.groups
        .filter { it.type == C.TRACK_TYPE_VIDEO }
        .mapNotNull { g ->
            if (g.length == 0) return@mapNotNull null
            val idx = (0 until g.length).firstOrNull { g.isTrackSelected(it) } ?: 0
            val f = g.getTrackFormat(idx)
            "${f.width}x${f.height}:${f.sampleMimeType?.substringAfterLast('/')}@${f.frameRate}fps${if (g.isSelected) "*" else ""}"
        }
    if (videos.isNotEmpty()) {
        AppLog.d("video [${videos.joinToString()}]")
    }
}
