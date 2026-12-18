package dev.phantomwatch.ui

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.phantomwatch.R
import dev.phantomwatch.core.PushOpen
import dev.phantomwatch.core.ioDispatcher
import dev.phantomwatch.data.Title
import dev.phantomwatch.data.Tmdb
import dev.phantomwatch.data.TmdbHost
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.player.ThumbButton
import dev.phantomwatch.player.TrailerBridge
import dev.phantomwatch.social.Social
import dev.phantomwatch.social.markNotificationReadForComment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private data class Clip(val title: Title, val key: String)

private enum class ClipStage { Idle, Prewarm, Active }

private val clipKeys = ConcurrentHashMap<String, String>()

internal suspend fun clipKeyOf(t: Title): String? {
    val id = "${t.kind}:${t.id}"
    clipKeys[id]?.let { return it }
    return Tmdb.clipKey(TmdbHost.key, t.kind, t.id)?.also { clipKeys[id] = it }
}

internal fun preloadClips(titles: List<Title>, scope: CoroutineScope, social: dev.phantomwatch.social.Social) {
    TrailerBridge.warm()
    scope.launch {
        if (titles.isEmpty()) return@launch
        coroutineScope {
            titles.forEach { t -> launch { withContext(ioDispatcher) { clipKeyOf(t) } } }
        }
        val first = titles.firstNotNullOfOrNull { t -> clipKeys["${t.kind}:${t.id}"] } ?: return@launch
        withContext(ioDispatcher) { TrailerBridge.resolve(first) }
    }
    scope.launch {
        coroutineScope {
            titles.forEach { t ->
                launch {
                    withContext(ioDispatcher) {
                        social.preloadCounts(t.kind, t.id.toIntOrNull() ?: 0)
                    }
                }
            }
        }
    }
}

private fun warmClips(titles: List<Title>): List<Clip> {
    val slots = arrayOfNulls<Clip>(titles.size)
    titles.forEachIndexed { i, t ->
        clipKeys["${t.kind}:${t.id}"]?.let { slots[i] = Clip(t, it) }
    }
    var n = 0
    while (n < slots.size && slots[n] != null) n++
    return slots.take(n).filterNotNull()
}

private suspend fun loadClips(titles: List<Title>, publish: (List<Clip>) -> Unit) {
    TrailerBridge.warm()
    val slots = arrayOfNulls<Clip>(titles.size)
    titles.forEachIndexed { i, t ->
        clipKeys["${t.kind}:${t.id}"]?.let { slots[i] = Clip(t, it) }
    }

    fun publishReady() {
        var n = 0
        while (n < slots.size && slots[n] != null) n++
        publish(slots.take(n).filterNotNull())
    }
    coroutineScope {
        titles.forEachIndexed { i, t ->
            if (slots[i] == null) launch {
                val k = withContext(ioDispatcher) { clipKeyOf(t) } ?: return@launch
                slots[i] = Clip(t, k)
                publishReady()
            }
        }
    }
}

