package com.wide.takeover.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object TakeoverColors {
    val Bg = Color(0xFF0D1016)
    val Panel = Color(0xFF141922)
    val Card = Color(0xFF1B212C)
    val CardElevated = Color(0xFF212936)
    val Line = Color(0xFF283142)
    val LineStrong = Color(0xFF374459)
    val Text = Color(0xFFEDF2F8)
    val TextSecondary = Color(0xFFA3B0C2)
    val TextMuted = Color(0xFF6E7C91)
    val Accent = Color(0xFF5CC8FF)
    val AccentSoft = Color(0x245CC8FF)
    val Ok = Color(0xFF4ADE80)
    val OkSoft = Color(0x244ADE80)
    val Warn = Color(0xFFFBBF24)
    val WarnSoft = Color(0x21FBBF24)
}

@Composable
fun TakeoverTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TakeoverColors.Accent,
            onPrimary = Color(0xFF06121C),
            background = TakeoverColors.Bg,
            onBackground = TakeoverColors.Text,
            surface = TakeoverColors.Panel,
            onSurface = TakeoverColors.Text,
            surfaceVariant = TakeoverColors.Card,
            onSurfaceVariant = TakeoverColors.TextSecondary,
            outline = TakeoverColors.Line,
        ),
        content = content,
    )
}
