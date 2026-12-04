package com.shieldstream.desktop.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import java.awt.Cursor

object DesktopColors {
    val Background = Color(0xFF0E0E10)
    val BackgroundRaised = Color(0xFF141418)
    val Surface = Color(0xFF18181D)
    val SurfaceElevated = Color(0xFF202026)
    val SurfaceHover = Color(0xFF2B2B33)
    val Border = Color(0xFF2E2E38)
    val BorderStrong = Color(0xFF474756)
    val Field = Color(0xFF111115)
    val Placeholder = Color(0xFF232329)

    val Accent = Color(0xFFE50914)
    val AccentHover = Color(0xFFF41B26)
    val AccentDark = Color(0xFF8C0610)
    val OnAccent = Color.White

    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextMuted = Color(0xFF71717A)

    val Success = Color(0xFF46D369)
    val Warning = Color(0xFFF5B83D)
    val Error = Color(0xFFFF5A5F)
    val PillScrim = Color.Black.copy(alpha = 0.68f)
}

object DesktopShapes {
    val Badge = RoundedCornerShape(4.dp)
    val Chip = RoundedCornerShape(8.dp)
    val Control = RoundedCornerShape(10.dp)
    val Card = RoundedCornerShape(12.dp)
    val Panel = RoundedCornerShape(16.dp)
    val Pill = RoundedCornerShape(50)
}

enum class DesktopLanguage(val label: String) {
    ZH("简体中文"),
    EN("English"),
}

object DesktopLocale {
    var current by mutableStateOf(DesktopLanguage.ZH)
}

fun tr(zh: String, en: String): String =
    if (DesktopLocale.current == DesktopLanguage.EN) en else zh

fun Modifier.handCursor(): Modifier =
    pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)))

private val DarkScheme = darkColorScheme(
    primary = DesktopColors.Accent,
    onPrimary = DesktopColors.OnAccent,
    background = DesktopColors.Background,
    onBackground = DesktopColors.TextPrimary,
    surface = DesktopColors.Surface,
    onSurface = DesktopColors.TextPrimary,
    surfaceVariant = DesktopColors.SurfaceElevated,
    onSurfaceVariant = DesktopColors.TextSecondary,
    outline = DesktopColors.Border,
    error = DesktopColors.Error,
)

@Composable
fun DesktopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        content = content,
    )
}
