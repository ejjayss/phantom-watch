package dev.phantomwatch.ui

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.phantomwatch.R
import dev.phantomwatch.social.DevChat
import dev.phantomwatch.social.DevMessage
import dev.phantomwatch.social.DevThreadLogs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

internal val DevChatBg = Bg
internal val DevChatBar = SurfaceColor
internal val DevChatGray = Slate500
internal val DevChatCyan = Cyan
internal val DevSendMuted = Color(0xFF0891B2)
internal val DevChatIn = SurfaceColor
internal val DevFieldBg = Color(0xFF23262B)
internal val DevFieldBorder = Color(0x17FFFFFF)
internal val DevHint = Color(0x6EDBEFFF)
internal val DevIcon = Color(0xB8E0F0FF)
internal val DevAccent = Cyan
internal val DevTeal = Cyan
internal val DevReaction = Color(0xFF2A2A2A)
internal val DevReactionMine = Color(0xFF2A2A2A)

internal class ReactionStore(private val prefs: SharedPreferences) {
    fun load(id: Long): Map<String, Set<String>> {
        val raw = prefs.getString("r$id", null) ?: return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().associate { emoji ->
                val arr = o.getJSONArray(emoji)
                emoji to (0 until arr.length()).map { arr.getString(it) }.toSet()
            }
        }.getOrDefault(emptyMap())
    }

    fun toggle(id: Long, emoji: String, uid: String): Map<String, Set<String>> {
        val cur = HashMap<String, MutableSet<String>>()
        load(id).forEach { (k, v) -> cur[k] = v.toMutableSet() }
        val had = cur[emoji]?.contains(uid) == true
        cur.values.forEach { it.remove(uid) }
        cur.entries.removeAll { it.value.isEmpty() }
        if (!had) cur.getOrPut(emoji) { HashSet() }.add(uid)
        save(id, cur)
        return cur
    }

    fun save(id: Long, map: Map<String, Set<String>>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, org.json.JSONArray(v.toList())) }
        prefs.edit().putString("r$id", o.toString()).apply()
    }
}

private val LocalTz = TimeZone.getDefault()
private val timeLabelCache = ConcurrentHashMap<Long, String>()
private val dayLabelCache = ConcurrentHashMap<Pair<Long, Long>, String>()
private val daySeparatorCache = ConcurrentHashMap<Pair<Long, Long>, String>()

// the app language changes without a process restart
private class DateFormats(val locale: Locale) {
    val time = SimpleDateFormat("h:mm a", locale)
    val monthDay = SimpleDateFormat("MMM d", locale)
    val monthDayYear = SimpleDateFormat("MMM d, yyyy", locale)
    val weekday = SimpleDateFormat("EEE", locale)
}

private var dateFormats = DateFormats(Locale.getDefault())

private fun currentFormats(): DateFormats {
    val locale = Locale.getDefault()
    if (dateFormats.locale == locale) return dateFormats
    dateFormats = DateFormats(locale)
    timeLabelCache.clear()
    dayLabelCache.clear()
    daySeparatorCache.clear()
    return dateFormats
}

private fun todayIndex(): Long = System.currentTimeMillis() / 86_400_000L

private fun isSameDay(t1: Long, t2: Long): Boolean {
    val off1 = LocalTz.getOffset(t1)
    val off2 = LocalTz.getOffset(t2)
    return (t1 + off1) / 86_400_000L == (t2 + off2) / 86_400_000L
}

internal fun sameDay(a: Long, b: Long): Boolean = isSameDay(a, b)

internal fun formatTimeLabel(timestamp: Long): String =
    timeLabelCache.getOrPut(timestamp) {
        val format = currentFormats().time
        synchronized(format) { format.format(Date(timestamp)) }
    }

