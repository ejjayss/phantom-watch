package dev.phantomwatch.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import dev.phantomwatch.R
import dev.phantomwatch.social.Social
import dev.phantomwatch.social.StatsCodec
import dev.phantomwatch.ui.Bg
import dev.phantomwatch.ui.ReactionArt
import dev.phantomwatch.ui.ReactionFiles
import dev.phantomwatch.ui.Slate300
import dev.phantomwatch.ui.WorkSans
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private object ScreenOrigin : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ) = IntOffset.Zero
}

private val QuintOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val PillSlot = 40.dp
private val PillWidth = PillSlot * ReactionFiles.size + 2.dp * (ReactionFiles.size - 1) + 20.dp
private val PillHeight = 56.dp

@Composable
internal fun ThumbButton(
    stats: Social.Stats, size: Dp,
    onVote: (Int) -> Unit,
    tint: Color = Slate300,
) {
    val selected = stats.mine == Social.LIKE
    val reaction = ReactionFiles.getOrNull(stats.mine - Social.REACTION)
    val picker = remember { ReactionPickerState() }
    val label = stringResource(R.string.player_react)
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .onGloballyPositioned { picker.anchor = it }
                    .reactionGesture(picker, stats.mine, onVote)
                    .semantics {
                        role = Role.Button
                        contentDescription = label
                        onClick(label) {
                            if (stats.mine >= Social.REACTION) onVote(stats.mine) else picker.open = true
                            true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                ThumbArtwork(reaction, selected, size, tint)
            }
        }
        val rect = picker.anchor?.boundsInWindow()
        if (picker.open && rect != null) {
            ReactionPill(
                anchor = rect,
                hover = picker.hover,
                onLayout = { picker.pillRect = it },
                onPick = { index ->
                    picker.open = false
                    picker.hover = null
                    onVote(Social.reactionValue(index))
                },
                onDismiss = {
                    picker.open = false
                    picker.hover = null
                },
            )
        }
    }
}

@Composable
internal fun InlineReactions(stats: Social.Stats, size: Dp, onClick: () -> Unit = {}) {
    val label = stringResource(R.string.player_reactions)
    val desc = if (stats.reactionTotal > 0) "$label ${stats.reactionTotal}" else label
    val files = when {
        stats.reactionCounts.isNotEmpty() -> StatsCodec.topReactions(stats.reactionCounts)
            .mapNotNull { ReactionFiles.getOrNull(it - Social.REACTION) }
        stats.mine in Social.REACTION..8 ->
            listOfNotNull(ReactionFiles.getOrNull(stats.mine - Social.REACTION))
        else -> emptyList()
    }
    val total = stats.reactionTotal
    val interaction = remember { MutableInteractionSource() }
    val tap = if (files.isEmpty()) {
        Modifier
    } else {
        Modifier.clickable(interactionSource = interaction, indication = null) { onClick() }
            .semantics {
                role = Role.Button
                contentDescription = desc
            }
    }
    Row(tap, verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(
            targetState = files to total,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.82f)) togetherWith
                    (fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.92f))
            },
            label = "reactions-preview",
        ) { (faces, count) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((-7).dp),
            ) {
                faces.forEach { file ->
                    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                        // disc is panel bg, overlap reads as gap between faces
                        ReactionArt(file, size, static = true, disc = Bg)
                    }
                }
                if (count > 0) {
                    Text(
                        compactCount(count),
                        color = Slate300,
                        fontSize = 16.sp,
                        fontFamily = WorkSans,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 9.dp),
                    )
                }
            }
        }
    }
}

internal class ReactionPickerState {
    var anchor by mutableStateOf<LayoutCoordinates?>(null)
    var open by mutableStateOf(false)
    var hover by mutableStateOf<Int?>(null)
    var pillRect by mutableStateOf<Rect?>(null)
}

internal fun Modifier.reactionGesture(
    picker: ReactionPickerState,
    mine: Int,
    onVote: (Int) -> Unit,
) = pointerInput(mine) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var timedOut = false
        val upChange = try {
            withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
        } catch (_: PointerEventTimeoutCancellationException) {
            timedOut = true
            null
        }
        if (upChange != null) {
            if (mine >= Social.REACTION) onVote(mine) else picker.open = true
            return@awaitEachGesture
        }
        if (!timedOut) return@awaitEachGesture
        down.consume()
        picker.open = true
        try {
            drag(down.id) { change ->
                if (!change.isConsumed) {
                    val pos = picker.anchor?.localToWindow(change.position)
                    picker.hover = pillSlot(pos, picker.pillRect)
                }
            }
        } finally {
            val slot = picker.hover
            picker.hover = null
            picker.pillRect = null
            if (slot != null) {
                picker.open = false
                onVote(Social.reactionValue(slot))
            }
        }
    }
}

