package dev.phantomwatch.provider

import android.content.Context
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.data.DetailCache
import dev.phantomwatch.data.Settings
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
    val startMs: Long = 0L,
    val durationMs: Long = 0L,
    val owner: Long = 0L,
) {
    // magnet that actually played, caller marks it failed on decode error
    var winningInput: String? = null
    var playFromMs: Long = -1L
}

object TorrentSource {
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
                    TorrentPick(season.toIntOrNull() ?: 0, episode.toIntOrNull() ?: 0),
                )
                AppLog.d("torrent test bypass providers url=$url")
                session.winningInput = magnet
                success = true
                return Resolve.Bundle(
                    listOf(VideoFormat(url, false, "torrent", 0)),
                    torrentSubs(url, Settings.subLangCodes(ctx)),
                    null,
                )
            }
            if (!TorrentEngine.torrentEnabled(ctx)) return null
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
            if (!success) TorrentEngine.stopOwned(session.owner)
        }
    }

    private const val RACE_BATCH = 3
    private const val MAX_ATTEMPTS = 6

    private suspend fun tryCandidates(
        ctx: Context,
        query: MagnetSearch.Query,
        session: TorrentSession,
        cands: List<MagnetSearch.Candidate>,
    ): Resolve.Bundle? {
        val queue = cands.filter { it.input !in session.failedInputs }.take(MAX_ATTEMPTS).toMutableList()
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val batch = queue.take(RACE_BATCH)
            queue.subList(0, batch.size).clear()
            val season = query.season.toIntOrNull() ?: 0
            val episode = query.episode.toIntOrNull() ?: 0
            val winner: MagnetSearch.Candidate
            val url: String
            try {
                session.onStage(TorrentStage.METADATA)
                val won: String?
                val pick = TorrentPick(
                    season,
                    episode,
                    ReleaseMatch(query.title, query.year.orEmpty()),
                    session.startMs,
                    session.durationMs,
                )
                if (batch.size == 1) {
                    url = TorrentEngine.start(ctx, batch[0].input, "", pick)
                    won = batch[0].input
                } else {
                    val started = TorrentEngine.startRace(ctx, batch.map { it.input }, "", pick)
                    url = started.first
                    won = started.second
                }
                winner = batch.firstOrNull { it.input == won } ?: batch[0]
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppLog.d("torrent candidate failed ${batch.first().name.take(60)} ${e.message}")
                batch.forEach { session.failedInputs += it.input }
                TorrentEngine.stopOwned(session.owner)
                continue
            }
            currentCoroutineContext().ensureActive()
            session.onStage(TorrentStage.PROBING)
            val startAt = waitForData(url, session.startMs, session.durationMs)
            if (startAt != null) {
                session.winningInput = winner.input
                session.playFromMs = startAt
                AppLog.d("torrent playing ${winner.name.take(80)} from ${winner.source}")
                return Resolve.Bundle(
                    listOf(VideoFormat(url, false, "torrent-${winner.height}", winner.height)),
                    torrentSubs(url, Settings.subLangCodes(ctx)),
                    query.imdb?.removePrefix("tt"),
                )
            }
            AppLog.d("torrent probe failed ${winner.name.take(60)}")
            session.failedInputs += winner.input
            TorrentEngine.stopOwned(session.owner)
            queue.addAll(0, batch.filter { it.input != winner.input })
        }
        return null
    }

    internal fun torrentSubs(url: String, preferredCodes: List<String> = emptyList()): List<Sub> = rankTorrentSubs(
        TorrentEngine.subs(url).map { (name, subUrl) -> Sub(subLabel(name), subUrl, "torrent") },
        preferredCodes,
    )

    internal fun rankTorrentSubs(subs: List<Sub>, preferredCodes: List<String>): List<Sub> =
        Subtitles.rankCandidates(subs.distinctBy { it.url }, preferredCodes)
            .distinctBy { it.label }
            .take(6)

    internal fun subLabel(name: String): String {
        val code = Subtitles.langCodeFor(name)
        if (code != null) return Subtitles.langNameFor(code) ?: code
        return name.substringBeforeLast('.', name).substringAfterLast('/').take(40)
    }

    private const val PREBUFFER_BYTES = 4L * 1024 * 1024
    private const val PREBUFFER_GRACE_NANOS = 4_000_000_000L
    private const val NO_PEER_WAIT_NANOS = 10_000_000_000L

    // piece 0 can take far longer than one probe timeout on slow swarms,
    // only byte-probe once a peer is live or bytes are actually landing
    private suspend fun waitForData(url: String, startMs: Long, durationMs: Long): Long? {
        val startedAt = System.nanoTime()
        val deadline = startedAt + 30_000_000_000L
        var probedAt = 0L
        var probedOffset = 0L
        var playFrom = startMs
        while (true) {
            val st = TorrentEngine.status()
            val offset = if (probedAt == 0L && probeReady(st)) probeStart(url, st, startMs, durationMs) else null
            if (offset != null) {
                probedAt = System.nanoTime()
                probedOffset = offset
                val wantedOffset = resumeOffset(st?.fileLen ?: 0, startMs, durationMs)
                playFrom = playFromMs(startMs, offset, wantedOffset)
            }
            if (probedAt != 0L && dataReady(st, probedOffset, probedAt)) return playFrom
            if (probedAt == 0L && swarmGone(st, System.nanoTime() - startedAt)) return null
            if (System.nanoTime() >= deadline) return null
            currentCoroutineContext().ensureActive()
            kotlinx.coroutines.delay(500)
        }
    }

    private fun probeStart(url: String, st: TorrentStatus?, startMs: Long, durationMs: Long): Long? {
        val offset = resumeOffset(st?.fileLen ?: 0, startMs, durationMs)
        if (probe(url, offset)) return offset
        if (offset > 0 && probe(url, 0L)) return 0L
        return null
    }

    private fun resumeOffset(fileLen: Long, startMs: Long, durationMs: Long): Long {
        if (startMs <= 0 || durationMs <= 0 || fileLen <= 0) return 0L
        return (fileLen * (startMs.toDouble() / durationMs).coerceIn(0.0, 1.0)).toLong()
    }

    internal fun playFromMs(startMs: Long, probedOffset: Long, resumeOffset: Long): Long =
        if (probedOffset == 0L && resumeOffset > 0L) 0L else startMs

    private fun dataReady(st: TorrentStatus?, offset: Long, probedAt: Long): Boolean {
        // resume byte is already verified by the probe, prebuffer only covers fresh starts
        if (offset > 0) return true
        val have = st?.haveBytes ?: -1
        val target = minOf(PREBUFFER_BYTES, st?.fileLen ?: 0)
        if (target > 0 && have >= target) return true
        // slow swarm still plays, just without the cushion
        return System.nanoTime() - probedAt >= PREBUFFER_GRACE_NANOS
    }

    internal fun probeReady(st: TorrentStatus?): Boolean =
        st != null && (st.peers > 0 || (st.frac ?: 0f) > 0f)

    internal fun swarmGone(st: TorrentStatus?, elapsedNanos: Long): Boolean {
        if (st == null || elapsedNanos < NO_PEER_WAIT_NANOS) return false
        if (st.haveBytes > 0 || st.connecting > 0) return false
        // bytes never moved, a flickering peer is not a swarm
        return st.peers == 0 || st.haveBytes <= 0L
    }

    private fun probe(url: String, offsetBytes: Long = 0L): Boolean {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Range", "bytes=$offsetBytes-${offsetBytes + 3}")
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
