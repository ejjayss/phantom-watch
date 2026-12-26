package dev.phantomwatch.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Http
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.Stream
import dev.phantomwatch.data.Sub
import dev.phantomwatch.lan.LanShare
import dev.phantomwatch.provider.DeadHosts
import dev.phantomwatch.provider.DeadReleases
import dev.phantomwatch.provider.Providers
import dev.phantomwatch.subs.SubtitleCue
import dev.phantomwatch.subs.Subtitles
import java.util.concurrent.TimeUnit

internal fun trackName(f: Format): String {
    val lab = f.label ?: ""
    return if (lab.isNotEmpty()) "${f.language ?: "und"}:$lab" else (f.language ?: "und")
}

// embedded tracks carry a bare language code, show the name like the labelled ones do
internal fun textTrackName(f: Format): String =
    f.label?.takeIf { it.isNotBlank() }
        ?: f.language?.takeIf { it.isNotBlank() }?.let { Subtitles.langNameFor(it) ?: Providers.langName(it) ?: it }
        ?: "Unknown"

internal fun textTrackLabels(t: Tracks?): List<String> =
    t?.groups?.filter { it.type == C.TRACK_TYPE_TEXT }?.flatMap { g ->
        (0 until g.length).map { i -> textTrackName(g.getTrackFormat(i)) }
    }?.distinct().orEmpty()

internal fun selectedTextLabel(t: Tracks?): String? =
    t?.groups?.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }?.let { g ->
        val i = (0 until g.length).firstOrNull { g.isTrackSelected(it) } ?: 0
        textTrackName(g.getTrackFormat(i))
    }

internal fun pickEmbedOverride(exo: ExoPlayer, group: TrackGroup?, idx: Int, why: String, names: List<String>): Boolean {
    if (group == null || idx !in 0 until group.length) return false
    val sel = exo.trackSelector as? DefaultTrackSelector ?: return false
    return try {
        sel.parameters = sel.buildUponParameters()
            .setOverrideForType(TrackSelectionOverride(group, listOf(idx))).build()
        AppLog.d("embed $why $idx ${names.getOrNull(idx)}")
        true
    } catch (e: Exception) {
        AppLog.d("embed pick fail ${e.message}")
        false
    }
}

internal fun subLangCode(label: String): String = Subtitles.langCodeFor(label) ?: "en"

internal fun configsFor(
    subs: List<Sub>,
    firstUri: Uri? = null,
    preferredCodes: List<String> = listOf("en"),
): List<MediaItem.SubtitleConfiguration> {
    val ranked = Subtitles.rankCandidates(subs, preferredCodes)
    val codes = ranked.map { Subtitles.langCodeFor(it.label) ?: if (it.label.contains("english", true)) "en" else null }
    val defaultIdx = codes.indexOfFirst { it != null && it in preferredCodes }.takeIf { it >= 0 }
        ?: codes.indexOfFirst { it == "en" }.takeIf { it >= 0 }
        ?: 0
    return ranked.mapIndexed { i, sub ->
        val uri = if (i == 0 && firstUri != null) firstUri else Uri.parse(sub.url)
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(Subtitles.mimeOf(uri.toString()))
            .setLanguage(subLangCode(sub.label))
            .setLabel(sub.label)
            .apply {
                if (i == defaultIdx) setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            }
            .build()
    }
}

@OptIn(UnstableApi::class)
internal fun itemFor(
    url: String,
    hls: Boolean,
    cfgs: List<MediaItem.SubtitleConfiguration>,
    meta: MediaMetadata? = null,
): MediaItem {
    val low = url.lowercase()
    val b = MediaItem.Builder()
        .setUri(url)
        .setSubtitleConfigurations(cfgs)
    when {
        hls || ".m3u8" in low -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
        "/dash/" in low || ".mpd" in low -> b.setMimeType(MimeTypes.APPLICATION_MPD)
        else -> Unit
    }
    if (meta != null) b.setMediaMetadata(meta)
    return b.build()
}

