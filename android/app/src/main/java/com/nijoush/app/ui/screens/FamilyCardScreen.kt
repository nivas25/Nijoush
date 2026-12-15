package com.nijoush.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nijoush.app.domain.engine.Bucket
import com.nijoush.app.domain.engine.FindingType
import com.nijoush.app.domain.engine.ReconciliationResult
import com.nijoush.app.export.VernacularAudioSpeaker
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.nijoushLiquidGlass
import dev.chrisbanes.haze.HazeState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FamilyCardScreen(
    hazeState: HazeState,
    result: ReconciliationResult,
    onBack: () -> Unit,
    onSpeakGuidance: (text: String, language: VernacularAudioSpeaker.SupportedLanguage) -> Unit,
    onStopAudio: () -> Unit
) {
    var selectedLanguage by remember {
        mutableStateOf(VernacularAudioSpeaker.SupportedLanguage.ENGLISH_IN)
    }

    val brandSwitches = result.diffFindings.filter {
        it.findingType == FindingType.BRAND_SWITCH_EQUIVALENCE
    }
    val dischargeMeds = result.resolvedItems.filter { it.bucket == Bucket.DISCHARGE }

    val spokenSummary = remember(result, selectedLanguage) {
        buildString {
            append("Discharge medicine guide for ${result.patientContext.patientAlias}. ")
            if (brandSwitches.isNotEmpty()) {
                append("Important warning: Do NOT take your old home strips alongside the new hospital brands. ")
                brandSwitches.forEach { append("${it.title}. ") }
            }
            append("Continue these discharge medicines as directed by your doctor: ")
            dischargeMeds.forEach { med ->
                append("${med.matchedBrand ?: med.brandQuery}. ")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column {
                Text(text = "Patient & Family Take-Home Card", style = MaterialTheme.typography.titleLarge)
                Text(text = "5-Language Vernacular Audio Guidance", style = MaterialTheme.typography.bodyMedium)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 5-Language Audio Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .nijoushLiquidGlass(hazeState = hazeState)
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = "Select Family Language", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VernacularAudioSpeaker.SupportedLanguage.entries.forEach { lang ->
                        val active = lang == selectedLanguage
                        Box(
                            modifier = Modifier
                                .background(
                                    if (active) NijoushColors.DeepMineralPetrol else NijoushColors.CanvasPorcelain,
                                    RoundedCornerShape(50)
                                )
                                .clickable { selectedLanguage = lang }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = lang.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) NijoushColors.PureWhite else NijoushColors.InkPrimary
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onSpeakGuidance(spokenSummary, selectedLanguage) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NijoushColors.DeepMineralPetrol)
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Play Audio Guide")
                    }
                    OutlinedButton(
                        onClick = onStopAudio,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (brandSwitches.isNotEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nijoushLiquidGlass(
                                hazeState = hazeState,
                                borderColor = NijoushColors.RoseCrimson.copy(alpha = 0.5f)
                            )
                            .padding(16.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "STOP THESE OLD HOME STRIPS (BRAND SWITCHES)",
                                style = MaterialTheme.typography.labelSmall,
                                color = NijoushColors.RoseCrimson
                            )
                            brandSwitches.forEach { sw ->
                                Text(text = "• ${sw.title}", style = MaterialTheme.typography.titleMedium)
                                Text(text = sw.recommendedAction, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Active Discharge Schedule",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(dischargeMeds, key = { it.itemId }) { med ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nijoushLiquidGlass(hazeState = hazeState)
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = med.matchedBrand ?: med.brandQuery,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = med.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" }
                                .ifBlank { "Pending clinician verification" },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}
