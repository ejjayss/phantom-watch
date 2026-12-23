package dev.phantomwatch.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.TrackGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.subs.MkvSubs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun PlayerViewModel.resetCutSubs() {
    subCues = ""
    subBitmap = false
    embedNames = emptyList()
    embedGroup = null
    embedIdx = -1
    forcedNames = null
    subs.clearCut()
}

internal fun PlayerViewModel.syncEmbedTracks() {
    val exo = exoOrNull ?: return
    val t = latestTracks ?: return
    val texts = t.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val flat = texts.flatMap { grp ->
        val mg = grp.mediaTrackGroup
        (0 until mg.length).map { i -> Triple(mg, i, trackName(mg.getFormat(i))) }
    }
    if (flat.isEmpty()) { embedNames = emptyList()
        embedGroup = null
        return }
    val names = flat.map { it.third }
    var wi = rankEmbed(names)
    if (subs.osTrack != null) {
        val nonOs = names.indexOfFirst { it != subs.osTrack }
        if (nonOs >= 0) wi = nonOs
    }
    if (wi < 0 && names.size == 1 && names[0] != "und") wi = 0
    val dg = if (wi >= 0) flat[wi].first else flat.first().first
    val dnames = (0 until dg.length).map { i -> trackName(dg.getFormat(i)) }
    embedGroup = dg
    if (dnames != embedNames) embedNames = dnames
    forceEmbedPick(exo, flat, wi, names, texts.any { it.isSelected })
}

// media3 drops override when group rebuilds, reapply till track sticks
private fun PlayerViewModel.forceEmbedPick(
    exo: ExoPlayer,
    flat: List<Triple<TrackGroup, Int, String>>,
    wi: Int,
    names: List<String>,
    anySel: Boolean,
) {
    if (!resolved?.subs.isNullOrEmpty() || anySel || subs.subsOff) return
    if (names != forcedNames) {
        forcedNames = names
        AppLog.d("embed force pick $wi from $names")
    }
    if (wi < 0) return
    val (g, idx) = flat[wi]
    val sel = exo.trackSelector as? DefaultTrackSelector ?: return
    embedIdx = idx
    sel.parameters = sel.buildUponParameters()
        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g, listOf(idx)))
        .build()
    val supported = latestTracks?.groups?.filter { it.type == C.TRACK_TYPE_TEXT }
        ?.associate { it.mediaTrackGroup to it.isSupported }
    AppLog.d("subs source=stream ${names.getOrNull(wi)} sup=${supported?.get(g)}")
}

internal suspend fun PlayerViewModel.detectEmbedLang() {
    val exo = exoOrNull ?: return
    val base = resolved ?: return
    if (langDone || base.subs.isNotEmpty() || embedNames.isEmpty()) return
    langDone = true
    val path = embedPath(base.url) ?: return
    val tracks = withContext(Dispatchers.IO) { MkvSubs.extract(path) }
    if (tracks.isEmpty()) return
    val langs = tracks.map { t -> detectLang(t.cues) ?: "und" }
    AppLog.d("embed lang $langs")
    embedNames = embedNames.mapIndexed { i, n -> "$n:${langs.getOrNull(i) ?: "und"}" }
    val fullest = fullestEnglish(tracks, langs)
    if (fullest >= 0 && pickEmbedOverride(exo, embedGroup, fullest, "auto", embedNames)) embedIdx = fullest
}

private fun PlayerViewModel.embedPath(url: String): String? {
    if (!url.startsWith("file")) return null
    val path = try {
        Uri.parse(url).path
    } catch (_: Exception) {
        null
    }
    return path?.takeIf { it.startsWith("/") }
}

private fun fullestEnglish(tracks: List<MkvSubs.Track>, langs: List<String>): Int {
    var fullest = -1
    var fullestCues = -1
    tracks.forEachIndexed { i, t ->
        if (langs.getOrNull(i) == "en" && t.cues.size > fullestCues) {
            fullestCues = t.cues.size
            fullest = i
        }
    }
    return fullest
}

internal fun PlayerViewModel.onSwipeEnd() {
    swipeActive = false
    volFrac = -1f
}
