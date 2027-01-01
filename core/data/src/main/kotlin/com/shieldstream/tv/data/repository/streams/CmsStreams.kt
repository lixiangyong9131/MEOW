package com.shieldstream.tv.data.repository.streams

import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CmsSource
import com.shieldstream.tv.model.CmsSources
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PythonBytesDecoder
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import com.github.promeg.pinyinhelper.Pinyin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.IOException
import java.io.InterruptedIOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Direct m3u8 source backed by a standard CMS V10 collection API (e.g. ffzy/taopian).
 * Given a title from the catalog (Douban), it searches the CMS, opens detail and returns
 * the first playable .m3u8 as a StreamSource with directUrl set — ResolveStreamUseCase
 * then plays it directly, bypassing any debrid service.
 */
@Singleton
class CmsStreams @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    private val settings: SettingsRepository? = null,
) {
    companion object {
        internal val SOURCES = CmsSources.DEFAULT_SOURCES.map { it.name to it.url }
        private const val CACHE_TTL_MS = 10 * 60_000L
        private const val DNS_TTL_MS = 5 * 60_000L
        internal const val SITE_COOLDOWN_MS = 12_000L
        private const val TRANSIENT_TIMEOUT_STREAK_LIMIT = 4

        private const val IPV6_CHECK_TTL_MS = 60_000L

        internal fun isGlobalIpv6(addr: InetAddress): Boolean =
            addr is Inet6Address &&
                !addr.isLoopbackAddress &&
                !addr.isAnyLocalAddress &&
                !addr.isLinkLocalAddress &&
                !addr.isSiteLocalAddress &&
                !addr.isMulticastAddress &&
                (addr.address[0].toInt() and 0xE0) == 0x20

        internal fun orderAddresses(addrs: List<InetAddress>, preferIpv6: Boolean): List<InetAddress> {
            val filtered = addrs.filter { !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isLinkLocalAddress }
            val v6 = filtered.filter(::isGlobalIpv6)
            val v4 = filtered.filterIsInstance<Inet4Address>()
            if (!preferIpv6) return v4.ifEmpty { v6 }
            if (v6.isEmpty()) return v4
            if (v4.isEmpty()) return v6
            val out = ArrayList<InetAddress>(v6.size + v4.size)
            val max = maxOf(v6.size, v4.size)
            for (i in 0 until max) {
                if (i < v6.size) out += v6[i]
                if (i < v4.size) out += v4[i]
            }
            return out
        }

        /**
         * DoH-first DNS (Tencent DNSPod `doh.pub`, cached 5 min) so DNS-poisoned CMS hosts such as
         * `ffzy5.tv` resolve cleanly in China instead of hanging on bogus IPs.
         * Keeps IPv6 enabled and interleaves global IPv6 ahead of IPv4 when the device has a
         * global IPv6 address (RFC 8305 style), so overseas CDN edges like Netlify use fast IPv6
         * routes with immediate IPv4 fallback.
         */
        private object SmartDns : Dns {
            private class Entry(val at: Long, val addrs: List<InetAddress>)
            private val cache = ConcurrentHashMap<String, Entry>()
            @Volatile
            private var ipv6CheckedAt = 0L
            @Volatile
            private var cachedHasGlobalIpv6 = false

            private val bootstrap = OkHttpClient.Builder()
                .connectTimeout(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
            private val dohPub = DnsOverHttps.Builder()
                .client(bootstrap)
                .url("https://doh.pub/dns-query".toHttpUrl())
                .bootstrapDnsHosts(
                    InetAddress.getByName("1.12.12.12"),
                    InetAddress.getByName("223.5.5.5"),
                )
                .includeIPv6(true)
                .build()

            private fun hasGlobalIpv6(): Boolean {
                val now = System.currentTimeMillis()
                if (now - ipv6CheckedAt < IPV6_CHECK_TTL_MS) return cachedHasGlobalIpv6
                val found = runCatching {
                    val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching false
                    while (ifaces.hasMoreElements()) {
                        val iface = ifaces.nextElement()
                        if (!iface.isUp || iface.isLoopback) continue
                        val addrs = iface.inetAddresses
                        while (addrs.hasMoreElements()) {
                            if (isGlobalIpv6(addrs.nextElement())) return@runCatching true
                        }
                    }
                    false
                }.getOrDefault(false)
                cachedHasGlobalIpv6 = found
                ipv6CheckedAt = now
                return found
            }

            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname == "127.0.0.1" || hostname == "localhost" || hostname.all { it.isDigit() || it == '.' }) {
                    return Dns.SYSTEM.lookup(hostname)
                }
                val now = System.currentTimeMillis()
                cache[hostname]?.takeIf { now - it.at < DNS_TTL_MS }?.let { return it.addrs }
                val preferIpv6 = hasGlobalIpv6()
                val rawDoh = runCatching { dohPub.lookup(hostname) }.getOrDefault(emptyList())
                val dohAddrs = orderAddresses(rawDoh, preferIpv6)
                if (dohAddrs.isNotEmpty()) {
                    cache[hostname] = Entry(now, dohAddrs)
                    return dohAddrs
                }
                val rawSys = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrDefault(emptyList())
                val sys = orderAddresses(rawSys, preferIpv6)
                if (sys.isNotEmpty()) {
                    cache[hostname] = Entry(now, sys)
                    return sys
                }
                return Dns.SYSTEM.lookup(hostname)
            }
        }

        // HTTP/1.1 isolates the 4 Netlify-proxied CMS sources onto separate sockets so one stalled
        // upstream or packet loss cannot Head-of-Line block and cancel all sibling calls.
        private val cmsClient: OkHttpClient = OkHttpClient.Builder()
            .dns(SmartDns)
            .protocols(listOf(Protocol.HTTP_1_1))
            .dispatcher(Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 12
            })
            .connectTimeout(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(10_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(14_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()

        internal data class TypeFlags(
            val isTrailer: Boolean,
            val isMicroDrama: Boolean,
            val isAnime: Boolean,
            val isTv: Boolean,
            val isMovie: Boolean,
        ) {
            val isNoise: Boolean get() = isTrailer || isMicroDrama
        }

        internal fun classifyType(typeName: String, title: String = ""): TypeFlags {
            val isTrailer = typeName.contains("预告") || typeName.contains("花絮") ||
                typeName.contains("解说") || typeName.contains("资讯") ||
                typeName.contains("足球") || typeName.contains("体育") || typeName.contains("篮球") ||
                title.contains("预告")
            val isMicroDrama = typeName.contains("短剧") || typeName.contains("漫剧") || typeName.contains("反转")
            val isAnime = !isTrailer && !isMicroDrama && (
                typeName.contains("动漫") || typeName.contains("动画") ||
                    typeName.contains("番剧") || typeName.contains("少儿")
                )
            val isTv = !isTrailer && !isMicroDrama && (
                (typeName.contains("剧") && !typeName.contains("片")) ||
                    typeName.contains("连续") ||
                    typeName.contains("综艺") || isAnime
                )
            val isMovie = !isTrailer && !isMicroDrama && (
                typeName.contains("电影") ||
                    (typeName.contains("片") && !typeName.contains("纪录") && (!isTv || typeName.contains("动画片")))
                )
            return TypeFlags(isTrailer, isMicroDrama, isAnime, isTv, isMovie)
        }
    }

    /** Debug self-test: logs whether CMS search can reach a source and parse results. */
    suspend fun selfTest() {
        val hits = runCatching { searchTitles("肖申克") }.getOrDefault(emptyList())
        android.util.Log.i("CmsStream", "SELFTEST hits=${hits.size} first=${hits.firstOrNull()?.title}")
        if (hits.isNotEmpty()) {
            val item = com.shieldstream.tv.model.CatalogItem(
                id = "selftest", imdbId = null, type = com.shieldstream.tv.model.MediaType.MOVIE,
                title = hits.first().title, overview = "", posterUrl = null, backdropUrl = null,
                year = null, rating = 0f, genres = emptyList(),
            )
            val sources = runCatching { find(item) }.getOrDefault(emptyList())
            android.util.Log.i("CmsStream", "SELFTEST sources=${sources.size} url=${sources.firstOrNull()?.directUrl?.take(80)} spanish=${sources.firstOrNull()?.advertisesSpanishAudio} hash=${sources.firstOrNull()?.infoHash}")
        }
    }

    /** Titles that exist in the CMS catalog (has playable resources). Used for search. */
    data class Hit(
        val title: String,
        val id: String,
        val type: String,
        val remarks: String,
        val posterUrl: String? = null,
        val year: Int? = null,
    )

    /** Cached CMS title metadata (description + episodes + raw detail per site) to avoid duplicate lookups across Details/Play. */
    private data class TitleBundle(
        val at: Long,
        val description: String,
        val episodes: List<EpisodeInfo>,
        val actors: List<String> = emptyList(),
        val directors: List<String> = emptyList(),
    )
    private data class CachedSiteDetail(val at: Long, val detail: JsonObject)
    private data class InitialEntry(val title: String, val pinyin: String, val initials: String)
    private data class InitialPool(val at: Long, val entries: List<InitialEntry>)

    private val titleBundleCache = ConcurrentHashMap<String, TitleBundle>()
    private val titleBundleLocks = ConcurrentHashMap<String, Mutex>()
    private val siteDetailCache = ConcurrentHashMap<String, CachedSiteDetail>()
    private val siteDetailLocks = ConcurrentHashMap<String, Mutex>()
    private val creditsCache = ConcurrentHashMap<String, List<String>>()
    private val siteCooldownUntil = ConcurrentHashMap<String, Long>()
    private val siteTimeoutStreaks = ConcurrentHashMap<String, Int>()
    @Volatile
    private var initialPool: InitialPool? = null
    private val initialPoolLock = Mutex()

    private sealed interface SiteResponse {
        data class Ok(val body: String) : SiteResponse
        data object Unavailable : SiteResponse
    }

    internal fun isSiteCoolingDown(base: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = siteCooldownUntil[base] ?: return false
        if (nowMs >= until) {
            siteCooldownUntil.remove(base, until)
            return false
        }
        return true
    }

    internal fun markSiteUnavailable(base: String, nowMs: Long = System.currentTimeMillis()) {
        siteCooldownUntil[base] = nowMs + SITE_COOLDOWN_MS
    }

    internal fun clearSiteFailures(base: String) {
        siteTimeoutStreaks.remove(base)
        siteCooldownUntil.remove(base)
    }

    internal fun recordSiteFailure(base: String, isTransientTimeout: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (!isTransientTimeout) {
            markSiteUnavailable(base, nowMs)
            return
        }
        val streak = (siteTimeoutStreaks[base] ?: 0) + 1
        siteTimeoutStreaks[base] = streak
        if (streak >= TRANSIENT_TIMEOUT_STREAK_LIMIT) {
            markSiteUnavailable(base, nowMs)
        }
    }

    private suspend fun activeSources(): List<CmsSource> {
        val configured = settings?.let { repo ->
            runCatching { repo.cmsSources.first() }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: CmsSources.DEFAULT_SOURCES
        return configured.filter { it.enabled }
    }

    private suspend fun searchSources(): List<String> =
        activeSources().take(4).map { it.url }

    suspend fun checkSite(rawUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        val normalized = CmsSources.normalizeUrl(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid CMS API URL"))
        runCatching {
            val req = Request.Builder()
                .url("$normalized?ac=vod&pg=1")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            cmsClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                val body = resp.body?.string()
                val rows = parseList(body) ?: error("Invalid CMS JSON response")
                siteCooldownUntil.remove(normalized)
                rows.size
            }
        }.onFailure { e ->
            android.util.Log.w("CmsStream", "checkSite $normalized failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Match pinyin initials / full pinyin (xxrj -> title) against recently updated CMS titles. */
    suspend fun searchByInitials(query: String): List<String> {
        val q = query.lowercase().replace(" ", "")
        if (q.length < 2 || !q.all { it in 'a'..'z' }) return emptyList()
        val entries = getInitialPool()
        val out = mutableListOf<String>()
        for (entry in entries) {
            if (entry.initials == q || entry.initials.startsWith(q) || entry.pinyin.startsWith(q) || entry.pinyin.contains(q)) {
                out += entry.title
                if (out.size >= 8) break
            }
        }
        return out
    }

    private suspend fun getInitialPool(): List<InitialEntry> = initialPoolLock.withLock {
        val now = System.currentTimeMillis()
        initialPool?.takeIf { now - it.at < CACHE_TTL_MS }?.let { return@withLock it.entries }
        val bases = searchSources().take(2)
        if (bases.isEmpty()) return@withLock emptyList()
        val pool = withContext(Dispatchers.IO) {
            val pages = bases.flatMap { base ->
                (1..5).map { pg ->
                    async {
                        val body = (getForSite(base, "$base?ac=vod&pg=$pg") as? SiteResponse.Ok)?.body
                        runCatching { parseList(body) }.getOrNull().orEmpty()
                    }
                }
            }.awaitAll()
            val names = LinkedHashSet<String>()
            pages.forEach { rows -> rows.forEach { r -> names += clean(str(r, "vod_name")) } }
            names.filter { it.isNotBlank() }.map { title ->
                val syllables = title.map { Pinyin.toPinyin(it).lowercase() }.filter { it.isNotBlank() }
                InitialEntry(
                    title = title,
                    pinyin = syllables.joinToString(""),
                    initials = syllables.map { it.first() }.joinToString(""),
                )
            }
        }
        if (pool.isNotEmpty()) initialPool = InitialPool(now, pool)
        pool
    }

    suspend fun searchTitles(query: String): List<Hit> {
        if (query.isBlank()) return emptyList()
        val searchUrls = searchSources()
        if (searchUrls.isEmpty()) return emptyList()
        val trimmed = query.trim()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")

        suspend fun fetchPage(base: String, page: Int): List<Hit> {
            val url = if (page == 1) "$base?ac=vod&wd=$encoded" else "$base?ac=vod&wd=$encoded&pg=$page"
            val body = (getForSite(base, url) as? SiteResponse.Ok)?.body
            val rows = parseList(body) ?: return emptyList()
            return rows.map { r ->
                Hit(
                    title = str(r, "vod_name"),
                    id = str(r, "vod_id"),
                    type = str(r, "type_name"),
                    remarks = str(r, "vod_remarks"),
                    posterUrl = str(r, "vod_pic").trim().takeIf { it.startsWith("http") },
                    year = YEAR_4_REGEX.find(str(r, "vod_year"))?.value?.toIntOrNull(),
                )
            }.filter { it.title.isNotBlank() }
        }

        // Modified build: query all search sources in parallel and merge. If page 1 has no exact
        // title match (e.g. older classics pushed past page 1 by newer releases for "功夫"),
        // probe pages 2..3 for sites that returned a full page.
        val out = LinkedHashMap<String, Hit>()
        var activeBases = searchUrls
        for (page in 1..MAX_SEARCH_PAGES) {
            if (activeBases.isEmpty()) break
            val perSource = withContext(Dispatchers.IO) {
                activeBases.map { base -> async { base to fetchPage(base, page) } }.awaitAll()
            }
            val nextBases = mutableListOf<String>()
            for ((base, hits) in perSource) {
                for (h in hits) out.putIfAbsent("${h.title}|${h.type}", h)
                if (hits.size >= PAGE_CONTINUATION_THRESHOLD) nextBases += base
            }
            val hasExact = out.values.any { hit ->
                !classifyType(hit.type, hit.title).isNoise &&
                    clean(hit.title).equals(clean(trimmed), ignoreCase = true)
            }
            if (hasExact) break
            activeBases = nextBases
        }
        return out.values.toList()
    }

    /** Metadata hints used to disambiguate same-title remakes / animated adaptations in CMS results. */
    data class MatchHint(
        val year: Int? = null,
        val isTv: Boolean? = null,
        val isAnime: Boolean? = null,
        val cast: List<String> = emptyList(),
    )

    /** Cache Douban actor/director names for [id] so detail-stage stream verification can reject wrong homonyms. */
    fun rememberCredits(id: Int, isTv: Boolean, names: List<String>) {
        val cleanNames = names.map { it.trim() }.filter { it.length >= 2 }.distinct().take(8)
        if (cleanNames.isEmpty()) return
        val typeKey = if (isTv) MediaType.TV.name else MediaType.MOVIE.name
        creditsCache["$typeKey:$id"] = cleanNames
    }

    /** Fetch the synopsis (vod_content) for a title from the CMS, plain text. */
    suspend fun getDescription(title: String, hint: MatchHint = MatchHint()): String =
        getTitleBundle(title, hint).description

    /** A CMS episode: number, title and its direct m3u8 URL. */
    data class EpisodeInfo(val number: Int, val title: String, val url: String)

    /** Credits (actors and directors) parsed from CMS detail metadata. */
    data class CreditsInfo(val actors: List<String>, val directors: List<String>)

    /** Fetch actors and directors for a title from the cached CMS detail bundle. */
    suspend fun getCredits(title: String, hint: MatchHint = MatchHint()): CreditsInfo {
        val bundle = getTitleBundle(title, hint)
        return CreditsInfo(bundle.actors, bundle.directors)
    }

    /** Fetch the full episode list of a TV show from the CMS detail (第01集$url#第02集$url...). */
    suspend fun getEpisodes(title: String, hint: MatchHint = MatchHint()): List<EpisodeInfo> =
        getTitleBundle(title, hint).episodes

    /** Fetch both description and episodes across CMS sources and cache across Details/Playback. */
    private suspend fun getTitleBundle(title: String, hint: MatchHint = MatchHint()): TitleBundle {
        val raw = title.trim()
        val normTitle = clean(raw).ifBlank { raw }
        if (normTitle.isBlank()) return TitleBundle(0L, "", emptyList())
        val key = "$normTitle|${hint.year ?: ""}|${hint.isTv ?: ""}|${hint.isAnime ?: ""}"
        val searchUrls = searchSources()
        if (searchUrls.isEmpty()) return TitleBundle(0L, "", emptyList())
        return titleBundleLocks.getOrPut(key) { Mutex() }.withLock {
            val now = System.currentTimeMillis()
            titleBundleCache[key]?.takeIf { now - it.at < CACHE_TTL_MS }?.let { return@withLock it }
            val loaded = withContext(Dispatchers.IO) {
                var desc = ""
                var eps: List<EpisodeInfo> = emptyList()
                var actors: List<String> = emptyList()
                var directors: List<String> = emptyList()
                suspend fun probeSources(bases: List<String>) {
                    val details = bases.map { base ->
                        async { fetchDetailForTitle(base, raw, hint) }
                    }.awaitAll()
                    for (v in details) {
                        if (v == null) continue
                        if (desc.isBlank()) desc = parseDescription(v)
                        if (actors.isEmpty()) actors = parsePeople(str(v, "vod_actor"))
                        if (directors.isEmpty()) directors = parsePeople(str(v, "vod_director"))
                        val candidateEps = parseEpisodes(v)
                        if (candidateEps.size > eps.size) eps = candidateEps
                    }
                }
                withTimeoutOrNull(12_000L) {
                    probeSources(searchUrls.take(2))
                    // Fall back to remaining fast search sources when the primary two lack episode lists.
                    if (desc.isBlank() || eps.isEmpty()) {
                        probeSources(searchUrls.drop(2))
                    }
                }
                TitleBundle(System.currentTimeMillis(), desc, eps, actors, directors)
            }
            if (loaded.description.isNotBlank() || loaded.episodes.isNotEmpty() || loaded.actors.isNotEmpty()) {
                titleBundleCache[key] = loaded
            }
            loaded
        }
    }

    private fun parsePeople(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',', '，', '/', '、')
            .map { PythonBytesDecoder.decode(it).trim() }
            .filter { it.isNotBlank() && !it.equals("未知", ignoreCase = true) && !it.equals("暂无", ignoreCase = true) }
            .distinct()
    }

    internal suspend fun fetchDetailForTitle(
        base: String,
        rawTitle: String,
        hint: MatchHint = MatchHint(),
    ): JsonObject? {
        if (isSiteCoolingDown(base)) return null
        val queries = queryCandidates(rawTitle)
        if (queries.isEmpty()) return null
        val cacheKey = "$base|${queries.first()}|${hint.year ?: ""}|${hint.isTv ?: ""}|${hint.isAnime ?: ""}|${hint.cast.firstOrNull().orEmpty()}"
        siteDetailCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.at < CACHE_TTL_MS }?.let { return it.detail }
        return siteDetailLocks.getOrPut(cacheKey) { Mutex() }.withLock {
            if (isSiteCoolingDown(base)) return@withLock null
            val now = System.currentTimeMillis()
            siteDetailCache[cacheKey]?.takeIf { now - it.at < CACHE_TTL_MS }?.let { return@withLock it.detail }

            var candidates: List<JsonObject> = emptyList()
            for (q in queries) {
                val encoded = URLEncoder.encode(q, "UTF-8")
                val accumulated = mutableListOf<JsonObject>()
                for (page in 1..MAX_DETAIL_SEARCH_PAGES) {
                    val url = if (page == 1) "$base?ac=vod&wd=$encoded" else "$base?ac=vod&wd=$encoded&pg=$page"
                    val resp = getForSite(base, url)
                    if (resp !is SiteResponse.Ok) {
                        if (page == 1) return@withLock null else break
                    }
                    val rows = parseList(resp.body) ?: break
                    if (rows.isEmpty()) break
                    accumulated += rows
                    val topMatches = pickTopMatches(accumulated, rawTitle, hint, limit = DETAIL_CANDIDATE_LIMIT)
                    val firstMatch = topMatches.firstOrNull()
                    val matchedYear = firstMatch?.let {
                        YEAR_4_REGEX.find(str(it, "vod_year"))?.value?.toIntOrNull()
                    }
                    val yearSatisfied = hint.year == null || matchedYear == hint.year
                    if (firstMatch != null && (yearSatisfied || (matchedYear == null && page >= MAX_SEARCH_PAGES))) {
                        candidates = topMatches
                        break
                    }
                    if (rows.size < PAGE_CONTINUATION_THRESHOLD || page == MAX_DETAIL_SEARCH_PAGES) {
                        candidates = topMatches
                        break
                    }
                }
                if (candidates.isNotEmpty()) break
            }
            if (candidates.isEmpty()) return@withLock null
            val idsParam = candidates.mapNotNull { str(it, "vod_id").takeIf(String::isNotBlank) }.distinct().joinToString(",")
            if (idsParam.isBlank()) return@withLock null
            val detailResp = getForSite(base, "$base?ac=detail&ids=" + URLEncoder.encode(idsParam, "UTF-8"))
            if (detailResp !is SiteResponse.Ok) return@withLock null
            val detailRows = parseList(detailResp.body).orEmpty()
            val v = if (detailRows.isNotEmpty()) {
                verifyDetailMatch(detailRows, candidates, hint)
            } else {
                candidates.first()
            } ?: return@withLock null
            siteDetailCache[cacheKey] = CachedSiteDetail(now, v)
            v
        }
    }

    private fun parseDescription(v: JsonObject): String {
        val raw = str(v, "vod_content")
        if (raw.isBlank()) return ""
        return raw.replace(Regex("<[^>]*>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&")
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun parseEpisodes(v: JsonObject): List<EpisodeInfo> {
        val play = str(v, "vod_play_url")
        if (play.isBlank()) return emptyList()
        for (group in play.split("\$\$\$")) {
            val groupEps = mutableListOf<EpisodeInfo>()
            for (ep in group.split("#")) {
                val idx = ep.lastIndexOf('$')
                if (idx <= 0) continue
                val label = ep.substring(0, idx).trim()
                val url = ep.substring(idx + 1).trim()
                if (!url.startsWith("http")) continue
                if (!url.contains(".m3u8") && !url.contains(".mp4")) continue
                val num = Regex("\\d+").find(label)?.value?.toIntOrNull() ?: (groupEps.size + 1)
                if (groupEps.none { it.number == num }) groupEps += EpisodeInfo(num, label, url)
            }
            if (groupEps.isNotEmpty()) return groupEps.sortedBy { it.number }
        }
        return emptyList()
    }

    /** Stream CMS sources as each site responds so playback can start without waiting for slow mirrors. */
    fun findFlow(item: CatalogItem, episode: com.shieldstream.tv.model.Episode? = null): Flow<List<StreamSource>> = channelFlow {
        val rawTitle = item.title.trim()
        val hint = matchHintFor(item)
        android.util.Log.i("CmsStream", "find(title=${item.title}, year=${hint.year}, tv=${hint.isTv}, anime=${hint.isAnime})")
        if (rawTitle.isBlank()) return@channelFlow
        val active = activeSources()
        if (active.isEmpty()) return@channelFlow
        // Never skip every single source at once due to a transient cooldown burst.
        if (active.all { isSiteCoolingDown(it.url) }) {
            active.forEach { clearSiteFailures(it.url) }
        }
        val lock = Mutex()
        val bySite = arrayOfNulls<List<StreamSource>>(active.size)
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(18_000L) {
                active.mapIndexed { idx, cmsSource ->
                    val label = cmsSource.name
                    val base = cmsSource.url
                    launch {
                        val probed = withTimeoutOrNull(16_000L) {
                            runCatching { searchAndBuild(base, rawTitle, episode, label, hint) }.getOrDefault(emptyList())
                        }
                        val sources = probed.orEmpty()
                        android.util.Log.i("CmsStream", "$label -> ${sources.size} sources")
                        if (sources.isNotEmpty()) {
                            val snapshot = lock.withLock {
                                bySite[idx] = sources
                                val all = mutableListOf<StreamSource>()
                                val seenUrls = HashSet<String>()
                                for (siteList in bySite) {
                                    if (siteList == null) continue
                                    for (src in siteList) {
                                        val key = src.directUrl.orEmpty()
                                        if (key.isNotBlank() && seenUrls.add(key)) all += src
                                    }
                                }
                                all
                            }
                            if (snapshot.isNotEmpty()) send(snapshot)
                        }
                    }
                }.joinAll()
            }
        }
    }

    suspend fun find(item: CatalogItem, episode: com.shieldstream.tv.model.Episode? = null): List<StreamSource> {
        var latest: List<StreamSource> = emptyList()
        findFlow(item, episode).collect { latest = it }
        return latest
    }

    private suspend fun searchAndBuild(
        base: String,
        title: String,
        episode: com.shieldstream.tv.model.Episode?,
        siteLabel: String = "CMS",
        hint: MatchHint = MatchHint(),
    ): List<StreamSource> {
        val v = fetchDetailForTitle(base, title, hint) ?: return emptyList()
        val vid = str(v, "vod_id")
        val urls = pickPlayUrls(v, episode?.number)
        if (urls.isEmpty()) return emptyList()
        android.util.Log.i("CmsStream", "picked ${urls.size} urls (ep=${episode?.number}): ${urls.first().second.take(100)}")
        val name = str(v, "vod_name").ifBlank { title }
        return urls.mapIndexed { idx, (lineLabel, url) ->
            val tag = if (urls.size > 1 && lineLabel.isNotBlank()) "$siteLabel · $lineLabel" else siteLabel
            StreamSource(
                id = "cms:$siteLabel:$vid:$idx",
                title = if (tag.isNotBlank()) "$tag · $name" else name,
                // Modified build: unique infoHash so distinctBy() doesn't collapse CMS sources,
                // and an "ES" language tag so the "Spanish only" source filter doesn't drop them.
                infoHash = "cms-$siteLabel-$vid-$idx",
                fileIdx = null,
                magnet = "",
                quality = Quality.FHD_1080,
                hdrType = HdrType.SDR,
                sizeBytes = 0L,
                seeders = null,
                isCached = true,
                directUrl = url,
                fileName = name,
                languages = listOf("ES"),
                provider = "CMS·$siteLabel",
            )
        }
    }

    /** CMS V10: vod_play_from and vod_play_url are '$$$' separated groups. Expand all direct http m3u8/mp4 lines. */
    internal fun pickPlayUrls(v: JsonObject, episodeNumber: Int? = null): List<Pair<String, String>> {
        val from = str(v, "vod_play_from")
        val play = str(v, "vod_play_url")
        if (play.isBlank()) return emptyList()
        val groups = play.split("\$\$\$")
        val names = from.split("\$\$\$")
        val picked = ArrayList<Pair<String, String>>(groups.size)
        val seen = HashSet<String>()
        for (i in groups.indices) {
            val label = names.getOrNull(i).orEmpty().trim()
            if (label.contains("share", true) || label.equals("feifan", true)) continue
            val entries = groups[i].split("#").mapNotNull { ep ->
                val idx = ep.lastIndexOf('$')
                if (idx < 0) null else {
                    val name = ep.substring(0, idx).trim()
                    val u = ep.substring(idx + 1).trim()
                    if (u.startsWith("http") && (u.contains(".m3u8") || u.contains(".mp4"))) name to u else null
                }
            }
            // Modified build: pick the URL for the selected episode (第NN集), not always the first.
            // If a single unnumbered label ("正片"/"HD") is played as episode 1, fall back to it.
            val chosenUrl = if (episodeNumber != null) {
                entries.firstOrNull { (name, _) ->
                    EPISODE_DIGIT_REGEX.find(name)?.value?.toIntOrNull() == episodeNumber
                }?.second ?: entries.singleOrNull()?.takeIf { (name, _) ->
                    episodeNumber == 1 && !EPISODE_DIGIT_REGEX.containsMatchIn(name)
                }?.second
            } else {
                entries.firstOrNull()?.second
            }
            if (chosenUrl != null && seen.add(chosenUrl)) {
                picked += label to chosenUrl
            }
        }
        if (picked.isNotEmpty()) return picked
        if (episodeNumber != null) {
            // If requested episode isn't available yet on this source, fall back to first playable line only for movies.
            return emptyList()
        }
        // Fallback: any http url
        for (ep in play.split("#", "\$\$\$")) {
            val idx = ep.lastIndexOf('$')
            val u = (if (idx >= 0 && idx < ep.length - 1) ep.substring(idx + 1) else ep).trim()
            if (u.startsWith("http") && seen.add(u)) return listOf("" to u)
        }
        return emptyList()
    }

    private suspend fun getForSite(base: String, url: String): SiteResponse {
        if (isSiteCoolingDown(base)) return SiteResponse.Unavailable
        return suspendCancellableCoroutine { cont ->
            val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
            val call = cmsClient.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!call.isCanceled()) {
                        android.util.Log.w("CmsStream", "GET $url failed: ${e.javaClass.simpleName}: ${e.message}")
                        recordSiteFailure(base, isTransientTimeout = e is InterruptedIOException)
                    }
                    if (cont.isActive) cont.resume(SiteResponse.Unavailable)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val result = if (!resp.isSuccessful) {
                            android.util.Log.w("CmsStream", "GET $url -> HTTP ${resp.code}")
                            if (resp.code >= 500 || resp.code == 403 || resp.code == 404) {
                                markSiteUnavailable(base)
                            }
                            SiteResponse.Unavailable
                        } else {
                            clearSiteFailures(base)
                            SiteResponse.Ok(resp.body?.string().orEmpty())
                        }
                        if (cont.isActive) cont.resume(result)
                    }
                }
            })
        }
    }

    private fun parseList(body: String?): List<JsonObject>? {
        if (body.isNullOrBlank()) return null
        return runCatching {
            json.parseToJsonElement(body).jsonObject["list"]?.jsonArray
                ?.map { it.jsonObject }
        }.getOrNull()
    }

    private fun str(v: JsonObject, key: String): String =
        v[key]?.jsonPrimitive?.contentOrNull ?: ""

    internal fun queryCandidates(rawTitle: String): List<String> {
        val out = LinkedHashSet<String>()
        val noYear = rawTitle.replace(Regex("[（(].*?[)）]"), "").trim()
        val cjkOnly = clean(noYear)
        if (cjkOnly.isNotBlank()) out += cjkOnly
        val noSeason = clean(noYear.replace(Regex("(?:第[一二三四五六七八九十百\\d]+季|Season\\s*\\d+|S\\d+|年番\\s*\\d*)$", RegexOption.IGNORE_CASE), ""))
        if (noSeason.isNotBlank()) out += noSeason
        val beforeColon = clean(noYear.replace(Regex("[:：].*$"), ""))
        if (beforeColon.length >= 2) out += beforeColon
        return out.toList()
    }

    internal fun pickBestMatch(
        rows: List<JsonObject>,
        rawTitle: String,
        hint: MatchHint = MatchHint(),
    ): JsonObject? = pickTopMatches(rows, rawTitle, hint, limit = 1).firstOrNull()

    internal fun pickTopMatches(
        rows: List<JsonObject>,
        rawTitle: String,
        hint: MatchHint = MatchHint(),
        limit: Int = DETAIL_CANDIDATE_LIMIT,
    ): List<JsonObject> {
        val targetNorm = normalizeForMatch(rawTitle)
        val targetBase = normalizeForMatch(rawTitle.replace(Regex("(?:第[一二三四五六七八九十百\\d]+季|Season\\s*\\d+|S\\d+|年番\\s*\\d*)$", RegexOption.IGNORE_CASE), ""))
        val targetColonBase = normalizeForMatch(rawTitle.replace(Regex("[:：].*$"), ""))
        val targetSeason = extractSeasonNumber(rawTitle)
        val trailingYearRegex = Regex("(?:19\\d{2}|20\\d{2})$")

        val scored = ArrayList<Pair<Int, JsonObject>>()
        for (row in rows) {
            val vodName = str(row, "vod_name")
            val candNorm = normalizeForMatch(vodName)
            if (candNorm.isBlank()) continue
            val candNoTrailingYear = candNorm.replace(trailingYearRegex, "")
            val candBase = normalizeForMatch(vodName.replace(Regex("(?:第[一二三四五六七八九十百\\d]+季|Season\\s*\\d+|S\\d+|年番\\s*\\d*)$", RegexOption.IGNORE_CASE), ""))
            val candSeason = extractSeasonNumber(vodName)

            val vodYear = Regex("(19\\d{2}|20\\d{2})").find(str(row, "vod_year"))?.value?.toIntOrNull()
                ?: trailingYearRegex.find(candNorm)?.value?.toIntOrNull()
            val targetYear = hint.year
            val editionSuffix = if (candNorm.startsWith(targetNorm) && candNorm.length > targetNorm.length) {
                candNorm.removePrefix(targetNorm)
            } else {
                ""
            }
            val isEditionVariant = editionSuffix.isNotEmpty() &&
                editionSuffix.matches(Regex("^(?:国语|粤语|双语|普通话|台配|中字|中英|特效|修复|加长|完整|未删减|导演剪辑|蓝光|高清|超清|抢先|原盘|版|4k|2k|1080p|720p|hd|\\d+).*"))
            val allowShortSubstring = targetNorm.length >= 2 &&
                isEditionVariant &&
                targetYear != null && vodYear != null && kotlin.math.abs(vodYear - targetYear) <= 1
            val allowSubstring = targetNorm.length >= 4 || allowShortSubstring
            var score = when {
                candNorm == targetNorm -> 100
                candBase == targetBase && targetSeason != null && candSeason == targetSeason -> 95
                candNoTrailingYear.isNotBlank() && candNoTrailingYear == targetNorm -> 95
                candNorm == targetBase && targetSeason == 1 -> 90
                candBase == targetBase && targetSeason == null -> 85
                targetColonBase.length >= 2 && (candBase == targetColonBase || candNorm == targetColonBase) -> 80
                candNorm.length >= 2 && targetNorm.contains(candNorm) -> 65
                allowSubstring && candNorm.contains(targetNorm) -> 60
                targetBase.length >= 3 && candBase.contains(targetBase) -> 55
                else -> 0
            }
            if (score <= 0) continue

            if (targetSeason != null && candSeason != null && targetSeason != candSeason) {
                score -= 50
            }

            // Disambiguate same-title remakes / animated adaptations using year & category metadata.
            val typeName = str(row, "type_name")
            val flags = classifyType(typeName, vodName)
            val candIsTrailer = flags.isTrailer
            val candIsMicroDrama = flags.isMicroDrama
            val candIsAnime = flags.isAnime
            val candIsTv = flags.isTv
            val candIsMovie = flags.isMovie
            val hasLiveActionMarker = vodName.contains("真人版") || vodName.contains("剧版")
            val hasAnimeMarker = vodName.contains("动漫") || vodName.contains("动画")

            // Movies must never match TV episodes/seasons (e.g. "功夫第一季" for 2004 movie "功夫").
            if (hint.isTv == false && (candSeason != null || (candIsTv && !candIsMovie))) continue

            if (candIsTrailer) score -= 80
            if (candIsMicroDrama) score -= 45

            if (targetYear != null && vodYear != null) {
                val diff = kotlin.math.abs(vodYear - targetYear)
                // Long-running multi-season anime (e.g. 年番/第N季) often stay grouped under the premiere year in CMS.
                val continuousAnimeOlderYear = hint.isAnime == true && candIsAnime && candSeason == null && vodYear < targetYear
                if (diff >= 3 && !continuousAnimeOlderYear) continue
                score += when {
                    diff == 0 -> 25
                    diff == 1 -> 15
                    else -> 0
                }
            }

            if (typeName.isNotBlank() || hasLiveActionMarker || hasAnimeMarker) {
                when (hint.isAnime) {
                    false -> score += if (candIsAnime || hasAnimeMarker) -45 else if (!candIsMicroDrama && !candIsTrailer) 10 else 0
                    true -> score += when {
                        hasLiveActionMarker -> -45
                        candIsAnime -> 30
                        else -> -45
                    }
                    null -> Unit
                }
                when (hint.isTv) {
                    true -> if (candIsMovie && !candIsTv) score -= 30
                    false -> if (candIsTv && !candIsMovie && hint.isAnime != true) score -= 25
                    null -> Unit
                }
            }

            if (score >= 50) {
                scored += score to row
            }
        }
        return scored.sortedByDescending { it.first }.take(limit).map { it.second }
    }

    /**
     * Verifies batch-fetched CMS detail rows against [MatchHint.year] and [MatchHint.cast]
     * (populated from `vod_year`, `vod_actor`, and `vod_director` in `?ac=detail`).
     */
    internal fun verifyDetailMatch(
        detailRows: List<JsonObject>,
        orderedCandidates: List<JsonObject>,
        hint: MatchHint,
    ): JsonObject? {
        val byId = detailRows.associateBy { str(it, "vod_id") }
        val ordered = orderedCandidates.mapNotNull { cand ->
            byId[str(cand, "vod_id")] ?: cand
        }.ifEmpty { detailRows }

        val targetCast = hint.cast.map(::normalizePersonName).filter { it.length >= 2 }
        var firstYearValid: JsonObject? = null
        for (row in ordered) {
            val vodYear = Regex("(19\\d{2}|20\\d{2})").find(str(row, "vod_year"))?.value?.toIntOrNull()
            val targetYear = hint.year
            if (targetYear != null && vodYear != null) {
                val diff = kotlin.math.abs(vodYear - targetYear)
                val typeName = str(row, "type_name")
                val isAnime = typeName.contains("动漫") || typeName.contains("动画") || typeName.contains("番剧")
                val continuousAnimeOlderYear = hint.isAnime == true && isAnime && vodYear < targetYear
                if (diff >= 3 && !continuousAnimeOlderYear) continue
            }

            if (targetCast.isNotEmpty()) {
                val cmsPeople = (str(row, "vod_actor") + "," + str(row, "vod_director"))
                    .split(',', '，', '/', '、', ' ')
                    .map(::normalizePersonName)
                    .filter { it.length >= 2 }
                if (cmsPeople.isNotEmpty()) {
                    val hasOverlap = targetCast.any { t ->
                        cmsPeople.any { c -> c == t || (t.length >= 2 && c.length >= 2 && (c.contains(t) || t.contains(c))) }
                    }
                    if (!hasOverlap) continue
                    return row
                }
            }
            if (firstYearValid == null) firstYearValid = row
        }
        return firstYearValid
    }

    private fun normalizePersonName(name: String): String =
        name.trim()
            .lowercase()
            .replace(Regex("[·・.\\s]"), "")

    internal fun matchHintFor(item: CatalogItem): MatchHint = MatchHint(
        year = item.year,
        isTv = item.type == MediaType.TV,
        // Keep anime intent unknown (null) when genres haven't been populated yet rather than penalizing anime.
        isAnime = if (item.genres.isEmpty()) {
            null
        } else {
            item.genres.any {
                it.contains("动画") || it.contains("动漫") || it.equals("Animation", ignoreCase = true)
            }
        },
        cast = creditsCache["${item.type.name}:${item.id}"].orEmpty(),
    )

    private fun normalizeForMatch(t: String): String {
        val noYear = t.replace(Regex("[（(].*?[)）]"), "").trim()
        val unified = noYear
            .replace("第一季", "1").replace("第1季", "1")
            .replace("第二季", "2").replace("第2季", "2")
            .replace("第三季", "3").replace("第3季", "3")
            .replace("第四季", "4").replace("第4季", "4")
            .replace("第五季", "5").replace("第5季", "5")
            .replace("第六季", "6").replace("第6季", "6")
            .replace("第七季", "7").replace("第7季", "7")
            .replace("第八季", "8").replace("第8季", "8")
            .replace("第九季", "9").replace("第9季", "9")
            .replace("第十季", "10").replace("第10季", "10")
        return clean(unified)
    }

    private fun extractSeasonNumber(t: String): Int? {
        Regex("第([一二三四五六七八九十\\d]+)季").find(t)?.groupValues?.getOrNull(1)?.let { token ->
            return when (token) {
                "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4; "五" -> 5
                "六" -> 6; "七" -> 7; "八" -> 8; "九" -> 9; "十" -> 10
                else -> token.toIntOrNull()
            }
        }
        Regex("(?:Season\\s*|S)(\\d+)", RegexOption.IGNORE_CASE).find(t)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            return it
        }
        return null
    }

    private fun clean(t: String): String {
        var v = t
            .replace(Regex("[（(].*?[)）]"), "")
            .replace("：", "")
            .replace(":", "")
            .trim()
        // Modified build: Douban titles carry the original English name; CMS sources index only the
        // Chinese title. Keep the CJK part, drop the ASCII suffix.
        if (v.any { it.code > 0x2E80 }) {
            v = v.replace(Regex(" *[A-Za-z][A-Za-z0-9 '’.,!?-]*$"), "").trim()
            v = v.filter { ch -> ch.code in 0x4E00..0x9FFF || ch.code in 0x3400..0x4DBF || ch.isDigit() }
        }
        return v.replace(" ", "").trim()
    }
}

private const val MAX_SEARCH_PAGES = 3
private const val MAX_DETAIL_SEARCH_PAGES = 6
private const val PAGE_CONTINUATION_THRESHOLD = 15
private const val DETAIL_CANDIDATE_LIMIT = 4
private val YEAR_4_REGEX = Regex("(19\\d{2}|20\\d{2})")
private val EPISODE_DIGIT_REGEX = Regex("\\d+")
