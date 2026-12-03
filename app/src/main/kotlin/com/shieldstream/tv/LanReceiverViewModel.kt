package com.shieldstream.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.LanBridge
import com.shieldstream.tv.domain.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Coordinates the background TV LAN receiver service and exposes incoming cast events to
 * [AppNavHost].
 */
@HiltViewModel
class LanReceiverViewModel @Inject constructor(
    private val lanBridge: LanBridge,
    settings: SettingsRepository,
) : ViewModel() {

    val receiverEnabled = settings.lanReceiverEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val incomingCasts = lanBridge.incomingCasts

    fun startReceiver(deviceName: String, appVersion: String) {
        lanBridge.startReceiver(deviceName, appVersion)
    }

    fun stopReceiver() {
        lanBridge.stopReceiver()
    }
}
