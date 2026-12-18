package dev.phantomwatch.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.phantomwatch.R
import dev.phantomwatch.social.MentionHandle
import dev.phantomwatch.social.Social
import dev.phantomwatch.social.SocialRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Draft(
    val body: String,
    val shot: ByteArray?,
    val editId: Long,
    val parent: Long,
    val input: TextFieldValue,
)

private data class Rollback(
    val oldBody: String?,
    val oldEdited: Boolean,
    val tempId: Long,
)

internal class CommentsViewModel(
    private val social: SocialRepository,
    private val kind: String,
    private val id: Int,
) : ViewModel() {
    var page by mutableStateOf(social.cachedPage(kind, id))
        internal set
    var failed by mutableStateOf(false)
        internal set
    var open by mutableStateOf(emptySet<Long>())
        private set
    var input by mutableStateOf(TextFieldValue())
        private set
    var replyParent by mutableStateOf(0L)
        private set
    var editingId by mutableStateOf(0L)
        private set
    var editingHasImage by mutableStateOf(false)
        private set
    var replyName by mutableStateOf<String?>(null)
        private set
    var replyTag by mutableStateOf<String?>(null)
        private set
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        internal set
    var actionError by mutableStateOf<Pair<Int, Boolean>?>(null)
        internal set
    var photo by mutableStateOf<ByteArray?>(null)
        private set
    var pendingScroll by mutableStateOf<Int?>(null)
        private set
    private var tempSeq = 0L
    private var errorJob: Job? = null

    init {
        reload()
        viewModelScope.launch {
            social.watchComments(kind, id, knownIds = { page?.items.orEmpty().map { it.id }.toSet() }) { reload() }
        }
    }

    fun reload() {
        viewModelScope.launch {
            failed = false
            val fresh = social.comments(kind, id)
            if (fresh != null) page = fresh else if (page == null) failed = true
        }
    }

    fun toggleOpen(rootId: Long) {
        open = if (rootId in open) open - rootId else open + rootId
    }

    fun expand(rootId: Long) {
        open = open + rootId
    }

    fun consumeScroll() {
        pendingScroll = null
    }

    fun setPendingScroll(index: Int) {
        pendingScroll = index
    }

    fun updateInput(v: TextFieldValue) {
        input = if (v.text.length <= 500) {
            v
        } else {
            TextFieldValue(annotatedString = AnnotatedString(v.text.take(500)), selection = TextRange(500))
        }
    }

    fun updatePhoto(bytes: ByteArray?) {
        if (editingId == 0L) photo = bytes
    }

    fun clearPhoto() {
        photo = null
    }

    fun startReply(c: Social.Comment) {
        if (c.pending) return
        editingId = 0L
        editingHasImage = false
        replyParent = c.id
        replyName = c.author
        val tag = (c.handle ?: c.author).takeIf { MentionHandle.matches(it) }?.let { "@$it" }
        replyTag = tag
        if (tag != null && !input.text.contains(tag)) {
            val text = if (input.text.isBlank()) "$tag " else "${input.text} $tag "
            input = TextFieldValue(text = text, selection = TextRange(text.length))
        }
    }

    fun startEdit(c: Social.Comment) {
        editingId = c.id
        editingHasImage = c.image != null
        photo = null
        replyParent = 0L
        replyName = null
        replyTag = null
        input = TextFieldValue(text = c.body, selection = TextRange(c.body.length))
    }

    fun cancelReply() {
        replyTag?.let {
            val text = input.text.replaceFirst("$it ", "").trimStart()
            input = TextFieldValue(text = text, selection = TextRange(text.length))
        }
        replyParent = 0L
        replyName = null
        replyTag = null
    }

    fun cancelEdit() {
        editingId = 0L
        editingHasImage = false
        input = TextFieldValue()
    }

    fun submit(localImage: ImageBitmap?, onClearedFocus: () -> Unit = {}) {
        val body = input.text.trim()
        val shot = photo
        val editId = editingId
        if (editId > 0 && body.isEmpty() && !editingHasImage) {
            error = R.string.social_bad_body
            return
        }
        if (sending || !canSend(body, shot, editId)) return
        sending = true
        error = null
        val draft = Draft(body, shot, editId, replyParent, input)
        val rollback = beginDraft(draft, localImage)
        postDraft(draft, rollback, onClearedFocus)
    }

    private fun canSend(body: String, shot: ByteArray?, editId: Long): Boolean {
        if (body.isNotEmpty() || shot != null) return true
        return editId > 0 && editingHasImage
    }

    private fun beginDraft(draft: Draft, localImage: ImageBitmap?): Rollback {
        val p0 = page ?: return Rollback(null, false, 0L)
        if (draft.editId > 0) {
            val target = p0.items.firstOrNull { it.id == draft.editId }
            page = p0.copy(items = p0.items.map {
                if (it.id == draft.editId) it.copy(body = draft.body, edited = true) else it
            })
            return Rollback(target?.body, target?.edited ?: false, 0L)
        }
        tempSeq -= 1
        val tempId = tempSeq
        val temp = Social.Comment(
            id = tempId,
            body = draft.body,
            at = System.currentTimeMillis(),
            author = social.handle().orEmpty(),
            parent = draft.parent,
            mine = true,
            avatar = social.avatarKey(),
            pending = true,
            localImage = localImage,
        )
        val items = if (draft.parent == 0L) listOf(temp) + p0.items else p0.items + temp
        page = p0.copy(items = items, total = p0.total + 1)
        return Rollback(null, false, tempId)
    }

    private fun postDraft(draft: Draft, rollback: Rollback, onClearedFocus: () -> Unit) {
        viewModelScope.launch {
            val path = if (draft.editId > 0) null else draft.shot?.let { social.uploadImage(it) }
            val err = when {
                draft.editId > 0 -> social.updateComment(draft.editId, draft.body)
                draft.shot != null && path == null -> R.string.comments_photo_failed
                else -> social.post(kind, id, draft.body, draft.parent, path)
            }
            sending = false
            if (err == null) {
                onPosted(draft, onClearedFocus)
            } else {
                onFailed(draft, rollback, path, err)
            }
        }
    }

    private suspend fun onPosted(draft: Draft, onClearedFocus: () -> Unit) {
        val anchor = if (draft.editId > 0) draft.editId else draft.parent
        val rootId = rootOf(anchor)
        if (rootId > 0) open = open + rootId
        editingId = 0L
        editingHasImage = false
        if (replyParent == draft.parent) {
            input = TextFieldValue()
            photo = null
            replyParent = 0L
            replyName = null
            replyTag = null
            onClearedFocus()
        }
        page = social.comments(kind, id)
        val roots = page?.items?.filter { it.parent == 0L }.orEmpty()
        val target = if (rootId > 0) roots.indexOfFirst { it.id == rootId } else 0
        if (target >= 0) pendingScroll = target
    }

    private fun rootOf(anchor: Long): Long {
        if (anchor <= 0) return anchor
        val byId = page?.items.orEmpty().associateBy { it.id }
        var rootId = anchor
        var hops = 0
        while (hops++ < 100) {
            val up = byId[rootId]?.parent ?: 0L
            if (up == 0L) break
            rootId = up
        }
        return rootId
    }

    private suspend fun onFailed(draft: Draft, rollback: Rollback, path: String?, err: Int) {
        if (path != null) social.deleteImage(path)
        val p1 = page
        if (p1 != null) {
            page = when {
                draft.editId > 0 -> p1.copy(items = p1.items.map {
                    if (it.id == draft.editId) {
                        it.copy(body = rollback.oldBody ?: it.body, edited = rollback.oldEdited)
                    } else {
                        it
                    }
                })
                rollback.tempId != 0L -> p1.copy(
                    items = p1.items.filter { it.id != rollback.tempId },
                    total = (p1.total - 1).coerceAtLeast(0),
                )
                else -> p1
            }
        }
        if (draft.editId == 0L) input = draft.input
        error = err
    }

    fun reactionValue(index: Int): Int = social.reactionValue(index)

    fun castComment(c: Social.Comment, value: Int) {
        if (c.pending) return
        val cur = page?.items?.firstOrNull { it.id == c.id } ?: return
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
                if (it.id == c.id) it.copy(likes = s.likes, reaction = s.mine, reactions = next) else it
            })
        }
        apply(before.toggled(value))
        viewModelScope.launch {
            val s = social.commentVote(c.id, value)
            apply(s ?: before)
        }
    }

    fun delete(comment: Social.Comment, onDeleted: () -> Unit) {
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
        viewModelScope.launch {
            if (social.deleteComment(comment.id)) {
                shots.forEach { social.deleteImage(it) }
                open = open - removedIds
                social.comments(kind, id)?.let { page = it }
                onDeleted()
            } else {
                if (snapshot != null) page = snapshot
                showActionError(R.string.comments_delete_failed to false)
            }
        }
    }

    fun report(comment: Social.Comment, reason: Social.ReportReason) {
        viewModelScope.launch {
            val ok = social.reportComment(comment.id, reason)
            showActionError(if (ok) R.string.comments_reported to true else R.string.comments_report_failed to false)
        }
    }

    private fun showActionError(value: Pair<Int, Boolean>) {
        actionError = value
        errorJob?.cancel()
        errorJob = viewModelScope.launch {
            delay(4000)
            actionError = null
        }
    }
}
