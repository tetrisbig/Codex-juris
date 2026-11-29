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

/** Tokens M3 Expressive — alinhados aos mockups anexados. */
object Cj {
    val Surface = Color(0xFF11131C)
    val SurfaceContainerLowest = Color(0xFF0C0E16)
    val SurfaceContainerLow = Color(0xFF191B24)
    val SurfaceContainer = Color(0xFF1D1F28)
    val SurfaceContainerHigh = Color(0xFF282933)
    val SurfaceHigh = SurfaceContainerHigh
    val SurfaceContainerHighest = Color(0xFF32343E)

    val Outline = Color(0xFF8F909C)
    val OutlineVariant = Color(0xFF444651)

    val Primary = Color(0xFFB6C4FF)
    val PrimaryContainer = Color(0xFF8DA4F7)
    val OnPrimary = Color(0xFF092976)
    val OnPrimaryContainer = Color(0xFF1C3783)

    val Secondary = Color(0xFFBAC6E7)
    val SecondaryContainer = Color(0xFF3B4762)
    val OnSecondaryContainer = Color(0xFFA9B5D5)

    val Tertiary = Color(0xFF45DFA4)
    val TertiaryContainer = Color(0xFF01BF87)

    val OnSurface = Color(0xFFE1E1EE)
    val OnSurfaceVariant = Color(0xFFC5C5D3)
    val Success = Color(0xFF45DFA4)
    val Danger = Color(0xFFFFB4AB)

    val Serif = FontFamily.Serif
    val Sans = FontFamily.SansSerif
    val Mono = FontFamily.Monospace
}

private val Colors = darkColorScheme(
    primary = Cj.Primary,
    onPrimary = Cj.OnPrimary,
    primaryContainer = Cj.PrimaryContainer,
    onPrimaryContainer = Cj.OnPrimaryContainer,
    secondary = Cj.Secondary,
    onSecondary = Color(0xFF24304A),
    secondaryContainer = Cj.SecondaryContainer,
    onSecondaryContainer = Cj.OnSecondaryContainer,
    tertiary = Cj.Tertiary,
    onTertiary = Color(0xFF003825),
    background = Cj.Surface,
    onBackground = Cj.OnSurface,
    surface = Cj.Surface,
    onSurface = Cj.OnSurface,
    surfaceVariant = Cj.SurfaceContainerHighest,
    onSurfaceVariant = Cj.OnSurfaceVariant,
    outline = Cj.Outline,
    outlineVariant = Cj.OutlineVariant,
    error = Cj.Danger,
    onError = Color(0xFF690005),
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
