package com.nijoush.app.ui.screens.module1

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nijoush.app.data.model.OfflineModelManager
import com.nijoush.app.data.perf.EdgePerformanceMonitor
import com.nijoush.app.data.perf.EdgePerformanceSnapshot
import com.nijoush.app.ui.theme.PlusJakartaSansFamily
import com.nijoush.app.ui.theme.RethinkSansFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClinicalComplianceSheet(
    modelManager: OfflineModelManager,
    performanceMonitor: EdgePerformanceMonitor,
    notice: String?,
    onDismiss: () -> Unit,
    onLoadDemoCase: () -> Unit,
    onClearAllPatients: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showPerformance by remember { mutableStateOf(false) }
    var confirmDemo by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var modelStatus by remember { mutableStateOf(modelManager.status()) }
    var working by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var modelMessage by remember { mutableStateOf<String?>(null) }
    var performance by remember { mutableStateOf<EdgePerformanceSnapshot?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            working = true
            progress = 0f
            modelMessage = "Importing local model…"
            val result = modelManager.importLocal(uri) { fraction -> progress = fraction }
            working = false
            modelStatus = modelManager.status()
            modelMessage = result.fold(
                onSuccess = { "Imported ${it.name}. Offline AI can use it on the next turn." },
                onFailure = { it.message ?: "Import failed." },
            )
        }
    }

    LaunchedEffect(showPerformance) {
        if (!showPerformance) return@LaunchedEffect
        while (isActive) {
            performance = performanceMonitor.sample()
            delay(1000L)
        }
    }
    DisposableEffect(showPerformance) {
        onDispose { performance = null }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PatientHubPalette.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 12.dp)
                .navigationBarsPadding(),
        ) {
            if (showPerformance) {
                PerformancePage(
                    snapshot = performance,
                    onBack = { showPerformance = false },
                )
            } else {
                Text(
                    text = "Clinical & privacy",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 22.sp,
                    color = PatientHubPalette.NearBlack,
                )
                Spacer(modifier = Modifier.height(18.dp))
                SectionTitle("Medical & legal")
                BodyText(
                    "Nijoush is a clinical decision support tool for licensed clinicians. It is not an autonomous prescriber and it is not a diagnostic device. A clinician confirms every order. It is out of scope for ICU care, IV titration, oncology dosing, and pediatric dosing. This notice follows the CDSCO Medical Device Software expectation of a human in the loop.",
                )
                Spacer(modifier = Modifier.height(16.dp))
                SectionTitle("Privacy")
                BodyText(
                    "Patient identity stays on this phone. Names are not sent to Online Boost. Zero-PHI scrubbing runs before any cloud call. In Offline Mode, network traffic for a turn is 0 B.",
                )
                Spacer(modifier = Modifier.height(16.dp))
                SectionTitle("Open source & provenance")
                BodyText(
                    "On-device language: LiteRT-LM and Gemma 4. QR: ZXing. Local records: Room. Safety rules: CDSCO banned-FDC notices and STOPP/START reference checks. The 254k Indian brand index ships inside the app.",
                )
                Spacer(modifier = Modifier.height(16.dp))
                SectionTitle("Offline AI model")
                val status = modelStatus
                BodyText(
                    if (status.installed) {
                        "Installed. ${status.absolutePath} · ${OfflineModelManager.formatBytes(status.sizeBytes)}."
                    } else {
                        "gemma-4-E2B-it.litertlm is not on this phone yet. Nijoush still runs the on-device safety engine and ML Kit. Doctor Mode falls back without the local model."
                    },
                )
                Spacer(modifier = Modifier.height(4.dp))
                BodyText("Free space ${OfflineModelManager.formatBytes(status.freeBytes)}. A full model needs about 3.2 GB free.")
                if (working) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = PatientHubPalette.WarmGold,
                        trackColor = PatientHubPalette.SageSoft,
                    )
                }
                modelMessage?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    BodyText(it)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        enabled = !working,
                        onClick = {
                            scope.launch {
                                working = true
                                progress = 0f
                                modelMessage = "Checking disk and downloading…"
                                val result = modelManager.downloadPreferred { fraction -> progress = fraction }
                                working = false
                                modelStatus = modelManager.status()
                                modelMessage = result.fold(
                                    onSuccess = { "Downloaded and verified ${OfflineModelManager.formatBytes(it.length())}." },
                                    onFailure = { error -> error.message ?: "Download failed." },
                                )
                            }
                        },
                    ) {
                        Text("Download & verify", color = PatientHubPalette.WarmGoldDeep, fontFamily = PlusJakartaSansFamily)
                    }
                    TextButton(
                        enabled = !working,
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                    ) {
                        Text("Import local file", color = PatientHubPalette.InkSecondary, fontFamily = PlusJakartaSansFamily)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showPerformance = true }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Edge performance",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PatientHubPalette.NearBlack,
                    )
                    Text(
                        text = "Live",
                        fontFamily = PlusJakartaSansFamily,
                        fontSize = 12.sp,
                        color = PatientHubPalette.InkMuted,
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                SectionTitle("Data on this phone")
                notice?.let {
                    BodyText(it)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                SheetAction(
                    label = "Load Clean Demo Case (Ramesh K.)",
                    filled = true,
                    onClick = { confirmDemo = true },
                )
                Spacer(modifier = Modifier.height(8.dp))
                SheetAction(
                    label = "Clear All Patient Profiles",
                    filled = false,
                    onClick = { confirmClear = true },
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (confirmDemo) {
        AlertDialog(
            onDismissRequest = { confirmDemo = false },
            title = { Text("Load Ramesh K.?", fontFamily = RethinkSansFamily, color = PatientHubPalette.NearBlack) },
            text = {
                Text(
                    "Adds the Bed-14 demo only when that bed is free. Home baseline v1 includes Telma-AM, Glycomet-GP2, Thyronorm 50 mcg, Ecosprin 75, Pan-D, and OTC Combiflam.",
                    fontFamily = PlusJakartaSansFamily,
                    color = PatientHubPalette.InkBody,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDemo = false
                    onLoadDemoCase()
                }) { Text("Load case", color = PatientHubPalette.WarmGoldDeep) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDemo = false }) { Text("Cancel", color = PatientHubPalette.InkSecondary) }
            },
            containerColor = PatientHubPalette.White,
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all profiles?", fontFamily = RethinkSansFamily, color = PatientHubPalette.NearBlack) },
            text = {
                Text(
                    "Deletes every Room patient record and cached handover PDFs on this phone. The offline model file is left in place.",
                    fontFamily = PlusJakartaSansFamily,
                    color = PatientHubPalette.InkBody,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearAllPatients()
                }) { Text("Clear", color = PatientHubPalette.WarmGoldDeep) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel", color = PatientHubPalette.InkSecondary) }
            },
            containerColor = PatientHubPalette.White,
        )
    }
}

