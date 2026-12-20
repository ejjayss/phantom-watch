package dev.phantomwatch.data

// five slots base 8 over ids 0=auto 1=720 2=1080 3=1440 4=2160, 1080p leads by default
val defaultQualityOrder = listOf(2, 1, 3, 4, 0)

private val qualityHeights = listOf(0, 720, 1080, 1440, 2160)
private const val QUALITY_COUNT = 5
private const val QUALITY_BASE = 8

fun packQualityOrder(order: List<Int>): Int {
    val slots = (order.filter { it in 0..4 }.distinct() + defaultQualityOrder).take(QUALITY_COUNT)
    return slots.fold(0) { acc, id -> acc * QUALITY_BASE + id }
}

fun unpackQualityOrder(packed: Int): List<Int>? {
    if (packed < 0) return null
    val slots = MutableList(QUALITY_COUNT) { 0 }
    var rest = packed
    for (i in QUALITY_COUNT - 1 downTo 0) {
        slots[i] = rest % QUALITY_BASE
        rest /= QUALITY_BASE
    }
    if (rest != 0) return null
    return slots.takeIf { it.toSet().size == QUALITY_COUNT && it.all { id -> id in 0..4 } }
}

// old builds stored a single 0..4 choice on the same key, anything unreadable falls back to 1080p first
fun initialQualityOrder(packed: Int): List<Int> {
    unpackQualityOrder(packed)?.let { return it }
    val legacy = if (packed in 1..4) packed else return defaultQualityOrder
    return listOf(legacy) + defaultQualityOrder.filter { it != legacy }
}

fun qualityHeights(order: List<Int>): List<Int> = order.map { qualityHeights.getOrElse(it) { 0 } }
