package dev.phantomwatch.ui

import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.phantomwatch.R
import dev.phantomwatch.social.DevChatCache
import dev.phantomwatch.social.DevDraft
import dev.phantomwatch.social.DevMessage
import kotlinx.coroutines.launch

internal class DevChatComposer(val ui: DevChatUi, val thread: String?) {
    val draftKey = thread ?: ui.me ?: "me"
    var draft by mutableStateOf(DevDrafts[draftKey].orEmpty())
    var sending by mutableStateOf(false)
    var editing by mutableStateOf<DevMessage?>(null)
    var deleteTarget by mutableStateOf<DevMessage?>(null)
    var photoBytes by mutableStateOf<ByteArray?>(null)
    var photoW by mutableIntStateOf(0)
    var photoH by mutableIntStateOf(0)
    var lastReply by mutableStateOf<DevMessage?>(null)

    fun updateDraft(text: String) {
        draft = text
        DevDrafts[draftKey] = text
    }

    fun clearDraft() {
        draft = ""
        DevDrafts[draftKey] = ""
    }

    fun attachPhoto(bytes: ByteArray) {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        photoBytes = bytes
        photoW = bounds.outWidth
        photoH = bounds.outHeight
    }

    fun send() {
        if (sending) return
        val text = draft.trim()
        val target = editing
        if (target != null) {
            if (text.isNotEmpty()) sendEdit(target, text)
            return
        }
        val photo = photoBytes
        if (text.isEmpty() && photo == null) return
        sendNew(text, photo)
    }

    private fun sendEdit(target: DevMessage, text: String) {
        sending = true
        val body = text.take(1000)
        clearDraft()
        editing = null
        ui.localEdit(target.copy(body = body, edited = true))
        DevChatCache.sendScope.launch {
            val ok = ui.devChat.edit(target.id, body)
            if (!ok) {
                ui.localEdit(target)
                editing = target
                if (draft.isBlank() || draft == body) updateDraft(body)
                toast(R.string.dev_chat_failed)
            }
            sending = false
        }
    }

    private fun sendNew(text: String, photo: ByteArray?) {
        sending = true
        val target = ui.replyTo
        val body = text.take(1000)
        val quote = target?.let { photoQuote(it, ui.ctx.getString(R.string.dev_chat_photo)) }?.take(240)
        val local = photo?.let { localPhotoFile(it) }
        val pending = DevMessage(
            id = -System.nanoTime(),
            threadUser = (if (ui.isDev) thread else ui.me).orEmpty(),
            sender = ui.me.orEmpty(),
            body = body,
            logs = if (ui.isDev) null else ui.devChat.logSnapshot(),
            read = false,
            at = System.currentTimeMillis(),
            replyToId = target?.id?.takeIf { it > 0 },
            replyQuote = quote,
            imageW = photoW,
            imageH = photoH,
            localImage = local?.absolutePath?.takeIf { local.isFile },
        )
        clearDraft()
        photoBytes = null
        ui.replyWith(null)
        ui.localAdd(pending)
        val owner = ui.me
        DevChatCache.sendScope.launch { deliver(SendJob(pending, body, photo, target, quote, owner)) }
    }

    private data class SendJob(
        val pending: DevMessage,
        val body: String,
        val photo: ByteArray?,
        val target: DevMessage?,
        val quote: String?,
        val owner: String?,
    )

    private suspend fun deliver(job: SendJob) {
        val pending = job.pending
        val body = job.body
        val photo = job.photo
        val target = job.target
        val quote = job.quote
        val owner = job.owner
        if (pending.id in DevChatCache.cancelled) {
            ui.localRemove(pending)
            sending = false
            return
        }
        val path = if (photo != null) ui.devChat.uploadImage(photo) else null
        if (photo != null && path == null) {
            fail(pending, body, photo, target)
            return
        }
        if (path != null) preload(path)
        // the account that typed it has to still be the one posting
        if (ui.container.social.me() != owner || pending.id in DevChatCache.cancelled) {
            ui.localRemove(pending)
            if (path != null) runCatching { ui.container.social.deleteChatImage(path) }
            sending = false
            return
        }
        val sentId = ui.devChat.send(
            DevDraft(
                body = body,
                threadUser = if (ui.isDev) thread else null,
                attachLogs = !ui.isDev,
                replyToId = target?.id?.takeIf { it > 0 },
                replyQuote = quote,
                image = path,
                imageW = photoW,
                imageH = photoH,
            ),
        )
        if (sentId != null) {
            ui.sent(pending.id, sentId)
        } else {
            if (path != null) runCatching { ui.container.social.deleteChatImage(path) }
            fail(pending, body, photo, target)
        }
        sending = false
    }

    private fun fail(pending: DevMessage, body: String, photo: ByteArray?, target: DevMessage?) {
        ui.localRemove(pending)
        ui.replyWith(target)
        if (draft.isBlank() || draft == body) updateDraft(body)
        photoBytes = photo
        toast(if (ui.devChat.throttled) R.string.dev_chat_slow else R.string.dev_chat_failed)
        sending = false
    }

    private fun localPhotoFile(bytes: ByteArray): java.io.File {
        val dir = java.io.File(ui.ctx.cacheDir, "devchat").apply { mkdirs() }
        val f = java.io.File(dir, "p${System.nanoTime()}.jpg")
        runCatching { f.writeBytes(bytes) }
        return f
    }

    private suspend fun preload(path: String) {
        val url = ui.container.social.signedChatImageUrl(path) ?: return
        val ctx = ui.ctx
        runCatching {
            coil3.SingletonImageLoader.get(ctx).enqueue(
                coil3.request.ImageRequest.Builder(ctx).data(url).build(),
            )
        }
    }

    private fun toast(res: Int) {
        android.os.Handler(android.os.Looper.getMainLooper())
            .post { Toast.makeText(ui.ctx, res, Toast.LENGTH_SHORT).show() }
    }
}
