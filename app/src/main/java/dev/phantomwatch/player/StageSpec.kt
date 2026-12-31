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
import androidx.compose.runtime.State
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
import androidx.compose.ui.unit.TextUnit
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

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
    fun seekBarTo(spec: StageSpec, scope: CoroutineScope, f: Float) {
        if (spec.durationMs > 0) seekBack = spec.positionMs
        seekBackJob?.cancel()
        seekBackJob = scope.launch {
            delay(4000)
            seekBack = null
        }
        spec.onSeek(f)
    }

    fun endSeekSwipe(spec: StageSpec, scope: CoroutineScope) {
        val f = seekSwipe
        seekSwipe = null
        spec.onScrub(null)
        if (f != null) {
            seekHold = f
            seekBarTo(spec, scope, f)
        }
    }

    fun dropSeekSwipe(spec: StageSpec) {
        seekSwipe = null
        spec.onScrub(null)
    }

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

internal data class StageMetrics(
    val controlsEnabled: Boolean,
    val controlsAlpha: Float,
    val zone: State<() -> Float>,
    val settings: Boolean,
    val hostedSettings: Boolean,
    val keys: ((SeekSide) -> Unit)?,
    val at: StageAt,
    val stageFocus: FocusRequester,
    val landscapePhone: Boolean,
    val portrait: Boolean,
    val atEdge: Boolean,
    val ctrlIcon: Dp,
    val ctrlBox: Dp,
    val ctrlGap: Dp,
    val clockSize: TextUnit,
    val topInset: Dp,
    val edgePx: Float,
    val navPad: Dp,
    val bottomPad: Dp,
    val edgeSides: WindowInsets,
    val liveMode: State<Int>,
    val liveSafe: State<Boolean>,
    val livePos: State<Long>,
    val liveDur: State<Long>,
    val liveControls: State<Boolean>,
    val scope: CoroutineScope,
    val chromeState: PlayerChrome,
    val setSettings: (Boolean) -> Unit,
    val seekBarTo: (Float) -> Unit,
    val endSeekSwipe: () -> Unit,
    val dropSeekSwipe: () -> Unit,
    val chrome: Boolean,
    val controlAlpha: Float,
    val controlTint: Color,
)

internal data class StageLayout(
    val landscapePhone: Boolean,
    val portrait: Boolean,
    val atEdge: Boolean,
    val ctrlIcon: Dp,
    val ctrlBox: Dp,
    val ctrlGap: Dp,
    val clockSize: TextUnit,
)

internal data class StageInsets(
    val topInset: Dp,
    val edgePx: Float,
    val navPad: Dp,
    val bottomPad: Dp,
    val edgeSides: WindowInsets,
)

