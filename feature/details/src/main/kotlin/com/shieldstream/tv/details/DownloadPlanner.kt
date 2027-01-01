package com.shieldstream.tv.details

import android.util.Log
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.DownloadEnqueueResult
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.domain.PrioritizeSourcesUseCase
import com.shieldstream.tv.domain.RealDebridRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.media.DeviceCapabilityDetector
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.DeviceOptimization
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadNames
import com.shieldstream.tv.model.DownloadQuality
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.episodeLabel
import com.shieldstream.tv.strings.shortEpisodeCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/** "Preparando descargas: 3 de 10". */
data class PlannerProgress(val title: String, val done: Int, val total: Int)

/**
 * Prepara descargas (una película, un episodio o una temporada entera): busca las fuentes de cada título, elige la
 * mejor que ya esté en el debrid con el tope de calidad pedido y la pone en cola. Vive fuera de la ficha, así que
 * sigue aunque se salga de ella. El enlace no se pide aquí: lo pide la descarga cuando le toca.
 */
@Singleton
class DownloadPlanner @Inject constructor(
    private val catalog: CatalogRepository,
    private val debridCache: com.shieldstream.tv.domain.DebridCacheRepository,
    private val prioritize: PrioritizeSourcesUseCase,
    private val deviceCapabilities: DeviceCapabilityDetector,
    private val settings: SettingsRepository,
    private val downloads: DownloadsRepository,
    private val texts: Texts,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val oneBatchAtATime = Mutex()
    private val _progress = MutableStateFlow<PlannerProgress?>(null)
    val progress: StateFlow<PlannerProgress?> = _progress.asStateFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()
    private val cancelledKeys = ConcurrentHashMap.newKeySet<String>()

    fun cancel(id: String) {
        cancelledKeys.add(id)
    }

    fun cancelItem(itemId: String) {
        val prefix = "${itemId}:"
        cancelledKeys.add(WatchProgress.movieKey(itemId))
        downloads.downloads.value.filter { it.itemId == itemId }.forEach { cancelledKeys.add(it.id) }
        // Guard against movie/series keys queued during active planning.
        cancelledKeys.add(prefix)
    }

    private fun isKeyCancelled(itemId: String, key: String): Boolean =
        key in cancelledKeys || "${itemId}:" in cancelledKeys

    /** [episodes] vacío = película. */
    fun plan(
        item: CatalogItem,
        originalTitle: String?,
        episodes: List<Episode>,
        quality: DownloadQuality,
        preloadedSources: List<StreamSource> = emptyList(),
        probedOkIds: Set<String> = emptySet(),
    ) {
        val targets: List<Episode?> = episodes.ifEmpty { listOf(null) }
        cancelledKeys.remove("${item.id}:")
        targets.forEach { ep ->
            val key = ep?.let { WatchProgress.episodeKey(item.id, it.season, it.number) } ?: WatchProgress.movieKey(item.id)
            cancelledKeys.remove(key)
        }
        scope.launch {
            oneBatchAtATime.withLock {
                val started = AtomicInteger(0)
                val skipped = AtomicInteger(0)
                val doneCount = AtomicInteger(0)
                val noSpaceHit = AtomicBoolean(false)
                val lastProblem = AtomicReference<String?>(null)
                val concurrency = Semaphore(PLAN_CONCURRENCY)
                _progress.value = PlannerProgress(item.title, 0, targets.size)

                coroutineScope {
                    targets.map { episode ->
                        async {
                            concurrency.withPermit {
                                val key = episode?.let { WatchProgress.episodeKey(item.id, it.season, it.number) }
                                    ?: WatchProgress.movieKey(item.id)
                                if (noSpaceHit.get() || isKeyCancelled(item.id, key)) {
                                    doneCount.incrementAndGet()
                                    return@withPermit
                                }
                                val existing = downloads.find(key)
                                if (existing != null && (existing.isDone || existing.isActive)) {
                                    skipped.incrementAndGet()
                                    _progress.value = PlannerProgress(item.title, doneCount.incrementAndGet(), targets.size)
                                    return@withPermit
                                }
                                val source = runCatching {
                                    if (targets.size == 1 && preloadedSources.isNotEmpty()) {
                                        pickFromPreloaded(preloadedSources, probedOkIds, quality)
                                            ?: pickSource(item, episode, quality)
                                    } else {
                                        pickSource(item, episode, quality)
                                    }
                                }
                                    .onFailure { Log.w(TAG, "Fuentes para descargar: ${it.message}") }
                                    .getOrNull()
                                if (isKeyCancelled(item.id, key) || noSpaceHit.get()) {
                                    doneCount.incrementAndGet()
                                    return@withPermit
                                }
                                if (source == null) {
                                    lastProblem.set(texts.get(StringsR.string.downloads_no_source))
                                    _progress.value = PlannerProgress(item.title, doneCount.incrementAndGet(), targets.size)
                                    return@withPermit
                                }
                                val extension = DownloadNames.extensionFor(source.fileName ?: source.title, source.directUrl ?: "")
                                val request = Download(
                                    id = key,
                                    itemId = item.id,
                                    type = item.type,
                                    title = item.title,
                                    episodeLabel = episode?.let { texts.episodeLabel(it) },
                                    season = episode?.season,
                                    episode = episode?.number,
                                    imdbId = item.imdbId,
                                    year = item.year,
                                    originalTitle = originalTitle,
                                    posterUrl = item.posterUrl,
                                    backdropUrl = episode?.stillUrl ?: item.backdropUrl,
                                    source = source,
                                    filePath = DownloadNames.fileName(item.title, item.year, episode?.season, episode?.number, episode?.title, extension),
                                    sourceTitle = source.title,
                                )
                                when (val result = downloads.enqueue(request, source.sizeBytes)) {
                                    DownloadEnqueueResult.Started -> started.incrementAndGet()
                                    DownloadEnqueueResult.AlreadyDownloaded, DownloadEnqueueResult.AlreadyRunning -> skipped.incrementAndGet()
                                    DownloadEnqueueResult.NoStorage -> lastProblem.set(texts.get(StringsR.string.downloads_no_storage))
                                    is DownloadEnqueueResult.NoSpace -> {
                                        lastProblem.set(texts.get(StringsR.string.downloads_no_space, gb(result.neededBytes), gb(result.freeBytes)))
                                        noSpaceHit.set(true)
                                    }
                                }
                                _progress.value = PlannerProgress(item.title, doneCount.incrementAndGet(), targets.size)
                            }
                        }
                    }.awaitAll()
                }
                _progress.value = null
                _messages.tryEmit(summary(started.get(), skipped.get(), lastProblem.get()))
            }
        }
    }

    private fun summary(started: Int, skipped: Int, problem: String?): String = when {
        started == 0 && problem != null -> problem
        started == 0 && skipped > 0 -> texts.get(StringsR.string.downloads_already_done)
        started == 1 -> texts.get(StringsR.string.downloads_started)
        else -> texts.get(StringsR.string.downloads_started_many, started)
    }

    /** La misma elección que al reproducir (castellano primero, exclusiones, fuentes rotas), solo entre las cacheadas. */
    private suspend fun pickSource(item: CatalogItem, episode: Episode?, quality: DownloadQuality): StreamSource? {
        val spanishFirst = settings.spanishFirst.first()
        val spanishOnly = settings.spanishOnlySources.first()
        val exclusions = settings.sourceExclusions.first()
        val broken = settings.brokenSourceIds.first()
        val capabilities = deviceCapabilities.capabilities
        val hardwareCodecs = when (settings.deviceOptimization.first()) {
            DeviceOptimization.AUTOMATIC -> capabilities.hardwareVideoCodecs
            DeviceOptimization.CUSTOM -> emptySet()
        }
        val preferred = settings.preferredQuality.first()
        val bestCandidate = AtomicReference<StreamSource?>(null)
        try {
            coroutineScope {
                val collector = launch {
                    var firstMatchAt = 0L
                    catalog.getStreams(item, episode).collect { result ->
                        if (result.sources.isEmpty()) return@collect
                        val rdCached = if (result.sources.any { it.resolveUrl == null }) {
                            runCatching { debridCache.cachedAmong(result.sources.filter { it.resolveUrl == null }.map { it.infoHash }) }
                                .getOrDefault(emptySet())
                        } else {
                            emptySet()
                        }
                        val known = rdCached + result.sources.filter { it.isCached }.map { it.infoHash.lowercase() }
                        val enriched = result.sources.map { if (it.resolveUrl == null) it.copy(isCached = it.infoHash.lowercase() in known) else it }
                        val picked = prioritize(
                            enriched,
                            capabilities.supportedHdr,
                            hardwareVideoCodecs = hardwareCodecs,
                            preferSpanish = spanishFirst || spanishOnly,
                            preferred = preferred,
                        )
                            .filter { !it.isMarkedBroken(broken) && !exclusions.excludes(it) && (!spanishOnly || it.advertisesSpanishAudio) }
                            .filter { it.isCached || it.directUrl != null }
                            .filter { it.quality.rank <= quality.maxRank }
                            .firstOrNull()
                        if (picked != null) {
                            bestCandidate.set(picked)
                            if (firstMatchAt == 0L) firstMatchAt = System.currentTimeMillis()
                            val elapsedSinceMatch = System.currentTimeMillis() - firstMatchAt
                            if (result.pending.isEmpty() || elapsedSinceMatch >= GRACE_AFTER_FIRST_MATCH_MS) {
                                throw EarlyPickFound()
                            }
                        }
                    }
                }
                val deadline = launch {
                    delay(STREAMS_TIMEOUT_MS)
                    throw EarlyPickFound()
                }
                val graceWatcher = launch {
                    while (bestCandidate.get() == null) {
                        delay(200L)
                    }
                    delay(GRACE_AFTER_FIRST_MATCH_MS)
                    throw EarlyPickFound()
                }
                collector.join()
                deadline.cancel()
                graceWatcher.cancel()
            }
        } catch (_: EarlyPickFound) {
            // Fast usable source selected or cutoff reached; remaining providers are cancelled.
        }
        return bestCandidate.get()
    }

    private class EarlyPickFound : RuntimeException()

    private suspend fun pickFromPreloaded(
        sources: List<StreamSource>,
        probedOkIds: Set<String>,
        quality: DownloadQuality,
    ): StreamSource? {
        val exclusions = settings.sourceExclusions.first()
        val broken = settings.brokenSourceIds.first()
        val spanishOnly = settings.spanishOnlySources.first()
        val candidates = sources
            .filter { !it.isMarkedBroken(broken) && !exclusions.excludes(it) && (!spanishOnly || it.advertisesSpanishAudio) }
            .filter { it.isCached || it.directUrl != null }
            .filter { it.quality.rank <= quality.maxRank }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { it.id in probedOkIds } ?: candidates.first()
    }

    private fun gb(bytes: Long) = String.format(Locale.getDefault(), "%.1f GB", bytes / 1_073_741_824.0)

    private companion object {
        const val TAG = "DownloadPlanner"
        const val PLAN_CONCURRENCY = 5
        const val STREAMS_TIMEOUT_MS = 20_000L
        const val GRACE_AFTER_FIRST_MATCH_MS = 1_500L
    }
}
