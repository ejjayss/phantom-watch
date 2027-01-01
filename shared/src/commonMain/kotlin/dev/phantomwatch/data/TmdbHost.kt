package dev.phantomwatch.data

// Android points these at the signed remote config, the web build leaves the defaults
// Tmdb never reads platform config directly
object TmdbHost {
    var key: String = ""
    var base: String = "https://api.themoviedb.org/3"
    var image: String = "https://image.tmdb.org/t/p/"
    var lang: String = "en-US"

    // tmdb answers in english until the query names a language
    fun localized(url: String): String =
        if (url.startsWith(base) && !url.contains("language=")) "$url&language=$lang" else url
}
