package dev.phantomwatch.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.phantomwatch.R
import dev.phantomwatch.di.appContainer
import dev.phantomwatch.social.Social
import dev.phantomwatch.ui.ANONYMOUS_AVATAR
import dev.phantomwatch.ui.avatarBitmap
import java.net.URL

object PushArt {
    private const val W = 1024
    private const val H = 512

    // artwork carries own type, this only crops it to 2:1 notification draws
    fun banner(context: Context): Bitmap {
        val art = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(art)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val photo = BitmapFactory.decodeResource(context.resources, R.drawable.notify_banner) ?: return art
        val src = Rect()
        crop(photo.width, photo.height, src)
        canvas.drawBitmap(photo, src, RectF(0f, 0f, W.toFloat(), H.toFloat()), paint)
        photo.recycle()
        return art
    }

    fun thumb(context: Context): Bitmap {
        val side = 256
        val art = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val photo = BitmapFactory.decodeResource(context.resources, R.drawable.notify_banner) ?: return art
        val src = Rect()
        // ghost sits right of centre, wordmark left of it
        val keep = (photo.height * 0.86f).toInt()
        val cx = (photo.width * 0.76f).toInt()
        val top = (photo.height - keep) / 2
        src.set(cx - keep / 2, top, cx + keep / 2, top + keep)
        Canvas(art).drawBitmap(photo, src, RectF(0f, 0f, side.toFloat(), side.toFloat()), paint)
        photo.recycle()
        return art
    }

    fun remoteBitmap(url: String, maxDim: Int): Bitmap? = runCatching {
        val conn = URL(url).openConnection().apply {
            connectTimeout = 5000
            readTimeout = 8000
        }
        if (conn.contentLengthLong > 4L * 1024 * 1024) return@runCatching null
        val bytes = conn.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > 4 * 1024 * 1024) return@use null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return@runCatching null
        if (bytes.isEmpty()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return@runCatching null
        val sample = sampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    fun avatarFor(context: Context, key: String?): Bitmap? {
        if (key.isNullOrBlank()) return null
        avatarBitmap(context, key)?.let { return it.asAndroidBitmap() }
        if (key == ANONYMOUS_AVATAR) return null
        return remoteBitmap(context.appContainer().social.imageUrl(key), 256)
    }

    // cap longest side and total pixels, not just both-sides-large: a thin
    // 60000x1000 image would otherwise decode at full size (~240 MB)
    private fun sampleSize(outWidth: Int, outHeight: Int, maxDim: Int): Int {
        var sample = 1
        while (sample < 1024) {
            val w = outWidth / sample
            val h = outHeight / sample
            if (w <= maxDim * 4 && h <= maxDim * 4 && w.toLong() * h <= 4_000_000L) break
            sample *= 2
        }
        return sample
    }

    private fun crop(width: Int, height: Int, out: Rect) {
        if (width.toFloat() / height > W.toFloat() / H) {
            val keep = (height * W.toFloat() / H).toInt()
            val left = (width - keep) / 2
            out.set(left, 0, left + keep, height)
        } else {
            val keep = (width * H.toFloat() / W).toInt()
            val top = (height - keep) / 2
            out.set(0, top, width, top + keep)
        }
    }
}
