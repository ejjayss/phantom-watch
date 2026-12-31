package dev.phantomwatch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.phantomwatch.R
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.social.DevMessage
import kotlinx.coroutines.launch

// the same box Knit uses, keeps tall shots from eating the whole thread
private fun photoBox(w: Int, h: Int): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
    val r = if (w > 0 && h > 0) (w.toFloat() / h.toFloat()).coerceIn(0.55f, 2.2f) else 1.2f
    return if (r >= 1f) 240.dp to (240f / r).coerceIn(120f, 240f).dp
    else (280f * r).coerceIn(150f, 240f).dp to 280.dp
}

@Composable
internal fun rememberChatImageUrl(path: String?): String? {
    val social = LocalAppContainer.current.social
    var url by remember(path) { mutableStateOf<String?>(null) }
    LaunchedEffect(path) {
        url = if (path == null) null else social.signedChatImageUrl(path)
    }
    return url
}

@Composable
internal fun DevPhoto(path: String?, local: String?, w: Int, h: Int, modifier: Modifier = Modifier) {
    val signed = rememberChatImageUrl(path)
    val model: Any? = local?.let { java.io.File(it) } ?: signed
    val (wd, hd) = remember(w, h) { photoBox(w, h) }
    Box(
        modifier.size(wd, hd).clip(RoundedCornerShape(16.dp)).background(Color(0xFF2B2D33)),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(wd, hd),
        )
    }
}

@Composable
internal fun DevPhotoViewer(
    photos: List<DevMessage>,
    initialId: Long,
    nameOf: (DevMessage) -> String,
    onClose: () -> Unit,
) {
    if (photos.isEmpty()) return
    val start = remember(photos, initialId) { photos.indexOfFirst { it.id == initialId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start, pageCount = { photos.size })
    var bars by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(220)) }
    LaunchedEffect(closing) {
        if (closing) {
            enter.animateTo(0f, tween(170))
            onClose()
        }
    }
    BackHandler { if (!closing) closing = true }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                alpha = enter.value
                scaleX = 0.94f + 0.06f * enter.value
                scaleY = 0.94f + 0.06f * enter.value
            }
            .background(Color(0xFA0B0B0C)),
    ) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed && !closing,
            key = { photos[it].id },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            DevPhotoPage(photos[page], onBars = { bars = !bars }, onZoom = { zoomed = it })
        }
        DevPhotoBars(bars, photos, pager, nameOf) { if (!closing) closing = true }
        Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars))
    }
}

@Composable
private fun DevPhotoPage(photo: DevMessage, onBars: () -> Unit, onZoom: (Boolean) -> Unit) {
    val signed = rememberChatImageUrl(photo.image)
    val model: Any? = photo.localImage?.let { java.io.File(it) } ?: signed
    var scale by remember(photo.id) { mutableStateOf(1f) }
    var dx by remember(photo.id) { mutableStateOf(0f) }
    var dy by remember(photo.id) { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    val state = rememberTransformableState { z, pan, _ ->
        val next = (scale * z).coerceIn(1f, 4f)
        scale = next
        if (next > 1f) {
            dx = (dx + pan.x).coerceIn(-1400f, 1400f)
            dy = (dy + pan.y).coerceIn(-1400f, 1400f)
        } else {
            dx = 0f
            dy = 0f
        }
        onZoom(next > 1f)
    }
    Box(
        Modifier.fillMaxSize()
            .transformable(state)
            .pointerInput(photo.id) {
                detectTapGestures(
                    onTap = { onBars() },
                    onDoubleTap = {
                        scope.launch {
                            val out = scale > 1.05f
                            animate(scale, if (out) 1f else 2.5f, animationSpec = tween(220)) { v, _ -> scale = v }
                            if (out) {
                                animate(dx, 0f, animationSpec = tween(220)) { v, _ -> dx = v }
                                animate(dy, 0f, animationSpec = tween(220)) { v, _ -> dy = v }
                            }
                            onZoom(scale > 1.05f)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = dx
                translationY = dy
            },
        )
    }
}

@Composable
private fun DevPhotoBars(
    visible: Boolean,
    photos: List<DevMessage>,
    pager: androidx.compose.foundation.pager.PagerState,
    nameOf: (DevMessage) -> String,
    onClose: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(120)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(Color(0x66000000))
                    .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_back), "Back", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(8.dp))
            val photo = photos.getOrNull(pager.currentPage)
            Column(Modifier.weight(1f)) {
                Text(
                    photo?.let { nameOf(it) }.orEmpty(),
                    color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                if (photo != null) {
                    Text(
                        formatMessageStatus(photo.at, withStatus = false),
                        color = Slate400, fontSize = 12.sp, maxLines = 1,
                    )
                }
            }
            if (photos.size > 1) {
                Text(
                    "${pager.currentPage + 1}/${photos.size}",
                    color = Slate300, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}