// one player at a time, pager that composes player per page churns codec and stalls
@Composable
fun ClipsScreen(
    titles: List<Title>,
    onOpen: (Title) -> Unit,
    paused: Boolean = false,
    modifier: Modifier = Modifier,
    onCommentsOpenChange: (Boolean) -> Unit = {},
) {
    val social = LocalAppContainer.current.social
    val seed = remember(titles) { warmClips(titles) }
    var clips by remember(titles) { mutableStateOf(seed) }
    var loading by remember(titles) { mutableStateOf(seed.isEmpty() && titles.isNotEmpty()) }
    var commentsFor by remember { mutableStateOf<Title?>(null) }
    var pushTitle by remember { mutableStateOf<Title?>(null) }
    var commentTargetId by remember { mutableStateOf(0L) }
    val pager = rememberPagerState(pageCount = { clips.size })
    val sheetDrag = remember { SheetDragBridge() }
    val density = LocalDensity.current
    val navBottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    // tab pill floats over feed at navBottom + 8 + 64 so chrome starts 16 above
    val tabClear = navBottom + 76.dp

    LaunchedEffect(commentsFor) { onCommentsOpenChange(commentsFor != null) }
    DisposableEffect(Unit) {
        onDispose { onCommentsOpenChange(false) }
    }

    LaunchedEffect(titles) {
        loadClips(titles) { ready ->
            clips = ready
            loading = false
        }
        loading = false
    }

    LaunchedEffect(PushOpen.comment, clips, loading) {
        val target = PushOpen.comment ?: return@LaunchedEffect
        val idx = clips.indexOfFirst {
            it.title.id == target.tmdbId.toString() && it.title.kind == target.kind
        }
        if (idx >= 0) {
            PushOpen.comment = null
            pager.scrollToPage(idx)
            commentTargetId = target.commentId
            pushTitle = null
            commentsFor = clips[idx].title
            withContext(ioDispatcher) { social.markNotificationReadForComment(target.commentId) }
        } else if (!loading) {
            PushOpen.comment = null
            pushTitle = Title(
                id = target.tmdbId.toString(), kind = target.kind, title = "", poster = null,
            )
            commentTargetId = target.commentId
            withContext(ioDispatcher) { social.markNotificationReadForComment(target.commentId) }
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading -> CircularProgressIndicator(color = Cyan, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.Center).size(32.dp))
            clips.isEmpty() -> Text(
                stringResource(R.string.clips_empty), color = Slate400, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            else -> {
                val curKey = clips.getOrNull(pager.currentPage)?.key
                val nextKey = clips.getOrNull(pager.currentPage + 1)?.key
                LaunchedEffect(curKey, nextKey) {
                    curKey?.let { withContext(ioDispatcher) { TrailerBridge.resolve(it) } }
                    nextKey?.let { withContext(ioDispatcher) { TrailerBridge.resolve(it) } }
                }
                val warm = pager.currentPage + 1
                VerticalPager(
                    state = pager, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = commentsFor == null,
                ) { page ->
                    ClipPage(
                        clip = clips[page],
                        stage = when (page) {
                            pager.currentPage -> ClipStage.Active
                            warm -> ClipStage.Prewarm
                            else -> ClipStage.Idle
                        },
                        paused = paused,
                        tabClear = tabClear,
                        commentsOpen = commentsFor != null && page == pager.currentPage,
                        sheetDrag = sheetDrag,
                        onOpen = onOpen,
                        onComments = { commentsFor = it },
                        onDismissComments = { commentsFor = null
                            commentTargetId = 0L },
                        targetCommentId = commentTargetId,
                    )
                }
            }
        }
        pushTitle?.let { t ->
            // standalone sheet sits under the floating tab pill like all other
            // clips chrome, so lift it by the pill height; the system nav
            // inset itself is applied inside the sheet
            Box(Modifier.fillMaxSize().padding(bottom = tabClear - navBottom)) {
                CommentsSheet(
                    t, scrim = true, hostDriven = false, topInset = true, targetCommentId = commentTargetId,
                    onDismiss = { pushTitle = null
                        commentTargetId = 0L },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClipPage(
    clip: Clip, stage: ClipStage, paused: Boolean, tabClear: Dp,
    commentsOpen: Boolean, sheetDrag: SheetDragBridge, onOpen: (Title) -> Unit, onComments: (Title) -> Unit,
    onDismissComments: () -> Unit,
    targetCommentId: Long = 0L,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val dir = LocalLayoutDirection.current
        val side = with(density) {
            maxOf(WindowInsets.navigationBars.getRight(this, dir), WindowInsets.displayCutout.getRight(this, dir)).toDp()
        }
        val cap = minOf(with(density) { 20.sp.toDp() * 10 }, (maxHeight - tabClear - 48.dp) * 0.55f)
        val frame = ClipFrame(tabClear, side, cap)
        val reel = minOf(640.dp, maxHeight * 0.85f)
        LaunchedEffect(commentsOpen) {
            if (!commentsOpen) {
                sheetDrag.slidePx = 0f
                sheetDrag.offsetPx = 0f
                sheetDrag.closing = false
            }
        }
        val topInset = maxOf(
            WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding(),
        )
        var aspect by remember(clip.key) { mutableFloatStateOf(16f / 9f) }
        // strip height is fixed, sheet gets the rest; the picture zooms to fill it
        val anchorH = ((minOf(reel, maxWidth) * 9f / 16f) + topInset).coerceIn(maxHeight * 0.18f, maxHeight * 0.5f)
        val tyAnchor = -(maxHeight - anchorH) / 2f
        val sheetHeightPx = with(density) { (maxHeight - anchorH).toPx() }
        val videoShift: () -> Dp = {
            if (!commentsOpen) 0.dp
            else {
                val slide = sheetDrag.slidePx
                val drag = sheetDrag.offsetPx
                val base = tyAnchor * (1f - (slide / sheetHeightPx).coerceIn(0f, 1f))
                (base + with(density) { drag.toDp() } / 2f).coerceAtMost(0.dp)
            }
        }
        // picture scales to fill the fixed strip plus the corner radius, so it runs under the sheet corners
        val renderedH = minOf(reel, maxWidth) / aspect
        val stripH = anchorH - topInset
        val openScale = ((stripH + CommentsSheetCorner) / renderedH).coerceIn(1f, 1.5f)
        val drop = (renderedH * openScale - stripH).coerceAtLeast(0.dp) / 2f
        val openness: () -> Float = {
            if (!commentsOpen) 0f
            else (1f - (sheetDrag.slidePx / sheetHeightPx).coerceIn(0f, 1f) - sheetDrag.offsetPx / sheetHeightPx).coerceIn(0f, 1f)
        }
        val openScaleAnim by animateFloatAsState(openScale, tween(480, easing = FastOutSlowInEasing), label = "openScale")
        val dropAnim by animateDpAsState(drop, tween(480, easing = FastOutSlowInEasing), label = "drop")
        val videoScale: () -> Float = { 1f + (openScaleAnim - 1f) * openness() }
        val videoShiftDown: () -> Dp = { videoShift() + dropAnim * openness() }
        val overlayAlpha = remember(clip.key) { Animatable(1f) }
        LaunchedEffect(commentsOpen, sheetDrag.closing) {
            overlayAlpha.animateTo(
                if (commentsOpen && !sheetDrag.closing) 0f else 1f,
                tween(480, easing = FastOutSlowInEasing),
            )
        }
        Box(
            Modifier.align(Alignment.TopCenter).width(reel).fillMaxHeight()
                .padding(top = topInset).clipToBounds(),
        ) {
            CompositionLocalProvider(LocalTrailerAspect provides { aspect = it }) {
                ClipVideo(
                    clip, stage, paused, frame, progress = !commentsOpen || sheetDrag.closing,
                    controls = !commentsOpen || sheetDrag.closing,
                    shift = videoShiftDown, scale = videoScale,
                )
            }
            if (commentsOpen) {
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = stringResource(R.string.comments_close),
                    ) { sheetDrag.closeSignal++ },
                )
            }
            if (!commentsOpen || sheetDrag.closing || overlayAlpha.value > 0f) {
                Box(
                    Modifier.fillMaxSize().offset { IntOffset(0, videoShift().roundToPx()) }
                        .graphicsLayer { alpha = overlayAlpha.value },
                ) {
                    ClipOverlay(clip, frame, onOpen) { title ->
                        sheetDrag.slidePx = sheetHeightPx
                        sheetDrag.offsetPx = 0f
                        onComments(title)
                    }
                }
            }
        }
        if (commentsOpen) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(maxHeight - anchorH),
            ) {
                CompositionLocalProvider(LocalSheetDragBridge provides sheetDrag) {
                    CommentsSheet(clip.title, scrim = false, hostDriven = true, onDismiss = onDismissComments, targetCommentId = targetCommentId)
                }
            }
        }
    }
}

