package dev.phantomwatch.ui

import android.content.Context
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.TextureView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.player.TrailerAudio
import dev.phantomwatch.player.TrailerBridge
import dev.phantomwatch.player.TrailerCache
import dev.phantomwatch.player.loadControl
import dev.phantomwatch.player.playerClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun TrailerHero(
    videoId: String,
    poster: String?,
    modifier: Modifier = Modifier,
    onSurface: (TextureView?) -> Unit = {},
    audio: TrailerAudio? = null,
    fit: Boolean = false,
) {
    val chrome = LocalTrailerChrome.current
    val ctx = LocalContext.current
    var stream by remember(videoId) { mutableStateOf<TrailerBridge.Result?>(null) }
    var muted by remember { mutableStateOf(false) }
    var paused by remember(videoId) { mutableStateOf(false) }
    var started by remember(videoId) { mutableStateOf(false) }
    var buffering by remember(videoId) { mutableStateOf(true) }
    var pos by remember(videoId) { mutableStateOf(0L) }
    val frac = remember(videoId) { mutableFloatStateOf(0f) }
    var trackAspect by remember(videoId) { mutableFloatStateOf(0f) }
    var texView by remember { mutableStateOf<TextureView?>(null) }
    var bestFrac by remember(videoId) { mutableFloatStateOf(0f) }
    val exo = remember(videoId) {
        val b = if (audio != null) ExoPlayer.Builder(ctx, audio.renderers(ctx)) else ExoPlayer.Builder(ctx)
        val cap = if (chrome.prewarm) 12_000 else 30_000
        b.setLoadControl(loadControl(cap, startMs = 800, minBufferMs = cap))
            .build().also { AppLog.d("trailer make $videoId ${System.identityHashCode(it)}") }
    }
    val fade by animateFloatAsState(if (started) 1f else 0f, label = "trailerFade")
    val aspectCb = LocalTrailerAspect.current
    val onAspectNow = rememberUpdatedState(aspectCb)
    val trackAspectNow = rememberUpdatedState(trackAspect)

    fun trySample() {
        if (aspectCb == null || !started) return
        val tex = texView
        val track = trackAspectNow.value
        if (tex == null || !tex.isAvailable || track <= 0f) return
        val bmp = runCatching { tex.getBitmap(160, 90) }.getOrNull() ?: return
        val frac = pictureFraction(bmp) ?: return
        if (frac < 0.55f || frac <= bestFrac) return
        bestFrac = frac
        val pic = track / frac
        AppLog.d("trailer pic ${"%.2f".format(track)} -> ${"%.2f".format(pic)}")
        onAspectNow.value?.invoke(pic)
    }

    fun toggle() {
        if (exo.playWhenReady) exo.pause() else exo.play()
        paused = !exo.playWhenReady
    }

    DisposableEffect(videoId) {
        // 4k vp9 rung inits only when it wins race for decoder instance, drop once and retry
        var capped = false
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                started = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val ratio = videoSize.pixelWidthHeightRatio
                if (videoSize.width > 0 && videoSize.height > 0 && ratio > 0f) {
                    val a = videoSize.width * ratio / videoSize.height
                    trackAspect = a
                    onAspectNow.value?.invoke(a)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                AppLog.d("trailer err ${error.errorCodeName} ${error.message}")
                AppLog.d("trailer cause ${error.cause?.stackTraceToString()?.take(1200)}")
                if (capped || error.errorCode != PlaybackException.ERROR_CODE_DECODER_INIT_FAILED) return
                val sel = exo.trackSelector as? DefaultTrackSelector ?: return
                val s = stream ?: return
                capped = true
                val at = exo.currentPosition.coerceAtLeast(0)
                sel.parameters = sel.buildUponParameters().setMaxVideoSize(1920, 1080).build()
                exo.setMediaSource(source(ctx, s))
                exo.seekTo(at)
                exo.prepare()
                AppLog.d("trailer cap 1080 retry at ${at / 1000}s")
            }

            override fun onPlaybackStateChanged(state: Int) {
                AppLog.d("trailer state $state")
            }
        }
        exo.addListener(l)
        onDispose {
            exo.removeListener(l)
            AppLog.d("trailer release $videoId")
            exo.release()
            onSurface(null)
        }
    }
    LaunchedEffect(videoId) {
        TrailerBridge.warm()
        stream = TrailerBridge.resolve(videoId)
    }
    LaunchedEffect(stream?.hls ?: stream?.video) {
        val s = stream ?: return@LaunchedEffect
        AppLog.d("trailer src ${if (s.hls != null) "hls" else "adaptive"} audio=${audio != null}")
        exo.setMediaSource(source(ctx, s))
        exo.volume = if (muted || chrome.prewarm) 0f else 1f
        exo.repeatMode = Player.REPEAT_MODE_ONE
        exo.playWhenReady = !chrome.prewarm
        exo.prepare()
    }
    LaunchedEffect(stream) {
        while (isActive) {
            pos = exo.currentPosition.coerceAtLeast(0)
            buffering = exo.playbackState == Player.STATE_BUFFERING || exo.playbackState == Player.STATE_IDLE
            delay(250)
        }
    }
    LaunchedEffect(stream) {
        while (isActive) {
            withFrameNanos { }
            val d = exo.duration
            if (d > 0) frac.floatValue = (exo.currentPosition.toFloat() / d).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(muted) {
        exo.volume = if (muted || chrome.prewarm) 0f else 1f
    }
    LaunchedEffect(chrome.prewarm, chrome.paused, stream) {
        if (stream == null) return@LaunchedEffect
        exo.volume = if (muted || chrome.prewarm) 0f else 1f
        exo.playWhenReady = !chrome.prewarm && !chrome.paused
    }
    // baked letterbox bars are inside the track, sample the surface to size the picture itself
    LaunchedEffect(videoId, started) {
        if (!started || aspectCb == null) return@LaunchedEffect
        delay(700)
        repeat(5) {
            trySample()
            if (bestFrac >= 0.97f) return@LaunchedEffect
            delay(1200)
        }
    }
    LaunchedEffect(chrome.progress) {
        if (chrome.progress || aspectCb == null) return@LaunchedEffect
        repeat(3) {
            trySample()
            if (bestFrac >= 0.97f) return@LaunchedEffect
            delay(900)
        }
    }

    Box(modifier) {
        if (poster != null && !(fit && fade > 0.99f)) {
            // fit posters take the video frame rect so the first frame lands without a jump
            val posterMod = if (fit) {
                Modifier.align(Alignment.Center).fillMaxWidth()
                    .aspectRatio(if (trackAspect > 0f) trackAspect else 16f / 9f)
            } else {
                Modifier.fillMaxSize()
            }
            AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = posterMod)
        } else {
            Box(Modifier.fillMaxSize().background(if (fit) Color.Black else SurfaceColor))
        }
        if (stream != null) {
            AndroidView(
                factory = { c ->
                    val v = LayoutInflater.from(c).inflate(R.layout.trailer_view, null) as PlayerView
                    v.player = exo
                    val surf = v.videoSurfaceView as? TextureView
                    texView = surf
                    onSurface(surf)
                    v
                },
                update = { v ->
                    v.player = exo
                    v.resizeMode = if (fit) AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                },
                modifier = Modifier.fillMaxSize().alpha(fade),
            )
        }
        Box(Modifier.fillMaxSize().pointerInput(stream) {
            detectTapGestures { if (stream != null) toggle() }
        })
        if (stream != null && buffering && poster == null) {
            CircularProgressIndicator(
                color = Cyan,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(40.dp),
            )
        }
        if (chrome.muteOverPlay) {
            val controls = chrome.controls && stream != null && paused && !buffering
            val show by animateFloatAsState(if (controls) 1f else 0f, tween(180), label = "clipControls")
            Column(
                Modifier.align(Alignment.Center).offset(y = (-25).dp).graphicsLayer {
                    alpha = show
                    scaleX = 0.92f + 0.08f * show
                    scaleY = scaleX
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IconButton(onClick = { muted = !muted }, enabled = controls, modifier = Modifier.size(48.dp)) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.52f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(if (muted) R.drawable.ic_volume_off_clips else R.drawable.ic_volume_on_clips),
                            contentDescription = if (muted) stringResource(R.string.player_unmute) else stringResource(R.string.player_mute),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                // 48dp touch box adds 9dp under the 30dp chip, spacer tops it up to an 11dp visual gap
                Spacer(Modifier.height(2.dp))
                Box(
                    Modifier.size(62.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.52f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = stringResource(R.string.common_play),
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
        } else {
            if (stream != null && paused && !buffering) {
                Box(
                    Modifier.align(Alignment.Center).size(54.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.52f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = stringResource(R.string.common_play),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (stream != null) {
                IconButton(
                    onClick = { muted = !muted },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp + chrome.topInset, end = 12.dp)
                        .size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.42f)),
                ) {
                    Icon(
                        painter = painterResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on),
                        contentDescription = if (muted) stringResource(R.string.player_unmute) else stringResource(R.string.player_mute),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        val progressAlpha by animateFloatAsState(
            if (chrome.progress && stream != null) 1f else 0f,
            tween(250, easing = FastOutSlowInEasing), label = "progressAlpha",
        )
        if (stream != null && (chrome.progress || progressAlpha > 0f)) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().alpha(progressAlpha)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.62f)))
                    .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 12.dp + chrome.bottomInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.weight(1f).height(3.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.26f))
                        .drawBehind {
                            val done = size.width * frac.floatValue
                            if (done <= 0f) return@drawBehind
                            drawRoundRect(
                                color = Color.White,
                                size = Size(done, size.height),
                                cornerRadius = CornerRadius(size.height / 2f),
                            )
                            drawCircle(Color.White, size.height * 1.7f, Offset(done, size.height / 2f))
                        },
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    playerClock(pos),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                )
            }
        }
    }
}

private fun pictureFraction(bmp: Bitmap): Float? {
    val w = bmp.width
    val h = bmp.height
    val pixels = IntArray(w * h)
    bmp.getPixels(pixels, 0, w, 0, 0, w, h)
    bmp.recycle()

    fun pictureRow(y: Int): Boolean {
        var sum = 0
        for (x in 0 until w) {
            val p = pixels[y * w + x]
            sum += ((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF)
        }
        return sum / w > 9
    }
    val first = (0 until h).indexOfFirst { pictureRow(it) }
    if (first < 0) return null
    val fromBottom = (h - 1 downTo 0).indexOfFirst { pictureRow(it) }
    return (h - fromBottom - first).toFloat() / h
}

private fun source(ctx: Context, s: TrailerBridge.Result): MediaSource {
    val hls = s.hls
    if (hls != null) {
        return HlsMediaSource.Factory(TrailerCache.dataSource(ctx)).createMediaSource(MediaItem.fromUri(hls))
    }
    val factory = ProgressiveMediaSource.Factory(TrailerCache.dataSource(ctx))
    return MergingMediaSource(
        factory.createMediaSource(MediaItem.fromUri(s.video!!)),
        factory.createMediaSource(MediaItem.fromUri(s.audio!!)),
    )
}
