package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeDistinctTitleTest {

    private fun episode(number: Int, title: String, season: Int = 1) = Episode(
        season = season,
        number = number,
        title = title,
        overview = "",
        stillUrl = null,
        runtimeMinutes = null,
    )

    @Test
    fun suppressesGenericPlaceholdersMatchingNumber() {
        assertNull(episode(15, "第15集").distinctTitle())
        assertNull(episode(15, "第 15 集").distinctTitle())
        assertNull(episode(15, "第015集").distinctTitle())
        assertNull(episode(15, "第1季第15集").distinctTitle())
        assertNull(episode(15, "EP15").distinctTitle())
        assertNull(episode(15, "ep. 015").distinctTitle())
        assertNull(episode(15, "S01E15").distinctTitle())
        assertNull(episode(15, "Episode 15").distinctTitle())
        assertNull(episode(15, "Episodio 15").distinctTitle())
        assertNull(episode(15, "1x15").distinctTitle())
        assertNull(episode(15, "15").distinctTitle())
        assertNull(episode(15, "   ").distinctTitle())
    }

    @Test
    fun stripsRedundantEpisodePrefixFromSubtitle() {
        assertEquals("决战", episode(15, "第15集 决战").distinctTitle())
        assertEquals("决战", episode(15, "第15集：决战").distinctTitle())
        assertEquals("Pilot", episode(15, "EP15 - Pilot").distinctTitle())
        assertEquals("Pilot", episode(15, "S01E15 · Pilot").distinctTitle())
    }

    @Test
    fun preservesRealTitlesAndMismatchedNumbers() {
        assertEquals("Pilot", episode(1, "Pilot").distinctTitle())
        assertEquals("第16集", episode(15, "第16集").distinctTitle())
        assertEquals("第16集 预告", episode(15, "第16集 预告").distinctTitle())
    }
}
