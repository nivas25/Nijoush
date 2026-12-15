package com.nijoush.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * Strictly 100% Pure White Light Theme ONLY.
 * Always enforces the light color scheme per SPEC.md §1.4 & §4.1.
 */
private val NijoushLightColorScheme = lightColorScheme(
    primary = NijoushColors.DeepMineralPetrol,
    onPrimary = NijoushColors.PureWhite,
    primaryContainer = NijoushColors.OpalescentAquaSoft,
    onPrimaryContainer = NijoushColors.DeepMineralPetrol,
    secondary = NijoushColors.OpalescentAqua,
    onSecondary = NijoushColors.PureWhite,
    tertiary = NijoushColors.TitaniumBronze,
    onTertiary = NijoushColors.PureWhite,
    background = NijoushColors.CanvasPorcelain,
    onBackground = NijoushColors.InkPrimary,
    surface = NijoushColors.PureWhite,
    onSurface = NijoushColors.InkPrimary,
    surfaceVariant = NijoushColors.CanvasPorcelain,
    onSurfaceVariant = NijoushColors.InkSecondary,
    outline = NijoushColors.MineralBorder,
    error = NijoushColors.RoseCrimson,
    onError = NijoushColors.PureWhite
)

@Composable
fun NijoushTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NijoushLightColorScheme,
        typography = NijoushTypography,
        content = content
    )
}
