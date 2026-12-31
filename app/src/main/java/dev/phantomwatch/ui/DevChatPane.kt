package dev.phantomwatch.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.social.DevChatCache
import dev.phantomwatch.social.DevDraft
import dev.phantomwatch.social.DevMessage
import kotlinx.coroutines.launch

@Composable
internal fun DevChatPane(ui: DevChatUi, thread: String?, loaded: Boolean) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val composer = remember(thread, ui) { DevChatComposer(ui, thread) }
    val composerFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    if (ui.replyTo != null) composer.lastReply = ui.replyTo
    LaunchedEffect(ui.messages.size) {
        if (listState.firstVisibleItemIndex <= 1) {
            runCatching { listState.animateScrollToItem(0) }
        }
    }
    LaunchedEffect(thread) { ui.replyWith(null) }
    LaunchedEffect(ui.replyTo?.id) {
        if (ui.replyTo != null) {
            composerFocus.requestFocus()
            keyboard?.show()
        }
    }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(onTap = { focusManager.clearFocus() })
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            DevMessageList(ui, listState, Modifier.weight(1f).fillMaxWidth(), loaded)
            DevComposerBar(ui, composer, composerFocus)
        }
        val clip = LocalClipboardManager.current
        DevMessageActionsHost(devMessageActions(ui, composer, focusManager, clip))
    }
}

private fun devMessageActions(
    ui: DevChatUi,
    composer: DevChatComposer,
    focusManager: androidx.compose.ui.focus.FocusManager,
    clipboard: androidx.compose.ui.platform.ClipboardManager,
): DevMessageActions = DevMessageActions(
    spotlight = ui.spotlight,
    me = ui.me,
    deleteTarget = composer.deleteTarget,
    onDismiss = { ui.clearSpotlight() },
    onReact = { m, i -> ui.react(m.id, i.toString()) },
    onReply = { m -> ui.replyWith(m) },
    onCopy = { m ->
        runCatching { clipboard.setText(AnnotatedString(m.body)) }
            .onSuccess { Toast.makeText(ui.ctx, R.string.dev_chat_copied, Toast.LENGTH_SHORT).show() }
    },
    onEdit = { m ->
        composer.editing = m
        ui.replyWith(null)
        composer.updateDraft(m.body)
        focusManager.clearFocus()
    },
    onDeleteAsk = { composer.deleteTarget = it },
    onDelete = { m ->
        ui.localRemove(m)
        ui.scope.launch {
            if (!ui.devChat.delete(m.id)) {
                ui.localAdd(m)
                android.os.Handler(android.os.Looper.getMainLooper())
                    .post { Toast.makeText(ui.ctx, R.string.dev_chat_delete_failed, Toast.LENGTH_SHORT).show() }
            }
        }
    },
)

