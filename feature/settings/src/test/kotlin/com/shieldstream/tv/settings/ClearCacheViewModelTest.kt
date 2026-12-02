package com.shieldstream.tv.settings

import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.shieldstream.tv.domain.CacheRepository
import com.shieldstream.tv.domain.CacheSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClearCacheViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val cacheRepository = mockk<CacheRepository>()
    private val memoryCache = mockk<MemoryCache>(relaxed = true)
    private val diskCache = mockk<DiskCache>(relaxed = true)
    private val imageLoader = mockk<ImageLoader> {
        every { memoryCache } returns this@ClearCacheViewModelTest.memoryCache
        every { diskCache } returns this@ClearCacheViewModelTest.diskCache
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @OptIn(ExperimentalCoilApi::class)
    @Test
    fun `clear resets coil caches, clears repository, and reports freed bytes`() = runTest {
        coEvery { cacheRepository.inspect() } returns CacheSummary(
            imageBytes = 5L * 1024 * 1024,
            catalogBytes = 2L * 1024 * 1024,
            otherBytes = 1024 * 1024L,
        )
        coEvery { cacheRepository.clear() } returns CacheSummary(0L, 0L, 0L)

        val vm = ClearCacheViewModel(cacheRepository, imageLoader, dispatcher)
        vm.refresh()
        advanceUntilIdle()
        assertEquals(8L * 1024 * 1024, vm.state.value.summary.totalBytes)

        vm.clear()
        advanceUntilIdle()

        verify(exactly = 1) { memoryCache.clear() }
        verify(exactly = 1) { diskCache.clear() }
        coVerify(exactly = 1) { cacheRepository.clear() }
        assertFalse(vm.state.value.clearing)
        assertEquals(0L, vm.state.value.summary.totalBytes)
        assertEquals(8L * 1024 * 1024, vm.state.value.freedBytes)
    }

    @Test
    fun `formatCacheBytes formats zero, KB, MB, and GB cleanly`() {
        assertEquals("0 MB", formatCacheBytes(0L))
        assertEquals("512.0 KB", formatCacheBytes(512L * 1024))
        assertEquals("12.5 MB", formatCacheBytes((12.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", formatCacheBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }
}
