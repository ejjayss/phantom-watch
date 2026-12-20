package dev.phantomwatch.provider

import android.content.Context
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.data.DetailCache
import dev.phantomwatch.data.Sub
import dev.phantomwatch.data.Title
import dev.phantomwatch.data.Tmdb
import dev.phantomwatch.subs.Subtitles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.net.HttpURLConnection
import java.net.URL

enum class TorrentStage { SEARCHING, METADATA, PROBING, DOWNLOADING }

// per screen resolve state: stage callback plus magnets that already
// failed, kept by caller across retries, retry advances
class TorrentSession(
    val onStage: (TorrentStage) -> Unit = {},
    val failedInputs: MutableSet<String> = mutableSetOf(),
) {
    // magnet that actually played, caller marks it failed on decode error
    var winningInput: String? = null
}

object TorrentFallback {
    suspend fun bundle(
        ctx: Context,
        media: Title,
        season: String,
        episode: String,
        session: TorrentSession = TorrentSession(),
    ): Resolve.Bundle? {
        var success = false
        try {
            TorrentEngine.testMagnet(ctx)?.let { magnet ->
                session.onStage(TorrentStage.METADATA)
                val url = TorrentEngine.start(
                    ctx, magnet, TorrentEngine.testPeer(ctx),
                    season.toIntOrNull() ?: 0, episode.toIntOrNull() ?: 0,
                )
                AppLog.d("torrent test bypass providers url=$url")
                session.winningInput = magnet
                success = true
                return Resolve.Bundle(listOf(VideoFormat(url, false, "torrent", 0)), torrentSubs(url), null)
            }
            if (!TorrentEngine.torrentFallbackEnabled(ctx)) return null
            session.onStage(TorrentStage.SEARCHING)
            val anime = runCatching { DetailCache.detail(media.kind, media.id)?.language }.getOrNull() == "ja"
            val imdb = runCatching { Tmdb.imdbOf(media.id, media.kind, RemoteConfig.tmdbKey()) }.getOrNull()
            val query = MagnetSearch.Query(media.title, media.year, media.kind, season, episode, imdb, anime)
            val cands = MagnetSearch.search(
                query, TorrentEngine.audioPref(ctx), TorrentEngine.qualityPref(ctx),
                dev.phantomwatch.data.Settings.audioLangNames(ctx),
            )
            AppLog.d(
                "torrent candidates ${cands.size} for ${media.title} s=$season e=$episode " +
                    "anime=$anime imdb=$imdb top=${cands.firstOrNull()?.name?.take(60)}",
            )
            val found = tryCandidates(ctx, query, session, cands)
            if (found != null) success = true
            return found
        } finally {
            if (!success) TorrentEngine.stopAsync()
        }
    }

    private suspend fun tryCandidates(
        ctx: Context,
        query: MagnetSearch.Query,
        session: TorrentSession,
        cands: List<MagnetSearch.Candidate>,
    ): Resolve.Bundle? {
        val attempts = cands.filter { it.input !in session.failedInputs }.take(6)
        for (cand in attempts) {
            currentCoroutineContext().ensureActive()
            try {
                session.onStage(TorrentStage.METADATA)
                val url = TorrentEngine.start(
                    ctx, cand.input, "",
                    query.season.toIntOrNull() ?: 0, query.episode.toIntOrNull() ?: 0,
                )
                currentCoroutineContext().ensureActive()
                session.onStage(TorrentStage.PROBING)
                if (!waitForData(url)) {
                    AppLog.d("torrent probe failed ${cand.name.take(60)}")
                    session.failedInputs += cand.input
                    TorrentEngine.stopAsync()
                    continue
                }
                currentCoroutineContext().ensureActive()
                session.winningInput = cand.input
                AppLog.d("torrent playing ${cand.name.take(80)} from ${cand.source}")
                return Resolve.Bundle(
                    listOf(VideoFormat(url, false, "torrent-${cand.height}", cand.height)),
                    torrentSubs(url),
                    query.imdb?.removePrefix("tt"),
                )
            } catch (ce: CancellationException) {
                session.failedInputs += cand.input
                throw ce
            } catch (e: Exception) {
                AppLog.d("torrent candidate failed ${cand.name.take(60)} ${e.message}")
                session.failedInputs += cand.input
                TorrentEngine.stopAsync()
            }
        }
        return null
    }

    internal fun torrentSubs(url: String): List<Sub> {
        val all = TorrentEngine.subs(url)
            .map { (name, subUrl) -> Sub(subLabel(name), subUrl, "torrent") }
            .distinctBy { it.url }
        val english = all.filter { it.label == "English" }.distinctBy { it.label }
        return (english.ifEmpty { all.distinctBy { it.label } }).take(6)
    }

    internal fun subLabel(name: String): String {
        val code = Subtitles.langCodeFor(name)
        if (code != null) return Subtitles.langNameFor(code) ?: code
        return name.substringBeforeLast('.', name).substringAfterLast('/').take(40)
    }

    private const val PREBUFFER_BYTES = 4L * 1024 * 1024
    private const val PREBUFFER_GRACE_NANOS = 4_000_000_000L

    // piece 0 can take far longer than one probe timeout on slow swarms,
    // only byte-probe once a peer is live or bytes are actually landing
    private suspend fun waitForData(url: String): Boolean {
        val deadline = System.nanoTime() + 30_000_000_000L
        var probedAt = 0L
        while (true) {
            val st = TorrentEngine.status()
            if (probedAt == 0L && probeReady(st) && probe(url)) probedAt = System.nanoTime()
            if (probedAt != 0L) {
                val have = st?.haveBytes ?: -1
                val target = minOf(PREBUFFER_BYTES, st?.fileLen ?: 0)
                if (target > 0 && have >= target) return true
                // slow swarm still plays, just without the cushion
                if (System.nanoTime() - probedAt >= PREBUFFER_GRACE_NANOS) return true
            }
            if (System.nanoTime() >= deadline) return false
            currentCoroutineContext().ensureActive()
            kotlinx.coroutines.delay(500)
        }
    }

    internal fun probeReady(st: TorrentStatus?): Boolean =
        st != null && (st.peers > 0 || (st.frac ?: 0f) > 0f)

    private fun probe(url: String): Boolean {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Range", "bytes=0-0")
            connectTimeout = 3_000
            // loopback sends headers before piece 0 exists, byte is test
            readTimeout = 3_000
            instanceFollowRedirects = false
        }
        return try {
            val code = c.responseCode
            val first = if (code == 206 || code == 200) {
                runCatching { c.inputStream.read() }.getOrDefault(-1)
            } else {
                -1
            }
            (code == 206 || code == 200) && first >= 0
        } catch (_: Exception) {
            false
        } finally {
            runCatching { c.inputStream?.close() }
            c.disconnect()
        }
    }
}
