package dev.phantomwatch.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualityOrderTest {
    @Test
    fun defaultStartsWith1080p() {
        assertEquals(listOf(1080, 720, 1440, 2160, 0), qualityHeights(initialQualityOrder(0)))
        assertEquals(1080, qualityHeights(initialQualityOrder(0)).first())
    }

    @Test
    fun packsAndUnpacksRoundTrip() {
        val order = listOf(1, 3, 0, 2, 4)
        assertEquals(order, unpackQualityOrder(packQualityOrder(order)))
        assertEquals(defaultQualityOrder, unpackQualityOrder(packQualityOrder(defaultQualityOrder)))
    }

    @Test
    fun legacyChoiceMovesThatHeightToTheFront() {
        assertEquals(listOf(720, 1080, 1440, 2160, 0), qualityHeights(initialQualityOrder(1)))
        assertEquals(listOf(2160, 1080, 720, 1440, 0), qualityHeights(initialQualityOrder(4)))
    }

    @Test
    fun unreadableValuesFallBackToDefault() {
        assertNull(unpackQualityOrder(-1))
        assertNull(unpackQualityOrder(3))
        assertEquals(defaultQualityOrder, initialQualityOrder(-5))
        assertEquals(defaultQualityOrder, initialQualityOrder(99999))
    }
}
