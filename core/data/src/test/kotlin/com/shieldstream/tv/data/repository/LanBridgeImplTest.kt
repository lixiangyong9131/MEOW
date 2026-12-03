package com.shieldstream.tv.data.repository

import android.content.Context
import com.shieldstream.tv.domain.LanCastRequest
import com.shieldstream.tv.domain.ManualSkipRepository
import com.shieldstream.tv.domain.MyListEntry
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CmsSource
import com.shieldstream.tv.model.CmsSources
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchProgress
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LanBridgeImplTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val clientSources = MutableStateFlow(CmsSources.DEFAULT_SOURCES)
    private val tvSources = MutableStateFlow(CmsSources.DEFAULT_SOURCES)

    private val clientMyListFlow = MutableStateFlow<List<MyListEntry>>(emptyList())
    private val tvMyListFlow = MutableStateFlow<List<MyListEntry>>(emptyList())

    private val clientProgressFlow = MutableStateFlow<Map<String, WatchProgress>>(emptyMap())
    private val tvProgressFlow = MutableStateFlow<Map<String, WatchProgress>>(emptyMap())

    private val clientSkipMap = linkedMapOf<String, ManualSkipRepository.Config>()
    private val tvSkipMap = linkedMapOf<String, ManualSkipRepository.Config>()

    private lateinit var tvBridge: LanBridgeImpl
    private lateinit var phoneBridge: LanBridgeImpl

    @Before
    fun setup() {
        tvBridge = createBridge(tvSources, tvMyListFlow, tvProgressFlow, tvSkipMap)
        phoneBridge = createBridge(clientSources, clientMyListFlow, clientProgressFlow, clientSkipMap)
    }

    @After
    fun tearDown() {
        tvBridge.stopReceiver()
        phoneBridge.stopReceiver()
    }

    @Test
    fun `normalizeEndpoint validates schemes, slashes, and ports`() {
        assertEquals("192.168.1.20:9527", LanBridgeImpl.normalizeEndpoint("http://192.168.1.20:9527/"))
        assertEquals("10.0.0.5:8080", LanBridgeImpl.normalizeEndpoint("  https://10.0.0.5:8080/api/info "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `normalizeEndpoint rejects missing port`() {
        LanBridgeImpl.normalizeEndpoint("192.168.1.20")
    }

    @Test
    fun `mergeWatchProgress keeps newer updatedAt entries only`() {
        val older = WatchProgress(positionMs = 10_000, durationMs = 60_000, updatedAt = 100L)
        val newer = WatchProgress(positionMs = 45_000, durationMs = 60_000, updatedAt = 500L)
        val newShow = WatchProgress(positionMs = 12_000, durationMs = 50_000, updatedAt = 300L)

        val updates = LanBridgeImpl.mergeWatchProgress(
            local = mapOf("movie:1" to newer, "movie:2" to older),
            remote = mapOf("movie:1" to older, "movie:2" to newer, "tv:9:1:2" to newShow),
        )

        assertEquals(2, updates.size)
        assertEquals(newer, updates["movie:2"])
        assertEquals(newShow, updates["tv:9:1:2"])
    }

    @Test
    fun `mergeCmsSources adds unknown custom urls without duplicating existing ones`() {
        val existing = CmsSources.DEFAULT_SOURCES
        val duplicateBuiltIn = CmsSource("x", "Dup", existing.first().url, enabled = true, builtIn = false)
        val freshCustom = CmsSources.createCustom("MyCms", "https://my.cms.org/api.php/provide/vod")!!

        val merged = LanBridgeImpl.mergeCmsSources(existing, listOf(duplicateBuiltIn, freshCustom))

        assertEquals(existing.size + 1, merged.size)
        assertEquals("https://my.cms.org/api.php/provide/vod", merged.first().url)
    }

    @Test
    fun `probe, cast, push sync, and pull sync work end-to-end over loopback HTTP`() = runBlocking {
        val tvEndpoint = tvBridge.startLoopbackForTest("LivingRoom TV", "1.0.13-carbon")

        // Probe device info
        val device = phoneBridge.probeDevice(tvEndpoint).getOrThrow()
        assertEquals("LivingRoom TV", device.name)
        assertEquals(tvEndpoint, device.endpoint)

        // Cast from phone to TV
        val castDeferred = async { tvBridge.incomingCasts.first() }
        val item = CatalogItem(
            id = "douban:12345",
            imdbId = null,
            type = MediaType.TV,
            title = "绝命毒师",
            overview = "Chemistry teacher...",
            posterUrl = null,
            backdropUrl = null,
            year = 2008,
            rating = 9.7f,
        )
        phoneBridge.castToDevice(
            endpoint = tvEndpoint,
            request = LanCastRequest(item = item, season = 2, episode = 3, playImmediately = true),
        ).getOrThrow()
        val received = castDeferred.await()
        assertEquals("douban:12345", received.item.id)
        assertEquals(2, received.season)
        assertEquals(3, received.episode)
        assertTrue(received.playImmediately)

        // Prepare phone state and push to TV
        val customCms = CmsSources.createCustom("PhoneCMS", "https://phone.cms.example/api.php/provide/vod")!!
        clientSources.value = listOf(customCms) + CmsSources.DEFAULT_SOURCES
        clientMyListFlow.value = listOf(MyListEntry(MediaType.TV, "douban:12345", addedAt = 1000L))
        clientProgressFlow.value = mapOf(
            "tv:douban:12345:2:3" to WatchProgress(120_000L, 2_700_000L, updatedAt = 2_000L, sourceId = "src1"),
        )
        clientSkipMap["douban:12345"] = ManualSkipRepository.Config(enabled = true, introSec = 85, outroSec = 110)

        val pushStats = phoneBridge.pushSyncToDevice(tvEndpoint).getOrThrow()
        assertEquals(1, pushStats.cmsSources)
        assertEquals(1, pushStats.myListItems)
        assertEquals(1, pushStats.watchEntries)
        assertEquals(1, pushStats.skipRules)
        assertTrue(tvSources.value.any { it.url == customCms.url })
        assertEquals(85, tvSkipMap["douban:12345"]?.introSec)

        // Add TV-only state and pull back to phone
        tvMyListFlow.value = tvMyListFlow.value + MyListEntry(MediaType.MOVIE, "douban:999", addedAt = 3_000L)
        val pullStats = phoneBridge.pullSyncFromDevice(tvEndpoint).getOrThrow()
        assertEquals(1, pullStats.myListItems)
        assertTrue(clientMyListFlow.value.any { it.id == "douban:999" })
    }

    private fun createBridge(
        sourcesFlow: MutableStateFlow<List<CmsSource>>,
        myListFlow: MutableStateFlow<List<MyListEntry>>,
        progressFlow: MutableStateFlow<Map<String, WatchProgress>>,
        skipMap: MutableMap<String, ManualSkipRepository.Config>,
    ): LanBridgeImpl {
        val context = mockk<Context>(relaxed = true)
        every { context.getSystemService(Context.NSD_SERVICE) } returns null

        val settings = mockk<SettingsRepository>(relaxed = true)
        every { settings.cmsSources } returns sourcesFlow
        coEvery { settings.setCmsSources(any()) } coAnswers { sourcesFlow.value = firstArg() }

        val myList = mockk<MyListRepository>(relaxed = true)
        every { myList.entries } returns myListFlow
        every { myList.importRemote(any(), any()) } answers {
            val added = firstArg<List<MyListEntry>>()
            myListFlow.value = (myListFlow.value + added).distinctBy { it.key }
        }

        val watchProgress = mockk<WatchProgressRepository>(relaxed = true)
        every { watchProgress.progress } returns progressFlow
        every { watchProgress.importRemote(any()) } answers {
            val incoming = firstArg<Map<String, WatchProgress>>()
            progressFlow.value = progressFlow.value + incoming
        }

        val manualSkip = mockk<ManualSkipRepository>(relaxed = true)
        coEvery { manualSkip.exportAll() } answers { skipMap.toMap() }
        coEvery { manualSkip.importAll(any()) } coAnswers {
            val incoming = firstArg<Map<String, ManualSkipRepository.Config>>()
            skipMap.putAll(incoming)
        }

        return LanBridgeImpl(
            context = context,
            settings = settings,
            myList = myList,
            watchProgress = watchProgress,
            manualSkip = manualSkip,
            baseClient = OkHttpClient(),
            json = json,
        )
    }
}
