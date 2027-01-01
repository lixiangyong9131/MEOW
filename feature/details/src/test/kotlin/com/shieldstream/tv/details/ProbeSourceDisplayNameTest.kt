package com.shieldstream.tv.details

import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Test

class ProbeSourceDisplayNameTest {

    private fun src(
        title: String,
        provider: String,
        fileName: String? = null,
    ) = StreamSource(
        id = "id",
        title = title,
        infoHash = "hash",
        fileIdx = null,
        magnet = "",
        quality = Quality.FHD_1080,
        hdrType = HdrType.SDR,
        sizeBytes = 0L,
        seeders = null,
        isCached = true,
        fileName = fileName,
        provider = provider,
    )

    @Test
    fun stripsMediaTitleFromCmsSourceName() {
        assertEquals(
            "电影天堂",
            probeSourceDisplayName(src("电影天堂 · 沙丘3", "CMS·电影天堂", fileName = "沙丘3"), "沙丘3"),
        )
    }

    @Test
    fun preservesLineTagWhenStrippingCmsMovieTitle() {
        assertEquals(
            "电影天堂 · m3u8",
            probeSourceDisplayName(src("电影天堂 · m3u8 · 沙丘3", "CMS·电影天堂", fileName = "沙丘3"), "沙丘3"),
        )
    }

    @Test
    fun fallsBackToProviderWhenTitleMatchesMovieName() {
        assertEquals(
            "iKun资源",
            probeSourceDisplayName(src("沙丘3", "CMS·iKun资源", fileName = "沙丘3"), "沙丘3"),
        )
    }

    @Test
    fun usesProviderForNonCmsSources() {
        assertEquals(
            "Torrentio",
            probeSourceDisplayName(src("Dune.2160p.REMUX", "Torrentio", fileName = "Dune.mkv"), "Dune"),
        )
    }
}
