package dev.phantomwatch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoadableTest {
    @Test
    fun readyExposesValue() {
        assertEquals(7, Loadable.Ready(7).valueOrNull)
    }

    @Test
    fun loadingCarriesPreviousReadyValue() {
        val loading = Loadable.Ready(7).loading()
        assertEquals(7, loading.previous)
        assertEquals(7, loading.valueOrNull)
    }

    @Test
    fun errExposesNoValueButKeepsCause() {
        val err = Loadable.Err("boom")
        assertNull(err.valueOrNull)
        assertEquals("boom", err.cause)
        assertNull(err.loading().previous)
    }

    @Test
    fun reloadingFromLoadingKeepsPrevious() {
        val again = Loadable.Ready(3).loading().loading()
        assertTrue(again is Loadable.Loading)
        assertEquals(3, again.previous)
    }
}
