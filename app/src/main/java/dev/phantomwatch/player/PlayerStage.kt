package dev.phantomwatch.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.Dub
import dev.phantomwatch.provider.TorrentStage
import dev.phantomwatch.ui.Cyan
import dev.phantomwatch.ui.Lilita
import dev.phantomwatch.ui.Slate200
import dev.phantomwatch.ui.WorkSans
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ZoneTap { Left, Center, Right }

// one full stage width of horizontal swipe covers this much runtime
private const val SEEK_SWIPE_MS = 90_000f

enum class SeekSide { Left, Right }

data class SeekMark(val side: SeekSide, val total: Int)

fun playerClock(ms: Long): String {
    val s = (ms / 1000).toInt().coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
data class StageSpec(
    val title: String,
    val fullscreen: Boolean,
    val seekBar: Boolean = fullscreen,
    val isPlaying: Boolean,
    val stalled: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val intro: LongRange? = null,
    val recap: LongRange? = null,
    val onSkipIntro: () -> Unit = {},
    val outro: LongRange? = null,
    val onNextEpisode: (() -> Unit)? = null,
    val dubs: List<Dub> = emptyList(),
    val currentDub: String? = null,
    val onPickDub: (Dub) -> Unit = {},
    val subs: List<String> = emptyList(),
    val currentSub: String? = null,
    val subsOff: Boolean = false,
    val onPickSub: (String?) -> Unit = {},
    val providers: List<ProviderChoice> = emptyList(),
    val qualities: List<Rung> = emptyList(),
    val quality: Int = 0,
    val qualityNow: String? = null,
    val onPickQuality: (Int) -> Unit = {},
    val mode: Int = 0,
    val safe: Boolean = false,
    val onMode: (Int) -> Unit = {},
    val speed: Float = 1f,
    val onPickSpeed: (Float) -> Unit = {},
    val bufferedMs: Long,
    val controlsVisible: Boolean,
    val flash: String?,
    val swipeHud: SwipeHud? = null,
    val seekMark: SeekMark?,
    val seekInset: Dp = 0.dp,
    val topPad: Dp? = null,
    val paneH: Dp? = null,
    val settingsBottom: Dp = 0.dp,
    val settingsOpen: Boolean? = null,
    val onSettingsOpenChange: (Boolean) -> Unit = {},
    val shiftPx: () -> Float = { 0f },
    val videoShiftPx: () -> Float = shiftPx,
    val sheetZoneTopPx: () -> Float = { Float.MAX_VALUE },
    val onSheetDrag: (Float) -> Unit = {},
    val onSheetDragEnd: (Float) -> Unit = {},
    val titleBelow: Boolean = false,
    val lockButton: Boolean = true,
    val sidebarOpen: Boolean = false,
    val rotateButton: Boolean = false,
    val locked: Boolean,
    val subsOn: Boolean,
    val canSubs: Boolean,
    val canSettings: Boolean = true,
    val muted: Boolean = false,
    val showSpinner: Boolean = true,
    val onScrub: (Float?) -> Unit = {},
    val preview: (@Composable (Modifier) -> Unit)? = null,
    val onBack: () -> Unit,
    val onToggleMute: () -> Unit = {},
    val onVolumeKey: (Int) -> Unit = {},
    val onEpisodes: () -> Unit = {},
    val canEpisodes: Boolean = false,
    val onFullscreen: () -> Unit,
    val onTogglePlay: () -> Unit,
    val onToggleLock: () -> Unit,
    val onRotate: () -> Unit = {},
    val onSeek: (Float) -> Unit,
    val onKeySeek: ((SeekSide) -> Unit)? = null,
    val onInteract: () -> Unit,
    val onZoneTap: (ZoneTap) -> Unit,
    val onToggleSubs: () -> Unit,
    val onSwipe: (Boolean, Float) -> Unit,
    val onSwipeEnd: () -> Unit,
    val video: @Composable (Modifier) -> Unit,
)

internal class StageState {
    var headerH by mutableFloatStateOf(0f)
    var ownSettings by mutableStateOf(false)
    var seekSwipe by mutableStateOf<Float?>(null)
    var scrubbing by mutableStateOf(false)
    var swipeShown by mutableStateOf(0f)
    var seekHold by mutableStateOf<Float?>(null)
    var seekBack by mutableStateOf<Long?>(null)
    var seekBackJob by mutableStateOf<Job?>(null)
    val pinch = intArrayOf(0)
    var longStall by mutableStateOf(false)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlayerStage(spec: StageSpec) {
    with(spec) {
        val st = remember { StageState() }
        val chromeState = LocalPlayerChrome.current
        val controlsEnabled = chromeState.controlsEnabled
        val controlsAlpha = chromeState.controlsAlpha
        val zone = rememberUpdatedState(sheetZoneTopPx)
        val settings = settingsOpen ?: st.ownSettings
        val hostedSettings = settingsOpen != null

        fun setSettings(open: Boolean) {
            if (!hostedSettings) st.ownSettings = open
            onSettingsOpenChange(open)
        }
        val keys = onKeySeek
        val at = StageAt(intro, recap, outro, durationMs, positionMs)
        val stageFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (keys != null) stageFocus.requestFocus() }
        val cfg = LocalConfiguration.current
        val landscapePhone = cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            cfg.smallestScreenWidthDp < 600
        val portrait = cfg.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        val atEdge = fullscreen || landscapePhone
        val ctrlIcon = if (landscapePhone) 24.dp else 20.dp
        val ctrlBox = if (landscapePhone) 56.dp else 48.dp
        val ctrlGap = if (landscapePhone) 6.dp else 0.dp
        val clockSize = if (landscapePhone) 13.sp else 11.sp
        val topInset = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
        val edgePx = with(LocalDensity.current) { (if (atEdge) topInset else 0.dp).toPx() }
        // one bottom inset, never two: caller lift and atEdge must not stack
        val navPad = if (atEdge) WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding() else 0.dp
        val bottomPad = if (sidebarOpen) 0.dp else navPad
        val edgeSides = (if (atEdge) WindowInsets.navigationBarsIgnoringVisibility else WindowInsets(0))
            .union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
        val liveMode = rememberUpdatedState(mode)
        val liveSafe = rememberUpdatedState(safe)
        val livePos = rememberUpdatedState(positionMs)
        val liveDur = rememberUpdatedState(durationMs)
        val liveControls = rememberUpdatedState(controlsVisible)
        // fraction swipe is previewing, null when finger is off picture
        // held after release so readout fades on frame finger left it on
        // frame kept up until picture lands on new position, seek moves clock at once but
        // decoder lags and old frame flashes in gap
        LaunchedEffect(st.seekHold) {
            val h = st.seekHold ?: return@LaunchedEffect
            val target = (h * liveDur.value).toLong()
            delay(200)
            repeat(20) { if (abs(livePos.value - target) > 900) delay(60) }
            if (st.seekHold == h) st.seekHold = null
        }
        val scope = rememberCoroutineScope()

        fun seekBarTo(f: Float) {
            if (durationMs > 0) st.seekBack = positionMs
            st.seekBackJob?.cancel()
            st.seekBackJob = scope.launch {
                delay(4000)
                st.seekBack = null
            }
            onSeek(f)
        }

        fun endSeekSwipe() {
            val f = st.seekSwipe
            st.seekSwipe = null
            onScrub(null)
            if (f != null) {
                st.seekHold = f
                seekBarTo(f)
            }
        }
        // second finger makes st.pinch, first finger drag would seek under it or change brightness

        fun dropSeekSwipe() {
            st.seekSwipe = null
            onScrub(null)
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitPointerEvent(PointerEventPass.Initial).changes.count { it.pressed }
                            if (down > 1) {
                                st.pinch[0] = 1
                                if (st.seekSwipe != null) dropSeekSwipe()
                            } else if (down == 0) {
                                st.pinch[0] = 0
                            }
                        }
                    }
                }
                .pointerInput(locked) {
                    var startSide = 0
                    var accX = 0f
                    var accY = 0f
                    var vertical = false
                    var horizontal = false
                    var seekFrom = 0f
                    var sheetZone = false
                    var seekZone = false
                    var fromEdge = false
                    val vel = VelocityTracker()
                    detectDragGestures(
                        onDragStart = {
                            val mid = size.width / 2f
                            val dead = 40.dp.toPx()
                            fromEdge = it.y < edgePx
                            startSide = when {
                                fromEdge -> 0
                                it.x < mid - dead -> 1
                                it.x > mid + dead -> 2
                                else -> 0
                            }
                            accX = 0f
                            accY = 0f
                            vertical = false
                            horizontal = false
                            seekFrom = if (liveDur.value > 0) {
                                (livePos.value.toFloat() / liveDur.value).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            sheetZone = !fromEdge && it.y >= zone.value()
                            // seek bar and button row own their own gestures, a horizontal drag
                            // starting there must not also become a picture seek
                            seekZone = liveControls.value && !fromEdge && it.y >= size.height - (
                                8.dp.toPx() + maxOf(seekInset, bottomPad).toPx() +
                                    (if (seekBar) 24.dp.toPx() else 12.dp.toPx()) + ctrlBox.toPx()
                            )
                            vel.resetTracking()
                        },
                        onDragEnd = {
                            if (st.pinch[0] != 0) {
                                dropSeekSwipe()
                                onSwipeEnd()
                            } else if (sheetZone) onSheetDragEnd(vel.calculateVelocity().y)
                            else if (horizontal) endSeekSwipe()
                            else if (vertical) onSwipeEnd()
                        },
                        onDragCancel = {
                            if (st.pinch[0] != 0) {
                                dropSeekSwipe()
                                onSwipeEnd()
                            } else if (sheetZone) onSheetDragEnd(0f)
                            else if (horizontal) endSeekSwipe()
                            else if (vertical) onSwipeEnd()
                        },
                        onDrag = { change, drag ->
                            if (!fromEdge) {
                                if (sheetZone) {
                                    vel.addPointerInputChange(change)
                                    change.consume()
                                    onSheetDrag(drag.y)
                                } else if (!seekZone && !locked && st.pinch[0] == 0) {
                                    accX += drag.x
                                    accY += drag.y
                                    if (!vertical && !horizontal) {
                                        if (abs(accY) > abs(accX) * 1.5f && abs(accY) > 24f) {
                                            vertical = true
                                        } else if (abs(accX) > abs(accY) * 1.5f && abs(accX) > 24f) {
                                            horizontal = true
                                        }
                                    }
                                    if (vertical && startSide != 0) {
                                        change.consume()
                                        onSwipe(startSide == 1, drag.y)
                                    } else if (horizontal) {
                                        change.consume()
                                        val dur = liveDur.value
                                        if (dur > 0) {
                                            // full stage width is fixed span, predictable at any length
                                            val span = size.width.toFloat().coerceAtLeast(1f)
                                            val f = (seekFrom + accX / span * SEEK_SWIPE_MS / dur).coerceIn(0f, 1f)
                                            st.seekSwipe = f
                                            st.swipeShown = f
                                            onScrub(f)
                                        }
                                    }
                                }
                            }
                        },
                    )
                }
                .then(if (landscapePhone && !locked) Modifier.pinchZoom({ liveMode.value }, { liveSafe.value }, onMode) else Modifier)
                .focusRequester(stageFocus)
                .focusTarget()
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.VolumeUp || e.key == Key.VolumeDown || e.key == Key.VolumeMute)) {
                        if (e.key == Key.VolumeMute) onToggleMute() else onVolumeKey(if (e.key == Key.VolumeUp) 1 else -1)
                        return@onPreviewKeyEvent true
                    }
                    if (keys == null || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    onInteract()
                    when {
                        e.key == Key.Escape && settings -> {
                            setSettings(false)
                            true
                        }
                        settings || locked -> false
                        e.key == Key.DirectionLeft -> {
                            keys(SeekSide.Left)
                            true
                        }
                        e.key == Key.DirectionRight -> {
                            keys(SeekSide.Right)
                            true
                        }
                        e.key == Key.M -> {
                            onToggleMute()
                            true
                        }
                        e.key == Key.F -> {
                            onFullscreen()
                            true
                        }
                        e.key == Key.N && at.inOutro -> {
                            onNextEpisode?.invoke()
                            true
                        }
                        e.key == Key.S && at.inIntro -> {
                            onSkipIntro()
                            true
                        }
                        else -> false
                    }
                }
                .onKeyEvent { e ->
                    if (keys == null || settings || locked || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.Spacebar, Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                            onInteract()
                            onTogglePlay()
                            true
                        }
                        else -> false
                    }
                },
        ) {
            val seeking = st.seekSwipe != null || st.seekHold != null
            Box(Modifier.zIndex(if (seeking) 1f else 0f)) {
                CompositionLocalProvider(LocalSeekSwipe provides (st.seekSwipe ?: st.seekHold)) {
                    video(Modifier.fillMaxSize().offset { IntOffset(0, -(videoShiftPx() / 2f).roundToInt()) })
                }
            }
            // frame painted by video, only place that knows where st.pinch zoom put picture,
            // this layer is bar and clock
            AnimatedVisibility(
                visible = st.seekSwipe != null,
                enter = fadeIn(tween(120, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(220, easing = FastOutSlowInEasing)),
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().zIndex(2f),
            ) {
                val at = (st.swipeShown * liveDur.value).toLong()
                // bar keeps shape its mode rests on, chrome bar above button row in fullscreen,
                // slim edge bar everywhere else
                Column(
                    Modifier.fillMaxWidth()
                        .offset { IntOffset(0, -shiftPx().roundToInt()) }
                        .then(
                            if (fullscreen) {
                                Modifier.padding(horizontal = 16.dp)
                                    .padding(bottom = 8.dp + maxOf(seekInset, bottomPad))
                            } else {
                                Modifier.padding(bottom = maxOf(seekInset, bottomPad))
                            },
                        )
                        .windowInsetsPadding(edgeSides),
                ) {
                    Text(
                        playerClock(at),
                        color = Color.White, fontSize = 16.sp, fontFamily = WorkSans, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.6f))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                    PlayerSeekBar(
                        positionMs = at,
                        durationMs = liveDur.value,
                        bufferedMs = bufferedMs,
                        slim = !fullscreen,
                        // stage owns finger, bar here is readout and must not take it
                        locked = true,
                        thumb = fullscreen,
                        onSeek = {},
                        onInteract = {},
                        onScrub = {},
                        preview = null,
                    )
                    // button row sits under bar in chrome, its height keeps bar on line it always
                    // sits on rather than dropping to edge
                    if (fullscreen) Spacer(Modifier.height(ctrlBox))
                }
            }
            Row(Modifier.fillMaxSize()) {
                ZoneTap.entries.forEach { side ->
                    Box(
                        Modifier.weight(1f).fillMaxSize()
                            .focusProperties { canFocus = false }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onZoneTap(side) },
                            ),
                    )
                }
            }
            LaunchedEffect(stalled) {
                if (stalled) {
                    delay(3000)
                    st.longStall = true
                } else {
                    st.longStall = false
                }
            }
            val chrome = controlsVisible && !locked && swipeHud == null && st.seekSwipe == null
            val controlAlpha = 0.4f + 0.6f * controlsAlpha.coerceIn(0f, 1f)
            val controlTint = Color.White.copy(alpha = controlAlpha)
            AnimatedVisibility(
                visible = chrome,
                enter = fadeIn(tween(250, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(250, easing = FastOutSlowInEasing)),
            ) {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
                            .offset { IntOffset(0, st.headerH.roundToInt()) },
                    )
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .offset { IntOffset(0, -shiftPx().roundToInt()) }
                            .padding(horizontal = 16.dp).padding(bottom = 8.dp + maxOf(seekInset, bottomPad))
                            .windowInsetsPadding(edgeSides),
                    ) {
                        if (seekBar) {
                            PlayerSeekBar(
                                positionMs = positionMs,
                                durationMs = durationMs,
                                bufferedMs = bufferedMs,
                                slim = false,
                                locked = locked || !controlsEnabled,
                                thumb = true,
                                onSeek = ::seekBarTo,
                                onInteract = onInteract,
                                onScrub = { f -> st.scrubbing = f != null
                                    onScrub(f) },
                                preview = preview,
                                modifier = Modifier.zIndex(1f),
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ctrlGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${playerClock(positionMs)} / ${playerClock(durationMs)}",
                                color = Slate200.copy(alpha = controlAlpha),
                                fontSize = clockSize, fontFamily = WorkSans,
                                modifier = Modifier.weight(1f),
                            )
                            if (fullscreen && landscapePhone && canEpisodes) {
                                Row(
                                    Modifier.height(ctrlBox).widthIn(min = ctrlBox)
                                        .clip(RoundedCornerShape(28.dp))
                                        .focusRing(RoundedCornerShape(28.dp)).clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = ripple(color = Color.White.copy(alpha = 0.22f)),
                                            enabled = controlsEnabled,
                                        ) { onEpisodes() }
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        stringResource(R.string.player_episodes_short),
                                        color = controlTint, fontSize = 12.sp, fontFamily = WorkSans,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        painterResource(R.drawable.ic_episodes),
                                        contentDescription = stringResource(R.string.player_episodes),
                                        tint = controlTint, modifier = Modifier.size(ctrlIcon),
                                    )
                                }
                            }
                            Box(
                                Modifier.size(ctrlBox).clip(CircleShape).focusRing().clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(color = Color.White.copy(alpha = 0.22f)),
                                    enabled = controlsEnabled,
                                ) { onToggleMute() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on),
                                    contentDescription = if (muted) stringResource(R.string.player_unmute) else stringResource(R.string.player_mute),
                                    tint = controlTint, modifier = Modifier.size(ctrlIcon),
                                )
                            }
                            Box(
                                Modifier.size(ctrlBox).clip(CircleShape).focusRing().clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(color = Color.White.copy(alpha = 0.22f)),
                                    enabled = controlsEnabled,
                                ) { onFullscreen() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(if (fullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
                                    contentDescription =
                                        if (fullscreen) stringResource(R.string.player_exit_fullscreen) else stringResource(R.string.player_enter_fullscreen),
                                    tint = controlTint, modifier = Modifier.size(ctrlIcon),
                                )
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = chrome && !stalled && !st.scrubbing,
                enter = fadeIn(tween(250, easing = FastOutSlowInEasing)) + scaleIn(
                    tween(300, easing = FastOutSlowInEasing), initialScale = 0.85f,
                ),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.9f),
                modifier = Modifier.offset { IntOffset(0, -(videoShiftPx() / 2f).roundToInt()) },
            ) {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f))
                            .focusRing().clickable { onTogglePlay() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isPlaying) {
                            Icon(painterResource(R.drawable.ic_pause), contentDescription = stringResource(R.string.player_pause), tint = Color.White,
                                modifier = Modifier.size(26.dp),)
                        } else {
                            Icon(painterResource(R.drawable.ic_play), contentDescription = stringResource(R.string.common_play), tint = Color.White,
                                modifier = Modifier.size(30.dp),)
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = fullscreen && lockButton && !sidebarOpen && controlsVisible && swipeHud == null,
                enter = fadeIn(tween(250, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(250, easing = FastOutSlowInEasing)),
                modifier = Modifier.align(Alignment.CenterStart)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(start = 8.dp),
            ) {
                Box(
                    Modifier.size(44.dp).focusRing().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onToggleLock() },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(if (locked) R.drawable.ic_lock else R.drawable.ic_unlock),
                        contentDescription = if (locked) stringResource(R.string.player_locked) else stringResource(R.string.player_unlocked),
                        tint = Color.White, modifier = Modifier.size(20.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = fullscreen && rotateButton && controlsVisible && swipeHud == null,
                enter = fadeIn(tween(250, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(250, easing = FastOutSlowInEasing)),
                modifier = Modifier.align(Alignment.CenterEnd)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(end = 8.dp),
            ) {
                Box(
                    Modifier.size(44.dp).focusRing().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onRotate() },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_rotate_screen),
                        contentDescription = stringResource(R.string.player_rotate_landscape),
                        tint = Color.White, modifier = Modifier.size(20.dp),
                    )
                }
            }
            // first in child order would sit under scrim Box
            AnimatedVisibility(
                visible = chrome,
                enter = fadeIn(tween(250, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(150, easing = FastOutSlowInEasing)),
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { st.headerH = it.size.height.toFloat() }
                        .then(
                            when {
                                topPad != null -> Modifier.padding(top = topPad)
                                landscapePhone -> Modifier
                                    .padding(top = (topInset - 12.dp).coerceAtLeast(0.dp))
                                    .windowInsetsPadding(WindowInsets.displayCutout)
                                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                                atEdge -> Modifier
                                    .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                                    .windowInsetsPadding(WindowInsets.displayCutout)
                                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                                else -> Modifier
                            },
                        ),
                ) {
                    PlayerTopBar(
                        title = title,
                        fullscreen = fullscreen,
                        titleBelow = titleBelow,
                        canSettings = canSettings,
                        topGap = if (landscapePhone) 2.dp else 8.dp,
                        large = fullscreen && seekBar && !titleBelow && LocalConfiguration.current.smallestScreenWidthDp >= 600,
                        subsOn = subsOn,
                        canSubs = canSubs,
                        settingsOn = settings,
                        onSettings = {
                            setSettings(!settings)
                            onInteract()
                            AppLog.d(if (!settings) "settings open" else "settings close")
                        },
                        onBack = onBack,
                        onFullscreen = onFullscreen,
                        onToggleSubs = onToggleSubs,
                    )
                }
            }
            if (!seekBar || (!controlsVisible && !fullscreen)) {
                PlayerSeekBar(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    bufferedMs = bufferedMs,
                    slim = !controlsVisible,
                    locked = locked,
                    thumb = false,
                    onSeek = ::seekBarTo,
                    onInteract = { if (controlsVisible) onInteract() },
                    onScrub = onScrub,
                    preview = preview,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .offset { IntOffset(0, -shiftPx().roundToInt()) }
                        .padding(bottom = maxOf(seekInset, bottomPad))
                        .windowInsetsPadding(edgeSides),
                )
            }
            if (flash != null) {
                Text(
                    flash, color = Color.White, fontSize = 16.sp, fontFamily = WorkSans, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = maxHeight / 8)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            val hud = swipeHud
            var lastHud by remember { mutableStateOf<SwipeHud?>(null) }
            LaunchedEffect(hud) { if (hud != null) lastHud = hud }
            val shownHud = hud ?: lastHud
            val hudW = if (portrait) minOf(maxWidth * 0.5f, 180.dp) else minOf(maxWidth * 0.62f, 220.dp)
            AnimatedVisibility(
                visible = hud != null,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = (topPad ?: if (atEdge) topInset else 0.dp) + 12.dp),
            ) {
                shownHud?.let { SwipeHudPill(it, Modifier.width(hudW)) }
            }
            val mark = seekMark
            var lastMark by remember { mutableStateOf<SeekMark?>(null) }
            LaunchedEffect(mark) { if (mark != null) lastMark = mark }
            val shown = mark ?: lastMark
            AnimatedVisibility(
                visible = mark != null,
                enter = fadeIn(tween(120)) + scaleIn(tween(160), initialScale = 0.9f),
                exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.94f),
                modifier = Modifier.offset { IntOffset(0, -(videoShiftPx() / 2f).roundToInt()) },
            ) {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = if (shown?.side == SeekSide.Left) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    Box(Modifier.fillMaxWidth(0.5f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        shown?.let { SeekHud(it.side == SeekSide.Left, it.total) }
                    }
                }
            }
            LaunchedEffect(at.inOutro) { if (at.inOutro) AppLog.d("outro pill on ${positionMs / 1000}s") }
            val pillLift by animateDpAsState(
                targetValue = if (controlsVisible) 16.dp + ctrlBox + if (seekBar) 24.dp else 0.dp else 16.dp,
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                label = "skipPillLift",
            )
            if (at.inIntro || at.inOutro) {
                PlayerPill(
                    text = stringResource(pillText(at.inRecap, at.inIntro)),
                    compact = portrait && !fullscreen,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .offset { IntOffset(0, -shiftPx().roundToInt()) }
                        .padding(end = 16.dp, bottom = maxOf(seekInset, bottomPad) + pillLift)
                        .windowInsetsPadding(edgeSides),
                ) { if (at.inIntro || at.inRecap) onSkipIntro() else onNextEpisode?.invoke() }
            }
            st.seekBack?.let { back ->
                if (durationMs > 0) {
                    PlayerPill(
                        text = stringResource(R.string.player_seek_back),
                        icon = R.drawable.ic_revert,
                        iconBefore = true,
                        iconSize = 16.dp,
                        compact = portrait && !fullscreen,
                        modifier = Modifier.align(Alignment.BottomEnd)
                            .offset { IntOffset(0, -shiftPx().roundToInt()) }
                            .padding(end = 16.dp, bottom = maxOf(seekInset, bottomPad) + pillLift)
                            .windowInsetsPadding(edgeSides),
                    ) {
                        st.seekBackJob?.cancel()
                        st.seekBack = null
                        onSeek(back.toFloat() / durationMs)
                    }
                }
            }
            AnimatedVisibility(
                visible = stalled && showSpinner,
                enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(220, easing = FastOutSlowInEasing)),
                modifier = Modifier.fillMaxSize().offset { IntOffset(0, -(videoShiftPx() / 2f).roundToInt()) },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (chromeState.torrentStarted) {
                        if (st.longStall) {
                            CircularProgressIndicator(color = Cyan, modifier = Modifier.size(48.dp))
                        }
                    } else {
                        PlayerLoader(
                            torrentStageMessage(
                                chromeState.torrentStage,
                                chromeState.torrentRetrying,
                                chromeState.resolvingProviders,
                            ) ?: stringResource(R.string.player_buffering_stream),
                        )
                    }
                }
            }
            if (settings && !hostedSettings) {
                PlayerSettingsMenu(
                    SettingsMenu(
                        topPad = with(LocalDensity.current) { st.headerH.toDp() } + 4.dp,
                        paneH = paneH,
                        qualities = qualities,
                        quality = quality,
                        qualityNow = qualityNow,
                        onPickQuality = onPickQuality,
                        speed = speed,
                        onPickSpeed = onPickSpeed,
                        dubs = dubs,
                        current = currentDub,
                        onPick = onPickDub,
                        subs = subs,
                        currentSub = currentSub,
                        subsOff = subsOff,
                        onPickSub = onPickSub,
                        providers = providers,
                        onDismiss = { setSettings(false) },
                        bottomPad = settingsBottom,
                    ),
                )
            }
        }
    }
}
