package com.nijoush.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val NijoushLightScheme = lightColorScheme(
    primary = NijoushColors.ObsidianBlack,
    onPrimary = NijoushColors.PureWhite,
    secondary = NijoushColors.SlateSecondary,
    onSecondary = NijoushColors.PureWhite,
    background = NijoushColors.PureWhite,
    onBackground = NijoushColors.ObsidianBlack,
    surface = NijoushColors.PureWhite,
    onSurface = NijoushColors.ObsidianBlack,
    surfaceVariant = NijoushColors.NeutralSurface,
    onSurfaceVariant = NijoushColors.SlateSecondary,
    outline = NijoushColors.HairlineBorder,
    error = NijoushColors.ClinicalCrimson,
    onError = NijoushColors.PureWhite,
)

@Composable
fun NijoushTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NijoushLightScheme,
        typography = NijoushTypography,
        content = content,
    )
}
