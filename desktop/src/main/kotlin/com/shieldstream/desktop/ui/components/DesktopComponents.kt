package com.shieldstream.desktop.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.shieldstream.desktop.data.DesktopWatchProgressEntry
import com.shieldstream.desktop.data.RemoteImage
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.RowStyle
import org.jetbrains.skia.Image as SkiaImage
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Desktop Right-Click Context Menu
// ---------------------------------------------------------------------------

data class ContextMenuAction(
    val label: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

class DesktopContextMenuController {
    var visible by mutableStateOf(false)
        private set
    var positionInWindow by mutableStateOf(Offset.Zero)
        private set
    var actions by mutableStateOf<List<ContextMenuAction>>(emptyList())
        private set

    fun show(windowOffset: Offset, items: List<ContextMenuAction>) {
        if (items.isEmpty()) return
        positionInWindow = windowOffset
        actions = items
        visible = true
    }

    fun dismiss() {
        visible = false
    }
}

val LocalContextMenuController = compositionLocalOf<DesktopContextMenuController> {
    error("LocalContextMenuController not provided")
}

@Composable
fun DesktopContextMenuOverlay(controller: DesktopContextMenuController) {
    if (!controller.visible) return
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var menuSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(999f)
            .onGloballyPositioned { containerSize = it.size }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Press) {
                            controller.dismiss()
                        }
                    }
                }
            },
    ) {
        val x = controller.positionInWindow.x.roundToInt().let { rawX ->
            if (containerSize.width > 0 && menuSize.width > 0) {
                rawX.coerceIn(8, (containerSize.width - menuSize.width - 8).coerceAtLeast(8))
            } else rawX
        }
        val y = controller.positionInWindow.y.roundToInt().let { rawY ->
            if (containerSize.height > 0 && menuSize.height > 0) {
                rawY.coerceIn(8, (containerSize.height - menuSize.height - 8).coerceAtLeast(8))
            } else rawY
        }

        Column(
            modifier = Modifier
                .offset { IntOffset(x, y) }
                .onGloballyPositioned { menuSize = it.size }
                .widthIn(min = 190.dp, max = 260.dp)
                .shadow(16.dp, DesktopShapes.Card)
                .clip(DesktopShapes.Card)
                .background(DesktopColors.SurfaceElevated)
                .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Card)
                .padding(vertical = 6.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            controller.actions.forEach { action ->
                if (action.dividerBefore) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp, horizontal = 8.dp),
                        color = DesktopColors.Border,
                    )
                }
                ContextMenuRow(action = action, onTrigger = {
                    controller.dismiss()
                    action.onClick()
                })
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ContextMenuRow(action: ContextMenuAction, onTrigger: () -> Unit) {
    var hovered by remember { mutableStateOf(false) }
    val bg = if (hovered) DesktopColors.SurfaceHover else Color.Transparent
    val fg = when {
        action.destructive -> DesktopColors.Error
        hovered -> DesktopColors.TextPrimary
        else -> DesktopColors.TextPrimary.copy(alpha = 0.9f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(DesktopShapes.Chip)
            .background(bg)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onTrigger)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (action.icon != null) {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = action.label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.desktopRightClickMenu(
    menuItems: () -> List<ContextMenuAction>,
): Modifier {
    val controller = LocalContextMenuController.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    return this
        .onGloballyPositioned { coords = it }
        .onPointerEvent(PointerEventType.Press) { event ->
            val isRightClick = event.buttons.isSecondaryPressed ||
                (event.buttons.isPrimaryPressed && event.keyboardModifiers.isCtrlPressed)
            if (isRightClick) {
                val localPos = event.changes.firstOrNull()?.position ?: Offset.Zero
                val winOrigin = coords?.positionInWindow() ?: Offset.Zero
                controller.show(winOrigin + localPos, menuItems())
            }
        }
}

// ---------------------------------------------------------------------------
// Brand Logos
// ---------------------------------------------------------------------------

fun loadDesktopResourceBitmap(resourceName: String): ImageBitmap? = runCatching {
    val bytes = Thread.currentThread().contextClassLoader.getResourceAsStream(resourceName)?.use { it.readBytes() }
        ?: return null
    SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

@Composable
fun MeowCatLogo(modifier: Modifier = Modifier) {
    val logo = remember { loadDesktopResourceBitmap("meow_logo.png") }
    if (logo != null) {
        Image(
            bitmap = logo,
            contentDescription = "MEOW",
            contentScale = ContentScale.Fit,
            modifier = modifier.clip(RoundedCornerShape(7.dp)),
        )
    } else {
        Canvas(modifier = modifier) {
            drawCircle(DesktopColors.Accent)
        }
    }
}

// ---------------------------------------------------------------------------
// Desktop Single-Row Section (No Horizontal Swipe; Click > to View All)
// ---------------------------------------------------------------------------

@Composable
fun DesktopContinueRow(
    title: String,
    items: List<DesktopWatchProgressEntry>,
    onResume: (DesktopWatchProgressEntry, Boolean) -> Unit,
    onOpenDetails: (CatalogItem) -> Unit,
    onRemove: (DesktopWatchProgressEntry) -> Unit,
    onSeeAll: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        DesktopSectionHeader(
            title = title,
            onSeeAll = onSeeAll,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val gap = 14.dp
            val usable = (maxWidth - 56.dp).coerceAtLeast(240.dp)
            val columns = (((usable + gap) / (248.dp + gap)).toInt()).coerceIn(2, 6)
            val visible = items.take(columns)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                visible.forEach { entry ->
                    DesktopContinueCard(
                        entry = entry,
                        onResume = { onResume(entry, false) },
                        onPlayFromStart = { onResume(entry, true) },
                        onOpenDetails = { onOpenDetails(entry.item.toDomain()) },
                        onRemove = { onRemove(entry) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat((columns - visible.size).coerceAtLeast(0)) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun DesktopMediaRow(
    title: String,
    items: List<CatalogItem>,
    style: RowStyle = RowStyle.POSTER,
    isSaved: (CatalogItem) -> Boolean,
    onToggleMyList: (CatalogItem) -> Unit,
    onOpenDetails: (CatalogItem) -> Unit,
    onQuickPlay: (CatalogItem) -> Unit,
    onCopyTitle: (CatalogItem) -> Unit,
    onSeeAll: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        DesktopSectionHeader(
            title = title,
            onSeeAll = onSeeAll,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val gap = 14.dp
            val usable = (maxWidth - 56.dp).coerceAtLeast(164.dp)
            val columns = (((usable + gap) / (164.dp + gap)).toInt()).coerceIn(3, 10)
            val visible = items.take(columns)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                visible.forEachIndexed { index, item ->
                    DesktopPosterCard(
                        item = item,
                        rank = if (style == RowStyle.TOP10) index + 1 else null,
                        saved = isSaved(item),
                        onClick = { onOpenDetails(item) },
                        onQuickPlay = { onQuickPlay(item) },
                        onToggleMyList = { onToggleMyList(item) },
                        onCopyTitle = { onCopyTitle(item) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat((columns - visible.size).coerceAtLeast(0)) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DesktopSectionHeader(
    title: String,
    onSeeAll: (() -> Unit)?,
) {
    var hovered by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clip(DesktopShapes.Pill)
                .then(
                    if (onSeeAll != null) {
                        Modifier
                            .handCursor()
                            .onPointerEvent(PointerEventType.Enter) { hovered = true }
                            .onPointerEvent(PointerEventType.Exit) { hovered = false }
                            .clickable(onClick = onSeeAll)
                    } else {
                        Modifier
                    },
                )
                .padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                color = if (hovered) Color.White else DesktopColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (onSeeAll != null) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (hovered) DesktopColors.Accent else DesktopColors.SurfaceElevated)
                        .border(1.dp, if (hovered) DesktopColors.Accent else DesktopColors.BorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = tr("查看全部", "See All"),
                        tint = if (hovered) Color.White else DesktopColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Poster Card & Continue Watching Card
// ---------------------------------------------------------------------------

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopPosterCard(
    item: CatalogItem,
    rank: Int? = null,
    saved: Boolean = false,
    onClick: () -> Unit,
    onQuickPlay: () -> Unit,
    onToggleMyList: () -> Unit,
    onCopyTitle: () -> Unit,
    modifier: Modifier = Modifier.width(164.dp),
) {
    var hovered by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (hovered) 1.035f else 1.0f, tween(140))

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .desktopRightClickMenu {
                listOf(
                    ContextMenuAction(tr("立即播放", "Play Now"), Icons.Rounded.PlayArrow) { onQuickPlay() },
                    ContextMenuAction(tr("查看详情", "View Details"), Icons.Rounded.Info) { onClick() },
                    ContextMenuAction(
                        if (saved) tr("移出我的片单", "Remove from My List") else tr("加入我的片单", "Add to My List"),
                        if (saved) Icons.Rounded.Check else Icons.Rounded.Add,
                        dividerBefore = true,
                    ) { onToggleMyList() },
                    ContextMenuAction(tr("复制片名", "Copy Title")) { onCopyTitle() },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(DesktopShapes.Card)
                .background(DesktopColors.Placeholder)
                .border(
                    width = if (hovered) 1.8.dp else 1.dp,
                    color = if (hovered) Color.White.copy(alpha = 0.85f) else DesktopColors.Border.copy(alpha = 0.4f),
                    shape = DesktopShapes.Card,
                )
                .handCursor()
                .clickable(onClick = onClick),
        ) {
            RemoteImage(
                url = item.posterUrl,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
            )

            // Top-10 badge
            if (rank != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(DesktopShapes.Badge)
                        .background(DesktopColors.Accent)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "TOP $rank",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }

            // Rating badge
            val rating = item.rating?.takeIf { it > 0f }
            if (rating != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(DesktopShapes.Badge)
                        .background(DesktopColors.PillScrim)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = DesktopColors.Warning,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = String.format("%.1f", rating),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Hover quick-action overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = hovered,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.72f),
                                ),
                            ),
                        )
                        .padding(10.dp),
                ) {
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(DesktopShapes.Pill)
                                .background(DesktopColors.Accent)
                                .handCursor()
                                .clickable(onClick = onQuickPlay)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text(tr("播放", "Play"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(DesktopColors.SurfaceElevated.copy(alpha = 0.92f))
                                .border(1.dp, DesktopColors.BorderStrong, CircleShape)
                                .handCursor()
                                .clickable(onClick = onToggleMyList),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (saved) Icons.Rounded.Check else Icons.Rounded.Add,
                                contentDescription = null,
                                tint = if (saved) DesktopColors.Success else Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(7.dp))
        Text(
            text = item.title,
            color = DesktopColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = buildList {
            item.year?.let { add(it.toString()) }
            item.genres.firstOrNull()?.let { add(it) }
        }.joinToString(" · ")
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                color = DesktopColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopContinueCard(
    entry: DesktopWatchProgressEntry,
    onResume: () -> Unit,
    onPlayFromStart: () -> Unit,
    onOpenDetails: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier.width(260.dp),
) {
    val item = remember(entry.item) { entry.item.toDomain() }
    var hovered by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (hovered) 1.03f else 1.0f, tween(140))

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .desktopRightClickMenu {
                listOf(
                    ContextMenuAction(tr("继续播放", "Resume"), Icons.Rounded.PlayArrow) { onResume() },
                    ContextMenuAction(tr("从头播放", "Play from Beginning")) { onPlayFromStart() },
                    ContextMenuAction(tr("查看详情", "View Details"), Icons.Rounded.Info) { onOpenDetails() },
                    ContextMenuAction(
                        tr("从继续观看移除", "Remove from Continue Watching"),
                        destructive = true,
                        dividerBefore = true,
                    ) { onRemove() },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(DesktopShapes.Card)
                .background(DesktopColors.Placeholder)
                .border(
                    width = if (hovered) 1.8.dp else 1.dp,
                    color = if (hovered) Color.White.copy(alpha = 0.85f) else DesktopColors.Border.copy(alpha = 0.45f),
                    shape = DesktopShapes.Card,
                )
                .handCursor()
                .clickable(onClick = onResume),
        ) {
            RemoteImage(
                url = item.backdropUrl ?: item.posterUrl,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                        ),
                    ),
            )

            // Center Play icon on hover
            androidx.compose.animation.AnimatedVisibility(
                visible = hovered,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(DesktopColors.Accent.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }

            // Info button on hover
            if (hovered) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(DesktopColors.PillScrim)
                        .handCursor()
                        .clickable(onClick = onOpenDetails),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Info, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }

            // Episode badge + Progress bar
            Column(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            ) {
                val epLabel = if (entry.episode != null) {
                    tr("第 ${entry.episode} 集", "Ep ${entry.episode}")
                } else {
                    tr("继续观看", "Resume")
                }
                Text(
                    text = epLabel,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(entry.fraction.coerceIn(0.03f, 1f))
                            .background(DesktopColors.Accent),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = DesktopColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
