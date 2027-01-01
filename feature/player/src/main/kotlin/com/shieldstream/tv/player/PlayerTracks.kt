package com.shieldstream.tv.player

import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.rememberTexts
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.SubtitleAppearance
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import kotlin.math.roundToInt
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.shieldstream.tv.model.ExternalSubtitle
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import java.util.Locale

internal val TrackUiLocale: Locale get() = Lang.locale

internal data class TrackOption(
    val key: String,
    val title: String,
    val detail: String,
    val selected: Boolean,
    val onSelect: () -> Unit,
)

@OptIn(UnstableApi::class)
@Composable
fun TracksPanel(
    player: Player,
    external: ExternalSubsState,
    onSearchExternal: (String) -> Unit,
    onPickExternal: (ExternalSubtitle) -> Unit,
    onCloseExternal: () -> Unit,
    externalLabel: String? = null,
    syncDetail: String = "",
    appearance: SubtitleAppearance,
    onAppearanceChange: (SubtitleAppearance) -> Unit,
    onExternalOff: () -> Unit = {},
    onManualSubtitleSelection: () -> Unit = {},
    onOpenSync: () -> Unit = {},
    playbackSpeed: Float = 1f,
    onCycleSpeed: () -> Unit = {},
    videoFit: com.shieldstream.tv.model.VideoFit = com.shieldstream.tv.model.VideoFit.FIT,
    onCycleVideoFit: () -> Unit = {},
    sleepTimer: SleepTimer = SleepTimer.Off,
    sleepTimerRemainingMinutes: Int? = null,
    onCycleSleepTimer: () -> Unit = {},
    cardStyle: Boolean = false,
    onAudioSelected: (String?) -> Unit = {},
    onSubtitleSelected: (String?) -> Unit = {},
    onSubtitlesOff: () -> Unit = {},
    onSetIntroPoint: (Int) -> Unit = {},
    onSetOutroPoint: (Int) -> Unit = {},
    skipEnabled: Boolean = false,
    introSec: Int = 0,
    outroSec: Int = 0,
    onToggleSkip: () -> Unit = {},
    hasEpisodes: Boolean = false,
    onOpenEpisodes: () -> Unit = {},
    showCloseButton: Boolean = true,
    onDismiss: () -> Unit = {},
) {
    val texts = rememberTexts()
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    var showExternal by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }

    fun handleDismiss() {
        if (showExternal) {
            showExternal = false
            onCloseExternal()
        } else if (showAppearance) {
            showAppearance = false
        } else {
            onDismiss()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            // Editando subtítulos se deja ver el vídeo (en pausa) para ver el cambio sobre la imagen real.
            .background(if (showAppearance) Color.Transparent else Color.Black.copy(alpha = 0.85f))
            .pointerInput(showExternal, showAppearance) {
                detectTapGestures { handleDismiss() }
            }
            .onBackKey(enabled = showExternal || showAppearance) {
                handleDismiss()
            },
    ) {
        when {
            showExternal -> ExternalSubtitlesView(
                state = external,
                onSearch = onSearchExternal,
                onPick = onPickExternal,
            )
            showAppearance -> LiveSubtitleEditor(
                player = player,
                appearance = appearance,
                onChange = onAppearanceChange,
            )
            else -> {
            val hasSpanish = remember(tracks) { hasEmbeddedSubtitle(tracks, Lang.current.code) }
            val externalSubtitleText = texts.get(StringsR.string.player_external_subtitle)
            val syncSubtitlesText = texts.get(StringsR.string.player_sync_subtitles_3af0a4)
            val audio = remember(tracks) { audioOptions(tracks, player, texts, onAudioSelected) }
            val text = remember(tracks, hasSpanish, externalLabel, syncDetail, appearance) {
                buildList {
                    add(externalOption(hasSpanish, texts) { showExternal = true })
                    if (externalLabel != null) {
                        add(TrackOption("t_ext_active", externalLabel, externalSubtitleText, selected = true, onSelect = {}))
                        add(TrackOption("t_sync", syncSubtitlesText, syncDetail, selected = false, onSelect = onOpenSync))
                    }
                    addAll(
                        textOptions(
                            tracks,
                            player,
                            externalActive = externalLabel != null,
                            onExternalOff = onExternalOff,
                            onManualSelection = onManualSubtitleSelection,
                            onSubtitleSelected = onSubtitleSelected,
                            onSubtitlesOff = onSubtitlesOff,
                            texts = texts,
                        ),
                    )
                    add(
                        TrackOption(
                            key = "t_appearance",
                            title = texts.get(StringsR.string.subtitle_appearance) + " ›",
                            detail = texts.get(StringsR.string.subtitle_size_value, appearance.sizePercent) +
                                " · " + texts.get(StringsR.string.subtitle_position_value, appearance.verticalPositionPercent),
                            selected = false,
                            onSelect = { showAppearance = true },
                        ),
                    )
                }
            }
            val playback = remember(playbackSpeed, sleepTimer, sleepTimerRemainingMinutes, videoFit, skipEnabled, introSec, outroSec, hasEpisodes) {
                buildList {
                    if (hasEpisodes) {
                        add(
                            TrackOption(
                                key = "p_episodes",
                                title = texts.get(StringsR.string.player_episodes) + " ›",
                                detail = "",
                                selected = false,
                                onSelect = onOpenEpisodes,
                            ),
                        )
                    }
                    // Modified build: skip controls first in the playback column.
                    add(
                        TrackOption(
                            key = "p_skip_toggle",
                            title = texts.get(StringsR.string.details_skip_enable),
                            detail = if (skipEnabled) "ON" else "OFF",
                            selected = skipEnabled,
                            onSelect = onToggleSkip,
                        ),
                    )
                    add(
                        TrackOption(
                            key = "p_intro_point",
                            title = texts.get(StringsR.string.player_skip_intro_short),
                            detail = if (introSec > 0) formatSkipTime(introSec) else "",
                            selected = introSec > 0,
                            onSelect = { onSetIntroPoint((player.currentPosition / 1000).toInt()) },
                        ),
                    )
                    add(
                        TrackOption(
                            key = "p_outro_point",
                            title = texts.get(StringsR.string.player_skip_outro_short),
                            detail = if (outroSec > 0) "-" + formatSkipTime(outroSec) else "",
                            selected = outroSec > 0,
                            onSelect = {
                                val remain = ((player.duration - player.currentPosition) / 1000).toInt()
                                    .coerceAtLeast(0)
                                onSetOutroPoint(remain)
                            },
                        ),
                    )
                    add(
                        TrackOption(
                            key = "p_speed",
                            title = texts.get(StringsR.string.player_speed),
                            detail = speedLabel(playbackSpeed) +
                                if (playbackSpeed != 1f) " · " + texts.get(StringsR.string.player_speed_passthrough_note) else "",
                            selected = playbackSpeed != 1f,
                            onSelect = onCycleSpeed,
                        ),
                    )
                    add(
                        TrackOption(
                            key = "p_sleep",
                            title = texts.get(StringsR.string.player_sleep_timer),
                            detail = when (val timer = sleepTimer) {
                                SleepTimer.Off -> texts.get(StringsR.string.player_sleep_timer_off)
                                SleepTimer.EndOfEpisode -> texts.get(StringsR.string.player_sleep_timer_end_of_episode)
                                is SleepTimer.Minutes -> texts.get(
                                    StringsR.string.player_sleep_timer_minutes,
                                    sleepTimerRemainingMinutes ?: timer.minutes,
                                )
                            },
                            selected = sleepTimer != SleepTimer.Off,
                            onSelect = onCycleSleepTimer,
                        ),
                    )
                    add(
                        TrackOption(
                            key = "p_fit",
                            title = texts.get(StringsR.string.player_video_fit),
                            detail = when (videoFit) {
                                com.shieldstream.tv.model.VideoFit.FIT -> texts.get(StringsR.string.player_video_fit_original)
                                com.shieldstream.tv.model.VideoFit.ZOOM -> texts.get(StringsR.string.player_video_fit_zoom)
                                com.shieldstream.tv.model.VideoFit.STRETCH -> texts.get(StringsR.string.player_video_fit_stretch)
                            },
                            selected = videoFit != com.shieldstream.tv.model.VideoFit.FIT,
                            onSelect = onCycleVideoFit,
                        ),
                    )
                }
            }
            TracksView(
                audio = audio,
                text = text,
                playback = playback,
                cardStyle = cardStyle,
            )
            }
        }
        if (showCloseButton) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 24.dp, end = 36.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = null, indication = null, onClick = ::handleDismiss),
            ) {
                Icon(LineIcons.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        if (showExternal || showAppearance) {
            Text(
                text = localizedStringResource(StringsR.string.player_back_to_return_to_audio_subtitles),
                color = Color.White.copy(alpha = 0.5f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun TracksView(
    audio: List<TrackOption>,
    text: List<TrackOption>,
    playback: List<TrackOption>,
    cardStyle: Boolean,
) {
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { initialFocus.requestFocus() }
    }
    val audioFocusIndex = audio.indexOfFirst { it.selected }.coerceAtLeast(0)

    val adaptive = LocalAdaptiveLayout.current
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
        if (adaptive.useBottomNav) {
            Column(
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .fillMaxHeight(0.84f)
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .background(Color(0xE6101014), RoundedCornerShape(12.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                OptionColumn(
                    title = localizedStringResource(StringsR.string.player_audio),
                    options = audio,
                    emptyText = localizedStringResource(StringsR.string.player_no_audio_tracks),
                    onClick = { it.onSelect() },
                    focusIndex = audioFocusIndex,
                    focusRequester = initialFocus,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                OptionColumn(
                    title = localizedStringResource(StringsR.string.player_subtitles),
                    options = text,
                    emptyText = "",
                    onClick = { it.onSelect() },
                    focusIndex = -1,
                    focusRequester = null,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                modifier = Modifier
                    .heightIn(max = TracksPanelHeight)
                    .fillMaxHeight(0.86f)
                    .widthIn(max = 640.dp)
                    .background(Color(0xE6101014), RoundedCornerShape(12.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 26.dp, vertical = 22.dp),
            ) {
                OptionColumn(
                    title = localizedStringResource(StringsR.string.player_audio),
                    options = audio,
                    emptyText = localizedStringResource(StringsR.string.player_no_audio_tracks),
                    onClick = { it.onSelect() },
                    focusIndex = audioFocusIndex,
                    focusRequester = initialFocus,
                    modifier = Modifier.weight(1f).widthIn(max = TrackColumnWidth),
                )
                OptionColumn(
                    title = localizedStringResource(StringsR.string.player_subtitles),
                    options = text,
                    emptyText = "",
                    onClick = { it.onSelect() },
                    focusIndex = -1,
                    focusRequester = null,
                    modifier = Modifier.weight(1f).widthIn(max = TrackColumnWidth),
                )
            }
        }
    }
}

@Composable
internal fun SingleColumnSheet(
    title: String,
    options: List<TrackOption>,
    initialFocusIndex: Int = 0,
    showCloseButton: Boolean = true,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { initialFocus.requestFocus() }
    }
    val focusIdx = initialFocusIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    val sheetWidth = 340.dp
    val sheetHeight = (options.size * 58 + 86).coerceIn(170, 360).dp

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .onBackKey(enabled = true, onBack = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .widthIn(max = sheetWidth)
                .fillMaxWidth()
                .heightIn(max = sheetHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xF0121214))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            OptionColumn(
                title = title,
                options = options,
                emptyText = "",
                onClick = { it.onSelect() },
                focusIndex = focusIdx,
                focusRequester = initialFocus,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (showCloseButton) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 24.dp, end = 36.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = null, indication = null, onClick = onDismiss),
            ) {
                Icon(LineIcons.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ColumnDivider() {
    Box(
        Modifier
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .width(1.dp)
            .fillMaxHeight()
            .background(Color.White.copy(alpha = 0.10f)),
    )
}

internal data class SettingsColumnSpec(
    val title: String,
    val options: List<TrackOption>,
    val emptyText: String = "",
    val initialSelectedIndex: Int = 0,
    val width: Dp = PlaybackColumnWidth,
)

@Composable
internal fun MultiColumnSettingsOverlay(
    columns: List<SettingsColumnSpec>,
    cardStyle: Boolean = false,
    lastColumn: Int,
    lastRowByColumn: Map<Int, Int>,
    onFocusMoved: (col: Int, row: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    if (columns.isEmpty()) return
    BackHandler(onBack = onDismiss)
    val startCol = lastColumn.coerceIn(0, columns.lastIndex)
    val listStates = List(columns.size) { rememberLazyListState() }
    val resolvedRows = columns.indices.map { colIdx ->
        val size = columns[colIdx].options.size
        if (size <= 0) 0 else (lastRowByColumn[colIdx] ?: columns[colIdx].initialSelectedIndex).coerceIn(0, size - 1)
    }
    val startRow = resolvedRows[startCol]
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        columns.indices.forEach { colIdx ->
            val r = resolvedRows[colIdx]
            if (r > 0) runCatching { listStates[colIdx].scrollToItem(r) }
        }
        withFrameNanos { }
        runCatching { initialFocus.requestFocus() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(bottom = 32.dp)
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .onBackKey(enabled = true, onBack = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .height(TracksPanelHeight)
                .then(if (cardStyle) Modifier.background(TracksPanelColor, RoundedCornerShape(18.dp)) else Modifier)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 20.dp, vertical = 22.dp),
        ) {
            columns.forEachIndexed { colIdx, col ->
                if (colIdx > 0) ColumnDivider()
                OptionColumn(
                    title = col.title,
                    options = col.options,
                    emptyText = col.emptyText,
                    onClick = { it.onSelect() },
                    focusIndex = if (colIdx == startCol) startRow else -1,
                    focusRequester = if (colIdx == startCol) initialFocus else null,
                    listState = listStates[colIdx],
                    onOptionFocused = { rowIdx -> onFocusMoved(colIdx, rowIdx) },
                    modifier = Modifier.width(col.width),
                )
            }
        }
    }
}

@Composable
internal fun OptionColumn(
    title: String,
    options: List<TrackOption>,
    emptyText: String,
    onClick: (TrackOption) -> Unit,
    focusIndex: Int,
    focusRequester: FocusRequester?,
    listState: LazyListState = rememberLazyListState(),
    onOptionFocused: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = title,
            color = Color.White,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 14.dp),
        )
        Spacer(Modifier.height(10.dp))
        if (options.isEmpty()) {
            Text(emptyText, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyLarge)
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(options, key = { _, o -> o.key }) { index, option ->
                    OptionRow(
                        option = option,
                        onClick = { onClick(option) },
                        onFocused = { onOptionFocused?.invoke(index) },
                        modifier = if (index == focusIndex && focusRequester != null) {
                            Modifier.focusRequester(focusRequester)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun OptionRow(
    option: TrackOption,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val fg = Color.White
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(6.dp))
            .border(if (focused) 1.dp else 0.dp, if (focused) Color.White.copy(alpha = 0.26f) else Color.Transparent, RoundedCornerShape(6.dp))
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (option.selected) "✓" else "",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.width(24.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = option.title,
                color = fg,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (focused || option.selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (option.detail.isNotBlank()) {
                Text(
                    text = option.detail,
                    color = if (focused) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.55f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// ---------------------------------------------------------------------------

private val TrackColumnWidth = 236.dp

private val PlaybackColumnWidth = 214.dp

private val TracksPanelHeight = 420.dp

private val TracksPanelColor = Color(0xF2181A20)

/** Format skip seconds as m:ss (or mm:ss). */
private fun formatSkipTime(seconds: Int): String {
    val m = seconds / 60
    val sec = seconds % 60
    return "%d:%02d".format(java.util.Locale.US, m, sec)
}
