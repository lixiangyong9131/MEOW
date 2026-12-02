package com.shieldstream.tv.ui.component

import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadIndicatorTest {

    private fun download(
        id: String,
        itemId: String = "show1",
        type: MediaType = MediaType.TV,
        status: DownloadStatus,
        downloadedBytes: Long,
        totalBytes: Long = 100L,
        createdAt: Long = 1_000_000_000L,
    ) = Download(
        id = id,
        itemId = itemId,
        type = type,
        title = itemId,
        filePath = "/tmp/$id.mp4",
        sourceTitle = "CMS",
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        status = status,
        createdAt = createdAt,
    )

    @Test
    fun `empty list without preparing returns null`() {
        assertNull(downloadIndicatorState(emptyList()))
    }

    @Test
    fun `multiple active downloads report combined overall percentage`() {
        val state = downloadIndicatorState(
            listOf(
                download("s1_e1", itemId = "show1", status = DownloadStatus.RUNNING, downloadedBytes = 80L),
                download("m1", itemId = "movie1", type = MediaType.MOVIE, status = DownloadStatus.RUNNING, downloadedBytes = 20L),
                download("s1_e2", itemId = "show1", status = DownloadStatus.QUEUED, downloadedBytes = 0L),
                download("s1_e3", itemId = "show1", status = DownloadStatus.QUEUED, downloadedBytes = 0L),
            ),
        )!!
        assertEquals(4, state.active)
        assertEquals(25, state.percent)
        assertTrue(state.busy)
    }

    @Test
    fun `batch progress counts recently finished episodes of active show but ignores older finished items`() {
        val now = 2_000_000_000L
        val state = downloadIndicatorState(
            listOf(
                download("old_movie", itemId = "oldMovie", type = MediaType.MOVIE, status = DownloadStatus.DONE, downloadedBytes = 100L, createdAt = now - 3_600_000L),
                download("old_ep", itemId = "show1", status = DownloadStatus.DONE, downloadedBytes = 100L, createdAt = now - 3_600_000L),
                download("s1_e1", itemId = "show1", status = DownloadStatus.DONE, downloadedBytes = 100L, createdAt = now),
                download("s1_e2", itemId = "show1", status = DownloadStatus.RUNNING, downloadedBytes = 50L, createdAt = now + 1000L),
                download("s1_e3", itemId = "show1", status = DownloadStatus.QUEUED, downloadedBytes = 0L, createdAt = now + 2000L),
                download("s1_e4", itemId = "show1", status = DownloadStatus.QUEUED, downloadedBytes = 0L, createdAt = now + 3000L),
            ),
        )!!
        // Tracked batch: s1_e1 (100%) + s1_e2 (50%) + s1_e3 (0%) + s1_e4 (0%) = 150 / 4 = 37%
        assertEquals(3, state.active)
        assertEquals(37, state.percent)
        assertEquals(3, state.done)
        assertTrue(state.busy)
    }

    @Test
    fun `all completed switches busy off so completed cloud icon is shown`() {
        val state = downloadIndicatorState(
            listOf(
                download("m1", itemId = "movie1", type = MediaType.MOVIE, status = DownloadStatus.DONE, downloadedBytes = 100L),
                download("m2", itemId = "movie2", type = MediaType.MOVIE, status = DownloadStatus.DONE, downloadedBytes = 100L),
            ),
        )!!
        assertEquals(0, state.active)
        assertNull(state.percent)
        assertEquals(2, state.done)
        assertFalse(state.busy)
    }
}
