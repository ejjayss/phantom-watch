package dev.phantomwatch.data

import dev.phantomwatch.res.Res
import dev.phantomwatch.res.you_lang_arabic
import dev.phantomwatch.res.you_lang_chinese
import dev.phantomwatch.res.you_lang_dutch
import dev.phantomwatch.res.you_lang_english
import dev.phantomwatch.res.you_lang_french
import dev.phantomwatch.res.you_lang_german
import dev.phantomwatch.res.you_lang_hindi
import dev.phantomwatch.res.you_lang_indonesian
import dev.phantomwatch.res.you_lang_italian
import dev.phantomwatch.res.you_lang_japanese
import dev.phantomwatch.res.you_lang_korean
import dev.phantomwatch.res.you_lang_polish
import dev.phantomwatch.res.you_lang_portuguese
import dev.phantomwatch.res.you_lang_russian
import dev.phantomwatch.res.you_lang_spanish
import dev.phantomwatch.res.you_lang_thai
import dev.phantomwatch.res.you_lang_turkish
import org.jetbrains.compose.resources.StringResource

// index is stored in prefs, append only, english stays 0
object Languages {
    val codes = listOf(
        "en", "ja", "es", "fr", "de", "it", "pt", "ko", "zh",
        "ru", "ar", "th", "id", "hi", "tr", "pl", "nl",
    )

    private val labels = listOf(
        Res.string.you_lang_english, Res.string.you_lang_japanese, Res.string.you_lang_spanish,
        Res.string.you_lang_french, Res.string.you_lang_german, Res.string.you_lang_italian,
        Res.string.you_lang_portuguese, Res.string.you_lang_korean, Res.string.you_lang_chinese,
        Res.string.you_lang_russian, Res.string.you_lang_arabic, Res.string.you_lang_thai,
        Res.string.you_lang_indonesian, Res.string.you_lang_hindi, Res.string.you_lang_turkish,
        Res.string.you_lang_polish, Res.string.you_lang_dutch,
    )

    private val names = listOf(
        "English", "Japanese", "Spanish", "French", "German", "Italian", "Portuguese",
        "Korean", "Chinese", "Russian", "Arabic", "Thai", "Indonesian", "Hindi",
        "Turkish", "Polish", "Dutch",
    )

    fun code(index: Int): String = codes.getOrElse(index) { "en" }

    // dub labels carry the language name, english name keeps the match locale free
    fun name(index: Int): String = names.getOrElse(index) { "English" }

    fun label(index: Int): StringResource = labels.getOrElse(index) { labels[0] }
}
