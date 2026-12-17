package com.nijoush.app.ui.screens.module1

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.nijoush.app.R
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.PatientTimelineEntry
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.ui.theme.RethinkSansFamily
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ProfileSurfaceSoft = Color(0xFFF3F6FB)
private val ProfileBlueTint = Color(0x28AAB9DD)
private val ProfileBlueStrong = Color(0xFF546A99)
private val ProfileSageTint = Color(0x309ACAC6)
private val ProfileDiffRemovedBg = Color(0xFFFDF2F0)
private val ProfileDiffRemovedInk = Color(0xFF9E4B3B)
private val ConnectorMuted = Color(0xFFE1E6EE)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatientDetailScreen(
    uiState: PatientDetailUiState,
    onBack: () -> Unit,
    onOpenIntake: () -> Unit,
    onOpenDoctorVoiceMode: () -> Unit,
    onOpenHandoverPrint: () -> Unit,
    onEditPatient: (() -> Unit)? = null,
) {
    val headerBackdrop = rememberLayerBackdrop()
    val scrollState = rememberScrollState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val details = uiState.patientDetails
    val patient = details?.patient

    val collapseThresholdPx = with(LocalDensity.current) { 70.dp.toPx() }
    val showNameInHeader by remember {
        derivedStateOf { scrollState.value > collapseThresholdPx }
    }

    var selectedVersionForDiff by remember { mutableStateOf<PatientTimelineEntry?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Single flat ambient gradient layer (NO nested double layerBackdrop — eliminates open hang & lag!)
        NijoushAmbientBackground(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(headerBackdrop),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 78.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
                // 1. HERO PATIENT PROFILE SECTION (Grouped Identity / Allergies / Conditions & Risks)
                if (patient != null) {
                    val sexFull = when (patient.sex.uppercase()) {
                        "M" -> "Male"
                        "F" -> "Female"
                        else -> "Other"
                    }
                    val bedLabel = patient.bedOrUhid?.takeIf { it.isNotBlank() } ?: "Unassigned"

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nijoushLiquidGlass(
                                backdrop = headerBackdrop,
                                shape = RoundedCornerShape(24.dp),
                                tintColor = Color(0xA8FFFFFF),
                                blurRadius = 18.dp,
                                refractionHeight = 10.dp,
                                refractionAmount = 16.dp,
                                elevation = 4.dp,
                            )
                            .padding(20.dp),
                    ) {
                        // Top name + Edit button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = patient.fullNameOrAlias,
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 30.sp,
                                    lineHeight = 35.sp,
                                    letterSpacing = (-0.7).sp,
                                    color = PatientHubPalette.NearBlack,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Patient Overview",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    color = PatientHubPalette.InkSecondary,
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(ProfileBlueTint)
                                    .clickable {
                                        if (onEditPatient != null) {
                                            onEditPatient()
                                        } else {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Edit patient form coming right from Patient Hub intake")
                                            }
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit patient",
                                    tint = ProfileBlueStrong,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Edit",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = ProfileBlueStrong,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Group A: Identity (Age / Sex / Bed)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(ProfileSurfaceSoft)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            IdentityMiniStat(
                                label = "Age",
                                value = "${patient.ageYears} yrs",
                                modifier = Modifier.weight(1f),
                            )
                            IdentityMiniStat(
                                label = "Sex",
                                value = sexFull,
                                modifier = Modifier.weight(1f),
                            )
                            IdentityMiniStat(
                                label = "Bed / UHID",
                                value = bedLabel,
                                modifier = Modifier.weight(1.2f),
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Group B: Allergies Block
                        val hasAllergies = details.allergies.isNotEmpty()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (hasAllergies) ProfileDiffRemovedBg else ProfileSageTint)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = if (hasAllergies) ProfileDiffRemovedInk else PatientHubPalette.SageDeep,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(7.dp))
                                Text(
                                    text = "Allergies",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = if (hasAllergies) ProfileDiffRemovedInk else PatientHubPalette.SageDeep,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (hasAllergies) {
                                    details.allergies.joinToString(" · ") { it.substanceOrClass }
                                } else {
                                    "No known drug allergies documented"
                                },
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PatientHubPalette.NearBlack,
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Group C: Conditions & Risks Block
                        val riskItems = buildList {
                            if (patient.egfrValue != null) {
                                add("CKD (eGFR ${patient.egfrValue.toInt()} mL/min)")
                            } else if (details.conditions.any { it.conditionCodeOrName.equals("CKD", ignoreCase = true) }) {
                                add("CKD")
                            }
                            if (patient.hasLiverDisease) add("Liver Disease")
                            if (patient.isPregnant) add("Pregnant")
                            details.conditions
                                .filterNot {
                                    it.conditionCodeOrName.equals("CKD", ignoreCase = true) ||
                                        it.conditionCodeOrName.equals("Liver Disease", ignoreCase = true)
                                }
                                .forEach { add(it.conditionCodeOrName) }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(ProfileSurfaceSoft)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.MedicalServices,
                                    contentDescription = null,
                                    tint = ProfileBlueStrong,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(7.dp))
                                Text(
                                    text = "Conditions & Risks",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = ProfileBlueStrong,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (riskItems.isEmpty()) {
                                    "No organ flags or chronic conditions recorded"
                                } else {
                                    riskItems.joinToString(" · ")
                                },
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PatientHubPalette.NearBlack,
                            )
                        }
                    }
                }

                // 2. CARE WORKFLOW — Connected Vertical Progress Flow Rail
                Column(modifier = Modifier.fillMaxWidth()) {
                    ProfileSectionHeading(
                        title = "Care Workflow",
                        subtitle = "Complete each step to prepare safe handover",
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    val steps = listOf(
                        WorkflowStepData(
                            number = 1,
                            title = "Initial Meds & Intake",
                            subtitle = if (uiState.hasBaseline) {
                                "${uiState.baselineMedCount} home medicines saved"
                            } else {
                                "Scan strips, prescription, or voice note"
                            },
                            badge = if (uiState.hasBaseline) "Saved" else "Start",
                            isUnlocked = true,
                            isCompleted = uiState.hasBaseline,
                            panelTint = Color(0xD8EFF8F7),
                            illustrationResId = R.drawable.illus_intake,
                            onClick = onOpenIntake,
                        ),
                        WorkflowStepData(
                            number = 2,
                            title = "Doctor Voice Mode",
                            subtitle = if (uiState.isDoctorModeUnlocked) {
                                "Review conflicts & confirm ward orders"
                            } else {
                                "Add initial meds first to unlock"
                            },
                            badge = if (uiState.isDoctorModeUnlocked) {
                                if (uiState.hasDoctorReconciliation) "Reconciled" else "Ready"
                            } else {
                                "Locked"
                            },
                            isUnlocked = uiState.isDoctorModeUnlocked,
                            isCompleted = uiState.hasDoctorReconciliation,
                            panelTint = Color(0xD8F1F5FC),
                            illustrationResId = R.drawable.illus_doctor_voice,
                            onClick = {
                                if (uiState.isDoctorModeUnlocked) {
                                    onOpenDoctorVoiceMode()
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Save patient's initial meds first")
                                    }
                                }
                            },
                        ),
                        WorkflowStepData(
                            number = 3,
                            title = "Handover & Print Form",
                            subtitle = if (uiState.isHandoverUnlocked) {
                                "Generate NABH audit & care brochure PDF"
                            } else {
                                "Complete Doctor Voice Mode to unlock"
                            },
                            badge = if (uiState.isHandoverUnlocked) "Ready" else "Locked",
                            isUnlocked = uiState.isHandoverUnlocked,
                            isCompleted = false,
                            panelTint = Color(0xD8F4F7FA),
                            illustrationResId = R.drawable.illus_handover,
                            onClick = {
                                if (uiState.isHandoverUnlocked) {
                                    onOpenHandoverPrint()
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Complete Doctor Voice Mode first")
                                    }
                                }
                            },
                        ),
                    )

                    steps.forEachIndexed { idx, step ->
                        WorkflowRailItem(
                            step = step,
                            isLast = idx == steps.lastIndex,
                            backdrop = headerBackdrop,
                        )
                    }
                }

                // 3. SAVED VERSIONS — Timeline Map with Tap-to-Diff Sheet
                if (uiState.timeline.isNotEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ProfileSectionHeading(
                            title = "Saved Versions",
                            subtitle = "Tap any version to review changes",
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        val reversedTimeline = remember(uiState.timeline) {
                            uiState.timeline.reversed()
                        }

                        reversedTimeline.forEachIndexed { idx, entry ->
                            VersionTimelineItem(
                                entry = entry,
                                isLast = idx == reversedTimeline.lastIndex,
                                backdrop = headerBackdrop,
                                onClick = { selectedVersionForDiff = entry },
                            )
                        }
                    }
                }
            }

        // STICKY LIQUID GLASS TOP BAR (Dynamic Center Name Pill appears cleanly on scroll!)
        ProfileStickyGlassTopBar(
            patientName = patient?.fullNameOrAlias.orEmpty(),
            displayCode = patient?.displayCode ?: "NJ",
            showCenterName = showNameInHeader && patient != null,
            backdrop = headerBackdrop,
            onBack = onBack,
        )

        // Snackbar Host anchored cleanly at bottom
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
        )
    }

    // Slide-Up GitHub-Style Version Diff Sheet
    val diffEntry = selectedVersionForDiff
    if (diffEntry != null) {
        val prevEntry = remember(diffEntry, uiState.timeline) {
            uiState.timeline
                .filter { it.version.versionNumber < diffEntry.version.versionNumber }
                .maxByOrNull { it.version.versionNumber }
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedVersionForDiff = null },
            sheetState = sheetState,
            containerColor = PatientHubPalette.White,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            VersionDiffSheetContent(
                entry = diffEntry,
                previousEntry = prevEntry,
                onClose = { selectedVersionForDiff = null },
            )
        }
    }
}

