package dev.phantomwatch.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import dev.phantomwatch.R
import dev.phantomwatch.di.AppContainer
import dev.phantomwatch.social.AnonNames
import dev.phantomwatch.social.DevChat
import dev.phantomwatch.social.DevChatCache
import dev.phantomwatch.social.DevMessage
import dev.phantomwatch.social.DevThread
import dev.phantomwatch.social.loadRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class DevChatUi(
    val container: AppContainer,
    val scope: CoroutineScope,
    val ctx: Context,
    val store: ReactionStore,
    val wide: Boolean,
) {
    val devChat = DevChat(container.social)
    val me: String? = container.social.me()

    var isDev by mutableStateOf(DevChatCache.isDev == true)
    var ready by mutableStateOf(DevChatCache.isDev != null)
    var tick by mutableIntStateOf(0)
    var threads by mutableStateOf(DevChatCache.threads)
    var messages by mutableStateOf(me?.let { DevChatCache.messages[it] } ?: emptyList<DevMessage>())
    var loaded by mutableStateOf(initialLoaded())
    var loadedThread by mutableStateOf(me?.takeIf { DevChatCache.messages.containsKey(it) })
    var selected by mutableStateOf<String?>(null)
    var expandedId by mutableStateOf<Long?>(null)
    var reactions by mutableStateOf<Map<Long, Map<String, Set<String>>>>(emptyMap())
    var spotlight by mutableStateOf<Pair<DevMessage, Pair<Offset, IntSize>>?>(null)
    var replyTo by mutableStateOf<DevMessage?>(null)
    var viewerId by mutableStateOf<Long?>(null)
    var pendingDrop by mutableStateOf<Long?>(null)
    var keyAlias by mutableStateOf<Map<Long, Long>>(emptyMap())
    var showLogs by mutableStateOf(false)
    var devAvatar by mutableStateOf(container.social.chatPeerUid()?.let { container.social.avatarKeyOf(it) })

    private fun initialLoaded(): Boolean =
        if (DevChatCache.isDev == true) {
            DevChatCache.threads.isNotEmpty() || DevChatCache.messages.values.any { it.isNotEmpty() }
        } else {
            me != null && DevChatCache.messages.containsKey(me)
        }

    val activeThread: String?
        get() = when {
            !isDev -> null
            wide -> selected ?: threads.firstOrNull()?.userId
            else -> selected
        }

    val activeAvatar: String?
        get() = if (isDev) {
            threads.firstOrNull { it.userId == activeThread }?.avatar
                ?: messages.firstOrNull { it.sender == activeThread }?.senderAvatar
        } else {
            devAvatar
        }

    suspend fun loadRole() {
        val dev = container.social.loadRole()
        isDev = dev
        DevChatCache.isDev = dev
        ready = true
    }

    suspend fun pollLoop() {
        while (true) {
            delay(5000)
            tick++
        }
    }

    suspend fun mergeLocalReactions() {
        reactions = mergeReactions(messages.associate { it.id to store.load(it.id) }, reactions, me)
    }

    suspend fun loadReactions() {
        val ids = messages.map { it.id }.filter { it > 0 }
        reactions = mergeReactions(
            messages.associate { it.id to store.load(it.id) },
            devChat.reactions(ids),
            me,
        )
    }

    suspend fun sync() {
        if (!ready) return
        val fetched = if (isDev) devChat.threads(me) else emptyList()
        if (isDev) {
            threads = fetched
            DevChatCache.threads = fetched
        }
        val thread = if (isDev) selected ?: fetched.firstOrNull()?.userId?.takeIf { wide } else me
        if (thread != null) syncMessages(thread)
        if (!isDev) syncPeer()
        if (thread == null && isDev) loaded = true
        if (thread != null && hasUnread()) devChat.markRead(thread)
    }

    private fun hasUnread(): Boolean {
        val viewer = me ?: return false
        return messages.any { !it.read && it.sender != viewer }
    }

    private suspend fun syncMessages(thread: String) {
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

    private suspend fun syncPeer() {
        val msg = messages.firstOrNull { it.sender != me } ?: return
        msg.senderAvatar?.let { devAvatar = it }
        val devId = msg.sender
        if (devAvatar == null && devId.isNotEmpty()) devAvatar = devChat.avatarOf(devId)
        if (devId.isNotEmpty()) {
            container.social.setChatPeerUid(devId)
            devAvatar?.let { container.social.cacheAvatarKey(devId, it) }
        }
    }

    fun expand(id: Long?) {
        expandedId = id
    }

    fun replyWith(target: DevMessage?) {
        replyTo = target
    }

    fun spotlightOn(target: DevMessage, anchor: Pair<Offset, IntSize>) {
        spotlight = target to anchor
    }

    fun clearSpotlight() {
        spotlight = null
    }

    fun react(id: Long, emoji: String) {
        val uid = me ?: return
        val prev = reactions[id]?.entries?.firstOrNull { uid in it.value }?.key
        val next = store.toggle(id, emoji, uid)
        reactions = reactions + (id to next)
        if (id > 0) scope.launch { devChat.setReaction(id, uid, emoji, prev) }
    }

    fun localAdd(m: DevMessage) {
        messages = messages + m
        DevChatCache.messages[m.threadUser] = messages
    }

    fun localRemove(m: DevMessage) {
        messages = messages.filter { it.id != m.id }
        DevChatCache.messages[m.threadUser] = messages
    }

    fun localEdit(m: DevMessage) {
        messages = messages.map { if (it.id == m.id) m else it }
        DevChatCache.messages[m.threadUser] = messages
    }

    fun sent(pendingId: Long, sentId: Long) {
        pendingDrop = pendingId
        keyAlias = keyAlias + (sentId to pendingId)
        tick++
    }
}

@Composable
internal fun devChatPeerName(ui: DevChatUi): String {
    if (!ui.isDev) return stringResource(R.string.dev_chat_developer)
    val shown = ui.selected ?: ui.threads.firstOrNull()?.userId
    return ui.threads.firstOrNull { it.userId == shown }?.name
        ?: shown?.let { AnonNames.forId(it) }
        ?: stringResource(R.string.dev_chat_title)
}

@Composable
internal fun devChatThreadTitle(ui: DevChatUi): String =
    if (ui.isDev && (ui.wide || ui.selected == null)) {
        stringResource(R.string.dev_chat_inbox)
    } else {
        stringResource(R.string.dev_chat_title)
    }
