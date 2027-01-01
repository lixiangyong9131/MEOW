package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PythonBytesDecoder
import com.shieldstream.tv.network.dto.TmdbImageDto
import com.shieldstream.tv.network.dto.TmdbImagesDto
import com.shieldstream.tv.network.dto.TmdbMovieDto
import com.shieldstream.tv.network.dto.TmdbSearchResultDto
import com.shieldstream.tv.network.dto.TmdbTvDto

internal object TmdbImages {
    private const val ROOT = "https://image.tmdb.org/t/p"

    // Direct sources (Douban) provide full URLs; pass them through. Upgrade Douban's
    // smaller poster variants to the large variant (l_ratio_poster / /view/subject/l/).
    private fun full(path: String): String? = if (path.startsWith("http"))
        path.replace("s_ratio_poster", "l_ratio_poster")
            .replace("m_ratio_poster", "l_ratio_poster")
            .replace("p_ratio_poster", "l_ratio_poster")
            .replace("q_ratio_poster", "l_ratio_poster")
            .replace("/view/subject/s/", "/view/subject/l/")
            .replace("/view/subject/m/", "/view/subject/l/")
    else null

    fun poster(path: String) = full(path) ?: "$ROOT/w342$path"
    fun backdrop(path: String) = full(path) ?: "$ROOT/w1280$path"
    fun still(path: String) = full(path) ?: "$ROOT/w300$path"
    fun profile(path: String) = full(path) ?: "$ROOT/w185$path"

    fun logo(images: TmdbImagesDto?, languageCode: String): String? {
        val best = images?.logos.orEmpty()
            .filter { it.file_path.isNotBlank() && !it.file_path.endsWith(".svg") }
            .sortedWith(
                compareBy<TmdbImageDto> {
                    when (it.iso_639_1) {
                        languageCode -> 0
                        "en" -> 1
                        null -> 2
                        else -> 3
                    }
                }.thenByDescending { it.vote_average },
            )
            .firstOrNull()
        return best?.let { "$ROOT/w500${it.file_path}" }
    }
}

internal fun TmdbMovieDto.toCatalogItem() = CatalogItem(
    id = id.toString(),
    imdbId = null,
    type = MediaType.MOVIE,
    title = PythonBytesDecoder.decode(title),
    overview = PythonBytesDecoder.decode(overview),
    posterUrl = poster_path?.let(TmdbImages::poster),
    backdropUrl = backdrop_path?.let(TmdbImages::backdrop),
    year = release_date?.take(4)?.toIntOrNull(),
    rating = vote_average.toFloat(),
    genres = genres.map(PythonBytesDecoder::decode),
)

internal fun TmdbTvDto.toCatalogItem() = CatalogItem(
    id = id.toString(),
    imdbId = null,
    type = MediaType.TV,
    title = PythonBytesDecoder.decode(name),
    overview = PythonBytesDecoder.decode(overview),
    posterUrl = poster_path?.let(TmdbImages::poster),
    backdropUrl = backdrop_path?.let(TmdbImages::backdrop),
    year = first_air_date?.take(4)?.toIntOrNull(),
    rating = vote_average.toFloat(),
    genres = genres.map(PythonBytesDecoder::decode),
)

internal fun TmdbSearchResultDto.toCatalogItemOrNull(): CatalogItem? {
    val type = when (media_type) {
        "movie" -> MediaType.MOVIE
        "tv" -> MediaType.TV
        else -> return null
    }
    return CatalogItem(
        id = id.toString(),
        imdbId = null,
        type = type,
        title = PythonBytesDecoder.decode(title ?: name ?: ""),
        overview = PythonBytesDecoder.decode(overview),
        posterUrl = poster_path?.let(TmdbImages::poster),
        backdropUrl = backdrop_path?.let(TmdbImages::backdrop),
        year = (release_date ?: first_air_date)?.take(4)?.toIntOrNull(),
        rating = vote_average.toFloat(),
        genres = genres.map(PythonBytesDecoder::decode),
    )
}
