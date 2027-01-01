package com.shieldstream.tv.ui.component

import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.strings.R
import com.shieldstream.tv.strings.localizedPluralResource
import com.shieldstream.tv.strings.localizedStringResource

val PosterWidth: Dp = 124.dp
private val CardShape = RoundedCornerShape(6.dp)
private val RatingBadgeShape = RoundedCornerShape(4.dp)
private val CardPlaceholderColor = Color(0xFF232327)
private val RatingBadgeScrim = Color(0xB8000000)
private val FocusYearScrim = Color(0xC7000000)
private val RatingGold = Color(0xFFFFC145)
private val FocusScaleSpec = tween<Float>(90)

/**
 * Póster 2:3 con foco estilo Netflix TV: escala + borde blanco. Sin ripple.
 * [onFocused] se usa para actualizar el fondo/hero de la pantalla. [newEpisodeCount] > 0 pinta la etiqueta de
 * capítulos nuevos. [caption] se mantiene por compatibilidad (Bambi no pone texto bajo los pósteres).
 */
@Composable
fun PosterCard(
    item: CatalogItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    width: Dp = LocalAdaptiveLayout.current.posterWidth,
    onLongClick: (() -> Unit)? = null,
    newEpisodeCount: Int = 0,
    showYearOnFocus: Boolean = false,
    showTitleOnPoster: Boolean = !LocalAdaptiveLayout.current.isTv,
    @Suppress("UNUSED_PARAMETER") caption: (@Composable ColumnScope.() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val isTv = LocalAdaptiveLayout.current.isTv
    val lightweight = LocalLightweightUi.current
    var focused by remember { mutableStateOf(false) }
    // Imperative Animatable driven from onFocusChanged: zero LaunchedEffect coroutines on newly
    // composed unfocused cards and zero recompositions during the 90ms scale animation.
    val scaleAnim = if (isTv) remember { Animatable(1f) } else null
    val scaleScope = if (isTv) rememberCoroutineScope() else null
    var scaleJob by remember { mutableStateOf<Job?>(null) }
    val context = LocalContext.current
    val posterRequest = remember(item.posterUrl, context) {
        item.posterUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(320, 480)
                .crossfade(false)
                .build()
        }
    }

    Box(
        modifier = modifier
            .then(if (isTv && focused) Modifier.zIndex(1f) else Modifier)
            .width(width)
            .aspectRatio(2f / 3f)
            // Bambi 1.0.6: el foco (clickable) va ANTES que la escala. Si la escala va delante, el rectángulo que
            // la tarjeta pide "traer a la vista" crece con la animación y la lista de filas da un "saltito".
            .then(
                if (isTv) {
                    Modifier.onFocusChanged {
                        val isNowFocused = it.isFocused
                        if (focused != isNowFocused) {
                            focused = isNowFocused
                            val target = if (isNowFocused) 1.05f else 1f
                            scaleJob?.cancel()
                            if (lightweight) {
                                scaleScope?.launch { scaleAnim?.snapTo(target) }
                            } else {
                                scaleJob = scaleScope?.launch {
                                    scaleAnim?.animateTo(target, FocusScaleSpec)
                                }
                            }
                        }
                        if (isNowFocused) onFocused()
                    }
                } else {
                    Modifier
                },
            )
            .tvClickable(onLongClick = onLongClick, onClick = onClick)
            .then(
                if (scaleAnim != null) {
                    Modifier.graphicsLayer {
                        val s = scaleAnim.value
                        scaleX = s
                        scaleY = s
                    }
                } else {
                    Modifier
                },
            )
            .clip(CardShape)
            .background(CardPlaceholderColor)
            .then(
                if (isTv && focused) {
                    Modifier
                        .border(2.dp, Color.White, CardShape)
                        .border(3.dp, Color.Black.copy(alpha = 0.45f), CardShape)
                } else {
                    Modifier
                },
            ),
    ) {
        if (posterRequest != null) {
            AsyncImage(
                model = posterRequest,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = item.title,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(8.dp),
            )
        }
        overlay()
        if (showTitleOnPoster && posterRequest != null) {
            BottomLabel(label = item.title, fraction = null, gradientHeight = 64.dp)
        }
        if (newEpisodeCount > 0) {
            StatusPill(
                text = localizedPluralResource(R.plurals.poster_new_episodes, newEpisodeCount, newEpisodeCount),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            )
        } else {
            val ratingText = remember(item.rating) {
                item.rating?.takeIf { it > 0f }?.let { String.format(java.util.Locale.US, "★ %.1f", it) }
            }
            if (ratingText != null) {
                Text(
                    text = ratingText,
                    color = RatingGold,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(RatingBadgeScrim, RatingBadgeShape)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        val focusYear = remember(item.year) { item.year?.toString() }
        if (showYearOnFocus && !showTitleOnPoster && focused && focusYear != null) {
            Text(
                text = focusYear,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(FocusYearScrim, RatingBadgeShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** Póster de catálogo (filas de Inicio, Mi lista…): en Bambi es el mismo póster sin texto debajo. */
@Composable
fun CatalogPosterCard(
    item: CatalogItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    width: Dp = LocalAdaptiveLayout.current.posterWidth,
    onLongClick: (() -> Unit)? = null,
    newEpisodeCount: Int = 0,
) {
    PosterCard(
        item = item,
        onClick = onClick,
        modifier = modifier,
        onFocused = onFocused,
        width = width,
        onLongClick = onLongClick,
        newEpisodeCount = newEpisodeCount,
        showYearOnFocus = true,
    )
}

/** Degradado inferior con una o dos líneas de texto (y barra de progreso opcional), como "Seguir viendo". */
@Composable
private fun BoxScope.BottomLabel(
    label: String,
    fraction: Float?,
    title: String? = null,
    badge: String? = null,
    badgeDot: Boolean = false,
    gradientHeight: Dp = 84.dp,
    barHeight: Dp = 3.dp,
) {
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(gradientHeight)
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Black.copy(alpha = 0.75f),
                    1f to Color.Black.copy(alpha = 0.95f),
                ),
            ),
    )
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        if (!badge.isNullOrBlank()) {
            StatusPill(
                text = badge,
                dot = badgeDot,
            )
            Spacer(Modifier.height(4.dp))
        }
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (label.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
            }
        }
        if (label.isNotBlank()) {
            Text(
                text = label,
                color = if (!title.isNullOrBlank()) Color.White.copy(alpha = 0.78f) else Color.White,
                fontSize = if (!title.isNullOrBlank()) 10.sp else 11.sp,
                lineHeight = 13.sp,
                fontWeight = if (!title.isNullOrBlank()) FontWeight.Normal else FontWeight.SemiBold,
                maxLines = if (!title.isNullOrBlank()) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (fraction != null) {
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .background(AppColors.Accent),
                )
            }
        }
    }
}

/**
 * Tarjeta de "Seguir viendo": póster con la etiqueta (T1:E6 · 14 min) y la barra roja de progreso.
 * Mantener OK → [onLongClick] (opciones). [newEpisodeCount]: capítulos nuevos de la serie.
 */
@Composable
fun ContinueCard(
    item: CatalogItem,
    fraction: Float,
    label: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    newEpisodeCount: Int = 0,
) {
    val showTitle = !LocalAdaptiveLayout.current.isTv
    PosterCard(
        item = item,
        onClick = onClick,
        modifier = modifier,
        onFocused = onFocused,
        onLongClick = onLongClick,
        newEpisodeCount = newEpisodeCount,
        showTitleOnPoster = false,
    ) {
        BottomLabel(label, fraction, title = if (showTitle) item.title else null)
    }
}

/** Episodio recién emitido o por llegar: póster con la etiqueta roja arriba y el capítulo abajo. */
@Composable
fun NewEpisodeCard(
    item: CatalogItem,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    count: Int = 1,
    onLongClick: (() -> Unit)? = null,
) {
    val showTitle = !LocalAdaptiveLayout.current.isTv
    PosterCard(
        item = item,
        onClick = onClick,
        modifier = modifier,
        onFocused = onFocused,
        onLongClick = onLongClick,
        showTitleOnPoster = false,
    ) {
        StatusPill(
            text = if (count == 0) {
                localizedStringResource(R.string.coming_soon)
            } else {
                localizedPluralResource(R.plurals.new_episode_count, count, count)
            },
            dot = count > 0,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp),
        )
        if (label.isNotEmpty() || showTitle) {
            BottomLabel(label, fraction = null, title = if (showTitle) item.title else null)
        }
    }
}

/** Póster con una etiqueta arriba (p. ej. "A continuación") y un texto abajo (capítulo / fecha). */
@Composable
fun LabeledPosterCard(
    item: CatalogItem,
    badge: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    width: Dp = LocalAdaptiveLayout.current.posterWidth,
    badgeDot: Boolean = false,
    badgeIcon: ImageVector? = null,
    badgeAnimating: Boolean = false,
    badgeProgress: Float? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val adaptive = LocalAdaptiveLayout.current
    val showTitle = !adaptive.isTv
    PosterCard(
        item = item,
        onClick = onClick,
        modifier = modifier,
        onFocused = onFocused,
        width = width,
        onLongClick = onLongClick,
        showTitleOnPoster = false,
    ) {
        if (badge.isNotEmpty() || badgeIcon != null || badgeAnimating) {
            val badgeMod = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
            if (badgeAnimating || badgeIcon == AppIcons.CloudDone) {
                CacheStatusPill(
                    text = badge,
                    isCaching = badgeAnimating,
                    progress = badgeProgress,
                    modifier = badgeMod,
                )
            } else {
                StatusPill(
                    text = badge,
                    dot = badgeDot,
                    icon = badgeIcon,
                    modifier = badgeMod,
                )
            }
        }
        if (label.isNotEmpty() || showTitle) {
            BottomLabel(
                label = label,
                fraction = null,
                title = if (showTitle) item.title else null,
            )
        }
    }
}

/**
 * Tarjeta "Top 10": mismo estilo limpio que el resto de carátulas.
 */
@Composable
fun Top10Card(
    @Suppress("UNUSED_PARAMETER") rank: Int,
    item: CatalogItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    newEpisodeCount: Int = 0,
) {
    PosterCard(
        item = item,
        onClick = onClick,
        onFocused = onFocused,
        onLongClick = onLongClick,
        newEpisodeCount = newEpisodeCount,
        showYearOnFocus = true,
        modifier = modifier,
    )
}
