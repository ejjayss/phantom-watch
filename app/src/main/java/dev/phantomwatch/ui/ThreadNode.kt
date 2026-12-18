package dev.phantomwatch.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.phantomwatch.R
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.social.Social

@Composable
internal fun ThreadNode(
    comment: Social.Comment,
    depth: Int,
    children: Map<Long, List<Social.Comment>>,
    expanded: Boolean,
    onToggleRoot: () -> Unit,
    actions: ThreadActions,
) {
    val kids = children[comment.id].orEmpty()
    val fold = remember { Animatable(if (expanded) 1f else 0f) }
    LaunchedEffect(expanded) {
        fold.animateTo(if (expanded) 1f else 0f, tween(if (expanded) 260 else 220, easing = FastOutSlowInEasing))
    }
    var nodeY by remember { mutableStateOf(0f) }
    val centers = remember { mutableStateMapOf<Long, Float>() }
    val density = LocalDensity.current
    Box(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { nodeY = it.positionInRoot().y },
    ) {
        Column(Modifier.fillMaxWidth()) {
            CommentRow(comment, depth, actions.reply, actions.actions, actions.vote, actions.onBadge)
            if (kids.isNotEmpty()) {
                val kidsContent: @Composable () -> Unit = {
                    Column {
                        kids.forEach { kid ->
                            Box(
                                Modifier.onGloballyPositioned { coords ->
                                    centers[kid.id] = coords.positionInRoot().y - nodeY +
                                        with(density) { (12.dp + avatarFor(depth + 1) / 2).toPx() }
                                },
                            ) {
                                ThreadNode(kid, depth + 1, children, expanded, onToggleRoot, actions)
                            }
                        }
                    }
                }
                if (depth == 0) {
                    AnimatedVisibility(
                        visible = expanded,
                        enter = fadeIn(tween(180)) + expandVertically(animationSpec = tween(260, easing = FastOutSlowInEasing)),
                        exit = fadeOut(tween(140)) + shrinkVertically(animationSpec = tween(220, easing = FastOutSlowInEasing)),
                    ) {
                        Box(Modifier.clipToBounds()) {
                            kidsContent()
                            val edge = (1f - fold.value) * 0.9f
                            if (edge > 0.01f) {
                                Box(
                                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(22.dp)
                                        .background(Brush.verticalGradient(listOf(SheetBg.copy(alpha = edge), SheetBg.copy(alpha = 0f)))),
                                )
                                Box(
                                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(22.dp)
                                        .background(Brush.verticalGradient(listOf(SheetBg.copy(alpha = 0f), SheetBg.copy(alpha = edge)))),
                                )
                            }
                        }
                    }
                    val total = descendantCount(comment.id, children)
                    val label = if (expanded) stringResource(R.string.comments_hide_replies)
                    else pluralStringResource(R.plurals.comments_show_replies, total, total)
                    ToggleRow(label, expanded, indentFor(depth + 1) + avatarFor(depth + 1) - 4.dp) { onToggleRoot() }
                } else {
                    kidsContent()
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (kids.isNotEmpty()) {
            Canvas(Modifier.matchParentSize()) {
                if (fold.value > 0.01f) {
                    val railX = (indentFor(depth) + avatarFor(depth) / 2).toPx()
                    val startY = (17.dp + avatarFor(depth)).toPx()
                    val ink = Color(0xFF3F3F3F)
                    val lastCy = centers[kids.last().id]
                    val r = radiusFor(depth).toPx()
                    val childLeft = indentFor(depth + 1).toPx()
                    val childAvatar = avatarFor(depth + 1).toPx()
                    if (lastCy != null) {
                        val endY = lastCy - r
                        var segStart = startY
                        for (kid in kids) {
                            val cy = centers[kid.id] ?: continue
                            if (railX in childLeft..childLeft + childAvatar) {
                                val segEnd = cy - childAvatar / 2 - 2.dp.toPx()
                                if (segEnd > segStart) {
                                    drawPath(
                                        Path().apply { moveTo(railX, segStart)
                                            lineTo(railX, segEnd) },
                                        ink.copy(alpha = fold.value),
                                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
                                    )
                                }
                                segStart = cy + childAvatar / 2 + 5.dp.toPx()
                            }
                        }
                        if (endY > segStart) {
                            drawPath(
                                Path().apply { moveTo(railX, segStart)
                                    lineTo(railX, endY) },
                                ink.copy(alpha = fold.value),
                                style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }
                    for (kid in kids) {
                        val cy = centers[kid.id] ?: continue
                        if (childLeft <= railX + r) continue
                        val branch = Path().apply {
                            moveTo(railX, cy - r)
                            arcTo(Rect(railX, cy - r * 2, railX + r * 2, cy), 180f, -90f, false)
                            lineTo(childLeft - 5.dp.toPx(), cy)
                        }
                        drawPath(branch, ink.copy(alpha = fold.value), style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
            }
        }
    }
}

internal data class RowMetrics(val indent: Dp, val avatar: Dp, val name: Int, val body: Int, val line: Int)

internal fun avatarFor(depth: Int): Dp = if (depth == 0) 34.dp else 28.dp

internal fun radiusFor(depth: Int): Dp = if (depth == 0) 19.dp else 12.dp

internal fun indentFor(depth: Int): Dp {
    var indent = 0.dp
    var center = avatarFor(0) / 2
    repeat(minOf(depth, 2)) {
        indent = center + radiusFor(it) + 5.dp
        center = indent + avatarFor(it + 1) / 2
    }
    return indent
}

internal fun descendantCount(id: Long, children: Map<Long, List<Social.Comment>>): Int =
    children[id].orEmpty().sumOf { 1 + descendantCount(it.id, children) }

internal fun metricsFor(depth: Int): RowMetrics =
    RowMetrics(indentFor(depth), avatarFor(depth), 12, if (depth == 0) 16 else 15, if (depth == 0) 22 else 20)

@Composable
private fun ToggleRow(text: String, expanded: Boolean, startPadding: Dp, onClick: () -> Unit) {
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "replies-chevron",
    )
    Row(
        Modifier.fillMaxWidth().padding(start = startPadding).heightIn(min = 30.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_chevron_down),
            contentDescription = null, tint = MetaInk,
            modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = rotation },
        )
        Spacer(Modifier.width(6.dp))
        Text(text, color = MetaInk, fontSize = 13.sp, fontFamily = WorkSans, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun CommentRow(
    c: Social.Comment,
    depth: Int,
    onReply: (Social.Comment) -> Unit,
    onActions: (Social.Comment) -> Unit,
    onVote: (Social.Comment, Int) -> Unit,
    onBadge: () -> Unit = {},
) {
    val metrics = metricsFor(depth)
    val isReply = depth > 0
    val actionsLabel = stringResource(R.string.comments_actions)
    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = if (c.pending) 0.55f else 1f }) {
        Row(
            Modifier.fillMaxWidth().padding(start = metrics.indent, top = 12.dp, bottom = 2.dp)
                .pointerInput(c) { detectTapGestures(onLongPress = { onActions(c) }) }
                .semantics {
                    onLongClick(actionsLabel) {
                        onActions(c)
                        true
                    }
                },
        ) {
            CommentAvatar(c, metrics.avatar)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).offset(y = (-8).dp)) {
                // font leading sits the comment content ~8dp below the avatar top; pull it up to hug the edge
                Row {
                    Text(
                        c.author, color = NameInk, fontSize = metrics.name.sp, fontFamily = WorkSans,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                    )
                    if (c.developer) {
                        Icon(
                            painter = painterResource(R.drawable.ic_developer_badge),
                            contentDescription = stringResource(R.string.comments_developer),
                            tint = Cyan,
                            modifier = Modifier.padding(start = 4.dp).size(16.dp).clickable { onBadge() }.align(Alignment.CenterVertically),
                        )
                    }
                    val ago = LocalAppContainer.current.social.ago(c.at)
                    if (ago.isNotEmpty()) {
                        Text(
                            stringResource(R.string.comments_time_dot, ago), color = MetaInk,
                            fontSize = 11.sp, fontFamily = WorkSans,
                            modifier = Modifier.alignByBaseline().padding(start = 9.dp),
                        )
                    }
                    if (c.edited) {
                        Text(
                            stringResource(R.string.comments_edited), color = MetaInk,
                            fontSize = 11.sp, fontFamily = WorkSans,
                            modifier = Modifier.alignByBaseline().padding(start = 4.dp),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                if (c.body.isNotBlank()) CommentBody(c.body, metrics.body, metrics.line)
                if (c.localImage != null) {
                    Spacer(Modifier.height(6.dp))
                    Image(
                        bitmap = c.localImage, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp)),
                    )
                } else {
                    c.image?.let { path ->
                        Spacer(Modifier.height(6.dp))
                        AsyncImage(
                            model = LocalAppContainer.current.social.imageUrl(path), contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp)),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                CommentFooter(c, onReply, onVote, showShare = !isReply)
            }
        }
    }
}

@Composable
private fun CommentBody(text: String, size: Int, line: Int, modifier: Modifier = Modifier) {
    val style = TextStyle(
        color = BodyInk, fontSize = size.sp, lineHeight = line.sp,
        fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
    )
    val match = remember(text) { Regex("^(@\\S+)(\\s+)([\\s\\S]+)$").find(text) }
    if (match == null) {
        Text(text, style = style, modifier = modifier)
    } else {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Cyan)) {
                    append(match.groupValues[1])
                }
                append(match.groupValues[2])
                append(match.groupValues[3])
            },
            style = style,
            modifier = modifier,
        )
    }
}

@Composable
private fun CommentAvatar(c: Social.Comment, size: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val key = c.avatar ?: ANONYMOUS_AVATAR
    val image = remember(key) { avatarBitmap(ctx, key) }
    if (image != null) {
        Image(bitmap = image, contentDescription = null, modifier = Modifier.size(size))
        return
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            c.author.trimStart('@').firstOrNull()?.uppercase() ?: "?",
            color = Slate300, fontSize = (size.value * 0.36f).sp, fontFamily = WorkSans,
            fontWeight = FontWeight.Medium,
        )
    }
}
