package dev.phantomwatch.provider

import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Http
import dev.phantomwatch.data.initialQualityOrder
import dev.phantomwatch.data.qualityHeights
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
        val packSize: Boolean = false,
    )

    // https opentrackr cert is revoked, every announce there fails tls
    private val trackers = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.tiny-vps.com:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://tracker.dler.org:6969/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.qu.ax:6969/announce",
        "udp://tracker.internetwarriors.net:1337/announce",
        "http://tracker.opentrackr.org:1337/announce",
        "http://open.stealth.si:80/announce",
        "http://tracker.openbittorrent.com:80/announce",
        "http://tracker.gbitt.info:80/announce",
        "https://tracker.gbitt.info:443/announce",
        "https://tracker.tamersunion.org:443/announce",
        "https://tracker.renfei.net:443/announce",
    )

    // P2P-only direct config generated on the public Midnight instance, no account or credential
    private const val MF_BASE = "https://mediafusionfortheweebs.midnightignite.me/" +
        "D-H4BO0OTY4-acFKFYr_DUzfiIrCj62D2FsSq8lu5ZLxVgbOHql3dJsdoj5XfMEyBIxcPmQHGECLOCN3vbWM-jQFArmmAjFMt1zjhA3rTQ008j1KzfMgwgmW" +
        "TTbCGJEGOOVoTOaDsRSCxoWRXH9F06QCCts_xUnf7qzsIpeP9W6gIU1ehE485jY4VQ9P4oIhXTG2MO8s1l43XOcH3p1R3PBvmwqIGXoAKv4Dsm4klQNvgjZO" +
        "16WvDG-2DletAtNX1Y_0ABmiMX3BVkbzp_Wp5V-i2FWQdCSZsem6IPMr9dNqbBWLcf5D0FV4j9ESDR1TX5Zc9mLRQVRFUpayCMrGBIAnHvfEb4hcBMJJN4kG" +
        "kEevGMQ-er3XPBhQx0BpVWXsFEeCvt3dxa6xGTxHA1wcq2kEmJIgOsWYyqnK4VUstl2mK2XEuAE_J5By2IRoA7eBs1H6D3entGpOdGdJn4Qg8Jcy9U2JVPGu" +
        "RKUohIzwimP8BVrV8ejwMjmFop_6glIIpTIch_CxOknf_OtMh_aHnnrTua_vZfNz8KPsXOzzrKPAAxGwrSxwj4_WkF4SbwhQ9LPhXsKji3bhK8kcprBN0xJt" +
        "lH0dBQoIrhLM6ML0JVlrf_pdLmFqWoAk7N3-EfD5epHTfM87wW3DNazDDkBtB1f-qQ3-h-238mRBsoYoepl-G3ArODC02VLheKnhuH7n2872cvVXkFG0NT-P" +
        "dPJzZnCbuTJNsR9YzOJTdWgV-AXgY7D4HttJCcuEJgO6XT5tvtJXDd48Ss093zGINQEdGcv-BcFuUn_38wJx7bB3WzlI8fj2kOn-0XkpLstoutsFh0iJpO1P" +
        "wlkeRq7ublHXiBYayYJzxhSRhqzaELAgvShcX0klAsEp7fAfmhp6P_u4-5FubugFHr3Li_C7GEmuzs6P7VWGJ9pMu_bJk4k8orZwLgWTGfc9sww9jlLAJgCl" +
        "gMBlLFLMicog-qDYC1sISlFMCyl8yH4axAAphgozESTsIrw8XVa7bW6jHIkqVsKdYn6j7kdnOpHdxuBWnTPWJtTVq23tZHnNlDosEIRKK8Cnnkqg3BjGtkt5" +
        "DcPAgSW9trvIxP3l8bmBTLZcg2lxRJvV9e_L5ibC_dnTBJ5DvyYiVRI7SlUskMBeiNObc3YrUIfdFgCdKWc1N0vd91-H5wPOro9zoR2N0klgKfQ4Skcgk"

    data class Query(
        val title: String,
        val year: String?,
        val kind: String,
        val season: String,
        val episode: String,
        val imdb: String?,
        val anime: Boolean,
    )

    suspend fun search(
        q: Query,
        prefAudio: Int = 0,
        prefQuality: Int = 0,
        prefAudioLangs: List<String> = emptyList(),
    ): List<Candidate> = withContext(Dispatchers.IO) {
        // sources are independent http calls, serial order only adds latency
        val jobs = mutableListOf<suspend () -> List<Candidate>>()
        if (q.kind == "movie") jobs += { yts(q.title, q.year, q.imdb) }
        jobs += { nyaa(q.title, q.kind, q.season, q.episode, q.anime) }
        jobs += { torrentio(q) }
        jobs += { mediaFusion(q) }
        val out = coroutineScope {
            jobs.map { job ->
                async {
                    runCatching { job() }
                        .onFailure { AppLog.d("torrent source failed $it") }
                        .getOrDefault(emptyList())
                }
            }.awaitAll()
        }.flatten()
        rank(out, q.season, q.episode, q.kind == "movie", q.title, prefAudio, prefQuality, prefAudioLangs)
    }

    private fun httpGet(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", Providers.UA).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            return r.body?.string()
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun magnetFor(infoHashHex: String, trackerList: List<String> = trackers): String {
        val sb = StringBuilder("magnet:?xt=urn:btih:").append(infoHashHex.trim().lowercase())
        for (t in trackerList) sb.append("&tr=").append(enc(t))
        return sb.toString()
    }

    private fun torrentio(q: Query): List<Candidate> {
        val imdb = q.imdb?.takeIf { it.startsWith("tt") } ?: return emptyList()
        val series = q.kind != "movie"
        val type = if (series) "series" else "movie"
        val id = if (series) {
            "$imdb:${q.season.toIntOrNull() ?: 1}:${q.episode.toIntOrNull() ?: 1}"
        } else {
            imdb
        }
        val body = httpGet("https://torrentio.strem.fun/stream/$type/$id.json") ?: return emptyList()
        return parseTorrentio(body)
    }

    internal fun parseTorrentio(body: String): List<Candidate> {
        val streams = JSONObject(body).optJSONArray("streams") ?: return emptyList()
        val out = mutableListOf<Candidate>()
        for (i in 0 until streams.length()) {
            val s = streams.optJSONObject(i) ?: continue
            val hash = s.optString("infoHash")
            if (hash.length != 40) continue
            val title = s.optString("title")
            val head = title.lineSequence().takeWhile { "👤" !in it }.joinToString(" ").trim()
            val file = s.optJSONObject("behaviorHints")?.optString("filename").orEmpty()
            // pack names keep season marker alone, episode names borrow filename
            // because first line often skips SxxEyy
            val base = if (seasonMarker(head) == null) {
                listOf(head, file).filter { it.isNotBlank() }.joinToString(" ")
            } else {
                head
            }
            val name = base.ifBlank { s.optString("name") }
            val height = heightOf(name).takeIf { it > 0 } ?: heightOf(s.optString("name"))
            out += Candidate(
                name = name,
                input = magnetFor(hash),
                sizeBytes = Regex("""💾\s*([\d.]+\s*[KMGT]i?B)""").find(title)?.groupValues?.get(1)
                    ?.let(::sizeBytesOf) ?: 0L,
                seeders = Regex("""👤\s*(\d+)""").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                height = height,
                source = "torrentio",
            )
        }
        return out
    }

    private fun mediaFusion(q: Query): List<Candidate> {
        val imdb = q.imdb?.takeIf { it.startsWith("tt") } ?: return emptyList()
        val series = q.kind != "movie"
        val type = if (series) "series" else "movie"
        val id = if (series) {
            "$imdb:${q.season.toIntOrNull() ?: 1}:${q.episode.toIntOrNull() ?: 1}"
        } else {
            imdb
        }
        val body = httpGet("$MF_BASE/stream/$type/$id.json") ?: return emptyList()
        // mf already matched the imdb id, some episode filenames omit the show name
        return parseMediaFusion(body).map {
            if (titleMatches(q.title, it.name)) it else it.copy(name = "${q.title} ${it.name}")
        }
    }

    internal fun parseMediaFusion(body: String): List<Candidate> {
        val streams = JSONObject(body).optJSONArray("streams") ?: return emptyList()
        val out = mutableListOf<Candidate>()
        for (i in 0 until streams.length()) {
            val s = streams.optJSONObject(i) ?: continue
            val hash = s.optString("infoHash")
            if (hash.length != 40) continue
            val desc = s.optString("description")
            val streamName = s.optString("name")
            val file = s.optJSONObject("behaviorHints")?.optString("filename").orEmpty()
            val name = file.ifBlank { streamName }
            // episode filename omits resolution, mf puts it in the display name line
            val height = heightOf(name).takeIf { it > 0 } ?: heightOf(streamName).takeIf { it > 0 } ?: heightOf(desc)
            val mfTrackers = s.optJSONArray("sources")?.let { a ->
                buildList {
                    for (j in 0 until a.length()) {
                        val v = a.optString(j)
                        if (v.startsWith("tracker:")) add(v.removePrefix("tracker:"))
                    }
                }
            }.orEmpty()
            out += Candidate(
                name = name,
                input = magnetFor(hash, mfTrackers.ifEmpty { trackers }),
                sizeBytes = Regex("""📦\s*([\d.]+\s*[KMGT]i?B)""").find(desc)?.groupValues?.get(1)
                    ?.let(::sizeBytesOf) ?: 0L,
                seeders = Regex("""👤\s*(\d+)""").find(desc)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                height = height,
                source = "mediafusion",
                packSize = s.optInt("fileIdx", 0) > 0,
            )
        }
        return out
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

    // title only first page is all popular early episodes, late episodes need their own terms
    internal fun nyaaQueries(title: String, season: String, episode: String): List<String> {
        val s = season.toIntOrNull() ?: 0
        val e = episode.toIntOrNull() ?: 0
        val out = mutableListOf(title)
        if (e > 0) out += "$title $e"
        if (s > 0 && e > 0) out += "$title ${"S%02dE%02d".format(s, e)}"
        // packs save late episodes whose single releases are all dead
        if (e > 0) out += "$title batch"
        return out.distinct()
    }

    private fun nyaa(title: String, kind: String, season: String, episode: String, anime: Boolean): List<Candidate> {
        if (kind == "movie" && !anime) return emptyList()
        val cat = if (anime) "1_2" else "0_0"
        val out = mutableListOf<Candidate>()
        for (term in nyaaQueries(title, season, episode)) {
            val url = "https://nyaa.si/?page=rss&q=${enc(term)}&f=0&c=$cat&s=seeders&o=desc"
            val body = httpGet(url) ?: continue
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
        // bare numbering only counts for season 1 or where season marker
        // agrees, S2 `- 05` never satisfies S1 request
        val marker = seasonMarker(name)
        val allowed = if (marker != null) marker == season else season == 1
        if (!allowed) return false
        val dash = Regex("""-\s0*(\d{1,4})(?=[\s\[\(.]|$)""").findAll(name)
        if (dash.any { it.groupValues[1].toIntOrNull() == episode }) return true
        val eTok = Regex("""(?i)\bE0*(\d{1,4})\b""").findAll(name)
        if (eTok.any { it.groupValues[1].toIntOrNull() == episode }) return true
        val epTok = Regex("""(?i)\b(?:episode|ep)\.?\s*0*(\d{1,4})\b""").findAll(name)
        if (epTok.any { it.groupValues[1].toIntOrNull() == episode }) return true
        // plain number form, `Show 069`; resolution and hash tokens excluded by lookarounds
        val bare = Regex("""(?<![0-9A-Za-z])0*(\d{1,4})(?![0-9A-Za-z])""").findAll(name)
        if (bare.any { it.groupValues[1].toIntOrNull() == episode }) return true
        val seasonBare = Regex("""(?i)\b(?:season\s*:?\s*\d{1,2}|s0*\d{1,2})[\s._-]+0*(\d{1,4})\b""").findAll(name)
        return seasonBare.any { it.groupValues[1].toIntOrNull() == episode }
    }

    internal fun seasonMarker(name: String): Int? {
        Regex("""(?i)\bseason\s*:?\s*(\d{1,2})\b""").find(name)?.let { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
        }
        val ord = mapOf(
            "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5,
            "sixth" to 6, "seventh" to 7, "eighth" to 8, "ninth" to 9, "tenth" to 10,
            "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
            "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        )
        Regex("""(?i)\b(first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\s+season\b""")
            .find(name)?.let { m -> ord[m.groupValues[1].lowercase()]?.let { return it } }
        Regex("""(?i)\bseason\s+(one|two|three|four|five|six|seven|eight|nine|ten)\b""")
            .find(name)?.let { m -> ord[m.groupValues[1].lowercase()]?.let { return it } }
        Regex("""(?i)\b(\d{1,2})(?:st|nd|rd|th)\s+season\b""").find(name)?.let { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
        }
        // pack style S02 with no episode attached
        Regex("""(?i)(?<![a-z0-9])s0*(\d{1,2})(?![e\d])""").find(name)?.let { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
        }
        return null
    }

    private fun hasEpisodeRange(name: String, season: Int): Boolean {
        if (hasSeasonedRange(name, season)) return true
        // E and bare ranges without season only count where the marker allows, same as bare numbering
        val marker = seasonMarker(name)
        val allowed = if (marker != null) marker == season else season == 1
        if (!allowed) return false
        return hasERange(name) || hasBareRange(name)
    }

    private fun hasSeasonedRange(name: String, season: Int): Boolean {
        val range = Regex("""(?i)s0*(\d{1,2})e(\d{1,4})\s*-\s*e?(\d{1,4})\b""").find(name) ?: return false
        return range.groupValues[1].toIntOrNull() == season &&
            (range.groupValues[3].toIntOrNull() ?: 0) > (range.groupValues[2].toIntOrNull() ?: 0)
    }

    private fun hasERange(name: String): Boolean =
        Regex("""(?i)\be(\d{1,4})\s*-\s*e(\d{1,4})\b""").find(name)?.let { m ->
            (m.groupValues[2].toIntOrNull() ?: 0) > (m.groupValues[1].toIntOrNull() ?: 0)
        } == true

    private fun hasBareRange(name: String): Boolean {
        // bare pack range, e.g. `001-131`, `Season 2 - 05` is one episode, not range
        for (m in Regex("""(?<![0-9])0*(\d{1,3})\s*-\s*0*(\d{1,3})(?![0-9])""").findAll(name)) {
            val before = name.substring(0, m.range.first).trimEnd().lowercase()
            if (before.endsWith("season") || before.endsWith(" s")) continue
            val a = m.groupValues[1].toIntOrNull() ?: 0
            val b = m.groupValues[2].toIntOrNull() ?: 0
            if (a in 1..999 && b in 1..999 && b > a) return true
        }
        return false
    }

    private fun claimsEpisode(name: String): Boolean {
        if (Regex("""(?i)\bS\d{1,2}E\d{1,4}\b""").containsMatchIn(name)) return true
        if (Regex("""(?i)\b(?:episode|ep|e)\.?\s*0*\d{1,4}\b""").containsMatchIn(name)) return true
        if (Regex("""-\s*0*(\d{1,4})(?=[\s\[\(.]|$)""").containsMatchIn(name)) return true
        val m = Regex("""(?i)\b(?:season\s*:?\s*\d{1,2}|s0*\d{1,2})[\s._-]+0*(\d{1,4})\b""").find(name)
            ?: return false
        val n = m.groupValues[1].toIntOrNull() ?: return false
        return n in 1..999 && n !in 1900..2099
    }

    fun isSeasonPack(name: String, season: Int): Boolean {
        if (season <= 0) return false
        val l = name.lowercase()
        if (hasEpisodeRange(name, season)) return true
        val marker = seasonMarker(name)
        if (Regex("""\bbatch\b""").containsMatchIn(l) && (marker == null || marker == season)) {
            return true
        }
        if (marker != season) return false
        if (Regex("""(?i)\b(?:complete|pack|collection)\b""").containsMatchIn(l)) return true
        // bare season marker is pack only while name claims no episode:
        // `Show Season 2 - 05` is one episode, not pack for all of season 2
        return !claimsEpisode(name)
    }

    // apostrophes dropped, not treated as split: "Grey's" must match "Greys"
    internal fun normalizeTokens(s: String): List<String> =
        s.lowercase().replace("'", "").replace("\u2019", "")
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length > 1 && it != "the" && it != "an" }

    // search results sorted by seeders, popular unrelated show can
    // outrank request, require most of requested title to be present
    internal fun titleMatches(requested: String, candidateName: String): Boolean {
        val want = normalizeTokens(requested)
        if (want.isEmpty()) return true
        val have = normalizeTokens(candidateName).toSet()
        val hit = want.count { it in have }
        return hit * 5 >= want.size * 3
    }

    private val enSubsRx = Regex(
        """(?i)\b(?:eng(?:lish)?[ ._-]?(?:subs?|subtitles?)|subbed|multi[ ._-]?subs?|esubs?)\b""",
    )

    private val enAudioRx = Regex("""(?i)\b(?:en|eng(?:lish)?|dual[ ._-]?audio|multi[ ._-]?audio)\b""")

    private val foreignRx = Regex(
        """(?i)\b(?:hindi|tamil|telugu|malayalam|kannada|bengali|punjabi|marathi|gujarati|urdu|""" +
            """vff|vfq|vf|vostfr|truefrench|french|francais|ita|italian|rus|russian|spanish|espanol|latino|""" +
            """castellano|german|deutsch|portuguese|dublado|dutch|polish|turkish|arabic|""" +
            """swedish|danish|norwegian|finnish|chinese|korean|japanese|jpn)\b""",
    )

    // subtitles matches auto, sub tiers already lead; dub lifts audio-only above subs-only
    private fun langMatch(name: String, prefAudioLangs: List<String>): Int {
        if (prefAudioLangs.isEmpty()) return 0
        val words = name.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.toSet()
        for (i in prefAudioLangs.indices) {
            if (prefAudioLangs[i].lowercase() in words) return prefAudioLangs.size - i
        }
        return 0
    }

    internal fun langTier(name: String, source: String = "", prefAudio: Int = 0): Int {
        val subs = enSubsRx.containsMatchIn(name)
        // yts releases are english audio even when name never says so
        val audio = source == "yts" || enAudioRx.containsMatchIn(name.replace(enSubsRx, " "))
        return when {
            subs && audio -> 5
            prefAudio == 2 && audio -> 4
            prefAudio == 2 && subs -> 3
            subs -> 4
            audio -> 3
            foreignRx.containsMatchIn(name) -> 1
            else -> 2
        }
    }

    private val moviePackRx = Regex(
        """(?i)\b(?:collection|trilogy|quadrilogy|movie[ ._-]?set|movies?[ ._-]?pack|phase[ ._-]?\d+|franchise|anthology)\b""",
    )

    internal fun moviePack(name: String): Boolean = moviePackRx.containsMatchIn(name)

    // broadly playable first: h264 8 bit, then unknown, then hevc/av1, 10 bit last
    internal fun codecRank(name: String): Int {
        val l = name.lowercase()
        return when {
            "10bit" in l || "10-bit" in l || "hi10" in l -> 0
            "x264" in l || "h264" in l || "h.264" in l || "avc" in l -> 3
            "x265" in l || "h265" in l || "h.265" in l || "hevc" in l -> 1
            "av1" in l -> 1
            else -> 2
        }
    }

    // living exact and living pack outrank dead exacts, under 10 seeders is a dying swarm
    private fun rankTier(c: Candidate, s: Int, e: Int, movie: Boolean, title: String): Int = when {
        movie -> 1
        episodeMatches(c.name, s, e) && c.seeders >= 10 -> 2
        isSeasonPack(c.name, s) && c.seeders >= 5 && packTitleClean(c.name, title) -> 1
        else -> 0
    }

    private val packGenericTokens = setOf(
        "batch", "complete", "series", "season", "seasons", "movie", "movies", "collection", "pack",
        "dual", "audio", "eng", "english", "subs", "subbed", "multi", "bd", "web", "rip", "dl",
        "hevc", "avc", "h264", "h265", "x264", "x265", "aac", "hdr", "sdr", "10bit", "8bit",
        "pseudo", "ep", "episode", "episodes", "ova", "special", "specials",
    )

    // wrong-show batches pass the loose title match, keep them out of the pack tier
    private fun packTitleClean(name: String, title: String): Boolean {
        val wanted = normalizeTokens(title).toSet()
        if (wanted.isEmpty()) return false
        val trimmed = name.trimStart()
        val body = if (trimmed.startsWith("[")) trimmed.substringAfter("]", trimmed) else trimmed
        return normalizeTokens(body).all {
            it in wanted || it in packGenericTokens || it.all(Char::isDigit) ||
                (it.endsWith("p") && it.dropLast(1).all(Char::isDigit))
        }
    }

    @Suppress("LongParameterList")
    fun rank(
        cands: List<Candidate>,
        season: String,
        episode: String,
        movie: Boolean,
        title: String = "",
        prefAudio: Int = 0,
        prefQuality: Int = 0,
        prefAudioLangs: List<String> = emptyList(),
    ): List<Candidate> {
        val s = season.toIntOrNull() ?: 0
        val e = episode.toIntOrNull() ?: 0
        return cands
            // pack totals are not downloaded size: only picked episode streams
            .filter { c ->
                c.seeders >= 3 && c.sizeBytes >= 50_000_000L &&
                    (c.sizeBytes <= 30_000_000_000L || c.packSize || (!movie && isSeasonPack(c.name, s)))
            }
            .filter { title.isBlank() || titleMatches(title, it.name) }
            .filter { movie || episodeMatches(it.name, s, e) || isSeasonPack(it.name, s) }
            .distinctBy { it.input }
            .sortedWith(
                compareByDescending<Candidate> { rankTier(it, s, e, movie, title) }
                    .thenBy { if (movie && moviePack(it.name)) 1 else 0 }
                    .thenByDescending { langMatch(it.name, prefAudioLangs) }
                    .thenByDescending { langTier(it.name, it.source, prefAudio) }
                    .thenByDescending { score(it, prefQuality) }
                    .thenBy { it.sizeBytes },
            )
    }

    // camera rips outrank real releases on height alone without this
    private val junkRx = Regex("""(?i)\b(?:camrip|telecine|telesync|hdts|hdtc|cam)\b""")

    private fun snapHeight(h: Int): Int {
        if (h < 720) return 0
        var best = 720
        for (r in intArrayOf(720, 1080, 1440, 2160)) {
            if (kotlin.math.abs(r - h) < kotlin.math.abs(best - h)) best = r
        }
        return best
    }

    private fun heightScore(h: Int, prefQuality: Int): Int {
        val heights = qualityHeights(initialQualityOrder(prefQuality))
        val snapped = snapHeight(h)
        val hit = if (snapped > 0) heights.indexOf(snapped) else -1
        val auto = heights.indexOf(0)
        val pos = when {
            hit >= 0 -> hit
            h <= 0 && auto >= 0 -> auto
            else -> heights.size
        }
        return (heights.size - pos) * 6
    }

    private fun score(c: Candidate, prefQuality: Int = 0): Int {
        val h = heightScore(c.height, prefQuality)
        val junk = if (junkRx.containsMatchIn(c.name)) 15000 else 0
        return h * 1000 + codecRank(c.name) * 250 + minOf(c.seeders, 500) / 10 * 10 - junk
    }
}
