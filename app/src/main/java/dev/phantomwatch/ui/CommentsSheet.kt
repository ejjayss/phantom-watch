package dev.phantomwatch.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.animation.core.spring
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import coil3.compose.AsyncImage
import androidx.compose.ui.window.DialogProperties
import dev.phantomwatch.R
import dev.phantomwatch.data.Title
import dev.phantomwatch.social.Social
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal val CommentsSheetCorner = 12.dp

internal val SheetBg = Color(0xFF1E1E1E)
private val OptionBg = Color(0xFF202223)
internal val BodyInk = Color(0xFFF5F5F5)
private val NameInk = Color(0xFFA6A6A6)
internal val MetaInk = Color(0xFFA4A4A4)
internal val LinkInk = Color(0xFF5AA7FF)
internal val MentionInk = Color(0xFF5AA7FF)
internal val SendInk = Cyan
internal val ComposerBg = Color(0xFF383838)
internal val DividerInk = Color(0xFF2C2C2C)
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
    var input by remember { mutableStateOf(TextFieldValue()) }
    var replyParent by remember { mutableStateOf(0L) }
    var editingId by remember { mutableStateOf(0L) }
    var editingHasImage by remember { mutableStateOf(false) }
    var replyName by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var actionError by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var reportTarget by remember { mutableStateOf<Social.Comment?>(null) }
    var deleteTarget by remember { mutableStateOf<Social.Comment?>(null) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    val photoShot = rememberCameraShot { photo = it }
    val photoPick = rememberGalleryPick { photo = it }
    val photoPreview = remember(photo) {
        photo?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    var actionsTarget by remember { mutableStateOf<Social.Comment?>(null) }
    var actionShown by remember { mutableStateOf(false) }
    var actionClosing by remember { mutableStateOf(false) }
    var actionDragPx by remember { mutableFloatStateOf(0f) }
    fun closeActions() {
        if (actionClosing) return
        actionClosing = true
        scope.launch {
            delay(180)
            actionsTarget = null
            actionShown = false
            actionClosing = false
            actionDragPx = 0f
        }
    }
    fun settleActions(v: Float) {
        if (actionDragPx > closePx || v > 900f) closeActions()
        else {
            scope.launch {
                animate(
                    actionDragPx, 0f, initialVelocity = v,
                    animationSpec = spring(stiffness = 900f),
                ) { y, _ -> actionDragPx = y.coerceAtLeast(0f) }
            }
        }
    }
    val actionDrag = Modifier.draggable(
        state = rememberDraggableState { d ->
            actionDragPx = (actionDragPx + d).coerceAtLeast(0f)
        },
        orientation = Orientation.Vertical,
        onDragStopped = { v -> settleActions(v) },
    )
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
    val focusManager = LocalFocusManager.current
    BackHandler(enabled = state.currentState && !actionShown) { if (hostDriven) closeSheet() else state.targetState = false }
    LaunchedEffect(id, attempt) {
        failed = false
        page = Social.comments(media.kind, id)
        failed = page == null
    }
    LaunchedEffect(media.kind, id) {
        Social.watchComments(media.kind, id, knownIds = { page?.items.orEmpty().map { it.id }.toSet() }) { attempt++ }
    }
    LaunchedEffect(media.kind, id) {
        while (isActive) {
            delay(60_000)
            attempt++
        }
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
    LaunchedEffect(actionsTarget) {
        if (actionsTarget != null) {
            actionShown = true
            actionDragPx = 0f
        }
    }
    val startReply: (Social.Comment) -> Unit = { c ->
        replyParent = c.id
        replyName = c.author
        val tag = "@${c.author}"
        if (!input.text.contains(tag)) {
            val text = if (input.text.isBlank()) "$tag " else "${input.text} $tag "
            input = TextFieldValue(text = text, selection = TextRange(text.length))
        }
        focus.requestFocus()
    }
    val startEdit: (Social.Comment) -> Unit = { c ->
        editingId = c.id
        editingHasImage = c.image != null
        replyParent = 0L
        replyName = null
        input = TextFieldValue(text = c.body, selection = TextRange(c.body.length))
        focus.requestFocus()
    }
    val listState = rememberLazyListState()
    val listFade = remember { Animatable(1f) }
    var pendingScroll by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(page) {
        val target = pendingScroll ?: return@LaunchedEffect
        pendingScroll = null
        listFade.snapTo(0f)
        listState.scrollToItem(target)
        listFade.animateTo(1f, tween(220))
    }
    val submit = {
        val body = input.text.trim()
        val shot = photo
        val editId = editingId
        if (editId > 0 && body.isEmpty() && !editingHasImage) {
            error = R.string.social_bad_body
        } else if ((body.isNotEmpty() || shot != null || (editId > 0 && editingHasImage)) && !sending) {
            sending = true
            error = null
            scope.launch {
                val path = if (editId > 0) null else shot?.let { Social.uploadImage(it) }
                val err = when {
                    editId > 0 -> Social.updateComment(editId, body)
                    shot != null && path == null -> R.string.comments_photo_failed
                    else -> Social.post(media.kind, id, body, replyParent, path)
                }
                sending = false
                if (err == null) {
                    val anchor = if (editId > 0) editId else replyParent
                    var rootId = anchor
                    if (rootId > 0) {
                        val byId = page?.items.orEmpty().associateBy { it.id }
                        var hops = 0
                        while (hops++ < 100) {
                            val up = byId[rootId]?.parent ?: 0L
                            if (up == 0L) break
                            rootId = up
                        }
                        open = open + rootId
                    }
                    editingId = 0L
                    editingHasImage = false
                    input = TextFieldValue()
                    photo = null
                    replyParent = 0L
                    replyName = null
                    focusManager.clearFocus()
                    page = Social.comments(media.kind, id)
                    val roots = page?.items?.filter { it.parent == 0L }.orEmpty()
                    val target = if (rootId > 0) roots.indexOfFirst { it.id == rootId } else 0
                    if (target >= 0) pendingScroll = target
                } else {
                    if (path != null) Social.deleteImage(path)
                    error = err
                }
            }
        }
        Unit
    }
    val cancelReply = {
        replyName?.let {
            val text = input.text.replaceFirst("@$it ", "").trimStart()
            input = TextFieldValue(text = text, selection = TextRange(text.length))
        }
        replyParent = 0L
        replyName = null
        Unit
    }
    val cancelEdit = {
        editingId = 0L
        editingHasImage = false
        input = TextFieldValue()
        Unit
    }
    val castComment: (Social.Comment, Int) -> Unit = { c, value ->
        val cur = page?.items?.firstOrNull { it.id == c.id }
        if (cur != null) {
            val before = Social.Stats(cur.likes, 0, cur.reaction)
            fun apply(s: Social.Stats) {
                val p = page ?: return
                page = p.copy(items = p.items.map {
                    if (it.id == c.id) it.copy(likes = s.likes, reaction = s.mine) else it
                })
            }
            apply(before.toggled(value))
            scope.launch {
                val s = Social.commentVote(c.id, value)
                apply(s ?: before)
            }
        }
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
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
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
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .nestedScroll(sheetNested),
        ) {
            Row(
                Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 14.dp).then(drag),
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
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = listFade.value },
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
                            Box(Modifier.fillParentMaxSize())
                        }
                        else -> {
                            val roots = p.items.filter { it.parent == 0L }
                            val kids = p.items.filter { it.parent != 0L }
                                .groupBy { it.parent }
                                .mapValues { (_, v) -> v.sortedBy { it.at } }
                            val threadActions = ThreadActions(startReply, { actionsTarget = it }, castComment)
                            items(roots, key = { it.id }) { root ->
                                ThreadNode(
                                    comment = root,
                                    depth = 0,
                                    children = kids,
                                    expanded = root.id in open,
                                    onToggleRoot = { open = if (root.id in open) open - root.id else open + root.id },
                                    actions = threadActions,
                                )
                            }
                        }
                    }
                }
                if (p?.items?.isEmpty() == true) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer { alpha = listFade.value },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            Modifier.offset(y = (-48).dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.graphicsLayer { alpha = if (imeVisible) 0f else 1f }) {
                                SkullHero(160.dp)
                            }
                            if (!imeVisible) {
                                Text(
                                    stringResource(R.string.comments_empty),
                                    color = Slate400, fontSize = 13.sp, fontFamily = Lilita,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                                Text(
                                    stringResource(R.string.comments_empty_first),
                                    color = Slate500, fontSize = 12.sp, fontFamily = WorkSans,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
            deleteTarget?.let { comment ->
                val hasReplies = page?.items?.any { it.parent == comment.id } == true
                ConfirmDialog(
                    title = stringResource(R.string.comments_delete_title),
                    body = stringResource(
                        if (hasReplies) R.string.comments_delete_body_replies else R.string.comments_delete_body,
                    ),
                    cancel = stringResource(R.string.common_cancel),
                    confirm = stringResource(R.string.common_delete),
                    showLogo = false,
                    onCancel = { deleteTarget = null },
                    onConfirm = {
                        deleteTarget = null
                        scope.launch {
                            val shots = listOfNotNull(comment.image) +
                                page?.items.orEmpty().filter { it.parent == comment.id }.mapNotNull { it.image }
                            if (Social.deleteComment(comment.id)) {
                                shots.forEach { Social.deleteImage(it) }
                                open = open - comment.id
                                Social.comments(media.kind, id)?.let { page = it }
                                actionError = R.string.comments_deleted to true
                            } else {
                                actionError = R.string.comments_delete_failed to false
                            }
                        }
                    },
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
                field = ComposerField(input, { v ->
                    input = if (v.text.length <= 500) v else TextFieldValue(
                        annotatedString = AnnotatedString(v.text.take(500)),
                        selection = TextRange(500),
                    )
                }, sending, focus),
                ui = ComposerUi(
                    error?.let { stringResource(it) }, replyName, photoPreview,
                    onCamera = photoShot, onGallery = photoPick, onRemovePhoto = { photo = null },
                    onCancelReply = if (editingId > 0) cancelEdit else cancelReply, onSubmit = submit,
                    editing = editingId > 0,
                ),
            )
        }
        if (actionsTarget != null) {
            Dialog(
                onDismissRequest = ::closeActions,
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                Box(Modifier.fillMaxSize()) {
                    val actionScrimNow = actionScrim * (1f - (actionDragPx / closePx).coerceIn(0f, 1f))
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = actionScrimNow))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                closeActions()
                            },
                    )
                    Box(Modifier.fillMaxSize()) {
                        val context = LocalContext.current
                        actionsTarget?.let { target ->
                            Column(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 600.dp)
                                    .then(actionDrag)
                                    .offset {
                                        IntOffset(0, (actionSlide.dp.toPx() + actionDragPx).roundToInt())
                                    }
                                    .graphicsLayer { alpha = actionOut }
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(OptionBg)
                                    .windowInsetsPadding(WindowInsets.navigationBars),
                            ) {
                                Box(
                                    Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp)
                                        .size(width = 32.dp, height = 4.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(MetaInk.copy(alpha = 0.45f)),
                                )
                                ReactionRow { index ->
                                    castComment(target, Social.reactionValue(index))
                                    closeActions()
                                }
                                if (target.mine) {
                                    ActionRow(R.drawable.ic_edit, stringResource(R.string.comments_edit)) {
                                        closeActions()
                                        startEdit(target)
                                    }
                                }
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
private fun ReactionRow(onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 25.dp, top = 14.dp, end = 25.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReactionFiles.forEachIndexed { index, file ->
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { onPick(index) },
                contentAlignment = Alignment.Center,
            ) {
                ReactionArt(file, 36.dp)
            }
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

internal data class ThreadActions(
    val reply: (Social.Comment) -> Unit,
    val actions: (Social.Comment) -> Unit,
    val vote: (Social.Comment, Int) -> Unit,
)

@Composable
internal fun CommentRow(
    c: Social.Comment,
    depth: Int,
    onReply: (Social.Comment) -> Unit,
    onActions: (Social.Comment) -> Unit,
    onVote: (Social.Comment, Int) -> Unit,
) {
    val metrics = metricsFor(depth)
    val isReply = depth > 0
    val actionsLabel = stringResource(R.string.comments_actions)
    Box(Modifier.fillMaxWidth()) {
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
                            modifier = Modifier.padding(start = 4.dp).size(16.dp).align(Alignment.CenterVertically),
                        )
                    }
                    val ago = Social.ago(c.at)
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
                c.image?.let { path ->
                    Spacer(Modifier.height(6.dp))
                    AsyncImage(
                        model = Social.imageUrl(path), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp)),
                    )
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
private fun SkullHero(size: Dp, lift: Dp = 0.dp) {
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset("animated/skull.json"))
    val anim by animateLottieCompositionAsState(composition, iterations = 1)
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -lift.toPx() }) {
            LottieAnimation(composition = composition, progress = { anim }, modifier = Modifier.fillMaxSize())
        }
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
