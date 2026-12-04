package com.shieldstream.desktop.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.MeowCatLogo

private val AnimeGhostIcon: ImageVector = ImageVector.Builder(
    name = "anime",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).addPath(
    pathData = addPathNodes("M12,3C7.6,3 5,6.4 5,10.8V20L8,18L10.5,20L12,18.5L13.5,20L16,18L19,20V10.8C19,6.4 16.4,3 12,3Z"),
    fill = null,
    stroke = SolidColor(Color.White),
    strokeLineWidth = 1.8f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
).addPath(
    pathData = addPathNodes(
        "M9.5,9.5A1,1 0,1 1,9.5,11.5A1,1 0,1 1,9.5,9.5Z " +
            "M14.5,9.5A1,1 0,1 1,14.5,11.5A1,1 0,1 1,14.5,9.5Z",
    ),
    fill = SolidColor(Color.White),
).build()

enum class DesktopNavDestination(
    val icon: ImageVector,
    val labelZh: String,
    val labelEn: String,
) {
    HOME(Icons.Rounded.Home, "首页", "Home"),
    TV(Icons.Rounded.LiveTv, "剧集", "Series"),
    MOVIES(Icons.Rounded.Movie, "电影", "Movies"),
    ANIME(AnimeGhostIcon, "动漫", "Anime"),
    SEARCH(Icons.Rounded.Search, "搜索", "Search"),
    MY_LIST(Icons.Rounded.Bookmark, "我的片单", "My List"),
    SETTINGS(Icons.Rounded.Settings, "设置", "Settings"),
    ;

    val label: String get() = tr(labelZh, labelEn)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopSidebar(
    selected: DesktopNavDestination,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelect: (DesktopNavDestination) -> Unit,
) {
    val width by animateDpAsState(if (expanded) 196.dp else 72.dp, tween(180))

    Column(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .background(DesktopColors.BackgroundRaised)
            .border(width = 1.dp, color = DesktopColors.Border.copy(alpha = 0.55f))
            .padding(vertical = 16.dp, horizontal = 10.dp),
        horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        // Brand row (click to expand / collapse)
        var logoHovered by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DesktopShapes.Control)
                .background(if (logoHovered) DesktopColors.SurfaceHover else Color.Transparent)
                .handCursor()
                .onPointerEvent(PointerEventType.Enter) { logoHovered = true }
                .onPointerEvent(PointerEventType.Exit) { logoHovered = false }
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.SpaceBetween else Arrangement.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MeowCatLogo(modifier = Modifier.size(28.dp))
                if (expanded) {
                    Text(
                        text = "MEOW",
                        color = DesktopColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp,
                    )
                }
            }
            if (expanded) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = null,
                    tint = DesktopColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (!expanded) {
            var expandHover by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(28.dp)
                    .clip(DesktopShapes.Chip)
                    .background(if (expandHover) DesktopColors.SurfaceHover else Color.Transparent)
                    .handCursor()
                    .onPointerEvent(PointerEventType.Enter) { expandHover = true }
                    .onPointerEvent(PointerEventType.Exit) { expandHover = false }
                    .clickable(onClick = onToggleExpanded),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = DesktopColors.TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        val mainItems = listOf(
            DesktopNavDestination.SEARCH,
            DesktopNavDestination.HOME,
            DesktopNavDestination.TV,
            DesktopNavDestination.MOVIES,
            DesktopNavDestination.ANIME,
            DesktopNavDestination.MY_LIST,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            mainItems.forEach { dest ->
                SidebarNavItem(
                    destination = dest,
                    selected = selected == dest,
                    expanded = expanded,
                    onClick = { onSelect(dest) },
                )
            }
        }

        SidebarNavItem(
            destination = DesktopNavDestination.SETTINGS,
            selected = selected == DesktopNavDestination.SETTINGS,
            expanded = expanded,
            onClick = { onSelect(DesktopNavDestination.SETTINGS) },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SidebarNavItem(
    destination: DesktopNavDestination,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        selected -> DesktopColors.SurfaceElevated
        hovered -> DesktopColors.SurfaceHover.copy(alpha = 0.7f)
        else -> Color.Transparent
    }
    val tint = if (selected || hovered) DesktopColors.TextPrimary else DesktopColors.TextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(DesktopShapes.Control)
            .background(bg)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = if (expanded) 10.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(DesktopShapes.Pill)
                    .background(DesktopColors.Accent),
            )
            if (expanded) Spacer(Modifier.width(10.dp))
        } else if (expanded) {
            Spacer(Modifier.width(13.dp))
        }
        Icon(
            imageVector = destination.icon,
            contentDescription = destination.label,
            tint = if (selected) DesktopColors.Accent else tint,
            modifier = Modifier.size(20.dp),
        )
        if (expanded) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = destination.label,
                color = tint,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
