package com.moemoesecretary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Bảng màu "xanh băng đơn sắc". Gradient chính #6082B6 -> #A7C7E7 -> #D6E6F2 dùng cho nút chính, trạng thái kích hoạt và điểm nhấn.
 * Sáng: nền #F8FAFC, thẻ = màu chính phủ 12% độ đục, chữ #1E293B. Tối: nền #0F172A, thẻ #1E293B, chữ #F1F5F9, gradient trầm hơn cho đỡ chói.
 */
internal data class MoeColors(
    val gradient: List<Color>,
    val onGradient: Color,
    val card: Color,
    val disabled: Color,
    val dark: Boolean,
)

private val Ice600 = Color(0xFF6082B6)
private val Ice300 = Color(0xFFA7C7E7)
private val Ice100 = Color(0xFFD6E6F2)

private val LightMoe = MoeColors(
    gradient = listOf(Ice600, Ice300, Ice100),
    onGradient = Color(0xFF0F172A),
    card = Ice600.copy(alpha = 0.12f),
    disabled = Color(0xFFCBD5E1),
    dark = false,
)

private val DarkMoe = MoeColors(
    gradient = listOf(Color(0xFF2F4A73), Color(0xFF46648F), Color(0xFF5F7FAA)), // cùng sắc độ, giảm độ rực
    onGradient = Color(0xFFF1F5F9),
    card = Color(0xFF1E293B),
    disabled = Color(0xFF334155),
    dark = true,
)

internal val LocalMoeColors = staticCompositionLocalOf { LightMoe }

private val LightScheme = lightColorScheme(
    primary = Ice600, onPrimary = Color.White,
    primaryContainer = Ice100, onPrimaryContainer = Color(0xFF1E293B),
    secondary = Ice300, onSecondary = Color(0xFF1E293B),
    secondaryContainer = Ice100, onSecondaryContainer = Color(0xFF1E293B),
    background = Color(0xFFF8FAFC), onBackground = Color(0xFF1E293B),
    surface = Color(0xFFF8FAFC), onSurface = Color(0xFF1E293B),
    surfaceVariant = Color(0xFFE3ECF5), onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF3F7FB), surfaceContainer = Color(0xFFEEF3F9),
    surfaceContainerHigh = Color(0xFFE7EEF6), surfaceContainerHighest = Color(0xFFE1EAF3),
    outline = Color(0xFF94A3B8), outlineVariant = Color(0xFFCBD5E1),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF7F9FC4), onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF2F4A73), onPrimaryContainer = Color(0xFFF1F5F9),
    secondary = Color(0xFF5F7FAA), onSecondary = Color(0xFFF1F5F9),
    secondaryContainer = Color(0xFF334155), onSecondaryContainer = Color(0xFFF1F5F9),
    background = Color(0xFF0F172A), onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0F172A), onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B), onSurfaceVariant = Color(0xFFCBD5E1),
    surfaceContainerLowest = Color(0xFF0B1220), surfaceContainerLow = Color(0xFF162033), surfaceContainer = Color(0xFF1E293B),
    surfaceContainerHigh = Color(0xFF243247), surfaceContainerHighest = Color(0xFF2B3A52),
    outline = Color(0xFF64748B), outlineVariant = Color(0xFF334155),
)

/** [themeMode]: system | light | dark (khoá `theme_mode`). null = chưa đọc xong cài đặt: tạm theo hệ thống để khỏi chớp màu. */
@Composable
fun MoeTheme(themeMode: String?, content: @Composable () -> Unit) {
    val dark = UiLogic.isDark(themeMode, isSystemInDarkTheme())
    CompositionLocalProvider(LocalMoeColors provides (if (dark) DarkMoe else LightMoe)) {
        MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
        }
    }
}

/** Nút chính: nền gradient xanh băng. Cùng tham số với `Button` của Material để thay thế trực tiếp. */
@Composable
internal fun MoeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val moe = LocalMoeColors.current
    val shape = RoundedCornerShape(20.dp)
    val fill = if (enabled) Modifier.background(Brush.horizontalGradient(moe.gradient), shape) else Modifier.background(moe.disabled, shape)
    val textColor = if (enabled) moe.onGradient else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    Box(
        modifier.clip(shape).then(fill).clickable(enabled = enabled, onClick = onClick)
            .defaultMinSize(minHeight = 40.dp).padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content)
            }
        }
    }
}
