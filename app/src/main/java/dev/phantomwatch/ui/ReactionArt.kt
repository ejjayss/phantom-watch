package dev.phantomwatch.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.phantomwatch.R
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottiePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val ReactionFiles = listOf("a110.json", "a189.json", "a139.json", "a006.json", "a071.json", "a045.json", "a049.json")

// sync cache so a picked face paints on the same frame as the count, not a parse later
val ReactionCache = mutableStateMapOf<String, LottieComposition>()

suspend fun preloadReactions(ctx: Context) {
    withContext(Dispatchers.IO) {
        for (file in ReactionFiles) {
            if (ReactionCache[file] != null) continue
            val comp = LottieCompositionFactory.fromAssetSync(ctx, "animated/$file").value
            if (comp != null) ReactionCache[file] = comp
        }
    }
}

private data class ArtBox(val scale: Float, val dx: Float, val dy: Float)

// asset ink is not centred in the 512 canvas, each file sits its own way
private val DefaultArtBox = ArtBox(1.02f, 0f, 0.015f)
private val ArtBoxes = mapOf(
    "a110.json" to ArtBox(0.88f, 0.001f, -0.021f),
    "a189.json" to ArtBox(0.89f, -0.004f, -0.007f),
    "a006.json" to ArtBox(1.11f, 0f, 0.014f),
    "a071.json" to ArtBox(1.07f, -0.05f, 0.064f),
    "a045.json" to ArtBox(1.07f, -0.083f, 0.041f),
    "a049.json" to ArtBox(1.11f, -0.007f, 0f),
)

@Composable
fun ReactionArt(
    file: String, size: Dp, playing: Boolean = false, static: Boolean = false, tint: Color? = null, disc: Color? = null,
) {
    val asyncComposition by rememberLottieComposition(LottieCompositionSpec.Asset("animated/$file"))
    val composition = ReactionCache[file] ?: asyncComposition
    var introDone by remember { mutableStateOf(static) }
    LaunchedEffect(composition, static) {
        if (static) return@LaunchedEffect
        composition?.let { delay((it.duration * 1000).toLong() + 120)
            introDone = true }
    }
    val hot = playing || (!static && !introDone)
    val anim by animateLottieCompositionAsState(
        composition = composition,
        iterations = if (playing) LottieConstants.IterateForever else 1,
        isPlaying = hot,
        restartOnPlay = true,
    )
    val box = ArtBoxes[file] ?: DefaultArtBox
    val layer: GraphicsLayerScope.() -> Unit = {
        scaleX = box.scale
        scaleY = box.scale
        translationX = -size.toPx() * box.dx
        translationY = size.toPx() * box.dy
    }
    val art = Modifier.size(size).graphicsLayer(layer)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (disc != null) {
            val discPainter = rememberLottiePainter(composition = composition, progress = if (hot) anim else 0f)
            Canvas(
                Modifier.size(size).graphicsLayer {
                    val grow = 1.22f
                    scaleX = box.scale * grow
                    scaleY = box.scale * grow
                    translationX = -size.toPx() * box.dx * grow
                    translationY = size.toPx() * box.dy * grow
                },
            ) {
                val area = this.size
                with(discPainter) { draw(size = area, colorFilter = ColorFilter.tint(disc)) }
            }
        }
        if (tint == null) {
            LottieAnimation(
                composition = composition,
                progress = { if (hot) anim else 0f },
                modifier = art,
            )
        } else {
            TintedArt(composition, if (hot) anim else 0f, tint, art)
        }
    }
}

@Composable
private fun TintedArt(composition: LottieComposition?, progress: Float, tint: Color, modifier: Modifier) {
    val painter = rememberLottiePainter(composition = composition, progress = progress)
    val filter = remember(tint) { monoFilter(tint) }
    Canvas(modifier) {
        val area = this.size
        with(painter) { draw(size = area, colorFilter = filter) }
    }
}

private fun monoFilter(tint: Color): ColorFilter {
    val lr = 0.2126f
    val lg = 0.7152f
    val lb = 0.0722f
    val matrix = ColorMatrix(
        floatArrayOf(
            lr * tint.red, lg * tint.red, lb * tint.red, 0f, 0f,
            lr * tint.green, lg * tint.green, lb * tint.green, 0f, 0f,
            lr * tint.blue, lg * tint.blue, lb * tint.blue, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    return ColorFilter.colorMatrix(matrix)
}

@Composable
internal fun ReactionRow(onPick: (Int) -> Unit, showLabel: Boolean = true, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(start = 25.dp, top = 14.dp, end = 25.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReactionFiles.forEachIndexed { index, file ->
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { onPick(index) },
                contentAlignment = Alignment.Center,
            ) {
                ReactionArt(file, 36.dp)
            }
        }
    }
    if (showLabel) {
        Text(
            stringResource(R.string.comments_react), color = MetaInk, fontSize = 16.sp,
            fontFamily = WorkSans, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
        )
    }
}
