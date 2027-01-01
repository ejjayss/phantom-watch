package dev.phantomwatch.data

// index 0 follows the device, the rest are the locales shipped under composeResources
object AppLanguages {
    val tags = listOf("", "en", "ru", "es", "pt-BR", "fr", "de", "id", "fil", "hi")

    fun tagOf(index: Int): String = tags.getOrElse(index) { "" }
}
