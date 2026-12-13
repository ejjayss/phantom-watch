package dev.phantomwatch.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition

@Composable
internal fun SkullHero(size: Dp, lift: Dp = 0.dp, asset: String = "animated/skull_comments_empty.json") {
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset(asset))
    val anim by animateLottieCompositionAsState(composition, iterations = 1)
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -lift.toPx() }) {
            LottieAnimation(composition = composition, progress = { anim }, modifier = Modifier.fillMaxSize())
        }
    }
}