@Composable
private fun ProfileAmbientGradientBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.verticalGradient(
                0.0f to Color(0xFFFAFBFD),
                0.45f to PatientHubPalette.White,
                0.78f to Color(0xFFF2F6FC),
                1.0f to Color(0xFFECF4F3),
            ),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SoftBlue.copy(alpha = 0.25f), Color.Transparent),
                center = Offset(w * 0.12f, h * 0.18f),
                radius = w * 0.72f,
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.12f, h * 0.18f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SageMint.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(w * 0.88f, h * 0.56f),
                radius = w * 0.76f,
            ),
            radius = w * 0.76f,
            center = Offset(w * 0.88f, h * 0.56f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SoftBlue.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(w * 0.22f, h * 0.90f),
                radius = w * 0.70f,
            ),
            radius = w * 0.70f,
            center = Offset(w * 0.22f, h * 0.90f),
        )
    }
}

@Composable
private fun ProfileStickyGlassTopBar(
    patientName: String,
    displayCode: String,
    showCenterName: Boolean,
    backdrop: LayerBackdrop,
    onBack: () -> Unit,
) {
    // Adaptive font size for long names inside the dynamic middle pill
    val adaptiveNameSize = remember(patientName) {
        when {
            patientName.length > 22 -> 12.5.sp
            patientName.length > 15 -> 13.5.sp
            else -> 14.5.sp
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xD8FAFBFD),
                        Color(0x88FAFBFD),
                        Color.Transparent,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Left: Circular Liquid Glass Back Button
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .nijoushLiquidGlass(
                        backdrop = backdrop,
                        shape = CircleShape,
                        tintColor = Color(0xBDFFFFFF),
                        blurRadius = 20.dp,
                        refractionHeight = 9.dp,
                        refractionAmount = 14.dp,
                        elevation = 4.dp,
                    )
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = PatientHubPalette.NearBlack,
                    modifier = Modifier.size(20.dp),
                )
            }

            // Middle: Dynamic Adaptive Patient Name Pill (appears once hero name scrolls away)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showCenterName,
                    enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.92f),
                    exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.92f),
                ) {
                    Box(
                        modifier = Modifier
                            .nijoushLiquidGlass(
                                backdrop = backdrop,
                                shape = RoundedCornerShape(50),
                                tintColor = Color(0xC8FFFFFF),
                                blurRadius = 20.dp,
                                refractionHeight = 8.dp,
                                refractionAmount = 14.dp,
                                elevation = 4.dp,
                            )
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = patientName,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = adaptiveNameSize,
                            letterSpacing = (-0.2).sp,
                            color = PatientHubPalette.NearBlack,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Right: Patient ID Pill (Rethink Sans, zero monospace)
            Box(
                modifier = Modifier
                    .nijoushLiquidGlass(
                        backdrop = backdrop,
                        shape = RoundedCornerShape(50),
                        tintColor = PatientHubPalette.GlassBlueFill,
                        blurRadius = 18.dp,
                        refractionHeight = 7.dp,
                        refractionAmount = 12.dp,
                        elevation = 3.dp,
                    )
                    .padding(horizontal = 13.dp, vertical = 10.dp),
            ) {
                Text(
                    text = displayCode,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = PatientHubPalette.NearBlack,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun IdentityMiniStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 11.5.sp,
            color = PatientHubPalette.InkMuted,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.5.sp,
            color = PatientHubPalette.NearBlack,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProfileSectionHeading(
    title: String,
    subtitle: String,
) {
    Column(modifier = Modifier.padding(horizontal = 2.dp)) {
        Text(
            text = title,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 19.sp,
            letterSpacing = (-0.3).sp,
            color = PatientHubPalette.NearBlack,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            color = PatientHubPalette.InkSecondary,
        )
    }
}

private data class WorkflowStepData(
    val number: Int,
    val title: String,
    val subtitle: String,
    val badge: String,
    val isUnlocked: Boolean,
    val isCompleted: Boolean,
    val panelTint: Color,
    val illustrationResId: Int,
    val onClick: () -> Unit,
)

@Composable
private fun WorkflowRailItem(
    step: WorkflowStepData,
    isLast: Boolean,
    backdrop: LayerBackdrop,
) {
    val nodeBg = when {
        step.isCompleted -> PatientHubPalette.SageMint
        step.isUnlocked -> PatientHubPalette.SoftBlue
        else -> ConnectorMuted
    }
    val connectorColor = if (step.isCompleted) PatientHubPalette.SageMint else ConnectorMuted

    val badgeBg = when {
        step.isCompleted -> ProfileSageTint
        step.isUnlocked -> ProfileBlueTint
        else -> Color(0xFFEEF1F5)
    }
    val badgeInk = when {
        step.isCompleted -> PatientHubPalette.SageDeep
        step.isUnlocked -> ProfileBlueStrong
        else -> PatientHubPalette.InkMuted
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        // Left progress rail column
        Column(
            modifier = Modifier
                .width(30.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(22.dp))
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(nodeBg),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    step.isCompleted -> Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = PatientHubPalette.White,
                        modifier = Modifier.size(14.dp),
                    )
                    !step.isUnlocked -> Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = PatientHubPalette.InkMuted,
                        modifier = Modifier.size(12.dp),
                    )
                    else -> Text(
                        text = step.number.toString(),
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = PatientHubPalette.White,
                    )
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(connectorColor),
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Right soft glass workflow panel
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 0.dp else 14.dp)
                .nijoushLiquidGlass(
                    backdrop = backdrop,
                    shape = RoundedCornerShape(22.dp),
                    tintColor = if (step.isUnlocked) step.panelTint.copy(alpha = 0.72f) else Color(0x9EF5F7FA),
                    blurRadius = 18.dp,
                    refractionHeight = 9.dp,
                    refractionAmount = 15.dp,
                    elevation = if (step.isUnlocked) 4.dp else 1.dp,
                )
                .clickable(onClick = step.onClick)
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp)
                .alpha(if (step.isUnlocked) 1f else 0.58f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(badgeBg)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (step.isUnlocked && !step.isCompleted && step.number == 3) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(PatientHubPalette.WarmGold),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                            }
                            Text(
                                text = step.badge,
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.sp,
                                color = badgeInk,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(7.dp))
                Text(
                    text = step.title,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    letterSpacing = (-0.25).sp,
                    color = PatientHubPalette.NearBlack,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = step.subtitle,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = PatientHubPalette.InkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .size(66.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(PatientHubPalette.White.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = step.illustrationResId),
                    contentDescription = step.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun VersionTimelineItem(
    entry: PatientTimelineEntry,
    isLast: Boolean,
    backdrop: LayerBackdrop,
    onClick: () -> Unit,
) {
    val v = entry.version
    val isFinal = v.status == VersionStatus.SIGNED_FINAL || v.status == VersionStatus.CONFIRMED
    val nodeColor = if (isFinal) PatientHubPalette.SageMint else PatientHubPalette.SoftBlue
    val pillBg = if (isFinal) ProfileSageTint else ProfileBlueTint
    val pillInk = if (isFinal) PatientHubPalette.SageDeep else ProfileBlueStrong

    val typeTitle = when (v.versionType) {
        VersionType.HOME_BASELINE -> "Home Baseline"
        VersionType.DOCTOR_VOICE_ORDER -> "Doctor Order"
        VersionType.PRESCRIPTION_UPDATE -> "Prescription Update"
        VersionType.FINAL_HANDOVER -> "Final Handover"
    }
    val statusLabel = when (v.status) {
        VersionStatus.SIGNED_FINAL -> "Signed"
        VersionStatus.CONFIRMED -> "Confirmed"
        VersionStatus.DRAFT -> "Draft"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        // Vertical timeline map dot + line
        Column(
            modifier = Modifier
                .width(24.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(22.dp))
            Box(
                modifier = Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(nodeColor),
            )
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(ConnectorMuted),
                )
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Row(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 0.dp else 10.dp)
                .nijoushLiquidGlass(
                    backdrop = backdrop,
                    shape = RoundedCornerShape(20.dp),
                    tintColor = Color(0xA4FFFFFF),
                    blurRadius = 16.dp,
                    refractionHeight = 8.dp,
                    refractionAmount = 14.dp,
                    elevation = 3.dp,
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "v${v.versionNumber} · $typeTitle",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = PatientHubPalette.NearBlack,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${entry.items.size} meds · ${v.clinicianName}",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    color = PatientHubPalette.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(pillBg)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = statusLabel,
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.5.sp,
                        color = pillInk,
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "View diff",
                    tint = PatientHubPalette.InkMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
private fun VersionDiffSheetContent(
    entry: PatientTimelineEntry,
    previousEntry: PatientTimelineEntry?,
    onClose: () -> Unit,
) {
    val v = entry.version
    val timeLabel = remember(v.signedAt, v.createdAt) {
        SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(v.signedAt ?: v.createdAt))
    }

    val prevBrands = remember(previousEntry) {
        previousEntry?.items?.associateBy { it.brandName.lowercase(Locale.US) }.orEmpty()
    }

    val added = remember(entry, previousEntry) {
        entry.items.filter { item ->
            item.clinicalStatus == MedicationClinicalStatus.NEW ||
                (previousEntry != null && item.brandName.lowercase(Locale.US) !in prevBrands)
        }
    }
    val stopped = remember(entry) {
        entry.items.filter { it.clinicalStatus == MedicationClinicalStatus.STOPPED }
    }
    val held = remember(entry) {
        entry.items.filter { it.clinicalStatus == MedicationClinicalStatus.HELD }
    }
    val unchangedCount = remember(entry, added, stopped, held) {
        (entry.items.size - added.size - stopped.size - held.size).coerceAtLeast(0)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Version v${v.versionNumber} Changes",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.3).sp,
                    color = PatientHubPalette.NearBlack,
                )
                Text(
                    text = "${v.clinicianName} · $timeLabel",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    color = PatientHubPalette.InkSecondary,
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(ProfileSurfaceSoft)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close",
                    tint = PatientHubPalette.NearBlack,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Concise GitHub-style summary counters
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (added.isNotEmpty()) {
                DiffCountPill("+${added.size} added", ProfileSageTint, PatientHubPalette.SageDeep)
            }
            if (stopped.isNotEmpty()) {
                DiffCountPill("-${stopped.size} stopped", ProfileDiffRemovedBg, ProfileDiffRemovedInk)
            }
            if (held.isNotEmpty()) {
                DiffCountPill("${held.size} held", PatientHubPalette.WarmGoldWash, PatientHubPalette.WarmGoldDeep)
            }
            if (unchangedCount > 0) {
                DiffCountPill("$unchangedCount unchanged", ProfileSurfaceSoft, PatientHubPalette.InkSecondary)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            added.forEach { item ->
                DiffLineRow(
                    icon = Icons.Rounded.Add,
                    bg = ProfileSageTint,
                    ink = PatientHubPalette.SageDeep,
                    title = item.brandName,
                    detail = item.frequencyCode.ifBlank { "Scheduled" },
                )
            }
            stopped.forEach { item ->
                DiffLineRow(
                    icon = Icons.Rounded.Remove,
                    bg = ProfileDiffRemovedBg,
                    ink = ProfileDiffRemovedInk,
                    title = item.brandName,
                    detail = item.changeReason?.takeIf { it.isNotBlank() } ?: "Stopped",
                )
            }
            held.forEach { item ->
                DiffLineRow(
                    icon = Icons.Rounded.Pause,
                    bg = PatientHubPalette.WarmGoldWash,
                    ink = PatientHubPalette.WarmGoldDeep,
                    title = item.brandName,
                    detail = item.changeReason?.takeIf { it.isNotBlank() } ?: "On hold",
                )
            }
            if (added.isEmpty() && stopped.isEmpty() && held.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ProfileSurfaceSoft)
                        .padding(14.dp),
                ) {
                    Text(
                        text = if (previousEntry == null) {
                            "Baseline captured with ${entry.items.size} home medicines."
                        } else {
                            "No brand additions or stops compared to v${previousEntry.version.versionNumber}."
                        },
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        color = PatientHubPalette.InkSecondary,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(PatientHubPalette.NearBlack)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Close",
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                color = PatientHubPalette.White,
            )
        }
    }
}

@Composable
private fun DiffCountPill(
    label: String,
    bg: Color,
    ink: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            color = ink,
        )
    }
}

@Composable
private fun DiffLineRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    bg: Color,
    ink: Color,
    title: String,
    detail: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = PatientHubPalette.NearBlack,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
