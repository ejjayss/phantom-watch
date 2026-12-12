package dev.phantomwatch.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import dev.phantomwatch.core.ioDispatcher
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_SIDE = 1080

@Composable
internal fun rememberCameraShot(onShot: (ByteArray) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val slot = remember { arrayOfNulls<File>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val file = slot[0] ?: return@rememberLauncherForActivityResult
        val ok = res.resultCode == Activity.RESULT_OK
        scope.launch {
            val jpeg = if (ok) withContext(ioDispatcher) {
                runCatching { shrink(file.readBytes()) }.getOrDefault(ByteArray(0))
            } else ByteArray(0)
            file.delete()
            if (jpeg.isNotEmpty()) onShot(jpeg)
        }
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

@Composable
internal fun rememberGalleryPick(onShot: (ByteArray) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val jpeg = withContext(ioDispatcher) {
                    runCatching {
                        ctx.contentResolver.openInputStream(uri)?.use { shrink(it.readBytes()) } ?: ByteArray(0)
                    }.getOrDefault(ByteArray(0))
                }
                if (jpeg.isNotEmpty()) onShot(jpeg)
            }
        }
    }
    return {
        launcher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }
}

private fun shrink(raw: ByteArray): ByteArray {
    if (raw.isEmpty()) return raw
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= MAX_SIDE || bounds.outHeight / (sample * 2) >= MAX_SIDE) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return ByteArray(0)
    val scale = MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height)
    val scaled = if (scale < 1f) {
        Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true)
    } else {
        decoded
    }
    val oriented = orient(scaled, raw)
    val out = ByteArrayOutputStream()
    oriented.compress(Bitmap.CompressFormat.JPEG, 85, out)
    if (oriented !== decoded) oriented.recycle()
    if (scaled !== decoded && scaled !== oriented) scaled.recycle()
    decoded.recycle()
    return out.toByteArray()
}

private fun rotationFor(orientation: Int): Float = when (orientation) {
    ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90f
    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
    ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270f
    else -> 0f
}

private fun orient(bitmap: Bitmap, raw: ByteArray): Bitmap {
    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(raw)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val rotate = rotationFor(orientation)
    val flipX = orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL ||
        orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
        orientation == ExifInterface.ORIENTATION_TRANSVERSE
    val flipY = orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL
    if (rotate == 0f && !flipX && !flipY) return bitmap
    val matrix = Matrix()
    if (rotate != 0f) matrix.postRotate(rotate)
    if (flipX || flipY) matrix.postScale(if (flipX) -1f else 1f, if (flipY) -1f else 1f)
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
