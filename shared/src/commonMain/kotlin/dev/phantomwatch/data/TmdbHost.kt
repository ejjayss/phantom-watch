package dev.phantomwatch.data

// Android points these at the signed remote config, the web build leaves the defaults
// Tmdb never reads platform config directly
object TmdbHost {
    var key: String = ""
    var bases: List<String> = listOf("https://api.tmdb.org/3", "https://api.themoviedb.org/3")
    var base: String = bases.first()
    var image: String = "https://image.tmdb.org/t/p/"
    var lang: String = "en-US"

    // tmdb answers in english until the query names a language
    fun localized(url: String): String {
        val named = url.contains("&language=") || url.contains("?language=")
        return if (bases.any { url.startsWith(it) } && !named) "$url&language=$lang" else url
    }

    fun hostsFor(url: String): List<String> {
        val hit = bases.firstOrNull { url.startsWith(it) } ?: return listOf(url)
        return listOf(url) + bases.filter { it != hit }.map { it + url.removePrefix(hit) }
    }

    // the host that just answered leads the next call, a blocked one is paid for once per process
    fun promote(url: String) {
        val hit = bases.firstOrNull { url.startsWith(it) } ?: return
        if (hit != bases.firstOrNull()) {
            bases = listOf(hit) + bases.filter { it != hit }
            base = hit
        }
    }
}
