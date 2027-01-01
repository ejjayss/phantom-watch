package dev.phantomwatch.provider

import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Http
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.core.Telemetry
import dev.phantomwatch.data.Dub
import dev.phantomwatch.data.Stream
import dev.phantomwatch.data.Sub
import dev.phantomwatch.data.Title
import dev.phantomwatch.data.Tmdb
import dev.phantomwatch.data.TmdbHost
import dev.phantomwatch.data.withDub
import dev.phantomwatch.provider.DeadHosts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class VideoFormat(
    val url: String,
    val isHls: Boolean,
    val label: String,
    val height: Int,
    val english: Boolean = true,
    val referer: String = "",
    val enSubs: Boolean = false,
    val enAudio: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val intro: LongRange? = null,
    val dub: String? = null,
    val subs: List<Sub> = emptyList(),
    val outro: LongRange? = null,
    val recap: LongRange? = null,
)

object Providers {
    data class LateLeg(
        val tmdbId: String, val kind: String, val season: String, val episode: String,
        val formats: List<VideoFormat>, val subs: List<Sub>,
    )

    val lateLegs = MutableSharedFlow<LateLeg>(extraBufferCapacity = 16)

    @Volatile
    internal var bridgeOverride: ProviderBridge? = null

    internal val bridge: ProviderBridge get() = bridgeOverride ?: JsProviders