@Composable
private fun DevMessageList(ui: DevChatUi, listState: LazyListState, modifier: Modifier, loaded: Boolean) {
    val rev = ui.messages.asReversed()
    val myLastId = rev.firstOrNull { it.sender == ui.me }?.id
    LazyColumn(
        reverseLayout = true,
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (rev.isEmpty()) {
            item { DevChatEmpty(loaded) }
        }
        items(rev, key = { m -> ui.keyAlias[m.id] ?: m.id }) { m ->
            DevMessageItem(ui, m, rev, listState, myLastId)
        }
        if (ui.hasOlder && rev.isNotEmpty()) {
            item {
                LaunchedEffect(ui.older.size) { ui.loadOlder() }
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(
                        color = DevChatCyan, strokeWidth = 2.dp, modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

private fun dayStamp(rev: List<DevMessage>, i: Int, m: DevMessage): String? {
    val older = rev.getOrNull(i + 1)
    val newDay = i == rev.size - 1 || (older != null && !sameDay(m.at, older.at))
    if (newDay) return formatDayLabel(m.at)
    val bigGap = older != null && sameDay(m.at, System.currentTimeMillis()) && m.at - older.at >= 30 * 60_000L
    return if (bigGap) formatTimeLabel(m.at) else null
}

private fun bubbleEdges(rev: List<DevMessage>, i: Int, m: DevMessage): Pair<Boolean, Boolean> {
    val older = rev.getOrNull(i + 1)
    val newer = rev.getOrNull(i - 1)
    val amReply = m.replyQuote != null
    val first = amReply || older == null || older.sender != m.sender || older.replyQuote != null
    val last = amReply || newer == null || newer.sender != m.sender || newer.replyQuote != null
    return first to last
}

@Composable
private fun DevMessageItem(
    ui: DevChatUi,
    m: DevMessage,
    rev: List<DevMessage>,
    listState: LazyListState,
    myLastId: Long?,
) {
    val i = rev.indexOfFirst { it.id == m.id }
    val stamp = dayStamp(rev, i, m)
    val (isFirst, isLast) = bubbleEdges(rev, i, m)
    val mine = m.sender == ui.me
    val receipt = when {
        m.id == myLastId && m.id < 0 -> stringResource(R.string.dev_chat_sending)
        m.id == myLastId && ui.expandedId != m.id -> formatMessageStatus(m.at, seen = m.read)
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().alpha(if (ui.spotlight?.first?.id == m.id) 0f else 1f),
    ) {
        if (stamp != null) DevDayStamp(stamp)
        DevBubble(
            ui,
            m,
            DevBubbleArgs(
                mine = mine,
                isFirst = isFirst,
                isLast = isLast,
                peerName = devChatPeerName(ui),
                peerAvatar = ui.activeAvatar,
                peerIsDev = !ui.isDev,
                expanded = ui.expandedId == m.id,
                reactions = ui.reactions[m.id].orEmpty(),
                receipt = receipt,
                onLongPress = { pos, size -> ui.spotlightOn(m, pos to size) },
                onJumpTo = { id ->
                    val idx = rev.indexOfFirst { it.id == id }
                    if (idx >= 0) ui.scope.launch { listState.animateScrollToItem(idx) }
                    ui.expand(id)
                },
            ),
        )
    }
}

@Composable
private fun DevDayStamp(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        Text(
            label,
            color = DevChatGray.copy(alpha = 0.6f), fontSize = 11.sp,
            fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LazyItemScope.DevChatEmpty(loaded: Boolean) {
    Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
        if (!loaded) {
            androidx.compose.material3.CircularProgressIndicator(
                color = DevChatCyan, strokeWidth = 2.dp, modifier = Modifier.size(28.dp),
            )
            return@Box
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.width(280.dp).height(138.dp).clipToBounds().offset(x = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.requiredSize(280.dp)) {
                    SkullHero(280.dp, asset = "animated/chat-dev.json")
                }
            }
            Text(
                stringResource(R.string.dev_chat_empty_title),
                color = Slate400, fontSize = 17.sp, fontFamily = Lilita,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                stringResource(R.string.dev_chat_empty_body),
                color = Slate500, fontSize = 12.sp, fontFamily = WorkSans,
                modifier = Modifier.padding(top = 6.dp, start = 32.dp, end = 32.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DevComposerBar(ui: DevChatUi, composer: DevChatComposer, focusRequester: FocusRequester) {
    val fieldInteraction = remember { MutableInteractionSource() }
    val fieldFocused by fieldInteraction.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    BackHandler(enabled = fieldFocused) { focusManager.clearFocus() }
    Column(
        Modifier.fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(DevFieldBg).padding(4.dp),
        ) {
            composer.photoBytes?.let { DevComposerPhoto(it) { composer.photoBytes = null } }
            DevComposerHeaders(ui, composer)
            DevComposerField(ui, composer, focusRequester, fieldInteraction)
        }
    }
}

@Composable
private fun DevComposerHeaders(ui: DevChatUi, composer: DevChatComposer) {
    composer.editing?.let { e ->
        ComposerReplyHeader(
            title = stringResource(R.string.dev_chat_editing),
            preview = e.body,
            onClose = {
                composer.editing = null
                composer.clearDraft()
            },
        )
    }
    AnimatedVisibility(
        visible = ui.replyTo != null,
        enter = fadeIn() + androidx.compose.animation.expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        composer.lastReply?.let { q ->
            ComposerReplyHeader(
                title = if (q.sender == ui.me) stringResource(R.string.dev_chat_reply_to_self)
                else stringResource(R.string.dev_chat_reply_to_name, devChatPeerName(ui)),
                preview = photoQuote(q, stringResource(R.string.dev_chat_photo)),
                onClose = { ui.replyWith(null) },
            )
        }
    }
}

@Composable
private fun DevComposerPhoto(bytes: ByteArray, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 10.dp, top = 10.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))) {
            val bmp = remember(bytes) {
                runCatching {
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
            if (bmp != null) {
                Image(
                    bmp, null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(64.dp),
                )
            }
            Box(
                Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape)
                    .background(Color(0xCC000000))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_close), null,
                    tint = Color.White, modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun DevComposerField(
    ui: DevChatUi,
    composer: DevChatComposer,
    focusRequester: FocusRequester,
    interactionSource: MutableInteractionSource,
) {
    val pickPhoto = rememberGalleryPick { jpeg -> if (jpeg.isNotEmpty()) composer.attachPhoto(jpeg) }
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
        BasicTextField(
            value = composer.draft,
            onValueChange = { composer.updateDraft(it.take(1000)) },
            modifier = Modifier.weight(1f).focusRequester(focusRequester)
                .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            textStyle = TextStyle(color = Color.White, fontSize = 18.sp, lineHeight = 24.sp),
            cursorBrush = SolidColor(DevAccent),
            interactionSource = interactionSource,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { composer.send() }),
            decorationBox = { inner ->
                if (composer.draft.isEmpty()) {
                    Text(
                        stringResource(R.string.dev_chat_hint), color = DevHint,
                        fontSize = 18.sp, lineHeight = 24.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            },
        )
        DevComposerButtons(ui, composer, pickPhoto)
    }
}

@Composable
private fun DevComposerButtons(ui: DevChatUi, composer: DevChatComposer, pickPhoto: () -> Unit) {
    if (composer.draft.isEmpty() && composer.photoBytes == null) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(onClick = pickPhoto),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_gallery), stringResource(R.string.dev_chat_attach),
                tint = DevIcon, modifier = Modifier.size(26.dp),
            )
        }
    }
    val blank = composer.draft.isBlank() && composer.photoBytes == null
    val sendAccent = if (ui.isDev) DevChatCyan else DevSendMuted
    val bg by animateColorAsState(if (blank) Color.Transparent else sendAccent, tween(120), label = "sendBg")
    val pop by animateFloatAsState(
        if (blank) 0.9f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 700f),
        label = "sendPop",
    )
    val shade by animateColorAsState(if (blank) DevIcon else Color.White, tween(120), label = "sendTint")
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(bg).clickable { composer.send() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_send), null,
            tint = shade,
            modifier = Modifier.size(26.dp).graphicsLayer {
                scaleX = pop
                scaleY = pop
            },
        )
    }
}