@Composable
private fun ThumbArtwork(reaction: String?, selected: Boolean, size: Dp, tint: Color) {
    val pop = remember { Animatable(1f) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        if (!loaded) {
            loaded = true
            return@LaunchedEffect
        }
        if (selected) {
            pop.snapTo(1.32f)
            pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
        }
    }
    AnimatedContent(
        targetState = reaction,
        transitionSpec = {
            (fadeIn(tween(160)) + scaleIn(tween(220), initialScale = 0.72f)) togetherWith
                (fadeOut(tween(100)) + scaleOut(tween(140), targetScale = 0.82f))
        },
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size + 4.dp),
        label = "reaction",
    ) { target ->
        if (target != null) {
            ReactionArt(target, size + 4.dp, static = true)
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_react),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.requiredSize(size + 2.dp).graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                },
            )
        }
    }
}

internal fun pillSlot(pos: Offset?, rect: Rect?): Int? {
    if (pos == null || rect == null || rect.width <= 0f) return null
    if (pos.x < rect.left - 8f || pos.x > rect.right + 8f) return null
    if (pos.y < rect.top - 32f || pos.y > rect.bottom + 32f) return null
    val n = ReactionFiles.size
    return ((pos.x - rect.left) / (rect.width / n)).toInt().coerceIn(0, n - 1)
}

@Composable
internal fun ReactionPill(
    anchor: Rect,
    hover: Int?,
    onLayout: (Rect) -> Unit,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(140), label = "pill")
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var localHover by remember { mutableStateOf<Int?>(null) }
    val active = localHover ?: hover
    LaunchedEffect(active) {
        if (active != null) runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    Popup(
        popupPositionProvider = ScreenOrigin,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, clippingEnabled = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val left = with(density) { (anchor.center.x - PillWidth.toPx() / 2).toDp() }
                .coerceIn(8.dp, (maxWidth - PillWidth - 8.dp).coerceAtLeast(8.dp))
            val top = with(density) { (anchor.top - PillHeight.toPx() - 10.dp.toPx()).toDp() }
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            )
            ReactionSlots(
                state = ReactionSlotState(active, alpha, left, top),
                onLayout = onLayout,
                onHover = { localHover = it },
                onPick = onPick,
            )
        }
    }
}

private data class ReactionSlotState(val active: Int?, val alpha: Float, val left: Dp, val top: Dp)

@Composable
private fun ReactionSlots(
    state: ReactionSlotState,
    onLayout: (Rect) -> Unit,
    onHover: (Int?) -> Unit,
    onPick: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.offset(x = state.left, y = state.top)
            .graphicsLayer { this.alpha = state.alpha }
            .shadow(10.dp, RoundedCornerShape(30.dp))
            .background(Color(0xFF37373D), RoundedCornerShape(30.dp))
            .pointerInput(ReactionFiles.size) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        onHover(when (event.type) {
                            PointerEventType.Move, PointerEventType.Enter -> {
                                val x = event.changes.first().position.x
                                (x / (size.width.toFloat() / ReactionFiles.size)).toInt()
                                    .coerceIn(0, ReactionFiles.size - 1)
                            }
                            PointerEventType.Exit, PointerEventType.Release -> null
                            else -> state.active
                        })
                    }
                }
            }
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .onGloballyPositioned {
                onLayout(Rect(it.positionInWindow(), Size(it.size.width.toFloat(), it.size.height.toFloat())))
            },
    ) {
        ReactionFiles.forEachIndexed { i, file ->
            PillSlotView(file, state.active == i, i * 30) { onPick(i) }
        }
    }
}

@Composable
private fun PillSlotView(file: String, focused: Boolean, delayMs: Int, onPick: () -> Unit) {
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        pop.animateTo(1f, tween(150, easing = QuintOut))
    }
    val fade by animateFloatAsState(
        if (focused) 1f else 0f,
        spring(dampingRatio = 0.8f, stiffness = 500f),
        label = "slot",
    )
    Box(
        Modifier.zIndex(if (focused) 1f else 0f).size(PillSlot).graphicsLayer {
            val s = pop.value * (1f + fade * 0.3f)
            scaleX = s
            scaleY = s
            alpha = pop.value
        }
            .clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onPick),
        contentAlignment = Alignment.Center,
    ) { ReactionArt(file, 34.dp, playing = focused) }
}
