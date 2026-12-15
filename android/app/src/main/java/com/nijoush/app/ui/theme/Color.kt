package com.nijoush.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * NIJOUSH Pure White Liquid-Glass Color Tokens (SPEC.md §4.1).
 * Strictly 100% Light Theme ONLY — no dark mode tokens exist in this application.
 */
object NijoushColors {
    val CanvasPorcelain = Color(0xFFF7F9FB)
    val PureWhite = Color(0xFFFFFFFF)
    val GlassSurface = Color(0xB8FFFFFF)       // Color.White.copy(alpha = 0.72f)
    val SpecularHighlight = Color(0xE6FFFFFF)  // Color.White.copy(alpha = 0.90f)
    val MineralBorder = Color(0xFFDDE5ED)

    val InkPrimary = Color(0xFF0D141C)
    val InkSecondary = Color(0xFF5C6B7A)

    val DeepMineralPetrol = Color(0xFF0B3B49)
    val OpalescentAqua = Color(0xFF22B8B0)
    val OpalescentAquaSoft = Color(0x1A22B8B0)
    val TitaniumBronze = Color(0xFFB86442)
    val TitaniumBronzeSoft = Color(0x1AB86442)

    // Strictly reserved for clinical safety flags
    val RoseCrimson = Color(0xFFD92D4B)
    val RoseCrimsonSoft = Color(0x14D92D4B)
    val MineralAmber = Color(0xFFC97A10)
    val MineralAmberSoft = Color(0x16C97A10)

    // Subtle ambient watercolor gradients for Pure White refraction depth
    val AmbientMistTop = Color(0xFFEAF6F6)
    val AmbientMistWarm = Color(0xFFFBF3EE)
}