internal fun formatDayLabel(timestamp: Long): String =
    dayLabelCache.getOrPut(timestamp to todayIndex()) {
        val now = System.currentTimeMillis()
        val yesterday = now - 86_400_000L
        when {
            isSameDay(timestamp, now) -> "TODAY"
            isSameDay(timestamp, yesterday) -> "YESTERDAY"
            else -> {
                val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
                val todayCal = Calendar.getInstance().apply { timeInMillis = now }
                val formats = currentFormats()
                if (now - timestamp < 7 * 24 * 3600 * 1000L) {
                    synchronized(formats.weekday) { formats.weekday.format(Date(timestamp)).uppercase() }
                } else if (cal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR)) {
                    synchronized(formats.monthDay) { formats.monthDay.format(Date(timestamp)).uppercase() }
                } else {
                    synchronized(formats.monthDayYear) { formats.monthDayYear.format(Date(timestamp)).uppercase() }
                }
            }
        }
    }

internal fun formatDaySeparator(timestamp: Long): String =
    daySeparatorCache.getOrPut(timestamp to todayIndex()) {
        val now = System.currentTimeMillis()
        val yesterday = now - 86_400_000L
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        val dayLabel = when {
            isSameDay(timestamp, now) -> "TODAY"
            isSameDay(timestamp, yesterday) -> "YESTERDAY"
            else -> {
                val format = currentFormats().weekday
                synchronized(format) { format.format(Date(timestamp)).uppercase() }
            }
        }
        val hour = cal.get(Calendar.HOUR)
        val minute = cal.get(Calendar.MINUTE)
        val amPm = if (cal.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
        val hourStr = if (hour == 0) "12" else hour.toString()
        "$dayLabel AT $hourStr:${minute.toString().padStart(2, '0')} $amPm"
    }

internal fun formatMessageStatus(timestamp: Long, seen: Boolean = false, withStatus: Boolean = true, statusOnly: Boolean = false): String {
    val status = if (seen) "Seen" else "Sent"
    if (statusOnly) return status
    val now = System.currentTimeMillis()
    val diff = now - timestamp
    val hoursAgo = diff / (1000 * 60 * 60)
    if (hoursAgo < 24) {
        if (!withStatus) {
            if (hoursAgo < 1) return "${diff / (1000 * 60)}m ago"
            return "${hoursAgo}h ago"
        }
        return if (hoursAgo < 1) {
            val minutesAgo = diff / (1000 * 60)
            if (minutesAgo < 1) "$status just now" else "$status ${minutesAgo}m ago"
        } else {
            "$status ${hoursAgo}h ago"
        }
    }
    val yesterday = now - 86_400_000L
    val dayLabel = when {
        isSameDay(timestamp, now) -> "today"
        isSameDay(timestamp, yesterday) -> "yesterday"
        else -> {
            val format = currentFormats().weekday
            synchronized(format) { format.format(Date(timestamp)) }
        }
    }
    return if (withStatus) "$status $dayLabel" else dayLabel
}

@Composable
internal fun SwipeToReplyBox(
    isMine: Boolean,
    onReply: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val thresholdPx = with(density) { 46.dp.toPx() }
    val offsetX = remember(isMine) { Animatable(0f) }
    var ticked by remember(isMine) { mutableStateOf(false) }
    val progress = (kotlin.math.abs(offsetX.value) / thresholdPx).coerceIn(0f, 1f)

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        if (progress > 0f) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                contentAlignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_reply), null,
                    tint = DevTeal,
                    modifier = Modifier.size(26.dp)
                        .graphicsLayer {
                            scaleX = (0.6f + 0.4f * progress) * if (isMine) 1f else -1f
                            scaleY = 0.6f + 0.4f * progress
                            alpha = progress
                        },
                )
            }
        }
        Box(
            Modifier.offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        scope.launch {
                            val here = offsetX.value
                            val next = here + delta * (0.6f / (1f + kotlin.math.abs(here) / 170f))
                            offsetX.snapTo(if (isMine) next.coerceAtMost(0f) else next.coerceAtLeast(0f))
                            val over = kotlin.math.abs(next) >= thresholdPx
                            if (over && !ticked) {
                                ticked = true
                                runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            } else if (!over) ticked = false
                        }
                    },
                    onDragStopped = { velocity ->
                        val passed = kotlin.math.abs(offsetX.value) >= thresholdPx
                        val fling = if (isMine) velocity < -1200f else velocity > 1200f
                        if (passed || (fling && kotlin.math.abs(offsetX.value) > thresholdPx / 2)) {
                            runCatching { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                            onReply()
                        }
                        ticked = false
                        scope.launch { offsetX.animateTo(0f, spring(stiffness = 900f, dampingRatio = 0.8f)) }
                    },
                ),
        ) { content() }
    }
}

