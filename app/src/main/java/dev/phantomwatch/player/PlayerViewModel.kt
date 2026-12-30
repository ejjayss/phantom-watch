package dev.phantomwatch.player

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.exoplayer.ExoPlayer
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.core.Telemetry
import dev.phantomwatch.data.DetailCache
import dev.phantomwatch.data.DownloadsRepository
import dev.phantomwatch.data.Dub
import dev.phantomwatch.data.DubPref
import dev.phantomwatch.data.Resume
import dev.phantomwatch.data.ResumeRepository
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.SettingsRepository
import dev.phantomwatch.data.Stream
import dev.phantomwatch.data.Sub
import dev.phantomwatch.data.Title
import dev.phantomwatch.data.TitleDetail
import dev.phantomwatch.data.Tmdb
import dev.phantomwatch.data.withDub
import dev.phantomwatch.lan.LanShare
import dev.phantomwatch.provider.DeadReleases
import dev.phantomwatch.provider.GenerationGuard
import dev.phantomwatch.provider.JsProviders
import dev.phantomwatch.provider.OracleLibrary
import dev.phantomwatch.provider.Providers
import dev.phantomwatch.provider.Resolve
import dev.phantomwatch.provider.StreamSourceMode
import dev.phantomwatch.provider.TorrentEngine
import dev.phantomwatch.provider.TorrentSession
import dev.phantomwatch.provider.TorrentSource
import dev.phantomwatch.provider.TorrentStage
import dev.phantomwatch.subs.Subtitles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.roundToInt

