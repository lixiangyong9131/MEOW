package com.shieldstream.tv.data.repository

import android.content.Context
import com.shieldstream.tv.domain.CacheRepository
import com.shieldstream.tv.domain.CacheSummary
import com.shieldstream.tv.domain.CatalogRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Inspects and clears regenerable app disk caches (`cacheDir`, `externalCacheDir`, and `home_cache`)
 * while leaving user data, profiles, watch progress, and offline downloads untouched.
 */
@Singleton
class CacheRepositoryImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val homeDiskCache: HomeDiskCache,
    private val catalogRepository: Lazy<CatalogRepository>,
) : CacheRepository {

    override suspend fun inspect(): CacheSummary = withContext(Dispatchers.IO) {
        snapshot()
    }

    override suspend fun clear(): CacheSummary = withContext(Dispatchers.IO) {
        // Preserve the image_cache directory itself when clearing children; Coil's DiskCache.clear()
        // resets its own journal safely before this call.
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.name != IMAGE_CACHE_DIR) {
                child.deleteRecursively()
            }
        }
        context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
        homeDiskCache.clear()
        catalogRepository.get().invalidateHome()
        snapshot()
    }

    private fun snapshot(): CacheSummary {
        val cacheDir = context.cacheDir
        val imageDir = File(cacheDir, IMAGE_CACHE_DIR)
        val imageBytes = dirSize(imageDir)
        val otherInternal = cacheDir.listFiles()
            ?.filter { it.name != IMAGE_CACHE_DIR }
            ?.sumOf(::fileOrDirSize)
            ?: 0L
        val externalBytes = dirSize(context.externalCacheDir)
        val catalogBytes = homeDiskCache.sizeBytes()
        return CacheSummary(
            imageBytes = imageBytes,
            catalogBytes = catalogBytes,
            otherBytes = otherInternal + externalBytes,
        )
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun fileOrDirSize(target: File): Long =
        if (target.isDirectory) dirSize(target) else target.length()

    private companion object {
        const val IMAGE_CACHE_DIR = "image_cache"
    }
}
