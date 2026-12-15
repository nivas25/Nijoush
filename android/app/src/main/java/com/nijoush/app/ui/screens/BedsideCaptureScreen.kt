package com.nijoush.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.nijoush.app.domain.engine.CapturedMedItem
import com.nijoush.app.domain.engine.PatientContext
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.nijoushLiquidGlass
import dev.chrisbanes.haze.HazeState

@Composable
fun BedsideCaptureScreen(
    hazeState: HazeState,
    patientContext: PatientContext,
    capturedItems: List<CapturedMedItem>,
    onBack: () -> Unit,
    onAddManualItem: (rawText: String, bucket: Bucket, confidence: Double) -> Unit,
    onLaunchDocumentScanner: (Bucket) -> Unit,
    onRemoveItem: (String) -> Unit,
    onOpenConfidenceModal: (CapturedMedItem) -> Unit,
    onRunReconciliation: () -> Unit
) {
    var selectedBucket by remember { mutableStateOf(Bucket.HOME) }
    var draftInput by remember { mutableStateOf("") }

    val bucketItems = capturedItems.filter { it.bucket == selectedBucket }
    val pendingNurseCount = capturedItems.count { it.ocrConfidence < 0.90 && !it.nurseConfirmed }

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
                    Text(
                        text = "3-Bucket Bedside Capture",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "${patientContext.patientAlias} • ${patientContext.ageYears}y/${patientContext.sex.name}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            if (pendingNurseCount > 0) {
                Box(
                    modifier = Modifier
                        .background(NijoushColors.MineralAmberSoft, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "$pendingNurseCount NEED VERIFY",
                        style = MaterialTheme.typography.labelSmall,
                        color = NijoushColors.MineralAmber
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 3-Bucket Segmented Liquid-Glass Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .nijoushLiquidGlass(hazeState = hazeState, shape = RoundedCornerShape(16.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Bucket.entries.forEach { bucket ->
                val count = capturedItems.count { it.bucket == bucket }
                val active = selectedBucket == bucket
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            color = if (active) NijoushColors.DeepMineralPetrol else NijoushColors.PureWhite.copy(alpha = 0.0f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { selectedBucket = bucket }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${bucket.name} ($count)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) NijoushColors.PureWhite else NijoushColors.InkPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Capture Actions (Scanner / Quick Entry / Low-Confidence OCR Test)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .nijoushLiquidGlass(hazeState = hazeState)
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onLaunchDocumentScanner(selectedBucket) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ML Kit Scan")
                    }
                    OutlinedButton(
                        onClick = {
                            onAddManualItem(
                                if (selectedBucket == Bucket.VOICE) "Combiflam BD" else "Tab Tazloc-40 OD",
                                selectedBucket,
                                0.78
                            )
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            if (selectedBucket == Bucket.VOICE) Icons.Rounded.Mic else Icons.Rounded.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = NijoushColors.MineralAmber
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sim <90% OCR")
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draftInput,
                        onValueChange = { draftInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("e.g. Telma-AM OD or Augmentin 625 BD") },
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = {
                            if (draftInput.isNotBlank()) {
                                onAddManualItem(draftInput.trim(), selectedBucket, 0.96)
                                draftInput = ""
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NijoushColors.DeepMineralPetrol)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(bucketItems, key = { it.itemId }) { item ->
                val needsVerify = item.ocrConfidence < 0.90 && !item.nurseConfirmed
                val borderCol = if (needsVerify) NijoushColors.MineralAmber else NijoushColors.MineralBorder
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nijoushLiquidGlass(
                            hazeState = hazeState,
                            shape = RoundedCornerShape(18.dp),
                            borderColor = borderCol
                        )
                        .clickable { if (needsVerify) onOpenConfidenceModal(item) }
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(text = item.brandQuery, style = MaterialTheme.typography.titleMedium)
                            Text(text = item.rawText, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "OCR ${(item.ocrConfidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (needsVerify) NijoushColors.MineralAmber else NijoushColors.OpalescentAqua
                                )
                                if (needsVerify) {
                                    Text(
                                        text = "• TAP TO CONFIRM",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NijoushColors.MineralAmber
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { onRemoveItem(item.itemId) }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Remove",
                                tint = NijoushColors.InkSecondary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onRunReconciliation,
            enabled = capturedItems.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NijoushColors.DeepMineralPetrol)
        ) {
            Text("Run Molecular Diff (${capturedItems.size} items)")
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
