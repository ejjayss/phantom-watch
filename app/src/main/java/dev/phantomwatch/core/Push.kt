package dev.phantomwatch.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dev.phantomwatch.MainActivity
import dev.phantomwatch.R
import dev.phantomwatch.social.Social
import dev.phantomwatch.ui.Cyan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object Push {
    const val CHANNEL = "releases"
    const val CHANNEL_COMMENTS = "comments"
    const val TOPIC = "releases"
    private const val ID = 7
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // the comments sheet currently on screen; pushes for it are redundant
    // because realtime already paints the new row
    @Volatile
    private var viewingKind: String? = null

    @Volatile
    private var viewingId: Int = 0

    fun setViewing(kind: String, id: Int) {
        viewingKind = kind
        viewingId = id
    }

    fun clearViewing(kind: String, id: Int) {
        if (viewingKind == kind && viewingId == id) {
            viewingKind = null
            viewingId = 0
        }
    }

    private fun isViewing(kind: String, id: Int): Boolean =
        viewingKind == kind && viewingId == id

    fun init(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.push_channel_releases),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.push_channel_releases_note)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_COMMENTS,
                context.getString(R.string.push_channel_comments),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.push_channel_comments_note)
            },
        )
        refreshRegistration()
        runCatching { FirebaseMessaging.getInstance().subscribeToTopic(TOPIC) }
            .onSuccess { task -> task.addOnCompleteListener { AppLog.d("push topic ${it.isSuccessful}") } }
    }

    fun refreshRegistration() {
        runCatching { FirebaseMessaging.getInstance().token }
            .onSuccess { task ->
                task.addOnCompleteListener {
                    if (it.isSuccessful) {
                        it.result?.takeIf { t -> t.isNotEmpty() }?.let { t -> syncToken(t) }
                    } else {
                        AppLog.d("push token ${it.exception?.message.orEmpty()}")
                    }
                }
            }
    }

    fun syncToken(token: String) {
        scope.launch {
            runCatching { Social.registerPushToken(token) }
                .onFailure { AppLog.d("push register ${it.message.orEmpty()}") }
        }
    }

    fun show(context: Context, title: String, body: String) {
        val open = Intent(context, MainActivity::class.java)
            .putExtra(PushOpen.EXTRA, PushOpen.ABOUT)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(
            context,
            0,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setColor(Cyan.toArgb())
            .setLargeIcon(PushArt.thumb(context))
            .setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(PushArt.banner(context))
                    .bigLargeIcon(null as Bitmap?)
                    .setBigContentTitle(title)
                    .setSummaryText(body),
            )
            .setContentIntent(tap)
            .addAction(0, context.getString(R.string.push_open), tap)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID, note) }
    }

    fun showComment(context: Context, data: Map<String, String>) {
        val kind = data["kind"].orEmpty()
        val mediaKind = data["media_kind"].orEmpty()
        val tmdb = data["tmdb_id"]?.toIntOrNull() ?: 0
        if (isViewing(mediaKind, tmdb)) return

        val title = data["title"].orEmpty().ifBlank {
            context.getString(
                if (kind == "mention") R.string.push_mention_title else R.string.push_reply_title,
            )
        }
        val body = data["body"].orEmpty().ifBlank {
            context.getString(R.string.push_comment_body)
        }
        val nid = data["notification_id"]?.toIntOrNull()
            ?: data["comment_id"]?.toIntOrNull()
            ?: ID
        val open = Intent(context, MainActivity::class.java)
            .putExtra(PushOpen.EXTRA, PushOpen.COMMENT)
            .putExtra(PushOpen.KIND, mediaKind)
            .putExtra(PushOpen.TMDB, tmdb)
            .putExtra(PushOpen.COMMENT_ID, data["comment_id"].orEmpty())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(
            context,
            nid,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(context, CHANNEL_COMMENTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body).setBigContentTitle(title))
            .setColor(Cyan.toArgb())
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(nid, note) }
    }
}

// tap lands in activity, routing happens in ui
object PushOpen {
    const val EXTRA = "pw_open"
    const val ABOUT = "about"
    const val COMMENT = "comment"
    const val KIND = "pw_kind"
    const val TMDB = "pw_tmdb"
    const val COMMENT_ID = "pw_comment"

    data class CommentTarget(val kind: String, val tmdbId: Int, val commentId: Long)

    var about by mutableStateOf(false)
    var comment by mutableStateOf<CommentTarget?>(null)

    fun take(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA)) {
            ABOUT -> {
                about = true
                intent.removeExtra(EXTRA)
            }
            COMMENT -> {
                val tmdb = intent.getIntExtra(TMDB, 0)
                val cid = intent.getStringExtra(COMMENT_ID)?.toLongOrNull() ?: 0L
                val kind = intent.getStringExtra(KIND).orEmpty()
                if (tmdb > 0 && kind.isNotEmpty()) {
                    comment = CommentTarget(kind, tmdb, cid)
                }
                intent.removeExtra(EXTRA)
            }
        }
    }

    fun consume() {
        about = false
    }
}

class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        AppLog.d("push token refreshed")
        Push.syncToken(token)
        runCatching { FirebaseMessaging.getInstance().subscribeToTopic(Push.TOPIC) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        AppLog.d("push msg kind=${data["kind"].orEmpty()} tmdb=${data["tmdb_id"].orEmpty()}")
        if (data["kind"] == "reply" || data["kind"] == "mention") {
            Push.showComment(this, data)
            return
        }
        val title = data["title"].orEmpty().ifBlank {
            message.notification?.title ?: getString(R.string.push_release_title)
        }
        val body = data["body"].orEmpty().ifBlank {
            message.notification?.body.orEmpty().ifBlank { getString(R.string.push_release_body) }
        }
        Push.show(this, title, body)
    }
}
