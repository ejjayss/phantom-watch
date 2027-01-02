package dev.phantomwatch.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.Action
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dev.phantomwatch.MainActivity
import dev.phantomwatch.R
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.di.appContainer
import dev.phantomwatch.social.DevChatCache
import dev.phantomwatch.social.Social
import dev.phantomwatch.social.registerPushToken
import dev.phantomwatch.ui.Cyan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Push {
    const val CHANNEL = "releases"
    const val CHANNEL_COMMENTS = "comments"
    const val CHANNEL_ANNOUNCE = "announcements"
    const val TOPIC = "releases"
    const val TOPIC_ANNOUNCE = "announcements"
    private const val ID = 7
    private const val TAG_RELEASE = "release"
    private const val TAG_COMMENT = "comment"
    private const val TAG_DEV = "dev"
    private const val TAG_ANNOUNCE = "announce"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    // comments sheet currently on screen, pushes for it are redundant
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
        appContext = context.applicationContext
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
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ANNOUNCE,
                context.getString(R.string.push_channel_announcements),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.push_channel_announcements_note)
            },
        )
        refreshRegistration()
        runCatching { FirebaseMessaging.getInstance().subscribeToTopic(TOPIC_ANNOUNCE) }
        if (Settings.on(context, SettingsKeys.NOTIFY_RELEASES, true)) {
            runCatching { FirebaseMessaging.getInstance().subscribeToTopic(TOPIC) }
                .onSuccess { task -> task.addOnCompleteListener { AppLog.d("push topic ${it.isSuccessful}") } }
        }
    }

    fun setReleasesTopic(enabled: Boolean) {
        val fcm = FirebaseMessaging.getInstance()
        val task = if (enabled) fcm.subscribeToTopic(TOPIC) else fcm.unsubscribeFromTopic(TOPIC)
        task.addOnCompleteListener {
            AppLog.d("push releases topic enabled=$enabled ok=${it.isSuccessful}")
        }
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
            val social = appContext?.appContainer()?.social ?: return@launch
            runCatching { social.registerPushToken(token) }
                .onFailure { AppLog.d("push register ${it.message.orEmpty()}") }
        }
    }

    fun show(context: Context, title: String, body: String) {
        val context = AppLocale.of(context)
        val open = Intent(context, MainActivity::class.java)
            .setData(Uri.parse("pw://release"))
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
        runCatching { NotificationManagerCompat.from(context).notify(TAG_RELEASE, ID, note) }
    }

    private fun counts(context: Context) =
        context.applicationContext.getSharedPreferences("push_counts", Context.MODE_PRIVATE)

    fun clearCount(context: Context, rootId: Long) {
        if (rootId <= 0L) return
        counts(context).edit().remove("c$rootId").apply()
    }

    fun dismissThread(context: Context, rootId: Long) {
        if (rootId <= 0L) return
        runCatching { NotificationManagerCompat.from(context).cancel(TAG_COMMENT, rootId.toInt()) }
        runCatching { NotificationManagerCompat.from(context).cancel(TAG_DEV, rootId.toInt()) }
        clearCount(context, rootId)
    }

    fun handleComment(context: Context, data: Map<String, String>) {
        val ctx = AppLocale.of(context.applicationContext)
        if (!Settings.on(ctx, SettingsKeys.NOTIFY_ALL, true)) return
        scope.launch {
            val avatar = runCatching { PushArt.avatarFor(ctx, data["avatar"].orEmpty()) }.getOrNull()
            val imagePath = data["image_path"].orEmpty()
            val photo = if (imagePath.isNotEmpty()) {
                runCatching { PushArt.remoteBitmap(ctx.appContainer().social.imageUrl(imagePath), 1024) }.getOrNull()
            } else {
                null
            }
            withContext(Dispatchers.Main) { showComment(ctx, data, avatar, photo) }
        }
    }

    private fun openTap(context: Context, target: PushOpen.CommentTarget, rootId: Long, nid: Int): PendingIntent {
        // dev message ids share a number space with comments, so the uri has to differ too
        val open = Intent(context, MainActivity::class.java)
            .setData(Uri.parse(if (target.kind == "dev") "pw://dev/$rootId" else "pw://comment/$rootId"))
            .putExtra(PushOpen.EXTRA, PushOpen.COMMENT)
            .putExtra(PushOpen.KIND, target.kind)
            .putExtra(PushOpen.TMDB, target.tmdbId)
            .putExtra(PushOpen.COMMENT_ID, target.commentId.toString())
            .putExtra(PushOpen.DEV_THREAD, target.threadId.orEmpty())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            nid,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun replyAction(
        context: Context,
        target: PushOpen.CommentTarget,
        rootId: Long,
        title: String,
        nid: Int,
    ): Action {
        val replyIntent = Intent(context, ReplyReceiver::class.java)
            .setData(Uri.parse("pw://reply/${target.commentId}"))
            .putExtra(ReplyReceiver.EXTRA_KIND, target.kind)
            .putExtra(ReplyReceiver.EXTRA_TMDB, target.tmdbId)
            .putExtra(ReplyReceiver.EXTRA_COMMENT, target.commentId)
            .putExtra(ReplyReceiver.EXTRA_ROOT, rootId)
            .putExtra(ReplyReceiver.EXTRA_TITLE, title)
        val replyTap = PendingIntent.getBroadcast(
            context,
            nid,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val replyInput = RemoteInput.Builder(ReplyReceiver.KEY)
            .setLabel(context.getString(R.string.push_reply_action))
            .build()
        return Action.Builder(
            IconCompat.createWithResource(context, R.drawable.ic_notification),
            context.getString(R.string.push_reply_action),
            replyTap,
        ).addRemoteInput(replyInput).build()
    }

    private fun showComment(
        context: Context,
        data: Map<String, String>,
        avatar: Bitmap?,
        photo: Bitmap?,
    ) {
        val kind = data["kind"].orEmpty()
        val mediaKind = data["media_kind"].orEmpty()
        val tmdb = data["tmdb_id"]?.toIntOrNull() ?: 0
        val commentId = data["comment_id"]?.toLongOrNull() ?: 0L
        val rootId = (data["root_id"]?.toLongOrNull() ?: commentId).takeIf { it > 0L } ?: commentId
        if (isViewing(mediaKind, tmdb)) {
            clearCount(context, rootId)
            return
        }

        val title = data["title"].orEmpty().ifBlank {
            context.getString(
                if (kind == "mention") R.string.push_mention_title else R.string.push_reply_title,
            )
        }
        val body = data["body"].orEmpty().ifBlank {
            context.getString(R.string.push_comment_body)
        }
        val nid = if (rootId > 0L) rootId.toInt() else ID
        val prefs = counts(context)
        val count = (prefs.getInt("c$rootId", 0) + 1).coerceAtMost(99)
        if (rootId > 0L) prefs.edit().putInt("c$rootId", count).apply()

        val tap = openTap(context, PushOpen.CommentTarget(mediaKind, tmdb, commentId), rootId, nid)
        val replyAction = replyAction(
            context,
            PushOpen.CommentTarget(mediaKind, tmdb, commentId),
            rootId,
            title,
            nid,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_COMMENTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setColor(Cyan.toArgb())
            .setContentIntent(tap)
            .addAction(replyAction)
            .setAutoCancel(true)
        if (avatar != null) builder.setLargeIcon(avatar)
        if (count > 1) builder.setNumber(count)
        if (photo != null) {
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(photo)
                    .bigLargeIcon(avatar)
                    .setBigContentTitle(title)
                    .setSummaryText(body),
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body).setBigContentTitle(title))
        }
        runCatching { NotificationManagerCompat.from(context).notify(TAG_COMMENT, nid, builder.build()) }
    }

    private fun devReplyAction(
        context: Context,
        rootId: Long,
        title: String,
        nid: Int,
        sender: String,
    ): Action {
        val replyIntent = Intent(context, ReplyReceiver::class.java)
            .setData(Uri.parse("pw://reply/dev/$rootId"))
            .putExtra(ReplyReceiver.EXTRA_KIND, "dev")
            .putExtra(ReplyReceiver.EXTRA_ROOT, rootId)
            .putExtra(ReplyReceiver.EXTRA_TITLE, title)
            .putExtra(ReplyReceiver.EXTRA_DEV_SENDER, sender)
        val replyTap = PendingIntent.getBroadcast(
            context,
            nid,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val replyInput = RemoteInput.Builder(ReplyReceiver.KEY)
            .setLabel(context.getString(R.string.push_reply_action))
            .build()
        return Action.Builder(
            IconCompat.createWithResource(context, R.drawable.ic_notification),
            context.getString(R.string.push_reply_action),
            replyTap,
        ).addRemoteInput(replyInput).build()
    }

    fun handleDevMessage(context: Context, data: Map<String, String>) {
        val ctx = AppLocale.of(context.applicationContext)
        if (!Settings.on(ctx, SettingsKeys.NOTIFY_ALL, true)) return
        val viewing = DevChatCache.openThread
        if (viewing != null && (DevChatCache.isDev != true || viewing == data["sender_id"])) return
        scope.launch {
            val avatar = runCatching { PushArt.avatarFor(ctx, data["avatar"].orEmpty()) }.getOrNull()
            withContext(Dispatchers.Main) {
                val title = data["title"].orEmpty().ifBlank { ctx.getString(R.string.push_reply_title) }
                val body = data["body"].orEmpty().ifBlank { ctx.getString(R.string.push_dev_photo) }
                val rootId = data["root_id"]?.toLongOrNull() ?: 9001L
                val nid = rootId.toInt()
                val sender = data["sender_id"].orEmpty()
                val tap = openTap(ctx, PushOpen.CommentTarget("dev", 0, 0, sender.takeIf { it.isNotBlank() }), rootId, nid)
                val builder = NotificationCompat.Builder(ctx, CHANNEL_COMMENTS)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setColor(Cyan.toArgb())
                    .setContentIntent(tap)
                    .addAction(devReplyAction(ctx, rootId, title, nid, sender))
                    .setAutoCancel(true)
                    .setStyle(
                        NotificationCompat.BigTextStyle()
                            .bigText(body)
                            .setBigContentTitle(title),
                    )
                if (avatar != null) builder.setLargeIcon(avatar)
                runCatching {
                    NotificationManagerCompat.from(ctx).notify(TAG_DEV, nid, builder.build())
                }
            }
        }
    }

    fun handleAnnouncement(context: Context, data: Map<String, String>) {
        val ctx = AppLocale.of(context.applicationContext)
        if (!Settings.on(ctx, SettingsKeys.NOTIFY_ALL, true)) return
        scope.launch {
            val imageUrl = data["image_url"].orEmpty()
            val photo = if (imageUrl.isNotEmpty()) {
                runCatching { PushArt.remoteBitmap(imageUrl, 1024) }.getOrNull()
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                val title = data["title"].orEmpty().ifBlank {
                    ctx.getString(R.string.push_announcement_title)
                }
                val body = data["body"].orEmpty()
                val nid = data["announcement_id"]?.toIntOrNull() ?: 8001
                val open = Intent(ctx, MainActivity::class.java)
                    .setData(Uri.parse("pw://announce/$nid"))
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                val tap = PendingIntent.getActivity(
                    ctx,
                    nid,
                    open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val builder = NotificationCompat.Builder(ctx, CHANNEL_ANNOUNCE)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setColor(Cyan.toArgb())
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                if (photo != null) {
                    builder.setLargeIcon(photo)
                    builder.setStyle(
                        NotificationCompat.BigPictureStyle()
                            .bigPicture(photo)
                            .setBigContentTitle(title)
                            .setSummaryText(body),
                    )
                } else if (body.isNotEmpty()) {
                    builder.setStyle(NotificationCompat.BigTextStyle().bigText(body).setBigContentTitle(title))
                }
                runCatching { NotificationManagerCompat.from(ctx).notify(TAG_ANNOUNCE, nid, builder.build()) }
            }
        }
    }

    fun showFailed(
        context: Context,
        title: String,
        rootId: Long,
    ) {
        val context = AppLocale.of(context)
        val nid = if (rootId > 0L) rootId.toInt() else ID
        val shownTitle = title.ifBlank {
            context.getString(R.string.push_reply_title)
        }
        val note = NotificationCompat.Builder(context, CHANNEL_COMMENTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(shownTitle)
            .setContentText(context.getString(R.string.push_reply_failed))
            .setColor(Cyan.toArgb())
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG_COMMENT, nid, note) }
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
    const val DEV_THREAD = "pw_dev_thread"

    data class CommentTarget(val kind: String, val tmdbId: Int, val commentId: Long, val threadId: String? = null)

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
                val thread = intent.getStringExtra(DEV_THREAD)?.takeIf { it.isNotBlank() }
                if (kind.isNotEmpty() && (tmdb > 0 || kind == "dev")) {
                    comment = CommentTarget(kind, tmdb, cid, thread)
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
        if (Settings.on(this, SettingsKeys.NOTIFY_RELEASES, true)) {
            runCatching { FirebaseMessaging.getInstance().subscribeToTopic(Push.TOPIC) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        AppLog.d("push msg kind=${data["kind"].orEmpty()} tmdb=${data["tmdb_id"].orEmpty()}")
        if (data["kind"] == "reply" || data["kind"] == "mention") {
            Push.handleComment(this, data)
            return
        }
        if (data["kind"] == "dev_message" || data["kind"] == "dev_reaction") {
            Push.handleDevMessage(this, data)
            return
        }
        if (data["kind"] == "announcement") {
            Push.handleAnnouncement(this, data)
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
