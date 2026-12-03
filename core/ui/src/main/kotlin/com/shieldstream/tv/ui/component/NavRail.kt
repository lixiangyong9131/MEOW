package com.shieldstream.tv.ui.component

import androidx.annotation.StringRes
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.R as UiR

val RailCollapsedWidth: Dp = 64.dp
private val RailExpandedWidth: Dp = 216.dp
private val RailCollapsedFeatherStart: Dp = 54.dp
private val RailCollapsedFeatherEnd: Dp = 136.dp
private val RailExpandedFeatherStart: Dp = 216.dp
private val RailExpandedFeatherEnd: Dp = 316.dp

enum class RailDestination(val icon: ImageVector) {
    SEARCH(AppIcons.Search),
    HOME(AppIcons.Home),
    TV(AppIcons.Tv),
    MOVIES(AppIcons.Movie),
    ANIME(AppIcons.Anime),
    MY_LIST(LineIcons.Bookmark),
    EPISODES(LineIcons.Episodes),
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
        RailDestination.MY_LIST -> StringsR.string.home_my_list
        RailDestination.EPISODES -> StringsR.string.home_episodes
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
    onLogoClick: (() -> Unit)? = null,
    onFocusChange: (Boolean) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") peekExpanded: Boolean = false,
    onRightExit: (() -> Unit)? = null,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val railWidth by animateDpAsState(
        targetValue = if (expanded) RailExpandedWidth else RailCollapsedWidth,
        animationSpec = tween(180),
        label = "railWidth",
    )
    val featherStart by animateDpAsState(
        targetValue = if (expanded) RailExpandedFeatherStart else RailCollapsedFeatherStart,
        animationSpec = tween(180),
        label = "railFeatherStart",
    )
    val featherEnd by animateDpAsState(
        targetValue = if (expanded) RailExpandedFeatherEnd else RailCollapsedFeatherEnd,
        animationSpec = tween(180),
        label = "railFeatherEnd",
    )
    var backdropReady by remember { mutableStateOf(false) }
    if (backdropUrl == null && backdropReady) backdropReady = false
    val frostPeakAlpha by animateFloatAsState(
        targetValue = when {
            expanded -> 0.10f
            backdropUrl != null && backdropReady -> 0.08f
            else -> 0f
        },
        animationSpec = tween(180),
        label = "railFrostPeak",
    )
    val mainDestinations = remember { RailDestination.entries.filter { it != RailDestination.SETTINGS } }
    val selectedMainIndex = mainDestinations.indexOf(selected)
    val indicatorY by animateDpAsState(
        targetValue = ((selectedMainIndex.coerceAtLeast(0)) * 50 + 12).dp,
        animationSpec = tween(220),
        label = "railIndicatorY",
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(railWidth)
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
        // Opaque frosted backdrop aligned to the live desktop wallpaper, feathering outward past the content edge.
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                .width(featherEnd)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    val endPx = size.width
                    if (endPx > 0f) {
                        val startFrac = (featherStart.toPx() / endPx).coerceIn(0f, 1f)
                        drawRect(
                            brush = railFeatheredBrush(Color.Black, 1f, 1f, startFrac, endPx),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
        ) {
            val emptyCanvasColor = when {
                backdropUrl != null -> Color(0xFF070709)
                matchEmptyCanvas -> Color(0xFF070709)
                expanded -> Color(0xFF0D0E12)
                else -> Color.Black
            }
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(featherEnd)
                    .background(emptyCanvasColor),
            )
            if (backdropUrl != null) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(featherEnd)
                        .clipToBounds(),
                ) {
                    AmbientBackdropImage(
                        url = backdropUrl,
                        onSuccess = { backdropReady = true },
                        modifier = Modifier
                            .fillMaxHeight()
                            .wrapContentWidth(align = Alignment.Start, unbounded = true)
                            .width(screenWidth),
                    )
                }
                if (backdropReady) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(featherEnd)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.14f),
                                    0.52f to Color.Black.copy(alpha = 0.44f),
                                    1f to Color.Black.copy(alpha = 0.72f),
                                ),
                            ),
                    )
                }
            }
            if (frostPeakAlpha > 0.001f) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(featherEnd)
                        .background(
                            Brush.horizontalGradient(
                                0f to Color.White.copy(alpha = frostPeakAlpha),
                                0.65f to Color.White.copy(alpha = frostPeakAlpha * 0.5f),
                                1f to Color.Transparent,
                            ),
                        ),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(railWidth)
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
                    AnimatedVisibility(visible = expanded, enter = fadeIn(tween(120)), exit = fadeOut(tween(100))) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                                expanded = expanded,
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
                                .offset(x = 8.dp, y = indicatorY)
                                .width(3.dp)
                                .height(20.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(AppColors.Accent),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                RailItem(
                    destination = RailDestination.SETTINGS,
                    selected = selected == RailDestination.SETTINGS,
                    expanded = expanded,
                    focusable = expanded,
                    showStaticIndicator = true,
                    onClick = { onSelect(RailDestination.SETTINGS) },
                    modifier = if (selected == RailDestination.SETTINGS) Modifier.focusRequester(selectedRequester) else Modifier,
                )
            }
            if (modalDimAlpha > 0.001f) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(featherEnd)
                        .background(Color.Black.copy(alpha = modalDimAlpha)),
                )
            }
        }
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
                                    .background(AppColors.Accent.copy(alpha = 0.22f), RoundedCornerShape(50)),
                            )
                        }
                        Icon(
                            imageVector = dest.icon,
                            contentDescription = label,
                            tint = if (isSelected) AppColors.Accent else tint,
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
    expanded: Boolean,
    focusable: Boolean,
    showStaticIndicator: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val label = localizedStringResource(destination.labelResource)
    val tint = when {
        focused -> Color.Black
        selected -> Color.White
        else -> Color.White.copy(alpha = 0.58f)
    }
    val rowBg = when {
        focused -> Color.White
        selected && expanded -> Color.White.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .focusProperties { canFocus = focusable }
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(8.dp))
            .background(rowBg)
            .tvClickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (showStaticIndicator && selected && !focused) AppColors.Accent else Color.Transparent),
        )
        Spacer(Modifier.width(7.dp))
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(destination.icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        AnimatedVisibility(visible = expanded, enter = fadeIn(tween(120)), exit = fadeOut(tween(100))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(14.dp))
                Text(
                    text = label,
                    color = tint,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal,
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