@Composable
internal fun stageLayout(spec: StageSpec): StageLayout {
    with(spec) {
        val cfg = LocalConfiguration.current
        val landscapePhone = cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            cfg.smallestScreenWidthDp < 600
        val portrait = cfg.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        return StageLayout(
            landscapePhone = landscapePhone,
            portrait = portrait,
            atEdge = fullscreen || landscapePhone,
            ctrlIcon = if (landscapePhone) 24.dp else 20.dp,
            ctrlBox = if (landscapePhone) 56.dp else 48.dp,
            ctrlGap = if (landscapePhone) 6.dp else 0.dp,
            clockSize = if (landscapePhone) 13.sp else 11.sp,
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun stageInsets(spec: StageSpec, atEdge: Boolean): StageInsets {
    with(spec) {
        val topInset = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
        val edgePx = with(LocalDensity.current) { (if (atEdge) topInset else 0.dp).toPx() }
        // one bottom inset, never two: caller lift and atEdge must not stack
        val navPad = if (atEdge) {
            WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
        } else 0.dp
        val edgeSides = (if (atEdge) WindowInsets.navigationBarsIgnoringVisibility else WindowInsets(0))
            .union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
        return StageInsets(
            topInset = topInset,
            edgePx = edgePx,
            navPad = navPad,
            bottomPad = if (sidebarOpen) 0.dp else navPad,
            edgeSides = edgeSides,
        )
    }
}

internal data class StageHandles(
    val chromeState: PlayerChrome,
    val controlsEnabled: Boolean,
    val controlsAlpha: Float,
    val zone: State<() -> Float>,
    val settings: Boolean,
    val hostedSettings: Boolean,
    val setSettings: (Boolean) -> Unit,
    val keys: ((SeekSide) -> Unit)?,
    val at: StageAt,
    val stageFocus: FocusRequester,
)

internal data class StageLive(
    val liveMode: State<Int>,
    val liveSafe: State<Boolean>,
    val livePos: State<Long>,
    val liveDur: State<Long>,
    val liveControls: State<Boolean>,
    val scope: CoroutineScope,
    val seekBarTo: (Float) -> Unit,
    val endSeekSwipe: () -> Unit,
    val dropSeekSwipe: () -> Unit,
)

@Composable
private fun rememberStageHandles(spec: StageSpec, st: StageState): StageHandles {
    with(spec) {
        val chromeState = LocalPlayerChrome.current
        val settings = settingsOpen ?: st.ownSettings
        val hostedSettings = settingsOpen != null
        val setSettings: (Boolean) -> Unit = { open ->
            if (!hostedSettings) st.ownSettings = open
            onSettingsOpenChange(open)
        }
        val keys = onKeySeek
        val stageFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (keys != null) stageFocus.requestFocus() }
        return StageHandles(
            chromeState = chromeState,
            controlsEnabled = chromeState.controlsEnabled,
            controlsAlpha = chromeState.controlsAlpha,
            zone = rememberUpdatedState(sheetZoneTopPx),
            settings = settings,
            hostedSettings = hostedSettings,
            setSettings = setSettings,
            keys = keys,
            at = StageAt(intro, recap, outro, durationMs, positionMs),
            stageFocus = stageFocus,
        )
    }
}

@Composable
private fun rememberStageLive(spec: StageSpec, st: StageState): StageLive {
    with(spec) {
        val livePos = rememberUpdatedState(positionMs)
        val liveDur = rememberUpdatedState(durationMs)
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
        return StageLive(
            liveMode = rememberUpdatedState(mode),
            liveSafe = rememberUpdatedState(safe),
            livePos = livePos,
            liveDur = liveDur,
            liveControls = rememberUpdatedState(controlsVisible),
            scope = scope,
            seekBarTo = { f -> st.seekBarTo(spec, scope, f) },
            endSeekSwipe = { st.endSeekSwipe(spec, scope) },
            dropSeekSwipe = { st.dropSeekSwipe(spec) },
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun rememberStageMetrics(spec: StageSpec, st: StageState): StageMetrics {
    with(spec) {
        val h = rememberStageHandles(spec, st)
        val live = rememberStageLive(spec, st)
        val lay = stageLayout(spec)
        val ins = stageInsets(spec, lay.atEdge)
        val controlAlpha = 0.4f + 0.6f * h.controlsAlpha.coerceIn(0f, 1f)
        return StageMetrics(
            controlsEnabled = h.controlsEnabled,
            controlsAlpha = h.controlsAlpha,
            zone = h.zone,
            settings = h.settings,
            hostedSettings = h.hostedSettings,
            keys = h.keys,
            at = h.at,
            stageFocus = h.stageFocus,
            landscapePhone = lay.landscapePhone,
            portrait = lay.portrait,
            atEdge = lay.atEdge,
            ctrlIcon = lay.ctrlIcon,
            ctrlBox = lay.ctrlBox,
            ctrlGap = lay.ctrlGap,
            clockSize = lay.clockSize,
            topInset = ins.topInset,
            edgePx = ins.edgePx,
            navPad = ins.navPad,
            bottomPad = ins.bottomPad,
            edgeSides = ins.edgeSides,
            liveMode = live.liveMode,
            liveSafe = live.liveSafe,
            livePos = live.livePos,
            liveDur = live.liveDur,
            liveControls = live.liveControls,
            scope = live.scope,
            chromeState = h.chromeState,
            setSettings = h.setSettings,
            seekBarTo = live.seekBarTo,
            endSeekSwipe = live.endSeekSwipe,
            dropSeekSwipe = live.dropSeekSwipe,
            chrome = controlsVisible && !locked && swipeHud == null && st.seekSwipe == null,
            controlAlpha = controlAlpha,
            controlTint = Color.White.copy(alpha = controlAlpha),
        )
    }
}
