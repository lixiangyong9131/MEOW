package com.shieldstream.tv.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.LanBridge
import com.shieldstream.tv.domain.LanCastRequest
import com.shieldstream.tv.domain.LanDevice
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.TvButtonEmphasis
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class LanCastFeedback(
    val message: String,
    val isError: Boolean = false,
)

@HiltViewModel
class LanCastViewModel @Inject constructor(
    private val lanBridge: LanBridge,
    private val texts: Texts,
) : ViewModel() {

    val discoveredDevices: StateFlow<List<LanDevice>> = lanBridge.discoveredDevices
    val scanning: StateFlow<Boolean> = lanBridge.scanning

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _feedback = MutableStateFlow<LanCastFeedback?>(null)
    internal val feedback: StateFlow<LanCastFeedback?> = _feedback.asStateFlow()

    fun startDiscovery() {
        lanBridge.startDiscovery()
    }

    fun stopDiscovery() {
        lanBridge.stopDiscovery()
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    fun castToDevice(
        device: LanDevice,
        item: CatalogItem,
        season: Int?,
        episode: Int?,
    ) {
        if (_sending.value) return
        _sending.value = true
        _feedback.value = null
        viewModelScope.launch {
            val result = lanBridge.castToDevice(
                endpoint = device.endpoint,
                request = LanCastRequest(
                    item = item,
                    season = season,
                    episode = episode,
                    playImmediately = true,
                ),
            )
            _sending.value = false
            _feedback.value = result.fold(
                onSuccess = { LanCastFeedback(texts.get(StringsR.string.details_cast_success, device.name)) },
                onFailure = { err ->
                    LanCastFeedback(
                        texts.get(StringsR.string.details_cast_failed, err.message ?: "unknown"),
                        isError = true,
                    )
                },
            )
        }
    }

    fun castToManualEndpoint(
        hostOrEndpoint: String,
        item: CatalogItem,
        season: Int?,
        episode: Int?,
    ) {
        val raw = hostOrEndpoint.trim()
        if (raw.isEmpty() || _sending.value) return
        _sending.value = true
        _feedback.value = null
        viewModelScope.launch {
            val probe = lanBridge.probeDevice(raw)
            val device = probe.getOrNull()
            if (device == null) {
                _sending.value = false
                _feedback.value = LanCastFeedback(
                    texts.get(StringsR.string.details_cast_failed, probe.exceptionOrNull()?.message ?: raw),
                    isError = true,
                )
                return@launch
            }
            val castResult = lanBridge.castToDevice(
                endpoint = device.endpoint,
                request = LanCastRequest(
                    item = item,
                    season = season,
                    episode = episode,
                    playImmediately = true,
                ),
            )
            _sending.value = false
            _feedback.value = castResult.fold(
                onSuccess = { LanCastFeedback(texts.get(StringsR.string.details_cast_success, device.name)) },
                onFailure = { err ->
                    LanCastFeedback(
                        texts.get(StringsR.string.details_cast_failed, err.message ?: "unknown"),
                        isError = true,
                    )
                },
            )
        }
    }
}

@Composable
internal fun LanCastSheet(
    item: CatalogItem,
    season: Int?,
    episode: Int?,
    onDismiss: () -> Unit,
    sheetModifier: Modifier = Modifier,
    viewModel: LanCastViewModel = hiltViewModel(),
) {
    val devices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val sending by viewModel.sending.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    var manualEndpoint by rememberSaveable { mutableStateOf("") }

    DisposableEffect(Unit) {
        viewModel.startDiscovery()
        onDispose {
            viewModel.stopDiscovery()
            viewModel.clearFeedback()
        }
    }

    MobileBottomSheet(
        title = localizedStringResource(StringsR.string.details_cast_title),
        subtitle = localizedStringResource(StringsR.string.details_cast_subtitle),
        onDismiss = onDismiss,
        sheetModifier = sheetModifier,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (scanning || sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = AppColors.Accent,
                        )
                    }
                    Text(
                        text = when {
                            sending -> localizedStringResource(StringsR.string.details_cast_sending)
                            scanning -> localizedStringResource(StringsR.string.details_cast_scanning)
                            else -> ""
                        },
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Text(
                    text = localizedStringResource(StringsR.string.details_cast_rescan),
                    color = AppColors.Accent,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .tvClickable(enabled = !sending) { viewModel.startDiscovery() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            if (devices.isEmpty() && !scanning) {
                Text(
                    text = localizedStringResource(StringsR.string.details_cast_no_devices),
                    color = Color.White.copy(alpha = 0.62f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(12.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    devices.forEach { device ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.07f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                                .tvClickable(enabled = !sending) {
                                    viewModel.castToDevice(device, item, season, episode)
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = AppIcons.Tv,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column {
                                    Text(
                                        text = device.name,
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = device.endpoint,
                                        color = Color.White.copy(alpha = 0.56f),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                            Text(
                                text = localizedStringResource(StringsR.string.details_cast_send),
                                color = AppColors.Accent,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            )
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
                            text = localizedStringResource(StringsR.string.details_cast_manual_hint),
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
                    text = localizedStringResource(StringsR.string.details_cast_send),
                    emphasis = TvButtonEmphasis.Primary,
                    enabled = manualEndpoint.isNotBlank() && !sending,
                    onClick = { viewModel.castToManualEndpoint(manualEndpoint, item, season, episode) },
                )
            }

            feedback?.let { fb ->
                Text(
                    text = fb.message,
                    color = if (fb.isError) Color(0xFFFF8A80) else Color(0xFF81C784),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (fb.isError) Color(0x33F44336) else Color(0x334CAF50),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
