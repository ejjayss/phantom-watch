package dev.phantomwatch.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.social.AnonNames
import dev.phantomwatch.social.DevChat
import dev.phantomwatch.social.DevChatCache
import dev.phantomwatch.social.DevMessage
import dev.phantomwatch.social.DevThread
import dev.phantomwatch.social.loadRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val DevDrafts = HashMap<String, String>()

@Composable
internal fun DevChatScreen(onBack: () -> Unit, openThread: String? = null) {
    val scope = rememberCoroutineScope()
    val container = LocalAppContainer.current
    val devChat = remember(container.social) { DevChat(container.social) }
    val me = container.social.me()
    val ctx = LocalContext.current
    val store = remember(ctx) {
        ReactionStore(ctx.getSharedPreferences("devchat_reactions", android.content.Context.MODE_PRIVATE))
    }
    var isDev by remember { mutableStateOf(DevChatCache.isDev == true) }
    var ready by remember { mutableStateOf(DevChatCache.isDev != null) }
    var tick by remember { mutableIntStateOf(0) }
    var threads by remember { mutableStateOf(DevChatCache.threads) }
    var messages by remember {
        mutableStateOf(me?.let { DevChatCache.messages[it] } ?: emptyList())
    }
    var loaded by remember {
        mutableStateOf(
            if (DevChatCache.isDev == true) {
                DevChatCache.threads.isNotEmpty() || DevChatCache.messages.values.any { it.isNotEmpty() }
            } else {
                me != null && DevChatCache.messages.containsKey(me)
            },
        )
    }
    var loadedThread by remember {
        mutableStateOf(me?.takeIf { DevChatCache.messages.containsKey(it) })
    }
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(openThread) {
        if (!openThread.isNullOrBlank()) selected = openThread
    }
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var reactions by remember { mutableStateOf<Map<Long, Map<String, Set<String>>>>(emptyMap()) }
    var spotlight by remember { mutableStateOf<Pair<DevMessage, Pair<Offset, IntSize>>?>(null) }
    var replyTo by remember { mutableStateOf<DevMessage?>(null) }
    var viewerId by remember { mutableStateOf<Long?>(null) }
    var pendingDrop by remember { mutableStateOf<Long?>(null) }
    var keyAlias by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var devAvatar by remember {
        mutableStateOf(container.social.chatPeerUid()?.let { container.social.avatarKeyOf(it) })
    }
    var showLogs by remember { mutableStateOf(false) }
    val wide = LocalConfiguration.current.screenWidthDp >= 840

    LaunchedEffect(Unit) {
        preloadReactions(ctx)
        val dev = container.social.loadRole()
        isDev = dev
        DevChatCache.isDev = dev
        ready = true
    }
    LaunchedEffect(ready) {
        if (ready) devChat.watch { tick++ }
    }
    LaunchedEffect(ready, isDev, me) {
        if (ready && !isDev && me != null) devChat.pushLogs()
    }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(5000)
            tick++
        }
    }
    LaunchedEffect(messages) {
        reactions = mergeReactions(messages.associate { it.id to store.load(it.id) }, reactions, me)
    }
    LaunchedEffect(messages, tick) {
        val ids = messages.map { it.id }.filter { it > 0 }
        reactions = mergeReactions(
            messages.associate { it.id to store.load(it.id) },
            devChat.reactions(ids),
            me,
        )
    }
    LaunchedEffect(ready, isDev, me, selected, wide, tick) {
        if (!ready) return@LaunchedEffect
        val fetchedThreads = if (isDev) devChat.threads(me) else emptyList()
        if (isDev) {
            threads = fetchedThreads
            DevChatCache.threads = fetchedThreads
        }
        val thread = if (isDev) (selected ?: fetchedThreads.firstOrNull()?.userId?.takeIf { wide }) else me
        if (thread != null) {
            val cached = DevChatCache.messages[thread]
            if (messages.firstOrNull()?.threadUser != thread) {
                messages = cached ?: emptyList()
                loadedThread = if (cached != null) thread else null
                if (cached != null) loaded = true
            }
            val fresh = devChat.messages(thread)
            val drop = pendingDrop
            messages = fresh + messages.filter { it.id < 0 && it.threadUser == thread && it.id != drop }
            pendingDrop = null
            DevChatCache.messages[thread] = fresh
            loadedThread = thread
            loaded = true
        }
        if (!isDev && me != null) {
            val devMsg = messages.firstOrNull { it.sender != me }
            devMsg?.senderAvatar?.let { devAvatar = it }
            val devId = devMsg?.sender
            if (devAvatar == null && !devId.isNullOrEmpty()) devAvatar = devChat.avatarOf(devId)
            if (!devId.isNullOrEmpty()) {
                container.social.setChatPeerUid(devId)
                devAvatar?.let { container.social.cacheAvatarKey(devId, it) }
            }
        }
        if (thread == null && isDev) loaded = true
        if (thread != null && me != null &&
            messages.any { !it.read && it.sender != me }
        ) devChat.markRead(thread)
    }
    BackHandler {
        if (isDev && !wide && selected != null) selected = null
        else onBack()
    }
    val activeThread = if (!isDev) null else if (wide) selected ?: threads.firstOrNull()?.userId else selected
    val activeAvatar = if (isDev) {
        threads.firstOrNull { it.userId == activeThread }?.avatar
            ?: messages.firstOrNull { it.sender == activeThread }?.senderAvatar
    } else devAvatar
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activeThread, isDev, me) {
        val thread = if (isDev) activeThread else me
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> DevChatCache.openThread = thread
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE ->
                    if (DevChatCache.openThread == thread) DevChatCache.openThread = null
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            DevChatCache.openThread = thread
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            if (DevChatCache.openThread == thread) DevChatCache.openThread = null
        }
    }

    val peerName = if (isDev) {
        val shown = selected ?: threads.firstOrNull()?.userId
        threads.firstOrNull { it.userId == shown }?.name
            ?: shown?.let { AnonNames.forId(it) }
            ?: stringResource(R.string.dev_chat_title)
    } else stringResource(R.string.dev_chat_developer)
    Box(Modifier.fillMaxSize().background(DevChatBg).windowInsetsPadding(WindowInsets.statusBars)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(onClick = {
                        if (isDev && !wide && selected != null) selected = null
                        else onBack()
                    }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_back), "Back",
                        tint = Slate200, modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                val title = if (isDev && (wide || selected == null)) {
                    stringResource(R.string.dev_chat_inbox)
                } else {
                    stringResource(R.string.dev_chat_title)
                }
                val subtitle = if (isDev && !wide && selected != null) {
                    threads.firstOrNull { it.userId == selected }?.name
                } else null
                Column(Modifier.weight(1f)) {
                    Text(
                        title, color = Slate100, fontSize = 20.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) {
                        Text(subtitle, color = DevChatGray, fontSize = 13.sp, maxLines = 1)
                    }
                }
                if (isDev && activeThread != null) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable { showLogs = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_logs), stringResource(R.string.you_about_logs),
                            tint = Slate200, modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            when {
                !isDev -> DevChatPane(
                    me, me, false, devChat, messages, loadedThread == me, expandedId,
                    { expandedId = it },
                    reactions, { id, emoji ->
                        val uid = me ?: return@DevChatPane
                        val prev = reactions[id]?.entries?.firstOrNull { uid in it.value }?.key
                        val next = store.toggle(id, emoji, uid)
                        reactions = reactions + (id to next)
                        if (id > 0) scope.launch { devChat.setReaction(id, uid, emoji, prev) }
                    },
                    replyTo, { replyTo = it },
                    spotlight, { spotlight = it },
                    scope, peerName, activeAvatar,
                    { m -> messages = messages + m
                        DevChatCache.messages[m.threadUser] = messages },
                    { m -> messages = messages.filter { it.id != m.id }
                        DevChatCache.messages[m.threadUser] = messages },
                    onOpenPhoto = { viewerId = it },
                    onLocalEdit = { m ->
                        messages = messages.map { if (it.id == m.id) m else it }
                        DevChatCache.messages[m.threadUser] = messages
                    },
                    keyAlias = keyAlias,
                ) { pid, sid -> pendingDrop = pid
                    keyAlias = keyAlias + (sid to pid)
                    tick++ }
                wide && isDev -> Row(Modifier.fillMaxSize()) {
                    DevChatThreadList(threads, selected, me, loaded, Modifier.width(320.dp).fillMaxHeight()) { selected = it }
                    Box(Modifier.fillMaxHeight().width(1.dp).background(DevChatBar))
                    val thread = selected ?: threads.firstOrNull()?.userId
                    if (thread != null) {
                        DevChatPane(
                            thread, me, true, devChat, messages, loadedThread == thread, expandedId,
                            { expandedId = it },
                            reactions, { id, emoji ->
                                val uid = me ?: return@DevChatPane
                                val prev = reactions[id]?.entries?.firstOrNull { uid in it.value }?.key
                                val next = store.toggle(id, emoji, uid)
                                reactions = reactions + (id to next)
                                if (id > 0) scope.launch { devChat.setReaction(id, uid, emoji, prev) }
                            },
                            replyTo, { replyTo = it },
                            spotlight, { spotlight = it },
                            scope, peerName, activeAvatar,
                            { m -> messages = messages + m
                                DevChatCache.messages[m.threadUser] = messages },
                            { m -> messages = messages.filter { it.id != m.id }
                                DevChatCache.messages[m.threadUser] = messages },
                            onOpenPhoto = { viewerId = it },
                            onLocalEdit = { m ->
                                messages = messages.map { if (it.id == m.id) m else it }
                                DevChatCache.messages[m.threadUser] = messages
                            },
                            keyAlias = keyAlias,
                        ) { pid, sid -> pendingDrop = pid
                            keyAlias = keyAlias + (sid to pid)
                            tick++ }
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.dev_chat_select), color = DevChatGray, fontSize = 14.sp)
                        }
                    }
                }
                selected == null -> DevChatThreadList(threads, selected, me, loaded, Modifier.fillMaxSize()) { selected = it }
                else -> DevChatPane(
                    selected, me, true, devChat, messages, loadedThread == selected, expandedId,
                    { expandedId = it },
                    reactions, { id, emoji ->
                        val uid = me ?: return@DevChatPane
                        val prev = reactions[id]?.entries?.firstOrNull { uid in it.value }?.key
                        val next = store.toggle(id, emoji, uid)
                        reactions = reactions + (id to next)
                        if (id > 0) scope.launch { devChat.setReaction(id, uid, emoji, prev) }
                    },
                    replyTo, { replyTo = it },
                    spotlight, { spotlight = it },
                    scope, peerName, activeAvatar,
                    { m -> messages = messages + m
                        DevChatCache.messages[m.threadUser] = messages },
                    { m -> messages = messages.filter { it.id != m.id }
                        DevChatCache.messages[m.threadUser] = messages },
                    onOpenPhoto = { viewerId = it },
                    onLocalEdit = { m ->
                        messages = messages.map { if (it.id == m.id) m else it }
                        DevChatCache.messages[m.threadUser] = messages
                    },
                    keyAlias = keyAlias,
                ) { pid, sid -> pendingDrop = pid
                    keyAlias = keyAlias + (sid to pid)
                    tick++ }
            }
        }
        if (showLogs && activeThread != null) {
            DevLogsPane(devChat, activeThread) { showLogs = false }
        }
        viewerId?.let { id ->
            val youName = stringResource(R.string.dev_chat_you)
            DevPhotoViewer(
                photos = messages.filter { it.image != null },
                initialId = id,
                nameOf = { m -> if (m.sender == me) youName else peerName },
                onClose = { viewerId = null },
            )
        }
    }
}