private data class ClipFrame(val tabClear: Dp, val side: Dp, val cap: Dp)

@Composable
private fun ClipVideo(
    clip: Clip,
    stage: ClipStage,
    paused: Boolean,
    frame: ClipFrame,
    progress: Boolean,
    controls: Boolean,
    shift: () -> Dp,
    scale: () -> Float,
) {
    val art = clip.title.backdrop ?: clip.title.poster
    if (stage != ClipStage.Idle) {
        CompositionLocalProvider(
            LocalTrailerChrome provides TrailerChrome(
                progress = progress,
                bottomInset = frame.tabClear,
                muteOverPlay = true,
                controls = controls,
                prewarm = stage == ClipStage.Prewarm,
                paused = paused,
            ),
        ) {
            TrailerHero(
                videoId = clip.key, poster = art,
                modifier = Modifier.fillMaxSize().offset { IntOffset(0, shift().roundToPx()) }
                    .graphicsLayer { val s = scale()
                        scaleX = s
                        scaleY = s }, fit = true,
            )
        }
    } else if (art != null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = art, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    .offset { IntOffset(0, shift().roundToPx()) }
                    .graphicsLayer { val s = scale()
                        scaleX = s
                        scaleY = s },
            )
        }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.42f),
                0.22f to Color.Transparent,
                0.5f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.94f),
            ),
        ),
    )
}

