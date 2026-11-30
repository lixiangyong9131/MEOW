package com.shieldstream.tv.details

import com.shieldstream.tv.model.Episode
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailsEpisodeRangesTest {

    private fun fakeEpisode(number: Int, season: Int = 1) = Episode(
        season = season,
        number = number,
        title = "Ep $number",
        overview = "",
        stillUrl = null,
        runtimeMinutes = 24,
    )

    @Test
    fun `seasons up to 30 episodes stay in a single range`() {
        val episodes = (1..24).map(::fakeEpisode)
        val ranges = chunkEpisodeRanges(episodes)
        assertEquals(1, ranges.size)
        assertEquals("1-24", ranges.single().label)
        assertEquals(24, ranges.single().episodes.size)
    }

    @Test
    fun `long seasons split into 30-episode chunks in both ascending and descending order`() {
        val asc = (1..75).map(::fakeEpisode)
        val ascRanges = chunkEpisodeRanges(asc)
        assertEquals(listOf("1-30", "31-60", "61-75"), ascRanges.map { it.label })
        assertEquals(1, rangeIndexForEpisode(ascRanges, fakeEpisode(45)))
        assertEquals(2, rangeIndexForEpisode(ascRanges, fakeEpisode(75)))

        val desc = orderEpisodes(asc, descending = true)
        val descRanges = chunkEpisodeRanges(desc)
        assertEquals(listOf("75-46", "45-16", "15-1"), descRanges.map { it.label })
        assertEquals(2, rangeIndexForEpisode(descRanges, fakeEpisode(5)))
    }
}
