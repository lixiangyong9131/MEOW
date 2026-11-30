package com.shieldstream.tv.ui.theme

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

enum class DeviceFormFactor {
    TV,
    TABLET,
    PHONE,
}

@Immutable
data class AdaptiveLayoutSpec(
    val formFactor: DeviceFormFactor,
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val isPortrait: Boolean,
) {
    val isTv: Boolean get() = formFactor == DeviceFormFactor.TV
    val isTablet: Boolean get() = formFactor == DeviceFormFactor.TABLET
    val isPhone: Boolean get() = formFactor == DeviceFormFactor.PHONE

    /** Portrait phone: uses single-column screens and bottom navigation bar. */
    val useBottomNav: Boolean get() = isPhone && isPortrait

    /** Non-TV touch devices benefit from explicit close/back buttons and touch gestures. */
    val showTouchControls: Boolean get() = !isTv

    /** Compact vertical viewport (e.g. phone in landscape). */
    val isCompactHeight: Boolean get() = screenHeightDp < 480

    /** Horizontal edge inset for standard browse/list screens. */
    val screenEdge: Dp
        get() = when {
            isTv -> 48.dp
            isTablet -> 28.dp
            else -> 16.dp
        }

    /** Start inset for Home rows (accounts for collapsed NavRail when present). */
    val homeStartPadding: Dp
        get() = when {
            useBottomNav -> 16.dp
            isTv -> 84.dp
            else -> 76.dp
        }

    /** Default poster card width across catalog rows. */
    val posterWidth: Dp
        get() = when {
            isTv -> 124.dp
            isTablet -> 128.dp
            else -> 106.dp
        }

    /** Max width for action dialogs so small screens never clip. */
    val actionDialogMaxWidth: Dp
        get() = when {
            isPhone && isPortrait -> (screenWidthDp - 32).coerceAtLeast(280).dp
            isPhone -> 400.dp
            else -> 460.dp
        }

    /** Max width for form/editor dialogs. */
    val editorDialogMaxWidth: Dp
        get() = when {
            isPhone -> (screenWidthDp - 32).coerceIn(280, 520).dp
            isTablet -> 640.dp
            else -> 740.dp
        }
}

val LocalAdaptiveLayout = staticCompositionLocalOf {
    AdaptiveLayoutSpec(
        formFactor = DeviceFormFactor.TV,
        screenWidthDp = 960,
        screenHeightDp = 540,
        isPortrait = false,
    )
}

@Composable
fun rememberAdaptiveLayoutSpec(): AdaptiveLayoutSpec {
    val config = LocalConfiguration.current
    val uiMode = config.uiMode and Configuration.UI_MODE_TYPE_MASK
    val widthDp = config.screenWidthDp
    val heightDp = config.screenHeightDp
    val smallestDp = config.smallestScreenWidthDp.takeIf { it > 0 } ?: min(widthDp, heightDp)
    val isPortrait = heightDp > widthDp
    return remember(uiMode, widthDp, heightDp, smallestDp, isPortrait) {
        val formFactor = when {
            uiMode == Configuration.UI_MODE_TYPE_TELEVISION -> DeviceFormFactor.TV
            smallestDp >= 600 -> DeviceFormFactor.TABLET
            else -> DeviceFormFactor.PHONE
        }
        AdaptiveLayoutSpec(
            formFactor = formFactor,
            screenWidthDp = widthDp,
            screenHeightDp = heightDp,
            isPortrait = isPortrait,
        )
    }
}
