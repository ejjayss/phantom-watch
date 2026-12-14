package dev.phantomwatch.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil3.compose.AsyncImage
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import dev.phantomwatch.R
import dev.phantomwatch.core.Push
import dev.phantomwatch.data.Title
import dev.phantomwatch.social.MentionHandle
import dev.phantomwatch.social.Social
import dev.phantomwatch.social.watchComments
import dev.phantomwatch.ui.settings.trashPainter
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

internal val CommentsSheetCorner = 12.dp

internal val SheetBg = Color(0xFF1E1E1E)
private val OptionBg = Color(0xFF202223)
internal val BodyInk = Color(0xFFF5F5F5)
internal val NameInk = Color(0xFFA6A6A6)
internal val MetaInk = Color(0xFFA4A4A4)
internal val LinkInk = Color(0xFF5AA7FF)
internal val MentionInk = Color(0xFF5AA7FF)
internal val SendInk = Cyan
internal val ComposerBg = Color(0xFF383838)
internal val DividerInk = Color(0xFF2C2C2C)
private val HandleInk = Color(0xFF2C2C2C)

@Composable
internal fun CommentsSheet(
    media: Title, scrim: Boolean = true, hostDriven: Boolean = false, topInset: Boolean = false, targetCommentId: Long = 0L, onDismiss: () -> Unit,
) {
    val id = media.id.toIntOrNull() ?: 0
    if (id <= 0) return

    val scope = rememberCoroutineScope()
    val state = remember { MutableTransitionState(false) }
    val dragBridge = LocalSheetDragBridge.current
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { preloadReactions(ctx.applicationContext) }
    val lifecycle = (ctx as? ComponentActivity)?.lifecycle
    DisposableEffect(media.kind, id, lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) Push.setViewing(media.kind, id)
            if (e == Lifecycle.Event.ON_STOP) Push.clearViewing(media.kind, id)
        }
        lifecycle?.addObserver(obs)
        if (lifecycle == null || lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) Push.setViewing(media.kind, id)
        onDispose { lifecycle?.removeObserver(obs); Push.clearViewing(media.kind, id) }
    }
    LaunchedEffect(Unit) {
        if (hostDriven) {
            state.targetState = true
            animate(dragBridge.slidePx, 0f, animationSpec = tween(480, easing = FastOutSlowInEasing)) { y, _ -> dragBridge.slidePx = y }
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
    var page by remember { mutableStateOf(Social.cachedPage(media.kind, id)) }
    var failed by remember { mutableStateOf(false) }; var attempt by remember { mutableStateOf(0) }
    var input by remember { mutableStateOf(TextFieldValue()) }
    var replyParent by remember { mutableStateOf(0L) }
    var editingId by remember { mutableStateOf(0L) }
    var tempSeq by remember { mutableStateOf(0) }
    var editingHasImage by remember { mutableStateOf(false) }
    var replyName by remember { mutableStateOf<String?>(null) }; var replyTag by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var actionError by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var reportTarget by remember { mutableStateOf<Social.Comment?>(null) }
    var deleteTarget by remember { mutableStateOf<Social.Comment?>(null) }; var showBadge by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    val photoShot = rememberCameraShot { if (editingId == 0L) photo = it }
    val photoPick = rememberGalleryPick { if (editingId == 0L) photo = it }
    val photoPreview = remember(photo) { photo?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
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
        val fresh = Social.comments(media.kind, id)
        if (fresh != null) page = fresh else if (page == null) failed = true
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
    val startReply: (Social.Comment) -> Unit = startReply@{ c ->
        if (c.pending) return@startReply
        editingId = 0L; editingHasImage = false
        replyParent = c.id; replyName = c.author
        val tag = (c.handle ?: c.author).takeIf { MentionHandle.matches(it) }?.let { "@$it" }; replyTag = tag
        if (tag != null && !input.text.contains(tag)) {
            val text = if (input.text.isBlank()) "$tag " else "${input.text} $tag "
            input = TextFieldValue(text = text, selection = TextRange(text.length))
        }
        focus.requestFocus()
    }
    val startEdit: (Social.Comment) -> Unit = { c ->
        editingId = c.id
        editingHasImage = c.image != null; photo = null
        replyParent = 0L
        replyName = null; replyTag = null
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
    var appliedTarget by remember { mutableStateOf(0L) }
    LaunchedEffect(page, targetCommentId) {
        val p = page ?: return@LaunchedEffect
        if (targetCommentId <= 0L || appliedTarget == targetCommentId) return@LaunchedEffect
        val byId = p.items.associateBy { it.id }
        if (targetCommentId !in byId) return@LaunchedEffect
        var rootId = targetCommentId
        var hops = 0
        while (hops++ < 100) {
            val up = byId[rootId]?.parent ?: 0L
            if (up == 0L) break
            rootId = up
        }
        open = open + rootId
        val roots = p.items.filter { it.parent == 0L }
        val idx = roots.indexOfFirst { it.id == rootId }
        if (idx >= 0) pendingScroll = idx
        appliedTarget = targetCommentId
        Push.clearCount(ctx, rootId)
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
            val draft = input
            val draftParent = replyParent
            var tempId = 0L
            var oldBody: String? = null
            var oldEdited = false
            val p0 = page
            if (p0 != null) {
                if (editId > 0) {
                    val target = p0.items.firstOrNull { it.id == editId }
                    oldBody = target?.body
                    oldEdited = target?.edited ?: false
                    page = p0.copy(items = p0.items.map {
                        if (it.id == editId) it.copy(body = body, edited = true) else it
                    })
                } else {
                    tempSeq -= 1
                    tempId = tempSeq.toLong()
                    val temp = Social.Comment(
                        id = tempId,
                        body = body,
                        at = System.currentTimeMillis(),
                        author = Social.handle().orEmpty(),
                        parent = draftParent,
                        mine = true,
                        avatar = Social.avatarKey(),
                        pending = true,
                        localImage = photoPreview,
                    )
                    val items = if (draftParent == 0L) listOf(temp) + p0.items else p0.items + temp
                    page = p0.copy(items = items, total = p0.total + 1)
                }
            }
            scope.launch {
                val path = if (editId > 0) null else shot?.let { Social.uploadImage(it) }
                val err = when {
                    editId > 0 -> Social.updateComment(editId, body)
                    shot != null && path == null -> R.string.comments_photo_failed
                    else -> Social.post(media.kind, id, body, draftParent, path)
                }
                sending = false
                if (err == null) {
                    val anchor = if (editId > 0) editId else draftParent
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
                    if (replyParent == draftParent) {
                        input = TextFieldValue(); photo = null
                        replyParent = 0L; replyName = null; replyTag = null
                        focusManager.clearFocus()
                    }
                    page = Social.comments(media.kind, id)
                    val roots = page?.items?.filter { it.parent == 0L }.orEmpty()
                    val target = if (rootId > 0) roots.indexOfFirst { it.id == rootId } else 0
                    if (target >= 0) pendingScroll = target
                } else {
                    if (path != null) Social.deleteImage(path)
                    val p1 = page
                    if (p1 != null) {
                        page = when {
                            editId > 0 -> p1.copy(items = p1.items.map {
                                if (it.id == editId) it.copy(body = oldBody ?: it.body, edited = oldEdited) else it
                            })
                            tempId != 0L -> p1.copy(
                                items = p1.items.filter { it.id != tempId },
                                total = (p1.total - 1).coerceAtLeast(0),
                            )
                            else -> p1
                        }
                    }
                    if (editId == 0L) input = draft
                    error = err
                }
            }
        }
        Unit
    }
    val cancelReply = {
        replyTag?.let {
            val text = input.text.replaceFirst("$it ", "").trimStart()
            input = TextFieldValue(text = text, selection = TextRange(text.length))
        }
        replyParent = 0L
        replyName = null; replyTag = null
        Unit
    }
    val cancelEdit = {
        editingId = 0L
        editingHasImage = false
        input = TextFieldValue()
        Unit
    }
    val castComment: (Social.Comment, Int) -> Unit = castComment@{ c, value ->
        if (c.pending) return@castComment
        val cur = page?.items?.firstOrNull { it.id == c.id }
        if (cur != null) {
            val before = Social.Stats(cur.likes, 0, cur.reaction, reactions = cur.reactions)
            fun optimistic(list: List<Int>, from: Int, to: Int): List<Int> {
                if (from == to) return list
                val out = list.toMutableList()
                if (from in 2..8) out.remove(from)
                if (to in 2..8) {
                    out.remove(to)
                    out.add(0, to)
                }
                return out.take(3)
            }
            fun apply(s: Social.Stats) {
                val p = page ?: return
                val next = optimistic(cur.reactions, cur.reaction, s.mine)
                page = p.copy(items = p.items.map {
                    if (it.id == c.id) it.copy(
                        likes = s.likes,
                        reaction = s.mine,
                        reactions = next,
                    ) else it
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
        enter = if (hostDriven) EnterTransition.None else slideInVertically(tween(480, easing = FastOutSlowInEasing)) { it },
        exit = if (hostDriven) ExitTransition.None else slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { it },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxHeight()
                    .offset { IntOffset(0, (dragBridge.slidePx + dragBridge.offsetPx).roundToInt()) }
                    .onGloballyPositioned { sheetHPx = it.size.height.toFloat() }
                    .clip(RoundedCornerShape(topStart = CommentsSheetCorner, topEnd = CommentsSheetCorner))
                    .background(SheetBg)
                    // host-driven is parent-positioned; standalone needs system insets
                    .then(when {
                        hostDriven -> Modifier
                        topInset -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                        else -> Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    })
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
                                val threadActions =
                                    ThreadActions(startReply, { if (!it.pending) actionsTarget = it }, castComment, onBadge = { showBadge = true })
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
                if (showBadge) InfoDialog(
                    title = stringResource(R.string.comments_dev_badge_title), body = stringResource(R.string.comments_dev_badge_body),
                    confirm = stringResource(R.string.common_close),
                    onConfirm = { showBadge = false },
                    icon = painterResource(R.drawable.ic_developer_badge), iconSize = 72.dp, iconTint = Cyan,
                )
                deleteTarget?.let { comment ->
                    val hasReplies = page?.items?.any { it.parent == comment.id } == true
                    ConfirmDialog(
                        title = stringResource(R.string.comments_delete_title),
                        body = stringResource(
                            if (hasReplies) R.string.comments_delete_body_replies else R.string.comments_delete_body,
                        ),
                        cancel = stringResource(R.string.common_cancel),
                        confirm = stringResource(R.string.common_delete),
                        onCancel = { deleteTarget = null },
                        onConfirm = {
                            deleteTarget = null
                            val snapshot = page
                            val shots = listOfNotNull(comment.image) +
                                page?.items.orEmpty().filter { it.parent == comment.id }.mapNotNull { it.image }
                            val removedIds = mutableSetOf<Long>()
                            val byParent = page?.items.orEmpty().groupBy { it.parent }
                            fun collect(cid: Long) {
                                removedIds += cid
                                byParent[cid].orEmpty().forEach { collect(it.id) }
                            }
                            collect(comment.id)
                            if (snapshot != null) {
                                page = snapshot.copy(
                                    items = snapshot.items.filter { it.id !in removedIds },
                                    total = (snapshot.total - removedIds.size).coerceAtLeast(0),
                                )
                            }
                            scope.launch {
                                if (Social.deleteComment(comment.id)) {
                                    shots.forEach { Social.deleteImage(it) }
                                    open = open - removedIds
                                    Social.comments(media.kind, id)?.let { page = it }
                                    Toast.makeText(ctx, R.string.comments_deleted, Toast.LENGTH_SHORT).show()
                                } else {
                                    if (snapshot != null) page = snapshot
                                    actionError = R.string.comments_delete_failed to false
                                }
                            }
                        },
                    )
                }
                reportTarget?.let { comment ->
                    CommentReportDialog(
                        onDismiss = { reportTarget = null },
                        onReport = { reason ->
                            reportTarget = null
                            scope.launch {
                                val ok = Social.reportComment(comment.id, reason)
                                actionError = if (ok) R.string.comments_reported to true else R.string.comments_report_failed to false
                            }
                        },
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
                                    ActionRow(R.drawable.ic_reply_arrow, stringResource(R.string.comments_reply)) {
                                        closeActions()
                                        startReply(target)
                                    }
                                    ActionRow(R.drawable.ic_copy, stringResource(R.string.comments_copy)) {
                                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cb.setPrimaryClip(ClipData.newPlainText("comment", target.body))
                                        closeActions()
                                    }
                                    if (target.mine) {
                                        ActionRow(trashPainter(), stringResource(R.string.common_delete)) {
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
    ActionRow(painterResource(icon), label, onClick)
}

@Composable
private fun ActionRow(painter: Painter, label: String, onClick: () -> Unit) {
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
            painter = painter, contentDescription = null, tint = BodyInk,
            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = pop; scaleY = pop; alpha = pop },
        )
        Spacer(Modifier.width(12.dp))
        Text(label, color = BodyInk, fontSize = 16.sp, fontFamily = WorkSans)
    }
}

internal data class ThreadActions(
    val reply: (Social.Comment) -> Unit,
    val actions: (Social.Comment) -> Unit,
    val vote: (Social.Comment, Int) -> Unit, val onBadge: () -> Unit = {},
)
