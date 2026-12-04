package com.shieldstream.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.data.DesktopMyListStore
import com.shieldstream.desktop.data.DesktopSystemUtils
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.DesktopPosterCard
import com.shieldstream.tv.model.CatalogItem

@Composable
fun DesktopMyListScreen(
    myListStore: DesktopMyListStore,
    onOpenDetails: (CatalogItem) -> Unit,
    onQuickPlay: (CatalogItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val items by myListStore.items.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DesktopColors.Background)
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Text(
            text = tr("我的片单 (${items.size})", "My List (${items.size})"),
            color = DesktopColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(16.dp))

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = tr("片单还是空的。在海报上右键或悬停点击 + 即可收藏。", "Your list is empty. Hover or right-click any title to add."),
                    color = DesktopColors.TextSecondary,
                    fontSize = 14.sp,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 164.dp),
                contentPadding = PaddingValues(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.key }) { item ->
                    DesktopPosterCard(
                        item = item,
                        saved = true,
                        onClick = { onOpenDetails(item) },
                        onQuickPlay = { onQuickPlay(item) },
                        onToggleMyList = {
                            myListStore.toggle(item)
                            onShowToast(tr("已移出我的片单", "Removed from My List"))
                        },
                        onCopyTitle = {
                            DesktopSystemUtils.copyToClipboard(item.title)
                            onShowToast(tr("已复制片名: ${item.title}", "Copied: ${item.title}"))
                        },
                    )
                }
            }
        }
    }
}
