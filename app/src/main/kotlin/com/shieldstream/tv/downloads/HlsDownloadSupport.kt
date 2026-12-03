package com.shieldstream.tv.downloads

import com.shieldstream.tv.media.HlsAdFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal data class HlsAsset(
    val url: String,
    val fileName: String,
    val isSegment: Boolean,
)

internal data class ParsedHlsPlaylist(
    val rewrittenPlaylist: String,
    val assets: List<HlsAsset>,
)

/**
 * Parses and rewrites HLS (.m3u8) playlists for offline storage alongside atomic segment files.
 */
internal object HlsPlaylistParser {

    private val BANDWIDTH_REGEX = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
    private val URI_ATTR_REGEX = Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)

    fun looksLikeHlsUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return clean.endsWith(".m3u8")
    }

    fun isHlsContentType(contentType: String?): Boolean {
        val lower = contentType?.lowercase(Locale.US) ?: return false
        return "mpegurl" in lower
    }

    fun isMasterPlaylist(playlist: String): Boolean =
        playlist.lineSequence().any { it.trimStart().startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }

    fun pickVariantUrl(masterPlaylist: String, baseUrl: HttpUrl): HttpUrl? {
        val lines = masterPlaylist.removePrefix("\uFEFF").lineSequence().map { it.trim() }.toList()
        var bestBandwidth = -1L
        var bestUrl: HttpUrl? = null
        for (i in lines.indices) {
            val line = lines[i]
            if (!line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) continue
            val bandwidth = BANDWIDTH_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val uriLine = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
            val resolved = baseUrl.resolve(uriLine) ?: continue
            if (bestUrl == null || bandwidth > bestBandwidth) {
                bestBandwidth = bandwidth
                bestUrl = resolved
            }
        }
        return bestUrl
    }

    fun parseMediaPlaylist(
        playlist: String,
        baseUrl: HttpUrl,
        segmentDirName: String,
    ): ParsedHlsPlaylist {
        val filtered = HlsAdFilter.filter(playlist).content
        val assets = mutableListOf<HlsAsset>()
        val urlToAssetName = LinkedHashMap<String, String>()
        var segmentIndex = 0
        var auxIndex = 0
        var hasEndList = false

        fun registerAsset(rawUri: String, isSegment: Boolean, fallbackExt: String): String {
            val resolved = baseUrl.resolve(rawUri)?.toString() ?: return rawUri
            urlToAssetName[resolved]?.let { return "$segmentDirName/$it" }
            val ext = cleanExtension(resolved, fallbackExt)
            val fileName = if (isSegment) {
                String.format(Locale.US, "seg_%05d.%s", segmentIndex++, ext)
            } else {
                String.format(Locale.US, "aux_%03d.%s", auxIndex++, ext)
            }
            urlToAssetName[resolved] = fileName
            assets += HlsAsset(url = resolved, fileName = fileName, isSegment = isSegment)
            return "$segmentDirName/$fileName"
        }

        val outLines = mutableListOf<String>()
        val lines = filtered.removePrefix("\uFEFF").lineSequence().map { it.trimEnd('\r') }.toList()
        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            when {
                trimmed.equals("#EXT-X-ENDLIST", ignoreCase = true) -> {
                    hasEndList = true
                    outLines += trimmed
                }
                trimmed.startsWith("#EXT-X-KEY", ignoreCase = true) ||
                    trimmed.startsWith("#EXT-X-MAP", ignoreCase = true) -> {
                    val rewrittenTag = URI_ATTR_REGEX.replace(trimmed) { match ->
                        val origUri = match.groupValues[1]
                        val defaultExt = if (trimmed.startsWith("#EXT-X-KEY", ignoreCase = true)) "key" else "mp4"
                        val localRel = registerAsset(origUri, isSegment = false, fallbackExt = defaultExt)
                        """URI="$localRel""""
                    }
                    outLines += rewrittenTag
                }
                trimmed.startsWith("#") -> outLines += trimmed
                else -> outLines += registerAsset(trimmed, isSegment = true, fallbackExt = "ts")
            }
        }
        if (!hasEndList && outLines.isNotEmpty()) {
            outLines += "#EXT-X-ENDLIST"
        }
        return ParsedHlsPlaylist(
            rewrittenPlaylist = outLines.joinToString("\n", postfix = "\n"),
            assets = assets,
        )
    }

    private fun cleanExtension(url: String, fallback: String): String {
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase(Locale.US)
        return if (ext in setOf("ts", "m4s", "mp4", "aac", "mp3", "vtt", "key")) ext else fallback
    }

    fun segmentDirFor(playlistFile: File): File =
        File(playlistFile.parentFile, "${playlistFile.nameWithoutExtension}_hls")
}

