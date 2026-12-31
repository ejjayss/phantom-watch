package dev.phantomwatch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.social.DevChatCache
import dev.phantomwatch.social.DevThread

internal val DevDrafts = HashMap<String, String>()

@Composable
internal fun DevChatScreen(onBack: () -> Unit, openThread: String? = null) {
    val scope = rememberCoroutineScope()
    val container = LocalAppContainer.current
    val ctx = LocalContext.current
    val store = remember(ctx) {
        ReactionStore(ctx.getSharedPreferences("devchat_reactions", android.content.Context.MODE_PRIVATE))
    }
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    val ui = remember(container.social) { DevChatUi(container, scope, ctx, store, wide) }
    ui.wide = wide
    LaunchedEffect(openThread) {
        if (!openThread.isNullOrBlank()) ui.selected = openThread
    }
    LaunchedEffect(Unit) {
        preloadReactions(ctx)
        ui.loadRole()
    }
    LaunchedEffect(ui.ready) { if (ui.ready) ui.devChat.watch { ui.requestSync() } }
    LaunchedEffect(ui.ready, ui.isDev, ui.me) {
        if (ui.ready && !ui.isDev && ui.me != null) ui.devChat.pushLogs()
    }
    LaunchedEffect(ui.ready) { if (ui.ready) ui.pollLoop() }
    LaunchedEffect(ui.messages) { ui.mergeLocalReactions() }
    LaunchedEffect(ui.messages, ui.tick) { ui.loadReactions() }
    LaunchedEffect(ui.ready, ui.isDev, ui.me, ui.selected, ui.wide) { ui.syncNow() }
    BackHandler {
        if (ui.isDev && !ui.wide && ui.selected != null) ui.selected = null else onBack()
    }
    DevChatPresence(ui)
    Box(Modifier.fillMaxSize().background(DevChatBg).windowInsetsPadding(WindowInsets.statusBars)) {
        Column(Modifier.fillMaxSize()) {
            DevChatHeader(ui, onBack)
            DevChatBody(ui)
        }
        if (ui.showLogs) ui.activeThread?.let { t -> DevLogsPane(ui.devChat, t) { ui.showLogs = false } }
        ui.viewerId?.let { id -> DevChatPhotoViewer(ui, id) }
    }
}

@Composable
private fun DevChatPresence(ui: DevChatUi) {
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, ui.activeThread, ui.isDev, ui.me) {
        val thread = if (ui.isDev) ui.activeThread else ui.me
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
}

@Composable
private fun DevChatHeader(ui: DevChatUi, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = {
                if (ui.isDev && !ui.wide && ui.selected != null) ui.selected = null else onBack()
            }),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_back), "Back",
                tint = Slate200, modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        val subtitle = if (ui.isDev && !ui.wide && ui.selected != null) {
            ui.threads.firstOrNull { it.userId == ui.selected }?.name
        } else null
        Column(Modifier.weight(1f)) {
            Text(
                devChatThreadTitle(ui), color = Slate100, fontSize = 20.sp,
                fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, color = DevChatGray, fontSize = 13.sp, maxLines = 1)
            }
        }
        if (ui.isDev && ui.activeThread != null) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable { ui.showLogs = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_logs), stringResource(R.string.you_about_logs),
                    tint = Slate200, modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun DevChatBody(ui: DevChatUi) {
    when {
        !ui.isDev -> DevChatPane(ui, ui.me, ui.loadedThread == ui.me)
        ui.wide -> DevChatWideBody(ui)
        ui.selected == null -> DevChatThreadList(ui, Modifier.fillMaxSize())
        else -> DevChatPane(ui, ui.selected, ui.loadedThread == ui.selected)
    }
}

@Composable
private fun DevChatWideBody(ui: DevChatUi) {
    Row(Modifier.fillMaxSize()) {
        DevChatThreadList(ui, Modifier.width(320.dp).fillMaxHeight())
        Box(Modifier.fillMaxHeight().width(1.dp).background(DevChatBar))
        val thread = ui.selected ?: ui.threads.firstOrNull()?.userId
        if (thread != null) {
            DevChatPane(ui, thread, ui.loadedThread == thread)
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.dev_chat_select), color = DevChatGray, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun DevChatPhotoViewer(ui: DevChatUi, id: Long) {
    val youName = stringResource(R.string.dev_chat_you)
    val peerName = devChatPeerName(ui)
    DevPhotoViewer(
        photos = ui.messages.filter { it.image != null || it.localImage != null },
        initialId = id,
        nameOf = { m -> if (m.sender == ui.me) youName else peerName },
        onClose = { ui.viewerId = null },
    )
}

@Composable
private fun DevChatThreadList(ui: DevChatUi, modifier: Modifier) {
    val threads = ui.threads
    if (threads.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (ui.loaded) {
                Text(stringResource(R.string.dev_chat_empty), color = DevChatGray, fontSize = 14.sp)
            } else {
                CircularProgressIndicator(color = DevChatCyan, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            }
        }
        return
    }
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = 4.dp)) {
        items(threads, key = { it.userId }) { t ->
            DevThreadRow(t, t.userId == ui.selected, t.userId == ui.me) { ui.selected = t.userId }
        }
    }
}

@Composable
private fun DevThreadRow(thread: DevThread, selected: Boolean, isMe: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) DevChatBar else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarImage(thread.avatar ?: ANONYMOUS_AVATAR, thread.name, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                thread.name + if (isMe) " (${stringResource(R.string.dev_chat_you)})" else "",
                color = Color(0xFFE8EAED), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(thread.preview, color = DevChatGray, fontSize = 13.sp, maxLines = 1)
        }
        if (thread.unread > 0) {
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(DevChatCyan),
                contentAlignment = Alignment.Center,
            ) {
                Text(thread.unread.toString(), color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