@Composable
private fun DevChatThreadList(
    threads: List<DevThread>,
    selected: String?,
    me: String?,
    loaded: Boolean,
    modifier: Modifier,
    onSelect: (String) -> Unit,
) {
    if (threads.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (loaded) {
                Text(stringResource(R.string.dev_chat_empty), color = DevChatGray, fontSize = 14.sp)
            } else {
                CircularProgressIndicator(color = DevChatCyan, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            }
        }
        return
    }
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = 4.dp)) {
        items(threads, key = { it.userId }) { t ->
            Row(
                Modifier.fillMaxWidth()
                    .background(if (t.userId == selected) DevChatBar else Color.Transparent)
                    .clickable { onSelect(t.userId) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AvatarImage(t.avatar ?: ANONYMOUS_AVATAR, t.name, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        t.name + if (t.userId == me) " (${stringResource(R.string.dev_chat_you)})" else "",
                        color = Color(0xFFE8EAED), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(t.preview, color = DevChatGray, fontSize = 13.sp, maxLines = 1)
                }
                if (t.unread > 0) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(DevChatCyan),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(t.unread.toString(), color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun DevChatPane(
    thread: String?,
    me: String?,
    isDev: Boolean,
    devChat: DevChat,
    messages: List<DevMessage>,
    loaded: Boolean,
    expandedId: Long?,
    onExpand: (Long?) -> Unit,
    reactions: Map<Long, Map<String, Set<String>>>,
    onReact: (Long, String) -> Unit,
    replyTo: DevMessage?,
    onReplyTo: (DevMessage?) -> Unit,
    spotlight: Pair<DevMessage, Pair<Offset, IntSize>>?,
    onSpotlight: (Pair<DevMessage, Pair<Offset, IntSize>>?) -> Unit,
    scope: CoroutineScope,
    peerName: String,
    peerAvatar: String?,
    onLocalAdd: (DevMessage) -> Unit,
    onLocalRemove: (DevMessage) -> Unit,
    onLocalEdit: (DevMessage) -> Unit,
    onOpenPhoto: (Long) -> Unit,
    keyAlias: Map<Long, Long> = emptyMap(),
    onSent: (Long, Long) -> Unit,
) {
    val ctx = LocalContext.current
    val social = LocalAppContainer.current.social
    val clip = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val composerFocus = remember { FocusRequester() }
    val fieldInteraction = remember { MutableInteractionSource() }
    val fieldFocused by fieldInteraction.collectIsFocusedAsState()
    val draftKey = thread ?: me ?: "me"
    var draft by remember(draftKey) { mutableStateOf(DevDrafts[draftKey].orEmpty()) }
    var sending by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<DevMessage?>(null) }
    var deleteTarget by remember { mutableStateOf<DevMessage?>(null) }
    var photoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var photoW by remember { mutableIntStateOf(0) }
    var photoH by remember { mutableIntStateOf(0) }
    var lastReply by remember { mutableStateOf<DevMessage?>(null) }
    if (replyTo != null) lastReply = replyTo
    BackHandler(enabled = fieldFocused) { focusManager.clearFocus() }
    LaunchedEffect(thread) { onReplyTo(null) }
    LaunchedEffect(replyTo?.id) {
        if (replyTo != null) {
            composerFocus.requestFocus()
            keyboard?.show()
        }
    }
    val send = {
        val text = draft.trim()
        val photo = photoBytes
        val editTarget = editing
        if (!sending && editTarget != null && text.isNotEmpty()) {
            sending = true
            val body = text.take(1000)
            draft = ""
            DevDrafts[draftKey] = ""
            editing = null
            onLocalEdit(editTarget.copy(body = body, edited = true))
            scope.launch {
                val ok = devChat.edit(editTarget.id, body)
                if (!ok) {
                    onLocalEdit(editTarget)
                    editing = editTarget
                    draft = body
                    DevDrafts[draftKey] = body
                    Toast.makeText(ctx, R.string.dev_chat_failed, Toast.LENGTH_SHORT).show()
                }
                sending = false
            }
        } else if (!sending && (text.isNotEmpty() || photo != null)) {
            sending = true
            val target = replyTo
            val body = text.take(1000)
            val quote = target?.let { photoQuote(it, ctx.getString(R.string.dev_chat_photo)) }?.take(240)
            val local = photo?.let { bytes ->
                java.io.File(java.io.File(ctx.cacheDir, "devchat").apply { mkdirs() }, "p${System.nanoTime()}.jpg")
                    .also { f -> runCatching { f.writeBytes(bytes) } }
            }
            val pending = DevMessage(
                id = -System.nanoTime(),
                threadUser = (if (isDev) thread else me).orEmpty(),
                sender = me.orEmpty(),
                body = body,
                logs = if (isDev) null else devChat.logSnapshot(),
                read = false,
                at = System.currentTimeMillis(),
                replyToId = target?.id?.takeIf { it > 0 },
                replyQuote = quote,
                imageW = photoW,
                imageH = photoH,
                localImage = local?.absolutePath?.takeIf { local.isFile },
            )
            draft = ""
            DevDrafts[draftKey] = ""
            photoBytes = null
            onReplyTo(null)
            onLocalAdd(pending)
            scope.launch {
                val path = if (photo != null) devChat.uploadImage(photo) else null
                if (photo != null && path == null) {
                    onLocalRemove(pending)
                    onReplyTo(target)
                    draft = body
                    DevDrafts[draftKey] = body
                    photoBytes = photo
                    Toast.makeText(ctx, if (devChat.throttled) R.string.dev_chat_slow else R.string.dev_chat_failed, Toast.LENGTH_SHORT).show()
                } else {
                    if (path != null) {
                        runCatching {
                            coil3.SingletonImageLoader.get(ctx).enqueue(
                                coil3.request.ImageRequest.Builder(ctx)
                                    .data(social.imageUrl(path))
                                    .build(),
                            )
                        }
                    }
                    val sentId = devChat.send(
                        body, if (isDev) thread else null, attachLogs = !isDev,
                        replyToId = target?.id?.takeIf { it > 0 },
                        replyQuote = quote,
                        image = path,
                        imageW = photoW,
                        imageH = photoH,
                    )
                    if (sentId != null) {
                        onSent(pending.id, sentId)
                    } else {
                        onLocalRemove(pending)
                        onReplyTo(target)
                        draft = body
                        DevDrafts[draftKey] = body
                        photoBytes = photo
                        Toast.makeText(ctx, if (devChat.throttled) R.string.dev_chat_slow else R.string.dev_chat_failed, Toast.LENGTH_SHORT).show()
                    }
                }
                sending = false
            }
        }
    }
    val pickPhoto = rememberGalleryPick { jpeg ->
        if (jpeg.isNotEmpty()) {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            photoBytes = jpeg
            photoW = bounds.outWidth
            photoH = bounds.outHeight
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (listState.firstVisibleItemIndex <= 1) {
            runCatching { listState.animateScrollToItem(0) }
        }
    }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(onTap = { focusManager.clearFocus() })
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            val rev = messages.asReversed()
            val myLastId = rev.firstOrNull { it.sender == me }?.id
            LazyColumn(
                reverseLayout = true,
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (rev.isEmpty()) {
                    item {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            if (!loaded) {
                                CircularProgressIndicator(color = DevChatCyan, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                                return@Box
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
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
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                items(rev, key = { m -> keyAlias[m.id] ?: m.id }) { m ->
                    val i = rev.indexOfFirst { it.id == m.id }
                    val older = rev.getOrNull(i + 1)
                    val newer = rev.getOrNull(i - 1)
                    val amReply = m.replyQuote != null
                    val olderIsReply = older?.replyQuote != null
                    val newerIsReply = newer?.replyQuote != null
                    val isFirst = amReply || older == null || older.sender != m.sender || olderIsReply
                    val isLast = amReply || newer == null || newer.sender != m.sender || newerIsReply
                    val newDay = i == rev.size - 1 || (older != null && !sameDay(m.at, older.at))
                    val bigGap = !newDay && older != null &&
                        sameDay(m.at, System.currentTimeMillis()) && m.at - older.at >= 30 * 60_000L
                    Column(
                        Modifier.fillMaxWidth().alpha(if (spotlight?.first?.id == m.id) 0f else 1f),
                    ) {
                        if (newDay || bigGap) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    if (newDay) formatDayLabel(m.at) else formatTimeLabel(m.at),
                                    color = DevChatGray.copy(alpha = 0.6f), fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        DevBubble(
                            msg = m,
                            mine = m.sender == me,
                            receipt = when {
                                m.id == myLastId && m.id < 0 -> stringResource(R.string.dev_chat_sending)
                                m.id == myLastId && expandedId != m.id -> formatMessageStatus(m.at, seen = m.read)
                                else -> null
                            },
                            isFirst = isFirst,
                            isLast = isLast,
                            peerName = peerName,
                            peerIsDev = !isDev,
                            peerAvatar = peerAvatar,
                            expanded = expandedId == m.id,
                            reactions = reactions[m.id].orEmpty(),
                            me = me,
                            onToggleExpand = { onExpand(if (expandedId == m.id) null else m.id) },
                            onReact = { onReact(m.id, it) },
                            onLongPress = { pos, size ->
                                focusManager.clearFocus()
                                onSpotlight(m to (pos to size))
                            },
                            onReply = { onReplyTo(m) },
                            onOpenPhoto = onOpenPhoto,
                            onJumpTo = { id ->
                                val idx = rev.indexOfFirst { it.id == id }
                                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                                onExpand(id)
                            },
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                    .padding(start = 4.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(DevFieldBg)
                        .padding(4.dp),
                ) {
                    photoBytes?.let { bytes ->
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
                                        .clickable { photoBytes = null },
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
                    editing?.let { e ->
                        ComposerReplyHeader(
                            title = stringResource(R.string.dev_chat_editing),
                            preview = e.body,
                            onClose = {
                                editing = null
                                draft = ""
                                DevDrafts[draftKey] = ""
                            },
                        )
                    }
                    AnimatedVisibility(
                        visible = replyTo != null,
                        enter = fadeIn() + androidx.compose.animation.expandVertically(),
                        exit = fadeOut() + androidx.compose.animation.shrinkVertically(),
                    ) {
                        lastReply?.let { q ->
                            ComposerReplyHeader(
                                title = if (q.sender == me) stringResource(R.string.dev_chat_reply_to_self)
                                else stringResource(R.string.dev_chat_reply_to_name, peerName),
                                preview = photoQuote(q, stringResource(R.string.dev_chat_photo)),
                                onClose = { onReplyTo(null) },
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val fieldStyle = TextStyle(color = Color.White, fontSize = 18.sp, lineHeight = 24.sp)
                        BasicTextField(
                            value = draft,
                            onValueChange = {
                                draft = it.take(1000)
                                DevDrafts[draftKey] = draft
                            },
                            modifier = Modifier.weight(1f)
                                .focusRequester(composerFocus)
                                .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                            textStyle = fieldStyle,
                            cursorBrush = SolidColor(DevAccent),
                            interactionSource = fieldInteraction,
                            maxLines = 6,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send() }),
                            decorationBox = { inner ->
                                if (draft.isEmpty()) {
                                    Text(
                                        stringResource(R.string.dev_chat_hint), color = DevHint,
                                        fontSize = 18.sp, lineHeight = 24.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                inner()
                            },
                        )
                        if (draft.isEmpty() && photoBytes == null) {
                            Box(
                                Modifier.size(48.dp).clip(CircleShape).clickable { pickPhoto() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_gallery), stringResource(R.string.dev_chat_attach),
                                    tint = DevIcon, modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                        val blank = draft.isBlank() && photoBytes == null
                        val sendAccent = if (isDev) DevChatCyan else DevSendMuted
                        val bg by androidx.compose.animation.animateColorAsState(
                            if (blank) Color.Transparent else sendAccent, tween(120), label = "sendBg",
                        )
                        val pop by androidx.compose.animation.core.animateFloatAsState(
                            if (blank) 0.9f else 1f,
                            androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 700f),
                            label = "sendPop",
                        )
                        val shade by androidx.compose.animation.animateColorAsState(
                            if (blank) DevIcon else Color.White, tween(120), label = "sendTint",
                        )
                        Box(
                            Modifier.size(48.dp).clip(CircleShape)
                                .background(bg)
                                .clickable { send() },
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
                }
            }
        }
        DevMessageActionsHost(
            spotlight = spotlight,
            me = me,
            deleteTarget = deleteTarget,
            onDismiss = { onSpotlight(null) },
            onReact = { m, i -> onReact(m.id, i.toString()) },
            onReply = { m -> onReplyTo(m) },
            onCopy = { m ->
                runCatching { clip.setText(AnnotatedString(m.body)) }
                    .onSuccess { Toast.makeText(ctx, R.string.dev_chat_copied, Toast.LENGTH_SHORT).show() }
            },
            onEdit = { m ->
                editing = m
                replyTo?.let { onReplyTo(null) }
                draft = m.body
                DevDrafts[draftKey] = m.body
                composerFocus.requestFocus()
                keyboard?.show()
            },
            onDeleteAsk = { deleteTarget = it },
            onDelete = { m ->
                onLocalRemove(m)
                scope.launch {
                    if (!devChat.delete(m.id)) {
                        onLocalAdd(m)
                        Toast.makeText(ctx, R.string.dev_chat_delete_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }
}