internal class HlsDownloader(
    private val downloadId: String = "",
    private val client: OkHttpClient,
    private val userAgent: String,
    private val isStopped: () -> Boolean,
    private val onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
) {
    /**
     * Resolves an HLS stream to [hlsFile], caching all media segments/keys concurrently inside sibling `_hls/`.
     * Returns total cached size in bytes.
     */
    suspend fun download(playlistUrl: String, hlsFile: File): Long {
        hlsFile.parentFile?.mkdirs()
        var currentUrl = playlistUrl.toHttpUrlOrNull() ?: throw IOException("Invalid HLS URL")
        var text = ""
        repeat(MAX_MASTER_DEPTH) {
            if (isStopped() || !currentCoroutineContext().isActive) throw CancelledException()
            val fetched = fetchText(currentUrl)
            currentUrl = fetched.first
            text = fetched.second
            if (!HlsPlaylistParser.isMasterPlaylist(text)) {
                return@repeat
            }
            currentUrl = HlsPlaylistParser.pickVariantUrl(text, currentUrl)
                ?: throw IOException("Empty HLS master playlist")
        }
        if (HlsPlaylistParser.isMasterPlaylist(text)) {
            throw IOException("HLS variant depth exceeded")
        }

        val segDir = HlsPlaylistParser.segmentDirFor(hlsFile)
        if (!segDir.isDirectory) {
            segDir.mkdirs()
            if (!segDir.isDirectory) {
                throw IOException("Cannot create HLS cache directory")
            }
        }

        val parsed = HlsPlaylistParser.parseMediaPlaylist(text, currentUrl, segDir.name)
        val auxAssets = parsed.assets.filterNot { it.isSegment }
        val segments = parsed.assets.filter { it.isSegment }
        val totalSegments = segments.size.coerceAtLeast(1)
        val doneSegments = AtomicInteger(0)
        val totalDownloadedBytes = AtomicLong(0L)

        for (asset in auxAssets) {
            if (isStopped() || !currentCoroutineContext().isActive) throw CancelledException()
            val target = File(segDir, asset.fileName)
            val bytes = if (target.exists() && target.length() > 0L) {
                target.length()
            } else {
                downloadAsset(asset.url, target)
            }
            totalDownloadedBytes.addAndGet(bytes)
        }

        val workerCount = minOf(SEGMENT_CONCURRENCY, segments.size)
        val nextIndex = AtomicInteger(0)
        val lastProgressAt = AtomicLong(0L)
        try {
            if (workerCount > 0) {
                coroutineScope {
                    repeat(workerCount) {
                        launch(Dispatchers.IO) {
                            while (true) {
                                val idx = nextIndex.getAndIncrement()
                                if (idx >= segments.size) break
                                if (isStopped() || !currentCoroutineContext().isActive) {
                                    throw CancelledException()
                                }
                                val asset = segments[idx]
                                val target = File(segDir, asset.fileName)
                                val bytes = if (target.exists() && target.length() > 0L) {
                                    target.length()
                                } else {
                                    downloadAssetWithRetry(asset.url, target)
                                }
                                val done = doneSegments.incrementAndGet()
                                val downloaded = totalDownloadedBytes.addAndGet(bytes)
                                val now = System.currentTimeMillis()
                                val prev = lastProgressAt.get()
                                if (done >= totalSegments || (now - prev >= PROGRESS_INTERVAL_MS && lastProgressAt.compareAndSet(prev, now))) {
                                    val estimatedTotal = if (done >= totalSegments) {
                                        downloaded
                                    } else {
                                        val avg = downloaded.toDouble() / done
                                        maxOf(downloaded, (avg * totalSegments).toLong())
                                    }
                                    onProgress(downloaded, estimatedTotal)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw CancelledException()
        }

        if (isStopped() || !currentCoroutineContext().isActive) {
            throw CancelledException()
        }

        val tmpPlaylist = File(hlsFile.parentFile, "${hlsFile.name}.tmp")
        tmpPlaylist.writeText(parsed.rewrittenPlaylist)
        if (hlsFile.exists()) hlsFile.delete()
        if (!tmpPlaylist.renameTo(hlsFile)) {
            tmpPlaylist.copyTo(hlsFile, overwrite = true)
            tmpPlaylist.delete()
        }
        return totalDownloadedBytes.get() + hlsFile.length()
    }

    private fun fetchText(url: HttpUrl): Pair<HttpUrl, String> {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        return execute(req) { resp ->
            checkHttpResponse(resp.code)
            val body = resp.body?.string() ?: throw IOException("Empty HLS playlist")
            resp.request.url to body
        }
    }

    private suspend fun downloadAssetWithRetry(url: String, target: File): Long {
        var attempt = 0
        while (true) {
            try {
                return downloadAsset(url, target)
            } catch (e: CancelledException) {
                throw e
            } catch (e: HlsAuthOrExpiredException) {
                throw e
            } catch (e: IOException) {
                attempt++
                if (attempt >= MAX_SEGMENT_ATTEMPTS || isStopped() || !currentCoroutineContext().isActive) throw e
                delay(250L * attempt)
            }
        }
    }

    private suspend fun downloadAsset(url: String, target: File): Long {
        val part = File(target.parentFile, "${target.name}.part")
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        return execute(req) { resp ->
            checkHttpResponse(resp.code)
            val body = resp.body ?: throw IOException("Empty segment body")
            var written = 0L
            BufferedOutputStream(FileOutputStream(part, false), BUFFER_SIZE).use { out ->
                val buf = ByteArray(BUFFER_SIZE)
                val input = body.byteStream()
                while (true) {
                    if (isStopped() || !currentCoroutineContext().isActive) {
                        throw CancelledException()
                    }
                    val read = input.read(buf)
                    if (read < 0) break
                    out.write(buf, 0, read)
                    written += read
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            written
        }
    }

    private inline fun <T> execute(req: Request, block: (okhttp3.Response) -> T): T {
        val call = client.newCall(req)
        return if (downloadId.isNotEmpty()) {
            ActiveDownloadRegistry.executeCall(downloadId, call) { c ->
                c.execute().use(block)
            }
        } else {
            call.execute().use(block)
        }
    }

    private fun checkHttpResponse(code: Int) {
        if (code in setOf(401, 403, 404, 410)) throw HlsAuthOrExpiredException(code)
        if (code !in 200..299) throw IOException("HTTP $code")
    }

    internal class HlsAuthOrExpiredException(code: Int) : IOException("HTTP $code")
    internal class CancelledException : RuntimeException()

    companion object {
        private const val MAX_MASTER_DEPTH = 3
        private const val SEGMENT_CONCURRENCY = 16
        private const val MAX_SEGMENT_ATTEMPTS = 3
        private const val PROGRESS_INTERVAL_MS = 250L
        private const val BUFFER_SIZE = 128 * 1024
    }
}
