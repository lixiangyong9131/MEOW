package com.shieldstream.tv.ui.component

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import com.shieldstream.tv.ui.theme.LocalLightweightUi

private tailrec fun Context.findBackDispatcherOwner(): OnBackPressedDispatcherOwner? = when (this) {
    is OnBackPressedDispatcherOwner -> this
    is ContextWrapper -> baseContext.findBackDispatcherOwner()
    else -> null
}

@Composable
private fun DialogBackHandler(onBack: () -> Unit) {
    val currentOnBack by rememberUpdatedState(onBack)
    val dispatcher = LocalContext.current.findBackDispatcherOwner()?.onBackPressedDispatcher ?: return
    val lifecycleOwner = LocalLifecycleOwner.current
    val callback = remember {
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                currentOnBack()
            }
        }
    }
    DisposableEffect(dispatcher, lifecycleOwner) {
        dispatcher.addCallback(lifecycleOwner, callback)
        onDispose { callback.remove() }
    }
}

val LocalModalScrimAlpha = compositionLocalOf<MutableState<Float>?> { null }

@Composable
private fun ReportModalScrim(alpha: Float) {
    val host = LocalModalScrimAlpha.current ?: return
    LaunchedEffect(alpha) { host.value = alpha }
    DisposableEffect(host) {
        onDispose { host.value = 0f }
    }
}

@Composable
fun BottomActionDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.84f,
    bottomPadding: Dp = 44.dp,
    consumeOpeningKeyRelease: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    DialogBackHandler(onBack = onDismiss)
    ReportModalScrim(scrimAlpha)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = scrimAlpha * 0.78f),
                    0.55f to Color.Black.copy(alpha = scrimAlpha),
                    1f to Color.Black.copy(alpha = (scrimAlpha + 0.14f).coerceAtMost(1f)),
                ),
            )
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .then(if (consumeOpeningKeyRelease) Modifier.consumeInitialConfirmationKeyUp() else Modifier)
            .onBackKey(enabled = true, onBack = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 16.dp, end = 16.dp, bottom = bottomPadding + navBottom),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 640.dp),
            )
            content()
        }
    }
}

data class ActionMenuItem(
    val text: String,
    val icon: ImageVector?,
    val onClick: () -> Unit,
)

/**
 * Netflix TV style centered modal action menu with full-width inverted-white focus rows,
 * adapting to a bottom sheet on portrait phones and supporting tap-outside / gesture Back dismissal.
 * [consumeOpeningKeyRelease] prevents the long-press OK key-up from accidentally firing the first item.
 */
@Composable
fun ActionMenuDialog(
    title: String,
    actions: List<ActionMenuItem>,
    onDismiss: () -> Unit,
    scrimAlpha: Float = 0.84f,
    consumeOpeningKeyRelease: Boolean = false,
) {
    DialogBackHandler(onBack = onDismiss)
    val adaptive = LocalAdaptiveLayout.current
    val lightweight = LocalLightweightUi.current
    val firstActionRequester = remember { FocusRequester() }
    var entered by remember { mutableStateOf(lightweight) }
    LaunchedEffect(Unit) {
        entered = true
        if (adaptive.isTv) {
            firstActionRequester.requestFocusWithRetry()
        } else {
            runCatching { firstActionRequester.requestFocus() }
        }
    }
    val entryAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(if (lightweight) 0 else 140, easing = FastOutSlowInEasing),
        label = "dialogAlpha",
    )
    val entryScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.96f,
        animationSpec = tween(if (lightweight) 0 else 150, easing = FastOutSlowInEasing),
        label = "dialogScale",
    )
    val bottomSheetMode = adaptive.useBottomNav
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val panelShape = if (bottomSheetMode) RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp) else MenuPanelShape
    val resolvedScrimAlpha = scrimAlpha.coerceIn(0.75f, 0.94f) * entryAlpha
    ReportModalScrim(resolvedScrimAlpha)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = resolvedScrimAlpha))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .then(if (consumeOpeningKeyRelease) Modifier.consumeInitialConfirmationKeyUp() else Modifier)
            .onBackKey(enabled = true, onBack = onDismiss),
        contentAlignment = if (bottomSheetMode) Alignment.BottomCenter else Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (bottomSheetMode) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 16.dp)
                            .widthIn(max = adaptive.actionDialogMaxWidth)
                            .fillMaxWidth()
                    },
                )
                .graphicsLayer {
                    alpha = entryAlpha
                    scaleX = if (bottomSheetMode) 1f else entryScale
                    scaleY = if (bottomSheetMode) 1f else entryScale
                    translationY = if (bottomSheetMode) (1f - entryAlpha) * 48f else 0f
                }
                .pointerInput(Unit) { detectTapGestures { } }
                .clip(panelShape)
                .background(Color(0xFA141418))
                .border(1.dp, Color.White.copy(alpha = 0.12f), panelShape)
                .padding(
                    start = 24.dp,
                    end = 24.dp,
                    top = 20.dp,
                    bottom = 22.dp + if (bottomSheetMode) navBottom else 0.dp,
                ),
        ) {
            if (bottomSheetMode) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 14.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.24f), RoundedCornerShape(50)),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .width(4.dp)
                        .height(20.dp)
                        .background(AppColors.Accent, RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                actions.forEachIndexed { index, action ->
                    NetflixActionMenuRow(
                        text = action.text,
                        icon = action.icon,
                        onClick = action.onClick,
                        modifier = if (index == 0) Modifier.focusRequester(firstActionRequester) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun NetflixActionMenuRow(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val contentColor = if (focused) Color.Black else Color.White.copy(alpha = 0.90f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(ActionRowShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.05f))
            .tvClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Legacy helper kept for compatibility; styled cleanly in Netflix monochrome palette.
 */
@Composable
fun ActionDockCard(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale = if (LocalLightweightUi.current) {
        if (focused) 1.05f else 1f
    } else {
        animateFloatAsState(if (focused) 1.05f else 1f, tween(110), label = "actionCardScale").value
    }
    val content = if (focused) Color.Black else Color.White
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .width(156.dp)
            .height(96.dp)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(ActionRowShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
            .border(1.dp, if (focused) Color.Transparent else Color.White.copy(alpha = 0.14f), ActionRowShape)
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(8.dp))
        }
        Text(
            text = text,
            color = content,
            fontSize = 14.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val MenuPanelShape = RoundedCornerShape(10.dp)
private val ActionRowShape = RoundedCornerShape(6.dp)
