package com.shieldstream.tv.ui.component

import androidx.annotation.StringRes
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.ui.theme.AppColors
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.R as UiR

val RailCollapsedWidth: Dp = 64.dp
private val RailExpandedWidth: Dp = 216.dp
private val RailCollapsedFeatherStart: Dp = 40.dp
private val RailCollapsedFeatherEnd: Dp = 168.dp
private val RailExpandedFeatherStart: Dp = 196.dp
private val RailExpandedFeatherEnd: Dp = 400.dp

enum class RailDestination(val icon: ImageVector) {
    SEARCH(AppIcons.Search),
    HOME(AppIcons.Home),
    TV(AppIcons.Tv),
    MOVIES(AppIcons.Movie),
    ANIME(AppIcons.Anime),
    SETTINGS(AppIcons.Settings),
}

@get:StringRes
private val RailDestination.labelResource: Int
    get() = when (this) {
        RailDestination.SEARCH -> StringsR.string.common_search
        RailDestination.HOME -> StringsR.string.common_home
        RailDestination.TV -> StringsR.string.common_tv_shows
        RailDestination.MOVIES -> StringsR.string.common_movies
        RailDestination.ANIME -> StringsR.string.common_anime
        RailDestination.SETTINGS -> StringsR.string.common_settings
    }

