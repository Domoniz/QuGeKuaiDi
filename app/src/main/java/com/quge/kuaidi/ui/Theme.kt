package com.quge.kuaidi.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 设计规范 v3 色板
val Primary = Color(0xFF4C9FE3)
val PrimaryContainer = Color(0xFFD6E9F8)
val OnPrimaryContainer = Color(0xFF2F6EA8)
val AppBackground = Color(0xFFEFF5FB)
val CardSurface = Color(0xFFFFFFFF)
val TextPrimary = Color(0xFF1F3A54)
val TextSecondary = Color(0xFF7A93A9)
val Outline = Color(0xFFE3ECF5)

private val LightColors = lightColorScheme(
    primary = Primary,
    onPrimary = Color.White,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    background = AppBackground,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    surfaceVariant = CardSurface,
    onSurfaceVariant = TextSecondary,
    outline = Outline,
)

/** 不启用动态取色，保持品牌浅蓝在所有机型上一致。 */
@Composable
fun QuGeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColors, content = content)
}
