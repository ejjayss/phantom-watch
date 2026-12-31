package dev.phantomwatch.subs

import dev.phantomwatch.data.Sub
import java.io.File

data class SubtitleCue(var start: Long, var end: Long, val text: String)

object Subtitles {
    private val TIMING = Regex("""(?:(\d+):)?(\d+):(\d+)[,.](\d+)\s*-->\s*(?:(\d+):)?(\d+):(\d+)[,.](\d+)""")

    fun stripTags(text: String): String = text.replace(Regex("\\{[^}]*\\}"), "").trim()

    fun englishFirst(subs: List<Sub>): List<Sub> = rankCandidates(subs, listOf("en"))

    // saved label outranks language, preferred order outranks english fallback, stable within bucket
    fun rankCandidates(subs: List<Sub>, preferredCodes: List<String>, savedLabel: String? = null): List<Sub> =
        subs.sortedBy { sub ->
            val code = langCodeFor(sub.label) ?: if (sub.label.contains("english", true)) "en" else null
            val idx = code?.let { preferredCodes.indexOf(it) } ?: -1
            val bucket = when {
                savedLabel != null && sub.label == savedLabel -> 0
                idx >= 0 -> 1 + idx
                code == "en" -> 1 + preferredCodes.size
                else -> 2 + preferredCodes.size
            }
            bucket * 2 + if (bucket > 0 && sub.label.contains("forced", true)) 1 else 0
        }

    private val langTokens = mapOf(
        "en" to "en", "eng" to "en", "english" to "en",
        "ja" to "ja", "jpn" to "ja", "japanese" to "ja",
        "es" to "es", "spa" to "es", "spanish" to "es",
        "fr" to "fr", "fra" to "fr", "french" to "fr",
        "de" to "de", "deu" to "de", "ger" to "de", "german" to "de", "deutsch" to "de",
        "it" to "it", "ita" to "it", "italian" to "it",
        "pt" to "pt", "por" to "pt", "portuguese" to "pt",
        "ko" to "ko", "kor" to "ko", "korean" to "ko",
        "zh" to "zh", "chi" to "zh", "zho" to "zh", "chinese" to "zh",
        "ru" to "ru", "rus" to "ru", "russian" to "ru",
        "ar" to "ar", "ara" to "ar", "arabic" to "ar",
        "th" to "th", "tha" to "th", "thai" to "th",
        "id" to "id", "ind" to "id", "indonesian" to "id",
        "hi" to "hi", "hin" to "hi", "hindi" to "hi",
        "tr" to "tr", "tur" to "tr", "turkish" to "tr",
        "pl" to "pl", "pol" to "pl", "polish" to "pl",
        "nl" to "nl", "dut" to "nl", "dutch" to "nl",
        "bn" to "bn", "ben" to "bn", "bengali" to "bn", "bangla" to "bn",
        "tl" to "tl", "tgl" to "tl", "filipino" to "tl", "tagalog" to "tl",
        "ms" to "ms", "msa" to "ms", "may" to "ms", "malay" to "ms",
        "ur" to "ur", "urd" to "ur", "urdu" to "ur",
        "pa" to "pa", "pan" to "pa", "punjabi" to "pa", "panjabi" to "pa",
        "vi" to "vi", "vie" to "vi", "vietnamese" to "vi",
        "ta" to "ta", "tam" to "ta", "tamil" to "ta",
        "te" to "te", "tel" to "te", "telugu" to "te",
        "bg" to "bg", "bul" to "bg", "bulgarian" to "bg",
        "ca" to "ca", "cat" to "ca", "catalan" to "ca",
        "hr" to "hr", "hrv" to "hr", "croatian" to "hr",
        "cs" to "cs", "ces" to "cs", "czech" to "cs",
        "da" to "da", "dan" to "da", "danish" to "da",
        "et" to "et", "est" to "et", "estonian" to "et",
        "fi" to "fi", "fin" to "fi", "finnish" to "fi",
        "el" to "el", "ell" to "el", "greek" to "el",
        "hu" to "hu", "hun" to "hu", "hungarian" to "hu",
        "no" to "no", "nor" to "no", "norwegian" to "no",
        "ro" to "ro", "ron" to "ro", "romanian" to "ro",
        "sk" to "sk", "slk" to "sk", "slovak" to "sk",
        "sl" to "sl", "slv" to "sl", "slovenian" to "sl",
        "sv" to "sv", "swe" to "sv", "swedish" to "sv",
        "uk" to "uk", "ukr" to "uk", "ukrainian" to "uk",
        "he" to "he", "heb" to "he", "hebrew" to "he",
        "fa" to "fa", "fas" to "fa", "persian" to "fa",
    )

