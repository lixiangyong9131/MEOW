package com.shieldstream.desktop.data

import com.shieldstream.desktop.theme.DesktopLanguage
import com.shieldstream.desktop.theme.DesktopLocale
import com.shieldstream.tv.data.CoverStore
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CmsSource
import com.shieldstream.tv.model.CmsSources
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PreferredQuality
import com.shieldstream.tv.model.VideoFit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object DesktopPaths {
    val dataDir: File by lazy {
        val os = System.getProperty("os.name").lowercase()
        val base = when {
            os.contains("mac") -> File(System.getProperty("user.home"), "Library/Application Support/MEOW")
            os.contains("win") -> {
                val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                    ?: System.getProperty("user.home")
                File(appData, "MEOW")
            }
            else -> File(System.getProperty("user.home"), ".local/share/MEOW")
        }
        base.apply { mkdirs() }
    }

    val imageCacheDir: File by lazy {
        File(dataDir, "cache/images").apply { mkdirs() }
    }
}

private val storeJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    encodeDefaults = true
}

@Serializable
data class StoredCatalogItem(
    val id: String,
    val imdbId: String? = null,
    val type: String,
    val title: String,
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Float? = null,
    val genres: List<String> = emptyList(),
) {
    fun toDomain(): CatalogItem = CatalogItem(
        id = id,
        imdbId = imdbId,
        type = runCatching { MediaType.valueOf(type) }.getOrDefault(MediaType.MOVIE),
        title = title,
        overview = overview,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = year,
        rating = rating,
        genres = genres,
    )

    companion object {
        fun fromDomain(item: CatalogItem): StoredCatalogItem = StoredCatalogItem(
            id = item.id,
            imdbId = item.imdbId,
            type = item.type.name,
            title = item.title,
            overview = item.overview,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            year = item.year,
            rating = item.rating,
            genres = item.genres,
        )
    }
}

@Serializable
data class StoredCmsSource(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
) {
    fun toDomain() = CmsSource(id = id, name = name, url = url, enabled = enabled, builtIn = builtIn)

    companion object {
        fun fromDomain(src: CmsSource) = StoredCmsSource(
            id = src.id,
            name = src.name,
            url = src.url,
            enabled = src.enabled,
            builtIn = src.builtIn,
        )
    }
}

@Serializable
data class DesktopSettingsData(
    val language: String = DesktopLanguage.ZH.name,
    val preferredQuality: String = PreferredQuality.FHD.name,
    val autoNextEpisode: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val videoFit: String = VideoFit.FIT.name,
    val playbackSpeed: Float = 1.0f,
    val volume: Float = 0.85f,
    val searchHistory: List<String> = emptyList(),
    val cmsSources: List<StoredCmsSource>? = null,
)

class DesktopSettingsStore(
    private val file: File = File(DesktopPaths.dataDir, "settings.json"),
) {
    private val lock = Any()
    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<DesktopSettingsData> = _state.asStateFlow()

    init {
        DesktopLocale.current = runCatching {
            DesktopLanguage.valueOf(_state.value.language)
        }.getOrDefault(DesktopLanguage.ZH)
    }

    val cmsSources: List<CmsSource>
        get() = CmsSources.mergeWithDefaults(_state.value.cmsSources?.map { it.toDomain() })

    private fun loadInitial(): DesktopSettingsData = runCatching {
        if (file.exists()) storeJson.decodeFromString<DesktopSettingsData>(file.readText())
        else DesktopSettingsData()
    }.getOrDefault(DesktopSettingsData())

    fun update(transform: (DesktopSettingsData) -> DesktopSettingsData) {
        synchronized(lock) {
            val next = transform(_state.value)
            _state.value = next
            DesktopLocale.current = runCatching {
                DesktopLanguage.valueOf(next.language)
            }.getOrDefault(DesktopLanguage.ZH)
            runCatching { file.writeText(storeJson.encodeToString(next)) }
        }
    }

    fun setCmsSources(sources: List<CmsSource>) {
        update { it.copy(cmsSources = sources.map(StoredCmsSource::fromDomain)) }
    }

    fun addSearchHistory(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        update { cur ->
            val updated = (listOf(clean) + cur.searchHistory.filterNot { it.equals(clean, ignoreCase = true) }).take(12)
            cur.copy(searchHistory = updated)
        }
    }

    fun removeSearchHistory(query: String) {
        update { cur -> cur.copy(searchHistory = cur.searchHistory.filterNot { it == query }) }
    }

    fun clearSearchHistory() {
        update { it.copy(searchHistory = emptyList()) }
    }
}

class DesktopCoverStore(
    private val file: File = File(DesktopPaths.dataDir, "covers.json"),
) : CoverStore {
    private val map = ConcurrentHashMap<String, String>()
    private val writeLock = Any()

    init {
        runCatching {
            if (file.exists()) {
                val loaded = storeJson.decodeFromString<Map<String, String>>(file.readText())
                map.putAll(loaded)
            }
        }
    }

    override fun get(id: Int): String? = map[id.toString()]

    override fun put(id: Int, url: String) {
        val key = id.toString()
        if (map[key] == url) return
        map[key] = url
        synchronized(writeLock) {
            runCatching { file.writeText(storeJson.encodeToString(map.toMap())) }
        }
    }
}

