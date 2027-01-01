package dev.phantomwatch.data

// negative packs are base 32 over up to 6 ids (31 marks empty slot), old positive packs are base 18
private const val SLOTS = 6
private const val OLD_BASE = 18
private const val OLD_EMPTY = 17
private const val NEW_BASE = 32
private const val NEW_EMPTY = 31

fun packLanguageOrder(order: List<Int>): Int {
    val ids = order.filter { it in 0 until NEW_EMPTY }.distinct().take(SLOTS)
    val slots = ids + List(SLOTS - ids.size) { NEW_EMPTY }
    val raw = slots.fold(0) { acc, id -> acc * NEW_BASE + id }
    return -(raw + 1)
}

fun unpackLanguageOrder(packed: Int): List<Int>? =
    if (packed < 0) unpackV2(-packed - 1) else unpackV1(packed)

private fun unpackV1(packed: Int): List<Int>? {
    val slots = MutableList(SLOTS) { OLD_EMPTY }
    var rest = packed
    for (i in SLOTS - 1 downTo 0) {
        slots[i] = rest % OLD_BASE
        rest /= OLD_BASE
    }
    if (rest != 0) return null
    return validOrder(slots, OLD_EMPTY, OLD_BASE - 1)
}

private fun unpackV2(raw: Int): List<Int>? {
    val slots = MutableList(SLOTS) { NEW_EMPTY }
    var rest = raw
    for (i in SLOTS - 1 downTo 0) {
        slots[i] = rest % NEW_BASE
        rest /= NEW_BASE
    }
    if (rest != 0) return null
    return validOrder(slots, NEW_EMPTY, NEW_EMPTY - 1)
}

private fun validOrder(slots: List<Int>, empty: Int, maxId: Int): List<Int>? {
    val out = mutableListOf<Int>()
    var seenEmpty = false
    for (slot in slots) {
        if (slot == empty) {
            seenEmpty = true
            continue
        }
        if (seenEmpty || slot > maxId || slot in out) return null
        out += slot
    }
    return out.takeIf { it.isNotEmpty() && 0 in it }
}

fun localeLanguageIndex(tag: String): Int? =
    Languages.codes.indexOf(if (tag.substringBefore('-').lowercase() == "fil") "tl" else tag.substringBefore('-').lowercase())
        .takeIf { it >= 0 }

// the language the app is being read in comes first, english only backs it up
fun initialLanguageOrder(packed: Int, primary: Int, region: Int? = null, locale: Int? = null): List<Int> {
    unpackLanguageOrder(packed)?.let { return it }
    val first = primary.coerceIn(0, Languages.codes.lastIndex)
    if (first != 0) return listOf(first, 0)
    val spoken = locale?.takeIf { it != 0 }
    if (spoken != null) {
        val hint = region?.takeIf { it != 0 && it != spoken }
        return if (hint != null) listOf(spoken, 0, hint) else listOf(spoken, 0)
    }
    val hint = region?.takeIf { it != 0 }
    return if (hint != null) listOf(0, hint) else listOf(0)
}

// content language for a country: index into Languages.codes, not the ui locale in AppLanguages
fun regionLanguageIndex(country: String): Int? = when (country.uppercase()) {
    "PH" -> "tl"
    "FR" -> "fr"
    "ES" -> "es"
    "DE" -> "de"
    "IT" -> "it"
    "PT", "BR" -> "pt"
    "JP" -> "ja"
    "KR" -> "ko"
    "CN", "TW", "HK" -> "zh"
    "ID" -> "id"
    "IN" -> "hi"
    "TH" -> "th"
    "VN" -> "vi"
    "TR" -> "tr"
    "MY" -> "ms"
    "RU" -> "ru"
    "SA", "AE", "EG" -> "ar"
    "NL" -> "nl"
    "PL" -> "pl"
    else -> null
}.let { lang -> lang?.let { Languages.codes.indexOf(it) }?.takeIf { it >= 0 } }
