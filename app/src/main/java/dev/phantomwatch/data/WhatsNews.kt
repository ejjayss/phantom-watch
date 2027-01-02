package dev.phantomwatch.data

import android.content.Context
import dev.phantomwatch.BuildConfig
import org.json.JSONObject
import java.util.Locale

data class WhatsNewEntry(
    val version: String,
    val title: String,
    val highlight: Boolean,
    val body: String = "",
    val bullets: List<String> = emptyList(),
)

object WhatsNews {
    private const val KEY_SEEN = "whatsnew_seen"

    fun load(ctx: Context): List<WhatsNewEntry> = runCatching {
        parse(ctx.assets.open("whatsnew.json").bufferedReader().use { it.readText() }, Locale.getDefault().language)
    }.getOrDefault(emptyList())

    internal fun parse(text: String, lang: String = ""): List<WhatsNewEntry> = runCatching {
        val arr = JSONObject(text).optJSONArray("entries") ?: return@runCatching emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optJSONObject("locales")?.optJSONObject(lang) ?: o
            val bullets = t.optJSONArray("bullets")
            WhatsNewEntry(
                version = o.optString("version"),
                title = t.optString("title").ifEmpty { o.optString("title") },
                highlight = o.optBoolean("highlight"),
                body = t.optString("body").ifEmpty { o.optString("body") },
                bullets = if (bullets == null) emptyList() else (0 until bullets.length()).map { bullets.optString(it) },
            )
        }
    }.getOrDefault(emptyList())

    fun shouldShow(ctx: Context, entries: List<WhatsNewEntry>): Boolean {
        val seen = Settings.prefs(ctx).getLong(KEY_SEEN, 0L)
        return shouldShow(seen, BuildConfig.VERSION_CODE.toLong(), entries.firstOrNull()?.highlight == true)
    }

    internal fun shouldShow(seen: Long, code: Long, highlight: Boolean): Boolean = seen != code && highlight

    fun markSeen(ctx: Context) {
        Settings.prefs(ctx).edit().putLong(KEY_SEEN, BuildConfig.VERSION_CODE.toLong()).apply()
    }
}
