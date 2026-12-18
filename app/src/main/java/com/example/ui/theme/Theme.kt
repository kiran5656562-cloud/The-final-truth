package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkPalette = darkColorScheme(
    primary = BrassPrimary,
    onPrimary = BrassOnPrimary,
    primaryContainer = BrassContainer,
    onPrimaryContainer = BrassOnContainer,
    secondary = SlateCyan,
    onSecondary = Color(0xFF071D21),
    secondaryContainer = SlateCyanContainer,
    onSecondaryContainer = SlateCyanOnContainer,
    tertiary = EmeraldOk,
    onTertiary = Color(0xFF062115),
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = EmeraldOnContainer,
    error = CrimsonStop,
    onError = Color(0xFF2B0707),
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonOnContainer,
    background = ObsidianBg,
    onBackground = TextHigh,
    surface = ObsidianSurface,
    onSurface = TextHigh,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextMid,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianCardHigh,
    surfaceContainerHighest = Color(0xFF2D3647),
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF222A37)
)

private val LightPalette = lightColorScheme(
    primary = BrassDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF6E3B6),
    onPrimaryContainer = Color(0xFF2C1E00),
    secondary = Color(0xFF1F6E78),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCEEBEF),
    onSecondaryContainer = Color(0xFF082E33),
    tertiary = Color(0xFF1A7F4F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC9F2DC),
    onTertiaryContainer = Color(0xFF072B1A),
    error = Color(0xFFC62828),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = IvoryBg,
    onBackground = LightTextHigh,
    surface = IvorySurface,
    onSurface = LightTextHigh,
    surfaceVariant = IvoryCard,
    onSurfaceVariant = LightTextMid,
    surfaceContainerLowest = IvorySurface,
    surfaceContainerLow = IvoryBg,
    surfaceContainer = IvoryCard,
    surfaceContainerHigh = Color(0xFFE4DFD4),
    surfaceContainerHighest = Color(0xFFDAD4C7),
    outline = IvoryBorder,
    outlineVariant = Color(0xFFE2DDD2)
)

val BoardPilotShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun BoardPilotTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) DarkPalette else LightPalette
    MaterialTheme(
        colorScheme = scheme,
        typography = BoardPilotTypography,
        shapes = BoardPilotShapes,
        content = content
    )
}
