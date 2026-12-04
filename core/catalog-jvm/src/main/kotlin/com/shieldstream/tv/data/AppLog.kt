package com.shieldstream.tv.data

/** Lightweight platform-neutral logger bridge for shared JVM catalog/streaming engines. */
object AppLog {
    @Volatile
    var onInfo: (tag: String, message: String) -> Unit = { tag, msg -> println("[$tag] $msg") }

    @Volatile
    var onWarn: (tag: String, message: String) -> Unit = { tag, msg -> System.err.println("[$tag] WARN: $msg") }

    fun i(tag: String, message: String) {
        runCatching { onInfo(tag, message) }
    }

    fun w(tag: String, message: String) {
        runCatching { onWarn(tag, message) }
    }
}

/** Persistent cover URL store used by [com.shieldstream.tv.data.repository.DoubanCatalogCore]. */
interface CoverStore {
    fun get(id: Int): String?
    fun put(id: Int, url: String)
}
