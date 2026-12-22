package dev.phantomwatch.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentEngineTest {
    @Test
    fun healthyStatusCarriesNullError() {
        val json = """{"file_id":2,"file_len":1000,"file_have_bytes":250,"download_speed_bps":4096,
            "peers":3,"error":null,"state":"live"}"""
        val st = TorrentEngine.parseStatus(json)
        assertNotNull(st)
        assertEquals(0.25f, st!!.frac!!, 0.001f)
        assertEquals(4096L, st.downloadBps)
        assertEquals(3, st.peers)
        assertEquals(250L, st.haveBytes)
        assertEquals(1000L, st.fileLen)
    }

    @Test
    fun engineErrorHasNoStatus() {
        assertNull(TorrentEngine.parseStatus("""{"error":"not started"}"""))
        assertNull(TorrentEngine.parseStatus("""{"error":"lock"}"""))
    }

    @Test
    fun fracFallsBackToDownloadFrac() {
        val st = TorrentEngine.parseStatus("""{"error":null,"download_frac":0.5}""")
        assertEquals(0.5f, st!!.frac!!, 0.001f)
    }
}
