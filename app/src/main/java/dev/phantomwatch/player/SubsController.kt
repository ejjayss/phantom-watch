package dev.phantomwatch.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dev.phantomwatch.BuildConfig
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.SettingsRepository
import dev.phantomwatch.data.Stream
import dev.phantomwatch.data.Sub
import dev.phantomwatch.subs.MkvSubs
import dev.phantomwatch.subs.OsSubs
import dev.phantomwatch.subs.SubtitleCue
import dev.phantomwatch.subs.Subtitles
import dev.phantomwatch.subs.TranslateSubs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class SubsDeps(
    val context: Context,
    val settings: SettingsRepository,
    val exo: ExoPlayer,
    val streamProvider: () -> Stream,
    val season: String,
    val episode: String,
)

internal class SubsController(
    private val deps: SubsDeps,
    private val scope: CoroutineScope,
    private val tracks: () -> Tracks?,
    private val attach: (List<Sub>, Uri?, Long, Boolean) -> Unit,
) {
    private val context: Context get() = deps.context
    private val settings: SettingsRepository get() = deps.settings
    private val exo: ExoPlayer get() = deps.exo
    private val stream: Stream get() = deps.streamProvider()
    private val season: String get() = deps.season
    private val episode: String get() = deps.episode

    var subsOff by mutableStateOf(!settings.on(Settings.SUBS_ON, true))
        private set
    var aiSubUrl by mutableStateOf<String?>(null)
        private set
    var osTrack by mutableStateOf<String?>(null)
        private set

    private var aiCues: List<SubtitleCue> = emptyList()
    private var aiRunning = false
    private var osJob: Job? = null
    private var osFor = ""
    private var lastNeed = 0
    private var lastSubSel = ""

    fun toggle() {
        subsOff = !subsOff
        LiveSubs.setSubsOff(subsOff)
        applySubs()
    }

    fun pick(label: String?) {
        subsOff = label == null
        LiveSubs.setSubsOff(subsOff)
        val sel = exo.trackSelector as? DefaultTrackSelector ?: return
        var p = sel.buildUponParameters().textTrack(subsOff)
        if (label != null) {
            val g = tracks()?.groups?.firstOrNull { grp ->
                grp.type == C.TRACK_TYPE_TEXT && (0 until grp.length).any { textTrackName(grp.getTrackFormat(it)) == label }
            }
            if (g != null) {
                val i = (0 until g.length).first { textTrackName(g.getTrackFormat(it)) == label }
                p = p.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, listOf(i)))
            }
        }
        sel.parameters = p.build()
        AppLog.d("subs pick ${label ?: "off"}")
    }

    fun clearCut() {
        osTrack = null
        osFor = ""
        osJob?.cancel()
        osJob = null
        aiSubUrl = null
        aiCues = emptyList()
        lastSubSel = ""
    }

    private fun applySubs() {
        val sel = exo.trackSelector as? DefaultTrackSelector ?: return
        sel.parameters = sel.buildUponParameters().textTrack(subsOff).build()
        AppLog.d(if (subsOff) "subs off" else "subs on (${stream.subs.size})")
    }

    // attaching sub rebuilds media source, landing mid load restarts timed fetch
    private suspend fun awaitReady(limitMs: Long = 40_000): Boolean {
        val end = SystemClock.elapsedRealtime() + limitMs
        while (SystemClock.elapsedRealtime() < end) {
            val state = exo.playbackState
            if (state == Player.STATE_READY || state == Player.STATE_ENDED) return true
            delay(250)
        }
        return false
    }

    fun runOsSubs() {
        val s = stream
        if (s.url != osFor) {
            osFor = s.url
            osJob?.cancel()
            osJob = null
        }
        if (osJob?.isActive == true) return
        osJob = scope.launch {
            try {
                val key = BuildConfig.OS_API_KEY
                if (key.isEmpty()) {
                    AppLog.d("os no api key")
                    return@launch
                }
                val prefSubs = Settings.subLangCodes(context)
                val primarySub = prefSubs.firstOrNull() ?: "en"
                SubtitlePolicy.sourceSkip(s.dub, s.enSubs, s.subs, prefSubs)?.let {
                    AppLog.d(it)
                    return@launch
                }
                if (!awaitReady()) {
                    AppLog.d("os skipped, stream never started")
                    return@launch
                }
                val hasPrefEmbed = tracks()?.groups?.any { g ->
                    g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { i ->
                        val f = g.getTrackFormat(i)
                        val name = "${f.language ?: "und"}:${f.label ?: ""}"
                        Subtitles.langCodeFor(name) == primarySub || (primarySub == "en" && looksEnglish(name))
                    }
                } == true
                SubtitlePolicy.trackSkip(LiveSubs.enabled, hasPrefEmbed, s.isHls)?.let {
                    AppLog.d(it)
                    return@launch
                }
                val headers = mediaHeaders(s)
                val hh = withContext(Dispatchers.IO) { OsSubs.hashOf(s.url, headers) }
                if (hh == null) {
                    AppLog.d("os unhashable")
                    return@launch
                }
                val (hash, size) = hh
                AppLog.d("os hash $hash $size")
                val hit = prefSubs.firstNotNullOfOrNull { l ->
                    OsSubs.cached(context.cacheDir, hash, l)?.let { l to it }
                } ?: withContext(Dispatchers.IO) {
                    OsSubs.search(key, hash, size, prefSubs)?.let { (lang, id) ->
                        OsSubs.downloadText(key, id)?.let { text ->
                            OsSubs.toFile(text, context.cacheDir, hash, lang)?.let { lang to it }
                        }
                    }
                }
                if (hit == null) {
                    AppLog.d("os no hash match")
                    return@launch
                }
                showOsSub(hit.second, hit.first, hash, s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("os crash ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun showOsSub(f: java.io.File, lang: String, hash: String, s: Stream) {
        val name = Subtitles.langNameFor(lang) ?: lang
        val label = "$name (OpenSubtitles)"
        val merged = (s.subs + Sub(label, Uri.fromFile(f).toString())).distinctBy { it.url }
        osTrack = "$lang:$label"
        attach(merged, null, exo.currentPosition, exo.isPlaying)
        AppLog.d("subs source=OpenSubtitles $hash")
    }

    fun runQwenSubs() {
        if (aiRunning || !stream.url.startsWith("file")) return
        aiRunning = true
        scope.launch {
            try {
                val keys = withContext(Dispatchers.IO) { TranslateSubs.keys() }
                if (keys.isEmpty()) {
                    AppLog.d("ai qwen no groq keys, set GROQ_API_KEY")
                    return@launch
                }
                val path = try {
                    Uri.parse(stream.url).path?.takeIf { it.startsWith("/") }
                } catch (_: Exception) {
                    null
                } ?: return@launch
                val tracks = withContext(Dispatchers.IO) { MkvSubs.extract(path) }
                lastNeed = maxOf(lastNeed, tracks.maxOfOrNull { it.cues.size } ?: 0)
                var acted = false
                var current = false
                for (t in tracks) {
                    if (t.cues.size < 5) continue
                    val from = detectLang(t.cues)
                    AppLog.d("ai embed ${t.codec} cues=${t.cues.size} lang=${from ?: "?"}")
                    if (from == null || from == "en") continue
                    val fresh = t.cues.filter { n -> aiCues.none { o -> o.start == n.start } }
                    if (fresh.isEmpty()) {
                        current = true
                        continue
                    }
                    var added = 0
                    for (chunk in fresh.chunked(40)) {
                        val tr = withContext(Dispatchers.IO) { TranslateSubs.translateLines(chunk.map { it.text }, keys, from) }
                        if (tr == null || tr.size != chunk.size) break
                        val en = chunk.mapIndexed { j, c -> c.copy(text = tr[j]) }
                        aiCues = (aiCues + en).sortedBy { it.start }
                        added += en.size
                        showAi()
                    }
                    if (added > 0) {
                        AppLog.d("ai qwen +$added from=$from total=${aiCues.size}")
                        acted = true
                        break
                    }
                }
                if (!acted) AppLog.d(if (current) "ai subs up to date" else "ai qwen no usable embed subs")
            } catch (e: CancellationException) {
                aiRunning = false
                throw e
            } catch (e: Exception) {
                AppLog.d("ai qwen crash ${e.message}")
            } finally {
                aiRunning = false
            }
        }
    }

    private suspend fun showAi() {
        val all = aiCues.sortedBy { it.start }
        val f = withContext(Dispatchers.IO) { Subtitles.cuesToFile(all, context.cacheDir) } ?: return
        aiSubUrl = Uri.fromFile(f).toString()
        AppLog.d("ai cues=${all.size}")
        val merged = (stream.subs + Sub("AI English", Uri.fromFile(f).toString())).distinctBy { it.url }
        attach(merged, null, exo.currentPosition, exo.isPlaying)
    }

    suspend fun sync() {
        val s = stream
        LiveSubs.attach(context, exo, s, scope, season, episode)
        try {
            if (s.inSync) {
                AppLog.d("sync skipped, same-release subs")
                return
            }
            runQwenSubs()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("sync crash ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    suspend fun watchSelection() {
        while (true) {
            try {
                val sel = exo.currentTracks.groups
                    .filter { it.type == C.TRACK_TYPE_TEXT }
                    .flatMap { g ->
                        (0 until g.mediaTrackGroup.length).map { i ->
                            val f = g.mediaTrackGroup.getFormat(i)
                            "${f.language}:${f.label}${if (g.isSelected) "*" else ""}"
                        }
                    }.joinToString()
                if (sel != lastSubSel) {
                    lastSubSel = sel
                    AppLog.d("subs watch $sel @${exo.currentPosition / 1000}s")
                }
            } catch (_: Exception) {
            }
            delay(15000)
        }
    }
}
