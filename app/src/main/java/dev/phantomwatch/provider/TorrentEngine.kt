package dev.phantomwatch.provider

import android.app.Activity
import android.content.Context
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.Settings
import org.json.JSONObject
import java.io.File

object TorrentEngine {
    @Volatile private var loaded = false

    @Volatile private var tried = false

    @Volatile private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun providersOff(): Boolean {
        val c = appCtx ?: return false
        return Settings.prefs(c).getBoolean("providers_off", false)
    }

    @JvmStatic
    external fun nativeInit(context: Context): Int

    @JvmStatic
    external fun nativeStart(
        magnet: String,
        cacheDir: String,
        logPath: String,
        peer: String,
        downloadBps: Int,
        season: Int,
        episode: Int,
    ): String

    @JvmStatic
    external fun nativeStatus(): String

    @JvmStatic
    external fun nativeStop(): Int

    private fun ensureLoaded(ctx: Context): Boolean {
        if (loaded) return true
        if (tried) return false
        tried = true
        return try {
            System.loadLibrary("torrent_spike")
            loaded = true
            AppLog.d("torrent loadLibrary ok init=${nativeInit(ctx.applicationContext)}")
            true
        } catch (e: UnsatisfiedLinkError) {
            AppLog.d("torrent loadLibrary failed $e")
            false
        }
    }

    fun testMagnet(ctx: Context): String? {
        val intent = (ctx as? Activity)?.intent
        val fromIntent = intent?.getStringExtra("torrent_magnet")?.takeIf { it.isNotBlank() }
        if (fromIntent != null) return fromIntent
        return Settings.prefs(ctx).getString("torrent_test_magnet", null)?.takeIf { it.isNotBlank() }
    }

    // temp test posture: torrent first, flip the default once verified
    fun firstEnabled(ctx: Context): Boolean {
        val intent = (ctx as? Activity)?.intent
        intent?.getStringExtra("torrent_first")?.let { return it != "0" && !it.equals("false", true) }
        return Settings.prefs(ctx).getBoolean("torrent_first", true)
    }

    fun testPeer(ctx: Context): String {
        val intent = (ctx as? Activity)?.intent
        val fromIntent = intent?.getStringExtra("torrent_peer")?.takeIf { it.isNotBlank() }
        if (fromIntent != null) return fromIntent
        return Settings.prefs(ctx).getString("torrent_test_peer", "").orEmpty()
    }

    fun start(ctx: Context, magnet: String, peer: String, season: Int = 0, episode: Int = 0): String {
        require(ensureLoaded(ctx)) { "torrent native lib unavailable" }
        val appCtx = ctx.applicationContext
        val legacy = File(appCtx.filesDir, "torrent-cache")
        if (legacy.exists()) legacy.deleteRecursively()
        val cache = File(appCtx.cacheDir, "torrent-cache").apply { mkdirs() }
        val log = File(appCtx.filesDir, "torrent-spike.log")
        val url = nativeStart(magnet, cache.absolutePath, log.absolutePath, peer, 0, season, episode)
        require(url.startsWith("http")) { url }
        AppLog.d("torrent started $url status=${runCatching { nativeStatus() }.getOrDefault("")}")
        return url
    }

    fun downloadFrac(): Float? {
        if (!loaded) return null
        return runCatching {
            val s = JSONObject(nativeStatus())
            val total = s.optLong("total_bytes")
            if (total <= 0) null else (s.optLong("progress_bytes").toFloat() / total).coerceIn(0f, 1f)
        }.getOrNull()
    }

    fun subs(baseUrl: String): List<Pair<String, String>> {
        if (!loaded) return emptyList()
        return runCatching {
            val arr = JSONObject(nativeStatus()).optJSONArray("subs") ?: return emptyList()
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

    fun stopAsync() {
        if (!loaded) return
        Thread { runCatching { nativeStop() } }.start()
    }
}
