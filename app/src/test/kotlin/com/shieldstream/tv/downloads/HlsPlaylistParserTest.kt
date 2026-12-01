package com.shieldstream.tv.downloads

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistParserTest {

    @Test
    fun `detects hls urls and content types accurately`() {
        assertTrue(HlsPlaylistParser.looksLikeHlsUrl("https://cdn.test/v1/index.m3u8?token=abc"))
        assertTrue(HlsPlaylistParser.looksLikeHlsUrl("https://cdn.test/v1/INDEX.M3U8"))
        assertFalse(HlsPlaylistParser.looksLikeHlsUrl("https://cdn.test/v1/movie.mp4"))

        assertTrue(HlsPlaylistParser.isHlsContentType("application/vnd.apple.mpegurl; charset=utf-8"))
        assertTrue(HlsPlaylistParser.isHlsContentType("application/x-mpegURL"))
        assertFalse(HlsPlaylistParser.isHlsContentType("video/mp4"))
    }

    @Test
    fun `picks highest bandwidth variant from master playlist`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480
            low/prog.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080
            https://edge.test/1080p/prog.m3u8?k=1
            #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720
            mid/prog.m3u8
        """.trimIndent()

        val chosen = HlsPlaylistParser.pickVariantUrl(master, "https://cdn.test/master.m3u8".toHttpUrl())
        assertEquals("https://edge.test/1080p/prog.m3u8?k=1", chosen.toString())
    }

    @Test
    fun `rewrites keys maps and segments to relative local folder`() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-KEY:METHOD=AES-128,URI="https://keys.test/enc.key"
            #EXTINF:5.0,
            seg1.ts?token=a
            #EXTINF:5.0,
            /abs/seg2.ts
        """.trimIndent()

        val parsed = HlsPlaylistParser.parseMediaPlaylist(
            playlist = playlist,
            baseUrl = "https://cdn.test/hls/v1/index.m3u8".toHttpUrl(),
            segmentDirName = "Movie_hls",
        )

        assertEquals(4, parsed.assets.size)
        assertEquals("https://cdn.test/hls/v1/init.mp4", parsed.assets[0].url)
        assertEquals("aux_000.mp4", parsed.assets[0].fileName)
        assertEquals("https://keys.test/enc.key", parsed.assets[1].url)
        assertEquals("aux_001.key", parsed.assets[1].fileName)
        assertEquals("https://cdn.test/hls/v1/seg1.ts?token=a", parsed.assets[2].url)
        assertEquals("seg_00000.ts", parsed.assets[2].fileName)
        assertEquals("https://cdn.test/abs/seg2.ts", parsed.assets[3].url)
        assertEquals("seg_00001.ts", parsed.assets[3].fileName)

        assertTrue(parsed.rewrittenPlaylist.contains("""#EXT-X-MAP:URI="Movie_hls/aux_000.mp4""""))
        assertTrue(parsed.rewrittenPlaylist.contains("""#EXT-X-KEY:METHOD=AES-128,URI="Movie_hls/aux_001.key""""))
        assertTrue(parsed.rewrittenPlaylist.contains("Movie_hls/seg_00000.ts"))
        assertTrue(parsed.rewrittenPlaylist.contains("Movie_hls/seg_00001.ts"))
        assertTrue(parsed.rewrittenPlaylist.trimEnd().endsWith("#EXT-X-ENDLIST"))
    }
}
