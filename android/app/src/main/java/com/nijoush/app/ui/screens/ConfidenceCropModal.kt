package com.nijoush.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nijoush.app.domain.engine.CapturedMedItem
import com.nijoush.app.domain.engine.DrugCatalogEntry
import com.nijoush.app.ui.theme.NijoushColors

/**
 * 1-Tap Cropped-Image Nurse Confirmation Modal enforced whenever `ocr_confidence < 0.90`
 * (SPEC.md §1, §3.3 & §5 M3).
 */
@Composable
fun ConfidenceCropModal(
    item: CapturedMedItem,
    searchCatalog: (String) -> List<DrugCatalogEntry>,
    onConfirmBrand: (itemId: String, confirmedBrand: String) -> Unit,
    onDismiss: () -> Unit
) {
    var editedBrand by remember(item.itemId) { mutableStateOf(item.brandQuery) }
    val suggestions = remember(editedBrand) { searchCatalog(editedBrand).take(4) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = NijoushColors.PureWhite,
            tonalElevation = 0.dp,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(NijoushColors.MineralAmberSoft, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "LOW OCR CONFIDENCE (${(item.ocrConfidence * 100).toInt()}% < 90%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = NijoushColors.MineralAmber
                    )
                }

                Text(
                    text = "Confirm Handwritten Medication",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Raw line: \"${item.rawText}\" ${item.cropRef?.let { "• Crop: $it" } ?: ""}",
                    style = MaterialTheme.typography.bodyMedium
                )

                OutlinedTextField(
                    value = editedBrand,
                    onValueChange = { editedBrand = it },
                    label = { Text("Verified Brand Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                if (suggestions.isNotEmpty()) {
                    Text(
                        text = "Offline FTS5 Matches (1-Tap Confirm):",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { entry ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(NijoushColors.CanvasPorcelain, RoundedCornerShape(12.dp))
                                    .clickable {
                                        onConfirmBrand(item.itemId, entry.brandName)
                                    }
                                    .padding(10.dp)
                            ) {
                                Column {
                                    Text(text = entry.brandName, style = MaterialTheme.typography.titleMedium)
                                    Text(text = entry.saltsDisplay, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = NijoushColors.InkSecondary)
                    }
                    Button(
                        onClick = { onConfirmBrand(item.itemId, editedBrand.trim()) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NijoushColors.DeepMineralPetrol)
                    ) {
                        Text("Confirm & Unlock NABH")
                    }
                }
            }
        }
    }
}
