package dev.phantomwatch.data

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

// files phantom downloaded, reported by broadcast on save, separate from resume because entries carry local content:// uri for offline playback
class DownloadsRepository(context: Context, private val resume: ResumeRepository) {
    private val ctx = context.applicationContext
    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    fun all(): List<Recent> {
        val downloads = Downloads.decode(prefs.getString(ITEMS, null))
        // downloads saved before progress tracking have 0/0, player records local playback under same id in resume so mirror it and let ContinuePoster draw bar
        val watched = resume.recent().associateBy { "${it.kind}|${it.id}|${it.season}|${it.episode}" }
        return downloads.map { d ->
            if (d.durationMs > 0) d else {
                val w = watched["${d.kind}|${d.id}|${d.season}|${d.episode}"]
                if (w != null && w.durationMs > 0) {
                    d.copy(positionMs = w.positionMs, durationMs = w.durationMs)
                } else d
            }
        }
    }

    private fun normalize(title: String): String =
        title.lowercase().replace(Regex("[^a-z0-9]"), "")

    @Synchronized
    fun noteHandoff(job: String) {
        val o = runCatching { JSONObject(job) }.getOrNull() ?: return
        val poster = o.optString("poster").ifBlank { return }
        val entry = JSONObject()
            .put("t", o.optString("title"))
            .put("p", poster)
        val arr = runCatching { JSONArray(prefs.getString(HANDOFF, "[]")) }.getOrDefault(JSONArray())
        arr.put(entry)
        while (arr.length() > 50) arr.remove(0)
        prefs.edit().putString(HANDOFF, arr.toString()).apply()
    }

