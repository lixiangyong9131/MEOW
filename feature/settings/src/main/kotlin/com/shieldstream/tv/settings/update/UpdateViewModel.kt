package com.shieldstream.tv.settings.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.domain.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface UpdatePromptUiState {
    data object Hidden : UpdatePromptUiState
    data class Visible(val state: UpdateState) : UpdatePromptUiState
}

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updates: UpdateRepository,
) : ViewModel() {

    val currentVersion: String = updates.currentVersion

    val state: StateFlow<UpdateState> = updates.state

    val prompt: StateFlow<UpdatePromptUiState> = combine(
        updates.state,
        updates.promptDismissed,
        updates.showCheckResultPrompt,
    ) { s, dismissed, showStatus ->
        val relevant = when (s) {
            is UpdateState.Available,
            is UpdateState.Downloading,
            is UpdateState.ReadyToInstall,
            is UpdateState.NeedsPermission,
            is UpdateState.Installing -> true
            is UpdateState.Failed -> s.update != null || showStatus
            UpdateState.Checking,
            is UpdateState.UpToDate -> showStatus
            else -> false
        }
        if (relevant && !dismissed) UpdatePromptUiState.Visible(s) else UpdatePromptUiState.Hidden
    }.stateIn(viewModelScope, SharingStarted.Eagerly, UpdatePromptUiState.Hidden)

    fun onUpdatePageEntered() {
        when (updates.state.value) {
            is UpdateState.ReadyToInstall,
            is UpdateState.NeedsPermission -> updates.openPrompt()
            is UpdateState.Idle -> updates.checkIfIdle()
            else -> Unit
        }
    }

    fun onUpdateCardClicked() {
        when (val s = updates.state.value) {
            is UpdateState.Available,
            is UpdateState.Downloading,
            is UpdateState.ReadyToInstall,
            is UpdateState.NeedsPermission,
            is UpdateState.Installing -> updates.openPrompt()
            is UpdateState.Failed -> if (s.update != null) updates.openPrompt() else updates.check(manual = true)
            else -> updates.check(manual = true)
        }
    }

    fun checkNow() = updates.check(manual = true)

    fun update() = updates.downloadAndInstall()

    fun retryFailed() {
        val s = updates.state.value as? UpdateState.Failed
        if (s?.update != null) updates.downloadAndInstall() else updates.check(manual = true)
    }

    fun later() = updates.dismissPrompt()

    fun onResumed() {
        if (updates.state.value is UpdateState.NeedsPermission) updates.downloadAndInstall()
    }

    fun openInstallPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        return runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }
}
