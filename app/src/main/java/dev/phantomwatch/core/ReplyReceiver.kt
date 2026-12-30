package dev.phantomwatch.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import dev.phantomwatch.di.appContainer
import dev.phantomwatch.social.DevChat
import dev.phantomwatch.social.DevDraft
import dev.phantomwatch.social.Social
import dev.phantomwatch.social.loadRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY)?.toString()?.trim().orEmpty()
        val mediaKind = intent.getStringExtra(EXTRA_KIND).orEmpty()
        val tmdb = intent.getIntExtra(EXTRA_TMDB, 0)
        val commentId = intent.getLongExtra(EXTRA_COMMENT, 0L)
        val rootId = intent.getLongExtra(EXTRA_ROOT, commentId)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()

        val pending = goAsync()
        val social = context.appContainer().social
        scope.launch {
            try {
                val ok = if (mediaKind == "dev") {
                    val isDev = social.loadRole()
                    val sender = intent.getStringExtra(EXTRA_DEV_SENDER).orEmpty()
                    text.isNotEmpty() &&
                        text.length <= 1000 &&
                        DevChat(social).send(
                            DevDraft(
                                body = text,
                                threadUser = if (isDev) sender else null,
                                attachLogs = !isDev,
                            ),
                        ) != null
                } else {
                    text.isNotEmpty() &&
                        tmdb > 0 &&
                        mediaKind.isNotEmpty() &&
                        Social.validCommentBody(text) &&
                        social.post(mediaKind, tmdb, text, parent = commentId) == null
                }
                if (ok) {
                    Push.dismissThread(context, rootId)
                } else {
                    Push.showFailed(context, title, rootId)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val KEY = "pw_reply_text"
        const val EXTRA_KIND = "pw_rp_kind"
        const val EXTRA_TMDB = "pw_rp_tmdb"
        const val EXTRA_COMMENT = "pw_rp_comment"
        const val EXTRA_ROOT = "pw_rp_root"
        const val EXTRA_TITLE = "pw_rp_title"
        const val EXTRA_DEV_SENDER = "pw_rp_sender"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
