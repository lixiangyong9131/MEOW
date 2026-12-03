package com.shieldstream.tv.domain

import com.shieldstream.tv.model.CatalogItem
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

data class LanDevice(
    val name: String,
    val host: String,
    val port: Int,
    val appVersion: String = "",
) {
    val endpoint: String get() = "$host:$port"
}

data class LanCastRequest(
    val item: CatalogItem,
    val season: Int? = null,
    val episode: Int? = null,
    val playImmediately: Boolean = true,
)

data class LanSyncStats(
    val cmsSources: Int = 0,
    val myListItems: Int = 0,
    val watchEntries: Int = 0,
    val skipRules: Int = 0,
)

/**
 * Local-network bridge for discovering MEOW TV receivers, casting titles from phone to TV,
 * and syncing CMS sources / My List / Watch Progress / Skip rules without external accounts.
 */
interface LanBridge {
    val serverAddress: StateFlow<String?>
    val incomingCasts: SharedFlow<LanCastRequest>
    val discoveredDevices: StateFlow<List<LanDevice>>
    val scanning: StateFlow<Boolean>

    fun startReceiver(deviceName: String, appVersion: String)
    fun stopReceiver()
    fun startDiscovery()
    fun stopDiscovery()

    suspend fun probeDevice(hostOrEndpoint: String): Result<LanDevice>
    suspend fun castToDevice(endpoint: String, request: LanCastRequest): Result<Unit>
    suspend fun pushSyncToDevice(endpoint: String): Result<LanSyncStats>
    suspend fun pullSyncFromDevice(endpoint: String): Result<LanSyncStats>
}
