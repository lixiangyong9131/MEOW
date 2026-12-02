package com.shieldstream.tv.downloads

import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory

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

    @Test
    fun `hls downloader retries transient segment IO failure and preserves existing segments`() = runTest {
        val dir = createTempDirectory("hls_dl_test").toFile()
        try {
            val playlistUrl = "https://cdn.test/v1/index.m3u8"
            val seg1Attempts = AtomicInteger(0)
            val seg0Attempts = AtomicInteger(0)
            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    when {
                        url == playlistUrl -> Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """
                                #EXTM3U
                                #EXT-X-TARGETDURATION:6
                                #EXTINF:5.0,
                                seg0.ts
                                #EXTINF:5.0,
                                seg1.ts
                                #EXT-X-ENDLIST
                                """.trimIndent().toResponseBody("application/vnd.apple.mpegurl".toMediaType()),
                            )
                            .build()
                        url.endsWith("seg0.ts") -> {
                            seg0Attempts.incrementAndGet()
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body("seg0data".toResponseBody("video/mp2t".toMediaType()))
                                .build()
                        }
                        url.endsWith("seg1.ts") -> {
                            if (seg1Attempts.incrementAndGet() == 1) {
                                throw IOException("transient reset")
                            }
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body("seg1data".toResponseBody("video/mp2t".toMediaType()))
                                .build()
                        }
                        else -> error("Unexpected URL: $url")
                    }
                }
                .build()

            val m3u8File = File(dir, "ep1.m3u8")
            val segDir = HlsPlaylistParser.segmentDirFor(m3u8File)
            segDir.mkdirs()
            // Pre-existing segment should be reused without re-fetching.
            File(segDir, "seg_00000.ts").writeText("cached0")

            val downloader = HlsDownloader(
                client = client,
                userAgent = "TestAgent",
                isStopped = { false },
                onProgress = { _, _ -> },
            )
            val totalBytes = downloader.download(playlistUrl, m3u8File)
            assertEquals(0, seg0Attempts.get())
            assertEquals(2, seg1Attempts.get())
            assertEquals("seg1data", File(segDir, "seg_00001.ts").readText())
            assertTrue(totalBytes > 0L)
        } finally {
            dir.deleteRecursively()
        }
    }
}