internal fun looksEnglish(name: String): Boolean {
    val l = name.lowercase()
    return l.substringBefore(":").startsWith("en") || "english" in l
}

internal fun hasEnglishSubs(subs: List<Sub>): Boolean = subs.any { looksEnglish(it.label) }

// love subs drift on some encodes, only non love subs trusted for os skip
internal fun hasReliableEnSubs(subs: List<Sub>): Boolean =
    subs.any { looksEnglish(it.label) && it.src != "love" }

// format en subs flag is leg manifest call, labels alone miss sdh style names
internal fun reliableSubs(enSubs: Boolean, subs: List<Sub>): Boolean =
    (enSubs && subs.isNotEmpty()) || hasReliableEnSubs(subs)

internal fun <B : TrackSelectionParameters.Builder> B.textTrack(disabled: Boolean): B =
    apply { setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disabled) }

internal class PlayStats {
    var attachAt = 0L
    var startup = 0L
    var bufAt = 0L
    var lastSeekAt = 0L
    var stalls = 0
    var stallMs = 0L
    var err = ""
}

internal fun rankEmbed(names: List<String>): Int {
    var best = -1
    var bestScore = Int.MIN_VALUE
    names.forEachIndexed { i, n ->
        if (!looksEnglish(n)) return@forEachIndexed
        val l = n.lowercase()
        var s = 0
        if ("dialog" in l || "full" in l || "complete" in l) s += 10
        if ("sign" in l || "song" in l || "s&s" in l) s -= 10
        if ("forced" in l) s -= 20
        if (s > bestScore) {
            bestScore = s
            best = i
        }
    }
    return best
}

internal fun detectLang(cues: List<SubtitleCue>): String? {
    if (cues.isEmpty()) return null
    val step = maxOf(1, cues.size / 60)
    var ja = 0
    var ko = 0
    var zh = 0
    var en = 0
    var th = 0
    var ar = 0
    var ru = 0
    var n = 0
    var i = 0
    while (i < cues.size && n < 60) {
        val t = cues[i].text.replace(Regex("\\{[^}]*\\}"), "")
        if (t.isNotBlank()) {
            n++
            when {
                t.contains(Regex("[\u3040-\u30ff]")) -> ja++
                Regex("[\uac00-\ud7af]").containsMatchIn(t) -> ko++
                t.contains(Regex("[\u0e00-\u0e7f]")) -> th++
                t.contains(Regex("[\u0600-\u06ff]")) -> ar++
                t.contains(Regex("[\u0400-\u04ff]")) -> ru++
                t.contains(Regex("[\u4e00-\u9fff]")) -> zh++
                t.contains(Regex("[a-zA-Z]")) -> en++
            }
        }
        i += step
    }
    if (n == 0) return null
    val best = mapOf("ja" to ja, "ko" to ko, "th" to th, "ar" to ar, "ru" to ru, "zh" to zh, "en" to en)
        .maxByOrNull { it.value }
    return best?.takeIf { it.value > 0 }?.key
}

internal fun mediaHeaders(stream: Stream): Map<String, String> =
    mediaHeaders(stream.url, stream.headers, stream.referer, stream.auth)

internal fun mediaHeaders(
    url: String,
    headers: Map<String, String>,
    referer: String,
    auth: String? = null,
): Map<String, String> {
    val ref = when {
        url.startsWith("file") -> emptyMap()
        headers.isNotEmpty() -> headers
        referer.isNotEmpty() -> mapOf(
            "Referer" to referer,
            "Origin" to "https://${referer.substringAfter("://").substringBefore('/')}",
        )
        else -> emptyMap()
    }
    return mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126 Safari/537.36") +
        ref + (auth?.let { mapOf("Authorization" to it) } ?: emptyMap())
}

// 429 is rate limit and 403 expired token or geo block, retrying holds player
// on spinner for same response, surface it and let player switch legs
@UnstableApi
private class FailFastLoadPolicy : DefaultLoadErrorHandlingPolicy(6) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val code = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        if (code == 403 || code == 429) return C.TIME_UNSET
        // dead dns will not heal inside retry window, surface it, fallback switches leg
        val deadDns = generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }
            .any { it is java.net.UnknownHostException }
        if (deadDns) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

