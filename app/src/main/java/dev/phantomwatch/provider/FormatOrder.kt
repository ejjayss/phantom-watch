package dev.phantomwatch.provider

// emergency copy of pick order providers.js owns (__pwRank), only used
// when __pwSort round trip fails, both sides pinned by same fixture
internal object FormatOrder {
    fun sort(formats: List<VideoFormat>): List<VideoFormat> = formats.sortedWith(
        compareByDescending<VideoFormat> { if (it.height < 0) 0 else 1 }
            .thenBy { if (it.dub == null) 0 else 1 }
            .thenByDescending { if (it.enSubs) 1 else 0 }
            .thenByDescending { it.height }
            .thenByDescending { if (it.enSubs && it.enAudio) 1 else 0 }
            .thenBy { if (it.label.endsWith("-auto")) 1 else 0 }
            .thenByDescending { if (it.english) 1 else 0 },
    )
}
