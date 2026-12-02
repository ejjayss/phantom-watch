package dev.phantomwatch.ui

import dev.phantomwatch.data.Title
import kotlin.test.Test
import kotlin.test.assertEquals

class BrowseStateTest {
    @Test
    fun feedRoundTripKeepsChartTag() {
        val title = Title("1", "tv", "Show", null, null, null, null, null, "S1")
        assertEquals(title, feedTitle(titleJson(title)))
    }
}
