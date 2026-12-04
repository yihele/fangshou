package com.zidongqiao.shell.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 全局配色。整个壳只用这一处色板，方便以后换肤。
 */
object Palette {
    val Bg = Color(0xFF090B0F)
    val BgTop = Color(0xFF111924)
    val Surface = Color(0xFF141A22)
    val SurfaceHi = Color(0xFF1C242F)
    val Border = Color(0xFF232C38)
    val BorderSoft = Color(0xFF1A222C)

    val Primary = Color(0xFF3DDC97)
    val PrimaryDim = Color(0xFF1F6B4C)
    val Accent = Color(0xFF7C8CF8)
    val Warn = Color(0xFFF5A524)
    val Danger = Color(0xFFF2555A)

    val Text = Color(0xFFE9ECF1)
    val TextDim = Color(0xFF8B96A6)
    val TextFaint = Color(0xFF5A6675)
}

private val Scheme = darkColorScheme(
    primary = Palette.Primary,
    onPrimary = Color(0xFF04140D),
    secondary = Palette.Accent,
    background = Palette.Bg,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.SurfaceHi,
    onSurfaceVariant = Palette.TextDim,
    outline = Palette.Border,
    error = Palette.Danger
)

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun ZidongQiaoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Scheme,
        typography = AppTypography,
        content = content
    )
}