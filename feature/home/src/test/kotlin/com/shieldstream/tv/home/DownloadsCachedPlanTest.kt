package com.shieldstream.tv.home

import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadsCachedPlanTest {

    private fun episodeDownload(season: Int, episode: Int, done: Boolean = true): Download = Download(
        id = "tv:100:$season:$episode",
        itemId = "100",
        type = MediaType.TV,
        title = "Breaking Bad",
        episodeLabel = "S%02dE%02d · Ep $episode".format(season, episode),
        season = season,
        episode = episode,
        filePath = "s${season}e${episode}.mkv",
        sourceTitle = "Local",
        status = if (done) DownloadStatus.DONE else DownloadStatus.QUEUED,
    )

    @Test
    fun `queues next cached episode and skips missing episodes`() {
        val e1 = episodeDownload(1, 1)
        val e2 = episodeDownload(1, 2)
        val e3NotDone = episodeDownload(1, 3, done = false)
        val e4 = episodeDownload(1, 4)
        val s2e1 = episodeDownload(2, 1)
        val all = listOf(s2e1, e4, e1, e3NotDone, e2)

        val planAfterE1 = buildCachedSeriesPlan(
            current = e1,
            allDownloads = all,
            hasLocalFile = { true },
            fallbackEpisodeTitle = { "第 $it 集" },
            fallbackSeasonName = { "第 $it 季" },
        )
        assertNotNull(planAfterE1)
        assertEquals(1, planAfterE1!!.next?.season)
        assertEquals(2, planAfterE1.next?.episode)
        assertEquals("S01E02 · Ep 2", planAfterE1.next?.label)
        assertEquals(listOf(1 to 1, 1 to 2, 1 to 4, 2 to 1), planAfterE1.seriesContext.episodes.map { it.season to it.number })

        val planAfterE2 = buildCachedSeriesPlan(
            current = e2,
            allDownloads = all,
            hasLocalFile = { true },
            fallbackEpisodeTitle = { "第 $it 集" },
            fallbackSeasonName = { "第 $it 季" },
        )
        assertEquals(1, planAfterE2!!.next?.season)
        assertEquals(4, planAfterE2.next?.episode)

        val planAfterE4 = buildCachedSeriesPlan(
            current = e4,
            allDownloads = all,
            hasLocalFile = { true },
            fallbackEpisodeTitle = { "第 $it 集" },
            fallbackSeasonName = { "第 $it 季" },
        )
        assertEquals(2, planAfterE4!!.next?.season)
        assertEquals(1, planAfterE4.next?.episode)

        val planAfterLast = buildCachedSeriesPlan(
            current = s2e1,
            allDownloads = all,
            hasLocalFile = { true },
            fallbackEpisodeTitle = { "第 $it 集" },
            fallbackSeasonName = { "第 $it 季" },
        )
        assertNull(planAfterLast!!.next)
    }

    @Test
    fun `returns null for movie download`() {
        val movie = Download(
            id = "movie:42",
            itemId = "42",
            type = MediaType.MOVIE,
            title = "Inception",
            filePath = "inception.mkv",
            sourceTitle = "Local",
            status = DownloadStatus.DONE,
        )
        val plan = buildCachedSeriesPlan(
            current = movie,
            allDownloads = listOf(movie),
            hasLocalFile = { true },
            fallbackEpisodeTitle = { "第 $it 集" },
            fallbackSeasonName = { "第 $it 季" },
        )
        assertNull(plan)
    }
}
