package com.nijoush.app.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.nijoushLiquidGlass
import dev.chrisbanes.haze.HazeState

@Composable
fun DashboardScreen(
    hazeState: HazeState,
    dbVersion: String,
    slmReadyOnExternalStorage: Boolean,
    recentSessionIds: List<String>,
    onStartNewMedRec: () -> Unit,
    onRunRameshUncleDemo: () -> Unit,
    onOpenRecentSession: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "NIJOUSH",
                        style = MaterialTheme.typography.displaySmall,
                        color = NijoushColors.DeepMineralPetrol
                    )
                    Text(
                        text = "Nija + Oushadham • Bedside MedRec Copilot",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Box(
                    modifier = Modifier
                        .background(NijoushColors.OpalescentAquaSoft, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "OFFLINE READY",
                        style = MaterialTheme.typography.labelSmall,
                        color = NijoushColors.DeepMineralPetrol
                    )
                }
            }
        }

        // Hero Liquid-Glass Clinical Launch Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .nijoushLiquidGlass(
                        hazeState = hazeState,
                        shape = RoundedCornerShape(26.dp),
                        useRefractionGlass = true
                    )
                    .padding(22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Subtle 2.5D Translucent Glass Pill Shield Graphic
                        Box(
                            modifier = Modifier.size(54.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            NijoushColors.OpalescentAqua.copy(alpha = 0.28f),
                                            NijoushColors.DeepMineralPetrol.copy(alpha = 0.08f)
                                        )
                                    ),
                                    radius = size.minDimension / 2f,
                                    center = Offset(size.width / 2f, size.height / 2f)
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.MedicalServices,
                                contentDescription = "Clinical Reconciliation",
                                tint = NijoushColors.DeepMineralPetrol,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "60-Second Ward Reconciliation",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "3-Bucket capture (Home • Voice • Discharge) with deterministic salt diff & NABH MOM export.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onStartNewMedRec,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NijoushColors.DeepMineralPetrol,
                                contentColor = NijoushColors.PureWhite
                            )
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start Bedside Scan")
                        }

                        OutlinedButton(
                            onClick = onRunRameshUncleDemo,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = NijoushColors.OpalescentAqua,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Ramesh Uncle Case",
                                color = NijoushColors.DeepMineralPetrol
                            )
                        }
                    }
                }
            }
        }

        // System Grounding & Safety Status Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatusPillCard(
                    modifier = Modifier.weight(1f),
                    hazeState = hazeState,
                    title = "SQLite FTS5",
                    value = dbVersion,
                    accent = NijoushColors.OpalescentAqua
                )
                StatusPillCard(
                    modifier = Modifier.weight(1f),
                    hazeState = hazeState,
                    title = "LiteRT-LM (Ext)",
                    value = if (slmReadyOnExternalStorage) "Loaded" else "Deterministic Mode",
                    accent = if (slmReadyOnExternalStorage) NijoushColors.OpalescentAqua else NijoushColors.TitaniumBronze
                )
            }
        }

        // Recent Ward Sessions
        item {
            Text(
                text = "Recent Ward Reconciliations",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (recentSessionIds.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nijoushLiquidGlass(hazeState = hazeState)
                        .padding(18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = NijoushColors.OpalescentAqua
                        )
                        Text(
                            text = "No ward sessions saved yet. Tap 'Ramesh Uncle Case' to run the full Indian FDC benchmark offline.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        } else {
            items(recentSessionIds) { sessionId ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nijoushLiquidGlass(hazeState = hazeState)
                        .clickable { onOpenRecentSession(sessionId) }
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(NijoushColors.OpalescentAqua, CircleShape)
                            )
                            Column {
                                Text(
                                    text = sessionId,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Stored locally (DPDP zero-cloud default)",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Open",
                            tint = NijoushColors.DeepMineralPetrol
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun StatusPillCard(
    modifier: Modifier = Modifier,
    hazeState: HazeState,
    title: String,
    value: String,
    accent: Color
) {
    Box(
        modifier = modifier
            .nijoushLiquidGlass(hazeState = hazeState, shape = RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelSmall)
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = accent
            )
        }
    }
}