@Suppress("LargeClass")
internal class PlayerViewModel(
    private val deps: PlayerDeps,
    private val media: Title,
    private val season: String,
    private val episode: String,
    private val meta: MediaMetadata,
) : ViewModel() {
    private val scope: CoroutineScope get() = viewModelScope
    private val context: Context get() = deps.context
    private val settings: SettingsRepository get() = deps.settings
    private val resume: ResumeRepository get() = deps.resume
    private val downloads: DownloadsRepository get() = deps.downloads
    var exoOrNull: ExoPlayer? = null
        internal set
    var resolved by mutableStateOf<Stream?>(null)
        internal set

    // all resolved qualities, kept for phantom download handoff, picker can offer every format not just playing one
    var resolvedFormats by mutableStateOf<List<dev.phantomwatch.provider.VideoFormat>>(emptyList())
        private set
    private var resolvedSubs: List<Sub> = emptyList()
    var resolveErr by mutableStateOf<String?>(null)
        private set
    var gaveUp by mutableStateOf(false)
        internal set
    var retryN by mutableStateOf(0)
        private set
    var live: Stream? by mutableStateOf(null)
        internal set
    val current: Stream
        get() = live ?: resolved ?: error("player stream before resolve")
    val stats = PlayStats()
    var latestTracks: Tracks? by mutableStateOf(null)
        internal set
    var embedNames by mutableStateOf<List<String>>(emptyList())
        internal set

    var embedIdx by mutableStateOf(-1)
        internal set
    var embedGroup: TrackGroup? by mutableStateOf(null)
        internal set
    var forcedNames by mutableStateOf<List<String>?>(null)
        internal set
    var langDone by mutableStateOf(false)
        internal set
    var netErr by mutableStateOf(false)
        internal set
    var offline by mutableStateOf(false)
        internal set
    var subCues by mutableStateOf("")
        internal set
    var subBitmap by mutableStateOf(false)
        internal set
    var nowLabel by mutableStateOf<String?>(null)
        internal set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set
    var bufferedMs by mutableStateOf(0L)
        private set
    var torrentStage by mutableStateOf<TorrentStage?>(null)
        private set
    var playbackStarted by mutableStateOf(false)
        internal set
    var torrentRetrying by mutableStateOf(false)
        private set
    var resolvingProviders by mutableStateOf(false)
        private set
    private var sawTorrentStage = false

    private fun recordTorrentStage(stage: TorrentStage?) {
        if (!playbackStarted && stage != null) {
            if (stage == TorrentStage.SEARCHING || stage == TorrentStage.METADATA) {
                if (sawTorrentStage) torrentRetrying = true
            } else sawTorrentStage = true
        }
        torrentStage = stage
    }

    var videoW by mutableStateOf(0)
        private set
    var videoH by mutableStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var stalled by mutableStateOf(true)
        private set
    private var lastSaveAt = 0L
    var controls by mutableStateOf(false)
        internal set
    var touched by mutableStateOf(false)
        internal set
    var fullscreen by mutableStateOf(false)
        internal set
    var muted by mutableStateOf(false)
        internal set
    var locked by mutableStateOf(false)
        internal set
    var episodesOpen by mutableStateOf(false)
        internal set
    var speed by mutableStateOf(1f)
        internal set
    var speedNote by mutableStateOf<String?>(null)
        internal set
    var settingsOpen by mutableStateOf(false)
        internal set
    var swipeHud by mutableStateOf<SwipeHud?>(null)
        internal set
    var swipeActive by mutableStateOf(false)
        internal set
    var volFrac by mutableStateOf(-1f)
        internal set
    var seekMark by mutableStateOf<SeekMark?>(null)
        internal set
    var episodesDetail: TitleDetail? by mutableStateOf(DetailCache.detail(media.kind, media.id))
        internal set

    var nowMs: () -> Long = { System.currentTimeMillis() }
        internal set

    private val audioManager: AudioManager? by lazy { context.getSystemService(AudioManager::class.java) }

    private var hideJob: Job? = null
    private var hudJob: Job? = null
    private var seekJob: Job? = null
    private var speedJob: Job? = null

    private var lastTapAt = 0L
    private var lastTapSide: ZoneTap? = null
    private var tapId = 0
    private var accSide: SeekSide? = null
    private var accTotal = 0
    private var accAt = 0L
    private var seekTarget = -1L

    var onBack: () -> Unit = {}
        internal set

    // magnets that failed this session, retry skips picking same dead torrent
    private val failedTorrentInputs = mutableSetOf<String>()
    private var lastTorrentInput: String? = null
    private var torrentPlayback = false
    private var torrentPlayFromMs = -1L

    private var engineOwner = 0L

    private fun stopTorrentUnless(url: String) {
        if (url.startsWith("http://127.0.0.1:")) return
        TorrentEngine.stopOwned(engineOwner)
        torrentPlayback = false
        recordTorrentStage(null)
    }

    private fun giveUp() {
        if (gaveUp) return
        gaveUp = true
        TorrentEngine.stopOwned(engineOwner)
        DeadReleases.urls.add(current.url)
    }

    private var cuesLogged = false
    private var gaveUpSent = false
    private var forceResolve = false
    private val resolveGuard = GenerationGuard()
    private var directErrs = 0
    private var swaps = 0
    private var badAudioUrl = ""
    private var resumeJob: Job? = null

    val relinkActive: Boolean
        get() = resumeJob?.isActive == true

    // relink attach ends its job before ready, buffering there is still recovering not failed
    val showFailed: Boolean
        get() = ((netErr && !stalled) || (offline && stalled && stats.startup > 0 && exoOrNull?.playWhenReady == true && !localFile)) && !relinkActive

    // offline downloads are content:// or file://, never relink to online provider if playback fails or broken local file could stream something else
    private val localFile: Boolean
        get() = resolved?.url?.let { it.startsWith("content://") || it.startsWith("file://") } == true

    val subs: SubsController by lazy {
        SubsController(
            deps = SubsDeps(
                context = context,
                settings = settings,
                exo = requireNotNull(exoOrNull),
                streamProvider = { current },
                season = season,
                episode = episode,
            ),
            scope = scope,
            tracks = { latestTracks },
            attach = { s, u, p, a -> attachSubs(s, u, current, p, a) },
        )
    }

    fun seed(stream: Stream) {
        resolved = stream
        live = stream
    }

    fun retry() {
        resolveErr = null
        recordTorrentStage(null)
        torrentRetrying = false
        resolvingProviders = false
        sawTorrentStage = false
        playbackStarted = false
        if (gaveUp) {
            gaveUp = false
            forceResolve = true
            gaveUpSent = false
            swaps = 0
            directErrs = 0
        }
        retryN++
    }

    private suspend fun resolveBundle(seekMs: Long, owner: Long, mode: StreamSourceMode? = null): Resolve.Bundle = withContext(Dispatchers.IO) {
        torrentPlayback = false
        torrentPlayFromMs = -1L
        val torrent: suspend () -> Resolve.Bundle? = {
            val session = torrentSession({ recordTorrentStage(it) }, failedTorrentInputs, media, season, episode, resume, seekMs, owner)
            TorrentSource.bundle(context, media, season, episode, session)?.also {
                lastTorrentInput = session.winningInput
                torrentPlayback = true
                torrentPlayFromMs = session.playFromMs
            }
        }
        val providers: suspend () -> Resolve.Bundle = {
            resolvingProviders = true
            torrentRetrying = false
            sawTorrentStage = false
            try {
                runCatching { Resolve.streams(media, season, episode, fresh = retryN > 0) }.onFailure {
                    if (it is CancellationException) throw it else AppLog.d("providers resolve failed ${it.message}")
                }.getOrDefault(Resolve.Bundle(emptyList(), emptyList(), null))
            } finally {
                resolvingProviders = false
            }
        }
        when (mode ?: TorrentEngine.sourceMode(context)) {
            StreamSourceMode.PROVIDERS_ONLY -> providers()
            StreamSourceMode.TORRENT_ONLY -> torrent() ?: Resolve.Bundle(emptyList(), emptyList(), null)
            StreamSourceMode.TORRENT_FIRST -> torrent() ?: providers()
            StreamSourceMode.AUTOMATIC -> providers().let { p -> if (p.formats.any { it.url !in DeadReleases.urls }) p else torrent() ?: p }
        }
    }

    suspend fun resolve(seekMs: Long = -1L, mode: StreamSourceMode? = null) {
        if (resolved != null && !forceResolve) return
        forceResolve = false
        val owner = TorrentEngine.beginSession()
        engineOwner = owner
        val token = resolveGuard.next()
        try {
            val bundle = OracleLibrary.bundle(media, season, episode).takeIf { mode == null } ?: resolveBundle(seekMs, owner, mode)
            if (resolveGuard.dropIfStale(token, "stale resolve dropped")) return
            // resolve ranks banned host last, filtering it out erased provider from picker and dub menu
            val liveFormats = bundle.formats.filter { it.url !in DeadReleases.urls }
            resolvedFormats = liveFormats
            resolvedSubs = bundle.subs
            AppLog.d("direct ${liveFormats.size} formats subs=${bundle.subs.size}")
            if (liveFormats.isEmpty()) {
                TorrentEngine.stopOwned(owner)
                torrentPlayback = false
                recordTorrentStage(null)
                resolveErr = context.getString(if (JsProviders.engineDown) R.string.player_engine_down else R.string.player_no_streams)
                return
            }
            val loop = liveFormats.first().url.startsWith("http://127.0.0.1:")
            recordTorrentStage(
                if (loop) TorrentStage.DOWNLOADING else {
                    TorrentEngine.stopOwned(owner)
                    null
                },
            )
            val best = liveFormats.first()
            val streamSubs = Providers.subsFor(best, bundle.subs).cached(context, best.url, best.headers, best.referer)
            AppLog.d(
                "direct play provider=${Providers.providerName(best)} label=${best.label} " +
                    "height=${best.height} hls=${best.isHls} enSubs=${best.enSubs} enAudio=${best.enAudio} streamSubs=${streamSubs.size}",
            )
            val base = Stream(
                best.url, best.isHls, streamSubs, best.referer, null, imdb = bundle.imdb,
                headers = best.headers, enSubs = best.enSubs, intro = best.intro, recap = best.recap, dub = best.dub,
            )
            val baseName = Providers.langName(DetailCache.detail(media.kind, media.id)?.language) ?: "Sub"
            val dubs = Providers.dubsOf(liveFormats, best, streamSubs, baseName)
                .map { d -> d.copy(subs = d.subs.cached(context, d.url, d.headers, d.referer)) }
            resolved = Providers.restore(base.copy(dubs = dubs), DubPref.defaultDub(context, media.kind, media.id, dubs, best.dub))
            gaveUp = false
            resolveErr = null
            live = resolved
        } catch (e: CancellationException) {
            if (resolveGuard.isCurrent(token)) TorrentEngine.stopOwned(owner)
            throw e
        } catch (e: Exception) {
            if (resolveGuard.dropIfStale(token, "stale resolve error dropped")) return
            TorrentEngine.stopOwned(owner)
            recordTorrentStage(null)
            resolveErr = e.message ?: context.getString(R.string.player_resolve_failed)
        }
    }

    fun attachSubs(
        subs: List<Sub>,
        firstUri: Uri? = null,
        src: Stream = current,
        pos: Long = exoOrNull?.currentPosition ?: 0L,
        autoplay: Boolean = true,
    ) {
        // attaching anything but loopback torrent stream ends engine
        stopTorrentUnless(src.url)
        val exo = exoOrNull ?: return
        speed = exo.playbackParameters.speed
        runCatching {
            if (exo.currentMediaItem?.localConfiguration?.uri?.toString() != src.url) resetCutSubs()
            if (subs.isNotEmpty()) AppLog.d("subs attach " + subs.joinToString { "${it.url.substringBefore("://")} ${it.label}" })
            exo.volume = if (muted) 0f else 1f
            exo.setMediaSource(sourceFor(context, src, subs, firstUri, meta), pos)
            exo.prepare()
            if (autoplay) exo.play()
        }.onFailure { AppLog.d("attach fail ${it.message}") }
    }

    fun dubFellBack(): Boolean {
        if (stats.startup != 0L) return false
        val b = Providers.dubBase(current) ?: return false
        AppLog.d("dub fell back to base")
        live = b
        attachSubs(b.subs, null, b, exoOrNull?.currentPosition ?: 0L)
        return true
    }

    fun attach(pos: Long) {
        stats.attachAt = SystemClock.elapsedRealtime()
        val all = current.subs + subs.aiSubUrl?.let { listOf(Sub("AI English", it)) }.orEmpty()
        attachSubs(all, null, current, pos)
    }

    fun attachResolved() {
        val exo = exoOrNull ?: return
        val r = resolved ?: return
        val same = exo.currentMediaItem?.localConfiguration?.uri?.toString() == r.url
        if (same && exo.playbackState != Player.STATE_IDLE) return
        val saved = if (same) Resume.startAt(exo.currentPosition, exo.duration)
        else if (torrentPlayFromMs >= 0L) torrentPlayFromMs else resume.position(media.kind, media.id, season, episode)
        if (saved > 0) AppLog.d("resume at ${saved / 1000}s")
        attach(saved)
    }

    fun netResume(src: String) {
        val exo = exoOrNull ?: return
        if (exo.currentMediaItem == null || exo.playbackState != Player.STATE_IDLE) return
        netErr = false
        val pos = exo.currentPosition
        AppLog.d("net resume $src at ${pos / 1000}s")
        attach(pos)
    }

    suspend fun setLiveSkipFill(durationMs: Long, skipOn: Boolean) {
        val filled = SkipTimes.fill(current, media.id, season, episode, durationMs, skipOn)
        // fill runs once per url, mid session toggle leaves old range behind
        live = filled.copy(
            intro = if (skipOn) filled.intro else null,
            recap = if (skipOn) filled.recap else null,
        )
    }

    suspend fun poll() {
        val exo = exoOrNull ?: return
        lastSaveAt = SystemClock.elapsedRealtime()
        while (true) {
            positionMs = exo.currentPosition
            durationMs = exo.duration.coerceAtLeast(0)
            bufferedMs = exo.bufferedPosition
            videoW = exo.videoSize.width
            videoH = exo.videoSize.height
            playing = exo.isPlaying
            Pip.playing = exo.isPlaying
            stalled = exo.playbackState == Player.STATE_BUFFERING
            if (stats.startup > 0 && SystemClock.elapsedRealtime() - lastSaveAt > 10000) {
                lastSaveAt = SystemClock.elapsedRealtime()
                saveProgress(positionMs, durationMs)
            }
            delay(250)
        }
    }

    fun saveProgress(positionMs: Long, durationMs: Long) {
        if (settings.on(Settings.SAVE_HISTORY, true)) {
            resume.save(media, season, episode, positionMs, durationMs)
        }
        // downloaded files live in own store, keep library thumbnail progress in sync with what player recorded
        if (localFile) {
            downloads.updateProgress(media.id, season, episode, positionMs, durationMs)
        }
    }

    override fun onCleared() {
        onScreenDisposed()
    }

    private fun onScreenDisposed() {
        TorrentEngine.stopOwned(engineOwner)
        val exo = exoOrNull ?: return
        LanShare.stop()
        // disposed while still resolving: current would throw, stop above already ran
        val curUrl = (live ?: resolved)?.url
        val mine = curUrl != null && exo.currentMediaItem?.localConfiguration?.uri?.toString() == curUrl
        if (mine && (stats.startup > 0 || stats.err.isNotEmpty())) {
            Telemetry.send(
                JSONObject()
                    .put("ev", "play")
                    .put("kind", media.kind)
                    .put("id", media.id)
                    .put("s", season)
                    .put("e", episode)
                    .put("startMs", stats.startup)
                    .put("stalls", stats.stalls)
                    .put("stallMs", stats.stallMs)
                    .put("pos", exo.currentPosition / 1000)
                    .put("err", stats.err),
            )
        }
        if (mine && stats.startup > 0) {
            saveProgress(exo.currentPosition, exo.duration)
        }
        if (mine) exo.pause() // leaving screen silences it but keeps media card
    }

    // tmdb original language labels a dubbed file wrong, the audio track is the truth
    private fun audioLangCode(tracks: Tracks): String? {
        val g = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return null
        val i = (0 until g.length).firstOrNull { g.isTrackSelected(it) } ?: 0
        val code = g.getTrackFormat(i).language ?: return null
        return code.takeIf { it.isNotBlank() && it != "und" }
    }

    private fun fixBaseLang(tracks: Tracks) {
        val cur0 = live ?: resolved ?: return
        // dub cut carries its own language, relabelling base from it names the wrong row
        if (cur0.dub != null) return
        val name = Providers.langName(audioLangCode(tracks) ?: return) ?: return
        val cur = live ?: resolved ?: return
        val base = cur.dubs.firstOrNull { it.base } ?: return
        if (base.label.substringBefore(" · ") == name) return
        val dubs = Providers.relabelBase(cur.dubs, name)
        resolved = resolved?.copy(dubs = dubs)
        if (live != null) live = live?.copy(dubs = dubs)
    }

    val playerListener: Player.Listener = object : Player.Listener {
        override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
            if (v.height > 0) {
                nowLabel = qualityLabel(v.width, v.height)
                AppLog.d("video size ${v.width}x${v.height} par=${v.pixelWidthHeightRatio}")
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            latestTracks = tracks
            fixBaseLang(tracks)
            logTracks(tracks)
            val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
            if (!audioNeedsFallback(audio.map { it.isSupported }) || current.url == badAudioUrl) return
            val exo = exoOrNull ?: return
            if (localFile || exo.currentMediaItem?.localConfiguration?.uri?.toString() != current.url) return
            badAudioUrl = current.url
            AppLog.d("audio none supported, next source")
            relinkAfterError(exo.currentPosition, torrentFirst = torrentPlayback)
        }

        override fun onPlaybackStateChanged(state: Int) {
            val exo = exoOrNull ?: return
            if (exo.currentMediaItem?.localConfiguration?.uri?.toString() != current.url) return
            if (state == Player.STATE_READY) { netErr = false
                directErrs = 0
                gaveUpSent = false
                swaps = 0 }
            val now = SystemClock.elapsedRealtime()
            if (state == Player.STATE_READY) {
                if (!playbackStarted) { playbackStarted = true
                    torrentRetrying = false
                    sawTorrentStage = false }
                if (stats.startup == 0L && stats.attachAt > 0) stats.startup = now - stats.attachAt
                if (stats.bufAt > 0) {
                    if (now - stats.lastSeekAt > 5000) {
                        stats.stallMs += now - stats.bufAt
                        stats.stalls++
                    }
                    stats.bufAt = 0
                }
            } else if (state == Player.STATE_BUFFERING && stats.startup > 0 && now - stats.lastSeekAt > 5000) {
                stats.bufAt = now
            }
            val name = when (state) {
                Player.STATE_IDLE -> "idle"
                Player.STATE_BUFFERING -> "buffering"
                Player.STATE_READY -> "ready"
                Player.STATE_ENDED -> "ended"
                else -> "$state"
            }
            AppLog.d("player $name")
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            val exo = exoOrNull ?: return
            if (exo.currentMediaItem?.localConfiguration?.uri?.toString() != current.url) return
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                stats.lastSeekAt = SystemClock.elapsedRealtime()
                AppLog.d("seek ${oldPosition.positionMs / 1000}s to ${newPosition.positionMs / 1000}s")
            }
            if (reason != Player.DISCONTINUITY_REASON_SEEK) return
            resumeJob?.cancel()
        }

        override fun onPlayerError(error: PlaybackException) {
            val exo = exoOrNull ?: return
            if (exo.currentMediaItem?.localConfiguration?.uri?.toString() != current.url) return
            if (localFile) {
                AppLog.d("local download failed ${error.errorCodeName}")
                netErr = true
                Toast.makeText(context, R.string.player_local_failed, Toast.LENGTH_SHORT).show()
                onBack()
                return
            }
            val cause = error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
            stats.err = "${error.errorCodeName} http=${cause?.responseCode ?: 0}".take(80)
            val chain = generateSequence<Throwable>(error) { it.cause }.take(3).joinToString(" <- ") {
                "${it.javaClass.simpleName}: ${it.message}"
            }
            AppLog.d(
                "player error ${error.errorCodeName} http=${cause?.responseCode} " +
                    "pos=${exo.currentPosition / 1000}s buf=${exo.bufferedPosition / 1000}s dur=${exo.duration / 1000}s",
            )
            AppLog.d("player cause $chain")
            AppLog.d("player stack ${android.util.Log.getStackTraceString(error).take(3000)}")
            noteDeadHost(chain, cause?.responseCode, current.url)
            if (dubFellBack()) return
            if (chain.contains("FileNotFound") || chain.contains("ENOENT")) {
                try {
                    val f = Uri.parse(resolved?.url.orEmpty()).path?.let { java.io.File(it) }
                    AppLog.d("file check exists=${f?.exists()} len=${f?.length()}")
                } catch (_: Exception) {
                }
            }
            directErrs += 1
            netErr = true
            val errPos = exo.currentPosition
            AppLog.d("player direct err $directErrs")
            if (directErrs > MAX_DIRECT_ERRS) return giveUp()
            when {
                directErrs >= 3 && !gaveUpSent && errPos < 60_000 -> {
                    gaveUpSent = true
                    AppLog.d("player direct dead, next source")
                    relinkAfterError(errPos, true)
                }
                directErrs <= MAX_DIRECT_ERRS && (errPos >= 60_000 || errPos < 10_000) -> relinkAfterError(errPos)
            }
        }
    }

    // bundle cached 5 min, reuse it instead of hitting every provider
    private suspend fun providerNext(): Stream? = try {
        withContext(Dispatchers.IO) {
            Providers.nextStream(media, season, episode, current.url, if (directErrs > 1) Providers.Fallback.Fresh else Providers.Fallback.Cached)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun nextTorrent(errPos: Long): Boolean { // decode errors are file specific, resolve again for next candidate
        if (torrentPlayback) lastTorrentInput?.let { failedTorrentInputs += it }
        val prior = resolved
        val wasTorrent = torrentPlayback
        resolved = null
        forceResolve = true
        try {
            resolve(errPos, StreamSourceMode.TORRENT_ONLY)
        } finally {
            if (resolved == null) resolved = prior
            if (resolved === prior) torrentPlayback = wasTorrent
        }
        if (resolved === prior) return false
        AppLog.d("player relink torrent candidate at ${errPos / 1000}s")
        attach(if (torrentPlayFromMs >= 0L) torrentPlayFromMs else errPos)
        return true
    }

    private fun relinkAfterError(errPos: Long, torrentFirst: Boolean = false) {
        resumeJob?.cancel()
        resumeJob = scope.launch {
            val mode = TorrentEngine.sourceMode(context)
            val onlyTorrent = mode == StreamSourceMode.TORRENT_ONLY || (torrentFirst && mode == StreamSourceMode.AUTOMATIC)
            if ((onlyTorrent || mode == StreamSourceMode.TORRENT_FIRST) && nextTorrent(errPos)) return@launch
            val fresh = if (mode == StreamSourceMode.TORRENT_ONLY) null else providerNext()
            if (fresh == null) {
                if (mode == StreamSourceMode.AUTOMATIC && !onlyTorrent && nextTorrent(errPos)) return@launch
                giveUp()
                return@launch
            }
            live = fresh.copy(subs = fresh.subs.cached(context, fresh.url, fresh.headers, fresh.referer), dubs = current.dubs)
            torrentPlayback = false
            gaveUp = false
            AppLog.d("player relink hls=${fresh.isHls} enSubs=${fresh.enSubs} subs=${fresh.subs.size} at ${errPos / 1000}s")
            attach(errPos)
        }
    }

    suspend fun onStalled() {
        if (localFile) {
            AppLog.d("watchdog: local download stalled, not relinking online")
            onBack()
            return
        }
        val exo = exoOrNull ?: return
        // hang at 14:00 restarted at 0:00, carry position into swap
        val at = exo.currentPosition
        val mode = TorrentEngine.sourceMode(context)
        val s = if (swaps < MAX_SWAPS && mode != StreamSourceMode.TORRENT_ONLY && mode != StreamSourceMode.TORRENT_FIRST)
            Providers.nextStream(media, season, episode, current.url, Providers.Fallback.Hang) else null
        if (s == null) {
            if (swaps < MAX_SWAPS && mode != StreamSourceMode.PROVIDERS_ONLY) {
                swaps += 1
                relinkAfterError(at)
                return
            }
            // all hosts banned, each retry bans same two, loop never ends
            AppLog.d("watchdog: gave up after $swaps swaps")
            giveUp()
            return
        }
        swaps += 1
        torrentPlayback = false
        live = s.copy(subs = s.subs.cached(context, s.url, s.headers, s.referer))
        AppLog.d("watchdog: swap at ${at / 1000}s")
        attach(at)
    }

    fun poke() {
        controls = true
        hideJob?.cancel()
        hideJob = scope.launch { delay(4000)
            controls = false }
    }

    fun togglePlay() {
        val exo = exoOrNull ?: return
        if (exo.playbackState == Player.STATE_IDLE) netResume("tap")
        else if (exo.isPlaying) exo.pause() else exo.play()
        poke()
    }

    fun seekTo(f: Float) {
        val exo = exoOrNull ?: return
        val d = exo.duration
        if (d > 0) exo.seekTo((f * d).toLong())
        hideJob?.cancel()
        controls = false
    }

    fun skipIntro() {
        if (!settings.on(Settings.SKIP_INTRO, true)) return
        val exo = exoOrNull ?: return
        current.intro?.last?.let { exo.seekTo(it) }
    }

    fun playSource(f: dev.phantomwatch.provider.VideoFormat) {
        val exo = exoOrNull ?: return
        if (f.url == current.url) return
        val pos = exo.currentPosition
        scope.launch {
            val streamSubs = Providers.subsFor(f, resolvedSubs).cached(context, f.url, f.headers, f.referer)
            val baseName = Providers.langName(DetailCache.detail(media.kind, media.id)?.language) ?: "Sub"
            val base = Stream(
                f.url, f.isHls, streamSubs, f.referer, null, imdb = current.imdb,
                headers = f.headers, enSubs = f.enSubs, intro = f.intro, recap = f.recap, dub = f.dub,
            )
            val dubs = Providers.dubsOf(resolvedFormats, f, streamSubs, baseName)
                .map { d -> d.copy(subs = d.subs.cached(context, d.url, d.headers, d.referer)) }
            val next = base.copy(dubs = dubs)
            AppLog.d("source ${Providers.providerName(f)} ${f.label} subs=${streamSubs.size} at ${pos / 1000}s")
            live = next
            attachSubs(next.subs, null, next, pos)
        }
    }

    fun playDub(d: Dub) {
        val exo = exoOrNull ?: return
        if (d.url == current.url) return
        val pos = exo.currentPosition
        val next = current.withDub(d)
        AppLog.d("dub ${d.label} subs=${next.subs.size} ${next.subs.firstOrNull()?.url?.substringAfterLast('/') ?: "none"} at ${pos / 1000}s")
        live = next
        DubPref.set(context, media.kind, media.id, if (d.base) null else d.label)
        attachSubs(next.subs, null, next, pos)
    }

    fun setSpeed(s: Float) {
        speed = s
        exoOrNull?.setPlaybackSpeed(s)
        speedNote = "Speed ${speedLabel(s)}"
        AppLog.d("speed ${s}x")
        speedJob?.cancel()
        speedJob = scope.launch { delay(1200)
            speedNote = null }
    }

    private fun seekStepSec(): Int =
        Settings.seekSeconds(settings.choice(Settings.SEEK_STEP, 1))

    fun accSeek(side: SeekSide) {
        val exo = exoOrNull ?: return
        val stepSec = seekStepSec()
        val stepMs = stepSec * 1000L
        val dir = if (side == SeekSide.Left) -stepMs else stepMs
        val now = nowMs()
        accTotal = burstSeconds(accSide, side, now - accAt, accTotal, stepSec)
        accSide = side
        accAt = now
        // burst of taps is one seek, each seekTo drops buffer and fetches again
        val target = ((if (seekTarget >= 0) seekTarget else exo.currentPosition) + dir).coerceAtLeast(0)
        seekTarget = target
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(SEEK_SETTLE_MS)
            exo.seekTo(target)
            seekTarget = -1
        }
        seekMark = SeekMark(side, accTotal)
        scope.launch {
            delay(1000)
            if (nowMs() - accAt >= 1000) seekMark = null
        }
    }

    private fun singleTap() { if (controls) controls = false else poke() }

    fun handleZone(side: ZoneTap) {
        touched = true
        if (locked) {
            poke()
            return
        }
        val now = nowMs()
        val prevSide = lastTapSide
        val prevAt = lastTapAt
        lastTapAt = now
        lastTapSide = side
        if (side == ZoneTap.Center) {
            if (isDoubleTap(prevSide, prevAt, now, side)) togglePlay() else singleTap()
            return
        }
        if (isDoubleTap(prevSide, prevAt, now, side)) {
            tapId += 1
            accSeek(if (side == ZoneTap.Left) SeekSide.Left else SeekSide.Right)
            return
        }
        tapId += 1
        val id = tapId
        scope.launch {
            delay(330)
            if (tapId == id) singleTap()
        }
    }

    fun fullscreenBars(fs: Boolean) {
        val w = (context as? android.app.Activity)?.window ?: return
        val c = androidx.core.view.WindowCompat.getInsetsController(w, w.decorView)
        if (fs) {
            c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    fun rotationEnabled() = try {
        android.provider.Settings.System.getInt(
            context.contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0,
        ) == 1
    } catch (_: Exception) {
        false
    }

    fun toggleFullscreen() {
        fullscreen = !fullscreen
        PlayerUi.fullscreen = fullscreen
        if (fullscreen) { controls = false
            hideJob?.cancel() } else poke()
        if (!fullscreen) locked = false
        val smallScreen = context.resources.configuration.smallestScreenWidthDp < 600
        if (smallScreen) (context as? android.app.Activity)?.requestedOrientation =
            if (fullscreen) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
    }

    fun toggleEpisodes() {
        episodesOpen = !episodesOpen
        poke()
    }

    suspend fun loadEpisodesDetail() {
        if (!episodesOpen || episodesDetail != null) return
        episodesDetail = withContext(Dispatchers.IO) {
            runCatching { Tmdb.detail(RemoteConfig.tmdbKey(), media.kind, media.id) }.getOrNull()
        }?.also { DetailCache.put(it) }
    }

    fun onVolumeKey(d: Int) {
        val exo = exoOrNull ?: return
        if (d > 0 && muted) { muted = false
            exo.volume = 1f }
        volFrac = PlayerUi.bumpVolume(context, d)
        swipeHud = SwipeHud(false, volFrac)
        hudJob?.cancel()
        hudJob = scope.launch { delay(1200)
            if (!swipeActive) swipeHud = null }
    }

    fun onSwipe(bright: Boolean, dy: Float) {
        swipeActive = true
        val d = context.resources.displayMetrics.density
        if (bright) {
            val cur = PlayerUi.brightness
                ?: (android.provider.Settings.System.getInt(
                    context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128,
                ) / 255f)
            val nb = (cur - dy / (100f * d)).coerceIn(0.05f, 1f)
            PlayerUi.brightness = nb
            PlayerUi.applyBrightness(context as? android.app.Activity, nb)
            swipeHud = SwipeHud(true, nb)
        } else {
            val audio = audioManager
            if (audio != null) {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val min = if (android.os.Build.VERSION.SDK_INT >= 28) {
                    audio.getStreamMinVolume(AudioManager.STREAM_MUSIC)
                } else {
                    0
                }
                val span = (max - min).coerceAtLeast(1)
                // stream moves in whole steps, round drag float while readout follows float or bar jumps
                if (volFrac < 0f) {
                    volFrac = ((audio.getStreamVolume(AudioManager.STREAM_MUSIC) - min).toFloat() / span)
                        .coerceIn(0f, 1f)
                }
                volFrac = (volFrac - dy / (10f * d * span)).coerceIn(0f, 1f)
                val v = (min + volFrac * span).roundToInt().coerceIn(min, max)
                if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != v) {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                }
                swipeHud = SwipeHud(false, volFrac)
            }
        }
    }

    fun onCues(cues: List<Cue>) {
        if (!cuesLogged && cues.isNotEmpty()) {
            cuesLogged = true
            AppLog.d("subs cues ${cues.size} bitmap=${cues.any { it.bitmap != null }}")
        }
        subBitmap = cues.any { it.bitmap != null }
        subCues = cues.filter { it.bitmap == null }.joinToString("\n") { Subtitles.stripTags(it.text?.toString().orEmpty()) }.trim()
    }
}
