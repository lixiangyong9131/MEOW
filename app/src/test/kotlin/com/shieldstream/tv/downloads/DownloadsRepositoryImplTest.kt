package com.shieldstream.tv.downloads

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import com.shieldstream.tv.domain.DownloadEnqueueResult
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.strings.Texts
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadsRepositoryImplTest {

    private lateinit var context: Context
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("downloads", Context.MODE_PRIVATE).edit().clear().commit()
        context.filesDir.resolve("Bambi descargas").deleteRecursively()
        context.getExternalFilesDirs(null).filterNotNull().forEach {
            File(it, "Bambi descargas").deleteRecursively()
        }
        mockkStatic(WorkManager::class)
        workManager = mockk(relaxed = true)
        every { WorkManager.getInstance(any()) } returns workManager
    }

    @After
    fun tearDown() {
        unmockkStatic(WorkManager::class)
    }

    @Test
    fun `concurrent first-time enqueue creates folder safely and starts all episodes`() {
        val repo = DownloadsRepositoryImpl(context, mockk<Texts>(relaxed = true))
        val targetFolder = File(repo.storageOptions().first().path)
        targetFolder.deleteRecursively()
        assertTrue(!targetFolder.exists())

        val count = 4
        val ready = CountDownLatch(count)
        val go = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(count)
        try {
            val futures = (1..count).map { ep ->
                pool.submit<DownloadEnqueueResult> {
                    ready.countDown()
                    go.await(5, TimeUnit.SECONDS)
                    repo.enqueue(
                        Download(
                            id = "2373195:1:$ep",
                            itemId = "2373195",
                            type = MediaType.TV,
                            title = "绝命毒师 第一季",
                            episodeLabel = "S01E0$ep",
                            season = 1,
                            episode = ep,
                            filePath = "绝命毒师 第一季 - S01E0$ep.m3u8",
                            sourceTitle = "CMS · 第0${ep}集",
                        ),
                        expectedBytes = 0L,
                    )
                }
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            go.countDown()
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(List(count) { DownloadEnqueueResult.Started }, results)
        } finally {
            pool.shutdownNow()
        }

        assertEquals(count, repo.downloads.value.size)
        verify(exactly = count) { workManager.enqueueUniqueWork(any(), any(), any<androidx.work.OneTimeWorkRequest>()) }
    }

    @Test
    fun `queued downloads sharing the same requested filename get distinct paths`() {
        val repo = DownloadsRepositoryImpl(context, mockk<Texts>(relaxed = true))
        val r1 = repo.enqueue(
            Download(
                id = "show:1:1",
                itemId = "show",
                type = MediaType.TV,
                title = "Show",
                season = 1,
                episode = 1,
                filePath = "Show.m3u8",
                sourceTitle = "src1",
            ),
            expectedBytes = 0L,
        )
        val r2 = repo.enqueue(
            Download(
                id = "show:1:2",
                itemId = "show",
                type = MediaType.TV,
                title = "Show",
                season = 1,
                episode = 2,
                filePath = "Show.m3u8",
                sourceTitle = "src2",
            ),
            expectedBytes = 0L,
        )
        assertEquals(DownloadEnqueueResult.Started, r1)
        assertEquals(DownloadEnqueueResult.Started, r2)
        val paths = repo.downloads.value.map { it.filePath }.toSet()
        assertEquals(2, paths.size)
    }
}