    internal val UA get() = RemoteConfig.valueOr("ua", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126 Safari/537.36")

    private data class LegResult(
        val name: String,
        val formats: List<VideoFormat>,
        val subs: List<Sub>,
        val skipped: Boolean,
        val ms: Long,
        val kind: String = "ok",
    )

    private fun jsArg(
        tmdbId: String, kind: String, season: String, episode: String, title: String, imdb: String?,
    ): JSONObject = JSONObject().apply {
        put("tmdbId", tmdbId)
        put("kind", kind)
        put("season", season)
        put("episode", episode)
        put("title", title)
        if (imdb != null) put("imdb", imdb)
    }

    private fun jsArgs(
        leg: String,
        tmdbId: String,
        kind: String,
        season: String,
        episode: String,
        title: String,
        imdb: String?,
    ): JSONObject = jsArg(tmdbId, kind, season, episode, title, imdb).apply {
        put("cfg", RemoteConfig.providerJson(leg))
        put("tmdbKey", RemoteConfig.tmdbKey())
        put("tmdbBase", TmdbHost.base)
    }

    // a non English dub is not the cut the user wants, it would cut the slower legs early
    internal fun isTopTier(f: VideoFormat): Boolean =
        f.height >= 1080 && (f.enSubs || f.enAudio || f.dub?.contains("english", true) == true) &&
            !f.label.endsWith("-auto")

    private fun legBudget(name: String): Long = when (name) {
        "paradise" -> 28L
        "hianime" -> 27L
        // first call reads crypto chunk before it can resolve anything
        "allanime" -> 30L
        "pinoy" -> 22L
        "videasy", "net79" -> 25L
        else -> 12L
    }

    private suspend fun collectLegs(names: List<String>, ch: Channel<LegResult>): List<LegResult> {
        val completed = mutableListOf<LegResult>()
        var hasTopTier = false
        var topTierAt = 0L
        for (i in names.indices) {
            // anime legs carry subs and dubs and both land late, neither is
            // cut off by earlier top tier
            val animePending = names.any { (it == "hianime" || it == "allanime") && completed.none { c -> c.name == it } }
            val timeoutMs = if (hasTopTier) {
                if (animePending) {
                    // hianime dub scrape lands late, give it longer budget
                    val remaining = (topTierAt + 6_500L) - System.currentTimeMillis()
                    remaining.coerceAtLeast(0L)
                } else {
                    val elapsed = System.currentTimeMillis() - topTierAt
                    (800L - elapsed).coerceAtLeast(0L)
                }
            } else {
                40_000L
            }
            val leg = withTimeoutOrNull(timeoutMs) { ch.receive() } ?: break
            completed.add(leg)
            if (!hasTopTier && leg.formats.any { isTopTier(it) }) {
                hasTopTier = true
                topTierAt = System.currentTimeMillis()
            }
        }
        val completedNames = completed.map { it.name }.toSet()
        return completed + names.filter { it !in completedNames }.map {
            LegResult(it, emptyList(), emptyList(), true, 0, kind = "dead")
        }
    }

    suspend fun directAll(tmdbId: String, kind: String, season: String, episode: String, title: String): Triple<List<VideoFormat>, List<Sub>, String?> =
        withContext(Dispatchers.IO) {
            if (TorrentEngine.providersOff()) return@withContext Triple(emptyList(), emptyList(), null)
            AppLog.d("direct $kind/$tmdbId s=$season e=$episode \"$title\"")
            withTimeoutOrNull(40000) {
                val t0 = System.currentTimeMillis()
                val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
                val imdb = scope.async { Tmdb.imdbOf(tmdbId, kind, RemoteConfig.tmdbKey()) }
                val order = listOf("hianime", "allanime", "paradise", "rock", "vix", "zee", "vap", "vidlink")
                val imdbLegs = setOf("vap", "vidora")
                val names = order + RemoteConfig.providerNames().filter { it !in order }
                val ch = Channel<LegResult>(Channel.UNLIMITED)
                val jobs = names.map { name ->
                    scope.launch {
                        runLeg(LegJob(name, tmdbId, kind, season, episode, title, imdb, imdbLegs, order.first(), ch))
                    }
                }
                val results = collectLegs(names, ch)
                collectLateLegs(scope, ch, jobs) { leg ->
                    val live = leg.formats.filter { it.url !in DeadReleases.urls }
                    if (live.isNotEmpty() || leg.subs.isNotEmpty()) {
                        AppLog.d("direct late ${leg.name} formats=${live.size}")
                        lateLegs.tryEmit(LateLeg(tmdbId, kind, season, episode, live, leg.subs))
                    }
                }
                AppLog.d(
                    "direct legs " + results.joinToString(" ") { "${it.name}=${it.formats.size}/${it.kind}" } +
                        " @${System.currentTimeMillis() - t0}ms",
                )
                val byName = results.associateBy { it.name }
                val all = names.flatMap { byName[it]?.formats.orEmpty() }
                val subs = names.flatMap { byName[it]?.subs.orEmpty() }
                // bans outlive 403/429, one 1 byte probe readmits host that recovered
                val blocked = all.filter { DeadHosts.blocked(it.url) }
                    .distinctBy { DeadHosts.hostOf(it.url) }
                forgiveBlocked(blocked)
                val live = all.filter { it.url !in DeadReleases.urls }.distinctBy { it.url }
                val ordered = rankLast(bridge.sortOrder(live) ?: FormatOrder.sort(live)) {
                    DeadHosts.blocked(it)
                }
                Triple(ordered, subs.distinctBy { it.url }, imdb.await())
                    .also { report(tmdbId, kind, season, episode, System.currentTimeMillis() - t0, live.size, ordered.firstOrNull(), results) }
            } ?: Triple(emptyList(), emptyList(), null)
        }

    private data class LegJob(
        val name: String,
        val tmdbId: String,
        val kind: String,
        val season: String,
        val episode: String,
        val title: String,
        val imdb: Deferred<String?>,
        val imdbLegs: Set<String>,
        val head: String,
        val ch: Channel<LegResult>,
    )

    private suspend fun runLeg(job: LegJob) {
        val tLeg = System.currentTimeMillis()
        if (!RemoteConfig.isEnabled(job.name)) {
            job.ch.send(LegResult(job.name, emptyList(), emptyList(), true, 0, kind = "skipped"))
            return
        }
        val imdbArg = if (job.name in job.imdbLegs) job.imdb.await() else null
        val args = jsArgs(job.name, job.tmdbId, job.kind, job.season, job.episode, job.title, imdbArg)
        val js = bridge.resolve(job.name, args, legBudget(job.name))
        if (js == null) AppLog.d("leg ${job.name} no js result")
        // dead bridge is not provider outage, kind keeps it out of leg stats
        val formats = formatsOf(js)
        val legK = legKind(js, formats)
        // head of order carries 1080p subs dubs, its hosts survive hang
        if (job.name == job.head) formats.forEach { DeadHosts.keepHost(it.url) }
        job.ch.send(
            LegResult(
                job.name,
                formats,
                subsOf(js),
                legK == "dead" || legK == "skipped",
                System.currentTimeMillis() - tLeg,
                kind = legK,
            ),
        )
    }

    private fun collectLateLegs(
        scope: CoroutineScope,
        ch: Channel<LegResult>,
        jobs: List<Job>,
        onLate: (LegResult) -> Unit,
    ) {
        scope.launch {
            val deadline = System.currentTimeMillis() + 10_000L
            while (isActive && System.currentTimeMillis() < deadline) {
                val leg = withTimeoutOrNull(deadline - System.currentTimeMillis()) { ch.receive() } ?: break
                onLate(leg)
            }
            jobs.forEach { it.cancel() }
        }
    }

    private suspend fun forgiveBlocked(blocked: List<VideoFormat>) {
        if (blocked.isEmpty()) return
        AppLog.d("direct dead hosts " + blocked.joinToString(" ") { DeadHosts.hostOf(it.url) })
        withTimeoutOrNull(6000) {
            coroutineScope {
                blocked.map { f -> async { if (alive(f.url, f.headers, f.referer)) DeadHosts.forgive(f.url) } }
                    .awaitAll()
            }
        }
    }

    internal fun alive(url: String, headers: Map<String, String>, referer: String): Boolean {
        return try {
            val b = Request.Builder().url(url).header("User-Agent", UA)
            if (headers.isNotEmpty()) {
                headers.forEach { (k, v) -> b.header(k, v) }
            } else if (referer.isNotEmpty()) {
                b.header("Referer", referer)
            }
            // host that hangs manifest still answers 1 byte range, read real prefix
            // readmit probe must not bring back stream that never delivers
            val call = Http.client.newCall(b.header("Range", "bytes=0-4095").build())
            call.timeout().deadline(6, java.util.concurrent.TimeUnit.SECONDS)
            call.execute().use { r ->
                if (r.code !in 200..299) return@use false
                val body = r.body ?: return@use false
                body.source().read(okio.Buffer(), 4096) > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun legKind(js: JSONObject?, formats: List<VideoFormat>): String = when {
        js == null -> "dead"
        js.optBoolean("skipped") -> "skipped"
        formats.isEmpty() -> "empty"
        else -> "ok"
    }

    private fun report(
        tmdbId: String,
        kind: String,
        season: String,
        episode: String,
        ms: Long,
        formats: Int,
        best: VideoFormat?,
        results: List<LegResult>,
    ) {
        val legs = JSONObject()
        results.forEach { r ->
            if (!r.skipped) {
                legs.put(
                    r.name,
                    JSONArray().put(r.formats.size).put(r.ms)
                        .put(r.formats.maxOfOrNull { it.height } ?: 0)
                        .put(if (r.formats.any { it.enSubs }) 1 else 0),
                )
            }
        }
        Telemetry.send(
            JSONObject()
                .put("ev", "resolve")
                .put("cfg", RemoteConfig.version())
                .put("kind", kind)
                .put("id", tmdbId)
                .put("s", season)
                .put("e", episode)
                .put("ms", ms)
                .put("f", formats)
                .put("pick", best?.label.orEmpty())
                .put("h", best?.height ?: 0)
                .put("ens", best?.enSubs == true)
                .put("ena", best?.enAudio == true)
                .put("hls", best?.isHls == true)
                .put("legs", legs),
        )
    }

    internal fun formatsOf(j: JSONObject?): List<VideoFormat> {
        val a = j?.optJSONArray("formats") ?: return emptyList()
        return buildList {
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val url = o.optString("url")
                if (url.isEmpty()) continue
                val headers = o.optJSONObject("headers")?.let { h ->
                    buildMap { h.keys().forEach { k -> put(k, h.optString(k)) } }
                }.orEmpty()
                add(
                    VideoFormat(
                        url,
                        o.optBoolean("isHls"),
                        o.optString("label"),
                        o.optInt("height"),
                        o.optBoolean("english", true),
                        o.optString("referer"),
                        o.optBoolean("enSubs"),
                        o.optBoolean("enAudio"),
                        headers,
                        o.optJSONObject("intro")?.let {
                            LongRange(it.optLong("start") * 1000, it.optLong("end") * 1000)
                        },
                        o.optString("dub").ifEmpty { null },
                        subsOf(o),
                        o.optJSONObject("outro")?.let {
                            LongRange(it.optLong("start") * 1000, it.optLong("end") * 1000)
                        },
                    ),
                )
            }
        }
    }

    internal fun subsOf(j: JSONObject?): List<Sub> {
        val a = j?.optJSONArray("subs") ?: return emptyList()
        return buildList {
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val url = o.optString("url")
                if (url.isEmpty()) continue
                add(Sub(o.optString("label").ifEmpty { "Unknown" }, url, o.optString("src")))
            }
        }
    }

    // dub keeps captions its cut declares, filtering shared files hid real subs
    fun savedDub(dubs: List<Dub>, saved: String?): Dub? {
        if (saved == null) return null
        val pick = dubs.firstOrNull { !it.base && it.label == saved }
            ?: dubs.firstOrNull { !it.base && it.label.substringBefore(" · ") == saved.substringBefore(" · ") }
        // banned host costs one stall and watchdog walks off it, dropping saved
        // pick looks like preference was forgotten
        return pick
    }

    fun restore(s: Stream, saved: String?): Stream {
        val d = savedDub(s.dubs, saved) ?: return s
        AppLog.d("dub restored ${d.label}")
        return s.withDub(d)
    }

    fun dubBase(s: Stream): Stream? {
        if (s.dub == null) return null
        val b = s.dubs.firstOrNull { it.base } ?: return null
        return s.withDub(b)
    }

    fun langName(code: String?): String? {
        if (code.isNullOrBlank()) return null
        return java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { null }
    }

    // base row language comes from the actual audio track, tmdb original language lies on dubs
    fun relabelBase(dubs: List<Dub>, name: String): List<Dub> =
        dubs.map { d ->
            if (!d.base) d
            else {
                val leg = d.label.substringAfter(" · ", "")
                d.copy(label = if (leg.isEmpty()) name else "$name · $leg")
            }
        }

    fun dubsOf(formats: List<VideoFormat>, base: VideoFormat, baseSubs: List<Sub>, baseName: String = "Sub"): List<Dub> {
        val dubs = formats.mapNotNull { f -> f.dub?.let { "$it · ${providerName(f)}" to f } }
            .sortedByDescending { if (it.second.label.endsWith("-auto")) 1 else 0 }
            // one row per language: menu shows only language,
            // per provider copies would render as identical duplicates
            .distinctBy { it.second.dub }
            .map { (label, f) -> Dub(label, f.url, f.isHls, f.referer, f.headers, f.subs, f.enSubs) }
        if (dubs.isEmpty()) return emptyList()
        // dub only cut already listed, base entry is same url another name
        if (base.dub != null) return dubs
        val back = Dub("$baseName · ${providerName(base)}", base.url, base.isHls, base.referer, base.headers, baseSubs, base.enSubs, base = true)
        return listOf(back) + dubs.filterNot { it.label.substringBefore(" ·") == baseName }
    }

    // sub belongs to leg that served it, file from another leg is timed to another cut
    fun subsFor(f: VideoFormat, subs: List<Sub>): List<Sub> {
        if (f.label.startsWith("rock-")) return emptyList()
        return subs.filter { it.src.isEmpty() || f.label.startsWith(it.src) }
    }

    private val providerNames = listOf(
        "love-" to "VidLove",
        "rock-" to "VidRock",
        "vix-" to "VixSrc",
        "zee-" to "VidZee",
        "paradise-" to "AnimeParadise",
        "vap-" to "VAPlayer",
        "vidlink-" to "VidLink",
        "hianime-" to "HiAnime",
        "allanime-" to "AllAnime",
        "pinoy-" to "Pinoy",
        "light-" to "Light",
        "vidora-" to "Vidora",
        "net79-" to "Net79",
        "videasy-" to "Videasy",
        "moviebox-" to "MovieBox",
        "oracle-" to "Oracle",
    )

    fun providerName(f: VideoFormat): String {
        if (f.label == "torrent") return "Torrent"
        if (f.label.startsWith("torrent-")) {
            return if (f.height > 0) "Torrent ${f.height}p" else "Torrent"
        }
        return providerNames.firstOrNull { f.label.startsWith(it.first) }?.second ?: f.label
    }

    // wrong ban costs rank not access, banned host sinks, title still plays
    internal fun rankLast(formats: List<VideoFormat>, blocked: (String) -> Boolean): List<VideoFormat> {
        val (ok, banned) = formats.partition { !blocked(it.url) }
        return ok + banned
    }

    // hung fixed rung is usually variant url, not master: auto reparses
    // master and finds working rung
    private fun autoFor(formats: List<VideoFormat>, failed: VideoFormat, blocked: (String) -> Boolean): VideoFormat? {
        val autos = formats.filter {
            it.label.endsWith("-auto") && it.height >= failed.height &&
                it.dub == failed.dub && providerName(it) == providerName(failed) && !blocked(it.url)
        }
        return autos.firstOrNull { it.enSubs == failed.enSubs } ?: autos.firstOrNull()
    }

    // best format last resolve holds, dead edge costs one switch
    internal fun nextFormat(
        formats: List<VideoFormat>,
        failedUrl: String,
        dead: Set<String>,
        hang: Boolean = false,
        blocked: (String) -> Boolean,
    ): VideoFormat? {
        val rest = formats.filter { it.url != failedUrl && it.url !in dead }
        val failed = if (hang) formats.firstOrNull { it.url == failedUrl } else null
        if (failed != null) {
            autoFor(rest, failed, blocked)?.let { return it }
            // failed auto has no sibling auto, rungs from own cut come before
            // crossing to another audio
            rest.firstOrNull { it.dub == failed.dub && !it.label.endsWith("-auto") && !blocked(it.url) }
                ?.let { return it }
        }
        val open = rest.filterNot { blocked(it.url) }.ifEmpty { rest }
        val first = open.firstOrNull() ?: return null
        // auto rung advertises height it may not serve, prefer real rung when subs stay
        if (!first.label.endsWith("-auto")) return first
        val real = open.filter { !it.label.endsWith("-auto") && it.enSubs == first.enSubs }
        return real.firstOrNull { it.height >= 720 } ?: real.firstOrNull() ?: first
    }

    internal enum class Fallback { Cached, Fresh, Hang }

    internal suspend fun nextStream(
        media: Title,
        season: String,
        episode: String,
        failedUrl: String,
        mode: Fallback = Fallback.Cached,
    ): Stream? {
        // later failure may mean signed urls expired, that one gets fresh resolve
        val b = withTimeoutOrNull(20_000) { Resolve.streams(media, season, episode, mode == Fallback.Fresh) } ?: return null
        // failed host is rate limited or blocking, walk to another host before giving the leg up
        val failedHost = DeadHosts.hostOf(failedUrl)
        val pool = if (mode == Fallback.Hang) b.formats else b.formats.filter { DeadHosts.hostOf(it.url) != failedHost }
        val f = nextFormat(pool, failedUrl, DeadReleases.urls, mode == Fallback.Hang, DeadHosts::blocked)
            ?: return null
        AppLog.d("fallback ${providerName(f)} ${f.label} h=${f.height}")
        return Stream(
            url = f.url, isHls = f.isHls, subs = subsFor(f, b.subs), referer = f.referer,
            sampleMp4 = null, imdb = b.imdb, headers = f.headers, enSubs = f.enSubs, intro = f.intro,
            dub = f.dub, outro = f.outro, recap = f.recap,
        )
    }
}
