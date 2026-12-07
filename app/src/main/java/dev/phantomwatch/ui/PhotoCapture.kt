package dev.phantomwatch.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

private const val MaxSide = 1080

@Composable
internal fun rememberCameraShot(onShot: (ByteArray) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val slot = remember { arrayOfNulls<File>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val file = slot[0] ?: return@rememberLauncherForActivityResult
        val jpeg = if (res.resultCode == Activity.RESULT_OK) shrink(file.readBytes()) else ByteArray(0)
        file.delete()
        if (jpeg.isNotEmpty()) onShot(jpeg)
    }
    return {
        runCatching {
            val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
            val file = File(dir, "shot-${System.currentTimeMillis()}.jpg")
            slot[0] = file
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
            launcher.launch(
                Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                    .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION),
            )
        }
    }
}

private fun shrink(raw: ByteArray): ByteArray {
    if (raw.isEmpty()) return raw
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= MaxSide || bounds.outHeight / (sample * 2) >= MaxSide) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return ByteArray(0)
    val scale = MaxSide.toFloat() / maxOf(decoded.width, decoded.height)
    val scaled = if (scale < 1f) {
        Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true)
    } else {
        decoded
    }
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
    if (scaled !== decoded) scaled.recycle()
    decoded.recycle()
    return out.toByteArray()
}
