package com.shieldstream.tv.media

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsAdFilterTest {

    @Test
    fun `removes mid-roll short discontinuity ad blocks from long VOD stream`() {
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-TARGETDURATION:7")
            appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
            appendLine("#EXT-X-MEDIA-SEQUENCE:0")
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(35) { idx ->
                appendLine("#EXTINF:4.000000,")
                appendLine("main_a_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            // Mid-roll ad splice (5 segments ~19.6s)
            listOf(4.866667, 3.333333, 5.6, 2.866667, 2.966667).forEachIndexed { idx, dur ->
                appendLine("#EXTINF:$dur,")
                appendLine("ad_mid_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(40) { idx ->
                appendLine("#EXTINF:4.040000,")
                appendLine("main_b_$idx.ts")
            }
            appendLine("#EXT-X-ENDLIST")
        }

        val res = HlsAdFilter.filter(playlist)

        assertEquals(5, res.strippedSegments)
        assertTrue(res.strippedSeconds > 19.0)
        assertFalse(res.content.contains("ad_mid_"))
        assertTrue(res.content.contains("main_a_0.ts"))
        assertTrue(res.content.contains("main_b_39.ts"))
        assertTrue(res.content.trimEnd().endsWith("#EXT-X-ENDLIST"))
        // Leading discontinuity is omitted; single discontinuity separates main_a and main_b
        assertEquals(1, res.content.lines().count { it == "#EXT-X-DISCONTINUITY" })
    }

    @Test
    fun `removes explicit ad url discontinuity block and pre-roll outlier`() {
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-TARGETDURATION:6")
            // Pre-roll short outlier
            repeat(3) { idx ->
                appendLine("#EXTINF:5.0,")
                appendLine("https://cdn.example.com/preroll_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(30) { idx ->
                appendLine("#EXTINF:4.0,")
                appendLine("https://cdn.example.com/movie/seg_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(2) { idx ->
                appendLine("#EXTINF:5.0,")
                appendLine("https://cdn.example.com/adjump/promo_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(30) { idx ->
                appendLine("#EXTINF:4.0,")
                appendLine("https://cdn.example.com/movie/seg2_$idx.ts")
            }
            appendLine("#EXT-X-ENDLIST")
        }

        val res = HlsAdFilter.filter(playlist)

        assertEquals(5, res.strippedSegments)
        assertFalse(res.content.contains("preroll_"))
        assertFalse(res.content.contains("/adjump/"))
        assertTrue(res.content.contains("seg_0.ts"))
        assertTrue(res.content.contains("seg2_29.ts"))
    }

    @Test
    fun `preserves frequent-discontinuity movie streams without false positives`() {
        // Real CMS providers (e.g. dyttplay) insert EXT-X-DISCONTINUITY every 5 segments of the movie itself.
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-TARGETDURATION:6")
            appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
            repeat(12) { blk ->
                if (blk > 0) appendLine("#EXT-X-DISCONTINUITY")
                repeat(5) { idx ->
                    appendLine("#EXTINF:4.0,")
                    appendLine("seg_${blk}_$idx.ts")
                }
            }
            appendLine("#EXT-X-ENDLIST")
        }

        val res = HlsAdFilter.filter(playlist)

        assertEquals(0, res.strippedSegments)
        assertEquals(playlist, res.content)
    }

    @Test
    fun `preserves EXT-X-KEY across stripped unencrypted ad block`() {
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-TARGETDURATION:6")
            appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"enc.key\"")
            repeat(28) { idx ->
                appendLine("#EXTINF:4.0,")
                appendLine("enc_a_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXT-X-KEY:METHOD=NONE")
            repeat(4) { idx ->
                appendLine("#EXTINF:4.0,")
                appendLine("clear_ad_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"enc.key\"")
            repeat(28) { idx ->
                appendLine("#EXTINF:4.0,")
                appendLine("enc_b_$idx.ts")
            }
            appendLine("#EXT-X-ENDLIST")
        }

        val res = HlsAdFilter.filter(playlist)

        assertEquals(4, res.strippedSegments)
        assertFalse(res.content.contains("clear_ad_"))
        assertFalse(res.content.contains("METHOD=NONE"))
        assertTrue(res.content.contains("#EXT-X-KEY:METHOD=AES-128,URI=\"enc.key\""))
    }

    @Test
    fun `leaves master playlist and live stream untouched`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1920x1080
            3000k/hls/mixed.m3u8
        """.trimIndent()
        val live = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-MEDIA-SEQUENCE:100")
            repeat(30) { appendLine("#EXTINF:4.0,\nseg_$it.ts") }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(3) { appendLine("#EXTINF:4.0,\nclip_$it.ts") }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(30) { appendLine("#EXTINF:4.0,\nseg2_$it.ts") }
        }

        assertEquals(0, HlsAdFilter.filter(master).strippedSegments)
        assertEquals(0, HlsAdFilter.filter(live).strippedSegments)
    }

    @Test
    fun `interceptor strips ads over http and respects disabled toggle`() {
        val m3u8 = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-TARGETDURATION:6")
            repeat(26) { appendLine("#EXTINF:4.0,\nm_$it.ts") }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(3) { appendLine("#EXTINF:4.0,\nad_$it.ts") }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(26) { appendLine("#EXTINF:4.0,\nm2_$it.ts") }
            appendLine("#EXT-X-ENDLIST")
        }
        val prevEnabled = HlsAdFilter.enabled
        try {
            val client = OkHttpClient.Builder()
                .addInterceptor(HlsAdFilterInterceptor())
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/vnd.apple.mpegurl")
                        .body(m3u8.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                        .build()
                }
                .build()

            HlsAdFilter.enabled = true
            val filteredBody = client.newCall(Request.Builder().url("https://cdn.example.com/video/index.m3u8").build())
                .execute().use { it.body!!.string() }
            assertFalse(filteredBody.contains("ad_0.ts"))

            HlsAdFilter.enabled = false
            val rawBody = client.newCall(Request.Builder().url("https://cdn.example.com/video/index.m3u8").build())
                .execute().use { it.body!!.string() }
            assertTrue(rawBody.contains("ad_0.ts"))
        } finally {
            HlsAdFilter.enabled = prevEnabled
        }
    }

    @Test
    fun `strips cross-directory ad blocks even when main video uses 20-segment discontinuity blocks`() {
        // Mirrors bfikuncdn/kkzycdn: main movie uses 20-segment (~40s) blocks, ads come from another path.
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
            repeat(4) { blk ->
                if (blk > 0) appendLine("#EXT-X-DISCONTINUITY")
                repeat(20) { idx ->
                    appendLine("#EXTINF:2.0,")
                    appendLine("https://kkzycdn.com:65/20221011/oSMvZWj9/2000kb/hls/m_${blk}_$idx.ts")
                }
            }
            appendLine("#EXT-X-DISCONTINUITY")
            listOf(3.0, 3.0, 5.0, 3.0, 3.0, 0.64).forEachIndexed { idx, dur ->
                appendLine("#EXTINF:$dur,")
                appendLine("https://kkzycdn.com:65/20261118/l3MGYv0m/10069kb/hls/ad_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(20) { idx ->
                appendLine("#EXTINF:2.0,")
                appendLine("https://kkzycdn.com:65/20221011/oSMvZWj9/2000kb/hls/m_tail_$idx.ts")
            }
            appendLine("#EXT-X-ENDLIST")
        }

        val res = HlsAdFilter.filter(playlist)
        assertEquals(6, res.strippedSegments)
        assertFalse(res.content.contains("20261118/l3MGYv0m"))
        assertTrue(res.content.contains("m_0_0.ts"))
        assertTrue(res.content.contains("m_tail_19.ts"))
    }

    @Test
    fun `strips fractional-tick ads in multi-discontinuity stream without stripping 5-seg video blocks`() {
        // Mirrors svip.dyttplay1 / vip.dytt-cinema: 5-seg 25fps blocks plus occasional 25-seg block,
        // with 29.97/30fps ads spliced in.
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
            // 15 normal 5-seg blocks (75 segments) + one merged 25-seg block + another 25-seg block later
            repeat(25) { idx ->
                appendLine("#EXTINF:4.00,")
                appendLine("main_a_$idx.ts")
            }
            repeat(12) { blk ->
                appendLine("#EXT-X-DISCONTINUITY")
                repeat(5) { idx ->
                    appendLine("#EXTINF:4.04,")
                    appendLine("chunk_${blk}_$idx.ts")
                }
            }
            // Injected 2-block casino ad with 30fps fractional ticks
            appendLine("#EXT-X-DISCONTINUITY")
            listOf(5.567, 2.933, 5.7).forEachIndexed { idx, dur ->
                appendLine("#EXTINF:$dur,")
                appendLine("ad_part1_$idx.ts")
            }
            appendLine("#EXT-X-DISCONTINUITY")
            listOf(3.333, 1.533).forEachIndexed { idx, dur ->
                appendLine("#EXTINF:$dur,")
                appendLine("ad_part2_$idx.ts")
            }
            repeat(10) { blk ->
                appendLine("#EXT-X-DISCONTINUITY")
                repeat(5) { idx ->
                    appendLine("#EXTINF:3.96,")
                    appendLine("tail_${blk}_$idx.ts")
                }
            }
            appendLine("#EXT-X-DISCONTINUITY")
            repeat(25) { idx ->
                appendLine("#EXTINF:4.00,")
                appendLine("main_end_$idx.ts")
            }
            appendLine("#EXT-X-ENDLIST")
        }

        val res = HlsAdFilter.filter(playlist)
        assertEquals(5, res.strippedSegments)
        assertFalse(res.content.contains("ad_part1_"))
        assertFalse(res.content.contains("ad_part2_"))
        assertTrue(res.content.contains("chunk_0_0.ts"))
        assertTrue(res.content.contains("tail_9_4.ts"))
    }
}
