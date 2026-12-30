package dev.phantomwatch.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.phantomwatch.R
import dev.phantomwatch.social.DevMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private object OriginAtZero : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ) = IntOffset.Zero
}

@Composable
internal fun DevMessageActionsHost(actions: DevMessageActions) {
    actions.spotlight?.let { (msg, anchor) ->
        DevMessageSpotlight(
            params = SpotlightParams(
                msg = msg,
                mine = msg.sender == actions.me,
                anchor = anchor,
                bottomInset = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues()
                    .calculateBottomPadding(),
                canEdit = msg.sender == actions.me && msg.id > 0 && msg.image == null,
                canDelete = msg.sender == actions.me,
            ),
            actions = SpotlightActions(
                onPick = { index -> actions.onReact(msg, index)
                    actions.onDismiss() },
                onReply = { actions.onDismiss()
                    actions.onReply(msg) },
                onCopy = { actions.onDismiss()
                    actions.onCopy(msg) },
                onEdit = { actions.onDismiss()
                    actions.onEdit(msg) },
                onDelete = { actions.onDismiss()
                    actions.onDeleteAsk(msg) },
                onDismiss = actions.onDismiss,
            ),
        )
    }
    actions.deleteTarget?.let { msg ->
        ConfirmDialog(
            title = stringResource(R.string.dev_chat_delete_title),
            body = stringResource(R.string.dev_chat_delete_body),
            cancel = stringResource(R.string.common_cancel),
            confirm = stringResource(R.string.common_delete),
            onCancel = { actions.onDeleteAsk(null) },
            onConfirm = {
                actions.onDeleteAsk(null)
                actions.onDelete(msg)
            },
        )
    }
}

internal data class DevMessageActions(
    val spotlight: Pair<DevMessage, Pair<Offset, IntSize>>?,
    val me: String?,
    val deleteTarget: DevMessage?,
    val onDismiss: () -> Unit,
    val onReact: (DevMessage, Int) -> Unit,
    val onReply: (DevMessage) -> Unit,
    val onCopy: (DevMessage) -> Unit,
    val onEdit: (DevMessage) -> Unit,
    val onDeleteAsk: (DevMessage?) -> Unit,
    val onDelete: (DevMessage) -> Unit,
)

internal data class SpotlightParams(
    val msg: DevMessage,
    val mine: Boolean,
    val anchor: Pair<Offset, IntSize>,
    val bottomInset: androidx.compose.ui.unit.Dp,
    val canEdit: Boolean,
    val canDelete: Boolean,
)

internal data class SpotlightActions(
    val onPick: (Int) -> Unit,
    val onReply: () -> Unit,
    val onCopy: () -> Unit,
    val onEdit: () -> Unit,
    val onDelete: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
internal fun DevMessageSpotlight(params: SpotlightParams, actions: SpotlightActions) {
    var shown by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            delay(140)
            actions.onDismiss()
        }
    }
    LaunchedEffect(Unit) { shown = true }
    val dim by animateFloatAsState(if (shown && !closing) 0.93f else 0f, tween(180), label = "devDim")
    val menuIn by animateFloatAsState(if (shown && !closing) 1f else 0f, tween(200, delayMillis = 150), label = "devMenu")
    val out by animateFloatAsState(if (closing) 0f else 1f, tween(140), label = "devOut")
    Popup(
        popupPositionProvider = OriginAtZero,
        onDismissRequest = { close() },
        properties = PopupProperties(focusable = true, clippingEnabled = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { close() },
                    ),
            )
            SpotlightStack(
                params,
                actions,
                SpotlightFx(menuIn, out, constraints.maxHeight) { close() },
            )
        }
    }
}

internal data class SpotlightFx(
    val menuIn: Float,
    val out: Float,
    val screenPx: Int,
    val close: () -> Unit,
)

