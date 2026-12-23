package dev.phantomwatch.data

import android.content.Context

// per title, label only, resolve rebuilds cuts so url cannot go stale
object DubPref {
    private const val PREFS = "phantom_dub"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(ctx: Context, kind: String, id: String): String? =
        prefs(ctx).getString("$kind|$id", null)?.ifBlank { null }

    // per title pick first, then first preferred audio language with dub cut
    fun defaultDub(ctx: Context, kind: String, id: String, dubs: List<Dub>, baseDub: String? = null): String? {
        get(ctx, kind, id)?.let { return it }
        val audio = Settings.choice(ctx, Settings.SOURCE_AUDIO, 0)
        if (audio == 1) return null
        return pickDefaultDub(dubs, Settings.audioLangNames(ctx), baseDub, audio == 2)
    }

    internal fun pickDefaultDub(dubs: List<Dub>, preferred: List<String>, baseDub: String?, dubbed: Boolean): String? {
        if (baseDub != null && baseDub in preferred) return null
        if (!dubbed) {
            val base = dubs.firstOrNull { it.base }
            if (base != null && (base.enSubs || base.subs.isNotEmpty())) return null
        }
        val available = dubs.filter { !it.base }.map { it.label.substringBefore(" · ") }
        return preferred.firstOrNull { it in available }
    }

    fun set(ctx: Context, kind: String, id: String, label: String?) {
        val e = prefs(ctx).edit()
        if (label == null) e.remove("$kind|$id") else e.putString("$kind|$id", label)
        e.apply()
    }
}
