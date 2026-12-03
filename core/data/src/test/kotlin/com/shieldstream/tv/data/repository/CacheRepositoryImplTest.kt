package com.shieldstream.tv.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shieldstream.tv.domain.CatalogRepository
import dagger.Lazy
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CacheRepositoryImplTest {

    private lateinit var context: Context
    private lateinit var homeDiskCache: HomeDiskCache
    private lateinit var catalogRepository: CatalogRepository
    private lateinit var repo: CacheRepositoryImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.cacheDir.deleteRecursively()
        context.cacheDir.mkdirs()
        File(context.filesDir, "home_cache").deleteRecursively()
        File(context.filesDir, "profile_icons").deleteRecursively()
        homeDiskCache = HomeDiskCache(context)
        catalogRepository = mockk(relaxed = true)
        repo = CacheRepositoryImpl(
            context = context,
            homeDiskCache = homeDiskCache,
            catalogRepository = Lazy { catalogRepository },
        )
    }

    @Test
    fun `inspect reports sizes and clear deletes caches without touching user files`() = runTest {
        val imageFile = File(context.cacheDir, "image_cache/poster.bin").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(1200))
        }
        val subsFile = File(context.cacheDir, "subs/en.srt").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(400))
        }
        val updateFile = File(context.cacheDir, "updates/app.apk").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(800))
        }
        homeDiskCache.writeRows("home", emptyList())
        val profileFile = File(context.filesDir, "profile_icons/avatar.png").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(300))
        }

        val before = repo.inspect()
        assertEquals(1200L, before.imageBytes)
        assertEquals(1200L, before.otherBytes)
        assertTrue(before.catalogBytes > 0L)

        val after = repo.clear()
        assertFalse(subsFile.exists())
        assertFalse(updateFile.exists())
        assertEquals(0L, after.catalogBytes)
        assertEquals(0L, after.otherBytes)
        // image_cache is cleared via Coil's DiskCache.clear() in ViewModel; user files remain intact.
        assertTrue(imageFile.exists())
        assertTrue(profileFile.exists())
        verify(exactly = 1) { catalogRepository.invalidateHome() }
    }

    @Test
    fun `homeDiskCache decodes previously cached Python bytes literals on read`() {
        val corruptedRow = com.shieldstream.tv.model.CatalogRow(
            id = "t_american",
            title = "美剧",
            items = listOf(
                com.shieldstream.tv.model.CatalogItem(
                    id = "2373195",
                    imdbId = null,
                    type = com.shieldstream.tv.model.MediaType.TV,
                    title = "绝命毒师 第b'\\xe4\\xb8\\x80'季",
                    overview = "2008 / 美国 / 剧情",
                    posterUrl = "https://img3.doubanio.com/bb1.jpg",
                    backdropUrl = "https://img3.doubanio.com/bb1.jpg",
                    year = 2008,
                    rating = 9.7f,
                ),
            ),
        )
        homeDiskCache.writeRows("home_v6_TV_p1_ZH", listOf(corruptedRow))
        val loaded = homeDiskCache.readRows("home_v6_TV_p1_ZH")?.value.orEmpty()
        assertEquals("绝命毒师 第一季", loaded.single().items.single().title)
    }
}