@Composable
private fun BoxScope.ClipOverlay(clip: Clip, frame: ClipFrame, onOpen: (Title) -> Unit, onComments: (Title) -> Unit) {
    Column(
        Modifier.align(Alignment.BottomStart)
            .padding(start = 16.dp, end = 108.dp + frame.side, bottom = frame.tabClear + 48.dp)
            .fillMaxWidth(),
    ) {
        Column(Modifier.clickable { onOpen(clip.title) }) {
            Text(
                clip.title.title, color = Color.White, fontSize = 23.sp, lineHeight = 27.sp,
                fontFamily = Lilita, fontWeight = FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            ClipTags(clip.title, Modifier.padding(top = 7.dp))
        }
        clip.title.overview?.takeIf { it.isNotBlank() }?.let { ClipOverview(it, frame.cap) }
    }
    ClipPoster(clip.title, frame.side, frame.tabClear, onOpen)
    ClipActions(frame.side, frame.tabClear, clip.title, onComments)
}

@Composable
private fun BoxScope.ClipActions(side: Dp, tabClear: Dp, title: Title, onComments: (Title) -> Unit) {
    val social = LocalAppContainer.current.social
    val tmdbId = title.id.toIntOrNull() ?: 0
    var stats by remember(title.kind, title.id) {
        mutableStateOf(social.cachedStats(title.kind, tmdbId) ?: Social.Stats())
    }
    LaunchedEffect(title.kind, title.id) {
        if (tmdbId > 0) {
            social.stats(title.kind, tmdbId)?.let { stats = it.copy(comments = stats.comments) }
            social.commentCount(title.kind, tmdbId)?.let { stats = stats.copy(comments = it) }
        }
    }
    val scope = rememberCoroutineScope()
    val cast: (Int) -> Unit = { v ->
        val prev = stats
        if (social.enabled && tmdbId > 0) {
            stats = prev.toggled(v)
            scope.launch { stats = social.vote(title.kind, tmdbId, v)?.copy(comments = stats.comments) ?: prev }
        }
    }
    Column(
        Modifier.align(Alignment.BottomEnd)
            .padding(end = 12.dp + side, bottom = tabClear + 140.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ThumbButton(stats, 32.dp, cast, tint = Color.White)
            ClipCount(stats.likes)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .clickable { if (tmdbId > 0) onComments(title) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_comment),
                    contentDescription = stringResource(R.string.comments_title),
                    tint = Color.White, modifier = Modifier.size(32.dp),
                )
            }
            ClipCount(stats.comments)
        }
        val ctx = LocalContext.current
        ClipAction(R.drawable.ic_reply, stringResource(R.string.common_share)) { Toast.makeText(ctx, R.string.comments_coming_soon, Toast.LENGTH_SHORT).show() }
    }
}

@Composable
private fun ClipCount(value: Int) {
    if (value > 0) {
        Text(
            compactCount(value), color = Color.White, fontSize = 12.sp, lineHeight = 14.sp,
            fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun ClipAction(icon: Int, label: String, onClick: () -> Unit = {}) {
    Icon(painterResource(icon), contentDescription = label, tint = Color.White, modifier = Modifier.size(32.dp).clickable(onClick = onClick))
}

@Composable
private fun BoxScope.ClipPoster(t: Title, side: Dp, tabClear: Dp, onOpen: (Title) -> Unit) {
    val poster = t.poster ?: return
    AsyncImage(
        model = poster, contentDescription = t.title, contentScale = ContentScale.Crop,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 15.dp + side, bottom = tabClear + 34.dp)
            .size(88.dp).clip(CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
            .clickable { onOpen(t) },
    )
}

@Composable
private fun ClipTags(t: Title, modifier: Modifier = Modifier) {
    val rating = t.rating?.takeIf { it > 0.0 }?.let { "%.1f".format(it) }
    val rest = listOfNotNull(
        t.year?.takeIf { it.isNotBlank() },
        stringResource(if (t.kind == "tv") R.string.detail_kind_series else R.string.detail_kind_movie),
    ).joinToString("  •  ")
    val tint = Color.White.copy(alpha = 0.86f)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (rating != null) {
            Icon(painterResource(R.drawable.ic_star), contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Text(rating, color = tint, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, end = 10.dp))
        }
        Text(
            if (rating != null) "•  $rest" else rest, color = tint, fontSize = 13.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ClipOverview(overview: String, cap: Dp) {
    var open by remember(overview) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val touch = remember { MutableInteractionSource() }
    val scrolls = open && scroll.maxValue > 0
    LaunchedEffect(open) { if (!open) scroll.scrollTo(0) }
    Text(
        text = clipBody(overview, open), color = Color.White.copy(alpha = 0.94f), fontSize = 14.sp, lineHeight = 20.sp,
        maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 10.dp)
            .animateContentSize()
            .heightIn(max = cap)
            .then(if (scrolls) Modifier.nestedScroll(KeepPageScroll) else Modifier)
            .then(if (open) Modifier.verticalScroll(scroll) else Modifier)
            .clickable(interactionSource = touch, indication = null) { open = !open },
    )
}

private object KeepPageScroll : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = Offset(0f, available.y)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(0f, available.y)
}

private fun clipBody(overview: String, open: Boolean) = buildAnnotatedString {
    val flat = overview.replace('\n', ' ').trim()
    if (open) {
        append(flat)
        append("  ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("less") }
        return@buildAnnotatedString
    }
    if (flat.length <= 44) return@buildAnnotatedString append(flat)
    append(flat.take(44).substringBeforeLast(' '))
    append(" … ")
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("more") }
}
