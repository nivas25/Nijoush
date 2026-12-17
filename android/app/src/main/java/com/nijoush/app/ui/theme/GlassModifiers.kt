package com.nijoush.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * Apple-style liquid frosted glass using Haze 2 GPU blur,
 * bright specular top-left rim, and subtle soft elevation (no heavy muddy shadows).
 */
fun Modifier.liquidGlassSurface(
    hazeState: HazeState,
    shape: Shape = RoundedCornerShape(20.dp),
    tintColor: Color = NijoushColors.GlassWhiteFill,
    blurRadius: Dp = 26.dp,
    elevation: Dp = 4.dp,
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = NijoushColors.GlassShadow,
        spotColor = NijoushColors.GlassShadow,
    )
    .clip(shape)
    .hazeEffect(
        state = hazeState,
        style = HazeStyle(
            backgroundColor = tintColor,
            tint = HazeTint(tintColor),
            blurRadius = blurRadius,
        ),
    )
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0x58FFFFFF),
                Color(0x1EFFFFFF),
                Color(0x32FFFFFF),
            ),
        ),
    )
    .border(
        width = 1.15.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                NijoushColors.GlassSpecularTopLeft,
                Color(0x88FFFFFF),
                NijoushColors.GlassRefractBottomRight,
            ),
        ),
        shape = shape,
    )

/**
 * Identical visual look to [liquidGlassSurface] (same frosted tint, specular rim, and elevation)
 * WITHOUT a live GPU Haze blur pass — avoids frame drops inside scrolling LazyColumn cards.
 */
fun Modifier.staticGlassSurface(
    shape: Shape = RoundedCornerShape(20.dp),
    tintColor: Color = NijoushColors.GlassWhiteFill,
    elevation: Dp = 2.dp,
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = NijoushColors.GlassShadow,
        spotColor = NijoushColors.GlassShadow,
    )
    .clip(shape)
    .background(tintColor)
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0x58FFFFFF),
                Color(0x1EFFFFFF),
                Color(0x32FFFFFF),
            ),
        ),
    )
    .border(
        width = 1.15.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                NijoushColors.GlassSpecularTopLeft,
                Color(0x88FFFFFF),
                NijoushColors.GlassRefractBottomRight,
            ),
        ),
        shape = shape,
    )

/**
 * Soft ambient swan-palette light washes on porcelain white (no diagonal/vertical lines)
 * so Haze 2 frosted glass cards catch genuine soft aqua, pearl, and peach refraction.
 */
@Composable
fun GlassRefractionBackground(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(NijoushColors.PorcelainCanvas),
    ) {
        val w = size.width
        val h = size.height

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x2822B8B0), Color.Transparent),
                center = Offset(w * 0.16f, h * 0.24f),
                radius = w * 0.62f,
            ),
            radius = w * 0.62f,
            center = Offset(w * 0.16f, h * 0.24f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x228E9FE0), Color.Transparent),
                center = Offset(w * 0.86f, h * 0.44f),
                radius = w * 0.58f,
            ),
            radius = w * 0.58f,
            center = Offset(w * 0.86f, h * 0.44f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x1EE09B7A), Color.Transparent),
                center = Offset(w * 0.38f, h * 0.78f),
                radius = w * 0.58f,
            ),
            radius = w * 0.58f,
            center = Offset(w * 0.38f, h * 0.78f),
        )
    }
}
