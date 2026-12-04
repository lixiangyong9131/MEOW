package com.shieldstream.desktop.player

import com.shieldstream.tv.media.HlsAdFilterInterceptor
import fi.iki.elonen.NanoHTTPD
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Local loopback HTTP proxy for Desktop playback:
 * - Resolves media CDN hosts via System DNS + DoH (doh.pub) fallback
 * - Applies shared [HlsAdFilterInterceptor] to strip CMS .m3u8 ad blocks
 * - Rewrites playlist URIs to loopback and prefetches upcoming .ts segments in RAM
 *   so segment transitions never stall playback.
 */
object DesktopHlsProxy {

    private object MediaDns : Dns {
        private class Entry(val at: Long, val addrs: List<InetAddress>)
        private val cache = ConcurrentHashMap<String, Entry>()
        private val bootstrap = OkHttpClient.Builder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .build()
        private val doh = DnsOverHttps.Builder()
            .client(bootstrap)
            .url("https://doh.pub/dns-query".toHttpUrl())
            .bootstrapDnsHosts(
                InetAddress.getByName("1.12.12.12"),
                InetAddress.getByName("223.5.5.5"),
            )
            .includeIPv6(false)
            .build()

        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            cache[hostname]?.takeIf { now - it.at < 5 * 60_000L }?.let { return it.addrs }
            val sys = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrDefault(emptyList())
                .filter { !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isLinkLocalAddress }
                .let { list -> list.filterIsInstance<Inet4Address>().ifEmpty { list } }
            if (sys.isNotEmpty()) {
                cache[hostname] = Entry(now, sys)
                return sys
            }
            val dohAddrs = runCatching { doh.lookup(hostname) }.getOrDefault(emptyList())
                .filter { !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isLinkLocalAddress }
            if (dohAddrs.isNotEmpty()) {
                cache[hostname] = Entry(now, dohAddrs)
                return dohAddrs
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    val mediaClient: OkHttpClient = OkHttpClient.Builder()
        .dns(MediaDns)
        .addInterceptor(HlsAdFilterInterceptor())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private class CachedSegment(
        val bytes: ByteArray,
        val mime: String,
    )

    private const val MAX_PREFETCH_SEGMENTS = 6
    private const val MAX_PREFETCH_BYTES = 16 * 1024 * 1024
    private val nextSegmentMap = ConcurrentHashMap<String, String>()
    private val segmentCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, CompletableFuture<CachedSegment?>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CompletableFuture<CachedSegment?>>?): Boolean =
                size > MAX_PREFETCH_SEGMENTS
        },
    )
    private val prefetchExecutor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "meow-hls-prefetch").apply { isDaemon = true }
    }

    private fun schedulePrefetch(segmentUrl: String) {
        synchronized(segmentCache) {
            if (segmentCache.containsKey(segmentUrl)) return
            val future = CompletableFuture.supplyAsync({
                fetchSegmentBytes(segmentUrl)
            }, prefetchExecutor)
            segmentCache[segmentUrl] = future
        }
    }

    private fun fetchSegmentBytes(url: String): CachedSegment? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        mediaClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val body = resp.body ?: return@runCatching null
            val len = body.contentLength()
            if (len > MAX_PREFETCH_BYTES) return@runCatching null
            val bytes = body.bytes()
            if (bytes.size > MAX_PREFETCH_BYTES) return@runCatching null
            val mime = resp.header("Content-Type").orEmpty().ifBlank { "video/mp2t" }
            CachedSegment(bytes, mime)
        }
    }.getOrNull()

    private class ProxyServer : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response {
            val encoded = session.parameters["u"]?.firstOrNull() ?: return newFixedLengthResponse(
                Response.Status.BAD_REQUEST,
                MIME_PLAINTEXT,
                "Missing u",
            )
            val targetUrl = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
                ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Bad URL")

            val isSegment = session.uri == "/seg" && session.headers["range"] == null
            if (isSegment) {
                // Trigger lookahead prefetch for the next 2 segments in this playlist
                nextSegmentMap[targetUrl]?.let { next1 ->
                    schedulePrefetch(next1)
                    nextSegmentMap[next1]?.let { next2 -> schedulePrefetch(next2) }
                }
                val prefetched = synchronized(segmentCache) { segmentCache[targetUrl] }
                if (prefetched != null) {
                    val seg = runCatching { prefetched.get(12, TimeUnit.SECONDS) }.getOrNull()
                    if (seg != null) {
                        return newFixedLengthResponse(
                            Response.Status.OK,
                            seg.mime,
                            ByteArrayInputStream(seg.bytes),
                            seg.bytes.size.toLong(),
                        )
                    }
                }
            }

            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", USER_AGENT)
            session.headers["range"]?.let { reqBuilder.header("Range", it) }

            return try {
                val upstream = mediaClient.newCall(reqBuilder.build()).execute()
                if (!upstream.isSuccessful && upstream.code != 206) {
                    val code = upstream.code
                    upstream.close()
                    return newFixedLengthResponse(
                        Response.Status.lookup(code) ?: Response.Status.INTERNAL_ERROR,
                        MIME_PLAINTEXT,
                        "Upstream HTTP $code",
                    )
                }
                val finalUrl = upstream.request.url
                val contentType = upstream.header("Content-Type").orEmpty()
                val looksPlaylist = finalUrl.encodedPath.endsWith(".m3u8", ignoreCase = true) ||
                    contentType.contains("mpegurl", ignoreCase = true)

                if (looksPlaylist) {
                    val text = upstream.use { it.body?.string().orEmpty() }
                    val rewritten = rewritePlaylist(text, finalUrl.toString(), listeningPort)
                    newFixedLengthResponse(
                        Response.Status.OK,
                        "application/vnd.apple.mpegurl",
                        rewritten,
                    )
                } else {
                    val body = upstream.body ?: run {
                        upstream.close()
                        return newFixedLengthResponse(Response.Status.NO_CONTENT, MIME_PLAINTEXT, "")
                    }
                    val status = if (upstream.code == 206) Response.Status.PARTIAL_CONTENT else Response.Status.OK
                    val len = body.contentLength()
                    val stream = body.byteStream()
                    val mime = contentType.ifBlank { "application/octet-stream" }
                    val resp = if (len >= 0) {
                        newFixedLengthResponse(status, mime, stream, len)
                    } else {
                        newChunkedResponse(status, mime, stream)
                    }
                    upstream.header("Content-Range")?.let { resp.addHeader("Content-Range", it) }
                    upstream.header("Accept-Ranges")?.let { resp.addHeader("Accept-Ranges", it) }
                    resp
                }
            } catch (e: Throwable) {
                newFixedLengthResponse(
                    Response.Status.INTERNAL_ERROR,
                    MIME_PLAINTEXT,
                    e.message ?: "Proxy error",
                )
            }
        }
    }

    private val lock = Any()
    @Volatile
    private var server: ProxyServer? = null

    private fun ensurePort(): Int {
        server?.let { if (it.isAlive) return it.listeningPort }
        return synchronized(lock) {
            server?.let { if (it.isAlive) return@synchronized it.listeningPort }
            val s = ProxyServer()
            java.util.logging.Logger.getLogger(NanoHTTPD::class.java.name).level = java.util.logging.Level.OFF
            s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
            server = s
            s.listeningPort
        }
    }

    fun proxyUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank() || trimmed.startsWith("file://") || trimmed.startsWith("http://127.0.0.1")) {
            return trimmed
        }
        val port = ensurePort()
        val enc = URLEncoder.encode(trimmed, "UTF-8")
        val path = if (trimmed.contains(".m3u8", ignoreCase = true)) "hls.m3u8" else "media"
        return "http://127.0.0.1:$port/$path?u=$enc"
    }

    internal fun rewritePlaylist(content: String, baseUrl: String, port: Int): String {
        val base = baseUrl.toHttpUrlOrNull() ?: return content
        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        val segmentUrls = ArrayList<String>()
        val out = content.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> {
                    uriAttrRegex.replace(line) { m ->
                        val resolved = base.resolve(m.groupValues[1])?.toString() ?: m.groupValues[1]
                        val enc = URLEncoder.encode(resolved, "UTF-8")
                        val endpoint = if (resolved.contains(".m3u8", ignoreCase = true)) "hls.m3u8" else "seg"
                        """URI="http://127.0.0.1:$port/$endpoint?u=$enc""""
                    }
                }
                else -> {
                    val resolved = base.resolve(trimmed)?.toString() ?: trimmed
                    val enc = URLEncoder.encode(resolved, "UTF-8")
                    val isNestedPlaylist = resolved.contains(".m3u8", ignoreCase = true)
                    if (!isNestedPlaylist) segmentUrls += resolved
                    val endpoint = if (isNestedPlaylist) "hls.m3u8" else "seg"
                    "http://127.0.0.1:$port/$endpoint?u=$enc"
                }
            }
        }
        for (i in 0 until segmentUrls.lastIndex) {
            nextSegmentMap[segmentUrls[i]] = segmentUrls[i + 1]
        }
        return out
    }

    internal fun nextSegmentFor(segmentUrl: String): String? = nextSegmentMap[segmentUrl]

    private const val USER_AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
}