    private fun posterMap(): Map<String, String> {
        val out = HashMap<String, String>()
        runCatching { JSONArray(prefs.getString(HANDOFF, "[]")) }.getOrNull()?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("t")
                val poster = o.optString("p")
                if (title.isNotBlank() && poster.isNotBlank()) out[normalize(title)] = poster
            }
        }
        resume.recent().forEach { r ->
            val poster = r.poster ?: return@forEach
            out.putIfAbsent(normalize(r.title), poster)
        }
        return out
    }

    private fun thumbnail(videoId: Long): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, videoId)
        val bitmap = runCatching {
            ctx.contentResolver.loadThumbnail(uri, Size(512, 512), null)
        }.getOrNull() ?: return null
        val dir = File(ctx.filesDir, "thumbs").apply { mkdirs() }
        val file = File(dir, "$videoId.jpg")
        val ok = try {
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        } catch (_: Exception) {
            false
        } finally {
            bitmap.recycle()
        }
        if (!ok) {
            file.delete()
            return null
        }
        return Uri.fromFile(file).toString()
    }

    @Synchronized
    private fun setPoster(id: String, poster: String) {
        val list = Downloads.decode(prefs.getString(ITEMS, null)).toMutableList()
        val at = list.indexOfFirst { same(it, id) }
        if (at < 0 || list[at].poster == poster) return
        list[at] = list[at].copy(poster = poster)
        prefs.edit().putString(ITEMS, Downloads.encode(list)).apply()
        _version.value++
    }

    fun importPhantomDownloads() {
        val cursor = runCatching {
            ctx.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME),
                "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("${Downloads.PHANTOM_PREFIX}%"),
                "${MediaStore.Video.Media.DATE_ADDED} DESC",
            )
        }.getOrNull() ?: return
        val existing = Downloads.decode(prefs.getString(ITEMS, null)).associateBy { it.localUri.orEmpty() }
        val posters = posterMap()
        cursor.use { c ->
            while (c.moveToNext()) importRow(c, existing, posters)
        }
    }

    fun importOne(uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val c = runCatching {
            ctx.contentResolver.query(
                uri,
                arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME),
                null,
                null,
                null,
            )
        }.getOrNull() ?: return
        val existing = Downloads.decode(prefs.getString(ITEMS, null)).associateBy { it.localUri.orEmpty() }
        val posters = posterMap()
        c.use { if (it.moveToNext()) importRow(it, existing, posters, uri.toString()) }
    }

    private fun importRow(
        c: android.database.Cursor,
        existing: Map<String, Recent>,
        posters: Map<String, String>,
        uriOverride: String? = null,
    ) {
        val videoId = c.getLong(c.getColumnIndexOrThrow(MediaStore.Video.Media._ID))
        val uri = uriOverride ?: ContentUris.withAppendedId(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, videoId,
        ).toString()
        val name = c.getString(c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)).orEmpty()
        val parsed = Downloads.phantomDownload(name) ?: return
        val known = posters[normalize(parsed.first)]
        val canonical = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, videoId).toString()
        val prior = findPrior(existing, uri, canonical, videoId)
        if (prior == null) {
            add(phantomEntry(uri, parsed, known ?: thumbnail(videoId)))
            return
        }
        val priorPoster = prior.poster
        val better = known ?: if (priorPoster == null || priorPoster.startsWith("file:")) {
            thumbnail(videoId)
        } else null
        if (better != null) setPoster(prior.id, better)
    }

    private fun findPrior(existing: Map<String, Recent>, uri: String, canonical: String, videoId: Long): Recent? =
        existing[uri] ?: existing[canonical]
            ?: existing.values.firstOrNull { it.localUri.orEmpty().substringAfterLast('/') == videoId.toString() }

    private fun phantomEntry(uri: String, parsed: Triple<String, Int, Int>, poster: String?): Recent {
        val hasSeason = parsed.second > 0 && parsed.third > 0
        return Recent(
            kind = if (hasSeason) "tv" else "movie",
            id = "phantom:$uri",
            title = parsed.first,
            poster = poster,
            season = if (hasSeason) parsed.second.toString() else "",
            episode = if (hasSeason) parsed.third.toString() else "",
            positionMs = 0L,
            durationMs = 0L,
            localUri = uri,
        )
    }

    private fun same(a: Recent, id: String) = a.id == id

    @Synchronized
    fun updateProgress(id: String, season: String, episode: String, positionMs: Long, durationMs: Long) {
        val list = Downloads.decode(prefs.getString(ITEMS, null)).toMutableList()
        val at = list.indexOfFirst { same(it, id) }
        if (at < 0) return
        val entry = list[at]
        if (entry.season != season || entry.episode != episode) return
        list[at] = entry.copy(positionMs = positionMs, durationMs = durationMs)
        prefs.edit().putString(ITEMS, Downloads.encode(list)).apply()
        _version.value++
    }

    @Synchronized
    private fun add(entry: Recent) {
        if (entry.id.isBlank() || entry.localUri.isNullOrBlank()) return
        val list = Downloads.decode(prefs.getString(ITEMS, null)).toMutableList()
        val at = list.indexOfFirst { same(it, entry.id) || it.localUri == entry.localUri }
        if (at >= 0) list[at] = entry else list.add(0, entry)
        prefs.edit().putString(ITEMS, Downloads.encode(list.take(MAX))).apply()
        _version.value++
    }

    @Synchronized
    fun remove(id: String) {
        val left = Downloads.decode(prefs.getString(ITEMS, null)).filterNot { same(it, id) }
        prefs.edit().putString(ITEMS, Downloads.encode(left)).apply()
        _version.value++
    }

    @Synchronized
    fun restoreAt(entry: Recent, at: Int) {
        val list = Downloads.decode(prefs.getString(ITEMS, null)).toMutableList()
        list.add(at.coerceIn(0, list.size), entry)
        prefs.edit().putString(ITEMS, Downloads.encode(list.take(MAX))).apply()
        _version.value++
    }

    private companion object {
        const val PREFS = "phantom_downloads"
        const val ITEMS = "items"
        const val HANDOFF = "handoff"
        const val MAX = 200
    }
}
