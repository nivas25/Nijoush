package com.nijoush.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

/**
 * Pure White Liquid-Glass modifier backed by Haze 2.2.0 (`HazeBlurStyle { ... }` + `hazeGlass`),
 * crisp 1dp specular white top rim highlight, subtle mineral border, and soft diffused elevation.
 */
@Composable
fun Modifier.nijoushLiquidGlass(
    hazeState: HazeState?,
    shape: Shape = RoundedCornerShape(22.dp),
    tintColor: Color = NijoushColors.GlassSurface,
    borderColor: Color = NijoushColors.MineralBorder,
    blurRadius: Dp = 20.dp,
    useRefractionGlass: Boolean = false
): Modifier {
    val blurStyle = remember(blurRadius, tintColor) {
        HazeBlurStyle {
            blurRadius(blurRadius)
            noiseFactor(0.02f)
            colorEffects(listOf(HazeColorEffect.tint(tintColor)))
        }
    }

    val base = this
        .shadow(
            elevation = 10.dp,
            shape = shape,
            ambientColor = NijoushColors.DeepMineralPetrol.copy(alpha = 0.08f),
            spotColor = NijoushColors.DeepMineralPetrol.copy(alpha = 0.06f)
        )
        .clip(shape)

    val withHaze = if (hazeState != null) {
        if (useRefractionGlass) {
            base.hazeGlass(
                input = HazeInput.Sources(hazeState),
                style = GlassStyle.regular
            )
        } else {
            base.hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = blurStyle
            )
        }
    } else {
        base.background(tintColor)
    }

    return withHaze
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    NijoushColors.PureWhite.copy(alpha = 0.80f),
                    tintColor
                )
            )
        )
        .border(width = 1.dp, color = borderColor, shape = shape)
        .drawWithContent {
            drawContent()
            // 1dp crisp specular top highlight for Apple VisionOS / Swiss MedTech glass depth
            drawLine(
                color = NijoushColors.SpecularHighlight,
                start = Offset(x = 18f, y = 1.5f),
                end = Offset(x = size.width - 18f, y = 1.5f),
                strokeWidth = 2f
            )
        }
}
