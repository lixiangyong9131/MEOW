package com.shieldstream.tv.home

import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.component.PosterWidth
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import kotlinx.coroutines.delay

// Inicio → pantallas de carga y de error.

internal val SkeletonColor = Color(0xFF171519)
private val SkeletonCanvas = Color(0xFF070709)
private val SkeletonCardGradient = Brush.verticalGradient(
    listOf(Color(0xFF1D181C), Color(0xFF111116)),
)
private val SkeletonCardBorder = Color.White.copy(alpha = 0.06f)
private val SkeletonCardShape = RoundedCornerShape(6.dp)

@Composable
internal fun delayedSkeletonAlpha(): Float {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val alpha by animateFloatAsState(if (visible) 1f else 0.65f, tween(180), label = "skeleton")
    return alpha
}

@Composable
internal fun skeletonPulse(): Float {
    if (LocalLightweightUi.current) return 0.8f
    val transition = rememberInfiniteTransition(label = "skeletonPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.58f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_200), RepeatMode.Reverse),
        label = "skeletonPulseAlpha",
    )
    return pulse
}

/**
 * Matches [RowsBrowser] geometry with MEOW dark-red ambient stage glow, compact loading
 * pill, hero CTA placeholders, and subtle bordered charcoal poster cards.
 */
@Composable
internal fun HomeSkeleton(
    hasHeader: Boolean = false,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    val adaptive = LocalAdaptiveLayout.current
    val startInset = adaptive.homeStartPadding
    val posterW = adaptive.posterWidth
    val posterH = posterW * 1.5f
    val statusTop = if (adaptive.isTv) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val accent = AppColors.Accent
    val alpha = delayedSkeletonAlpha() * skeletonPulse()
    val ambientBrush = remember(accent) {
        Brush.radialGradient(
            colors = listOf(
                accent.copy(alpha = 0.30f),
                accent.copy(alpha = 0.08f),
                Color.Transparent,
            ),
        )
    }

    Box(modifier.background(SkeletonCanvas)) {
        // Warm theme-accent ambient glow in the upper-right hero stage.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.75f)
                .height(if (adaptive.isPhone) 260.dp else 340.dp)
                .graphicsLayer { this.alpha = alpha }
                .background(ambientBrush),
        )

        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(statusTop + if (adaptive.isPhone) 186.dp else 204.dp)
                    .padding(
                        start = startInset,
                        top = statusTop + 10.dp,
                        end = if (adaptive.isTv) 320.dp else 24.dp,
                        bottom = 14.dp,
                    )
                    .graphicsLayer { this.alpha = alpha },
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (hasHeader) {
                    Box(
                        Modifier
                            .width(120.dp)
                            .height(20.dp)
                            .background(Color.White.copy(alpha = 0.11f), AppShapes.Pill),
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.07f), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .background(accent, CircleShape),
                    )
                    Text(
                        text = localizedStringResource(StringsR.string.home_skeleton_loading_catalog),
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = if (adaptive.isPhone) 11.sp else 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .width(if (adaptive.isPhone) 204.dp else 270.dp)
                        .height(if (adaptive.isPhone) 28.dp else 34.dp)
                        .background(Color.White.copy(alpha = 0.15f), AppShapes.Badge),
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .width(if (adaptive.isPhone) 136.dp else 184.dp)
                        .height(12.dp)
                        .background(Color.White.copy(alpha = 0.09f), AppShapes.Pill),
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .width(if (adaptive.isPhone) 86.dp else 104.dp)
                            .height(if (adaptive.isPhone) 32.dp else 36.dp)
                            .background(accent.copy(alpha = 0.32f), AppShapes.Pill)
                            .border(1.dp, accent.copy(alpha = 0.45f), AppShapes.Pill),
                    )
                    Box(
                        Modifier
                            .width(if (adaptive.isPhone) 86.dp else 104.dp)
                            .height(if (adaptive.isPhone) 32.dp else 36.dp)
                            .background(Color.White.copy(alpha = 0.09f), AppShapes.Pill)
                            .border(1.dp, Color.White.copy(alpha = 0.12f), AppShapes.Pill),
                    )
                }
            }

            Column(Modifier.fillMaxWidth().weight(1f)) {
                repeat(2) { rowIdx ->
                    val rowAlpha = if (rowIdx == 0) alpha else alpha * 0.72f
                    Column(Modifier.graphicsLayer { this.alpha = rowAlpha }) {
                        Box(
                            Modifier
                                .padding(start = startInset, top = 4.dp)
                                .width(if (rowIdx == 0) 118.dp else 148.dp)
                                .height(16.dp)
                                .background(Color.White.copy(alpha = 0.13f), AppShapes.Pill),
                        )
                        LazyRow(
                            userScrollEnabled = false,
                            contentPadding = PaddingValues(start = startInset, end = adaptive.screenEdge),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 14.dp),
                        ) {
                            items(7, key = { "skeleton_card_${rowIdx}_$it" }) {
                                Box(
                                    Modifier
                                        .width(posterW)
                                        .height(posterH)
                                        .background(SkeletonCardGradient, SkeletonCardShape)
                                        .border(1.dp, SkeletonCardBorder, SkeletonCardShape),
                                )
                            }
                        }
                    }
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(if (adaptive.isPhone) 72.dp else 140.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))),
        )
    }
}

@Composable
internal fun HomeError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier.fillMaxSize()) {
    val retryRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { retryRequester.requestFocus() }
    }
    Column(
        modifier.background(AppColors.Background),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        TvButton(text = localizedStringResource(StringsR.string.home_retry), onClick = onRetry, modifier = Modifier.focusRequester(retryRequester))
    }
}
