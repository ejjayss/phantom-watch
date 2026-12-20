package dev.phantomwatch.data

// negative packs are base 32 over up to 6 ids (31 marks an empty slot), old positive packs are base 18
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

fun initialLanguageOrder(packed: Int, primary: Int): List<Int> {
    unpackLanguageOrder(packed)?.let { return it }
    val first = primary.coerceIn(0, Languages.codes.lastIndex)
    return if (first == 0) listOf(0) else listOf(first, 0)
}
