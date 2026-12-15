package com.nijoush.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.nijoush.app.domain.engine.ReconciliationResult
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.nijoushLiquidGlass
import dev.chrisbanes.haze.HazeState
import java.io.File

@Composable
fun DoctorSignOffScreen(
    hazeState: HazeState,
    result: ReconciliationResult,
    onBack: () -> Unit,
    onGeneratePdf: (doctorName: String, regNo: String) -> File
) {
    var doctorName by remember { mutableStateOf("Dr. Ananya Rao (Resident)") }
    var regNo by remember { mutableStateOf("KMC-2024-88412") }
    var generatedFile by remember { mutableStateOf<File?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column {
                Text(text = "Clinician Sign-Off & NABH PDF", style = MaterialTheme.typography.titleLarge)
                Text(text = "CDSCO Human-in-the-Loop Documentation", style = MaterialTheme.typography.bodyMedium)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .nijoushLiquidGlass(hazeState = hazeState)
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val sc = result.summaryCounts
                Text(text = "NABH 6th Ed. MOM Gate Checklist", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "• Low-confidence (<90%) OCR pending: ${sc.needsNurseConfirmation}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (sc.needsNurseConfirmation == 0) NijoushColors.OpalescentAqua else NijoushColors.MineralAmber
                )
                Text(
                    text = "• Unresolved brands: ${sc.unresolvedBrands}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (sc.unresolvedBrands == 0) NijoushColors.OpalescentAqua else NijoushColors.MineralAmber
                )
                Text(
                    text = "• Critical clinical alerts reviewed: ${sc.critical}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .nijoushLiquidGlass(hazeState = hazeState)
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = doctorName,
                    onValueChange = { doctorName = it },
                    label = { Text("Discharging Physician / Resident") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = regNo,
                    onValueChange = { regNo = it },
                    label = { Text("State Medical Council Reg. No.") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                Button(
                    onClick = { generatedFile = onGeneratePdf(doctorName, regNo) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NijoushColors.DeepMineralPetrol)
                ) {
                    Text("Sign & Generate NABH MOM PDF")
                }
            }
        }

        generatedFile?.let { file ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NijoushColors.OpalescentAquaSoft, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "NABH PDF Generated Offline",
                        style = MaterialTheme.typography.titleMedium,
                        color = NijoushColors.DeepMineralPetrol
                    )
                    Text(
                        text = file.absolutePath,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}
