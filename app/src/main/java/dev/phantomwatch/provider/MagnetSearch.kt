package dev.phantomwatch.provider

import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.abs

object MagnetSearch {
    data class Candidate(
        val name: String,
        val input: String,
        val sizeBytes: Long,
        val seeders: Int,
        val height: Int,
        val source: String,
    )

    private val trackers = listOf(
        "https://tracker.opentrackr.org/announce",
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
    )

    data class Query(
        val title: String,
        val year: String?,
        val kind: String,
        val season: String,
        val episode: String,
        val imdb: String?,
        val anime: Boolean,
    )

    suspend fun search(q: Query): List<Candidate> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Candidate>()
        if (q.kind == "movie") {
            runCatching { out += yts(q.title, q.year, q.imdb) }
                .onFailure { AppLog.d("torrent yts failed $it") }
        }
        runCatching { out += nyaa(q.title, q.kind, q.season, q.episode, q.anime) }
            .onFailure { AppLog.d("torrent nyaa failed $it") }
        rank(out, q.season, q.episode, q.kind == "movie")
    }

    private fun httpGet(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", Providers.UA).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            return r.body?.string()
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun magnetFor(infoHashHex: String): String {
        val sb = StringBuilder("magnet:?xt=urn:btih:").append(infoHashHex.trim().lowercase())
        for (t in trackers) sb.append("&tr=").append(enc(t))
        return sb.toString()
    }

    private fun yts(title: String, year: String?, imdb: String?): List<Candidate> {
        val q = imdb?.takeIf { it.startsWith("tt") }
            ?: listOf(title, year.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
        val url = "https://movies-api.accel.li/api/v2/list_movies.json?query_term=${enc(q)}&limit=5&with_rt_ratings=false"
        val body = httpGet(url) ?: return emptyList()
        val movies = JSONObject(body).optJSONObject("data")?.optJSONArray("movies") ?: return emptyList()
        val wantYear = year?.toIntOrNull()
        val out = mutableListOf<Candidate>()
        for (i in 0 until movies.length()) {
            val m = movies.optJSONObject(i) ?: continue
            if (!imdb.isNullOrBlank() && m.optString("imdb_code") != imdb) continue
            if (imdb.isNullOrBlank() && wantYear != null && abs(m.optInt("year") - wantYear) > 1) continue
            out += ytsMovie(m)
        }
        return out
    }

    private fun ytsMovie(m: JSONObject): List<Candidate> {
        val torrents = m.optJSONArray("torrents") ?: return emptyList()
        val out = mutableListOf<Candidate>()
        for (j in 0 until torrents.length()) {
            val t = torrents.optJSONObject(j) ?: continue
            val hash = t.optString("hash")
            if (hash.isBlank()) continue
            val quality = t.optString("quality")
            out += Candidate(
                name = "${m.optString("title_long", m.optString("title"))} $quality ${t.optString("type")}".trim(),
                input = magnetFor(hash),
                sizeBytes = t.optLong("size_bytes"),
                seeders = t.optInt("seeds"),
                height = heightOf(quality),
                source = "yts",
            )
        }
        return out
    }

    private fun nyaa(title: String, kind: String, season: String, episode: String, anime: Boolean): List<Candidate> {
        if (kind == "movie" && !anime) return emptyList()
        val cat = if (anime) "1_2" else "0_0"
        val url = "https://nyaa.si/?page=rss&q=${enc(title)}&f=0&c=$cat&s=seeders&o=desc"
        val body = httpGet(url) ?: return emptyList()
        val out = mutableListOf<Candidate>()
        for (item in Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(body)) {
            val xml = item.groupValues[1]
            val hash = tag(xml, "nyaa:infoHash")?.takeIf { it.length == 40 } ?: continue
            out += Candidate(
                name = unescapeXml(tag(xml, "title").orEmpty()),
                input = magnetFor(hash),
                sizeBytes = sizeBytesOf(tag(xml, "nyaa:size").orEmpty()),
                seeders = tag(xml, "nyaa:seeders")?.toIntOrNull() ?: 0,
                height = heightOf(tag(xml, "title").orEmpty()),
                source = "nyaa",
            )
        }
        return out
    }

    private fun tag(xml: String, name: String): String? =
        Regex("<${Regex.escape(name)}>(.*?)</${Regex.escape(name)}>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim()

    private fun unescapeXml(s: String): String = s
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#34;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")

    fun heightOf(name: String): Int {
        val l = name.lowercase()
        return when {
            "2160p" in l || "4k" in l -> 2160
            "1440p" in l -> 1440
            "1080p" in l -> 1080
            "720p" in l -> 720
            "480p" in l -> 480
            else -> 0
        }
    }

    fun sizeBytesOf(text: String): Long {
        val m = Regex("""([\d.]+)\s*(TiB|GiB|MiB|KiB|TB|GB|MB|KB)""").find(text) ?: return 0L
        val v = m.groupValues[1].toDoubleOrNull() ?: return 0L
        val mult = when (m.groupValues[2].uppercase()) {
            "TIB" -> 1L shl 40
            "GIB" -> 1L shl 30
            "MIB" -> 1L shl 20
            "KIB" -> 1L shl 10
            "TB" -> 1_000_000_000_000L
            "GB" -> 1_000_000_000L
            "MB" -> 1_000_000L
            else -> 1_000L
        }
        return (v * mult).toLong()
    }

    fun episodeMatches(name: String, season: Int, episode: Int): Boolean {
        if (episode !in 1..999) return false
        Regex("""(?i)\bS(\d{1,2})E(\d{1,4})\b""").find(name)?.let { m ->
            return m.groupValues[1].toIntOrNull() == season && m.groupValues[2].toIntOrNull() == episode
        }
        val dash = Regex("""-\s0*(\d{1,4})(?=[\s\[\(]|$)""").findAll(name)
        if (dash.any { it.groupValues[1].toIntOrNull() == episode }) return true
        val eTok = Regex("""(?i)\bE0*(\d{1,4})\b""").findAll(name)
        if (eTok.any { it.groupValues[1].toIntOrNull() == episode }) return true
        val epTok = Regex("""(?i)\bEP\s*0*(\d{1,4})\b""").findAll(name)
        return epTok.any { it.groupValues[1].toIntOrNull() == episode }
    }

    fun isSeasonPack(name: String, season: Int): Boolean {
        if (season <= 0) return false
        val l = name.lowercase()
        val ord = when (season) {
            1 -> "1st"
            2 -> "2nd"
            3 -> "3rd"
            else -> "${season}th"
        }
        return Regex("""s0*$season(?![\de\d])""").containsMatchIn(l) ||
            l.contains("season $season") ||
            l.contains("season 0$season") ||
            l.contains("$ord season")
    }

    fun rank(cands: List<Candidate>, season: String, episode: String, movie: Boolean): List<Candidate> {
        val s = season.toIntOrNull() ?: 0
        val e = episode.toIntOrNull() ?: 0
        return cands
            .filter { it.seeders >= 3 && it.sizeBytes in 300_000_000L..30_000_000_000L }
            .filter { movie || episodeMatches(it.name, s, e) || isSeasonPack(it.name, s) }
            .distinctBy { it.input }
            .sortedWith(
                compareByDescending<Candidate> { if (movie || episodeMatches(it.name, s, e)) 1 else 0 }
                    .thenByDescending { score(it) }
                    .thenBy { it.sizeBytes },
            )
    }

    private fun score(c: Candidate): Int {
        val h = when (c.height) {
            1080 -> 30
            720 -> 20
            2160, 1440 -> 10
            480 -> 0
            else -> -10
        }
        return h * 1000 + minOf(c.seeders, 500) / 10 * 10
    }
}
