package dev.phantomwatch.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.data.Title
import dev.phantomwatch.provider.TorrentStage
import dev.phantomwatch.ui.ConfirmDialog
import dev.phantomwatch.ui.WorkSans
import kotlinx.coroutines.delay

@Composable
internal fun PlayerFailedOverlay(show: Boolean, offline: Boolean, onRetry: () -> Unit, onBack: () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(show) {
        if (!show) {
            failed = false
            return@LaunchedEffect
        }
        delay(2500)
        failed = true
    }
    if (!failed) return
    ConfirmDialog(
        title = stringResource(if (offline) R.string.player_connection_lost_title else R.string.player_playback_failed),
        body = stringResource(R.string.player_playback_stopped_body),
        cancel = stringResource(R.string.player_no_stream_back),
        confirm = stringResource(R.string.common_retry),
        onCancel = onBack,
        onConfirm = onRetry,
        icon = painterResource(R.drawable.ic_no_stream),
    )
}

@Composable
internal fun PlayerBuildFailed(error: String, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.player_build_failed, error))
        Button(onClick = onBack) { Text(stringResource(R.string.common_back)) }
    }
}

@Composable
internal fun PlayerResolving(
    title: String,
    season: String,
    episode: String,
    resolveErr: String?,
    media: Title,
    overview: String?,
    fullscreen: Boolean = false,
    controlsAlpha: Float = 1f,
    torrentStage: TorrentStage? = null,
    torrentStarted: Boolean = false,
    torrentRetrying: Boolean = false,
    resolvingProviders: Boolean = false,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onEpisode: (String, String) -> Unit,
    onOpenTitle: (Title) -> Unit,
) {
    BackHandler(onBack = onBack)
    val cfg = LocalConfiguration.current
    // same shell player uses once stream lands, resolving never flips layout
    val tablet = cfg.screenWidthDp >= 840
    val wide = cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val stageH = (minOf(cfg.screenWidthDp, cfg.screenHeightDp).toFloat() * 9 / 16).dp
    val stage: @Composable (Modifier, Boolean, Boolean) -> Unit = { mod, fsUi, bar ->
        Box(mod) {
            PlayerStage(
                title = if (season.isNotEmpty() && episode.isNotEmpty()) stringResource(R.string.title_season_episode, title, season, episode) else title,
                fullscreen = fsUi, seekBar = bar, isPlaying = false, stalled = true,
                positionMs = 0, durationMs = 0, bufferedMs = 0, controlsVisible = true,
                flash = null, seekMark = null, seekInset = 0.dp, locked = false,
                lockButton = false,
                subsOn = false, canSubs = false, canSettings = false, controlsEnabled = false,
                controlsAlpha = controlsAlpha,
                torrentStage = torrentStage, torrentStarted = torrentStarted, torrentRetrying = torrentRetrying,
                resolvingProviders = resolvingProviders,
                onBack = onBack, onFullscreen = if (fsUi) onBack else ({}), onTogglePlay = {}, onToggleLock = {},
                onSeek = {}, onInteract = {}, onZoneTap = {}, onToggleSubs = {},
                onSwipe = { _, _ -> }, onSwipeEnd = {},
                video = { v -> Box(v.fillMaxSize().background(Color.Black)) },
            )
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (tablet) {
            PlayerPanel(
                media = media, season = season, episode = episode, overview = overview,
                onEpisode = onEpisode, onOpenTitle = onOpenTitle, video = { stage(it, false, false) },
            )
        } else if (wide) {
            stage(Modifier.fillMaxSize(), fullscreen, true)
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().statusBarsPadding().height(stageH)) { stage(Modifier.fillMaxSize(), false, false) }
                PlayerPanel(
                    media = media, season = season, episode = episode,
                    overview = overview, onEpisode = onEpisode, onOpenTitle = onOpenTitle,
                )
            }
        }
        if (resolveErr != null) {
            ConfirmDialog(
                title = stringResource(R.string.player_no_stream_title),
                body = stringResource(R.string.player_no_stream_body),
                cancel = stringResource(R.string.player_no_stream_back),
                confirm = stringResource(R.string.common_retry),
                onCancel = onBack,
                onConfirm = onRetry,
                icon = painterResource(R.drawable.ic_no_stream),
            )
        }
    }
}

@Composable
internal fun torrentStageMessage(stage: TorrentStage?, retrying: Boolean, providers: Boolean): String? {
    if (providers) return stringResource(R.string.player_searching_providers)
    if (retrying) return stringResource(R.string.player_torrent_retrying)
    return when (stage) {
        null -> null
        TorrentStage.SEARCHING -> stringResource(R.string.player_torrent_searching)
        TorrentStage.METADATA -> stringResource(R.string.player_torrent_metadata)
        TorrentStage.PROBING -> stringResource(R.string.player_torrent_probing)
        TorrentStage.DOWNLOADING -> stringResource(R.string.player_torrent_buffering)
    }
}
