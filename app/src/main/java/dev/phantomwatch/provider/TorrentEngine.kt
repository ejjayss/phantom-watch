package dev.phantomwatch.provider

import android.app.Activity
import android.content.Context
import dev.phantomwatch.BuildConfig
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.SettingsKeys
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

data class TorrentStatus(
    val frac: Float?,
    val downloadBps: Long,
    val peers: Int,
    val state: String?,
    val haveBytes: Long = -1,
    val fileLen: Long = 0,
    val connecting: Int = 0,
)

data class ReleaseMatch(val title: String = "", val year: String = "")

data class TorrentPick(
    val season: Int = 0,
    val episode: Int = 0,
    val match: ReleaseMatch = ReleaseMatch(),
    val startMs: Long = 0L,
    val durationMs: Long = 0L,
)

// ordinals mirror the source mode settings picker order
enum class StreamSourceMode { AUTOMATIC, TORRENT_FIRST, TORRENT_ONLY, PROVIDERS_ONLY }

internal fun streamSourceModeOf(value: Int): StreamSourceMode =
    StreamSourceMode.entries.getOrElse(value) { StreamSourceMode.AUTOMATIC }

object TorrentEngine {
    @Volatile private var loaded = false

    @Volatile private var tried = false

    @Volatile private var appCtx: Context? = null

    // native start/stop serialized here, rust side serializes too
    // and takes cancel signal from any thread (see nativeCancel)
    private val lifecycle = Executors.newSingleThreadExecutor { r ->
        Thread(r, "torrent-jni").apply { isDaemon = true }
    }

    // stopSeq counts every request, nativeSeq mirrors CANCEL_EPOCH in rust and
    // only moves with nativeCancel, stops before library load cannot skew it
    private val stopSeq = AtomicLong(0)
    private val nativeSeq = AtomicLong(0)
    private var sessionSeq = 0L
    private var currentSession = 0L
    private val cancelLock = Any()

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun providersOff(): Boolean {
        val c = appCtx ?: return false
        return Settings.prefs(c).getBoolean("providers_off", false)
    }

    fun sourceMode(ctx: Context): StreamSourceMode =
        streamSourceModeOf(Settings.choice(ctx, SettingsKeys.STREAM_SOURCE, 0))

    fun audioPref(ctx: Context): Int = Settings.choice(ctx, SettingsKeys.SOURCE_AUDIO, 0)

    fun qualityPref(ctx: Context): Int = Settings.choice(ctx, SettingsKeys.SOURCE_QUALITY, 0)

    @JvmStatic
    external fun nativeInit(context: Context): Int

    @JvmStatic
    @Suppress("LongParameterList")
    external fun nativeStart(
        magnet: String,
        cacheDir: String,
        logPath: String,
        peer: String,
        downloadBps: Int,
        uploadBps: Int,
        season: Int,
        episode: Int,
        cancelGen: Long,
        title: String,
        year: String,
        startMs: Long,
        durationMs: Long,
    ): String

    @JvmStatic
    external fun nativeStatus(): String

    @JvmStatic
    external fun nativeStop(): Int

    @JvmStatic
    external fun nativeCancel(): Int

