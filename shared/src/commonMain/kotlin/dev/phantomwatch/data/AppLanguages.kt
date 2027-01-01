package dev.phantomwatch.data

// index 0 follows the device, the rest are the locales shipped under composeResources
object AppLanguages {
    val tags = listOf("", "en", "ru", "es", "pt-BR", "fr", "de", "id", "fil", "hi")

    fun tagOf(index: Int): String = tags.getOrElse(index) { "" }

    // tmdb sends an empty title and overview instead of english when it has no translation,
    // and it has almost none for hindi or tagalog
    fun tmdbLang(tag: String): String = when (tag) {
        "", "en", "fil", "hi" -> "en-US"
        else -> if ('-' in tag) tag else "$tag-${tag.uppercase()}"
    }
}