@Composable
fun NavRail(
    selected: RailDestination,
    onSelect: (RailDestination) -> Unit,
    selectedRequester: FocusRequester,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    backdropUrl: String? = null,
    matchEmptyCanvas: Boolean = false,
    modalDimAlpha: Float = 0f,
    modalDimAlphaProvider: (() -> Float)? = null,
    onLogoClick: (() -> Unit)? = null,
    onFocusChange: (Boolean) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") peekExpanded: Boolean = false,
    onRightExit: (() -> Unit)? = null,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val openProgress = remember { Animatable(if (expanded) 1f else 0f) }
    var showExpandedChrome by remember { mutableStateOf(expanded) }
    var hideCollapsedStrip by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (expanded) {
            showExpandedChrome = true
            openProgress.animateTo(1f, tween(160))
            hideCollapsedStrip = true
        } else {
            hideCollapsedStrip = false
            openProgress.animateTo(0f, tween(140))
            showExpandedChrome = false
        }
    }
    val slideOffsetPx = with(density) { (RailExpandedWidth - RailCollapsedWidth).toPx() }
    val mainDestinations = remember { RailDestination.entries.filter { it != RailDestination.SETTINGS } }
    val selectedMainIndex = mainDestinations.indexOf(selected)
    val indicatorStepPx = with(density) { 50.dp.toPx() }
    val indicatorBasePx = with(density) { 12.dp.toPx() }
    val indicatorYAnim = remember {
        Animatable(indicatorBasePx + selectedMainIndex.coerceAtLeast(0) * indicatorStepPx)
    }
    LaunchedEffect(selectedMainIndex, indicatorBasePx, indicatorStepPx) {
        indicatorYAnim.animateTo(
            indicatorBasePx + selectedMainIndex.coerceAtLeast(0) * indicatorStepPx,
            tween(180),
        )
    }
    val emptyCanvasColor = when {
        backdropUrl != null -> Color(0xFF070709)
        matchEmptyCanvas -> Color(0xFF070709)
        expanded -> Color(0xFF0D0E12)
        else -> Color.Black
    }
    val dimAlphaRead: () -> Float = modalDimAlphaProvider ?: { modalDimAlpha }
    val syncedHeroStrip by HeroBackdropSync.current.collectAsState()
    val railStrips = if (backdropUrl != null) syncedHeroStrip?.second else null

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(if (expanded) RailExpandedWidth else RailCollapsedWidth)
            .focusProperties { canFocus = expanded }
            .onFocusChanged {
                hasFocus = it.hasFocus
                onFocusChange(it.hasFocus)
            }
            .onPreviewKeyEvent { event ->
                if (hasFocus && event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight && onRightExit != null) {
                    onRightExit()
                    true
                } else {
                    false
                }
            }
            .focusGroup(),
    ) {
        // Frosted blurred ambient strip with quintic smootherstep edge feather (zero underlying
        // black brush double-darkening, zero vertical divider seam). Keep the collapsed strip
        // mounted underneath while expanding/collapsing so left-edge cards never flash through.
        if (!hideCollapsedStrip) {
            if (railStrips != null) {
                Image(
                    bitmap = railStrips.collapsed,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .wrapContentWidth(align = Alignment.Start, unbounded = true)
                        .width(RailCollapsedFeatherEnd),
                )
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .wrapContentWidth(align = Alignment.Start, unbounded = true)
                        .width(RailCollapsedFeatherEnd)
                        .drawWithCache {
                            val startFrac = (RailCollapsedFeatherStart.toPx() / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val brush = railFeatheredBrush(emptyCanvasColor, 0.92f, 0.72f, startFrac, size.width)
                            onDrawBehind {
                                drawRect(brush = brush)
                            }
                        },
                )
            }
        }
        if (showExpandedChrome) {
            val expandedModifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                .width(RailExpandedFeatherEnd)
                .graphicsLayer {
                    val p = openProgress.value
                    translationX = -slideOffsetPx * (1f - p)
                    alpha = p.coerceIn(0f, 1f)
                }
            if (railStrips != null) {
                Image(
                    bitmap = railStrips.expanded,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = expandedModifier,
                )
            } else {
                Box(
                    modifier = expandedModifier.drawWithCache {
                        val startFrac = (RailExpandedFeatherStart.toPx() / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val brush = railFeatheredBrush(emptyCanvasColor, 0.96f, 0.88f, startFrac, size.width)
                        onDrawBehind {
                            drawRect(brush = brush)
                        }
                    },
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(if (showExpandedChrome) RailExpandedWidth else RailCollapsedWidth)
                .padding(horizontal = 10.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .then(
                        if (onLogoClick != null) {
                            Modifier
                                .focusProperties { canFocus = false }
                                .clickable(interactionSource = null, indication = null, onClick = onLogoClick)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Image(
                    painter = painterResource(UiR.drawable.blackcat_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
                if (showExpandedChrome) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.graphicsLayer { alpha = openProgress.value },
                    ) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "MEOW",
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.5.sp,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box {
                Column {
                    mainDestinations.forEach { dest ->
                        RailItem(
                            destination = dest,
                            selected = dest == selected,
                            showLabel = showExpandedChrome,
                            labelAlpha = { openProgress.value },
                            focusable = expanded,
                            showStaticIndicator = false,
                            onClick = { onSelect(dest) },
                            modifier = if (dest == selected) Modifier.focusRequester(selectedRequester) else Modifier,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                }
                if (selectedMainIndex >= 0) {
                    Box(
                        Modifier
                            .padding(start = 8.dp)
                            .graphicsLayer { translationY = indicatorYAnim.value }
                            .width(3.dp)
                            .height(20.dp)
                            .background(Color.White, RoundedCornerShape(2.dp)),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            RailItem(
                destination = RailDestination.SETTINGS,
                selected = selected == RailDestination.SETTINGS,
                showLabel = showExpandedChrome,
                labelAlpha = { openProgress.value },
                focusable = expanded,
                showStaticIndicator = true,
                onClick = { onSelect(RailDestination.SETTINGS) },
                modifier = if (selected == RailDestination.SETTINGS) Modifier.focusRequester(selectedRequester) else Modifier,
            )
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                .width(if (showExpandedChrome) RailExpandedFeatherEnd else RailCollapsedFeatherEnd)
                .drawBehind {
                    val a = dimAlphaRead()
                    if (a > 0.001f) {
                        drawRect(Color.Black.copy(alpha = a))
                    }
                },
        )
    }
}

/**
 * Bottom navigation bar used on portrait phones where thumb reachability and full horizontal
 * content width matter far more than a side rail.
 */
@Composable
fun MobileBottomBar(
    selected: RailDestination,
    onSelect: (RailDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val ordered = remember {
        listOf(
            RailDestination.HOME,
            RailDestination.TV,
            RailDestination.MOVIES,
            RailDestination.ANIME,
            RailDestination.SEARCH,
            RailDestination.SETTINGS,
        )
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xF20D0D10)),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(Color.White.copy(alpha = 0.12f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .padding(bottom = navBottom),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ordered.forEach { dest ->
                val isSelected = dest == selected
                val label = localizedStringResource(dest.labelResource)
                val tint = if (isSelected) Color.White else Color.White.copy(alpha = 0.52f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .tvClickable { onSelect(dest) }
                        .padding(vertical = 4.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isSelected) {
                            Box(
                                Modifier
                                    .width(36.dp)
                                    .height(26.dp)
                                    .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(50)),
                            )
                        }
                        Icon(
                            imageVector = dest.icon,
                            contentDescription = label,
                            tint = if (isSelected) Color.White else tint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        color = tint,
                        fontSize = 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun RailItem(
    destination: RailDestination,
    selected: Boolean,
    showLabel: Boolean,
    labelAlpha: () -> Float,
    focusable: Boolean,
    showStaticIndicator: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val label = localizedStringResource(destination.labelResource)
    val tint = when {
        focused -> Color.White
        selected -> Color.White.copy(alpha = 0.88f)
        else -> Color.White.copy(alpha = 0.56f)
    }
    val rowBg = when {
        focused -> Color.White.copy(alpha = 0.16f)
        selected && showLabel -> Color.White.copy(alpha = 0.06f)
        else -> Color.Transparent
    }
    val rowShape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .focusProperties { canFocus = focusable }
            .onFocusChanged { focused = it.isFocused }
            .background(rowBg, rowShape)
            .border(
                width = if (focused) 1.dp else 0.dp,
                color = if (focused) Color.White.copy(alpha = 0.24f) else Color.Transparent,
                shape = rowShape,
            )
            .tvClickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(20.dp)
                .background(
                    if (showStaticIndicator && (selected || focused)) Color.White else Color.Transparent,
                    RoundedCornerShape(2.dp),
                ),
        )
        Spacer(Modifier.width(7.dp))
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(destination.icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        if (showLabel) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.graphicsLayer { alpha = labelAlpha() },
            ) {
                Spacer(Modifier.width(14.dp))
                Text(
                    text = label,
                    color = tint,
                    style = MaterialTheme.typography.titleMedium.copy(
                        // SemiBold maps cleanly to native CJK weight without faux-bold blur on dark TV panels.
                        fontWeight = when {
                            focused -> FontWeight.SemiBold
                            selected -> FontWeight.Medium
                            else -> FontWeight.Normal
                        },
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun railFeatheredBrush(
    color: Color,
    peakAlpha: Float,
    edgeAlpha: Float,
    startFraction: Float,
    endX: Float,
): Brush {
    val start = startFraction.coerceIn(0f, 1f)
    val span = (1f - start).coerceAtLeast(0.001f)
    return Brush.horizontalGradient(
        0f to color.copy(alpha = peakAlpha),
        start to color.copy(alpha = edgeAlpha),
        (start + span * 0.18f) to color.copy(alpha = edgeAlpha * 0.68f),
        (start + span * 0.38f) to color.copy(alpha = edgeAlpha * 0.38f),
        (start + span * 0.60f) to color.copy(alpha = edgeAlpha * 0.15f),
        (start + span * 0.82f) to color.copy(alpha = edgeAlpha * 0.04f),
        1f to Color.Transparent,
        startX = 0f,
        endX = endX,
    )
}
