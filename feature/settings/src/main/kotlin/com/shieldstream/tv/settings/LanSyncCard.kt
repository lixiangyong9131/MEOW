package com.shieldstream.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.LanBridge
import com.shieldstream.tv.domain.LanDevice
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.TvButtonEmphasis
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class LanSyncFeedback(
    val message: String,
    val isError: Boolean = false,
)

@HiltViewModel
class LanSyncViewModel @Inject constructor(
    private val lanBridge: LanBridge,
    private val settings: SettingsRepository,
    private val texts: Texts,
) : ViewModel() {

    val receiverEnabled: StateFlow<Boolean> = settings.lanReceiverEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val serverAddress: StateFlow<String?> = lanBridge.serverAddress
    val discoveredDevices: StateFlow<List<LanDevice>> = lanBridge.discoveredDevices
    val scanning: StateFlow<Boolean> = lanBridge.scanning

    private val _selectedDevice = MutableStateFlow<LanDevice?>(null)
    val selectedDevice: StateFlow<LanDevice?> = _selectedDevice.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _feedback = MutableStateFlow<LanSyncFeedback?>(null)
    internal val feedback: StateFlow<LanSyncFeedback?> = _feedback.asStateFlow()

    fun toggleReceiver() {
        viewModelScope.launch {
            settings.setLanReceiverEnabled(!receiverEnabled.value)
        }
    }

    fun startDiscovery() {
        lanBridge.startDiscovery()
    }

    fun stopDiscovery() {
        lanBridge.stopDiscovery()
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    fun selectDevice(device: LanDevice) {
        _selectedDevice.value = device
        _feedback.value = null
    }

    fun probeManual(hostOrEndpoint: String) {
        val raw = hostOrEndpoint.trim()
        if (raw.isEmpty() || _syncing.value) return
        _syncing.value = true
        _feedback.value = null
        viewModelScope.launch {
            val result = lanBridge.probeDevice(raw)
            _syncing.value = false
            result.fold(
                onSuccess = { device -> _selectedDevice.value = device },
                onFailure = { err ->
                    _feedback.value = LanSyncFeedback(
                        texts.get(StringsR.string.settings_lan_failed, err.message ?: raw),
                        isError = true,
                    )
                },
            )
        }
    }

    fun pushToSelected() {
        val device = _selectedDevice.value ?: discoveredDevices.value.firstOrNull() ?: return
        if (_syncing.value) return
        _selectedDevice.value = device
        _syncing.value = true
        _feedback.value = null
        viewModelScope.launch {
            val result = lanBridge.pushSyncToDevice(device.endpoint)
            _syncing.value = false
            _feedback.value = result.fold(
                onSuccess = { stats ->
                    LanSyncFeedback(
                        texts.get(
                            StringsR.string.settings_lan_push_done,
                            device.name,
                            stats.cmsSources,
                            stats.myListItems,
                            stats.watchEntries,
                            stats.skipRules,
                        ),
                    )
                },
                onFailure = { err ->
                    LanSyncFeedback(
                        texts.get(StringsR.string.settings_lan_failed, err.message ?: "unknown"),
                        isError = true,
                    )
                },
            )
        }
    }

    fun pullFromSelected() {
        val device = _selectedDevice.value ?: discoveredDevices.value.firstOrNull() ?: return
        if (_syncing.value) return
        _selectedDevice.value = device
        _syncing.value = true
        _feedback.value = null
        viewModelScope.launch {
            val result = lanBridge.pullSyncFromDevice(device.endpoint)
            _syncing.value = false
            _feedback.value = result.fold(
                onSuccess = { stats ->
                    LanSyncFeedback(
                        texts.get(
                            StringsR.string.settings_lan_pull_done,
                            device.name,
                            stats.cmsSources,
                            stats.myListItems,
                            stats.watchEntries,
                            stats.skipRules,
                        ),
                    )
                },
                onFailure = { err ->
                    LanSyncFeedback(
                        texts.get(StringsR.string.settings_lan_failed, err.message ?: "unknown"),
                        isError = true,
                    )
                },
            )
        }
    }
}

@Composable
internal fun LanSyncCard(
    modifier: Modifier = Modifier,
    viewModel: LanSyncViewModel = hiltViewModel(),
) {
    val adaptive = LocalAdaptiveLayout.current
    val receiverEnabled by viewModel.receiverEnabled.collectAsStateWithLifecycle()
    val serverAddress by viewModel.serverAddress.collectAsStateWithLifecycle()
    var focused by remember { mutableStateOf(false) }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }

    val subtitle = if (adaptive.isTv) {
        if (receiverEnabled) {
            localizedStringResource(StringsR.string.settings_lan_tv_on)
        } else {
            localizedStringResource(StringsR.string.settings_lan_tv_off)
        }
    } else {
        localizedStringResource(StringsR.string.settings_lan_phone_hint)
    }

    val badgeText = if (adaptive.isTv) {
        if (receiverEnabled) "ON" else "OFF"
    } else {
        localizedStringResource(StringsR.string.settings_lan_phone_manage)
    }
    val badgeBg = when {
        !adaptive.isTv -> AppColors.Accent
        receiverEnabled -> SettingsGreen.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val badgeFg = when {
        !adaptive.isTv -> Color.White
        receiverEnabled -> SettingsGreen
        else -> Color.White.copy(alpha = 0.72f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White.copy(alpha = 0.11f) else Color(0xFF141416), RoundedCornerShape(8.dp))
            .border(
                width = 1.dp,
                color = if (focused) Color.White.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(8.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable {
                if (adaptive.isTv) {
                    viewModel.toggleReceiver()
                } else {
                    sheetOpen = true
                }
            }
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = localizedStringResource(StringsR.string.settings_lan_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SettingsMuted,
            )
            if (adaptive.isTv && receiverEnabled) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = serverAddress?.let { addr ->
                        localizedStringResource(StringsR.string.settings_lan_tv_address, addr)
                    } ?: localizedStringResource(StringsR.string.settings_lan_tv_starting),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = if (serverAddress != null) SettingsGreen else SettingsMuted,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = badgeText,
            color = badgeFg,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(badgeBg)
                .padding(horizontal = 11.dp, vertical = 5.dp),
        )
    }

    if (sheetOpen && !adaptive.isTv) {
        LanSyncDialog(
            viewModel = viewModel,
            onDismiss = { sheetOpen = false },
        )
    }
}

@Composable
private fun LanSyncDialog(
    viewModel: LanSyncViewModel,
    onDismiss: () -> Unit,
) {
    val devices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val selectedDevice by viewModel.selectedDevice.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    var manualEndpoint by rememberSaveable { mutableStateOf("") }

    val activeTarget = selectedDevice ?: devices.firstOrNull()

    DisposableEffect(Unit) {
        viewModel.startDiscovery()
        onDispose {
            viewModel.stopDiscovery()
            viewModel.clearFeedback()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .heightIn(max = 620.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(Color(0xFF141418))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    )
                    .pointerInput(Unit) { detectTapGestures { /* consume */ } }
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = localizedStringResource(StringsR.string.settings_lan_sheet_title),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = localizedStringResource(StringsR.string.settings_lan_sheet_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = SettingsMuted,
                        )
                    }
                    Icon(
                        imageVector = LineIcons.Close,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(50))
                            .tvClickable { onDismiss() }
                            .padding(6.dp),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (scanning || syncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = AppColors.Accent,
                            )
                        }
                        Text(
                            text = when {
                                syncing -> localizedStringResource(StringsR.string.settings_lan_syncing)
                                scanning -> localizedStringResource(StringsR.string.settings_lan_scanning)
                                else -> ""
                            },
                            color = SettingsMuted,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Text(
                        text = localizedStringResource(StringsR.string.settings_lan_rescan),
                        color = AppColors.Accent,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .tvClickable(enabled = !syncing) { viewModel.startDiscovery() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                val displayDevices = buildList {
                    addAll(devices)
                    selectedDevice?.let { sel ->
                        if (none { it.endpoint == sel.endpoint }) add(sel)
                    }
                }

                if (displayDevices.isEmpty() && !scanning) {
                    Text(
                        text = localizedStringResource(StringsR.string.settings_lan_no_devices),
                        color = Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .padding(12.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        displayDevices.forEach { device ->
                            val isSelected = activeTarget?.endpoint == device.endpoint
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) AppColors.Accent.copy(alpha = 0.16f)
                                        else Color.White.copy(alpha = 0.06f),
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) AppColors.Accent else Color.White.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .tvClickable(enabled = !syncing) { viewModel.selectDevice(device) }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                            ) {
                                Icon(
                                    imageVector = AppIcons.Tv,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = device.name,
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = device.endpoint,
                                        color = SettingsMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = AppIcons.Check,
                                        contentDescription = null,
                                        tint = AppColors.Accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = manualEndpoint,
                        onValueChange = { manualEndpoint = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = localizedStringResource(StringsR.string.settings_lan_manual_hint),
                                color = Color.White.copy(alpha = 0.42f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White.copy(alpha = 0.6f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                            cursorColor = AppColors.Accent,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    TvButton(
                        text = localizedStringResource(StringsR.string.settings_lan_connect),
                        emphasis = TvButtonEmphasis.Secondary,
                        enabled = manualEndpoint.isNotBlank() && !syncing,
                        onClick = { viewModel.probeManual(manualEndpoint) },
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TvButton(
                        text = localizedStringResource(StringsR.string.settings_lan_push),
                        emphasis = TvButtonEmphasis.Primary,
                        enabled = activeTarget != null && !syncing,
                        onClick = { viewModel.pushToSelected() },
                        modifier = Modifier.weight(1f),
                    )
                    TvButton(
                        text = localizedStringResource(StringsR.string.settings_lan_pull),
                        emphasis = TvButtonEmphasis.Secondary,
                        enabled = activeTarget != null && !syncing,
                        onClick = { viewModel.pullFromSelected() },
                        modifier = Modifier.weight(1f),
                    )
                }

                feedback?.let { fb ->
                    Text(
                        text = fb.message,
                        color = if (fb.isError) Color(0xFFFF8A80) else SettingsGreen,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (fb.isError) Color(0x33F44336) else Color(0x334CAF50))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}
