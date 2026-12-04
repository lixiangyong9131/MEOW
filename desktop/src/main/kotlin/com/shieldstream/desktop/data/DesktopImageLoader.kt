package com.shieldstream.desktop.data

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.shieldstream.desktop.theme.DesktopColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

object DesktopImageLoader {
    private const val MAX_MEM_ENTRIES = 180
    private val memLock = Any()
    private val memoryCache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > MAX_MEM_ENTRIES
    }
    private val inFlightLocks = ConcurrentHashMap<String, Mutex>()
    private val downloadSemaphore = Semaphore(6)

    @Volatile
    private var client: OkHttpClient = OkHttpClient()

    fun init(okHttpClient: OkHttpClient) {
        client = okHttpClient
    }

    fun clearCache() {
        synchronized(memLock) { memoryCache.clear() }
        runCatching { DesktopPaths.imageCacheDir.listFiles()?.forEach { it.delete() } }
    }

    fun cacheSizeBytes(): Long = runCatching {
        DesktopPaths.imageCacheDir.listFiles()?.sumOf { it.length() } ?: 0L
    }.getOrDefault(0L)

    suspend fun load(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        synchronized(memLock) { memoryCache[url] }?.let { return it }

        val mutex = inFlightLocks.getOrPut(url) { Mutex() }
        return mutex.withLock {
            synchronized(memLock) { memoryCache[url] }?.let { return@withLock it }
            val loaded = withContext(Dispatchers.IO) {
                val diskFile = cacheFileFor(url)
                val diskBitmap = if (diskFile.exists() && diskFile.length() > 0L) {
                    decodeBytes(runCatching { diskFile.readBytes() }.getOrNull())
                } else null
                if (diskBitmap != null) return@withContext diskBitmap

                downloadSemaphore.withPermit {
                    val bytes = fetchBytes(url) ?: return@withPermit null
                    val bitmap = decodeBytes(bytes) ?: return@withPermit null
                    runCatching { diskFile.writeBytes(bytes) }
                    bitmap
                }
            }
            if (loaded != null) {
                synchronized(memLock) { memoryCache[url] = loaded }
            }
            inFlightLocks.remove(url)
            loaded
        }
    }

    private fun fetchBytes(url: String): ByteArray? = runCatching {
        val reqBuilder = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            )
        if (url.contains("douban", ignoreCase = true)) {
            reqBuilder.header("Referer", "https://movie.douban.com/")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            resp.body?.bytes()
        }
    }.getOrNull()

    private fun decodeBytes(bytes: ByteArray?): ImageBitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        return runCatching {
            SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
        }.getOrNull()
    }

    private fun cacheFileFor(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(DesktopPaths.imageCacheDir, "$digest.img")
    }
}

@Composable
fun RemoteImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderColor: Color = DesktopColors.Placeholder,
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(url) {
        bitmap = null
        if (!url.isNullOrBlank()) {
            bitmap = DesktopImageLoader.load(url)
        }
    }

    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        Box(modifier = modifier.background(placeholderColor))
    }
}
