package dev.phantomwatch.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguageOrderTest {
    @Test
    fun packsAndUnpacksRoundTrip() {
        assertEquals(listOf(0), unpackLanguageOrder(packLanguageOrder(listOf(0))))
        assertEquals(listOf(0, 2, 5), unpackLanguageOrder(packLanguageOrder(listOf(0, 2, 5))))
        assertEquals(listOf(3, 0), unpackLanguageOrder(packLanguageOrder(listOf(3, 0))))
    }

    @Test
    fun invalidPacksFallBackToPrimaryThenEnglish() {
        assertNull(unpackLanguageOrder(0))
        assertEquals(listOf(0), initialLanguageOrder(0, 0))
        assertEquals(listOf(2, 0), initialLanguageOrder(0, 2))
        assertEquals(listOf(1, 0), unpackLanguageOrder(packLanguageOrder(listOf(1, 0))))
    }

    @Test
    fun storedOrderWinsOverLegacyPrimary() {
        assertEquals(listOf(0, 4), initialLanguageOrder(packLanguageOrder(listOf(0, 4)), 2))
    }

    @Test
    fun newLanguagesAboveOldPackerLimitRoundTrip() {
        val order = listOf(0, 17, 22, 12)
        assertEquals(order, unpackLanguageOrder(packLanguageOrder(order)))
        assertEquals(listOf(21, 0), initialLanguageOrder(0, 21))
    }

    @Test
    fun oldPositivePacksStillDecode() {
        var old = 0
        for (slot in listOf(0, 2, 17, 17, 17, 17)) old = old * 18 + slot
        assertEquals(listOf(0, 2), unpackLanguageOrder(old))
        assertEquals(listOf(0, 3), initialLanguageOrder(old.pack(listOf(0, 3)), 0))
    }

    private fun Int.pack(order: List<Int>): Int {
        val slots = (order.take(6) + List(6) { 17 }).take(6)
        return slots.fold(0) { acc, id -> acc * 18 + id }
    }
}
