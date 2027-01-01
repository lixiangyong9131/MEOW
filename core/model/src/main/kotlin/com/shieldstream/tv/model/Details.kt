package com.shieldstream.tv.model

data class CatalogDetails(
    val item: CatalogItem,
    val originalTitle: String? = null,
    val logoUrl: String? = null,
    val runtimeMinutes: Int? = null,
    val genres: List<String> = emptyList(),
    val tagline: String? = null,
    val seasons: List<Season> = emptyList(),
    val latestEpisode: Episode? = null,
    val nextEpisode: Episode? = null,
    /** Reparto principal, en el orden de TMDB. */
    val cast: List<Person> = emptyList(),
    /** Dirección (películas) o creadores (series). */
    val directors: List<Person> = emptyList(),
    /** Vídeo de YouTube elegido como tráiler (ver [Trailers.pick]). */
    val trailerKey: String? = null,
    /** Todos los tráileres por orden de preferencia (el primero es [trailerKey]). */
    val trailerKeys: List<String> = emptyList(),
    /** Saga a la que pertenece la película, si TMDB la agrupa en una colección. */
    val collection: CollectionRef? = null,
    val doubanRating: DoubanRatingInfo? = null,
)

data class DoubanRatingInfo(
    val score: Float,
    val starCount: Float,
    val voteCount: Int,
    /** Five ratios ordered 1-star through 5-star, matching Douban's rating stats array. */
    val starDistribution: List<Float> = emptyList(),
)

data class Person(
    val id: Int,
    val name: String,
    val role: String? = null,
    val photoUrl: String? = null,
)

data class CollectionRef(val id: Int, val name: String)

data class CollectionDetails(
    val id: Int,
    val name: String,
    val overview: String,
    val backdropUrl: String?,
    /** Películas de la saga por orden de estreno. */
    val parts: List<CatalogItem>,
)

data class PersonDetails(
    val person: Person,
    val biography: String,
    val department: String?,
    val birthday: String?,
    val placeOfBirth: String?,
    /** Lo más conocido primero; sin duplicados. */
    val knownFor: List<CatalogItem>,
)

data class VideoInfo(
    val key: String,
    val site: String,
    val type: String,
    val official: Boolean,
    val language: String?,
)

object Trailers {
    private val TYPE_ORDER = listOf("Trailer", "Teaser")

    /**
     * Elige el tráiler a enseñar: solo YouTube; primero tráileres y luego teasers; dentro de eso, primero en el
     * idioma de la interfaz, luego en inglés; y los oficiales antes que los demás.
     */
    fun pick(videos: List<VideoInfo>, language: String): String? = rank(videos, language).firstOrNull()

    /**
     * Todos los candidatos en ese orden: algunos tráileres no dejan verse incrustados (lo decide quien los sube) y
     * entonces se prueba el siguiente.
     */
    fun rank(videos: List<VideoInfo>, language: String): List<String> = videos
        .filter { it.site.equals("YouTube", ignoreCase = true) && it.key.isNotBlank() && it.type in TYPE_ORDER }
        .sortedWith(
            compareBy<VideoInfo> { when (it.language) { language -> 0; "en" -> 1; else -> 2 } }
                .thenBy { TYPE_ORDER.indexOf(it.type) }
                .thenBy { if (it.official) 0 else 1 },
        )
        .map { it.key }
        .distinct()
}

data class Season(
    val number: Int,
    val name: String,
    val episodeCount: Int,
)

data class Episode(
    val season: Int,
    val number: Int,
    val title: String,
    val overview: String,
    val stillUrl: String?,
    val runtimeMinutes: Int?,
    val airDate: String? = null,
) {
    /**
     * Returns the episode title only when it adds information beyond the episode number.
     * Strips redundant prefixes such as "第15集 决战" -> "决战" and suppresses generic
     * placeholders like "第15集" / "EP15" / "S01E15" / "15" -> null.
     */
    fun distinctTitle(): String? {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return null
        for (pattern in GENERIC_EPISODE_PATTERNS) {
            val match = pattern.matchEntire(trimmed)
            if (match != null) {
                val parsed = match.groupValues[1].toIntOrNull()
                if (parsed == number) return null
            }
        }
        val prefixMatch = EPISODE_PREFIX_PATTERN.matchEntire(trimmed)
        if (prefixMatch != null) {
            val parsed = (prefixMatch.groupValues[1].ifEmpty { prefixMatch.groupValues[2] }).toIntOrNull()
            if (parsed == number) {
                return prefixMatch.groupValues[3].trim().takeIf { it.isNotEmpty() }
            }
        }
        return trimmed
    }

    private companion object {
        val GENERIC_EPISODE_PATTERNS = listOf(
            Regex("""^(?:第\s*\d+\s*季\s*)?第\s*0*(\d+)\s*[集话期回]$"""),
            Regex("""^(?:S\s*\d+\s*[-_.\s]*)?(?:EP?|Episode|Episodio)\.?\s*0*(\d+)$""", RegexOption.IGNORE_CASE),
            Regex("""^\d+\s*[xX]\s*0*(\d+)$"""),
            Regex("""^0*(\d+)$"""),
        )
        val EPISODE_PREFIX_PATTERN = Regex(
            """^(?:(?:第\s*\d+\s*季\s*)?第\s*0*(\d+)\s*[集话期回]|(?:S\s*\d+\s*[-_.\s]*)?(?:EP?|Episode|Episodio)\.?\s*0*(\d+))\s*[-_:：·.\s]+\s*(.+)$""",
            RegexOption.IGNORE_CASE,
        )
    }
}

enum class HomeFilter { ALL, MOVIES, TV, ANIME }

enum class RowStyle { POSTER, TOP10, CONTINUE, NEW_EPISODES, UP_NEXT, MY_LIST, CACHED }

data class ShowAiring(
    val item: CatalogItem,
    val latestEpisode: Episode? = null,
    val nextEpisode: Episode? = null,
    val seasons: List<Season> = emptyList(),
)

data class ShowEpisodeStatus(
    val item: CatalogItem,
    val availableEpisodes: List<Episode> = emptyList(),
    val upcomingEpisode: Episode? = null,
)