    private val langNames = mapOf(
        "en" to "English", "ja" to "Japanese", "es" to "Spanish", "fr" to "French",
        "de" to "German", "it" to "Italian", "pt" to "Portuguese", "ko" to "Korean",
        "zh" to "Chinese", "ru" to "Russian", "ar" to "Arabic", "th" to "Thai",
        "id" to "Indonesian", "hi" to "Hindi", "tr" to "Turkish", "pl" to "Polish",
        "nl" to "Dutch", "bn" to "Bengali", "tl" to "Filipino", "ms" to "Malay",
        "ur" to "Urdu", "pa" to "Punjabi", "vi" to "Vietnamese",
        "ta" to "Tamil", "te" to "Telugu", "bg" to "Bulgarian", "ca" to "Catalan",
        "hr" to "Croatian", "cs" to "Czech", "da" to "Danish", "et" to "Estonian",
        "fi" to "Finnish", "el" to "Greek", "hu" to "Hungarian", "no" to "Norwegian",
        "ro" to "Romanian", "sk" to "Slovak", "sl" to "Slovenian", "sv" to "Swedish",
        "uk" to "Ukrainian", "he" to "Hebrew", "fa" to "Persian",
    )

    // provider labels sometimes carry language in its own script, vidlink ships these verbatim
    private val nativeLabels = listOf(
        "العربية" to "ar", "اَلْعَرَبِيَّةُ" to "ar",
        "বাংলা" to "bn",
        "filipino" to "tl", "tagalog" to "tl",
        "bahasa melayu" to "ms", "malay" to "ms",
        "اردو" to "ur", "اُردُو" to "ur",
        "ਪੰਜਾਬੀ" to "pa",
        "tiếng việt" to "vi",
        "हिन्दी" to "hi", "हिंदी" to "hi",
        "ภาษาไทย" to "th",
        "русский" to "ru",
        "español" to "es", "français" to "fr", "francais" to "fr",
    )

    private val nativeMatchers = nativeLabels.map { (needle, code) ->
        val rx = if (needle.all { it.code < 128 }) {
            Regex("(?<![a-z0-9])${Regex.escape(needle)}(?![a-z0-9])")
        } else {
            null
        }
        Triple(needle, code, rx)
    }

    fun langCodeFor(label: String): String? {
        val l = label.lowercase()
        val bare = l.replace(Regex("[\u064B-\u065F\u0670]"), "")
        nativeMatchers.firstOrNull { (needle, _, rx) ->
            if (rx != null) rx.containsMatchIn(l) else l.contains(needle) || bare.contains(needle)
        }?.let { return it.second }
        // tag trails name (It.2017.en.srt), "it" at head is title
        val stem = l.replace(Regex("""\.(srt|ass|ssa|vtt|sub)$"""), "")
        val toks = stem.substringAfterLast('/').split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val sdh = "sdh" in toks
        val words = toks.filter { it != "sdh" }
        (if (words.size <= 2) words.takeLast(1) else words.takeLast(2))
            .firstNotNullOfOrNull { langTokens[it] }?.let { return it }
        val slash = stem.lastIndexOf('/')
        if (slash > 0) {
            stem.substring(0, slash).split(Regex("[^a-z]+")).firstNotNullOfOrNull { langTokens[it] }
                ?.let { return it }
        }
        return if (sdh) "en" else null
    }

    fun langNameFor(code: String): String? = langNames[code]

    fun langHint(codes: Collection<String>): String? {
        if (codes.isEmpty()) return null
        val distinct = codes.distinct().map { it.uppercase() }
        val head = distinct.take(2).joinToString(" ")
        return if (distinct.size > 2) "$head +${distinct.size - 2}" else head
    }

    private fun ms(h: String, m: String, s: String, ms: String): Long =
        h.ifEmpty { "0" }.toLong() * 3600000 + m.toLong() * 60000 + s.toLong() * 1000 +
            ms.padEnd(3, '0').take(3).toLong()

