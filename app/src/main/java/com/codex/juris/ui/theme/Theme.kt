package com.codex.juris.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Tokens do design system "Dark Sóbrio Erudito". */
object Cj {
    val Surface = Color(0xFF121316)
    val SurfaceContainer = Color(0xFF1B1B1F)
    val SurfaceHigh = Color(0xFF22242A)
    val Outline = Color(0xFF2D3039)
    val Primary = Color(0xFF4F6B8F)
    val PrimaryContainer = Color(0xFF243247)
    val Secondary = Color(0xFFC29B62)
    val OnSurface = Color(0xFFE6E8EC)
    val OnSurfaceVariant = Color(0xFF9DA3AF)
    val Success = Color(0xFF4ADE80)
    val Danger = Color(0xFFFF6B6B)

    val Serif = FontFamily.Serif
    val Sans = FontFamily.SansSerif
    val Mono = FontFamily.Monospace
}

private val Colors = darkColorScheme(
    primary = Cj.Primary,
    onPrimary = Color.White,
    primaryContainer = Cj.PrimaryContainer,
    onPrimaryContainer = Cj.OnSurface,
    secondary = Cj.Secondary,
    onSecondary = Color(0xFF1A1508),
    background = Cj.Surface,
    onBackground = Cj.OnSurface,
    surface = Cj.Surface,
    onSurface = Cj.OnSurface,
    surfaceVariant = Cj.SurfaceContainer,
    onSurfaceVariant = Cj.OnSurfaceVariant,
    outline = Cj.Outline,
    error = Cj.Danger,
    onError = Color.Black
)

private val CodexTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = Cj.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = Cj.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = Cj.Sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = Cj.Sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = Cj.Sans,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = Cj.Sans,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = Cj.Sans,
        fontSize = 11.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = Cj.Sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = Cj.Sans,
        fontSize = 10.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun CodexTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Colors,
        typography = CodexTypography,
        content = content
    )
}
