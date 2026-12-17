package com.nijoush.app.ui.screens.module1

import android.os.Build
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
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

/**
 * Calm, luxury clinical palette shared across Patient Hub, New Patient, Patient Profile, and Initial Meds.
 * Primary accent: Warm beige/gold (#B28B6A) — used sparingly for key actions.
 * Secondary glass tint: Soft blue (#AAB9DD).
 * Positive/success indicators only: Sage/mint (#9ACAC6).
 */
internal object PatientHubPalette {
    val White = Color(0xFFFFFFFF)
    val WarmWhite = Color(0xFFFAF9F7)
    val NearBlack = Color(0xFF141414)
    val InkBody = Color(0xFF242426)
    val InkSecondary = Color(0xFF5F636B)
    val InkMuted = Color(0xFF8B9098)

    // Primary accent — warm beige/gold
    val WarmGold = Color(0xFFB28B6A)
    val WarmGoldDeep = Color(0xFF9C7656)
    val WarmGoldSoft = Color(0x1EB28B6A)
    val WarmGoldWash = Color(0x14B28B6A)

    // Secondary glass tint — soft blue
    val SoftBlue = Color(0xFFAAB9DD)
    val SoftBlueTint = Color(0x28AAB9DD)
    val SoftBlueGlass = Color(0x1FAAB9DD)

    // Positive / reconciled indicators only — sage/mint
    val SageMint = Color(0xFF9ACAC6)
    val SageDeep = Color(0xFF4F827D)
    val SageSoft = Color(0x2E9ACAC6)

    // Ultra-subtle specular glass highlights (zero thick borders)
    val SpecularTop = Color(0xECFFFFFF)
    val SpecularBottom = Color(0x48AAB9DD)
    val SoftAmbientShadow = Color(0x0D141414)
    val GlassWhiteFill = Color(0x9EFFFFFF)
    val GlassBlueFill = Color(0x96EEF4FC)
}

/**
 * Shared resolution-independent Patient Hub ambient gradient used consistently across all screens.
 * Draws directly on Canvas so it scales cleanly on any aspect ratio with zero bitmap memory cost.
 */
@Composable
internal fun NijoushAmbientBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.verticalGradient(
                0.0f to PatientHubPalette.WarmWhite,
                0.38f to PatientHubPalette.White,
                0.76f to Color(0xFFF3F6FC),
                1.0f to Color(0xFFECF4F3),
            ),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.WarmGold.copy(alpha = 0.09f), Color.Transparent),
                center = Offset(w * 0.88f, h * 0.16f),
                radius = w * 0.75f,
            ),
            radius = w * 0.75f,
            center = Offset(w * 0.88f, h * 0.16f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PatientHubPalette.SoftBlue.copy(alpha = 0.26f),
                    PatientHubPalette.SoftBlue.copy(alpha = 0.07f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.14f, h * 0.48f),
                radius = w * 0.78f,
            ),
            radius = w * 0.78f,
            center = Offset(w * 0.14f, h * 0.48f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PatientHubPalette.SageMint.copy(alpha = 0.24f),
                    PatientHubPalette.SageMint.copy(alpha = 0.06f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.86f, h * 0.84f),
                radius = w * 0.82f,
            ),
            radius = w * 0.82f,
            center = Offset(w * 0.86f, h * 0.84f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SoftBlue.copy(alpha = 0.18f), Color.Transparent),
                center = Offset(w * 0.18f, h * 0.94f),
                radius = w * 0.65f,
            ),
            radius = w * 0.65f,
            center = Offset(w * 0.18f, h * 0.94f),
        )
    }
}

/**
 * Real GPU Liquid Glass via Kyant0/AndroidLiquidGlass (Backdrop) on Android 13+ (API 33+).
 * Reserved for small, high-priority fixed overlays (sticky top bar pills, hero banner)
 * so RenderThread frame times stay under budget. Set [enableLens] only on static focal cards.
 */
internal fun Modifier.nijoushLiquidGlass(
    backdrop: LayerBackdrop,
    shape: Shape = RoundedCornerShape(22.dp),
    tintColor: Color = PatientHubPalette.GlassWhiteFill,
    blurRadius: Dp = 18.dp,
    refractionHeight: Dp = 10.dp,
    refractionAmount: Dp = 18.dp,
    elevation: Dp = 4.dp,
    enableLens: Boolean = true,
): Modifier {
    val shadowMod = if (elevation > 0.dp) {
        this.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = PatientHubPalette.SoftAmbientShadow,
            spotColor = PatientHubPalette.SoftAmbientShadow,
            clip = false,
        )
    } else {
        this
    }

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        shadowMod
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(blurRadius.toPx())
                    if (enableLens) {
                        lens(
                            refractionHeight = refractionHeight.toPx(),
                            refractionAmount = refractionAmount.toPx(),
                            depthEffect = true,
                        )
                    }
                },
                onDrawSurface = {
                    drawRect(tintColor)
                },
            )
            .border(
                width = 0.85.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        PatientHubPalette.SpecularTop,
                        Color(0x55FFFFFF),
                        PatientHubPalette.SpecularBottom,
                    ),
                ),
                shape = shape,
            )
    } else {
        nijoushSoftGlassSurface(shape = shape, tintColor = tintColor, elevation = elevation)
    }
}

/**
 * Ultra-fast frosted glass surface matching [nijoushLiquidGlass] visually
 * (translucent fill + specular top sheen + 0.75.dp vertical highlight + soft shadow)
 * with ZERO live GPU blur/shader overhead — ideal for scrolling cards and list rows.
 */
internal fun Modifier.nijoushSoftGlassSurface(
    shape: Shape = RoundedCornerShape(22.dp),
    tintColor: Color = PatientHubPalette.GlassWhiteFill,
    elevation: Dp = 2.dp,
): Modifier {
    val shadowMod = if (elevation > 0.dp) {
        this.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = PatientHubPalette.SoftAmbientShadow,
            spotColor = PatientHubPalette.SoftAmbientShadow,
            clip = false,
        )
    } else {
        this
    }

    return shadowMod
        .clip(shape)
        .background(tintColor)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0x70FFFFFF),
                    Color(0x20FFFFFF),
                    Color(0x24AAB9DD),
                ),
            ),
        )
        .border(
            width = 0.75.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    PatientHubPalette.SpecularTop,
                    Color(0x50FFFFFF),
                    PatientHubPalette.SpecularBottom,
                ),
            ),
            shape = shape,
        )
}
