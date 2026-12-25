package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NovaLightColorScheme = lightColorScheme(
    primary = NovaVioletPrimary,
    onPrimary = NovaVioletOnPrimary,
    primaryContainer = NovaVioletContainer,
    onPrimaryContainer = NovaVioletOnContainer,
    secondary = NovaRoseSecondary,
    onSecondary = NovaRoseOnSecondary,
    secondaryContainer = NovaRoseContainer,
    onSecondaryContainer = NovaRoseOnContainer,
    tertiary = NovaSkyTertiary,
    onTertiary = NovaSkyOnTertiary,
    tertiaryContainer = NovaSkyContainer,
    onTertiaryContainer = NovaSkyOnContainer,
    background = LavenderCanvas,
    onBackground = PlumInk,
    surface = LavenderSurface,
    onSurface = PlumInk,
    surfaceVariant = LavenderSurfaceContainer,
    onSurfaceVariant = MauveMuted,
    surfaceContainerLowest = LavenderSurface,
    surfaceContainerLow = LavenderSurfaceLow,
    surfaceContainer = LavenderSurfaceContainer,
    surfaceContainerHigh = LavenderSurfaceHigh,
    surfaceContainerHighest = LavenderSurfaceHighest,
    outline = LavenderOutline,
    outlineVariant = LavenderOutlineVariant,
    error = NovaError,
    onError = NovaVioletOnPrimary,
    errorContainer = NovaErrorContainer,
    onErrorContainer = NovaOnErrorContainer,
)

val NovaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NovaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NovaLightColorScheme,
        typography = NovaTypography,
        shapes = NovaShapes,
        content = content,
    )
}
