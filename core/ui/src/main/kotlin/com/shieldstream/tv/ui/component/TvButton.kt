package com.shieldstream.tv.ui.component

import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class TvButtonEmphasis {
    Primary,
    Secondary,
}

@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    emphasis: TvButtonEmphasis = TvButtonEmphasis.Secondary,
) {
    var focused by remember { mutableStateOf(false) }
    val adaptive = LocalAdaptiveLayout.current
    val lightweight = LocalLightweightUi.current
    val duration = if (lightweight) 0 else 150
    val solidDefault = emphasis == TvButtonEmphasis.Primary && !adaptive.isTv
    val targetBg = when {
        focused || solidDefault -> Color.White.copy(alpha = 0.20f)
        emphasis == TvButtonEmphasis.Primary -> Color.White.copy(alpha = 0.10f)
        else -> Color.White.copy(alpha = 0.06f)
    }
    val targetFg = if (focused || solidDefault || emphasis == TvButtonEmphasis.Primary) Color.White else Color.White.copy(alpha = 0.82f)
    val targetBorder = when {
        focused || solidDefault -> Color.White.copy(alpha = 0.34f)
        emphasis == TvButtonEmphasis.Primary && adaptive.isTv -> Color.White.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val background by animateColorAsState(targetBg, tween(duration), label = "buttonBackground")
    val content by animateColorAsState(targetFg, tween(duration), label = "buttonContent")
    val borderColor by animateColorAsState(targetBorder, tween(duration), label = "buttonBorder")
    val shape = RoundedCornerShape(8.dp)

    Row(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(enabled = enabled, onClick = onClick)
            .background(background, shape)
            .border(1.dp, borderColor, shape)
            .padding(
                start = if (adaptive.isPhone) 11.dp else 22.dp,
                end = if (adaptive.isPhone) 15.dp else 22.dp,
                top = if (adaptive.isPhone) 9.dp else 10.dp,
                bottom = if (adaptive.isPhone) 9.dp else 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = content,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(if (adaptive.isPhone) 6.dp else 10.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(if (adaptive.isPhone) 20.dp else 22.dp))
            Spacer(Modifier.width(if (adaptive.isPhone) 6.dp else 10.dp))
        }
        Text(
            text = text,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium.copy(
                // SemiBold maps cleanly to native CJK weights (no faux-bold) and unscaled 1.0x keeps glyphs razor sharp.
                fontWeight = if (emphasis == TvButtonEmphasis.Primary || focused) FontWeight.SemiBold else FontWeight.Medium,
            ),
        )
    }
}

/**
 * Translucent circular back button shown only on touch-capable non-TV screens so tablet/phone
 * users always have a clear one-tap back target without stealing D-pad focus.
 */
@Composable
fun TouchBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!LocalAdaptiveLayout.current.showTouchControls) return
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.46f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .focusProperties { canFocus = false }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        Icon(
            imageVector = LineIcons.ArrowBack,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}
