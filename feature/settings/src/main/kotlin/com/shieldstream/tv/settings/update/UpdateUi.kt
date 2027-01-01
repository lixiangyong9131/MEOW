package com.shieldstream.tv.settings.update

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.AppUpdate
import com.shieldstream.tv.domain.UpdateState
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.TvButtonEmphasis
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import kotlinx.coroutines.delay

private val Panel = Color(0xFF141416)
private val Muted = Color.White.copy(alpha = 0.6f)
private val Green = Color(0xFF46D369)

@Composable
fun UpdatePrompt(
    viewModel: UpdateViewModel = hiltViewModel(),
) {
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onResumed()
        onPauseOrDispose { }
    }
    val visible = prompt as? UpdatePromptUiState.Visible ?: return
    val context = LocalContext.current
    val adaptive = LocalAdaptiveLayout.current
    Dialog(
        onDismissRequest = viewModel::later,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = adaptive.editorDialogMaxWidth)
                .fillMaxWidth()
                .background(Panel, RoundedCornerShape(12.dp))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(if (adaptive.isPhone) 20.dp else 28.dp),
        ) {
            when (val s = visible.state) {
                is UpdateState.Available -> UpdateBody(
                    title = localizedStringResource(StringsR.string.update_available_version, s.update.version),
                    subtitle = localizedStringResource(StringsR.string.update_current_version, s.current),
                    update = s.update,
                    isCompact = adaptive.isPhone,
                ) {
                    Buttons(
                        primary = localizedStringResource(StringsR.string.update_download_now),
                        onPrimary = viewModel::update,
                        secondary = localizedStringResource(StringsR.string.settings_not_now),
                        onSecondary = viewModel::later,
                    )
                }
                is UpdateState.Downloading -> UpdateBody(
                    title = localizedStringResource(StringsR.string.update_downloading_version, s.update.version),
                    subtitle = "${(s.progress * 100).toInt()} %",
                    update = null,
                    isCompact = adaptive.isPhone,
                ) {
                    ProgressBar(s.progress)
                    Spacer(Modifier.height(18.dp))
                    Buttons(
                        primary = localizedStringResource(StringsR.string.settings_keep_downloading_in_background),
                        onPrimary = viewModel::later,
                    )
                }
                is UpdateState.ReadyToInstall -> UpdateBody(
                    title = localizedStringResource(StringsR.string.update_downloaded_ready_title, s.update.version),
                    subtitle = localizedStringResource(StringsR.string.update_downloaded_ready_desc),
                    update = s.update,
                    isCompact = adaptive.isPhone,
                ) {
                    Buttons(
                        primary = localizedStringResource(StringsR.string.update_install_now),
                        onPrimary = viewModel::update,
                        secondary = localizedStringResource(StringsR.string.settings_not_now),
                        onSecondary = viewModel::later,
                    )
                }
                is UpdateState.Installing -> UpdateBody(
                    title = localizedStringResource(StringsR.string.settings_ready_to_install),
                    subtitle = localizedStringResource(StringsR.string.update_installing_version, s.update.version),
                    update = null,
                    isCompact = adaptive.isPhone,
                ) {
                    Buttons(
                        primary = localizedStringResource(StringsR.string.settings_open_the_installer_again),
                        onPrimary = viewModel::update,
                        secondary = localizedStringResource(StringsR.string.settings_close),
                        onSecondary = viewModel::later,
                    )
                }
                is UpdateState.NeedsPermission -> UpdateBody(
                    title = localizedStringResource(StringsR.string.settings_one_permission_needed_first_time_only),
                    subtitle = localizedStringResource(StringsR.string.settings_android_asks_to_allow_bambi_to_install),
                    update = null,
                    isCompact = adaptive.isPhone,
                ) {
                    Buttons(
                        primary = localizedStringResource(StringsR.string.settings_open_settings),
                        onPrimary = { viewModel.openInstallPermission(context) },
                        secondary = localizedStringResource(StringsR.string.settings_done_update),
                        onSecondary = viewModel::update,
                    )
                }
                UpdateState.Checking -> UpdateBody(
                    title = localizedStringResource(StringsR.string.settings_checking_for_updates),
                    subtitle = localizedStringResource(StringsR.string.update_checking_desc, viewModel.currentVersion),
                    update = null,
                    isCompact = adaptive.isPhone,
                ) {
                    LinearProgressIndicator(
                        color = AppColors.Accent,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                    Spacer(Modifier.height(18.dp))
                    Buttons(
                        primary = localizedStringResource(StringsR.string.settings_close),
                        onPrimary = viewModel::later,
                    )
                }
                is UpdateState.UpToDate -> UpdateBody(
                    title = localizedStringResource(StringsR.string.settings_you_re_up_to_date),
                    subtitle = localizedStringResource(StringsR.string.update_latest_version_desc, s.current),
                    update = null,
                    isCompact = adaptive.isPhone,
                ) {
                    Buttons(
                        primary = localizedStringResource(StringsR.string.update_recheck),
                        onPrimary = viewModel::checkNow,
                        secondary = localizedStringResource(StringsR.string.settings_close),
                        onSecondary = viewModel::later,
                    )
                }
                is UpdateState.Failed -> UpdateBody(
                    title = localizedStringResource(StringsR.string.settings_couldn_t_update),
                    subtitle = s.message,
                    update = null,
                    isCompact = adaptive.isPhone,
                ) {
                    Buttons(
                        primary = localizedStringResource(StringsR.string.settings_retry),
                        onPrimary = viewModel::retryFailed,
                        secondary = localizedStringResource(StringsR.string.settings_not_now),
                        onSecondary = viewModel::later,
                    )
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun UpdateBody(
    title: String,
    subtitle: String,
    update: AppUpdate?,
    isCompact: Boolean,
    actions: @Composable () -> Unit,
) {
    Text(
        text = title,
        color = Color.White,
        fontSize = if (isCompact) 20.sp else 24.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = subtitle,
        color = Muted,
        fontSize = if (isCompact) 14.sp else 16.sp,
    )
    if (update != null && update.sizeBytes > 0L) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = localizedStringResource(StringsR.string.update_size_mb, update.sizeBytes / (1024f * 1024f)),
            color = Color.White.copy(alpha = 0.48f),
            fontSize = 12.sp,
        )
    }
    val notes = update?.notes?.let(::cleanNotes).orEmpty()
    if (notes.isNotBlank()) {
        Spacer(Modifier.height(14.dp))
        Text(
            text = localizedStringResource(StringsR.string.settings_what_s_new),
            color = Color.White,
            fontSize = if (isCompact) 15.sp else 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = if (isCompact) 180.dp else 220.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = notes,
                color = Muted,
                fontSize = if (isCompact) 13.sp else 15.sp,
                lineHeight = if (isCompact) 19.sp else 21.sp,
            )
        }
    }
    Spacer(Modifier.height(22.dp))
    actions()
}

private fun cleanNotes(raw: String): String = raw
    .substringBefore("### Instalar")
    .lines()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .joinToString("\n") { it.replace("**", "").replace("`", "") }

@Composable
private fun Buttons(primary: String, onPrimary: () -> Unit, secondary: String? = null, onSecondary: () -> Unit = {}) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(primary) {
        repeat(3) {
            runCatching { requester.requestFocus() }
            delay(100)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TvButton(
            text = primary,
            emphasis = TvButtonEmphasis.Primary,
            onClick = onPrimary,
            modifier = Modifier.focusRequester(requester),
        )
        if (secondary != null) {
            TvButton(text = secondary, onClick = onSecondary)
        }
    }
}

@Composable
private fun ProgressBar(progress: Float) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(4.dp)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(8.dp)
                .background(AppColors.Accent, RoundedCornerShape(4.dp)),
        )
    }
}

