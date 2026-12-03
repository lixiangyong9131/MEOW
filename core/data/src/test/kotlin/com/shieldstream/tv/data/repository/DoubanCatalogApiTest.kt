package com.shieldstream.tv.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.shieldstream.tv.data.repository.streams.CmsStreams
import com.shieldstream.tv.network.api.DoubanApi
import com.shieldstream.tv.network.dto.DoubanAbstractDto
import com.shieldstream.tv.network.dto.DoubanAbstractSubjectDto
import com.shieldstream.tv.network.dto.DoubanRexxarCollectionItemDto
import com.shieldstream.tv.network.dto.DoubanRexxarCollectionResponseDto
import com.shieldstream.tv.network.dto.DoubanRexxarPicDto
import com.shieldstream.tv.network.dto.DoubanRexxarRatingDto
import com.shieldstream.tv.network.dto.DoubanRexxarRecommendResponseDto
import com.shieldstream.tv.network.dto.DoubanRexxarStatsDto
import com.shieldstream.tv.network.dto.DoubanRexxarSubjectDto
import com.shieldstream.tv.network.dto.DoubanSubjectDto
import com.shieldstream.tv.network.dto.DoubanSubjectsDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubanCatalogApiTest {

    @Test
    fun `lightweight item lookup skips extra calls while full details caches abstract and fetches Douban rating breakdown`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.abstract(any()) } returns DoubanAbstractDto(
            subject = DoubanAbstractSubjectDto(
                id = "123",
                title = "谷雨",
                rate = "8.5",
                types = listOf("剧情"),
                releaseYear = "2026",
            ),
        )
        coEvery { api.suggest(any()) } returns emptyList()
        coEvery { api.rexxarSubject(any()) } returns DoubanRexxarSubjectDto(
            title = "谷雨",
            rating = DoubanRexxarRatingDto(count = 38267, star_count = 3.5f, value = 7.3),
        )
        coEvery { api.rexxarRatingStats(any()) } returns DoubanRexxarStatsDto(
            stats = listOf(0.009f, 0.058f, 0.354f, 0.417f, 0.163f),
        )
        val cms = mockk<CmsStreams>()
        every { cms.rememberCredits(any(), any(), any()) } returns Unit
        val expectedHint = CmsStreams.MatchHint(year = 2026, isTv = true, isAnime = false)
        coEvery { cms.getDescription("谷雨", any()) } returns "简介内容"
        coEvery { cms.getEpisodes("谷雨", any()) } returns listOf(CmsStreams.EpisodeInfo(1, "第01集", "https://example.com/1.m3u8"))
        val prefsEditor = mockk<SharedPreferences.Editor>(relaxed = true) {
            every { putString(any(), any()) } returns this
        }
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getString(any(), any()) } returns null
            every { edit() } returns prefsEditor
        }
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns prefs
        }

        val catalogApi = DoubanCatalogApi(api, cms, context)

        // Lightweight lookup used by Continue Watching / My List / Up Next
        val light = catalogApi.tvDetails(123, "douban", append = "external_ids")
        assertEquals("谷雨", light.name)
        coVerify(exactly = 0) { cms.getDescription(any(), any()) }
        coVerify(exactly = 0) { cms.getEpisodes(any(), any()) }
        coVerify(exactly = 0) { api.rexxarSubject(any()) }

        // Full details lookup used by DetailsScreen
        val full = catalogApi.tvDetails(123, "douban", append = "images,external_ids,translations,aggregate_credits,videos")
        assertEquals("简介内容", full.overview)
        assertEquals(1, full.seasons.first().episode_count)
        assertEquals(38267, full.douban_rating?.voteCount)
        assertEquals(3.5f, full.douban_rating?.starCount)
        assertEquals(5, full.douban_rating?.starDistribution?.size)
        coVerify(exactly = 1) { cms.getDescription("谷雨", expectedHint) }
        coVerify(exactly = 1) { cms.getEpisodes("谷雨", expectedHint) }
        // Subject abstract was cached from the first call
        coVerify(exactly = 1) { api.abstract(any()) }
        coVerify(exactly = 1) { api.rexxarSubject("https://m.douban.com/rexxar/api/v2/tv/123") }
    }

    @Test
    fun `charts and genre discovery use distinct rexxar feeds and cache responses`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery {
            api.rexxarCollection(match { it.contains("movie_weekly_best") })
        } returns DoubanRexxarCollectionResponseDto(
            subjectCollectionItems = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "101",
                    title = "Weekly Film",
                    type = "movie",
                    cardSubtitle = "2026 / 剧情",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/weekly.jpg"),
                    rating = DoubanRexxarRatingDto(value = 8.9),
                ),
            ),
        )
        coEvery {
            api.rexxarCollection(match { it.contains("movie_hot_gaia") })
        } returns DoubanRexxarCollectionResponseDto(
            subjectCollectionItems = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "102",
                    title = "Hot Film",
                    type = "movie",
                    year = "2025",
                    cover = buildJsonObject { put("url", "https://img3.doubanio.com/hot.jpg") },
                    rating = DoubanRexxarRatingDto(value = 7.8),
                ),
            ),
        )
        coEvery {
            api.rexxarCollection(match { it.contains("movie_top250") })
        } returns DoubanRexxarCollectionResponseDto(
            subjectCollectionItems = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "1292052",
                    title = "肖申克的救赎",
                    type = "movie",
                    cardSubtitle = "1994 / 美国 / 剧情 犯罪",
                    coverUrl = "https://img3.doubanio.com/top250.jpg",
                    rating = DoubanRexxarRatingDto(value = 9.7),
                ),
            ),
        )
        coEvery {
            api.rexxarCollection(match { it.contains("tv_chinese_best_weekly") })
        } returns DoubanRexxarCollectionResponseDto(
            subjectCollectionItems = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "201",
                    title = "华语口碑剧",
                    type = "tv",
                    year = "2026",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/tvcn.jpg"),
                ),
            ),
        )
        coEvery {
            api.rexxarCollection(match { it.contains("tv_global_best_weekly") })
        } returns DoubanRexxarCollectionResponseDto(
            subjectCollectionItems = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "202",
                    title = "Global Hit",
                    type = "tv",
                    year = "2026",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/tvglobal.jpg"),
                ),
            ),
        )
        coEvery {
            api.rexxarRecommend(match { it.contains("/movie/recommend") && it.contains("%E6%83%8A%E6%82%9A") })
        } returns DoubanRexxarRecommendResponseDto(
            items = listOf(
                // Promo chart cards returned at position 0 must be filtered out.
                DoubanRexxarCollectionItemDto(id = "chart1", title = "高分榜", type = "chart", coverUrl = "https://img3.doubanio.com/c.jpg"),
                DoubanRexxarCollectionItemDto(
                    id = "301",
                    title = "釜山行",
                    type = "movie",
                    year = "2016",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/thriller.jpg"),
                    rating = DoubanRexxarRatingDto(value = 8.6),
                ),
            ),
        )
        val catalogApi = newCatalogApi(api)

        val topMovies = catalogApi.trendingMovies("douban", page = 1).results
        val topMoviesAgain = catalogApi.trendingMovies("douban", page = 1).results
        val popularMovies = catalogApi.popularMovies("douban", page = 1).results
        val top250 = catalogApi.topRatedMovies("douban", page = 1).results
        val weeklyTv = catalogApi.trendingTv("douban", page = 1).results
        val thrillers = catalogApi.discoverMovies("douban", genres = "53", page = 1).results

        assertEquals(listOf("Weekly Film"), topMovies.map { it.title })
        assertEquals("2026-01-01", topMovies.first().release_date)
        assertEquals(topMovies, topMoviesAgain)
        assertEquals(listOf("Hot Film"), popularMovies.map { it.title })
        assertEquals("https://img3.doubanio.com/hot.jpg", popularMovies.first().poster_path)
        assertEquals(listOf("肖申克的救赎"), top250.map { it.title })
        assertEquals("1994-01-01", top250.first().release_date)
        assertEquals(listOf("华语口碑剧", "Global Hit"), weeklyTv.map { it.name })
        assertEquals(listOf("釜山行"), thrillers.map { it.title })

        coVerify(exactly = 1) { api.rexxarCollection(match { it.contains("movie_weekly_best") }) }
    }

    @Test
    fun `falls back to legacy subjects search when rexxar fails`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.rexxarCollection(any()) } throws RuntimeException("rate limited")
        coEvery { api.rexxarRecommend(any()) } throws RuntimeException("rate limited")
        coEvery { api.subjects(type = "movie", tag = "热门", pageStart = 0) } returns DoubanSubjectsDto(
            subjects = listOf(DoubanSubjectDto(id = "555", title = "Fallback Movie", rate = "8.1", cover = "https://img3.doubanio.com/fb.jpg")),
        )
        val catalogApi = newCatalogApi(api)

        val movies = catalogApi.popularMovies("douban", page = 1).results

        assertTrue(movies.isNotEmpty())
        assertEquals("Fallback Movie", movies.first().title)
    }

    @Test
    fun `anime queries route to tv_animation collection and composite anime tags`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery {
            api.rexxarCollection(match { it.contains("tv_animation") })
        } returns DoubanRexxarCollectionResponseDto(
            subjectCollectionItems = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "701",
                    title = "药屋少女的呢喃 第三季",
                    type = "tv",
                    year = "2026",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/anime.jpg"),
                ),
            ),
        )
        coEvery {
            api.rexxarRecommend(match { it.contains("/tv/recommend") && it.contains("%E5%8A%A8%E7%94%BB%2C%E6%82%AC%E7%96%91") })
        } returns DoubanRexxarRecommendResponseDto(
            items = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "702",
                    title = "时光代理人 第三季",
                    type = "tv",
                    year = "2026",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/mystery.jpg"),
                ),
            ),
        )
        val catalogApi = newCatalogApi(api)

        val topAnime = catalogApi.discoverTvQuery("douban", mapOf("douban_collection" to "tv_animation", "page" to "1")).results
        val mysteryAnime = catalogApi.discoverTvQuery("douban", mapOf("douban_tags" to "动画,悬疑", "page" to "1")).results

        assertEquals(listOf("药屋少女的呢喃 第三季"), topAnime.map { it.name })
        assertEquals(listOf("时光代理人 第三季"), mysteryAnime.map { it.name })
    }

    @Test
    fun `explicit douban_tags category filter forwards sort modes U S R cleanly`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery {
            api.rexxarRecommend(match { it.contains("/tv/recommend") && it.contains("sort=S") })
        } returns DoubanRexxarRecommendResponseDto(
            items = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "801",
                    title = "高分悬疑剧",
                    type = "tv",
                    year = "2024",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/s.jpg"),
                ),
            ),
        )
        coEvery {
            api.rexxarRecommend(match { it.contains("/movie/recommend") && it.contains("sort=R") })
        } returns DoubanRexxarRecommendResponseDto(
            items = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "802",
                    title = "最新科幻片",
                    type = "movie",
                    year = "2026",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/r.jpg"),
                ),
            ),
        )
        val catalogApi = newCatalogApi(api)

        val topRatedTv = catalogApi.discoverTvQuery(
            "douban",
            mapOf("douban_tags" to "悬疑", "sort_by" to "vote_average.desc", "page" to "1"),
        ).results
        val latestMovies = catalogApi.discoverMovieQuery(
            "douban",
            mapOf("douban_tags" to "科幻", "sort_by" to "primary_release_date.desc", "page" to "1"),
        ).results

        assertEquals(listOf("高分悬疑剧"), topRatedTv.map { it.name })
        assertEquals(listOf("最新科幻片"), latestMovies.map { it.title })
    }

    @Test
    fun `getSeriesWorks merges rexxar and suggest for multi-season series and keeps single-season empty`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.rexxarSearch(match { it.contains("%E7%BB%9D%E5%91%BD%E6%AF%92%E5%B8%88") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto(
                subjects = com.shieldstream.tv.network.dto.DoubanRexxarSearchSubjectsDto(
                    items = listOf(
                        com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
                            targetType = "chart",
                            target = DoubanRexxarCollectionItemDto(id = "C1", title = "绝命毒师"),
                        ),
                        com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
                            targetType = "tv",
                            target = DoubanRexxarCollectionItemDto(
                                id = "6952149",
                                title = "绝命毒师  第五季",
                                year = "2012",
                                rating = DoubanRexxarRatingDto(value = 9.7),
                            ),
                        ),
                        com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
                            targetType = "tv",
                            target = DoubanRexxarCollectionItemDto(
                                id = "2373195",
                                title = "绝命毒师 第一季",
                                year = "2008",
                                coverUrl = "https://qnmob3-sign.doubanio.com/view/photo/large/public/p2886443948.jpg?imageView2/0/q/80/w/9999/h/120/format/jpg",
                                rating = DoubanRexxarRatingDto(value = 9.2),
                            ),
                        ),
                    ),
                ),
            )
        coEvery { api.rexxarSubject("https://m.douban.com/rexxar/api/v2/tv/2373195") } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSubjectDto(
                title = "绝命毒师 第一季",
                year = "2008",
                pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/view/photo/m_ratio_poster/public/p2886443948.jpg"),
                rating = DoubanRexxarRatingDto(value = 9.2),
            )
        coEvery { api.suggest("绝命毒师") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "4927382", title = "绝命毒师  第四季", year = "2011", episode = "13"),
        )
        coEvery { api.rexxarSearch(match { it.contains("%E6%BC%AB%E9%95%BF%E7%9A%84%E5%AD%A3%E8%8A%82") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto(
                subjects = com.shieldstream.tv.network.dto.DoubanRexxarSearchSubjectsDto(
                    items = listOf(
                        com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
                            targetType = "tv",
                            target = DoubanRexxarCollectionItemDto(id = "35588177", title = "漫长的季节", year = "2023"),
                        ),
                    ),
                ),
            )
        coEvery { api.suggest("漫长的季节") } returns emptyList()

        val catalogApi = newCatalogApi(api)
        val bb5 = com.shieldstream.tv.model.CatalogItem(
            id = "6952149",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "绝命毒师  第五季",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2012,
            rating = 9.7f,
        )
        val series = catalogApi.getSeriesWorks(bb5)
        assertEquals(listOf("2373195", "4927382", "6952149"), series.map { it.id })
        assertEquals(
            "https://img3.doubanio.com/view/photo/l_ratio_poster/public/p2886443948.jpg",
            series.first().posterUrl,
        )

        val singleShow = com.shieldstream.tv.model.CatalogItem(
            id = "35588177",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "漫长的季节",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2023,
            rating = 9.4f,
        )
        assertEquals(1, catalogApi.getSeriesWorks(singleShow).size)
    }

    @Test
    fun `getSeriesWorks parses ordinals above 10 and probes missing 10 and 11 seasons`() = runTest {
        val api = mockk<DoubanApi>()
        val baseEnc = "%E7%94%9F%E6%B4%BB%E5%A4%A7%E7%88%86%E7%82%B8"
        fun item(id: String, title: String, year: String) = com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
            targetType = "tv",
            target = DoubanRexxarCollectionItemDto(
                id = id,
                title = title,
                year = year,
                coverUrl = "https://img3.doubanio.com/$id.jpg",
                rating = DoubanRexxarRatingDto(value = 9.5),
            ),
        )
        coEvery { api.rexxarSearch(match { it.contains("q=$baseEnc&") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto(
                subjects = com.shieldstream.tv.network.dto.DoubanRexxarSearchSubjectsDto(
                    items = listOf(
                        item("1001", "生活大爆炸 第一季", "2007"),
                        item("1006", "生活大爆炸 第六季", "2012"),
                        item("1009", "生活大爆炸 第九季", "2015"),
                        item("1012", "生活大爆炸 第十二季", "2018"),
                    ),
                ),
            )
        coEvery { api.suggest("生活大爆炸") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "1004", title = "生活大爆炸 第四季", year = "2010", episode = "24", img = "https://img3.doubanio.com/1004.jpg"),
        )
        val missingMap = mapOf(
            "%E7%AC%AC%E4%BA%8C%E5%AD%A3" to item("1002", "生活大爆炸 第二季", "2008"),
            "%E7%AC%AC%E4%B8%89%E5%AD%A3" to item("1003", "生活大爆炸 第三季", "2009"),
            "%E7%AC%AC%E4%BA%94%E5%AD%A3" to item("1005", "生活大爆炸 第五季", "2011"),
            "%E7%AC%AC%E4%B8%83%E5%AD%A3" to item("1007", "生活大爆炸 第七季", "2013"),
            "%E7%AC%AC%E5%85%AB%E5%AD%A3" to item("1008", "生活大爆炸 第八季", "2014"),
            "%E7%AC%AC%E5%8D%81%E5%AD%A3" to item("1010", "生活大爆炸 第十季", "2016"),
            "%E7%AC%AC%E5%8D%81%E4%B8%80%E5%AD%A3" to item("1011", "生活大爆炸 第十一季", "2017"),
        )
        for ((token, dto) in missingMap) {
            coEvery { api.rexxarSearch(match { it.contains(token) }) } returns
                com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto(
                    subjects = com.shieldstream.tv.network.dto.DoubanRexxarSearchSubjectsDto(items = listOf(dto)),
                )
        }
        coEvery { api.rexxarSubject(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarSubjectDto(
            rating = DoubanRexxarRatingDto(value = 9.5),
        )

        val catalogApi = newCatalogApi(api)
        assertEquals(10, catalogApi.seriesSeasonOrdinal("生活大爆炸 第十季"))
        assertEquals(11, catalogApi.seriesSeasonOrdinal("生活大爆炸 第十一季"))
        assertEquals(12, catalogApi.seriesSeasonOrdinal("生活大爆炸 第十二季"))
        assertEquals(20, catalogApi.seriesSeasonOrdinal("测试剧 第二十季"))
        assertEquals(21, catalogApi.seriesSeasonOrdinal("测试剧 第二十一季"))

        val s1 = com.shieldstream.tv.model.CatalogItem(
            id = "1001",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "生活大爆炸 第一季",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2007,
            rating = 9.5f,
        )
        val series = catalogApi.getSeriesWorks(s1)
        assertEquals((1001..1012).map { it.toString() }, series.map { it.id })
    }

    @Test
    fun `getSeriesWorks falls back to suggest for missing gap seasons and handles typo or negative id`() = runTest {
        val api = mockk<DoubanApi>()
        val gotEnc = "%E6%9D%83%E5%8A%9B%E7%9A%84%E6%B8%B8%E6%88%8F"
        val typoEnc = "%E6%9D%83%E5%88%A9%E7%9A%84%E6%B8%B8%E6%88%8F"
        fun item(id: String, title: String, year: String) = com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
            targetType = "tv",
            target = DoubanRexxarCollectionItemDto(
                id = id,
                title = title,
                year = year,
                coverUrl = "https://img3.doubanio.com/$id.jpg",
                rating = DoubanRexxarRatingDto(value = 9.4),
            ),
        )
        val initialItems = listOf(
            item("2004", "权力的游戏 第四季", "2014"),
            item("2007", "权力的游戏 第七季", "2017"),
        )
        coEvery { api.rexxarSearch(match { it.contains("q=$gotEnc&") || it.contains("q=$typoEnc&") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto(
                subjects = com.shieldstream.tv.network.dto.DoubanRexxarSearchSubjectsDto(items = initialItems),
            )
        coEvery { api.suggest("权力的游戏") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "2001", title = "权力的游戏 第一季", year = "2011", episode = "10", img = "https://img3.doubanio.com/2001.jpg"),
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "2002", title = "权力的游戏 第二季", year = "2012", episode = "10", img = "https://img3.doubanio.com/2002.jpg"),
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "2008", title = "权力的游戏 第八季", year = "2019", episode = "6", img = "https://img3.doubanio.com/2008.jpg"),
        )
        coEvery { api.suggest("权利的游戏") } returns emptyList()
        // Gap probes: rexxarSearch returns S3 and S6, but returns empty for S5 (like live Douban),
        // so suggest("权力的游戏 第五季") must recover S5.
        coEvery { api.rexxarSearch(match { it.contains("%E7%AC%AC%E4%B8%89%E5%AD%A3") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto(
                subjects = com.shieldstream.tv.network.dto.DoubanRexxarSearchSubjectsDto(items = listOf(item("2003", "权力的游戏 第三季", "2013"))),
            )
        coEvery { api.rexxarSearch(match { it.contains("%E7%AC%AC%E4%BA%94%E5%AD%A3") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto()
        coEvery { api.suggest("权力的游戏 第五季") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "2005", title = "权力的游戏 第五季", year = "2015", episode = "10", img = "https://img3.doubanio.com/2005.jpg"),
        )
        coEvery { api.rexxarSearch(match { it.contains("%E7%AC%AC%E5%85%AD%E5%AD%A3") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto(
                subjects = com.shieldstream.tv.network.dto.DoubanRexxarSearchSubjectsDto(items = listOf(item("2006", "权力的游戏 第六季", "2016"))),
            )
        coEvery { api.rexxarSearch(match { it.contains("%E7%AC%AC%E4%B8%80%E5%AD%A3") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto()
        coEvery { api.suggest("权力的游戏 第一季") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "2001", title = "权力的游戏 第一季", year = "2011", episode = "10", img = "https://img3.doubanio.com/2001.jpg"),
        )
        coEvery { api.rexxarSearch(match { it.contains("%E7%AC%AC%E4%BA%8C%E5%AD%A3") || it.contains("%E7%AC%AC%E5%85%AB%E5%AD%A3") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto()
        coEvery { api.suggest("权力的游戏 第二季") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "2002", title = "权力的游戏 第二季", year = "2012", episode = "10", img = "https://img3.doubanio.com/2002.jpg"),
        )
        coEvery { api.suggest("权力的游戏 第八季") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "2008", title = "权力的游戏 第八季", year = "2019", episode = "6", img = "https://img3.doubanio.com/2008.jpg"),
        )
        coEvery { api.rexxarSubject(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarSubjectDto(
            rating = DoubanRexxarRatingDto(value = 9.4),
        )

        val catalogApi = newCatalogApi(api)
        val gotS1 = com.shieldstream.tv.model.CatalogItem(
            id = "2001",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "权力的游戏 第一季",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2011,
            rating = 9.4f,
        )
        assertEquals((2001..2008).map { it.toString() }, catalogApi.getSeriesWorks(gotS1).map { it.id })

        val cmsTypoS8 = com.shieldstream.tv.model.CatalogItem(
            id = "-999",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "权利的游戏 第八季",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2019,
            rating = null,
        )
        assertEquals((2001..2008).map { it.toString() }, catalogApi.getSeriesWorks(cmsTypoS8).map { it.id })
    }

    @Test
    fun `search and getSeriesWorks leverage rexxarWeixinSearch when rexxarSearch and suggest are sparse`() = runTest {
        val api = mockk<DoubanApi>()
        fun item(id: String, type: String, title: String, year: String, subtitle: String = "美国 / 喜剧 家庭") =
            com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
                targetType = type,
                target = DoubanRexxarCollectionItemDto(
                    id = id,
                    title = title,
                    year = year,
                    cardSubtitle = subtitle,
                    coverUrl = "https://img3.doubanio.com/$id.jpg",
                    rating = DoubanRexxarRatingDto(value = 9.5),
                ),
            )
        coEvery { api.suggest(any()) } returns emptyList()
        coEvery { api.rexxarSearch(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto()
        coEvery { api.rexxarWeixinSearch(match { it.contains("search/weixin") }) } returns
            com.shieldstream.tv.network.dto.DoubanRexxarWeixinSearchResponseDto(
                items = listOf(
                    item("3001", "tv", "摩登家庭 第一季", "2009"),
                    item("3010", "tv", "摩登家庭 第十季", "2018"),
                    item("3011", "tv", "摩登家庭 第十一季", "2019"),
                    // Unrelated 2002 Chinese homonym show that must not appear in Modern Family series works.
                    item("2373209", "tv", "摩登家庭", "2002", subtitle = "中国大陆 / 剧情 喜剧 爱情 家庭"),
                ),
            )
        coEvery { api.rexxarSubject(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarSubjectDto(
            rating = DoubanRexxarRatingDto(value = 9.6),
        )

        val catalogApi = newCatalogApi(api)
        val searchRes = catalogApi.search("ignored", "摩登家庭")
        assertEquals(listOf("3001", "3010", "3011", "2373209"), searchRes.results.map { it.id.toString() })

        val mf1 = com.shieldstream.tv.model.CatalogItem(
            id = "3001",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "摩登家庭 第一季",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2009,
            rating = 9.5f,
        )
        val works = catalogApi.getSeriesWorks(mf1)
        assertEquals(listOf("3001", "3010", "3011"), works.map { it.id })
    }

    @Test
    fun `lightweight tvDetails falls back to rexxar when abstract returns 403`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.abstract(any()) } throws IllegalStateException("HTTP 403")
        coEvery { api.rexxarSubject("https://m.douban.com/rexxar/api/v2/tv/2373195") } returns
            com.shieldstream.tv.network.dto.DoubanRexxarSubjectDto(
                title = "绝命毒师 第一季",
                year = "2008",
                genres = listOf("剧情", "犯罪"),
                pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/bb1.jpg"),
                rating = DoubanRexxarRatingDto(count = 1000, value = 9.2),
            )
        coEvery { api.rexxarRatingStats(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarStatsDto()

        val catalogApi = newCatalogApi(api)
        val detail = catalogApi.tvDetails(2373195, "douban", append = "external_ids")

        assertEquals("绝命毒师 第一季", detail.name)
        assertEquals("https://img3.doubanio.com/bb1.jpg", detail.poster_path)
    }

    @Test
    fun `search deduplicates calls, propagates kids genre_ids, and isolates CMS-only IDs`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.suggest("熊出没") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(
                id = "26357307",
                title = "熊出没",
                img = "https://img3.doubanio.com/boonie.jpg",
                episode = "104",
                year = "2012",
            ),
        )
        coEvery { api.rexxarSearch(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto()
        val cms = mockk<CmsStreams> {
            every { rememberCredits(any(), any(), any()) } returns Unit
            coEvery { searchTitles("熊出没") } returns listOf(
                CmsStreams.Hit(title = "熊出没", id = "10", type = "国产动漫", remarks = "全集"),
                CmsStreams.Hit(title = "熊出没奇幻短剧", id = "11", type = "短剧", remarks = "更新至10集", posterUrl = "https://cms.test/short.jpg"),
            )
            coEvery { getDescription("熊出没奇幻短剧", any()) } returns "CMS短剧简介"
            coEvery { getEpisodes("熊出没奇幻短剧", any()) } returns listOf(
                CmsStreams.EpisodeInfo(1, "第1集", "https://cms.test/1.m3u8"),
            )
        }
        val prefsEditor = mockk<SharedPreferences.Editor>(relaxed = true) {
            every { putString(any(), any()) } returns this
        }
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getString(any(), any()) } returns null
            every { edit() } returns prefsEditor
        }
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns prefs
        }
        val catalogApi = DoubanCatalogApi(api, cms, context)

        val first = catalogApi.search("douban", "熊出没")
        val second = catalogApi.search("douban", "熊出没")
        assertEquals(first, second)
        coVerify(exactly = 1) { api.suggest("熊出没") }
        coVerify(exactly = 1) { cms.searchTitles("熊出没") }

        val animeHit = first.results.first { (it.name ?: it.title) == "熊出没" }
        assertTrue(16 in animeHit.genre_ids)

        val cmsOnlyHit = first.results.first { (it.name ?: it.title) == "熊出没奇幻短剧" }
        assertTrue("Expected negative virtual ID for CMS-only hit", cmsOnlyHit.id < 0)
        assertEquals("https://cms.test/short.jpg", cmsOnlyHit.poster_path)

        val cmsDetails = catalogApi.tvDetails(cmsOnlyHit.id, "douban", append = "images,aggregate_credits")
        assertEquals("熊出没奇幻短剧", cmsDetails.name)
        assertEquals("CMS短剧简介", cmsDetails.overview)
        assertEquals(1, cmsDetails.seasons.single().episode_count)
        assertEquals(1, catalogApi.tvSeason(cmsOnlyHit.id, 1, "douban").episodes.size)
        coVerify(exactly = 0) { api.abstract(any()) }
        coVerify(exactly = 0) { api.rexxarSubject(any()) }
    }

    @Test
    fun `untagged top rated and latest sorts fall back to matching Douban charts`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.rexxarRecommend(any()) } returns DoubanRexxarRecommendResponseDto()
        coEvery { api.rexxarCollection(any()) } returns DoubanRexxarCollectionResponseDto()
        coEvery { api.subjects(type = "movie", tag = "豆瓣高分", pageStart = 0) } returns DoubanSubjectsDto(
            subjects = listOf(DoubanSubjectDto(id = "901", title = "Top Rated Fallback", cover = "https://img3.doubanio.com/top.jpg")),
        )
        coEvery { api.subjects(type = "movie", tag = "最新", pageStart = 0) } returns DoubanSubjectsDto(
            subjects = listOf(DoubanSubjectDto(id = "902", title = "Latest Fallback", cover = "https://img3.doubanio.com/new.jpg")),
        )
        val catalogApi = newCatalogApi(api)

        val topRated = catalogApi.discoverMovieQuery("douban", mapOf("douban_tags" to "", "sort_by" to "vote_average.desc", "page" to "1")).results
        val latest = catalogApi.discoverMovieQuery("douban", mapOf("douban_tags" to "", "sort_by" to "primary_release_date.desc", "page" to "1")).results

        assertEquals(listOf("Top Rated Fallback"), topRated.map { it.title })
        assertEquals(listOf("Latest Fallback"), latest.map { it.title })
    }

    @Test
    fun `search preserves Douban movie type despite same-title CMS series and skips noise hits`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.suggest("功夫") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(
                id = "1291543",
                title = "功夫",
                type = "movie",
                img = "https://img3.doubanio.com/kungfu2004.jpg",
                episode = "",
                year = "2004",
            ),
            com.shieldstream.tv.network.dto.DoubanSuggestDto(
                id = "3732699",
                title = "神话",
                type = "movie",
                img = "https://img3.doubanio.com/myth_tv.jpg",
                episode = "50",
                year = "2010",
            ),
        )
        coEvery { api.rexxarSearch(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarSearchResponseDto()
        val cms = mockk<CmsStreams> {
            every { rememberCredits(any(), any(), any()) } returns Unit
            coEvery { searchTitles("功夫") } returns listOf(
                CmsStreams.Hit(title = "石家庄功夫VS南通", id = "1", type = "足球", remarks = "正赛"),
                CmsStreams.Hit(title = "功夫", id = "17577", type = "欧美剧", remarks = "更新至13集"),
                CmsStreams.Hit(title = "功夫", id = "8892", type = "喜剧片", remarks = "HD国语"),
                CmsStreams.Hit(title = "神话", id = "200", type = "动作片", remarks = "HD"),
                CmsStreams.Hit(title = "神话", id = "201", type = "国产剧", remarks = "全50集", year = 2010),
            )
        }
        val prefsEditor = mockk<SharedPreferences.Editor>(relaxed = true) {
            every { putString(any(), any()) } returns this
        }
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getString(any(), any()) } returns null
            every { edit() } returns prefsEditor
        }
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns prefs
        }
        val catalogApi = DoubanCatalogApi(api, cms, context)

        val results = catalogApi.search("douban", "功夫").results

        val kungFu = results.first { it.id == 1291543 }
        assertEquals("movie", kungFu.media_type)
        assertEquals("2004", kungFu.release_date)
        assertTrue("喜剧片" in kungFu.genres)
        assertTrue("欧美剧" !in kungFu.genres)

        val mythTv = results.first { it.id == 3732699 }
        assertEquals("tv", mythTv.media_type)
        assertTrue("国产剧" in mythTv.genres)
        assertTrue("动作片" !in mythTv.genres)

        assertTrue(results.none { it.title == "石家庄功夫VS南通" || it.name == "石家庄功夫VS南通" })
    }

    @Test
    fun `variety query routes to tv_variety_show collection, maps comment to overview, and retries transient failures`() = runTest {
        val api = mockk<DoubanApi>()
        var attempts = 0
        coEvery {
            api.rexxarCollection(match { it.contains("tv_variety_show") })
        } answers {
            attempts++
            if (attempts == 1) throw java.io.IOException("transient timeout")
            DoubanRexxarCollectionResponseDto(
                subjectCollectionItems = listOf(
                    DoubanRexxarCollectionItemDto(
                        id = "37100984",
                        title = "后会友期",
                        type = "tv",
                        year = "2026",
                        comment = kotlinx.serialization.json.JsonPrimitive("几个好友的户外旅行真人秀"),
                        pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/variety.jpg"),
                    ),
                ),
            )
        }
        val catalogApi = newCatalogApi(api)
        val variety = catalogApi.discoverTvQuery(
            "douban",
            mapOf("douban_collection" to "tv_variety_show", "douban_tags" to "综艺", "page" to "1"),
        ).results
        assertEquals(2, attempts)
        assertEquals(listOf("后会友期"), variety.map { it.name })
        assertEquals(listOf("几个好友的户外旅行真人秀"), variety.map { it.overview })
    }

    @Test
    fun `rexxar item deserializes both string comment and nested object comment`() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val chartItem = json.decodeFromString<DoubanRexxarCollectionItemDto>(
            """{"id":"1","title":"综艺A","comment":"榜单字符串简介"}""",
        )
        val recommendItem = json.decodeFromString<DoubanRexxarCollectionItemDto>(
            """{"id":"2","title":"国漫B","comment":{"comment":"推荐对象短评","id":"99"}}""",
        )
        assertEquals("榜单字符串简介", chartItem.bestOverview())
        assertEquals("推荐对象短评", recommendItem.bestOverview())
    }

    @Test
    fun `getSeriesWorks recovers missing S3 via subjectSearchHtml when m douban returns 403 and suggest omits S3`() = runTest {
        val api = mockk<DoubanApi>()
        val http403 = retrofit2.HttpException(
            retrofit2.Response.error<Any>(
                403,
                okhttp3.ResponseBody.create(null, """{"msg":"need_login","code":103}"""),
            ),
        )
        coEvery { api.rexxarWeixinSearch(any()) } throws http403
        coEvery { api.rexxarSearch(any()) } throws http403
        coEvery { api.suggest("神探夏洛克") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "3986493", title = "神探夏洛克 第一季", year = "2010", episode = "3"),
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "6522269", title = "神探夏洛克  第二季", year = "2012", episode = "3"),
            com.shieldstream.tv.network.dto.DoubanSuggestDto(id = "25750923", title = "神探夏洛克 第四季", year = "2017", episode = "3"),
        )
        coEvery { api.suggest("神探夏洛克 第三季") } returns emptyList()
        val html = """
            <html><head><title>神探夏洛克</title></head><body><script>
            window.__DATA__ = {"count":15,"error_info":"","items":[
              {"id":3986493,"title":"神探夏洛克 第一季 Sherlock Season 1\u200e (2010)","cover_url":"https://img3.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg","abstract":"英国 / 剧情 / 悬疑 / 犯罪","rating":{"value":9.5},"labels":[{"text":"剧集"}],"more_url":"is_tv:'1'"},
              {"id":6522269,"title":"神探夏洛克  第二季 Sherlock Season 2\u200e (2012)","cover_url":"https://img3.doubanio.com/view/photo/s_ratio_poster/public/p2.jpg","abstract":"英国 / 剧情 / 悬疑 / 犯罪","rating":{"value":9.6},"labels":[{"text":"剧集"}],"more_url":"is_tv:'1'"},
              {"id":10455629,"title":"神探夏洛克 第三季 Sherlock Season 3\u200e (2014)","cover_url":"https://img3.doubanio.com/view/photo/s_ratio_poster/public/p3.jpg","abstract":"英国 / 剧情 / 悬疑 / 犯罪","rating":{"value":9.2},"labels":[{"text":"剧集"}],"more_url":"is_tv:'1'"},
              {"id":25750923,"title":"神探夏洛克 第四季 Sherlock Season 4\u200e (2017)","cover_url":"https://img3.doubanio.com/view/photo/s_ratio_poster/public/p4.jpg","abstract":"英国 / 剧情 / 悬疑 / 犯罪","rating":{"value":8.7},"labels":[{"text":"剧集"}],"more_url":"is_tv:'1'"}
            ]};
            </script></body></html>
        """.trimIndent()
        coEvery { api.subjectSearchHtml(match { it.contains("subject_search") }) } returns
            okhttp3.ResponseBody.create(null, html)

        val catalogApi = newCatalogApi(api)
        val s1 = com.shieldstream.tv.model.CatalogItem(
            id = "3986493",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "神探夏洛克 第一季",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2010,
            rating = 9.5f,
        )
        val works = catalogApi.getSeriesWorks(s1)
        assertEquals(listOf("3986493", "6522269", "10455629", "25750923"), works.map { it.id })
        assertEquals(
            "https://img3.doubanio.com/view/photo/l_ratio_poster/public/p3.jpg",
            works[2].posterUrl,
        )
        // Once wxJob hits 403, rexxarSearch must be cooled down and not hammered.
        io.mockk.coVerify(exactly = 0) { api.rexxarSearch(any()) }
    }

    @Test
    fun `getSeriesWorks throws instead of returning empty when all search endpoints are rate-limited`() = runTest {
        val api = mockk<DoubanApi>()
        val http403 = retrofit2.HttpException(
            retrofit2.Response.error<Any>(
                403,
                okhttp3.ResponseBody.create(null, """{"msg":"need_login","code":103}"""),
            ),
        )
        coEvery { api.rexxarWeixinSearch(any()) } throws http403
        coEvery { api.rexxarSearch(any()) } throws http403
        coEvery { api.suggest(any()) } returns emptyList()
        coEvery { api.subjectSearchHtml(any()) } returns
            okhttp3.ResponseBody.create(
                null,
                """<script>window.__DATA__ = {"count":15,"error_info":"搜索访问太频繁。","items":[]};</script>""",
            )

        val catalogApi = newCatalogApi(api)
        val item = com.shieldstream.tv.model.CatalogItem(
            id = "3986493",
            imdbId = null,
            type = com.shieldstream.tv.model.MediaType.TV,
            title = "神探夏洛克 第一季",
            overview = "",
            posterUrl = null,
            backdropUrl = null,
            year = 2010,
            rating = 9.5f,
        )
        var failed = false
        try {
            catalogApi.getSeriesWorks(item)
        } catch (_: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `decodes Douban Python bytes literals in feed titles, search, details, and series matching`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery {
            api.rexxarCollection(match { it.contains("tv_american") })
        } returns DoubanRexxarCollectionResponseDto(
            subjectCollectionItems = listOf(
                DoubanRexxarCollectionItemDto(
                    id = "2373195",
                    title = "绝命毒师 第b'\\xe4\\xb8\\x80'季",
                    type = "tv",
                    year = "2008",
                    cardSubtitle = "2008 / 美国 / 剧情 犯罪",
                    pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/bb1.jpg"),
                ),
            ),
        )
        coEvery { api.suggest("绝命毒师") } returns listOf(
            com.shieldstream.tv.network.dto.DoubanSuggestDto(
                id = "2373195",
                title = "绝命毒师 第b'\\xe4\\xb8\\x80'季",
                type = "tv",
                episode = "7",
                year = "2008",
                img = "https://img3.doubanio.com/bb1.jpg",
            ),
        )
        coEvery { api.rexxarWeixinSearch(any()) } returns com.shieldstream.tv.network.dto.DoubanRexxarWeixinSearchResponseDto(
            items = listOf(
                com.shieldstream.tv.network.dto.DoubanRexxarSearchItemDto(
                    targetType = "tv",
                    target = DoubanRexxarCollectionItemDto(
                        id = "6952149",
                        title = "绝命毒师  第b'\\xe4\\xba\\x94'季",
                        type = "tv",
                        year = "2012",
                        cardSubtitle = "2012 / 美国 / 剧情 犯罪",
                        pic = DoubanRexxarPicDto(large = "https://img3.doubanio.com/bb5.jpg"),
                    ),
                ),
            ),
        )
        coEvery { api.abstract(any()) } returns DoubanAbstractDto(
            subject = DoubanAbstractSubjectDto(
                id = "2373195",
                title = "绝命毒师 第b'\\xe4\\xb8\\x80'季 Breaking Bad Season 1\u200e (2008)",
                types = listOf("剧情", "犯罪"),
                releaseYear = "2008",
            ),
        )
        val cms = mockk<CmsStreams>(relaxed = true)
        coEvery { cms.searchTitles(any()) } returns emptyList()
        val prefsEditor = mockk<SharedPreferences.Editor>(relaxed = true) {
            every { putString(any(), any()) } returns this
        }
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getString(any(), any()) } returns null
            every { edit() } returns prefsEditor
        }
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns prefs
        }
        val catalogApi = DoubanCatalogApi(api, cms, context)

        val american = catalogApi.discoverTvQuery("douban", mapOf("with_origin_country" to "US"))
        assertEquals("绝命毒师 第一季", american.results.single().name)

        val searched = catalogApi.search("douban", "绝命毒师")
        assertEquals(listOf("绝命毒师 第一季", "绝命毒师  第五季"), searched.results.mapNotNull { it.name })

        val detail = catalogApi.tvDetails(2373195, "douban", append = "external_ids")
        assertEquals("绝命毒师 第一季 Breaking Bad Season 1", detail.name)
        assertEquals(1, catalogApi.seriesSeasonOrdinal(american.results.single().name))
    }

    @Test
    fun `falls back to rexxar actors and directors when subject_abstract fails`() = runTest {
        val api = mockk<DoubanApi>()
        coEvery { api.abstract(any()) } throws RuntimeException("HTTP 418")
        coEvery { api.suggest(any()) } returns emptyList()
        coEvery { api.rexxarSubject(any()) } returns DoubanRexxarSubjectDto(
            title = "肖申克的救赎",
            year = "1994",
            actors = listOf(
                buildJsonObject { put("name", "蒂姆·罗宾斯") },
                buildJsonObject { put("name", "摩根·弗里曼") },
            ),
            directors = listOf(
                buildJsonObject { put("name", "弗兰克·德拉邦特") },
            ),
        )
        coEvery { api.rexxarRatingStats(any()) } returns DoubanRexxarStatsDto()
        val catalogApi = newCatalogApi(api)

        val movie = catalogApi.movieDetails(1292052, "douban", append = "images,credits,videos")
        assertEquals(listOf("蒂姆·罗宾斯", "摩根·弗里曼"), movie.credits?.cast?.map { it.name })
        assertEquals(listOf("弗兰克·德拉邦特"), movie.credits?.crew?.map { it.name })
    }

    private fun newCatalogApi(api: DoubanApi): DoubanCatalogApi {
        val cms = mockk<CmsStreams>()
        every { cms.rememberCredits(any(), any(), any()) } returns Unit
        val prefsEditor = mockk<SharedPreferences.Editor>(relaxed = true) {
            every { putString(any(), any()) } returns this
        }
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getString(any(), any()) } returns null
            every { edit() } returns prefsEditor
        }
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns prefs
        }
        return DoubanCatalogApi(api, cms, context)
    }
}
