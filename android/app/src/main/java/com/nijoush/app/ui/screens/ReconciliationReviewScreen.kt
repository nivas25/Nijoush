package com.nijoush.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nijoush.app.domain.engine.DiffFinding
import com.nijoush.app.domain.engine.ReconciliationResult
import com.nijoush.app.domain.engine.UiColorToken
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.nijoushLiquidGlass
import dev.chrisbanes.haze.HazeState

@Composable
fun ReconciliationReviewScreen(
    hazeState: HazeState,
    result: ReconciliationResult,
    onBack: () -> Unit,
    onOpenDoctorSignOff: () -> Unit,
    onOpenFamilyCard: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf("ALL") }
    val filters = listOf("ALL", "CRITICAL", "MODERATE", "INFO")
    val filteredFindings = when (selectedFilter) {
        "CRITICAL" -> result.diffFindings.filter { it.severity.name == "CRITICAL" }
        "MODERATE" -> result.diffFindings.filter { it.severity.name == "MODERATE" }
        "INFO" -> result.diffFindings.filter { it.severity.name == "INFO" }
        else -> result.diffFindings
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text(text = "Molecular Diff Review", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${result.patientContext.patientAlias} • ${result.resolvedItems.size} Meds Resolved",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Box(
                modifier = Modifier
                    .background(
                        color = if (result.nabhReady) NijoushColors.OpalescentAquaSoft else NijoushColors.MineralAmberSoft,
                        shape = RoundedCornerShape(50)
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (result.nabhReady) "NABH READY" else "NEEDS VERIFY",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (result.nabhReady) NijoushColors.DeepMineralPetrol else NijoushColors.MineralAmber
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Summary Metric Strip
        val sc = result.summaryCounts
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricChip(Modifier.weight(1f), "CRITICAL", sc.critical.toString(), NijoushColors.RoseCrimson)
            MetricChip(Modifier.weight(1f), "AMBER", sc.moderate.toString(), NijoushColors.MineralAmber)
            MetricChip(Modifier.weight(1f), "SWITCHES", sc.brandSwitchOverlaps.toString(), NijoushColors.MineralAmber)
            MetricChip(Modifier.weight(1f), "MATCHED", sc.matched.toString(), NijoushColors.OpalescentAqua)
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { f ->
                val active = selectedFilter == f
                Box(
                    modifier = Modifier
                        .background(
                            if (active) NijoushColors.DeepMineralPetrol else NijoushColors.PureWhite,
                            RoundedCornerShape(50)
                        )
                        .clickable { selectedFilter = f }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = f,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) NijoushColors.PureWhite else NijoushColors.InkPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(filteredFindings, key = { it.findingId }) { finding ->
                FindingCard(hazeState = hazeState, finding = finding)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onOpenFamilyCard,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Family Audio Card", color = NijoushColors.DeepMineralPetrol)
            }
            Button(
                onClick = onOpenDoctorSignOff,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NijoushColors.DeepMineralPetrol)
            ) {
                Text("Doctor Sign-Off")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun MetricChip(modifier: Modifier, label: String, value: String, color: Color) {
    Box(
        modifier = modifier
            .background(NijoushColors.PureWhite, RoundedCornerShape(14.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = value, style = MaterialTheme.typography.titleLarge, color = color)
            Text(text = label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun FindingCard(hazeState: HazeState, finding: DiffFinding) {
    val accentColor = when (finding.uiColorToken) {
        UiColorToken.ROSE_CRIMSON -> NijoushColors.RoseCrimson
        UiColorToken.MINERAL_AMBER -> NijoushColors.MineralAmber
        UiColorToken.OPALESCENT_AQUA -> NijoushColors.OpalescentAqua
        UiColorToken.DEEP_MINERAL_PETROL -> NijoushColors.DeepMineralPetrol
    }
    val softBg = when (finding.uiColorToken) {
        UiColorToken.ROSE_CRIMSON -> NijoushColors.RoseCrimsonSoft
        UiColorToken.MINERAL_AMBER -> NijoushColors.MineralAmberSoft
        UiColorToken.OPALESCENT_AQUA -> NijoushColors.OpalescentAquaSoft
        UiColorToken.DEEP_MINERAL_PETROL -> NijoushColors.PureWhite
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .nijoushLiquidGlass(
                hazeState = hazeState,
                tintColor = NijoushColors.GlassSurface,
                borderColor = accentColor.copy(alpha = 0.45f)
            )
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .background(softBg, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${finding.severity.name} • ${finding.findingType.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor
                    )
                }
                Text(
                    text = finding.provenance.sourceType.name,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Text(text = finding.title, style = MaterialTheme.typography.titleMedium)
            Text(text = finding.clinicalDetail, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "Action: ${finding.recommendedAction}",
                style = MaterialTheme.typography.bodyMedium,
                color = NijoushColors.DeepMineralPetrol
            )
            Text(
                text = "Provenance: ${finding.provenance.sourceId}",
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