// 403 or 429 is url token or rate window not host, banning host is
// how one expired segment hid healthy cdn, only expired dns is worth ban
internal const val MAX_DIRECT_ERRS = 5

internal fun noteDeadHost(chain: String, code: Int?, url: String) {
    DeadReleases.urls.add(url)
    when {
        chain.contains("UnknownHostException") -> {
            DeadHosts.cooldown(url, 10)
            AppLog.d("player dead host ${DeadHosts.hostOf(url)}")
        }
        code == 429 -> AppLog.d("player rate limited ${DeadHosts.hostOf(url)}")
        code == 403 -> AppLog.d("player refused ${DeadHosts.hostOf(url)}")
    }
}

@OptIn(UnstableApi::class)
internal fun buildMediaFactory(
    context: android.content.Context,
    stream: Stream,
    headers: Map<String, String>,
): DefaultMediaSourceFactory {
    val retry = FailFastLoadPolicy()
    if (stream.url.startsWith("file")) {
        return DefaultMediaSourceFactory(
            DataSource.Factory {
                val inner = FileDataSource()
                object : DataSource {
                    override fun open(dataSpec: DataSpec): Long {
                        inner.open(dataSpec)
                        return C.LENGTH_UNSET.toLong()
                    }

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                        inner.read(buffer, offset, length)

                    override fun getUri(): android.net.Uri? = inner.uri

                    override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders

                    override fun close() = inner.close()

                    override fun addTransferListener(transferListener: TransferListener) =
                        inner.addTransferListener(transferListener)
                }
            },
        ).setLoadErrorHandlingPolicy(retry)
    }
    // okhttp drops dead keep alive connection, old httpurlconnection hung on it
    val http = OkHttpDataSource.Factory(
        Http.client.newBuilder()
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            // stalled segment socket retried at read timeout, 5s halves freeze
            .readTimeout(5, TimeUnit.SECONDS)
            .build(),
    )
        .setUserAgent(headers.getValue("User-Agent"))
        .setDefaultRequestProperties(headers)
    // cached subs are file:// while stream is https, http only factory finds track without cues
    return DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, http))
        .setLoadErrorHandlingPolicy(retry)
}

@OptIn(UnstableApi::class)
internal fun sourceFor(
    context: android.content.Context,
    stream: Stream,
    subs: List<Sub>,
    firstUri: Uri?,
    meta: MediaMetadata?,
): MediaSource {
    LanShare.onStream(stream, subs)
    return buildMediaFactory(context, stream, mediaHeaders(stream))
        .createMediaSource(itemFor(stream.url, stream.isHls, configsFor(subs, firstUri, Settings.subLangCodes(context)), meta))
}

@OptIn(UnstableApi::class)
internal fun buildPreviewPlayer(context: android.content.Context, stream: Stream): ExoPlayer {
    val headers = mediaHeaders(stream)
    val selector = DefaultTrackSelector(context).apply {
        val params = buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        // adaptive streams can serve small rendition, scrub only needs frame to look at
        // and 1080p seek costs more than picture is worth, single file sources keep their
        // only track, capping there would leave preview with nothing to show
        if (stream.isHls) params.setMaxVideoSizeSd()
        parameters = params.build()
    }
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(2000, 5000, 1000, 1000)
        .build()
    return ExoPlayer.Builder(context)
        .setTrackSelector(selector)
        .setMediaSourceFactory(buildMediaFactory(context, stream, headers))
        .setLoadControl(loadControl)
        .build()
        .apply {
            volume = 0f
            setScrubbingModeParameters(ScrubbingModeParameters.Builder().setUseDecodeOnlyFlag(false).build())
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    AppLog.d("preview err ${error.errorCodeName}")
                }
            })
            setMediaItem(itemFor(stream.url, stream.isHls, emptyList()))
            prepare()
        }
}
