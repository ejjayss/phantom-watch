package dev.phantomwatch.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.phantomwatch.R
import dev.phantomwatch.data.Title
import dev.phantomwatch.social.Social
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val CommentsSheetCorner = 12.dp

private val SheetBg = Color(0xFF1E1E1E)
private val OptionBg = Color(0xFF202223)
private val BodyInk = Color(0xFFF5F5F5)
private val NameInk = Color(0xFFA6A6A6)
private val MetaInk = Color(0xFFA4A4A4)
private val LinkInk = Color(0xFF5AA7FF)
private val MentionInk = Color(0xFF5AA7FF)
private val SendInk = Color(0xFF0866FF)
private val ComposerBg = Color(0xFF383838)
private val DividerInk = Color(0xFF2C2C2C)
private val HandleInk = Color(0xFF2C2C2C)

@Composable
internal fun CommentsSheet(media: Title, scrim: Boolean = true, hostDriven: Boolean = false, onDismiss: () -> Unit) {
    val id = media.id.toIntOrNull() ?: 0
    if (id <= 0) return

    val scope = rememberCoroutineScope()
    val state = remember { MutableTransitionState(false) }
    val dragBridge = LocalSheetDragBridge.current
    LaunchedEffect(Unit) {
        if (hostDriven) {
            state.targetState = true
            animate(dragBridge.slidePx, 0f, animationSpec = tween(320, easing = FastOutSlowInEasing)) { y, _ -> dragBridge.slidePx = y }
        } else {
            dragBridge.offsetPx = 0f
            state.targetState = true
        }
    }
    val density = LocalDensity.current
    val closePx = with(density) { 120.dp.toPx() }
    var sheetHPx by remember { mutableFloatStateOf(0f) }
    var seenClose by remember { mutableStateOf(dragBridge.closeSignal) }
    fun closeSheet() {
        if (dragBridge.closing) return
        dragBridge.closing = true
        scope.launch {
            val target = if (sheetHPx > 0f) sheetHPx + closePx else closePx * 8
            animate(
                dragBridge.offsetPx, target,
                animationSpec = tween(280, easing = FastOutSlowInEasing),
            ) { y, _ -> dragBridge.offsetPx = y }
            if (scrim) state.targetState = false else onDismiss()
        }
    }
    LaunchedEffect(dragBridge.closeSignal) {
        if (dragBridge.closeSignal > seenClose) { if (hostDriven) closeSheet() else state.targetState = false }
        seenClose = dragBridge.closeSignal
    }
    var page by remember { mutableStateOf<Social.Page?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var input by remember { mutableStateOf("") }
    var replyParent by remember { mutableStateOf(0L) }
    var replyName by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var actionError by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var reportTarget by remember { mutableStateOf<Social.Comment?>(null) }
    var deleteTarget by remember { mutableStateOf<Social.Comment?>(null) }
    var actionsTarget by remember { mutableStateOf<Social.Comment?>(null) }
    var actionShown by remember { mutableStateOf(false) }
    var actionClosing by remember { mutableStateOf(false) }
    fun closeActions() {
        if (actionClosing) return
        actionClosing = true
        scope.launch {
            delay(180)
            actionsTarget = null
            actionShown = false
            actionClosing = false
        }
    }
    val actionScrim by animateFloatAsState(
        if (actionShown && !actionClosing) 0.45f else 0f, tween(180), label = "actionScrim",
    )
    val actionOut by animateFloatAsState(
        if (actionClosing) 0f else 1f, tween(140), label = "actionOut",
    )
    val actionSlide by animateFloatAsState(
        if (actionShown && !actionClosing) 0f else 260f, tween(180), label = "actionSlide",
    )
    var open by remember { mutableStateOf(emptySet<Long>()) }
    val focus = remember { FocusRequester() }
    BackHandler(enabled = state.currentState && !actionShown) { if (hostDriven) closeSheet() else state.targetState = false }
    LaunchedEffect(id, attempt) {
        failed = false
        page = Social.comments(media.kind, id)
        failed = page == null
    }
    LaunchedEffect(state.isIdle, state.currentState) {
        if (state.isIdle && !state.currentState) onDismiss()
    }
    LaunchedEffect(state.targetState) {
        if (!state.targetState && state.currentState) dragBridge.closing = true
        else if (state.targetState) dragBridge.closing = false
    }
    LaunchedEffect(actionError) {
        if (actionError != null) {
            delay(4000)
            actionError = null
        }
    }
    LaunchedEffect(actionsTarget) { if (actionsTarget != null) actionShown = true }
    val startReply: (Social.Comment) -> Unit = { c ->
        replyParent = if (c.parent == 0L) c.id else c.parent
        replyName = c.author
        val tag = "@${c.author}"
        if (!input.contains(tag)) {
            input = if (input.isBlank()) "$tag " else "$input $tag "
        }
        focus.requestFocus()
    }
    val submit = {
        val body = input.trim()
        if (body.isNotEmpty() && !sending) {
            sending = true
            error = null
            scope.launch {
                val err = Social.post(media.kind, id, body, replyParent)
                sending = false
                if (err == null) {
                    if (replyParent > 0) open = open + replyParent
                    input = ""
                    replyParent = 0L
                    replyName = null
                    page = Social.comments(media.kind, id)
                } else {
                    error = err
                }
            }
        }
        Unit
    }
    val cancelReply = {
        replyName?.let { input = input.replaceFirst("@$it ", "").trimStart() }
        replyParent = 0L
        replyName = null
        Unit
    }
    fun settleSheet(v: Float) {
        if (dragBridge.offsetPx > closePx || v > 900f) closeSheet()
        else {
            scope.launch {
                animate(
                    dragBridge.offsetPx, 0f, initialVelocity = v,
                    animationSpec = spring(stiffness = 900f),
                ) { y, _ -> dragBridge.offsetPx = y.coerceAtLeast(-dragBridge.maxUpPx) }
            }
        }
    }

    val listState = rememberLazyListState()
    val sheetNested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val y = available.y
                if (dragBridge.offsetPx > 0f && y < 0f) {
                    val consumed = y.coerceAtLeast(-dragBridge.offsetPx)
                    dragBridge.offsetPx += consumed
                    return Offset(0f, consumed)
                }
                if (y > 0f && dragBridge.offsetPx >= 0f && !listState.canScrollBackward) {
                    dragBridge.offsetPx = (dragBridge.offsetPx + y).coerceAtLeast(-dragBridge.maxUpPx)
                    return Offset(0f, y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y > 0f && !listState.canScrollBackward) {
                    dragBridge.offsetPx = (dragBridge.offsetPx + available.y).coerceAtLeast(-dragBridge.maxUpPx)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (dragBridge.offsetPx > 0f) {
                    settleSheet(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    val drag = Modifier.draggable(
        state = rememberDraggableState { d ->
            dragBridge.offsetPx = (dragBridge.offsetPx + d).coerceAtLeast(-dragBridge.maxUpPx)
        },
        orientation = Orientation.Vertical,
        onDragStopped = { v -> settleSheet(v) },
    )

    val scrimAlpha by animateFloatAsState(if (state.targetState && scrim) 0.45f else 0f, tween(260), label = "scrim")
    if (scrimAlpha > 0f) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    state.targetState = false
                },
        )
    }
    AnimatedVisibility(
        visibleState = state,
        enter = if (hostDriven) EnterTransition.None else slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it },
        exit = if (hostDriven) ExitTransition.None else slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { it },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.widthIn(max = 600.dp).fillMaxHeight()
                .offset { IntOffset(0, (dragBridge.slidePx + dragBridge.offsetPx).roundToInt()) }
                .onGloballyPositioned { sheetHPx = it.size.height.toFloat() }
                .clip(RoundedCornerShape(topStart = CommentsSheetCorner, topEnd = CommentsSheetCorner))
                .background(SheetBg)
                .nestedScroll(sheetNested),
        ) {
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 14.dp).then(drag),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val total = page?.total ?: 0
                        Text(
                            pluralStringResource(
                                R.plurals.comments_header, total,
                                NumberFormat.getNumberInstance(Locale.US).format(total),
                            ),
                            color = BodyInk, fontSize = 15.sp, fontFamily = WorkSans,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_sort),
                            contentDescription = stringResource(R.string.comments_sort),
                            tint = BodyInk, modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Box(
                    Modifier.size(24.dp).clip(CircleShape).background(HandleInk)
                        .clickable { if (hostDriven) closeSheet() else state.targetState = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.comments_close),
                        tint = BodyInk, modifier = Modifier.size(13.dp),
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val p = page
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                ) {
                    when {
                        p == null && failed -> item {
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.comments_unavailable), color = Slate500, fontSize = 13.sp, fontFamily = WorkSans)
                                    Text(
                                        stringResource(R.string.comments_tap_retry), color = Cyan, fontSize = 12.sp, fontFamily = WorkSans,
                                        modifier = Modifier.padding(top = 6.dp).clickable { attempt++ },
                                    )
                                }
                            }
                        }
                        p == null -> item {
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Cyan, modifier = Modifier.size(20.dp))
                            }
                        }
                        p.items.isEmpty() -> item {
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.comments_empty),
                                    color = Slate500, fontSize = 13.sp, fontFamily = WorkSans,
                                )
                            }
                        }
                        else -> {
                            val roots = p.items.filter { it.parent == 0L }
                            val kids = p.items.filter { it.parent != 0L }
                                .groupBy { it.parent }
                                .mapValues { (_, v) -> v.sortedBy { it.at } }
                            val threadActions = ThreadActions(startReply) { actionsTarget = it }
                            items(roots, key = { it.id }) { root ->
                                RootThread(
                                    root = root,
                                    replies = kids[root.id].orEmpty(),
                                    open = root.id in open,
                                    onToggle = {
                                        open = if (root.id in open) open - root.id else open + root.id
                                    },
                                    actions = threadActions,
                                )
                            }
                        }
                    }
                }
            }
            deleteTarget?.let { comment ->
                AlertDialog(
                    onDismissRequest = { deleteTarget = null },
                    title = { Text(stringResource(R.string.comments_delete_title)) },
                    text = { Text(stringResource(R.string.comments_delete_body)) },
                    confirmButton = {
                        TextButton(onClick = {
                            deleteTarget = null
                            scope.launch {
                                if (Social.deleteComment(comment.id)) {
                                    open = open - comment.id
                                    Social.comments(media.kind, id)?.let { page = it }
                                    actionError = R.string.comments_deleted to true
                                } else {
                                    actionError = R.string.comments_delete_failed to false
                                }
                            }
                        }) { Text(stringResource(R.string.common_delete)) }
                    },
                    dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.common_cancel)) } },
                )
            }
            reportTarget?.let { comment ->
                AlertDialog(
                    onDismissRequest = { reportTarget = null },
                    title = { Text(stringResource(R.string.comments_report_title)) },
                    text = { Text(stringResource(R.string.comments_report_body)) },
                    confirmButton = {
                        Column {
                            Social.ReportReason.entries.forEach { reason ->
                                TextButton(onClick = {
                                    reportTarget = null
                                    scope.launch {
                                        val ok = Social.reportComment(comment.id, reason)
                                        actionError = if (ok) R.string.comments_reported to true else R.string.comments_report_failed to false
                                    }
                                }) { Text(reason.name.lowercase().replaceFirstChar { it.uppercase() }) }
                            }
                        }
                    },
                    dismissButton = { TextButton(onClick = { reportTarget = null }) { Text(stringResource(R.string.common_cancel)) } },
                )
            }
            actionError?.let { (message, ok) ->
                Text(
                    stringResource(message),
                    color = if (ok) Cyan else Color(0xFFF87171),
                    fontSize = 12.sp,
                    fontFamily = WorkSans,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Composer(
                field = ComposerField(input, { input = it.take(500) }, sending, focus),
                ui = ComposerUi(error?.let { stringResource(it) }, replyName, cancelReply, submit),
            )
        }
        if (actionsTarget != null) {
            Dialog(
                onDismissRequest = ::closeActions,
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = actionScrim))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                closeActions()
                            },
                    )
                    Box(Modifier.fillMaxSize()) {
                        val context = LocalContext.current
                        actionsTarget?.let { target ->
                            Column(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 600.dp)
                                    .offset(y = actionSlide.dp)
                                    .graphicsLayer { alpha = actionOut }
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(OptionBg)
                                    .windowInsetsPadding(WindowInsets.navigationBars),
                            ) {
                                ReactionRow()
                                ActionRow(R.drawable.ic_reply, stringResource(R.string.comments_reply)) {
                                    closeActions()
                                    startReply(target)
                                }
                                ActionRow(R.drawable.ic_copy, stringResource(R.string.comments_copy)) {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("comment", target.body))
                                    closeActions()
                                }
                                if (target.mine) {
                                    ActionRow(R.drawable.ic_trash, stringResource(R.string.common_delete)) {
                                        closeActions()
                                        deleteTarget = target
                                    }
                                } else {
                                    ActionRow(R.drawable.ic_flag, stringResource(R.string.comments_report)) {
                                        closeActions()
                                        reportTarget = target
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun ReactionRow() {
    Row(
        Modifier.fillMaxWidth().padding(start = 25.dp, top = 14.dp, end = 25.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReactionFiles.forEach { file ->
            ReactionArt(file, 36.dp)
        }
    }
    Text(
        stringResource(R.string.comments_react), color = MetaInk, fontSize = 16.sp,
        fontFamily = WorkSans, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
    )
}

@Composable
private fun ActionRow(icon: Int, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val pop by animateFloatAsState(
            if (shown) 1f else 0.82f,
            tween(180, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            label = "actionIcon",
        )
        Icon(
            painter = painterResource(icon), contentDescription = null, tint = BodyInk,
            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = pop; scaleY = pop; alpha = pop },
        )
        Spacer(Modifier.width(12.dp))
        Text(label, color = BodyInk, fontSize = 16.sp, fontFamily = WorkSans)
    }
}

private data class ThreadActions(
    val reply: (Social.Comment) -> Unit,
    val actions: (Social.Comment) -> Unit,
)

@Composable
private fun RootThread(
    root: Social.Comment,
    replies: List<Social.Comment>,
    open: Boolean,
    onToggle: () -> Unit,
    actions: ThreadActions,
) {
    Column(Modifier.fillMaxWidth()) {
        RootRow(root, actions.reply, actions.actions)
        if (replies.isNotEmpty()) {
            if (open) {
                replies.forEach { r -> ReplyRow(r, actions.reply, actions.actions) }
                ToggleRow(stringResource(R.string.comments_hide_replies), onToggle)
            } else {
                val n = replies.size
                ToggleRow(pluralStringResource(R.plurals.comments_show_replies, n, n), onToggle)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun RootRow(
    c: Social.Comment,
    onReply: (Social.Comment) -> Unit,
    onActions: (Social.Comment) -> Unit,
) {
    CommentRow(c, RootMetrics, onReply, onActions)
}

@Composable
private fun ReplyRow(
    c: Social.Comment,
    onReply: (Social.Comment) -> Unit,
    onActions: (Social.Comment) -> Unit,
) {
    CommentRow(c, ReplyMetrics, onReply, onActions)
}

private data class RowMetrics(val indent: Dp, val avatar: Dp, val name: Int, val body: Int, val line: Int)

private val RootMetrics = RowMetrics(0.dp, 34.dp, 15, 16, 22)
private val ReplyMetrics = RowMetrics(16.dp, 28.dp, 14, 15, 20)

private fun protoCount(id: Long): Int = 1000 + (abs(id) % 90000).toInt()

private fun compactCount(value: Int): String = when {
    value < 1000 -> value.toString()
    value < 100000 -> String.format(Locale.US, "%.1fK", value / 1000f)
    else -> "${value / 1000}K"
}

@Composable
private fun CommentRow(
    c: Social.Comment,
    metrics: RowMetrics,
    onReply: (Social.Comment) -> Unit,
    onActions: (Social.Comment) -> Unit,
) {
    val actionsLabel = stringResource(R.string.comments_actions)
    Row(
        Modifier.fillMaxWidth().padding(start = metrics.indent, top = 12.dp, bottom = 2.dp)
            .pointerInput(c.id) { detectTapGestures(onLongPress = { onActions(c) }) }
            .semantics {
                onLongClick(actionsLabel) {
                    onActions(c)
                    true
                }
            },
    ) {
        CommentAvatar(c, metrics.avatar)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                c.author, color = NameInk, fontSize = metrics.name.sp, fontFamily = WorkSans,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            CommentBody(c.body, metrics.body, metrics.line)
            Spacer(Modifier.height(6.dp))
            CommentFooter(c, onReply)
        }
    }
}

@Composable
private fun CommentFooter(c: Social.Comment, onReply: (Social.Comment) -> Unit) {
    var liked by remember(c.id) { mutableStateOf(false) }
    var likes by remember(c.id) { mutableIntStateOf(protoCount(c.id)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val ago = Social.ago(c.at)
        if (ago.isNotEmpty()) {
            Text(ago, color = MetaInk, fontSize = 12.sp, fontFamily = WorkSans)
            Spacer(Modifier.width(14.dp))
        }
        Text(
            stringResource(R.string.comments_reply), color = MetaInk, fontSize = 12.sp,
            fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onReply(c) }
                .heightIn(min = 28.dp).padding(horizontal = 2.dp).offset(x = (-2).dp),
        )
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(24.dp).clip(CircleShape).clickable {
                liked = !liked
                likes += if (liked) 1 else -1
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_react),
                contentDescription = stringResource(R.string.comments_react),
                tint = if (liked) BodyInk else MetaInk,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(compactCount(likes), color = MetaInk, fontSize = 12.sp, fontFamily = WorkSans)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_share),
                contentDescription = stringResource(R.string.comments_share),
                tint = MetaInk, modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ToggleRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 52.dp).heightIn(min = 30.dp)
            .clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp, 1.dp).background(MetaInk.copy(alpha = 0.5f)))
        Spacer(Modifier.width(8.dp))
        Text(text, color = MetaInk, fontSize = 13.sp, fontFamily = WorkSans, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Icon(
            painter = painterResource(R.drawable.ic_chevron_down),
            contentDescription = null, tint = MetaInk, modifier = Modifier.size(14.dp),
        )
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
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = LinkInk)) {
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

private data class ComposerField(
    val text: String,
    val onChange: (String) -> Unit,
    val sending: Boolean,
    val focus: FocusRequester,
)

private data class ComposerUi(
    val error: String?,
    val replyTo: String?,
    val onCancelReply: () -> Unit,
    val onSubmit: () -> Unit,
)

@Composable
private fun Composer(field: ComposerField, ui: ComposerUi) {
    val ctx = LocalContext.current
    val mine = remember {
        val key = Social.avatarKey() ?: avatarFor(Social.me().orEmpty(), avatarNames(ctx))
        key?.let { avatarBitmap(ctx, it) }
    }
    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(DividerInk))
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)) {
            ui.replyTo?.let { ReplyBanner(it, ui.onCancelReply) }
            ui.error?.let {
                Text(
                    it, color = Color(0xFFF87171), fontSize = 12.sp, fontFamily = WorkSans,
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(ComposerBg), Alignment.Center) {
                    if (mine != null) Image(bitmap = mine, contentDescription = null, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.width(10.dp))
                InputPill(field, ui)
            }
        }
    }
}

@Composable
private fun RowScope.InputPill(field: ComposerField, ui: ComposerUi) {
    Row(
        Modifier.weight(1f).height(42.dp).clip(CircleShape)
            .background(ComposerBg)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = field.text,
            onValueChange = field.onChange,
            modifier = Modifier.weight(1f).focusRequester(field.focus),
            textStyle = TextStyle(color = BodyInk, fontSize = 15.sp, fontFamily = WorkSans),
            cursorBrush = SolidColor(MentionInk),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { ui.onSubmit() }),
            decorationBox = { input ->
                Box {
                    if (field.text.isEmpty()) {
                        Text(
                            stringResource(R.string.comments_hint), color = MetaInk, fontSize = 15.sp,
                            fontFamily = WorkSans,
                        )
                    }
                    input()
                }
            },
        )
        if (field.text.isNotBlank()) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable(enabled = !field.sending) { ui.onSubmit() },
                contentAlignment = Alignment.Center,
            ) {
                SendIcon(contentDescription = stringResource(R.string.comments_post), tint = SendInk, size = 20.dp)
            }
        } else {
            ComposerTools()
        }
    }
}

@Composable
private fun ComposerTools() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_image),
            contentDescription = stringResource(R.string.comments_photo),
            tint = BodyInk, modifier = Modifier.size(22.dp),
        )
        Icon(
            painter = painterResource(R.drawable.ic_react),
            contentDescription = stringResource(R.string.comments_react),
            tint = BodyInk, modifier = Modifier.size(22.dp),
        )
        Text(
            stringResource(R.string.comments_mention), color = BodyInk, fontSize = 20.sp,
            fontFamily = WorkSans, modifier = Modifier.padding(end = 4.dp),
        )
    }
}

@Composable
private fun ReplyBanner(name: String, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.comments_replying_to, name), color = MetaInk, fontSize = 13.sp,
            fontFamily = WorkSans,
        )
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.common_cancel), color = LinkInk, fontSize = 13.sp,
            fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = onCancel).padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun CommentAvatar(c: Social.Comment, size: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val image = remember(c.avatar) { c.avatar?.let { avatarBitmap(ctx, it) } }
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
