package com.shieldstream.tv.settings

import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import com.shieldstream.tv.domain.CacheRepository
import com.shieldstream.tv.domain.CacheSummary
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject

data class ClearCacheUiState(
    val summary: CacheSummary = CacheSummary(0L, 0L, 0L),
    val clearing: Boolean = false,
    val freedBytes: Long? = null,
)

@HiltViewModel
class ClearCacheViewModel(
    private val cacheRepository: CacheRepository,
    private val imageLoader: ImageLoader,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    @Inject
    constructor(
        cacheRepository: CacheRepository,
        imageLoader: ImageLoader,
    ) : this(cacheRepository, imageLoader, Dispatchers.IO)

    private val _state = MutableStateFlow(ClearCacheUiState())
    val state: StateFlow<ClearCacheUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            val summary = cacheRepository.inspect()
            _state.value = _state.value.copy(summary = summary)
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    fun clear() {
        if (_state.value.clearing) return
        viewModelScope.launch {
            val before = _state.value.summary.totalBytes.coerceAtLeast(cacheRepository.inspect().totalBytes)
            _state.value = _state.value.copy(clearing = true)
            runCatching {
                imageLoader.memoryCache?.clear()
                withContext(ioDispatcher) {
                    imageLoader.diskCache?.clear()
                }
            }
            val after = cacheRepository.clear()
            val freed = (before - after.totalBytes).coerceAtLeast(0L)
            _state.value = ClearCacheUiState(
                summary = after,
                clearing = false,
                freedBytes = freed,
            )
        }
    }
}

@Composable
internal fun ClearCacheCard(
    modifier: Modifier = Modifier,
    viewModel: ClearCacheViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    val storageStats = remember(state.summary, state.freedBytes) {
        runCatching {
            val stat = StatFs(context.filesDir.path)
            stat.availableBytes to stat.totalBytes
        }.getOrNull()
    }
    val lowSpace = storageStats != null && storageStats.first < LOW_STORAGE_THRESHOLD_BYTES

    val totalBytes = state.summary.totalBytes
    val freed = state.freedBytes
    val hasClearableCache = totalBytes >= MIN_MEANINGFUL_CACHE_BYTES
    val subtitle = when {
        state.clearing -> localizedStringResource(StringsR.string.settings_clear_cache_clearing)
        freed != null && !hasClearableCache -> localizedStringResource(
            StringsR.string.settings_clear_cache_freed,
            formatCacheBytes(freed),
        )
        !hasClearableCache -> localizedStringResource(StringsR.string.settings_clear_cache_empty)
        else -> localizedStringResource(
            StringsR.string.settings_clear_cache_hint,
            formatCacheBytes(totalBytes),
        )
    }

    val badgeText = when {
        state.clearing -> "…"
        !hasClearableCache -> localizedStringResource(StringsR.string.settings_clear_cache_done)
        else -> localizedStringResource(StringsR.string.settings_clear_cache_action)
    }
    val badgeColor = when {
        state.clearing -> Color.White.copy(alpha = 0.10f)
        !hasClearableCache && freed != null -> SettingsGreen.copy(alpha = 0.22f)
        !hasClearableCache -> Color.White.copy(alpha = 0.10f)
        else -> AppColors.Accent
    }
    val badgeTextColor = when {
        !hasClearableCache && freed != null -> SettingsGreen
        hasClearableCache -> Color.White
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
            .tvClickable(enabled = !state.clearing) { viewModel.clear() }
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = localizedStringResource(StringsR.string.settings_clear_cache_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SettingsMuted,
            )
            storageStats?.let { (freeBytes, totalSpaceBytes) ->
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (lowSpace) {
                        localizedStringResource(StringsR.string.settings_storage_low_warning, formatCacheBytes(freeBytes))
                    } else {
                        localizedStringResource(
                            StringsR.string.settings_storage_free_summary,
                            formatCacheBytes(freeBytes),
                            formatCacheBytes(totalSpaceBytes),
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (lowSpace) SettingsAmber else SettingsMuted.copy(alpha = 0.85f),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = badgeText,
            color = badgeTextColor,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(badgeColor)
                .padding(horizontal = 11.dp, vertical = 5.dp),
        )
    }
}

private const val MIN_MEANINGFUL_CACHE_BYTES = 16 * 1024L
private const val LOW_STORAGE_THRESHOLD_BYTES = 1024L * 1024L * 1024L

internal fun formatCacheBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "0 MB"
        safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
        safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
    }
}
