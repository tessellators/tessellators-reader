package com.tessellators.reader.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** One accent: muted warm amber. Everything else is neutral. */
private val AmberLight = Color(0xFF8A5A1C)
private val AmberDark = Color(0xFFE2B26A)

private val LightColors = lightColorScheme(
    primary = AmberLight,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF3E3CB),
    onPrimaryContainer = Color(0xFF2E1D05),
    secondary = Color(0xFF5E5A54),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2DACD),
    onSecondaryContainer = Color(0xFF1C1B19),
    background = Color(0xFFF8F5F0),
    onBackground = Color(0xFF1C1B19),
    surface = Color(0xFFF8F5F0),
    onSurface = Color(0xFF1C1B19),
    surfaceVariant = Color(0xFFECE7DF),
    onSurfaceVariant = Color(0xFF4D4943),
    surfaceContainer = Color(0xFFF0ECE5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F0EA),
    surfaceContainerHigh = Color(0xFFEAE5DD),
    surfaceContainerHighest = Color(0xFFE4DED4),
    inverseSurface = Color(0xFF32302C),
    inverseOnSurface = Color(0xFFF4F0EA),
    inversePrimary = AmberDark,
    outline = Color(0xFF7E7970),
    outlineVariant = Color(0xFFCFC9BF),
    error = Color(0xFF9C3B2E),
)

private val DarkColors = darkColorScheme(
    primary = AmberDark,
    onPrimary = Color(0xFF3A2606),
    primaryContainer = Color(0xFF55391A),
    onPrimaryContainer = Color(0xFFF3E3CB),
    secondary = Color(0xFFCFC9BF),
    onSecondary = Color(0xFF32302C),
    secondaryContainer = Color(0xFF45413A),
    onSecondaryContainer = Color(0xFFE6E1D9),
    background = Color(0xFF121212),
    onBackground = Color(0xFFE6E1D9),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFE6E1D9),
    surfaceVariant = Color(0xFF2A2826),
    onSurfaceVariant = Color(0xFFCFC9BF),
    surfaceContainer = Color(0xFF1C1B1A),
    surfaceContainerLowest = Color(0xFF0D0D0D),
    surfaceContainerLow = Color(0xFF181716),
    surfaceContainerHigh = Color(0xFF242321),
    surfaceContainerHighest = Color(0xFF2F2D2A),
    inverseSurface = Color(0xFFE6E1D9),
    inverseOnSurface = Color(0xFF32302C),
    inversePrimary = AmberLight,
    outline = Color(0xFF98928A),
    outlineVariant = Color(0xFF45423E),
    error = Color(0xFFE5A195),
)

/** System font, nothing below 14 sp. */
private val AppTypography: Typography = Typography().run {
    fun TextStyle.atLeast14() = if (fontSize.value < 14f) copy(fontSize = 14.sp, lineHeight = 20.sp) else this
    copy(
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
        bodySmall = bodySmall.atLeast14(),
        labelSmall = labelSmall.atLeast14(),
        labelMedium = labelMedium.atLeast14(),
        labelLarge = labelLarge.atLeast14(),
        titleSmall = titleSmall.atLeast14(),
    )
}

@Composable
fun ReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
