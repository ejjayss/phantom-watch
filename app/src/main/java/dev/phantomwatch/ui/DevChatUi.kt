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
import dev.phantomwatch.social.markDevNotificationsRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val PAGE = 200

internal class DevChatUi(
    val container: AppContainer,
    val scope: CoroutineScope,
    val ctx: Context,
    val store: ReactionStore,
    wide: Boolean,
) {
    val devChat = DevChat(container.social)
    private val mutex = kotlinx.coroutines.sync.Mutex()
    private val reactionLocks = HashMap<Long, Mutex>()
    private val reactionTurns = HashMap<Long, Long>()
    var me by mutableStateOf(container.social.me())
    var wide by mutableStateOf(wide)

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
    var older by mutableStateOf<List<DevMessage>>(emptyList())
    var hasOlder by mutableStateOf(false)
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
        me = container.social.me()
        isDev = dev
        DevChatCache.isDev = dev
        ready = true
    }

    suspend fun pollLoop() {
        while (true) {
            delay(5000)
            tick++
            syncNow()
        }
    }

    suspend fun syncNow() {
        mutex.withLock { sync() }
    }

    fun requestSync() {
        scope.launch { syncNow() }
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
        val fetched = if (isDev) devChat.threads() else emptyList()
        if (isDev) {
            threads = fetched
            DevChatCache.threads = fetched
        }
        val thread = if (isDev) selected ?: fetched.firstOrNull()?.userId?.takeIf { wide } else me
        if (thread != null) syncMessages(thread)
        if (!isDev) syncPeer()
        if (thread == null && isDev) loaded = true
        if (thread != null && DevChatCache.openThread == thread && hasUnread()) {
            devChat.markRead(thread)
            if (!isDev) container.social.markDevNotificationsRead()
        }
    }

    private fun hasUnread(): Boolean {
        val viewer = me ?: return false
        return messages.any { !it.read && it.sender != viewer }
    }

    private suspend fun syncMessages(thread: String) {
        val cached = DevChatCache.messages[thread]
        if (messages.firstOrNull()?.threadUser != thread) {
            messages = cached ?: emptyList()
            older = emptyList()
            hasOlder = false
            loadedThread = if (cached != null) thread else null
            if (cached != null) loaded = true
        }
        val fresh = devChat.messages(thread)
        val drop = pendingDrop
        val freshIds = fresh.map { it.id }.toSet()
        val pageStart = fresh.firstOrNull()?.id ?: Long.MAX_VALUE
        older = (older + messages)
            .filter { it.id > 0 && it.threadUser == thread && it.id < pageStart && it.id !in freshIds }
            .distinctBy { it.id }
            .sortedBy { it.id }
        hasOlder = fresh.size >= PAGE || older.isNotEmpty()
        messages = older + fresh +
            messages.filter { it.id < 0 && it.threadUser == thread && it.id != drop }
        pendingDrop = null
        DevChatCache.messages[thread] = fresh
        loadedThread = thread
        loaded = true
    }

    suspend fun loadOlder() {
        val thread = messages.firstOrNull()?.threadUser ?: return
        val cursor = (older.firstOrNull() ?: messages.firstOrNull())?.id ?: return
        if (cursor < 0) return
        val page = devChat.messages(thread, beforeId = cursor)
        val known = (older + messages).map { it.id }.toSet()
        val unseen = page.filter { it.id !in known }
        if (unseen.isEmpty()) {
            hasOlder = false
            return
        }
        older = unseen + older
        hasOlder = page.size >= PAGE
        messages = unseen + messages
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
        val before = store.load(id)
        val next = store.toggle(id, emoji, uid)
        reactions = reactions + (id to next)
        if (id <= 0) return
        val turn = (reactionTurns[id] ?: 0L) + 1
        reactionTurns[id] = turn
        scope.launch {
            val mine = next.entries.firstOrNull { uid in it.value }?.key
            val ok = lockFor(id).withLock {
                if (reactionTurns[id] != turn) return@withLock true
                devChat.setReaction(id, uid, mine)
            }
            if (!ok && reactionTurns[id] == turn) {
                store.save(id, before)
                reactions = reactions + (id to before)
            }
        }
    }

    private fun lockFor(id: Long): Mutex = reactionLocks.getOrPut(id) { Mutex() }

    fun localAdd(m: DevMessage) {
        changeThread(m.threadUser) { it + m }
    }

    fun localRemove(m: DevMessage) {
        changeThread(m.threadUser) { list -> list.filter { it.id != m.id } }
    }

    fun localEdit(m: DevMessage) {
        changeThread(m.threadUser) { list -> list.map { if (it.id == m.id) m else it } }
    }

    // a late result belongs to its own thread, not to whatever is on screen now
    private fun changeThread(thread: String, change: (List<DevMessage>) -> List<DevMessage>) {
        val shown = messages.firstOrNull()?.threadUser == thread
        val base = if (shown) messages else DevChatCache.messages[thread].orEmpty()
        val next = change(base)
        DevChatCache.messages[thread] = next
        if (older.isNotEmpty() && older.first().threadUser == thread) older = change(older)
        if (shown) messages = next
    }

    fun sent(pendingId: Long, sentId: Long) {
        val thread = messages.firstOrNull { it.id == pendingId }?.threadUser
        if (thread != null) {
            changeThread(thread) { list -> list.map { if (it.id == pendingId) it.copy(id = sentId) else it } }
        }
        keyAlias = keyAlias + (sentId to pendingId)
        pendingDrop = pendingId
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
