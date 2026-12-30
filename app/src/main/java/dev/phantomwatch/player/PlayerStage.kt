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
import androidx.compose.foundation.layout.BoxScope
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
@Composable
fun PlayerStage(spec: StageSpec) {
    val st = remember { StageState() }
    val m = rememberStageMetrics(spec, st)
    StageRoot(spec, st, m)
}

private fun stageKeysOff(m: StageMetrics, locked: Boolean, e: androidx.compose.ui.input.key.KeyEvent): Boolean =
    m.keys == null || m.settings || locked || e.type != KeyEventType.KeyDown

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
@Suppress("LongMethod")
private fun StageRoot(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitPointerEvent(PointerEventPass.Initial).changes.count { it.pressed }
                            if (down > 1) {
                                st.pinch[0] = 1
                                if (st.seekSwipe != null) m.dropSeekSwipe()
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
                            fromEdge = it.y < m.edgePx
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
                            seekFrom = if (m.liveDur.value > 0) {
                                (m.livePos.value.toFloat() / m.liveDur.value).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            sheetZone = !fromEdge && it.y >= m.zone.value()
                            // seek bar and button row own their own gestures, a horizontal drag
                            // starting there must not also become a picture seek
                            seekZone = m.liveControls.value && !fromEdge && it.y >= size.height - (
                                8.dp.toPx() + maxOf(seekInset, m.bottomPad).toPx() +
                                    (if (seekBar) 24.dp.toPx() else 12.dp.toPx()) + m.ctrlBox.toPx()
                            )
                            vel.resetTracking()
                        },
                        onDragEnd = {
                            if (st.pinch[0] != 0) {
                                m.dropSeekSwipe()
                                onSwipeEnd()
                            } else if (sheetZone) onSheetDragEnd(vel.calculateVelocity().y)
                            else if (horizontal) m.endSeekSwipe()
                            else if (vertical) onSwipeEnd()
                        },
                        onDragCancel = {
                            if (st.pinch[0] != 0) {
                                m.dropSeekSwipe()
                                onSwipeEnd()
                            } else if (sheetZone) onSheetDragEnd(0f)
                            else if (horizontal) m.endSeekSwipe()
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
                                        val dur = m.liveDur.value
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
                .then(if (m.landscapePhone && !locked) Modifier.pinchZoom({ m.liveMode.value }, { m.liveSafe.value }, onMode) else Modifier)
                .focusRequester(m.stageFocus)
                .focusTarget()
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.VolumeUp || e.key == Key.VolumeDown || e.key == Key.VolumeMute)) {
                        if (e.key == Key.VolumeMute) onToggleMute() else onVolumeKey(if (e.key == Key.VolumeUp) 1 else -1)
                        return@onPreviewKeyEvent true
                    }
                    if (m.keys == null || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    onInteract()
                    when {
                        e.key == Key.Escape && m.settings -> {
                            m.setSettings(false)
                            true
                        }
                        m.settings || locked -> false
                        e.key == Key.DirectionLeft -> {
                            m.keys(SeekSide.Left)
                            true
                        }
                        e.key == Key.DirectionRight -> {
                            m.keys(SeekSide.Right)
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
                        e.key == Key.N && m.at.inOutro -> {
                            onNextEpisode?.invoke()
                            true
                        }
                        e.key == Key.S && m.at.inIntro -> {
                            onSkipIntro()
                            true
                        }
                        else -> false
                    }
                }
                .onKeyEvent { e ->
                    if (stageKeysOff(m, locked, e)) return@onKeyEvent false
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
            StageVideoLayer(spec, st, m)
            StageZoneTaps(spec)
            StageChromeBar(spec, st, m)
            StageCenterPlay(spec, st, m)
            StageLockButton(spec)
            StageRotateButton(spec)
            // first in child order would sit under scrim Box
            StageTopBar(spec, st, m)
            StageBottomSeekBar(spec, m)
            StageFlash(spec, maxHeight)
            StageSwipeHud(spec, m, maxWidth)
            StageSeekMark(spec)
            StagePills(spec, st, m)
            StageSpinner(spec, st, m)
            StageSettingsHost(spec, st, m)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageVideoLayer(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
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
            val previewAt = (st.swipeShown * m.liveDur.value).toLong()
            // bar keeps shape its mode rests on, chrome bar above button row in fullscreen,
            // slim edge bar everywhere else
            Column(
                Modifier.fillMaxWidth()
                    .offset { IntOffset(0, -shiftPx().roundToInt()) }
                    .then(
                        if (fullscreen) {
                            Modifier.padding(horizontal = 16.dp)
                                .padding(bottom = 8.dp + maxOf(seekInset, m.bottomPad))
                        } else {
                            Modifier.padding(bottom = maxOf(seekInset, m.bottomPad))
                        },
                    )
                    .windowInsetsPadding(m.edgeSides),
            ) {
                Text(
                    playerClock(previewAt),
                    color = Color.White, fontSize = 16.sp, fontFamily = WorkSans, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
                PlayerSeekBar(
                    positionMs = previewAt,
                    durationMs = m.liveDur.value,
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
                if (fullscreen) Spacer(Modifier.height(m.ctrlBox))
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageZoneTaps(spec: StageSpec) {
    with(spec) {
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
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageCenterPlay(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
        AnimatedVisibility(
            visible = m.chrome && !stalled && !st.scrubbing,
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
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageLockButton(spec: StageSpec) {
    with(spec) {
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
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageRotateButton(spec: StageSpec) {
    with(spec) {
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
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageTopBar(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
        AnimatedVisibility(
            visible = m.chrome,
            enter = fadeIn(tween(250, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(150, easing = FastOutSlowInEasing)),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .onGloballyPositioned { st.headerH = it.size.height.toFloat() }
                    .then(
                        when {
                            topPad != null -> Modifier.padding(top = topPad)
                            m.landscapePhone -> Modifier
                                .padding(top = (m.topInset - 12.dp).coerceAtLeast(0.dp))
                                .windowInsetsPadding(WindowInsets.displayCutout)
                                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                            m.atEdge -> Modifier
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
                    topGap = if (m.landscapePhone) 2.dp else 8.dp,
                    large = fullscreen && seekBar && !titleBelow && LocalConfiguration.current.smallestScreenWidthDp >= 600,
                    subsOn = subsOn,
                    canSubs = canSubs,
                    settingsOn = m.settings,
                    onSettings = {
                        m.setSettings(!m.settings)
                        onInteract()
                        AppLog.d(if (!m.settings) "settings open" else "settings close")
                    },
                    onBack = onBack,
                    onFullscreen = onFullscreen,
                    onToggleSubs = onToggleSubs,
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageBottomSeekBar(spec: StageSpec, m: StageMetrics) {
    with(spec) {
        if (!seekBar || (!controlsVisible && !fullscreen)) {
            PlayerSeekBar(
                positionMs = positionMs,
                durationMs = durationMs,
                bufferedMs = bufferedMs,
                slim = !controlsVisible,
                locked = locked,
                thumb = false,
                onSeek = m.seekBarTo,
                onInteract = { if (controlsVisible) onInteract() },
                onScrub = onScrub,
                preview = preview,
                modifier = Modifier.align(Alignment.BottomStart)
                    .offset { IntOffset(0, -shiftPx().roundToInt()) }
                    .padding(bottom = maxOf(seekInset, m.bottomPad))
                    .windowInsetsPadding(m.edgeSides),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageFlash(spec: StageSpec, maxHeight: Dp) {
    with(spec) {
        if (flash != null) {
            Text(
                flash, color = Color.White, fontSize = 16.sp, fontFamily = WorkSans, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = maxHeight / 8)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageSwipeHud(spec: StageSpec, m: StageMetrics, maxWidth: Dp) {
    with(spec) {
        val hud = swipeHud
        var lastHud by remember { mutableStateOf<SwipeHud?>(null) }
        LaunchedEffect(hud) { if (hud != null) lastHud = hud }
        val shownHud = hud ?: lastHud
        val hudW = if (m.portrait) minOf(maxWidth * 0.5f, 180.dp) else minOf(maxWidth * 0.62f, 220.dp)
        AnimatedVisibility(
            visible = hud != null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.TopCenter)
                .padding(top = (topPad ?: if (m.atEdge) m.topInset else 0.dp) + 12.dp),
        ) {
            shownHud?.let { SwipeHudPill(it, Modifier.width(hudW)) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageSeekMark(spec: StageSpec) {
    with(spec) {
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
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StagePills(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
        LaunchedEffect(m.at.inOutro) { if (m.at.inOutro) AppLog.d("outro pill on ${positionMs / 1000}s") }
        val pillLift by animateDpAsState(
            targetValue = if (controlsVisible) 16.dp + m.ctrlBox + if (seekBar) 24.dp else 0.dp else 16.dp,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "skipPillLift",
        )
        if (m.at.inIntro || m.at.inOutro) {
            PlayerPill(
                text = stringResource(pillText(m.at.inRecap, m.at.inIntro)),
                compact = m.portrait && !fullscreen,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .offset { IntOffset(0, -shiftPx().roundToInt()) }
                    .padding(end = 16.dp, bottom = maxOf(seekInset, m.bottomPad) + pillLift)
                    .windowInsetsPadding(m.edgeSides),
            ) { if (m.at.inIntro || m.at.inRecap) onSkipIntro() else onNextEpisode?.invoke() }
        }
        st.seekBack?.let { back ->
            if (durationMs > 0) {
                PlayerPill(
                    text = stringResource(R.string.player_seek_back),
                    icon = R.drawable.ic_revert,
                    iconBefore = true,
                    iconSize = 16.dp,
                    compact = m.portrait && !fullscreen,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .offset { IntOffset(0, -shiftPx().roundToInt()) }
                        .padding(end = 16.dp, bottom = maxOf(seekInset, m.bottomPad) + pillLift)
                        .windowInsetsPadding(m.edgeSides),
                ) {
                    st.seekBackJob?.cancel()
                    st.seekBack = null
                    onSeek(back.toFloat() / durationMs)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageSpinner(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
        AnimatedVisibility(
            visible = stalled && showSpinner,
            enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(220, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize().offset { IntOffset(0, -(videoShiftPx() / 2f).roundToInt()) },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (m.chromeState.torrentStarted) {
                    if (st.longStall) {
                        CircularProgressIndicator(color = Cyan, modifier = Modifier.size(48.dp))
                    }
                } else {
                    PlayerLoader(
                        torrentStageMessage(
                            m.chromeState.torrentStage,
                            m.chromeState.torrentRetrying,
                            m.chromeState.resolvingProviders,
                        ) ?: stringResource(R.string.player_buffering_stream),
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageSettingsHost(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
        if (m.settings && !m.hostedSettings) {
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
                    onDismiss = { m.setSettings(false) },
                    bottomPad = settingsBottom,
                ),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StageControlRow(spec: StageSpec, m: StageMetrics) {
    with(spec) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(m.ctrlGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${playerClock(positionMs)} / ${playerClock(durationMs)}",
                color = Slate200.copy(alpha = m.controlAlpha),
                fontSize = m.clockSize, fontFamily = WorkSans,
                modifier = Modifier.weight(1f),
            )
            if (fullscreen && m.landscapePhone && canEpisodes) {
                Row(
                    Modifier.height(m.ctrlBox).widthIn(min = m.ctrlBox)
                        .clip(RoundedCornerShape(28.dp))
                        .focusRing(RoundedCornerShape(28.dp)).clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = Color.White.copy(alpha = 0.22f)),
                            enabled = m.controlsEnabled,
                        ) { onEpisodes() }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        stringResource(R.string.player_episodes_short),
                        color = m.controlTint, fontSize = 12.sp, fontFamily = WorkSans,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        painterResource(R.drawable.ic_episodes),
                        contentDescription = stringResource(R.string.player_episodes),
                        tint = m.controlTint, modifier = Modifier.size(m.ctrlIcon),
                    )
                }
            }
            Box(
                Modifier.size(m.ctrlBox).clip(CircleShape).focusRing().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = Color.White.copy(alpha = 0.22f)),
                    enabled = m.controlsEnabled,
                ) { onToggleMute() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on),
                    contentDescription = if (muted) stringResource(R.string.player_unmute) else stringResource(R.string.player_mute),
                    tint = m.controlTint, modifier = Modifier.size(m.ctrlIcon),
                )
            }
            Box(
                Modifier.size(m.ctrlBox).clip(CircleShape).focusRing().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = Color.White.copy(alpha = 0.22f)),
                    enabled = m.controlsEnabled,
                ) { onFullscreen() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (fullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
                    contentDescription =
                        if (fullscreen) stringResource(R.string.player_exit_fullscreen) else stringResource(R.string.player_enter_fullscreen),
                    tint = m.controlTint, modifier = Modifier.size(m.ctrlIcon),
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageChromeBar(spec: StageSpec, st: StageState, m: StageMetrics) {
    with(spec) {
        LaunchedEffect(stalled) {
            if (stalled) {
                delay(3000)
                st.longStall = true
            } else {
                st.longStall = false
            }
        }
        val chrome = controlsVisible && !locked && swipeHud == null && st.seekSwipe == null
        val controlAlpha = 0.4f + 0.6f * m.controlsAlpha.coerceIn(0f, 1f)
        val controlTint = Color.White.copy(alpha = controlAlpha)
        AnimatedVisibility(
            visible = m.chrome,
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
                        .padding(horizontal = 16.dp).padding(bottom = 8.dp + maxOf(seekInset, m.bottomPad))
                        .windowInsetsPadding(m.edgeSides),
                ) {
                    if (seekBar) {
                        PlayerSeekBar(
                            positionMs = positionMs,
                            durationMs = durationMs,
                            bufferedMs = bufferedMs,
                            slim = false,
                            locked = locked || !m.controlsEnabled,
                            thumb = true,
                            onSeek = m.seekBarTo,
                            onInteract = onInteract,
                            onScrub = { f -> st.scrubbing = f != null
                                onScrub(f) },
                            preview = preview,
                            modifier = Modifier.zIndex(1f),
                        )
                    }
                    StageControlRow(spec, m)
                }
            }
        }
    }
}