@Composable
internal fun ReactionRail(
    reactions: Map<String, Set<String>>,
    me: String?,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sorted = remember(reactions, me) {
        reactions.entries.filter { it.value.isNotEmpty() }
            .map { it.key to it.value.size }
            .sortedByDescending { it.second }
    }
    if (sorted.isEmpty()) return
    val summary = sorted.size > 1
    val first = sorted.first().first
    val total = sorted.sumOf { it.second }
    val single = !summary && total == 1
    val shape = if (single) CircleShape else RoundedCornerShape(14.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        Box(
            Modifier.height(28.dp)
                .shadow(1.5.dp, shape)
                .clip(shape)
                .background(DevReaction)
                .border(1.5.dp, DevChatBg, shape)
                .combinedClickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = { onToggle(first) },
                )
                .then(if (single) Modifier.width(28.dp) else Modifier.padding(horizontal = 7.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                val files = if (summary) sorted.take(3).map { it.first } else listOf(first)
                files.forEach { key ->
                    ReactionFiles.getOrNull(key.toIntOrNull() ?: -1)?.let { ReactionArt(it, 18.dp, static = true) }
                }
                if (total > 1) {
                    Text("$total", color = Color.White, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ReplyHeader(mine: Boolean, peerName: String, peerIsDev: Boolean = false) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_reply), null,
            tint = DevChatGray,
            modifier = Modifier.size(14.dp).graphicsLayer {
                scaleX = if (mine) 1f else -1f
                scaleY = 1f
            },
        )
        Spacer(Modifier.width(4.dp))
        Text(
            when {
                mine -> stringResource(R.string.dev_chat_replied_you, peerName)
                peerIsDev -> stringResource(R.string.dev_chat_dev_replied_me)
                else -> stringResource(R.string.dev_chat_replied_me, peerName)
            },
            color = DevChatGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuoteBubble(quote: String, mine: Boolean, onJump: (() -> Unit)?) {
    Box(
        Modifier
            .clip(
                RoundedCornerShape(
                    topStart = 18.dp, topEnd = 18.dp,
                    bottomStart = if (mine) 18.dp else 8.dp,
                    bottomEnd = if (mine) 8.dp else 18.dp,
                ),
            )
            .background(DevReaction)
            .then(
                if (onJump != null) Modifier.combinedClickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onJump,
                ) else Modifier,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(
            quote, color = DevChatGray, fontSize = 13.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DevBubble(ui: DevChatUi, msg: DevMessage, args: DevBubbleArgs) {
    Column(horizontalAlignment = if (args.mine) Alignment.End else Alignment.Start) {
        DevBubbleDayMarker(msg.at, args.expanded)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (args.mine) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Bottom,
        ) {
            if (!args.mine) DevBubbleAvatar(args)
            SwipeToReplyBox(
                isMine = args.mine,
                onReply = { ui.replyWith(msg) },
                modifier = Modifier.fillMaxWidth(0.85f),
            ) {
                DevBubbleContent(ui, msg, args)
            }
        }
        DevBubbleStatus(msg, args)
    }
}

@Composable
private fun DevBubbleAvatar(args: DevBubbleArgs) {
    if (args.isLast) {
        Box(Modifier.offset(y = if (args.peerIsDev) (-8).dp else 0.dp)) {
            AvatarImage(args.peerAvatar ?: ANONYMOUS_AVATAR, args.peerName, 28.dp)
        }
    } else {
        Spacer(Modifier.width(28.dp))
    }
    Spacer(Modifier.width(6.dp))
}

@Composable
private fun DevBubbleDayMarker(at: Long, expanded: Boolean) {
    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                formatDaySeparator(at),
                color = DevChatGray.copy(alpha = 0.6f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.3.sp,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DevBubbleContent(ui: DevChatUi, msg: DevMessage, args: DevBubbleArgs) {
    val quote = msg.replyQuote
    val hasImage = msg.image != null || msg.localImage != null
    Column(horizontalAlignment = if (args.mine) Alignment.End else Alignment.Start) {
        if (quote != null) {
            ReplyHeader(args.mine, args.peerName, args.peerIsDev)
            Spacer(Modifier.height(4.dp))
            QuoteBubble(
                quote = quote,
                mine = args.mine,
                onJump = msg.replyToId?.let { id -> { args.onJumpTo(id) } },
            )
        }
        Box {
            DevBubbleShell(ui, msg, args, hasImage, quote)
            if (msg.edited) DevEditedBadge(Modifier.align(if (args.mine) Alignment.TopEnd else Alignment.TopStart), args.mine)
            if (args.reactions.isNotEmpty()) {
                ReactionRail(
                    args.reactions, ui.me, { ui.react(msg.id, it) },
                    modifier = Modifier
                        .align(if (args.mine) Alignment.BottomEnd else Alignment.BottomStart)
                        .offset(x = if (args.mine) 2.dp else (-2).dp, y = 12.dp),
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DevBubbleShell(
    ui: DevChatUi,
    msg: DevMessage,
    args: DevBubbleArgs,
    hasImage: Boolean,
    quote: String?,
) {
    var anchorPos by remember { mutableStateOf(Offset.Zero) }
    var anchorSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val shape = bubbleShape(args.mine, args.isFirst, args.isLast)
    Box(
        Modifier
            .offset(y = if (quote != null) (-8).dp else 0.dp)
            .onGloballyPositioned { coords ->
                anchorPos = coords.positionInWindow()
                anchorSize = coords.size
            }
            .shadow(2.dp, shape)
            .clip(shape)
            .background(
                when {
                    hasImage -> Color(0xFF1B1D21)
                    args.mine -> DevChatCyan
                    else -> DevChatIn
                },
            )
            .then(
                if (hasImage) Modifier.border(1.dp, DevChatGray.copy(alpha = 0.2f), shape)
                else Modifier,
            )
            .combinedClickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {
                    if (hasImage) ui.viewerId = msg.id
                    else ui.expand(if (ui.expandedId == msg.id) null else msg.id)
                },
                onLongClick = { args.onLongPress(anchorPos, anchorSize) },
            )
            .padding(bubblePadding(hasImage, args.reactions.isNotEmpty())),
    ) {
        DevBubbleInner(msg, args.mine, hasImage)
    }
}

private fun bubbleShape(mine: Boolean, isFirst: Boolean, isLast: Boolean): RoundedCornerShape =
    if (mine) {
        RoundedCornerShape(
            topStart = 20.dp,
            topEnd = if (isFirst) 20.dp else 6.dp,
            bottomStart = 20.dp,
            bottomEnd = if (isLast) 20.dp else 6.dp,
        )
    } else {
        RoundedCornerShape(
            topStart = if (isFirst) 20.dp else 6.dp,
            topEnd = 20.dp,
            bottomStart = if (isLast) 20.dp else 6.dp,
            bottomEnd = 20.dp,
        )
    }

private fun bubblePadding(hasImage: Boolean, hasReactions: Boolean) = PaddingValues(
    start = if (hasImage) 4.dp else 14.dp,
    end = if (hasImage) 4.dp else 14.dp,
    top = if (hasImage) 4.dp else 10.dp,
    bottom = when {
        hasImage -> 4.dp
        hasReactions -> 16.dp
        else -> 10.dp
    },
)

@Composable
private fun DevBubbleInner(msg: DevMessage, mine: Boolean, hasImage: Boolean) {
    Column {
        if (hasImage) DevPhoto(msg.image, msg.localImage, msg.imageW, msg.imageH)
        if (msg.body.isNotEmpty()) {
            if (hasImage) Spacer(Modifier.height(6.dp))
            Text(
                msg.body,
                color = if (hasImage) Color(0xFFE8EAED) else if (mine) Color.Black else Color(0xFFE8EAED),
                fontSize = 14.sp, lineHeight = 20.sp,
                modifier = if (hasImage) Modifier.padding(horizontal = 10.dp) else Modifier,
            )
        }
    }
}

@Composable
private fun DevEditedBadge(modifier: Modifier, mine: Boolean) {
    Box(
        modifier
            .offset(x = if (mine) 5.dp else (-5).dp, y = (-5).dp)
            .size(18.dp)
            .shadow(1.5.dp, CircleShape)
            .clip(CircleShape)
            .background(DevChatBg)
            .border(1.5.dp, DevChatBg, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_edit),
            stringResource(R.string.dev_chat_edited),
            tint = DevChatCyan,
            modifier = Modifier.size(11.dp),
        )
    }
}

@Composable
private fun DevBubbleStatus(msg: DevMessage, args: DevBubbleArgs) {
    val status = when {
        args.expanded -> formatMessageStatus(msg.at, seen = msg.read, statusOnly = true)
        args.receipt != null -> args.receipt
        else -> null
    }
    if (status != null) {
        Spacer(Modifier.height(3.dp))
        Text(
            status,
            color = DevChatGray,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = if (args.mine) 4.dp else 34.dp, end = 4.dp),
        )
    }
    Spacer(Modifier.height(if (args.isLast) 12.dp else 2.dp))
}

internal data class DevBubbleArgs(
    val mine: Boolean,
    val isFirst: Boolean,
    val isLast: Boolean,
    val peerName: String,
    val peerAvatar: String?,
    val peerIsDev: Boolean,
    val expanded: Boolean,
    val reactions: Map<String, Set<String>>,
    val receipt: String?,
    val onLongPress: (Offset, androidx.compose.ui.unit.IntSize) -> Unit,
    val onJumpTo: (Long) -> Unit,
)

@Composable
internal fun ComposerReplyHeader(title: String, preview: String, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_reply), null, tint = DevAccent,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title, color = DevAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                preview, color = DevChatGray, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_close), null, tint = DevChatGray,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

internal fun photoQuote(msg: DevMessage, photo: String): String =
    msg.body.ifEmpty { if (msg.image != null) photo else "" }

// local owns my own uid, remote owns everyone else, so a stale poll cannot drop my pick
internal fun mergeReactions(
    local: Map<Long, Map<String, Set<String>>>,
    remote: Map<Long, Map<String, Set<String>>>,
    me: String?,
): Map<Long, Map<String, Set<String>>> {
    val out = HashMap<Long, Map<String, Set<String>>>()
    for (id in local.keys + remote.keys) {
        val m = HashMap<String, MutableSet<String>>()
        val mine = local.containsKey(id)
        remote[id]?.forEach { (emoji, users) ->
            val rest = if (mine) users.filterTo(HashSet()) { it != me } else users.toMutableSet()
            if (rest.isNotEmpty()) m[emoji] = rest
        }
        local[id]?.forEach { (emoji, users) -> m.getOrPut(emoji) { HashSet() }.addAll(users) }
        if (m.isNotEmpty()) out[id] = m
    }
    return out
}

@Composable
internal fun DevLogsPane(devChat: DevChat, thread: String, onBack: () -> Unit) {
    var logs by remember { mutableStateOf(DevThreadLogs("", 0)) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(thread, tick) {
        logs = devChat.threadLogs(thread)
        delay(5000)
        tick++
    }
    val stamp = if (logs.at > 0) {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(logs.at))
    } else ""
    val title = stringResource(R.string.dev_chat_logs_title) + if (stamp.isEmpty()) "" else " · $stamp"
    LogsViewerScreen(
        lines = logs.text.lines().filter { it.isNotEmpty() },
        title = title,
        onBack = onBack,
    )
}