@Composable
fun UpdateCard(
    modifier: Modifier = Modifier,
    viewModel: UpdateViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentVer = viewModel.currentVersion
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.onUpdatePageEntered()
    }

    val subtitle = when (val s = state) {
        UpdateState.Unsupported -> localizedStringResource(StringsR.string.update_current_version_line, currentVer)
        UpdateState.Idle -> localizedStringResource(StringsR.string.update_button_idle_hint, currentVer)
        UpdateState.Checking -> localizedStringResource(StringsR.string.settings_checking_for_updates)
        is UpdateState.UpToDate -> localizedStringResource(StringsR.string.update_button_latest_hint, currentVer)
        is UpdateState.Available -> localizedStringResource(StringsR.string.update_button_available_hint, currentVer, s.update.version)
        is UpdateState.Downloading -> localizedStringResource(
            StringsR.string.update_button_downloading_hint,
            currentVer,
            s.update.version,
            (s.progress * 100).toInt(),
        )
        is UpdateState.ReadyToInstall -> localizedStringResource(StringsR.string.update_button_downloaded_hint, currentVer, s.update.version)
        is UpdateState.NeedsPermission -> localizedStringResource(StringsR.string.update_button_downloaded_hint, currentVer, s.update.version)
        is UpdateState.Installing -> localizedStringResource(StringsR.string.settings_press_install_in_android_s_window)
        is UpdateState.Failed -> "${localizedStringResource(StringsR.string.update_current_version_line, currentVer)} · ${s.message}"
    }

    val badgeText = when (val s = state) {
        is UpdateState.Available -> localizedStringResource(StringsR.string.update_badge_new)
        is UpdateState.ReadyToInstall, is UpdateState.NeedsPermission -> localizedStringResource(StringsR.string.update_badge_install)
        is UpdateState.Downloading -> "${(s.progress * 100).toInt()}%"
        UpdateState.Checking -> localizedStringResource(StringsR.string.settings_checking_for_updates)
        is UpdateState.UpToDate -> localizedStringResource(StringsR.string.update_badge_latest)
        else -> localizedStringResource(StringsR.string.update_badge_check)
    }

    val badgeColor = when (state) {
        is UpdateState.Available, is UpdateState.Downloading -> AppColors.Accent
        is UpdateState.ReadyToInstall, is UpdateState.NeedsPermission -> Green.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val badgeTextColor = when (state) {
        is UpdateState.Available, is UpdateState.Downloading -> Color.White
        is UpdateState.ReadyToInstall, is UpdateState.NeedsPermission -> Green
        else -> Color.White.copy(alpha = 0.72f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White.copy(alpha = 0.11f) else Panel, RoundedCornerShape(8.dp))
            .border(
                width = 1.dp,
                color = if (focused) Color.White.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(8.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable { viewModel.onUpdateCardClicked() }
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = localizedStringResource(StringsR.string.update_button_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = badgeText,
            color = badgeTextColor,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(badgeColor)
                .padding(horizontal = 11.dp, vertical = 5.dp),
        )
    }
}
