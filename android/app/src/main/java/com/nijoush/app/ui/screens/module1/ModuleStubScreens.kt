package com.nijoush.app.ui.screens.module1

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nijoush.app.ui.theme.GlassRefractionBackground
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.PlusJakartaSansFamily
import com.nijoush.app.ui.theme.liquidGlassSurface
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

@Composable
fun ModulePlaceholderScreen(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
) {
    val hazeState = remember { HazeState() }
    Box(modifier = Modifier.fillMaxSize()) {
        GlassRefractionBackground(modifier = Modifier.hazeSource(state = hazeState))

        Box(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(20.dp)
                .size(44.dp)
                .liquidGlassSurface(
                    hazeState = hazeState,
                    shape = CircleShape,
                    elevation = 2.dp,
                )
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint = NijoushColors.ObsidianBlack,
                modifier = Modifier.size(20.dp),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
                .liquidGlassSurface(
                    hazeState = hazeState,
                    shape = RoundedCornerShape(24.dp),
                    elevation = 2.dp,
                )
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                color = NijoushColors.ObsidianBlack,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.5.sp,
                color = NijoushColors.SlateSecondary,
            )
        }
    }
}
