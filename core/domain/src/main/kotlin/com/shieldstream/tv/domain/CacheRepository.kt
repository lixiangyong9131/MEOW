package com.shieldstream.tv.domain

/** Breakdown of regenerable disk caches (images, catalog metadata, temp files). */
data class CacheSummary(
    val imageBytes: Long,
    val catalogBytes: Long,
    val otherBytes: Long,
) {
    val totalBytes: Long get() = imageBytes + catalogBytes + otherBytes
}

interface CacheRepository {
    suspend fun inspect(): CacheSummary
    suspend fun clear(): CacheSummary
}
