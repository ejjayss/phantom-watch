package dev.phantomwatch.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.social.Social
import java.util.concurrent.ConcurrentHashMap

internal const val ANONYMOUS_AVATAR = "anonymous"

// one identity everywhere: the picked key, else the anonymous face
internal fun currentAvatarKey(social: Social): String = social.avatarKey() ?: ANONYMOUS_AVATAR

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

@Composable
internal fun AvatarImage(key: String?, name: String, size: Dp) {
    val ctx = LocalContext.current
    val social = LocalAppContainer.current.social
    val bmp = remember(key) { key?.let { avatarBitmap(ctx, it) } }
    when {
        bmp != null -> Image(bmp, null, Modifier.size(size))
        key != null && key.contains('/') -> AsyncImage(
            model = social.imageUrl(key),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape),
        )
        else -> Box(
            Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.trimStart('@').firstOrNull()?.uppercase() ?: "?",
                color = Slate300, fontSize = (size.value * 0.36f).sp, fontFamily = WorkSans,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