    private fun decode(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&amp;", "&")

    fun parseAss(text: String): List<SubtitleCue> {
        val out = mutableListOf<SubtitleCue>()
        val dlg = Regex("^Dialogue:\\s*[^,]*,([^,]+),([^,]+),[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,(.*)$", RegexOption.IGNORE_CASE)
        for (raw in text.replace("\r\n", "\n").split('\n')) {
            val m = dlg.find(raw.trim()) ?: continue
            val s = stampToMs(m.groupValues[1].trim())
            val e = stampToMs(m.groupValues[2].trim())
            if (s == null || e == null || e <= s) continue
            val body = decode(m.groupValues[3].replace(Regex("\\{[^}]*\\}"), "")
                .replace("\\N", "\n").replace("\\n", "\n").trim())
            if (body.isEmpty()) continue
            out.add(SubtitleCue(s, e, body))
        }
        return out.sortedBy { it.start }
    }

    private fun stampToMs(stamp: String): Long? {
        return try {
            val parts = stamp.trim().split(':')
            if (parts.size != 3) return null
            val h = parts[0].toLong()
            val m = parts[1].toLong()
            val sec = parts[2].replace(',', '.').toDouble()
            (h * 3600000 + m * 60000 + (sec * 1000)).toLong()
        } catch (_: Exception) {
            null
        }
    }

    fun parseCues(text: String): List<SubtitleCue> {
        val out = mutableListOf<SubtitleCue>()
        for (block in text.removePrefix("\uFEFF").split(Regex("""\r?\n\r?\n"""))) {
            val lines = block.split(Regex("""\r?\n""")).map { it.trim() }.filter { it.isNotEmpty() }
            val ti = lines.indexOfFirst { TIMING.containsMatchIn(it) }
            if (ti < 0) continue
            val m = TIMING.find(lines[ti]) ?: continue
            val body = decode(lines.drop(ti + 1).joinToString("\n")
                .replace(Regex("""<[^>]*>"""), "").trim())
            if (body.isEmpty()) continue
            val g = m.groupValues
            out.add(SubtitleCue(ms(g[1], g[2], g[3], g[4]), ms(g[5], g[6], g[7], g[8]), body))
        }
        return out
    }

    private fun stamp(t: Long): String {
        val v = maxOf(0, t)
        return "%02d:%02d:%02d.%03d".format(v / 3600000, (v / 60000) % 60, (v / 1000) % 60, v % 1000)
    }

    fun renderCues(cues: List<SubtitleCue>): String {
        val sb = StringBuilder("WEBVTT\n\n")
        for (c in cues) {
            if (c.end <= c.start) continue
            sb.append("${stamp(c.start)} --> ${stamp(c.end)}\n${c.text}\n\n")
        }
        return sb.toString()
    }

    fun cuesToFile(cues: List<SubtitleCue>, cacheDir: File): File? {
        return try {
            if (cues.isEmpty()) return null
            val f = File(cacheDir, "ai-en.vtt")
            f.writeText(renderCues(cues))
            f
        } catch (_: Exception) {
            null
        }
    }

    fun shiftSubFile(raw: String, offsetMs: Long, cacheDir: File): File? {
        return try {
            val shifted = parseCues(raw).map { it.copy(start = it.start + offsetMs, end = it.end + offsetMs) }
                .filter { it.end > 0 }
            if (shifted.isEmpty()) return null
            val sb = StringBuilder("WEBVTT\n\n")
            for (c in shifted) sb.append("${stamp(c.start)} --> ${stamp(c.end)}\n${c.text}\n\n")
            val f = File(cacheDir, "shifted.vtt")
            f.writeText(sb.toString())
            f
        } catch (_: Exception) {
            null
        }
    }

    fun mimeOf(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return if (path.endsWith(".srt")) "application/x-subrip" else "text/vtt"
    }

    // providers hand out srt and ass under any extension, player picks parser
    // from mime alone, srt served as text/vtt loads no cues
    fun toVtt(text: String, url: String): String {
        if (text.removePrefix("\uFEFF").trimStart().startsWith("WEBVTT")) return text
        val path = url.substringBefore('?').lowercase()
        val cues = if (path.endsWith(".ass") || text.contains("[Events]")) parseAss(text) else parseCues(text)
        return if (cues.isEmpty()) "" else renderCues(cues)
    }
}