@Composable
private fun SpotlightStack(params: SpotlightParams, actions: SpotlightActions, fx: SpotlightFx) {
    val density = LocalDensity.current
    val navBottomPx = with(density) { params.bottomInset.toPx() }
    val pad = with(density) { 8.dp.toPx() }
    val bubbleTop = with(density) { params.anchor.first.y.toDp() }
    val pillH = 56.dp
    val gap = 8.dp
    val stackTop = (bubbleTop - gap - pillH).coerceAtLeast(0.dp)
    var shiftY by remember { mutableStateOf(0.dp) }
    val side = if (params.mine) Arrangement.End else Arrangement.Start
    Column(
        Modifier.wrapContentHeight(unbounded = true)
            .offset(y = stackTop + shiftY)
            .graphicsLayer { alpha = fx.out },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = side) {
            DevReactionPill(onPick = { i ->
                actions.onPick(i)
                fx.close()
            })
        }
        Spacer(Modifier.height(gap))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = side) {
            DevBubbleCopy(params.msg, params.mine)
        }
        Spacer(Modifier.height(gap))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                .onGloballyPositioned { c ->
                    val bottom = c.boundsInRoot().bottom
                    val maxY = fx.screenPx - navBottomPx - pad
                    if (bottom > maxY) shiftY -= with(density) { (bottom - maxY).toDp() }
                },
            horizontalArrangement = side,
        ) {
            SpotlightMenu(params, actions, fx)
        }
    }
}

@Composable
private fun SpotlightMenu(params: SpotlightParams, actions: SpotlightActions, fx: SpotlightFx) {
    Column(
        Modifier.width(IntrinsicSize.Max)
            .wrapContentHeight(unbounded = true)
            .graphicsLayer { alpha = fx.menuIn }
            .shadow(20.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF2F3136))
            .padding(vertical = 4.dp),
    ) {
        ActionRow(painterResource(R.drawable.ic_reply), stringResource(R.string.dev_chat_act_reply), Color.White, 0) {
            fx.close()
            actions.onReply()
        }
        ActionRow(painterResource(R.drawable.ic_copy), stringResource(R.string.dev_chat_act_copy), Color.White, 1) {
            fx.close()
            actions.onCopy()
        }
        if (params.canEdit) {
            ActionRow(painterResource(R.drawable.ic_edit), stringResource(R.string.dev_chat_act_edit), Slate200, 2) {
                fx.close()
                actions.onEdit()
            }
        }
        if (params.canDelete) {
            ActionRow(dev.phantomwatch.ui.settings.trashPainter(), stringResource(R.string.dev_chat_act_delete), Color(0xFFFF6B60), 3) {
                fx.close()
                actions.onDelete()
            }
        }
    }
}

@Composable
private fun DevReactionPill(onPick: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .shadow(10.dp, RoundedCornerShape(30.dp))
            .background(Color(0xFF37373D), RoundedCornerShape(30.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        ReactionFiles.forEachIndexed { i, file ->
            var pop by remember { mutableStateOf(0f) }
            val scale by animateFloatAsState(
                pop,
                spring(dampingRatio = 0.6f, stiffness = 500f),
                label = "devPop$i",
            )
            LaunchedEffect(Unit) {
                delay(i * 24L)
                pop = 1f
            }
            Box(
                Modifier.size(40.dp).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.clip(CircleShape).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onPick(i) },
                ),
                contentAlignment = Alignment.Center,
            ) {
                ReactionArt(file, 34.dp)
            }
        }
    }
}

@Composable
private fun DevBubbleCopy(msg: DevMessage, mine: Boolean) {
    val hasImage = msg.image != null || msg.localImage != null
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .shadow(2.dp, shape)
            .clip(shape)
            .background(
                when {
                    hasImage -> Color(0xFF1B1D21)
                    mine -> DevChatCyan
                    else -> DevChatIn
                },
            )
            .padding(
                start = if (hasImage) 4.dp else 14.dp,
                end = if (hasImage) 4.dp else 14.dp,
                top = if (hasImage) 4.dp else 10.dp,
                bottom = if (hasImage) 4.dp else 10.dp,
            ),
    ) {
        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
            if (hasImage) DevPhoto(msg.image, msg.localImage, msg.imageW, msg.imageH)
            if (msg.body.isNotEmpty()) {
                if (hasImage) Spacer(Modifier.height(6.dp))
                Text(
                    msg.body,
                    color = if (hasImage) Color(0xFFE8EAED) else if (mine) Color.Black else Color(0xFFE8EAED),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
        }
    }
}

@Composable
private fun ActionRow(icon: Painter, label: String, tint: Color, index: Int, onClick: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index * 45L)
        shown = true
    }
    val t by animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "row$index")
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .graphicsLayer {
                alpha = t
                scaleX = 0.88f + 0.12f * t
                scaleY = 0.88f + 0.12f * t
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(14.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
