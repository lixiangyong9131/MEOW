package com.shieldstream.tv.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.ui.theme.AppColors

/** Resumen de las descargas para el indicador de arriba a la derecha. */
data class DownloadIndicatorState(
    /** Descargando o en cola. */
    val active: Int,
    /** Progreso de la que se está bajando ahora (0–100), si hay alguna. */
    val percent: Int?,
    /** Preparando (buscando fuentes): "2/10". */
    val preparing: String? = null,
    /** Descargas terminadas (sin nada en marcha, el indicador queda como acceso a ellas). */
    val done: Int = 0,
)

/**
 * Progreso combinado (0f–0.99f) de la tanda activa de descargas, promediando tareas activas y
 * completadas recientes del mismo título dentro de [BATCH_LOOKBACK_MS]; `null` si no hay activas.
 */
fun batchDownloadProgress(downloads: List<Download>): Float? {
    val active = downloads.filter { it.isActive }
    if (active.isEmpty()) return null
    val tracked = activeBatchDownloads(downloads, active)
    val avg = tracked.sumOf { if (it.isDone) 1.0 else it.progress.toDouble() } / tracked.size
    return avg.toFloat().coerceIn(0f, 0.99f)
}

/** null si no hay ninguna descarga (ni terminada, ni en marcha, ni preparándose). */
fun downloadIndicatorState(downloads: List<Download>, preparing: String? = null): DownloadIndicatorState? {
    if (downloads.isEmpty() && preparing == null) return null
    val active = downloads.filter { it.isActive }
    val totalPercent = if (active.isEmpty()) {
        null
    } else {
        val tracked = activeBatchDownloads(downloads, active)
        val hasRunning = active.any { it.status == DownloadStatus.RUNNING }
        if (!hasRunning && tracked.size == active.size) {
            null
        } else {
            val avg = tracked.sumOf { if (it.isDone) 1.0 else it.progress.toDouble() } / tracked.size
            (avg * 100).toInt().coerceIn(0, 99)
        }
    }
    return DownloadIndicatorState(
        active = active.size,
        percent = totalPercent,
        preparing = preparing,
        done = downloads.count { it.isDone },
    )
}

private fun activeBatchDownloads(downloads: List<Download>, active: List<Download>): List<Download> {
    val activeItemKeys = active.mapTo(HashSet()) { it.itemId to it.type }
    val minActiveCreatedAt = active.minOf { it.createdAt }
    val batchCutoff = if (minActiveCreatedAt > BATCH_LOOKBACK_MS) minActiveCreatedAt - BATCH_LOOKBACK_MS else 0L
    val recentDone = downloads.filter { d ->
        d.isDone &&
            (d.itemId to d.type) in activeItemKeys &&
            (minActiveCreatedAt <= 0L || d.createdAt >= batchCutoff)
    }
    return active + recentDone
}

private const val BATCH_LOOKBACK_MS = 30 * 60 * 1000L

/** Hay algo moviéndose (no solo descargas ya terminadas). */
val DownloadIndicatorState.busy: Boolean get() = active > 0 || preparing != null

/**
 * Píldora con la flecha de descarga, el porcentaje y una barrita de progreso. Con [onClick] es un botón (abre
 * Descargas); sin él, solo informa.
 */
@Composable
fun DownloadIndicator(state: DownloadIndicatorState, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val fg = if (focused) Color.Black else Color.White
    val iconTint = when {
        focused -> Color.Black
        state.busy -> AppColors.Accent
        else -> Color.White.copy(alpha = 0.9f)
    }
    val shape = RoundedCornerShape(50)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color.White else Color(0xD9141418))
            .border(
                1.dp,
                when {
                    focused -> Color.Transparent
                    state.busy -> AppColors.Accent.copy(alpha = 0.45f)
                    else -> Color.White.copy(alpha = 0.16f)
                },
                shape,
            )
            .then(if (onClick != null) Modifier.tvClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        when {
                            focused -> Color.Black.copy(alpha = 0.10f)
                            state.busy -> AppColors.Accent.copy(alpha = 0.18f)
                            else -> Color.White.copy(alpha = 0.12f)
                        },
                    ),
            ) {
                if (state.busy) {
                    AnimatedCachingCloudIcon(
                        modifier = Modifier.size(16.dp),
                        cloudColor = if (focused) Color.Black else Color.White.copy(alpha = 0.94f),
                    )
                } else {
                    CloudDoneCheckIcon(
                        modifier = Modifier.size(16.dp),
                        cloudColor = iconTint,
                        checkColor = if (focused) Color.White else Color(0xFF46D369),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            val text = buildString {
                when {
                    state.percent != null -> append("${state.percent}%")
                    state.preparing != null -> append(state.preparing)
                    state.active > 0 -> append("…")
                    // Nada en marcha: acceso a lo descargado, con cuántos hay.
                    else -> append(state.done)
                }
                if (state.active > 1) append(" · ${state.active}")
            }
            Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        state.percent?.let { p ->
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .width(56.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(fg.copy(alpha = 0.18f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(p / 100f)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (focused) Color.Black else AppColors.Accent),
                )
            }
        }
    }
}