@Serializable
data class DesktopWatchProgressEntry(
    val item: StoredCatalogItem,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    val itemKey: String get() = "${item.type}_${item.id}"
    val fraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val isWatched: Boolean
        get() = durationMs > 0L && fraction >= 0.9f
}

class DesktopWatchProgressStore(
    private val file: File = File(DesktopPaths.dataDir, "watch_progress.json"),
) {
    private val lock = Any()
    private val _entries = MutableStateFlow(loadInitial())
    val entries: StateFlow<List<DesktopWatchProgressEntry>> = _entries.asStateFlow()

    private fun loadInitial(): List<DesktopWatchProgressEntry> = runCatching {
        if (file.exists()) storeJson.decodeFromString<List<DesktopWatchProgressEntry>>(file.readText())
        else emptyList()
    }.getOrDefault(emptyList())

    private fun persist(list: List<DesktopWatchProgressEntry>) {
        _entries.value = list
        runCatching { file.writeText(storeJson.encodeToString(list)) }
    }

    fun saveProgress(
        item: CatalogItem,
        season: Int?,
        episode: Int?,
        episodeTitle: String?,
        positionMs: Long,
        durationMs: Long,
    ) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val stored = StoredCatalogItem.fromDomain(item)
            val entry = DesktopWatchProgressEntry(
                item = stored,
                season = season,
                episode = episode,
                episodeTitle = episodeTitle,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                updatedAt = now,
            )
            val filtered = _entries.value.filterNot {
                it.itemKey == item.key && it.season == season && it.episode == episode
            }
            persist((listOf(entry) + filtered).take(120))
        }
    }

    fun latestForItem(itemKey: String): DesktopWatchProgressEntry? =
        _entries.value.filter { it.itemKey == itemKey }.maxByOrNull { it.updatedAt }

    fun progressForEpisode(itemKey: String, season: Int, episode: Int): DesktopWatchProgressEntry? =
        _entries.value.firstOrNull { it.itemKey == itemKey && it.season == season && it.episode == episode }

    fun continueWatchingItems(): List<DesktopWatchProgressEntry> =
        _entries.value
            .groupBy { it.itemKey }
            .values
            .mapNotNull { group -> group.maxByOrNull { it.updatedAt } }
            .filter { !it.isWatched && it.positionMs > 5_000L }
            .sortedByDescending { it.updatedAt }

    fun markEpisodeWatched(item: CatalogItem, season: Int, episode: Int, episodeTitle: String?, watched: Boolean) {
        synchronized(lock) {
            val filtered = _entries.value.filterNot {
                it.itemKey == item.key && it.season == season && it.episode == episode
            }
            val next = if (watched) {
                val entry = DesktopWatchProgressEntry(
                    item = StoredCatalogItem.fromDomain(item),
                    season = season,
                    episode = episode,
                    episodeTitle = episodeTitle,
                    positionMs = 1000L,
                    durationMs = 1000L,
                    updatedAt = System.currentTimeMillis(),
                )
                (listOf(entry) + filtered).take(120)
            } else {
                filtered
            }
            persist(next)
        }
    }

    fun removeFromContinueWatching(itemKey: String) {
        synchronized(lock) {
            persist(_entries.value.filterNot { it.itemKey == itemKey })
        }
    }
}

class DesktopMyListStore(
    private val file: File = File(DesktopPaths.dataDir, "my_list.json"),
) {
    private val lock = Any()
    private val _items = MutableStateFlow(loadInitial())
    val items: StateFlow<List<CatalogItem>> = _items.asStateFlow()

    private fun loadInitial(): List<CatalogItem> = runCatching {
        if (file.exists()) {
            storeJson.decodeFromString<List<StoredCatalogItem>>(file.readText()).map { it.toDomain() }
        } else emptyList()
    }.getOrDefault(emptyList())

    fun contains(itemKey: String): Boolean = _items.value.any { it.key == itemKey }

    fun toggle(item: CatalogItem): Boolean {
        synchronized(lock) {
            val exists = _items.value.any { it.key == item.key }
            val next = if (exists) {
                _items.value.filterNot { it.key == item.key }
            } else {
                listOf(item) + _items.value
            }
            _items.value = next
            runCatching {
                file.writeText(storeJson.encodeToString(next.map(StoredCatalogItem::fromDomain)))
            }
            return !exists
        }
    }
}

@Serializable
data class SkipRange(
    val introSeconds: Int = 0,
    val outroSeconds: Int = 0,
)

class DesktopSkipStore(
    private val file: File = File(DesktopPaths.dataDir, "skip_ranges.json"),
) {
    private val lock = Any()
    private val _ranges = MutableStateFlow(loadInitial())
    val ranges: StateFlow<Map<String, SkipRange>> = _ranges.asStateFlow()

    private fun loadInitial(): Map<String, SkipRange> = runCatching {
        if (file.exists()) storeJson.decodeFromString<Map<String, SkipRange>>(file.readText())
        else emptyMap()
    }.getOrDefault(emptyMap())

    fun get(itemKey: String): SkipRange = _ranges.value[itemKey] ?: SkipRange()

    fun set(itemKey: String, range: SkipRange) {
        synchronized(lock) {
            val next = _ranges.value.toMutableMap()
            if (range.introSeconds <= 0 && range.outroSeconds <= 0) {
                next.remove(itemKey)
            } else {
                next[itemKey] = range
            }
            _ranges.value = next
            runCatching { file.writeText(storeJson.encodeToString(next)) }
        }
    }
}