@Composable
private fun PerformancePage(
    snapshot: EdgePerformanceSnapshot?,
    onBack: () -> Unit,
) {
    TextButton(onClick = onBack) {
        Text("Back", color = PatientHubPalette.InkSecondary, fontFamily = PlusJakartaSansFamily)
    }
    Text(
        text = "Edge performance",
        fontFamily = RethinkSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        color = PatientHubPalette.NearBlack,
    )
    Spacer(modifier = Modifier.height(8.dp))
    BodyText("Counters are for this app process since launch. Offline Mode should stay at 0 B.")
    Spacer(modifier = Modifier.height(12.dp))
    val row = snapshot
    Metric("Received", row?.rxSinceLaunch ?: "…")
    Metric("Sent", row?.txSinceLaunch ?: "…")
    Metric("Thermal", row?.thermalLabel ?: "…")
    Metric("Battery", row?.batteryTempC ?: "…")
    Metric("RAM PSS", row?.pss ?: "…")
    Metric("Drug DB open", row?.dbLatency ?: "…")
    Metric("Last LLM turn", row?.llmLatency ?: "…")
}

@Composable
private fun Metric(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontFamily = PlusJakartaSansFamily, fontSize = 13.5.sp, color = PatientHubPalette.InkSecondary)
        Text(value, fontFamily = PlusJakartaSansFamily, fontSize = 13.5.sp, color = PatientHubPalette.NearBlack)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        letterSpacing = 0.2.sp,
        color = PatientHubPalette.NearBlack,
    )
    Spacer(modifier = Modifier.height(4.dp))
}

@Composable
private fun BodyText(text: String) {
    Text(
        text = text,
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        color = PatientHubPalette.InkSecondary,
    )
}

@Composable
private fun SheetAction(
    label: String,
    filled: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (filled) PatientHubPalette.WarmGold else PatientHubPalette.White
    val fg = if (filled) PatientHubPalette.White else PatientHubPalette.NearBlack
    Text(
        text = label,
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        color = fg,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    )
}
