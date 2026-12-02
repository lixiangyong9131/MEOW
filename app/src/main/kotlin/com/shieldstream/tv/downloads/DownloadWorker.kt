package com.shieldstream.tv.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.shieldstream.tv.R
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.media.DohDns
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Descarga un fichero al disco, retomando donde se quedó (cabecera Range) si se corta o se pausa.
 * Permite hasta 2 descargas simultáneas para concentrar conexiones y acelerar la finalización por episodio.
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val downloads: DownloadsRepository,
    private val resolveStream: com.shieldstream.tv.domain.ResolveStreamUseCase,
    baseClient: OkHttpClient,
    private val texts: Texts,
) : CoroutineWorker(context, params) {

    private val client: OkHttpClient = sharedDownloadClient(baseClient)

    private fun isAborted(id: String): Boolean =
        isStopped || ActiveDownloadRegistry.isCancelled(id) || downloads.find(id) == null

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        if (isAborted(id)) return Result.success()
        return DOWNLOAD_SLOTS.withPermit {
            val d = downloads.find(id) ?: return@withPermit Result.success()
            if (isAborted(id) || d.status == DownloadStatus.PAUSED || d.isDone) return@withPermit Result.success()
            runCatching { setForeground(foregroundInfo(d, 0)) }
            downloads.update(id) { it.copy(status = DownloadStatus.RUNNING, error = null) }
            try {
                // El enlace se pide ahora (no al ponerlo en cola) y, si caduca a medias, se pide otro una vez.
                var current = if (d.url.isBlank()) withFreshLink(d) else d
                try {
                    withContext(Dispatchers.IO) { transfer(current) }
                } catch (e: LinkExpired) {
                    if (isAborted(id)) return@withPermit Result.success()
                    if (current.source == null) throw e
                    current = withFreshLink(current)
                    withContext(Dispatchers.IO) { transfer(current) }
                }
                Result.success()
            } catch (e: LinkExpired) {
                if (isAborted(id)) return@withPermit Result.success()
                downloads.update(id) { it.copy(status = DownloadStatus.FAILED, error = texts.get(StringsR.string.downloads_link_expired)) }
                Result.failure()
            } catch (e: IOException) {
                if (isAborted(id)) return@withPermit Result.success()
                if (downloads.find(id)?.status == DownloadStatus.PAUSED) return@withPermit Result.success()
                Log.w(TAG, "Descarga interrumpida (${e.message}); se reintenta")
                if (runAttemptCount >= MAX_ATTEMPTS) {
                    downloads.update(id) { it.copy(status = DownloadStatus.FAILED, error = e.message) }
                    Result.failure()
                } else {
                    downloads.update(id) { it.copy(status = DownloadStatus.QUEUED) }
                    Result.retry()
                }
            } finally {
                if (ActiveDownloadRegistry.isCancelled(id) || downloads.find(id) == null) {
                    cleanupFiles(d.filePath)
                }
            }
        }
    }

    private fun cleanupFiles(filePath: String) {
        val target = File(filePath)
        runCatching { target.delete() }
        runCatching { File(target.parentFile, "${target.name}.tmp").delete() }
        runCatching { HlsPlaylistParser.segmentDirFor(target).deleteRecursively() }
    }

    private suspend fun withFreshLink(d: Download): Download {
        val source = d.source ?: throw LinkExpired()
        val terminal = resolveStream(source).first {
            it is com.shieldstream.tv.domain.ResolveState.Ready || it is com.shieldstream.tv.domain.ResolveState.Failed
        }
        val url = (terminal as? com.shieldstream.tv.domain.ResolveState.Ready)?.url ?: throw LinkExpired()
        downloads.update(d.id) { it.copy(url = url) }
        return d.copy(url = url)
    }

    private suspend fun transfer(d: Download) {
        if (HlsPlaylistParser.looksLikeHlsUrl(d.url)) {
            transferHls(d)
            return
        }
        val file = File(d.filePath)
        file.parentFile?.mkdirs()
        var have = if (file.exists()) file.length() else 0L
        val request = Request.Builder()
            .url(d.url)
            .header("User-Agent", USER_AGENT)
            .apply { if (have > 0) header("Range", "bytes=$have-") }
            .build()
        ActiveDownloadRegistry.executeCall(d.id, client.newCall(request)) { it.execute() }.use { response ->
            if (response.code == 416 && d.totalBytes > 0 && have >= d.totalBytes) {
                finish(d.id, have)
                return
            }
            if (response.code in setOf(401, 403, 404, 410)) throw LinkExpired()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            if (HlsPlaylistParser.isHlsContentType(response.header("Content-Type"))) {
                val hlsPath = ensureHlsExtension(file).path
                val updated = if (hlsPath != d.filePath) {
                    downloads.update(d.id) { it.copy(filePath = hlsPath) }
                    d.copy(filePath = hlsPath)
                } else {
                    d
                }
                response.close()
                transferHls(updated)
                return
            }
            val body = response.body ?: throw IOException("Sin contenido")
            if (have > 0 && response.code != 206) {
                // El servidor no permite retomar: se empieza de cero.
                have = 0
            }
            val total = when {
                response.code == 206 -> response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                else -> body.contentLength().takeIf { it > 0 }
            } ?: d.totalBytes
            downloads.update(d.id) { it.copy(totalBytes = total, downloadedBytes = have) }
            BufferedOutputStream(FileOutputStream(file, have > 0), BUFFER).use { out ->
                val buffer = ByteArray(BUFFER)
                val input = body.byteStream()
                var lastUi = 0L
                var lastNotice = 0L
                while (true) {
                    if (isAborted(d.id) || !currentCoroutineContext().isActive) return
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    have += read
                    val now = System.currentTimeMillis()
                    if (now - lastUi > UI_INTERVAL_MS) {
                        lastUi = now
                        val done = have
                        downloads.update(d.id) { it.copy(downloadedBytes = done) }
                    }
                    if (now - lastNotice > NOTIFICATION_INTERVAL_MS && total > 0) {
                        lastNotice = now
                        runCatching { setForeground(foregroundInfo(d, ((have * 100) / total).toInt())) }
                    }
                }
            }
            if (total > 0 && have < total) throw IOException("Incompleto: $have de $total")
            if (!isAborted(d.id)) finish(d.id, have)
        }
    }

    private suspend fun transferHls(d: Download) {
        val hlsFile = ensureHlsExtension(File(d.filePath))
        if (hlsFile.path != d.filePath) {
            downloads.update(d.id) { it.copy(filePath = hlsFile.path) }
        }
        val lastUi = AtomicLong(0L)
        val lastNotice = AtomicLong(0L)
        val downloader = HlsDownloader(
            downloadId = d.id,
            client = client,
            userAgent = USER_AGENT,
            isStopped = { isAborted(d.id) },
            onProgress = { downloaded, total ->
                val now = System.currentTimeMillis()
                val prevUi = lastUi.get()
                if (now - prevUi > UI_INTERVAL_MS && lastUi.compareAndSet(prevUi, now)) {
                    downloads.update(d.id) { it.copy(downloadedBytes = downloaded, totalBytes = total) }
                }
                val prevNotice = lastNotice.get()
                if (now - prevNotice > NOTIFICATION_INTERVAL_MS && total > 0 && lastNotice.compareAndSet(prevNotice, now)) {
                    val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 99)
                    runCatching { setForeground(foregroundInfo(d, pct)) }
                }
            },
        )
        try {
            val totalBytes = downloader.download(d.url, hlsFile)
            if (!isAborted(d.id)) {
                finish(d.id, totalBytes)
            }
        } catch (_: HlsDownloader.CancelledException) {
            return
        } catch (_: HlsDownloader.HlsAuthOrExpiredException) {
            throw LinkExpired()
        }
    }

    private fun ensureHlsExtension(file: File): File =
        if (file.extension.equals("m3u8", ignoreCase = true)) {
            file
        } else {
            File(file.parentFile, "${file.nameWithoutExtension}.m3u8")
        }

    @android.annotation.SuppressLint("MissingPermission") // runCatching cubre el permiso de notificaciones denegado.
    private fun finish(id: String, bytes: Long) {
        downloads.update(id) { it.copy(status = DownloadStatus.DONE, downloadedBytes = bytes, totalBytes = maxOf(it.totalBytes, bytes)) }
        val d = downloads.find(id) ?: return
        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(
                id.hashCode(),
                NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle(texts.get(StringsR.string.downloads_finished))
                    .setContentText(listOfNotNull(d.title, d.episodeLabel).joinToString(" · "))
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    private fun foregroundInfo(d: Download, percent: Int): ForegroundInfo {
        createChannel()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(texts.get(StringsR.string.downloads_in_progress))
            .setContentText(listOfNotNull(d.title, d.episodeLabel).joinToString(" · "))
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, texts.get(StringsR.string.downloads_title), NotificationManager.IMPORTANCE_LOW)
        NotificationManagerCompat.from(applicationContext).createNotificationChannel(channel)
    }

    private class LinkExpired : Exception()

    companion object {
        const val KEY_ID = "id"
        private const val TAG = "Downloads"
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 7301
        private const val BUFFER = 512 * 1024
        private const val UI_INTERVAL_MS = 800L
        private const val NOTIFICATION_INTERVAL_MS = 3_000L
        private const val MAX_ATTEMPTS = 6
        private const val MAX_CONCURRENT_DOWNLOADS = 2
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        private val DOWNLOAD_SLOTS = Semaphore(MAX_CONCURRENT_DOWNLOADS)

        @Volatile
        private var cachedClient: OkHttpClient? = null

        private fun sharedDownloadClient(base: OkHttpClient): OkHttpClient =
            cachedClient ?: synchronized(this) {
                cachedClient ?: base.newBuilder()
                    .dns(DohDns)
                    .eventListener(EventListener.NONE)
                    .dispatcher(
                        Dispatcher().apply {
                            maxRequests = 64
                            maxRequestsPerHost = 24
                        },
                    )
                    .connectionPool(ConnectionPool(32, 2, TimeUnit.MINUTES))
                    .connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .callTimeout(0, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()
                    .also { cachedClient = it }
            }
    }
}
