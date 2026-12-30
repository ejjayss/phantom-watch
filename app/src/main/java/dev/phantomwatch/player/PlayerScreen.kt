package dev.phantomwatch.player

import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.PlayerView
import dev.phantomwatch.MediaEnhance
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.DetailCache
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.Stream
import dev.phantomwatch.data.Sub
import dev.phantomwatch.data.Title
import dev.phantomwatch.provider.DeadReleases
import dev.phantomwatch.provider.Providers
import dev.phantomwatch.provider.Resolve
import dev.phantomwatch.ui.ConfirmDialog
import dev.phantomwatch.ui.PhantomInstallDialog
import dev.phantomwatch.ui.screenViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// 30s lead, instant tap on pill still hits warm cache
private const val PREFETCH_LEAD_MS = 30_000L

@OptIn(UnstableApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun PlayerScreen(title: String,
    media: Title,
    initial: Stream?,
    season: String,
    episode: String,
    onBack: () -> Unit,
    onEpisode: (String, String) -> Unit = { _, _ -> },
    onOpenTitle: (Title) -> Unit = {},
    startFullscreen: Boolean = false,) {
    val context = LocalContext.current
    val container = dev.phantomwatch.di.LocalAppContainer.current
    val settings = container.settings
    val activity = context as? android.app.Activity
    val token = remember { PlayerUi.token }
    LaunchedEffect(Unit) { PlayerUi.brightness?.let { PlayerUi.applyBrightness(activity, it) } }
    val resumeScope = rememberCoroutineScope()
    LaunchedEffect(startFullscreen) {
        PlayerUi.fullscreen = startFullscreen
        if (startFullscreen && context.resources.configuration.smallestScreenWidthDp < 600) {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    val streamSeen = ResolvingOrientationGuard(token, activity)
    val meta = remember(title, media, season, episode) {
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(if (season.isNotEmpty() && episode.isNotEmpty()) "S$season E$episode" else media.year.orEmpty())
            .apply { media.poster?.let { setArtworkUri(Uri.parse(it)) } }
            .build()
    }
    val epMeta = remember(media.id, season, episode) {
        DetailCache.episodes(media.kind, media.id, season.toIntOrNull() ?: -1)?.firstOrNull { it.n.toString() == episode }
    }
    val overview = remember(media.id, epMeta) {
        epMeta?.overview?.ifBlank { null } ?: DetailCache.detail(media.kind, media.id)?.overview?.ifBlank { null }
    }
    LaunchedEffect(title) { AppLog.d("screen $title") }
    val build = remember {
        runCatching { Playback.ensure(context) }
    }
    val player = build.getOrNull()
    val buildError = build.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
    LaunchedEffect(player, buildError) {
        if (buildError != null) AppLog.d("build crash $buildError") else AppLog.d("built")
    }
    val controller: PlayerViewModel = screenViewModel("${media.kind}:${media.id}:$season:$episode") {
        val deps = PlayerDeps(context, container.settings, container.resume, container.downloads)
        PlayerViewModel(deps, media, season, episode, meta).also {
            it.exoOrNull = player
            it.onBack = onBack
            it.fullscreen = startFullscreen
            it.controls = !startFullscreen
            if (initial != null) it.seed(initial)
        }
    }
    LaunchedEffect(media.id, media.kind, season, episode, controller.retryN) {
        controller.resolve()
    }
    val rs = controller.resolved
    val q = remember(controller.latestTracks) { qualityOf(controller.latestTracks) }
    val controlsOn by animateFloatAsState(
        if (rs != null && player != null) 1f else 0f,
        tween(260, easing = FastOutSlowInEasing),
        label = "controlsOn",
    )
    if (rs == null || player == null) {
        if (player == null && buildError != null) {
            PlayerBuildFailed(buildError, onBack)
            return
        }
        CompositionLocalProvider(
            LocalPlayerChrome provides PlayerChrome(
                controlsEnabled = false,
                controlsAlpha = controlsOn,
                torrentStage = controller.torrentStage,
                torrentRetrying = controller.torrentRetrying,
                resolvingProviders = controller.resolvingProviders,
            ),
        ) {
            PlayerResolving(
                title = title,
                season = season,
                episode = episode,
                resolveErr = controller.resolveErr,
                media = media,
                overview = overview,
                fullscreen = startFullscreen,
                onBack = onBack,
                onRetry = { controller.retry() },
                onEpisode = onEpisode,
                onOpenTitle = onOpenTitle,
            )
        }
        return
    }
    if (controller.gaveUp) {
        ConfirmDialog(
            title = stringResource(R.string.player_no_stream_title),
            body = stringResource(R.string.player_no_stream_body),
            cancel = stringResource(R.string.player_no_stream_back),
            confirm = stringResource(R.string.common_retry),
            onCancel = {
                controller.gaveUp = false
                onBack()
            },
            onConfirm = { controller.retry() },
            icon = painterResource(R.drawable.ic_no_stream),
        )
    }
    val stream = rs
    val exo = player
    LaunchedEffect(controller.swipeActive) {
        if (!controller.swipeActive && controller.swipeHud != null) {
            delay(500)
            controller.swipeHud = null
        }
    }
    var enhReady by remember { mutableStateOf(false) }
    var enhSession by remember { mutableStateOf<com.google.android.gms.media.effect.enhancement.EnhancementSession?>(null) }
    var enhSize by remember { mutableStateOf(0 to 0) }
    var enhOut by remember { mutableStateOf<Surface?>(null) }
    var enhBound by remember { mutableStateOf<Surface?>(null) }
    var fillMode by remember { mutableIntStateOf(0) }
    var hasSafe by remember { mutableStateOf(false) }
    var nearFill by remember { mutableStateOf(false) }
    LaunchedEffect(stream.url) { MediaEnhance.probe(context) { enhReady = it } }
    DisposableEffect(exo) {
        Pip.active = true
        Pip.player = exo
        onDispose {
            if (Pip.player === exo) Pip.player = null
            Pip.active = false
        }
    }
    LaunchedEffect(controller.latestTracks) { controller.syncEmbedTracks() }
    LaunchedEffect(controller.resolved) { controller.attachResolved() }
    DisposableEffect(exo) {
        val listener = controller.playerListener
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            try {
                enhSession?.release()
            } catch (_: Exception) {
            }
            enhSession = null
            try {
                exo.setVideoSurface(null)
            } catch (_: Exception) {
            }
        }
    }
    DisposableEffect(exo) {
        val conn = context.getSystemService(ConnectivityManager::class.java)
        if (conn == null) return@DisposableEffect onDispose {}
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                controller.offline = false
                resumeScope.launch { controller.netResume("net") }
            }

            override fun onLost(network: Network) {
                controller.offline = true
            }
        }
        try {
            conn.registerDefaultNetworkCallback(cb)
        } catch (_: Exception) {
        }
        onDispose {
            try {
                conn.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
    }
    LaunchedEffect(controller.current.url) { controller.subs.runOsSubs() }
    LaunchedEffect(controller.current.url) { controller.subs.sync() }
    LaunchedEffect(controller.current.url) { controller.subs.watchSelection() }
    val subSize = remember { Settings.sizeScale(settings.choice(Settings.SUBS_SIZE, Settings.SIZE_MEDIUM)) }
    val subBg = remember { Settings.bgAlpha(settings.choice(Settings.SUBS_BG, Settings.BG_DIM)) }
    LaunchedEffect(controller.embedNames) { controller.detectEmbedLang() }

    DisposableEffect(exo) {
        val lc = (context as? ComponentActivity)?.lifecycle ?: return@DisposableEffect onDispose {}
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && controller.netErr) resumeScope.launch { controller.netResume("fg") }
        }
        lc.addObserver(obs)
        onDispose { lc.removeObserver(obs) }
    }
    var episodeSwitch by remember { mutableStateOf(false) }
    LaunchedEffect(controller.episodesOpen) { controller.loadEpisodesDetail() }
    val skipOn = remember { settings.on(Settings.SKIP_INTRO, true) }
    LaunchedEffect(controller.current.url, controller.durationMs > 0) {
        controller.setLiveSkipFill(controller.durationMs, skipOn)
    }
    val baseOrientation = remember {
        if (startFullscreen) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else activity?.requestedOrientation ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    val cfg = LocalConfiguration.current
    // hidden bars still reserve space or first immersive composition freezes inset at 0
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val cut = WindowInsets.displayCutout.asPaddingValues()
    val cutL = cut.calculateLeftPadding(LocalLayoutDirection.current)
    val cutR = cut.calculateRightPadding(LocalLayoutDirection.current)
    val navBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    var keepTheater by remember { mutableStateOf(false) }
    var sheetLocked by remember { mutableStateOf(false) }
    // only download failure path raises this (phantom not installed)
    var showInstallDialog by remember { mutableStateOf(false) }
    val smallScreen = cfg.smallestScreenWidthDp < 600
    val zoomable = smallScreen && cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    LaunchedEffect(media.id, season, episode, zoomable) { fillMode = 0 }
    // picture that nearly fills stage opens filled, 4% bar needs no pinch
    LaunchedEffect(media.id, season, episode, zoomable, nearFill) { if (zoomable && nearFill) fillMode = 2 }
    val portraitNow = cfg.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    // bars ride controls not before first tap, auto show at load must not pop them
    LaunchedEffect(controller.fullscreen, cfg.orientation, controller.controls, controller.episodesOpen, episodeSwitch, controller.touched) {
        controller.fullscreenBars(
            controller.fullscreen &&
                (portraitNow || !controller.controls || controller.episodesOpen || episodeSwitch || !controller.touched),
        )
    }
    var orientJob: Job? by remember { mutableStateOf(null) }
    val fsNow = rememberUpdatedState(controller.fullscreen)
    val orientListener = remember {
        object : android.view.OrientationEventListener(context) {
            var lastZone = -1

            override fun onOrientationChanged(deg: Int) {
                val zone = when {
                    deg < 0 -> -1
                    deg in 60..120 || deg in 240..300 -> 1
                    deg <= 30 || deg >= 330 || deg in 150..210 -> 0
                    else -> -1
                }
                if (zone == -1 || zone == lastZone) return
                // enable() reports angle at once, acting on it flips fullscreen on open
                val first = lastZone == -1
                lastZone = zone
                if (first) return
                orientJob?.cancel()
                if (zone != 1) return
                orientJob = resumeScope.launch {
                    delay(800)
                    if (Pip.inPip) return@launch
                    if (!fsNow.value && smallScreen && controller.rotationEnabled()) controller.toggleFullscreen()
                }
            }
        }
    }
    DisposableEffect(Unit) {
        orientListener.enable()
        onDispose {
            orientJob?.cancel()
            orientListener.disable()
            if (PlayerUi.token == token) PlayerUi.fullscreen = false
        }
    }
    BackHandler {
        if (controller.episodesOpen) controller.episodesOpen = false
        else if (controller.fullscreen) controller.toggleFullscreen()
        else onBack()
    }
    DisposableEffect(stream.url) { streamSeen.value = true
        onDispose {
            if (PlayerUi.token == token) {
                activity?.requestedOrientation = baseOrientation
                controller.fullscreenBars(false)
            }
        }
    }
    LaunchedEffect(controller.resolved?.url) {
        controller.locked = false
        controller.playbackStarted = false
        if (!controller.fullscreen) controller.poke()
        controller.poll()
    }
    PlaybackWatchdog(exo, controller.stalled, controller.stats.startup > 0, controller.current) { controller.onStalled() }
    val playerView = LocalView.current
    DisposableEffect(controller.playing) {
        playerView.keepScreenOn = controller.playing
        onDispose { playerView.keepScreenOn = false }
    }
    LaunchedEffect(controller.locked, cfg.orientation) {
        if (controller.locked) activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
    val videoAspect = displayAspect(controller.videoW, controller.videoH, exo.videoSize.pixelWidthHeightRatio)
    LaunchedEffect(controller.videoW, controller.videoH, enhReady, enhOut, enhSession) {
        val out = enhOut
        if (!enhReady || controller.videoW <= 0 || controller.videoH <= 0 || out == null || !out.isValid) return@LaunchedEffect
        val cur = enhSession
        if (cur != null && enhSize.first == controller.videoW && enhSize.second == controller.videoH) {
            if (enhBound !== out) {
                try {
                    cur.setOutputSurface(out, MediaEnhance.options(controller.videoW, controller.videoH), MediaEnhance.frames())
                    enhBound = out
                } catch (e: Exception) {
                    AppLog.d("enh rebind fail ${e.message}")
                }
            }
            return@LaunchedEffect
        }
        enhSession = null
        enhBound = null
        MediaEnhance.open(context, controller.videoW, controller.videoH) { s ->
            if (s == null || !out.isValid) {
                try {
                    s?.release()
                } catch (_: Exception) {
                }
                return@open
            }
            try {
                cur?.release()
            } catch (_: Exception) {
            }
            enhSession = s
            enhSize = controller.videoW to controller.videoH
            try {
                exo.setVideoSurface(s.getInputSurface())
                s.setOutputSurface(out, MediaEnhance.options(controller.videoW, controller.videoH), MediaEnhance.frames())
                enhBound = out
                AppLog.d("enh on ${controller.videoW}x$controller.videoH")
            } catch (e: Exception) {
                AppLog.d("enh attach fail ${e.message}")
                try {
                    s.release()
                } catch (_: Exception) {
                }
                if (enhSession === s) enhSession = null
            }
        }
    }
    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onCues(cues: List<Cue>) {
                controller.onCues(cues)
            }
        }
        exo.addListener(l)
        onDispose { exo.removeListener(l) }
    }
    var previewPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var previewAt by remember { mutableStateOf(0L) }
    DisposableEffect(controller.current.url) {
        try {
            previewPlayer = buildPreviewPlayer(context, controller.current)
        } catch (e: Exception) {
            AppLog.d("preview build fail ${e.message}")
        }
        onDispose {
            try {
                previewPlayer?.release()
            } catch (_: Exception) {
            }
            previewPlayer = null
        }
    }

    fun scrubTo(f: Float?) {
        val p = previewPlayer ?: return
        try {
            if (f == null) {
                p.setScrubbingModeEnabled(false)
                return
            }
            val now = SystemClock.uptimeMillis()
            if (now - previewAt < 80) return
            previewAt = now
            p.setScrubbingModeEnabled(true)
            if (controller.durationMs > 0) p.seekTo((f * controller.durationMs).toLong())
        } catch (_: Exception) {
        }
    }
    val next = rememberNextUp(media, season, episode)
    val outro = outroWindow(controller.current.outro, controller.durationMs, next != null)
    // ahead of pill since scrape takes few seconds, not before first frame or it competes with segment this episode loads
    val warmNext = controller.stats.startup > 0 && outro != null && controller.positionMs >= outro.first - PREFETCH_LEAD_MS
    LaunchedEffect(warmNext, next?.season, next?.episode) {
        val up = next ?: return@LaunchedEffect
        if (!warmNext) return@LaunchedEffect
        AppLog.d("next prefetch s${up.season}e${up.episode}")
        Resolve.prefetch(media, up.season, up.episode)
    }

    @Composable
    fun stage(
        seekInset: androidx.compose.ui.unit.Dp,
        fsUi: Boolean,
        seekBar: Boolean = fsUi,
        shiftPx: () -> Float = { 0f },
        videoShiftPx: () -> Float = shiftPx,
        sheetZoneTopPx: () -> Float = { Float.MAX_VALUE },
        onSheetDrag: (Float) -> Unit = {},
        onSheetDragEnd: (Float) -> Unit = {},
        titleBelow: Boolean = false,
        lockButton: Boolean = true,
        rotateButton: Boolean = false, onRotate: () -> Unit = {},
        subStyle: Pair<Float, Float>? = null,
        subTopPx: Float? = null,
        subBg: Float = 0.80f,
        onFullscreen: () -> Unit = { controller.toggleFullscreen() },
        maxVideoH: androidx.compose.ui.unit.Dp? = null,
        topPad: androidx.compose.ui.unit.Dp? = null,
        settingsBottom: androidx.compose.ui.unit.Dp = 0.dp,
        hostedSettings: Boolean = false,
    ) {
        val canSubs = LiveSubs.enabled || controller.current.subs.isNotEmpty() || controller.subs.osTrack != null ||
            controller.subs.aiSubUrl != null || controller.embedNames.any { it != "und" }
        // one texture view source, seek card sizes it by aspect and swipe hands it exact rect
        val previewSlot: @Composable (Modifier) -> Unit = { mod ->
            AndroidView(
                factory = { ctx -> TextureView(ctx).also { previewPlayer?.setVideoTextureView(it) } },
                onRelease = { previewPlayer?.clearVideoTextureView(it) },
                modifier = mod,
            )
        }
        CompositionLocalProvider(
            LocalPlayerChrome provides PlayerChrome(
                controlsAlpha = controlsOn,
                torrentStage = controller.torrentStage,
                torrentStarted = controller.playbackStarted,
                torrentRetrying = controller.torrentRetrying,
                resolvingProviders = controller.resolvingProviders,
            ),
        ) {
            PlayerStage(StageSpec(
                title = if (season.isNotEmpty() && episode.isNotEmpty()) "$title · S$season E$episode" else title,
                fullscreen = fsUi, seekBar = seekBar,
                isPlaying = controller.playing,
                stalled = controller.stalled,
                positionMs = controller.positionMs,
                durationMs = controller.durationMs,
                intro = controller.current.intro, recap = controller.current.recap, dubs = controller.current.dubs,
                outro = outro,
                onNextEpisode = next?.let { up -> { onEpisode(up.season, up.episode) } },
                currentDub = controller.current.dub, onPickDub = controller::playDub,
                subs = textTrackLabels(controller.latestTracks),
                currentSub = selectedTextLabel(controller.latestTracks),
                subsOff = controller.subs.subsOff,
                onPickSub = controller.subs::pick,
                providers = providerChoices(controller.resolvedFormats, controller.current.url, controller::playSource),
                qualities = q.rungs, quality = q.current, qualityNow = controller.nowLabel, onPickQuality = { pickQuality(exo, q.group, it) },
                mode = if (zoomable) fillMode else 0,
                safe = if (zoomable) hasSafe else false,
                onMode = { fillMode = it },
                speed = controller.speed, onPickSpeed = controller::setSpeed,
                bufferedMs = controller.bufferedMs, paneH = maxVideoH, settingsBottom = settingsBottom,
                settingsOpen = if (hostedSettings) controller.settingsOpen else null,
                onSettingsOpenChange = { controller.settingsOpen = it },
                controlsVisible = controller.controls && !Pip.inPip,
                flash = controller.speedNote,
                swipeHud = controller.swipeHud,
                seekMark = controller.seekMark,
                seekInset = seekInset,
                topPad = topPad,
                shiftPx = shiftPx,
                videoShiftPx = videoShiftPx,
                sheetZoneTopPx = sheetZoneTopPx,
                onSheetDrag = onSheetDrag,
                onSheetDragEnd = onSheetDragEnd,
                titleBelow = titleBelow,
                lockButton = lockButton,
                sidebarOpen = controller.episodesOpen,
                rotateButton = rotateButton, onRotate = onRotate,
                locked = controller.locked,
                subsOn = !controller.subs.subsOff,
                canSubs = canSubs,
                muted = controller.muted,
                onScrub = ::scrubTo,
                preview = { mod -> previewSlot(mod.aspectRatio(videoAspect.coerceIn(1.1f, 2.4f))) },
                onBack = onBack,
                onToggleMute = {
                    controller.muted = !controller.muted
                    exo.volume = if (controller.muted) 0f else 1f
                    controller.poke()
                },
                onVolumeKey = controller::onVolumeKey,
                onEpisodes = controller::toggleEpisodes,
                canEpisodes = media.kind != "movie",
                onFullscreen = onFullscreen,
                onTogglePlay = controller::togglePlay,
                onToggleLock = {
                    controller.locked = !controller.locked
                    if (controller.locked) controller.controls = false
                    else {
                        if (controller.fullscreen && orientListener.lastZone == 0) controller.toggleFullscreen()
                        else if (!controller.fullscreen) activity?.requestedOrientation = baseOrientation
                        controller.poke()
                    }
                },
                onSeek = controller::seekTo, onKeySeek = controller::accSeek,
                onSkipIntro = controller::skipIntro,
                onInteract = controller::poke,
                onZoneTap = controller::handleZone,
                onToggleSubs = {
                    if (canSubs) {
                        controller.subs.toggle()
                    } else {
                        Toast.makeText(context, R.string.player_no_subs, Toast.LENGTH_SHORT).show()
                    }
                    controller.poke()
                },
                onSwipe = controller::onSwipe,
                onSwipeEnd = controller::onSwipeEnd,
                video = { mod ->
                    CompositionLocalProvider(LocalVideoPreview provides previewSlot, LocalBitmapSubs provides controller.subBitmap) {
                        PlayerVideo(
                            exo = exo, enhSession = enhSession, videoAspect = videoAspect, maxVideoH = maxVideoH,
                            mode = if (zoomable) fillMode else 0,
                            cutL = cutL, cutR = cutR,
                            onSafe = { hasSafe = it },
                            onNear = { nearFill = it },
                            subCues = controller.subCues,
                            subStyle = subStyle,
                            subTopPx = subTopPx,
                            subBgAlpha = subBg,
                            glow = !controller.episodesOpen,
                            onEnhSurface = { enhOut = it
                                if (it == null) enhBound = null },
                            modifier = mod,
                        )
                    }
                },
            ))
        }
    }
    val wide = cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val tablet = cfg.screenWidthDp >= 840
    Box(Modifier.fillMaxSize()) {
        if (settings.on(Settings.AUTOPLAY, true)) {
            NextUpHost(exo, media, season, episode, onEpisode, Settings.nextSeconds(settings.choice(Settings.NEXT_COUNT, 1)))
        }
        if (Pip.inPip) {
            stage(0.dp, false)
        } else if (tablet || wide) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val sideW = minOf(320.dp, maxWidth * 0.36f)
                val openW by animateDpAsState(
                    if (controller.episodesOpen && !tablet) sideW else 0.dp,
                    tween(220),
                    label = "episodes",
                )
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        PlayerWide(
                            media, season, episode, overview, videoAspect, controller.fullscreen, tablet,
                            onEpisode, onOpenTitle,
                        ) { inset, style ->
                            stage(inset, controller.fullscreen, seekBar = true, subStyle = style, subBg = subBg)
                        }
                    }
                    Box(Modifier.width(openW).fillMaxHeight().clipToBounds().background(Color.Black)) {
                        if (openW > 0.dp) {
                            Box(
                                Modifier.fillMaxSize().windowInsetsPadding(
                                    WindowInsets.systemBars.union(WindowInsets.displayCutout)
                                        .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Right),
                                ),
                            ) {
                                EpisodesSidebar(
                                    detail = controller.episodesDetail,
                                    season = season,
                                    episode = episode,
                                    onClose = { controller.episodesOpen = false },
                                    onEpisode = { s, e ->
                                        if (!episodeSwitch) {
                                            episodeSwitch = true
                                            controller.episodesOpen = false
                                            resumeScope.launch {
                                                delay(220)
                                                onEpisode(s, e)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val portraitW = minOf(cfg.screenWidthDp, cfg.screenHeightDp).toFloat()
            val portraitH = maxOf(cfg.screenWidthDp, cfg.screenHeightDp).toFloat()
            val stageH = (portraitW / videoAspect.coerceIn(0.4f, 16f / 9f)).dp
                .coerceAtMost((portraitH * 0.6f).dp)
            val density = LocalDensity.current
            AnimatedVisibility(visible = true, enter = fadeIn()) {
                BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                    val restTop = statusTop + stageH
                    val panelH = (maxHeight - restTop).coerceAtLeast(0.dp)
                    val panelPx = with(density) { panelH.toPx() }
                    val restPx = with(density) { restTop.toPx() }

                    val flingPx = with(density) { 125.dp.toPx() }
                    val snap = tween<Float>(240)
                    val sheet = remember(panelPx) {
                        AnchoredDraggableState(
                            initialValue = if (keepTheater) panelPx else 0f,
                            positionalThreshold = { it * 0.5f },
                            velocityThreshold = { flingPx },
                            snapAnimationSpec = snap,
                            decayAnimationSpec = exponentialDecay(),
                        )
                    }
                    LaunchedEffect(panelPx) {
                        sheet.updateAnchors(DraggableAnchors { 0f at 0f
                            panelPx at panelPx })
                    }
                    val scope = rememberCoroutineScope()
                    val sheetJob = remember(sheet) { arrayOfNulls<Job>(1) }

                    fun sheetShift() = panelPx - (sheet.offset.takeUnless { it.isNaN() } ?: (if (keepTheater) panelPx else 0f))

                    fun glide(target: Float) {
                        sheetJob[0]?.cancel()
                        sheetJob[0] = scope.launch { sheet.animateTo(target, snap) }
                    }
                    val panelTop = remember { floatArrayOf(0f) }
                    val downY = remember { floatArrayOf(Float.MAX_VALUE) }
                    val headerBottom = remember { floatArrayOf(Float.MAX_VALUE) }

                    fun inHeader() = !sheetLocked && downY[0] < headerBottom[0]
                    val nested = remember(sheet) {
                        object : NestedScrollConnection {
                            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                                if (available.y >= 0f || sheet.offset <= 0f || sheet.isAnimationRunning || !inHeader()) return Offset.Zero
                                return Offset(0f, sheet.dispatchRawDelta(available.y))
                            }

                            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                                if (available.y <= 0f || sheet.isAnimationRunning || !inHeader()) return Offset.Zero
                                return Offset(0f, sheet.dispatchRawDelta(available.y))
                            }

                            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                                val o = sheet.offset
                                if (!o.isNaN() && !sheet.isAnimationRunning && inHeader()) {
                                    glide(if (available.y > flingPx || o > panelPx / 2f) panelPx else 0f)
                                }
                                return Velocity(0f, available.y)
                            }
                        }
                    }
                    val theater by remember(sheet) {
                        derivedStateOf {
                            val o = sheet.offset
                            if (o.isNaN()) keepTheater else o >= panelPx - 0.5f
                        }
                    }
                    val sheetProg by remember(sheet, panelPx) {
                        derivedStateOf {
                            val o = sheet.offset.takeUnless { it.isNaN() } ?: (if (keepTheater) panelPx else 0f)
                            if (panelPx <= 0f) 0f else (o / panelPx).coerceIn(0f, 1f)
                        }
                    }

                    fun reopen() = glide(0f)

                    fun settleSheet(v: Float) {
                        val o = sheet.offset
                        if (o.isNaN()) return
                        glide(if (v < -flingPx || o < panelPx / 2f) 0f else panelPx)
                    }
                    LaunchedEffect(theater) { keepTheater = theater }
                    LaunchedEffect(sheetProg > 0.5f, controller.controls) { controller.fullscreenBars(sheetProg > 0.5f && !controller.controls) }
                    BackHandler(theater, ::reopen)
                    val stageTop = statusTop * (1f - sheetProg)
                    val stageHpx = with(density) { (maxHeight - stageTop).toPx() }
                    val videoCap = stageH + (maxHeight - stageH) * sheetProg
                    val videoHpx = minOf(
                        with(density) { (portraitW / videoAspect.coerceAtLeast(0.1f)).dp.toPx() },
                        with(density) { videoCap.toPx() },
                    )
                    val letterbox = ((stageHpx - videoHpx) / 2f).coerceAtLeast(0f)
                    val subPx = maxOf(
                        videoHpx * Settings.SUBS_BASE_FRACTION,
                        with(density) { (if (theater) 15.dp else 13.dp).toPx() },
                    ) * subSize
                    val subStyle = subPx to
                        if (theater) {
                            0f
                        } else {
                            -with(density) { (panelH / 2 + 14.dp).toPx() }
                        }
                    val subTopPx = if (theater) {
                        letterbox + videoHpx + with(density) { 6.dp.toPx() }
                    } else {
                        null
                    }
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().padding(top = stageTop)) {
                            stage(
                                navBottom * sheetProg, theater,
                                topPad = statusTop * sheetProg,
                                hostedSettings = true,
                                shiftPx = { sheetShift() },
                                maxVideoH = videoCap,
                                videoShiftPx = { playerVideoShift(sheetShift(), stageHpx, videoHpx) },
                                onSheetDrag = { dy -> sheetJob[0]?.cancel()
                                    sheet.dispatchRawDelta(dy) },
                                onSheetDragEnd = ::settleSheet,
                                sheetZoneTopPx = {
                                    if (theater) {
                                        (stageHpx - with(density) { 120.dp.toPx() })
                                            .coerceAtLeast(stageHpx - letterbox)
                                    } else {
                                        Float.MAX_VALUE
                                    }
                                },
                                titleBelow = theater,
                                lockButton = false,
                                rotateButton = theater, onRotate = { controller.toggleFullscreen() },
                                subStyle = subStyle,
                                subTopPx = subTopPx,
                                subBg = subBg,
                                onFullscreen = {
                                    if (theater) reopen() else { controller.toggleFullscreen() }
                                },
                            )
                        }
                        Box(
                            Modifier.offset {
                                val o = sheet.offset.takeUnless { it.isNaN() }
                                    ?: (if (keepTheater) panelPx else 0f)
                                IntOffset(0, (restPx + o).roundToInt())
                            }.fillMaxWidth().height(panelH)
                                .onGloballyPositioned { panelTop[0] = it.positionInWindow().y }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val down = awaitPointerEvent(PointerEventPass.Initial)
                                                .changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                                            if (down != null) downY[0] = panelTop[0] + down.position.y
                                        }
                                    }
                                }
                                .nestedScroll(nested),
                        ) {
                            PlayerPanel(
                                media = media, season = season, episode = episode,
                                overview = overview, onEpisode = onEpisode, onOpenTitle = onOpenTitle,
                                onHeaderBottom = { headerBottom[0] = it },
                                onSheetLock = { sheetLocked = it },
                                onDownload = {
                                    val job = PhantomDownload.build(
                                        media = media,
                                        season = season,
                                        episode = episode,
                                        stream = controller.current,
                                        headers = mediaHeaders(controller.current),
                                        height = q.current,
                                        durationMs = controller.durationMs,
                                        formats = controller.resolvedFormats,
                                    )
                                    if (job == null || !PhantomDownload.send(context, job)) {
                                        if (!PhantomDownload.isInstalled(context)) {
                                            showInstallDialog = true
                                        } else {
                                            Toast.makeText(
                                                context,
                                                R.string.player_download_needs_update,
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    } else {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.player_download_opening),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                            )
                        }
                        if (controller.settingsOpen) {
                            PlayerSettingsMenu(
                                SettingsMenu(
                                    topPad = 0.dp,
                                    qualities = q.rungs, quality = q.current, qualityNow = controller.nowLabel,
                                    onPickQuality = { pickQuality(exo, q.group, it) },
                                    speed = controller.speed,
                                    onPickSpeed = controller::setSpeed,
                                    dubs = controller.current.dubs, current = controller.current.dub,
                                    onPick = controller::playDub,
                                    subs = textTrackLabels(controller.latestTracks),
                                    currentSub = selectedTextLabel(controller.latestTracks),
                                    subsOff = controller.subs.subsOff,
                                    onPickSub = controller.subs::pick,
                                    providers = providerChoices(
                                        controller.resolvedFormats, controller.current.url, controller::playSource,
                                    ),
                                    onDismiss = { controller.settingsOpen = false },
                                    bottomPad = navBottom,
                                ),
                            )
                        }
                    }
                }
            }
        }
        if (!Pip.inPip) PlayerFailedOverlay(controller.showFailed, controller.offline, { controller.netResume("tap") }, onBack)
    }
    if (showInstallDialog) {
        PhantomInstallDialog(
            onInstall = {
                showInstallDialog = false
                PhantomDownload.install(context)
            },
            onDismiss = { showInstallDialog = false },
        )
    }
}
