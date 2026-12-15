package dev.phantomwatch.provider

import android.content.Context
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.data.DetailCache
import dev.phantomwatch.data.Sub
import dev.phantomwatch.data.Title
import dev.phantomwatch.data.Tmdb
import kotlinx.coroutines.CancellationException
import java.net.HttpURLConnection
import java.net.URL

object TorrentFallback {
    suspend fun bundle(ctx: Context, media: Title, season: String, episode: String): Resolve.Bundle? {
        TorrentEngine.testMagnet(ctx)?.let { magnet ->
            val url = TorrentEngine.start(ctx, magnet, TorrentEngine.testPeer(ctx))
            AppLog.d("torrent test bypass providers url=$url")
            return Resolve.Bundle(listOf(VideoFormat(url, false, "torrent", 0)), torrentSubs(url), null)
        }
        if (!TorrentEngine.firstEnabled(ctx)) return null
        val anime = runCatching { DetailCache.detail(media.kind, media.id)?.language }.getOrNull() == "ja"
        val imdb = runCatching { Tmdb.imdbOf(media.id, media.kind, RemoteConfig.tmdbKey()) }.getOrNull()
        val query = MagnetSearch.Query(media.title, media.year, media.kind, season, episode, imdb, anime)
        val cands = MagnetSearch.search(query)
        AppLog.d(
            "torrent candidates ${cands.size} for ${media.title} s=$season e=$episode " +
                "anime=$anime imdb=$imdb top=${cands.firstOrNull()?.name?.take(60)}",
        )
        for (cand in cands.take(4)) {
            try {
                val url = TorrentEngine.start(
                    ctx, cand.input, "",
                    season.toIntOrNull() ?: 0, episode.toIntOrNull() ?: 0,
                )
                if (!probe(url)) {
                    AppLog.d("torrent probe failed ${cand.name.take(60)}")
                    continue
                }
                AppLog.d("torrent playing ${cand.name.take(80)} from ${cand.source}")
                return Resolve.Bundle(
                    listOf(VideoFormat(url, false, "torrent-${cand.height}", cand.height)),
                    torrentSubs(url),
                    imdb?.removePrefix("tt"),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppLog.d("torrent candidate failed ${cand.name.take(60)} ${e.message}")
            }
        }
        return null
    }

    private fun torrentSubs(url: String): List<Sub> {
        val all = TorrentEngine.subs(url).map { (name, subUrl) -> Sub(subLabel(name), subUrl, "torrent") }
        val english = all.filter { it.label == "English" }
        return (english.ifEmpty { all }).take(6)
    }

    private fun subLabel(name: String): String {
        val tokens = name.lowercase().split(Regex("[^a-z]+"))
        return when {
            tokens.any { it == "en" || it == "eng" || it == "english" } -> "English"
            tokens.any { it == "ja" || it == "jpn" || it == "japanese" } -> "Japanese"
            else -> name.substringBeforeLast('.', name).take(40)
        }
    }

    private fun probe(url: String): Boolean = try {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Range", "bytes=0-0")
            connectTimeout = 10_000
            readTimeout = 25_000
            instanceFollowRedirects = false
        }
        val code = c.responseCode
        runCatching { c.inputStream?.close() }
        c.disconnect()
        code == 206 || code == 200
    } catch (_: Exception) {
        false
    }
}
