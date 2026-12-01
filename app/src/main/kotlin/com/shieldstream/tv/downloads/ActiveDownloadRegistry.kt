package com.shieldstream.tv.downloads

import okhttp3.Call
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates immediate cancellation of in-flight OkHttp calls for both single-file transfers
 * and multi-segment HLS downloads so cancelling a task aborts blocked sockets at once.
 */
internal object ActiveDownloadRegistry {
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val callsById = ConcurrentHashMap<String, MutableSet<Call>>()

    fun clearCancelled(id: String) {
        cancelledIds.remove(id)
    }

    fun isCancelled(id: String): Boolean = id in cancelledIds

    fun markCancelled(id: String) {
        cancelledIds.add(id)
        cancelCallsOnly(id)
    }

    fun cancelCallsOnly(id: String) {
        val calls = callsById.remove(id) ?: return
        synchronized(calls) {
            calls.forEach { runCatching { it.cancel() } }
            calls.clear()
        }
    }

    inline fun <T> executeCall(id: String, call: Call, block: (Call) -> T): T {
        val bucket = callsById.getOrPut(id) { Collections.synchronizedSet(HashSet()) }
        synchronized(bucket) {
            if (isCancelled(id)) {
                call.cancel()
            } else {
                bucket.add(call)
            }
        }
        return try {
            block(call)
        } finally {
            bucket.remove(call)
            if (bucket.isEmpty()) {
                callsById.remove(id, bucket)
            }
        }
    }
}
