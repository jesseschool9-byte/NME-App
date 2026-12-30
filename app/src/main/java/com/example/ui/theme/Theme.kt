package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val NmeLightColorScheme = lightColorScheme(
    primary = ForestGreen,
    onPrimary = Color.White,
    primaryContainer = ForestGreenContainer,
    onPrimaryContainer = OnForestGreenContainer,
    secondary = RusticBrown,
    onSecondary = Color.White,
    secondaryContainer = RusticBrownContainer,
    onSecondaryContainer = OnRusticBrownContainer,
    tertiary = ForestGreenLight,
    onTertiary = Color.White,
    background = VintageCream,
    onBackground = CharcoalInk,
    surface = ParchmentSurface,
    onSurface = CharcoalInk,
    surfaceVariant = ParchmentVariant,
    onSurfaceVariant = CharcoalMuted,
    outline = WarmBorder,
    outlineVariant = ParchmentVariant,
    error = DangerCrimson,
    onError = Color.White,
    errorContainer = DangerCrimsonContainer,
    onErrorContainer = Color(0xFF410002)
)

private val NmeDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = ForestGreen,
    onPrimaryContainer = VintageCream,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = RusticBrown,
    onSecondaryContainer = VintageCream,
    background = DarkCanvas,
    onBackground = VintageCream,
    surface = DarkSurface,
    onSurface = VintageCream,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFC9C3B4),
    outline = DarkBorder,
    outlineVariant = DarkSurfaceVariant,
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

val NmeShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun NmeShopTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) NmeDarkColorScheme else NmeLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = NmeShapes,
        content = content
    )
}
