package dev.phantomwatch.provider

import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Http
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.data.Title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal object OracleLibrary {
    const val DEFAULT_CATALOG = "https://158-178-228-161.sslip.io/media/oracle.json"
    private val DEFAULT_IDS = setOf("1003596")
    private const val TTL_OK = 5 * 60_000L
    private const val TTL_MISS = 30_000L
    private val lock = Any()

    @Volatile
    private var cacheAt = 0L

    @Volatile
    private var cache: JSONObject? = null

    suspend fun bundle(media: Title, season: String, episode: String): Resolve.Bundle? = withContext(Dispatchers.IO) {
        if (media.id !in (RemoteConfig.oracleIds() ?: DEFAULT_IDS)) return@withContext null
        val catalog = load() ?: return@withContext null
        val entry = find(catalog, media, season, episode) ?: return@withContext null
        val formatsJson = entry.optJSONArray("formats") ?: return@withContext null
        val topSubs = entry.optJSONArray("subs")?.let { Providers.subsOf(JSONObject().put("subs", it)) }.orEmpty()
        val formats = Providers.formatsOf(JSONObject().put("formats", formatsJson)).map { f ->
            val label = if (f.label.startsWith("oracle-")) f.label else "oracle-${f.label.ifEmpty { "${f.height}p" }}"
            f.copy(
                label = label,
                english = true,
                enSubs = f.enSubs || f.subs.isNotEmpty(),
                subs = f.subs.map { s -> if (s.src.isEmpty()) s.copy(src = "oracle") else s },
            )
        }.filter { it.url.isNotEmpty() && it.url !in DeadReleases.urls }
        if (formats.isEmpty()) return@withContext null
        val subs = (topSubs + formats.flatMap { it.subs }).map { s ->
            if (s.src.isEmpty()) s.copy(src = "oracle") else s
        }.distinctBy { it.url }
        AppLog.d("oracle hit ${media.kind}/${media.id} ${formats.size} formats subs=${subs.size}")
        Resolve.Bundle(Providers.bridge.sortOrder(formats) ?: FormatOrder.sort(formats), subs, null)
    }

    internal fun find(root: JSONObject, media: Title, season: String, episode: String): JSONObject? {
        val items = root.optJSONObject("items") ?: root
        val keys = listOf(
            "${media.kind}:${media.id}:$season:$episode",
            "${media.kind}:${media.id}",
            media.id,
        )
        for (key in keys) {
            val entry = items.optJSONObject(key) ?: continue
            if (entry.has("kind") && entry.optString("kind") != media.kind) continue
            if (entry.has("season") && entry.optString("season") != season) continue
            if (entry.has("episode") && entry.optString("episode") != episode) continue
            return entry
        }
        return null
    }

    private fun load(): JSONObject? {
        val now = System.currentTimeMillis()
        cache?.let { if (now - cacheAt < TTL_OK) return it }
        if (now - cacheAt < TTL_MISS) return null
        synchronized(lock) {
            cache?.let { if (now - cacheAt < TTL_OK) return it }
            if (now - cacheAt < TTL_MISS) return null
            val url = RemoteConfig.oracleCatalog() ?: DEFAULT_CATALOG
            return try {
                val call = Http.client.newCall(Request.Builder().url(url).header("User-Agent", Http.UA).build())
                call.timeout().deadline(3, TimeUnit.SECONDS)
                call.execute().use { res ->
                    if (!res.isSuccessful) error("http ${res.code}")
                    val parsed = JSONObject(res.body?.string().orEmpty())
                    cache = parsed
                    cacheAt = now
                    parsed
                }
            } catch (e: Exception) {
                AppLog.d("oracle catalog fail ${e.javaClass.simpleName}")
                cache = null
                cacheAt = now
                null
            }
        }
    }
}
