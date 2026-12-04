package com.shieldstream.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopImageLoader
import com.shieldstream.desktop.data.DesktopPaths
import com.shieldstream.desktop.data.DesktopSettingsStore
import com.shieldstream.desktop.data.DesktopSystemUtils
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopLanguage
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.tv.model.CmsSource
import com.shieldstream.tv.model.CmsSources
import com.shieldstream.tv.model.VideoFit
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DesktopSettingsScreen(
    catalogService: DesktopCatalogService,
    settingsStore: DesktopSettingsStore,
    onShowToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by settingsStore.state.collectAsState()
    val cmsList = remember(settings.cmsSources) { settingsStore.cmsSources }

    var newSourceName by remember { mutableStateOf("") }
    var newSourceUrl by remember { mutableStateOf("") }
    val testStatus = remember { mutableStateMapOf<String, String>() }
    val testingMap = remember { mutableStateMapOf<String, Boolean>() }
    var cacheSizeBytes by remember { mutableStateOf(DesktopImageLoader.cacheSizeBytes()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DesktopColors.Background),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Text(
                text = tr("应用设置", "Settings"),
                color = DesktopColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Language & Playback preferences
        item {
            SettingsSection(title = tr("通用与播放偏好", "General & Playback")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(tr("界面语言", "Interface Language"), color = DesktopColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(tr("即时切换桌面端菜单和按钮语言", "Switch desktop interface language"), color = DesktopColors.TextSecondary, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DesktopLanguage.entries.forEach { lang ->
                            FilterChip(
                                label = lang.label,
                                selected = settings.language == lang.name,
                                onClick = { settingsStore.update { it.copy(language = lang.name) } },
                            )
                        }
                    }
                }

                SettingsToggleRow(
                    title = tr("剧集自动播放下一集", "Auto-play Next Episode"),
                    subtitle = tr("当前剧集播放结束时自动切换下一集", "Automatically advance to next episode"),
                    checked = settings.autoNextEpisode,
                    onCheckedChange = { checked -> settingsStore.update { it.copy(autoNextEpisode = checked) } },
                )

                SettingsToggleRow(
                    title = tr("自动跳过片头片尾", "Auto-skip Intro & Outro"),
                    subtitle = tr("当影片配置了跳过时间点时自动执行跳过", "Skip configured intro/outro timestamps automatically"),
                    checked = settings.autoSkipIntro,
                    onCheckedChange = { checked -> settingsStore.update { it.copy(autoSkipIntro = checked) } },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(tr("默认画面填充模式", "Default Video Aspect Mode"), color = DesktopColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VideoFit.entries.forEach { fit ->
                            val label = when (fit) {
                                VideoFit.FIT -> tr("适应窗口", "Fit")
                                VideoFit.ZOOM -> tr("裁剪铺满", "Crop/Zoom")
                                VideoFit.STRETCH -> tr("拉伸填充", "Stretch")
                            }
                            FilterChip(
                                label = label,
                                selected = settings.videoFit == fit.name,
                                onClick = { settingsStore.update { it.copy(videoFit = fit.name) } },
                            )
                        }
                    }
                }
            }
        }

        // CMS Sources management
        item {
            SettingsSection(title = tr("CMS 影视源管理", "CMS Video Sources")) {
                Text(
                    text = tr("可启用/停用内置影视站，或添加兼容苹果 CMS V10 接口的自定义站点。", "Enable/disable built-in sources or add custom CMS V10 APIs."),
                    color = DesktopColors.TextSecondary,
                    fontSize = 12.sp,
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cmsList.forEach { src ->
                        CmsSourceRow(
                            source = src,
                            testing = testingMap[src.id] == true,
                            statusText = testStatus[src.id],
                            onToggle = { enabled ->
                                val next = cmsList.map { if (it.id == src.id) it.copy(enabled = enabled) else it }
                                settingsStore.setCmsSources(next)
                            },
                            onTest = {
                                scope.launch {
                                    testingMap[src.id] = true
                                    val res = catalogService.cmsStreams.checkSite(src.url)
                                    testingMap[src.id] = false
                                    testStatus[src.id] = res.fold(
                                        onSuccess = { count -> tr("可用 ($count 条测试数据)", "OK ($count items)") },
                                        onFailure = { err -> tr("连接失败: ${err.message}", "Failed: ${err.message}") },
                                    )
                                }
                            },
                            onDelete = if (!src.builtIn) {
                                {
                                    val next = cmsList.filterNot { it.id == src.id }
                                    settingsStore.setCmsSources(next)
                                    onShowToast(tr("已删除 ${src.name}", "Removed ${src.name}"))
                                }
                            } else null,
                        )
                    }
                }

                // Add custom CMS source
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = newSourceName,
                        onValueChange = { newSourceName = it },
                        modifier = Modifier.width(160.dp),
                        singleLine = true,
                        placeholder = { Text(tr("名称（可选）", "Name (opt.)"), color = DesktopColors.TextMuted, fontSize = 13.sp) },
                        shape = DesktopShapes.Control,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DesktopColors.Accent,
                            unfocusedBorderColor = DesktopColors.Border,
                            focusedContainerColor = DesktopColors.Field,
                            unfocusedContainerColor = DesktopColors.Field,
                            focusedTextColor = DesktopColors.TextPrimary,
                            unfocusedTextColor = DesktopColors.TextPrimary,
                        ),
                    )
                    OutlinedTextField(
                        value = newSourceUrl,
                        onValueChange = { newSourceUrl = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("https://example.com/api.php/provide/vod", color = DesktopColors.TextMuted, fontSize = 13.sp) },
                        shape = DesktopShapes.Control,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DesktopColors.Accent,
                            unfocusedBorderColor = DesktopColors.Border,
                            focusedContainerColor = DesktopColors.Field,
                            unfocusedContainerColor = DesktopColors.Field,
                            focusedTextColor = DesktopColors.TextPrimary,
                            unfocusedTextColor = DesktopColors.TextPrimary,
                        ),
                    )
                    Row(
                        modifier = Modifier
                            .height(50.dp)
                            .clip(DesktopShapes.Control)
                            .background(DesktopColors.Accent)
                            .handCursor()
                            .clickable {
                                val created = CmsSources.createCustom(newSourceName, newSourceUrl)
                                if (created == null) {
                                    onShowToast(tr("请输入合法的 http/https 采集接口地址", "Invalid http/https CMS URL"))
                                } else if (cmsList.any { it.url.equals(created.url, ignoreCase = true) }) {
                                    onShowToast(tr("该源已存在", "Source already exists"))
                                } else {
                                    settingsStore.setCmsSources(cmsList + created)
                                    newSourceName = ""
                                    newSourceUrl = ""
                                    onShowToast(tr("已添加 ${created.name}", "Added ${created.name}"))
                                }
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text(tr("添加源", "Add"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Storage & Cache
        item {
            SettingsSection(title = tr("缓存与本地数据", "Cache & Storage")) {
                val mb = String.format("%.1f MB", cacheSizeBytes / (1024.0 * 1024.0))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(tr("图片与片库缓存 ($mb)", "Image & Catalog Cache ($mb)"), color = DesktopColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(DesktopPaths.dataDir.absolutePath, color = DesktopColors.TextMuted, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HeaderChipButton(
                            icon = Icons.Rounded.FolderOpen,
                            label = tr("打开数据目录", "Open Folder"),
                            active = false,
                            onClick = { DesktopSystemUtils.openFolder(DesktopPaths.dataDir) },
                        )
                        HeaderChipButton(
                            icon = Icons.Rounded.DeleteOutline,
                            label = tr("清除缓存", "Clear Cache"),
                            active = false,
                            onClick = {
                                DesktopImageLoader.clearCache()
                                catalogService.clearCatalogCache()
                                cacheSizeBytes = DesktopImageLoader.cacheSizeBytes()
                                onShowToast(tr("缓存已清除", "Cache cleared"))
                            },
                        )
                    }
                }
            }
        }

        // Shortcuts reference
        item {
            SettingsSection(title = tr("桌面端交互与快捷键", "Mouse & Keyboard Shortcuts")) {
                val tips = listOf(
                    tr("全局浏览：鼠标左键查看详情，右键弹出快捷菜单，悬停卡片可直接播放或收藏", "Browse: Left-click for details, Right-click for context menu, Hover for quick play"),
                    tr("横向片单：支持触控板双指左右滑动、鼠标点击两侧 ‹ › 箭头翻页", "Rows: Two-finger swipe or click ‹ › edge arrows"),
                    tr("播放器鼠标：单击播放/暂停，双击切换全屏，右键打开菜单，滚轮调节音量", "Player Mouse: Click play/pause, Double-click fullscreen, Right-click menu, Wheel volume"),
                    tr("播放器键盘：Space 播放/暂停 · ←/→ 快退/快进 10 秒 · ↑/↓ 音量 · M 静音 · F 全屏 · N 下一集 · Esc 退出", "Player Keys: Space play/pause · ←/→ ±10s · ↑/↓ volume · M mute · F fullscreen · N next · Esc back"),
                )
                tips.forEach { line ->
                    Text("• $line", color = DesktopColors.TextSecondary, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DesktopShapes.Panel)
            .background(DesktopColors.Surface)
            .border(1.dp, DesktopColors.Border, DesktopShapes.Panel)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, color = DesktopColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, color = DesktopColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = DesktopColors.TextSecondary, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = DesktopColors.Accent,
                uncheckedThumbColor = DesktopColors.TextSecondary,
                uncheckedTrackColor = DesktopColors.SurfaceElevated,
            ),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CmsSourceRow(
    source: CmsSource,
    testing: Boolean,
    statusText: String?,
    onToggle: (Boolean) -> Unit,
    onTest: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DesktopShapes.Control)
            .background(DesktopColors.BackgroundRaised)
            .border(1.dp, DesktopColors.Border, DesktopShapes.Control)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Checkbox(
            checked = source.enabled,
            onCheckedChange = onToggle,
            colors = CheckboxDefaults.colors(checkedColor = DesktopColors.Accent, checkmarkColor = Color.White),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(source.name, color = DesktopColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (source.builtIn) {
                    Text(
                        text = tr("内置", "Built-in"),
                        color = DesktopColors.TextMuted,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .clip(DesktopShapes.Badge)
                            .background(DesktopColors.SurfaceElevated)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = if (source.builtIn) tr("内置影视线路 · 点击右侧可测速", "Built-in source · click Test to check") else source.url,
                color = DesktopColors.TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!statusText.isNullOrBlank()) {
                val ok = statusText.startsWith("可用") || statusText.startsWith("OK")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) DesktopColors.Success else DesktopColors.Error,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(statusText, color = if (ok) DesktopColors.Success else DesktopColors.Error, fontSize = 11.sp)
                }
            }
        }

        if (testing) {
            CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            HeaderChipButton(
                icon = Icons.Rounded.NetworkCheck,
                label = tr("测速", "Test"),
                active = false,
                onClick = onTest,
            )
        }

        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(DesktopShapes.Chip)
                    .handCursor()
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = DesktopColors.Error, modifier = Modifier.size(18.dp))
            }
        }
    }
}