    private fun ensureLoaded(ctx: Context): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            if (tried) return false
            tried = true
            return try {
                System.loadLibrary("torrent_spike")
                val rc = nativeInit(ctx.applicationContext)
                loaded = true
                if (rc != 0) {
                    AppLog.d("torrent nativeInit rc=$rc platform verifier failed, https trackers may fail")
                } else {
                    AppLog.d("torrent loadLibrary ok init=$rc")
                }
                true
            } catch (e: UnsatisfiedLinkError) {
                AppLog.d("torrent loadLibrary failed $e")
                false
            }
        }
    }

    fun testMagnet(ctx: Context): String? {
        if (BuildConfig.DEBUG) {
            val intent = (ctx as? Activity)?.intent
            val fromIntent = intent?.getStringExtra("torrent_magnet")?.takeIf { it.isNotBlank() }
            // consumed, stale test extra cannot hijack later titles
            if (fromIntent != null) {
                intent.removeExtra("torrent_magnet")
                return fromIntent
            }
        }
        return Settings.prefs(ctx).getString("torrent_test_magnet", null)?.takeIf { it.isNotBlank() }
    }

    // debug override lets tests force the torrent source off regardless of mode
    fun torrentEnabled(ctx: Context): Boolean {
        if (BuildConfig.DEBUG) {
            val intent = (ctx as? Activity)?.intent
            intent?.getStringExtra("torrent_enabled")?.let { v ->
                intent.removeExtra("torrent_enabled")
                return v != "0" && !v.equals("false", true)
            }
        }
        return Settings.prefs(ctx).getBoolean("torrent_enabled", true)
    }

    fun testPeer(ctx: Context): String {
        if (BuildConfig.DEBUG) {
            val intent = (ctx as? Activity)?.intent
            val fromIntent = intent?.getStringExtra("torrent_peer")?.takeIf { it.isNotBlank() }
            if (fromIntent != null) {
                intent.removeExtra("torrent_peer")
                return fromIntent
            }
        }
        return Settings.prefs(ctx).getString("torrent_test_peer", "").orEmpty()
    }

    fun start(ctx: Context, magnet: String, peer: String, pick: TorrentPick = TorrentPick()): String =
        startRace(ctx, listOf(magnet), peer, pick).first

    fun startRace(
        ctx: Context,
        magnets: List<String>,
        peer: String,
        pick: TorrentPick = TorrentPick(),
    ): Pair<String, String?> {
        val entryStop = stopSeq.get()
        require(ensureLoaded(ctx)) { "torrent native lib unavailable" }
        val appCtx = ctx.applicationContext
        val legacy = File(appCtx.filesDir, "torrent-cache")
        if (legacy.exists()) legacy.deleteRecursively()
        val cache = File(appCtx.cacheDir, "torrent-cache").apply { mkdirs() }
        val log = File(appCtx.filesDir, "torrent-spike.log")
        // future.get blocks IO thread until native start unwinds,
        // stopAsync signals rust cancel token, unwind stays prompt
        val gen = synchronized(cancelLock) {
            if (stopSeq.get() != entryStop) throw CancellationException("torrent start cancelled")
            nativeSeq.get()
        }
        val raw = lifecycle.submit<String> {
            nativeStart(
                magnets.joinToString("\n"),
                cache.absolutePath,
                log.absolutePath,
                peer,
                0,
                0,
                pick.season,
                pick.episode,
                gen,
                pick.match.title,
                pick.match.year,
                pick.startMs,
                pick.durationMs,
            )
        }.get()
        if (stopSeq.get() != entryStop) throw CancellationException("torrent start cancelled")
        val parts = raw.split('\n', limit = 2)
        val url = parts[0]
        require(url.startsWith("http")) { url }
        AppLog.d("torrent started $url status=${runCatching { nativeStatus() }.getOrDefault("")}")
        return url to parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun status(): TorrentStatus? {
        if (!loaded) return null
        return runCatching { parseStatus(nativeStatus()) }.getOrNull()
    }

    // healthy stats always carry "error":null, has() must not be test
    internal fun parseStatus(json: String): TorrentStatus? {
        val s = JSONObject(json)
        if (!s.isNull("error")) return null
        val fileLen = s.optLong("file_len")
        val have = s.optLong("file_have_bytes", -1)
        val frac = when {
            fileLen > 0 && have >= 0 -> (have.toFloat() / fileLen).coerceIn(0f, 1f)
            s.has("download_frac") -> s.optDouble("download_frac").toFloat().coerceIn(0f, 1f)
            else -> {
                val total = s.optLong("total_bytes")
                if (total <= 0) null else (s.optLong("progress_bytes").toFloat() / total).coerceIn(0f, 1f)
            }
        }
        return TorrentStatus(
            frac = frac,
            downloadBps = s.optLong("download_speed_bps"),
            peers = s.optInt("peers"),
            state = s.optString("state").ifBlank { null },
            haveBytes = have,
            fileLen = fileLen,
            connecting = s.optJSONObject("live")?.optJSONObject("snapshot")?.optJSONObject("peer_stats")
                ?.optInt("connecting", 0) ?: 0,
        )
    }

    fun downloadFrac(): Float? = status()?.frac

    fun subs(baseUrl: String): List<Pair<String, String>> {
        if (!loaded) return emptyList()
        return runCatching {
            val arr = JSONObject(nativeStatus()).optJSONArray("subs") ?: return emptyList()
            // baseUrl carries /s/<token> prefix, substringBefore keeps it
            val base = baseUrl.substringBefore("/stream")
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name")
                if (name.isBlank()) return@mapNotNull null
                val ext = name.substringAfterLast('.', "srt").lowercase()
                name to "$base/subs/$i.$ext"
            }
        }.getOrDefault(emptyList())
    }

    fun beginSession(): Long {
        var signal = false
        val id = synchronized(cancelLock) {
            val id = ++sessionSeq
            if (currentSession != 0L) {
                stopSeq.incrementAndGet()
                if (loaded) {
                    runCatching { nativeCancel() }
                    nativeSeq.incrementAndGet()
                    signal = true
                }
            }
            currentSession = id
            id
        }
        if (signal) lifecycle.execute { runCatching { nativeStop() } }
        return id
    }

    fun stopSession(id: Long) {
        var signal = false
        synchronized(cancelLock) {
            if (currentSession != id) return
            stopSeq.incrementAndGet()
            if (loaded) {
                runCatching { nativeCancel() }
                nativeSeq.incrementAndGet()
                signal = true
            }
        }
        if (signal) lifecycle.execute { runCatching { nativeStop() } }
    }

    fun stopOwned(owner: Long) {
        if (owner == 0L) stopAsync() else stopSession(owner)
    }

    fun stopAsync() {
        var signal = false
        synchronized(cancelLock) {
            currentSession = 0L
            stopSeq.incrementAndGet()
            if (loaded) {
                // signal first, synchronously: start blocked in native code on
                // lifecycle thread unwinds on token, queued stop then cleans up
                runCatching { nativeCancel() }
                nativeSeq.incrementAndGet()
                signal = true
            }
        }
        if (signal) lifecycle.execute { runCatching { nativeStop() } }
    }
}
