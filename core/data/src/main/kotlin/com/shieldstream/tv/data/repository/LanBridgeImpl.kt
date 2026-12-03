package com.shieldstream.tv.data.repository

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import com.shieldstream.tv.domain.LanBridge
import com.shieldstream.tv.domain.LanCastRequest
import com.shieldstream.tv.domain.LanDevice
import com.shieldstream.tv.domain.LanSyncStats
import com.shieldstream.tv.domain.ManualSkipRepository
import com.shieldstream.tv.domain.MyListEntry
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CmsSource
import com.shieldstream.tv.model.CmsSources
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LanBridgeImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val myList: MyListRepository,
    private val watchProgress: WatchProgressRepository,
    private val manualSkip: ManualSkipRepository,
    baseClient: OkHttpClient,
    private val json: Json,
) : LanBridge {

    private val lanClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()

    private val nsdManager: NsdManager? by lazy {
        runCatching { context.getSystemService(Context.NSD_SERVICE) as? NsdManager }.getOrNull()
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var server: LocalLanServer? = null
    private var udpSocket: DatagramSocket? = null
    private var udpResponderJob: Job? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var discoveryJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private val _serverAddress = MutableStateFlow<String?>(null)
    override val serverAddress: StateFlow<String?> = _serverAddress.asStateFlow()

    private val _incomingCasts = MutableSharedFlow<LanCastRequest>(extraBufferCapacity = 8)
    override val incomingCasts: SharedFlow<LanCastRequest> = _incomingCasts.asSharedFlow()

    private val _discoveredDevices = MutableStateFlow<List<LanDevice>>(emptyList())
    override val discoveredDevices: StateFlow<List<LanDevice>> = _discoveredDevices.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    override val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    @Synchronized
    override fun startReceiver(deviceName: String, appVersion: String) {
        if (server != null) return
        val address = localIpv4Address() ?: return
        val cleanName = deviceName.trim().ifBlank { "MEOW TV" }
        var localServer: LocalLanServer? = null
        try {
            localServer = LocalLanServer(address, PREFERRED_HTTP_PORT, cleanName, appVersion).also {
                it.start(5_000)
            }
        } catch (_: Exception) {
            runCatching { localServer?.stop() }
            localServer = null
        }
        if (localServer == null) {
            localServer = LocalLanServer(address, 0, cleanName, appVersion)
            try {
                localServer.start(5_000)
            } catch (e: Exception) {
                Log.w(TAG, "LAN receiver failed to start: ${e.message}")
                runCatching { localServer.stop() }
                server = null
                _serverAddress.value = null
                return
            }
        }
        server = localServer
        val port = localServer.listeningPort
        _serverAddress.value = "$address:$port"
        registerNsd(cleanName, port)
        startUdpResponder(cleanName, address, port, appVersion)
    }

    @Synchronized
    internal fun startLoopbackForTest(deviceName: String, appVersion: String): String {
        stopReceiver()
        val localServer = LocalLanServer("127.0.0.1", 0, deviceName, appVersion)
        localServer.start(5_000)
        server = localServer
        val addr = "127.0.0.1:${localServer.listeningPort}"
        _serverAddress.value = addr
        return addr
    }

    @Synchronized
    override fun stopReceiver() {
        udpResponderJob?.cancel()
        udpResponderJob = null
        runCatching { udpSocket?.close() }
        udpSocket = null
        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null
        runCatching { server?.stop() }
        server = null
        _serverAddress.value = null
    }

    @Synchronized
    override fun startDiscovery() {
        stopDiscovery()
        _discoveredDevices.value = emptyList()
        _scanning.value = true
        acquireMulticastLock()
        val mgr = nsdManager
        if (mgr != null) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains(SERVICE_TYPE_PREFIX)) return
                    resolveService(mgr, serviceInfo)
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    val targetName = serviceInfo.serviceName
                    _discoveredDevices.value = _discoveredDevices.value.filterNot { it.name == targetName }
                }
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            discoveryListener = listener
            runCatching {
                mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure {
                discoveryListener = null
            }
        }
        discoveryJob = scope.launch {
            try {
                coroutineScope {
                    val udpTask = launch { discoverViaUdpBroadcast() }
                    val scanTask = launch { scanLocalSubnetsForReceiver() }
                    udpTask.join()
                    scanTask.join()
                }
            } finally {
                _scanning.value = false
            }
        }
    }

    @Synchronized
    override fun stopDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        releaseMulticastLock()
        _scanning.value = false
    }

    override suspend fun probeDevice(hostOrEndpoint: String): Result<LanDevice> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = normalizeEndpoint(hostOrEndpoint)
            val req = Request.Builder().url("http://$endpoint/api/info").get().build()
            lanClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                val body = resp.body?.string().orEmpty()
                val dto = json.decodeFromString(LanInfoDto.serializer(), body)
                val host = endpoint.substringBefore(':')
                val port = endpoint.substringAfter(':').toInt()
                LanDevice(name = dto.name, host = host, port = port, appVersion = dto.version)
            }
        }
    }

    override suspend fun castToDevice(endpoint: String, request: LanCastRequest): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = normalizeEndpoint(endpoint)
            val payload = json.encodeToString(
                LanCastDto(
                    id = request.item.id,
                    imdbId = request.item.imdbId,
                    type = request.item.type.name,
                    title = request.item.title,
                    overview = request.item.overview,
                    posterUrl = request.item.posterUrl,
                    backdropUrl = request.item.backdropUrl,
                    year = request.item.year,
                    rating = request.item.rating,
                    genres = request.item.genres,
                    season = request.season,
                    episode = request.episode,
                    playImmediately = request.playImmediately,
                ),
            )
            val req = Request.Builder()
                .url("http://$clean/api/cast")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            lanClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
            }
        }
    }

    override suspend fun pushSyncToDevice(endpoint: String): Result<LanSyncStats> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = normalizeEndpoint(endpoint)
            val snapshot = exportSnapshot()
            val body = json.encodeToString(snapshot)
            val req = Request.Builder()
                .url("http://$clean/api/sync")
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            lanClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                val dto = json.decodeFromString(LanSyncStatsDto.serializer(), resp.body?.string().orEmpty())
                dto.toDomain()
            }
        }
    }

    override suspend fun pullSyncFromDevice(endpoint: String): Result<LanSyncStats> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = normalizeEndpoint(endpoint)
            val req = Request.Builder().url("http://$clean/api/sync").get().build()
            val remote = lanClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                json.decodeFromString(LanSyncDto.serializer(), resp.body?.string().orEmpty())
            }
            applySnapshot(remote)
        }
    }

    private suspend fun exportSnapshot(): LanSyncDto {
        val cms = runCatching { settings.cmsSources.first() }.getOrDefault(CmsSources.DEFAULT_SOURCES)
            .filterNot { it.builtIn }
            .map { LanCmsDto(it.id, it.name, it.url, it.enabled) }
        val list = myList.entries.value.map { LanMyListDto(it.type.name, it.id, it.addedAt) }
        val progress = watchProgress.progress.value.mapValues { (_, wp) ->
            LanProgressDto(wp.positionMs, wp.durationMs, wp.updatedAt, wp.sourceId)
        }
        val skips = manualSkip.exportAll().mapValues { (_, cfg) ->
            LanSkipDto(cfg.enabled, cfg.introSec, cfg.outroSec)
        }
        return LanSyncDto(
            cmsSources = cms,
            myList = list,
            watchProgress = progress,
            skipRules = skips,
        )
    }

    private suspend fun applySnapshot(remote: LanSyncDto): LanSyncStats {
        var addedCms = 0
        if (remote.cmsSources.isNotEmpty()) {
            val current = runCatching { settings.cmsSources.first() }.getOrDefault(CmsSources.DEFAULT_SOURCES)
                .ifEmpty { CmsSources.DEFAULT_SOURCES }
            val merged = mergeCmsSources(current, remote.cmsSources.map {
                CmsSource(id = it.id, name = it.name, url = it.url, enabled = it.enabled, builtIn = false)
            })
            addedCms = merged.count { m -> current.none { it.url.equals(m.url, ignoreCase = true) } }
            if (merged != current) settings.setCmsSources(merged)
        }

        val currentListKeys = myList.entries.value.mapTo(HashSet()) { it.key }
        val newMyList = remote.myList.mapNotNull { entry ->
            val type = runCatching { MediaType.valueOf(entry.type) }.getOrNull() ?: return@mapNotNull null
            MyListEntry(type = type, id = entry.id, addedAt = entry.addedAt)
        }.filter { it.key !in currentListKeys }
        if (newMyList.isNotEmpty()) {
            myList.importRemote(newMyList, emptyList())
        }

        val mergedProgress = mergeWatchProgress(
            local = watchProgress.progress.value,
            remote = remote.watchProgress.mapValues { (_, dto) ->
                WatchProgress(dto.positionMs, dto.durationMs, dto.updatedAt, dto.sourceId)
            },
        )
        if (mergedProgress.isNotEmpty()) {
            watchProgress.importRemote(mergedProgress)
        }

        val skipConfigs = remote.skipRules.mapValues { (_, dto) ->
            ManualSkipRepository.Config(dto.enabled, dto.introSec, dto.outroSec)
        }
        if (skipConfigs.isNotEmpty()) {
            manualSkip.importAll(skipConfigs)
        }

        return LanSyncStats(
            cmsSources = addedCms,
            myListItems = newMyList.size,
            watchEntries = mergedProgress.size,
            skipRules = skipConfigs.size,
        )
    }

    private fun registerNsd(name: String, port: Int) {
        val mgr = nsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching { mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(mgr: NsdManager, serviceInfo: NsdServiceInfo) {
        runCatching {
            mgr.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        val port = info.port
                        if (port <= 0) return
                        recordDiscoveredDevice(LanDevice(name = info.serviceName, host = host, port = port))
                    }
                },
            )
        }
    }

    @Synchronized
    private fun recordDiscoveredDevice(device: LanDevice) {
        if (device.port !in 1..65535) return
        val localAddr = _serverAddress.value
        if (localAddr == device.endpoint) return
        val existing = _discoveredDevices.value
        val previous = existing.firstOrNull { it.endpoint == device.endpoint }
        val merged = if (previous != null) {
            device.copy(
                name = device.name.ifBlank { previous.name },
                appVersion = device.appVersion.ifBlank { previous.appVersion },
            )
        } else {
            device
        }
        _discoveredDevices.value = (existing.filterNot { it.endpoint == device.endpoint } + merged)
            .sortedBy { it.name }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val lock = multicastLock ?: wifi.createMulticastLock("meowtv-lan-discovery").apply {
                setReferenceCounted(false)
            }
            if (!lock.isHeld) lock.acquire()
            multicastLock = lock
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            multicastLock?.let { if (it.isHeld) it.release() }
        }
    }

    private fun startUdpResponder(
        cleanName: String,
        address: String,
        port: Int,
        appVersion: String,
    ) {
        udpResponderJob?.cancel()
        runCatching { udpSocket?.close() }
        udpResponderJob = scope.launch {
            val socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 1_000
                    bind(InetSocketAddress(DISCOVERY_UDP_PORT))
                }
            }.getOrNull() ?: return@launch
            udpSocket = socket
            val replyPayload = json.encodeToString(
                LanBeaconDto(name = cleanName, host = address, port = port, version = appVersion),
            ).toByteArray(Charsets.UTF_8)
            val buf = ByteArray(256)
            try {
                while (isActive && udpSocket === socket && !socket.isClosed) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val msg = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).trim()
                    if (msg == DISCOVERY_PING) {
                        val reply = DatagramPacket(replyPayload, replyPayload.size, packet.address, packet.port)
                        runCatching { socket.send(reply) }
                    }
                }
            } catch (e: Exception) {
                if (isActive) Log.d(TAG, "UDP discovery responder stopped: ${e.message}")
            } finally {
                if (udpSocket === socket) udpSocket = null
                runCatching { socket.close() }
            }
        }
    }

    private suspend fun discoverViaUdpBroadcast() = withContext(Dispatchers.IO) {
        val broadcasts = activeBroadcastAddresses()
        val socket = runCatching {
            DatagramSocket().apply {
                broadcast = true
                soTimeout = 250
            }
        }.getOrNull() ?: return@withContext
        val pingBytes = DISCOVERY_PING.toByteArray(Charsets.UTF_8)
        val recvBuf = ByteArray(1024)
        try {
            val startedAt = System.currentTimeMillis()
            for (attempt in 0 until 3) {
                if (!isActive) return@withContext
                broadcasts.forEach { target ->
                    runCatching {
                        socket.send(DatagramPacket(pingBytes, pingBytes.size, target, DISCOVERY_UDP_PORT))
                    }
                }
                val windowEnd = (startedAt + (attempt + 1) * 450L)
                while (isActive && System.currentTimeMillis() < windowEnd) {
                    val packet = DatagramPacket(recvBuf, recvBuf.size)
                    try {
                        socket.receive(packet)
                        val raw = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val dto = json.decodeFromString(LanBeaconDto.serializer(), raw)
                        val host = dto.host.ifBlank { packet.address?.hostAddress.orEmpty() }
                        if (host.isNotBlank() && dto.port in 1..65535) {
                            recordDiscoveredDevice(
                                LanDevice(name = dto.name, host = host, port = dto.port, appVersion = dto.version),
                            )
                        }
                    } catch (_: SocketTimeoutException) {
                        // Continue waiting for replies in this burst window.
                    } catch (_: Exception) {
                        // Ignore malformed UDP replies from unrelated LAN devices.
                    }
                }
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private suspend fun scanLocalSubnetsForReceiver() = withContext(Dispatchers.IO) {
        val localIps = activeSiteLocalIpv4Addresses()
        if (localIps.isEmpty()) return@withContext
        val selfSet = localIps.toSet()
        val candidateIps = localIps
            .map { ip -> ip.substringBeforeLast('.') }
            .distinct()
            .flatMap { prefix ->
                (1..254).mapNotNull { hostOctet ->
                    val candidate = "$prefix.$hostOctet"
                    if (candidate in selfSet) null else candidate
                }
            }
        val gate = Semaphore(SUBNET_SCAN_CONCURRENCY)
        coroutineScope {
            candidateIps.map { ip ->
                async {
                    gate.withPermit {
                        if (!isActive) return@withPermit
                        if (!isTcpPortOpen(ip, PREFERRED_HTTP_PORT, SUBNET_CONNECT_TIMEOUT_MS)) return@withPermit
                        probeDevice("$ip:$PREFERRED_HTTP_PORT").onSuccess { dev ->
                            recordDiscoveredDevice(dev)
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            true
        }.getOrDefault(false)

    private fun activeSiteLocalIpv4Addresses(): List<String> =
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
                .mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())

    private fun activeBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        runCatching { result += InetAddress.getByName("255.255.255.255") }
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { it.broadcast }
                .forEach { result += it }
        }
        return result.toList()
    }

    private inner class LocalLanServer(
        address: String,
        port: Int,
        private val deviceName: String,
        private val appVersion: String,
    ) : NanoHTTPD(address, port) {
        override fun serve(session: IHTTPSession): Response {
            return when {
                session.method == Method.GET && session.uri == "/api/info" -> {
                    jsonResponse(Response.Status.OK, LanInfoDto(deviceName, appVersion, isTv = true))
                }
                session.method == Method.POST && session.uri == "/api/cast" -> handleCast(session)
                session.method == Method.GET && session.uri == "/api/sync" -> {
                    val snapshot = runBlocking { exportSnapshot() }
                    jsonResponse(Response.Status.OK, snapshot)
                }
                session.method == Method.POST && session.uri == "/api/sync" -> handleSync(session)
                else -> jsonText(Response.Status.NOT_FOUND, "{\"error\":\"not_found\"}")
            }
        }

        private fun handleCast(session: IHTTPSession): Response {
            val raw = readBody(session) ?: return jsonText(Response.Status.BAD_REQUEST, "{\"error\":\"bad_body\"}")
            return runCatching {
                val dto = json.decodeFromString(LanCastDto.serializer(), raw)
                val type = MediaType.valueOf(dto.type)
                val item = CatalogItem(
                    id = dto.id,
                    imdbId = dto.imdbId,
                    type = type,
                    title = dto.title,
                    overview = dto.overview,
                    posterUrl = dto.posterUrl,
                    backdropUrl = dto.backdropUrl,
                    year = dto.year,
                    rating = dto.rating,
                    genres = dto.genres,
                )
                _incomingCasts.tryEmit(LanCastRequest(item, dto.season, dto.episode, dto.playImmediately))
                jsonText(Response.Status.OK, "{\"ok\":true}")
            }.getOrElse {
                jsonText(Response.Status.BAD_REQUEST, "{\"error\":\"invalid_cast\"}")
            }
        }

        private fun handleSync(session: IHTTPSession): Response {
            val raw = readBody(session) ?: return jsonText(Response.Status.BAD_REQUEST, "{\"error\":\"bad_body\"}")
            return runCatching {
                val dto = json.decodeFromString(LanSyncDto.serializer(), raw)
                val stats = runBlocking { applySnapshot(dto) }
                jsonResponse(
                    Response.Status.OK,
                    LanSyncStatsDto(stats.cmsSources, stats.myListItems, stats.watchEntries, stats.skipRules),
                )
            }.getOrElse {
                jsonText(Response.Status.BAD_REQUEST, "{\"error\":\"invalid_sync\"}")
            }
        }

        private fun readBody(session: IHTTPSession): String? {
            val length = session.headers["content-length"]?.toLongOrNull() ?: return null
            if (length <= 0L || length > MAX_BODY_BYTES) return null
            val body = HashMap<String, String>()
            session.parseBody(body)
            return body["postData"] ?: body["content"]?.let(::File)?.readText()
        }

        private inline fun <reified T> jsonResponse(status: Response.Status, payload: T): Response =
            jsonText(status, json.encodeToString(payload))

        private fun jsonText(status: Response.Status, text: String): Response =
            newFixedLengthResponse(status, "application/json; charset=utf-8", text)
    }

    companion object {
        private const val TAG = "LanBridge"
        private const val SERVICE_TYPE = "_meowtv._tcp."
        private const val SERVICE_TYPE_PREFIX = "_meowtv._tcp"
        internal const val PREFERRED_HTTP_PORT = 9527
        internal const val DISCOVERY_UDP_PORT = 19528
        private const val DISCOVERY_PING = "MEOWTV_DISCOVER_V1"
        private const val SUBNET_SCAN_CONCURRENCY = 32
        private const val SUBNET_CONNECT_TIMEOUT_MS = 220
        private const val MAX_BODY_BYTES = 512 * 1024L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun normalizeEndpoint(raw: String): String {
            val trimmed = raw.trim().removePrefix("http://").removePrefix("https://").substringBefore('/')
            require(':' in trimmed) { "Expected host:port" }
            val port = trimmed.substringAfter(':').toIntOrNull()
            require(port != null && port in 1..65535) { "Invalid port" }
            return trimmed
        }

        internal fun mergeWatchProgress(
            local: Map<String, WatchProgress>,
            remote: Map<String, WatchProgress>,
        ): Map<String, WatchProgress> {
            val updates = LinkedHashMap<String, WatchProgress>()
            for ((key, incoming) in remote) {
                val existing = local[key]
                if (existing == null || incoming.updatedAt > existing.updatedAt) {
                    updates[key] = incoming
                }
            }
            return updates
        }

        internal fun mergeCmsSources(
            local: List<CmsSource>,
            remoteCustom: List<CmsSource>,
        ): List<CmsSource> {
            val existingUrls = local.mapTo(HashSet()) { it.url.lowercase() }
            val additions = remoteCustom.filter { src ->
                val norm = CmsSources.normalizeUrl(src.url)?.lowercase() ?: return@filter false
                norm !in existingUrls
            }.mapNotNull { src ->
                CmsSources.createCustom(src.name, src.url, enabled = src.enabled)
            }
            return if (additions.isEmpty()) local else additions + local
        }

        private fun localIpv4Address(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}

@Serializable
private data class LanBeaconDto(
    val name: String,
    val host: String,
    val port: Int,
    val version: String = "",
)

@Serializable
private data class LanInfoDto(
    val name: String,
    val version: String,
    val isTv: Boolean = true,
)

@Serializable
private data class LanCastDto(
    val id: String,
    val imdbId: String? = null,
    val type: String,
    val title: String,
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Float? = null,
    val genres: List<String> = emptyList(),
    val season: Int? = null,
    val episode: Int? = null,
    val playImmediately: Boolean = true,
)

@Serializable
private data class LanCmsDto(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
)

@Serializable
private data class LanMyListDto(
    val type: String,
    val id: String,
    val addedAt: Long,
)

@Serializable
private data class LanProgressDto(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val sourceId: String? = null,
)

@Serializable
private data class LanSkipDto(
    val enabled: Boolean,
    val introSec: Int,
    val outroSec: Int,
)

@Serializable
private data class LanSyncDto(
    val cmsSources: List<LanCmsDto> = emptyList(),
    val myList: List<LanMyListDto> = emptyList(),
    val watchProgress: Map<String, LanProgressDto> = emptyMap(),
    val skipRules: Map<String, LanSkipDto> = emptyMap(),
)

@Serializable
private data class LanSyncStatsDto(
    val cmsSources: Int = 0,
    val myListItems: Int = 0,
    val watchEntries: Int = 0,
    val skipRules: Int = 0,
) {
    fun toDomain() = LanSyncStats(cmsSources, myListItems, watchEntries, skipRules)
}
