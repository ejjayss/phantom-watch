package dev.phantomwatch.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.phantomwatch.social.Social
import java.util.concurrent.ConcurrentHashMap

internal const val ANONYMOUS_AVATAR = "anonymous"

// one identity everywhere: the picked key, else the anonymous face
internal fun currentAvatarKey(): String = Social.avatarKey() ?: ANONYMOUS_AVATAR

// saved once per key, comment sheet decodes every row otherwise
private val avatarCache = ConcurrentHashMap<String, ImageBitmap>()

internal fun avatarBitmap(context: Context, name: String): ImageBitmap? {
    avatarCache[name]?.let { return it }
    val b = runCatching {
        context.assets.open("avatars/$name.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
    }.getOrNull() ?: return null
    avatarCache[name] = b
    return b
}
