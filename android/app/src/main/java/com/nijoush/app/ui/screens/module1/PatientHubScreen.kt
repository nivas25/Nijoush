package com.nijoush.app.ui.screens.module1

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.nijoush.app.R
import com.nijoush.app.data.model.OfflineModelManager
import com.nijoush.app.data.perf.EdgePerformanceMonitor
import com.nijoush.app.domain.model.PatientHubSummary
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.ui.theme.PlusJakartaSansFamily
import com.nijoush.app.ui.theme.RethinkSansFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatientHubScreen(
    uiState: Module1UiState,
    onSearchQueryChange: (String) -> Unit,
    onPatientClick: (PatientHubSummary) -> Unit,
    onAddNewPatientClick: () -> Unit,
    onArchivePatient: (String) -> Unit,
    modelManager: OfflineModelManager,
    performanceMonitor: EdgePerformanceMonitor,
    onLoadDemoCase: () -> Unit,
    onClearAllPatients: () -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    val filteredPatients = remember(uiState.patients, uiState.searchQuery) {
        Module1ViewModel.filterPatients(uiState.patients, uiState.searchQuery)
    }
    val reconciledCount = remember(uiState.patients) {
        uiState.patients.count { it.isReconciledOrReady() }
    }
    val needsReviewCount = remember(uiState.patients, reconciledCount) {
        (uiState.patients.size - reconciledCount).coerceAtLeast(0)
    }

    var actionSheetPatient by remember { mutableStateOf<PatientHubSummary?>(null) }
    var confirmArchiveMode by remember { mutableStateOf(false) }
    var showCompliance by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Resolution-independent coded ambient gradient sampled by Kyant0/AndroidLiquidGlass
        NijoushAmbientBackground(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop),
        )

        // 2. Main Vertical Flow with grounded bottom ward summary strip
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 18.dp,
                    bottom = 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                // Header Section (solid, crisp typography — no glass clutter)
                item {
                    HubHeaderSection(
                        totalActive = uiState.patients.size,
                        onOpenCompliance = { showCompliance = true },
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                }

                // Prominent "Add New Patient" Liquid Glass Hero Card
                item {
                    AddNewPatientGlassCard(
                        backdrop = backdrop,
                        onClick = onAddNewPatientClick,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Subtle Liquid Glass Search Field
                item {
                    HubSearchGlassBar(
                        query = uiState.searchQuery,
                        backdrop = backdrop,
                        onQueryChange = onSearchQueryChange,
                    )
                    Spacer(modifier = Modifier.height(26.dp))
                }

                // Active Patients Section Header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Active Patients",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                letterSpacing = (-0.2).sp,
                                color = PatientHubPalette.NearBlack,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(PatientHubPalette.SoftBlueTint)
                                    .padding(horizontal = 9.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = filteredPatients.size.toString(),
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = PatientHubPalette.NearBlack,
                                )
                            }
                        }

                        if (filteredPatients.isNotEmpty()) {
                            Text(
                                text = "Hold row for options",
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 12.sp,
                                color = PatientHubPalette.InkMuted,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Empty State OR Unique Asymmetric Flowing Glass Patient Rows
                if (filteredPatients.isEmpty() && !uiState.isLoading) {
                    item {
                        HubEmptyStatePanel(
                            isSearchActive = uiState.searchQuery.isNotEmpty(),
                            backdrop = backdrop,
                            onAction = {
                                if (uiState.searchQuery.isNotEmpty()) {
                                    onSearchQueryChange("")
                                } else {
                                    onAddNewPatientClick()
                                }
                            },
                        )
                    }
                } else {
                    itemsIndexed(
                        items = filteredPatients,
                        key = { _, item -> item.patient.patientId },
                    ) { index, summary ->
                        FlowingGlassPatientRow(
                            index = index,
                            summary = summary,
                            backdrop = backdrop,
                            onClick = { onPatientClick(summary) },
                            onLongClick = {
                                confirmArchiveMode = false
                                actionSheetPatient = summary
                            },
                        )
                        if (index < filteredPatients.lastIndex) {
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            }

            // Grounded Bottom Ward Summary Strip (eliminates empty space at bottom)
            WardSummaryFooterStrip(
                totalCount = uiState.patients.size,
                reconciledCount = reconciledCount,
                reviewCount = needsReviewCount,
            )
        }
    }

    if (showCompliance) {
        ClinicalComplianceSheet(
            modelManager = modelManager,
            performanceMonitor = performanceMonitor,
            notice = uiState.complianceNotice,
            onDismiss = { showCompliance = false },
            onLoadDemoCase = onLoadDemoCase,
            onClearAllPatients = onClearAllPatients,
        )
    }

    // Long-Press Quick Ward Action Bottom Sheet
    val selected = actionSheetPatient
    if (selected != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                actionSheetPatient = null
                confirmArchiveMode = false
            },
            sheetState = sheetState,
            containerColor = PatientHubPalette.White,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp),
            ) {
                Text(
                    text = selected.patient.fullNameOrAlias,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 21.sp,
                    letterSpacing = (-0.3).sp,
                    color = PatientHubPalette.NearBlack,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append("${selected.patient.ageYears} yrs")
                        selected.patient.bedOrUhid?.takeIf { it.isNotBlank() }?.let {
                            append(" · ")
                            append(it)
                        }
                        append(" · ${selected.patient.displayCode}")
                    },
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.5.sp,
                    color = PatientHubPalette.InkSecondary,
                )

                Spacer(modifier = Modifier.height(20.dp))

                if (!confirmArchiveMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(PatientHubPalette.SageSoft)
                            .clickable {
                                val target = selected
                                actionSheetPatient = null
                                onPatientClick(target)
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = PatientHubPalette.SageDeep,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Open Patient Workspace",
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = PatientHubPalette.NearBlack,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(PatientHubPalette.WarmGoldWash)
                            .clickable { confirmArchiveMode = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = PatientHubPalette.WarmGoldDeep,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Archive Patient",
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = PatientHubPalette.WarmGoldDeep,
                        )
                    }
                } else {
                    Text(
                        text = "Remove ${selected.patient.fullNameOrAlias} from the active ward list?",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.sp,
                        color = PatientHubPalette.InkSecondary,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(PatientHubPalette.SoftBlueTint)
                                .clickable { confirmArchiveMode = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Cancel",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PatientHubPalette.NearBlack,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(PatientHubPalette.NearBlack)
                                .clickable {
                                    val id = selected.patient.patientId
                                    actionSheetPatient = null
                                    confirmArchiveMode = false
                                    onArchivePatient(id)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Archive",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PatientHubPalette.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubAmbientGradientBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Base calm warm-white fading gently into whisper soft blue & sage at the bottom
        drawRect(
            brush = Brush.verticalGradient(
                0.0f to PatientHubPalette.WarmWhite,
                0.38f to PatientHubPalette.White,
                0.76f to Color(0xFFF3F6FC),
                1.0f to Color(0xFFECF4F3),
            ),
        )

        // Subtle warm beige/gold daylight wash behind upper-right hero area
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PatientHubPalette.WarmGold.copy(alpha = 0.10f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.88f, h * 0.16f),
                radius = w * 0.75f,
            ),
            radius = w * 0.75f,
            center = Offset(w * 0.88f, h * 0.16f),
        )

        // Soft periwinkle blue optical refraction orb mid-left behind search & upper patient rows
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PatientHubPalette.SoftBlue.copy(alpha = 0.28f),
                    PatientHubPalette.SoftBlue.copy(alpha = 0.08f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.14f, h * 0.50f),
                radius = w * 0.78f,
            ),
            radius = w * 0.78f,
            center = Offset(w * 0.14f, h * 0.50f),
        )

        // Gentle sage/mint calm mist lower-right behind lower patient rows & footer
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PatientHubPalette.SageMint.copy(alpha = 0.26f),
                    PatientHubPalette.SageMint.copy(alpha = 0.07f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.86f, h * 0.84f),
                radius = w * 0.82f,
            ),
            radius = w * 0.82f,
            center = Offset(w * 0.86f, h * 0.84f),
        )

        // Secondary whisper blue halo bottom-left for balanced Liquid Glass refraction depth
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PatientHubPalette.SoftBlue.copy(alpha = 0.20f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.18f, h * 0.94f),
                radius = w * 0.65f,
            ),
            radius = w * 0.65f,
            center = Offset(w * 0.18f, h * 0.94f),
        )
    }
}

@Composable
private fun HubHeaderSection(
    totalActive: Int,
    onOpenCompliance: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.nijoush_swan_logo),
                    contentDescription = "Nijoush logo",
                    modifier = Modifier.size(26.dp),
                    contentScale = ContentScale.Fit,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Nijoush",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                    letterSpacing = (-0.2).sp,
                    color = PatientHubPalette.InkSecondary,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenCompliance),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Clinical, privacy, and model information",
                        tint = PatientHubPalette.InkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PatientHubPalette.SageSoft)
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(PatientHubPalette.SageDeep),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "$totalActive on ward",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    color = PatientHubPalette.SageDeep,
                )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Patient Hub",
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 31.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.8).sp,
            color = PatientHubPalette.NearBlack,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "Calm, ground-truth medication reconciliation",
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.5.sp,
            color = PatientHubPalette.InkSecondary,
        )
    }
}

@Composable
private fun AddNewPatientGlassCard(
    backdrop: LayerBackdrop,
    onClick: () -> Unit,
) {
    val cardShape = RoundedCornerShape(24.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(164.dp)
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = cardShape,
                tintColor = Color(0xCCFFFFFF),
                blurRadius = 22.dp,
                refractionHeight = 12.dp,
                refractionAmount = 22.dp,
                elevation = 8.dp,
            )
            .clickable(onClick = onClick),
    ) {
        // Right-aligned calm editorial illustration blending cleanly into the card
        Image(
            painter = painterResource(id = R.drawable.illus_add_patient_calm),
            contentDescription = "Add new patient",
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopEnd,
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.56f)
                .align(Alignment.CenterEnd),
        )

        // Seamless horizontal fade mask so the left text area sits over soft pure frosted glass
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color(0xF5FFFFFF),
                        0.48f to Color(0xEBFFFFFF),
                        0.66f to Color(0x66FFFFFF),
                        1.0f to Color.Transparent,
                    ),
                ),
        )

        // Left content stack
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.64f)
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Add New Patient",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 21.sp,
                    letterSpacing = (-0.4).sp,
                    color = PatientHubPalette.NearBlack,
                )
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = "Begin bedside intake and allergy profile",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = PatientHubPalette.InkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Primary Accent CTA Button — Warm Beige/Gold (#B28B6A)
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PatientHubPalette.WarmGold)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = PatientHubPalette.White,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "New Patient",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.5.sp,
                    color = PatientHubPalette.White,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = PatientHubPalette.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun HubSearchGlassBar(
    query: String,
    backdrop: LayerBackdrop,
    onQueryChange: (String) -> Unit,
) {
    val searchShape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = searchShape,
                tintColor = Color(0xAFFFFFFF),
                blurRadius = 18.dp,
                refractionHeight = 8.dp,
                refractionAmount = 14.dp,
                elevation = 4.dp,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = "Search",
            tint = PatientHubPalette.InkMuted,
            modifier = Modifier.size(19.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = "Search patient name, bed, or ID",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 14.5.sp,
                    color = PatientHubPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.5.sp,
                    color = PatientHubPalette.NearBlack,
                ),
                cursorBrush = SolidColor(PatientHubPalette.WarmGold),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear search",
                    tint = PatientHubPalette.InkSecondary,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

/**
 * Unique flowing asymmetric glass panel list item.
 * Alternates subtle corner symmetry (24/12 vs 12/24) and tint (white pearl vs whisper soft blue)
 * so rows feel cohesive and architectural rather than standard boxed Material cards.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FlowingGlassPatientRow(
    index: Int,
    summary: PatientHubSummary,
    backdrop: LayerBackdrop,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val p = summary.patient
    val isEven = index % 2 == 0
    val rowShape = if (isEven) {
        RoundedCornerShape(topStart = 24.dp, topEnd = 12.dp, bottomStart = 12.dp, bottomEnd = 24.dp)
    } else {
        RoundedCornerShape(topStart = 12.dp, topEnd = 24.dp, bottomStart = 24.dp, bottomEnd = 12.dp)
    }
    val glassTint = if (isEven) PatientHubPalette.GlassWhiteFill else PatientHubPalette.GlassBlueFill

    val isPositive = summary.isReconciledOrReady()
    val accentColor = if (isPositive) PatientHubPalette.SageMint else PatientHubPalette.WarmGold
    val badgeBg = if (isPositive) PatientHubPalette.SageSoft else PatientHubPalette.WarmGoldSoft
    val badgeInk = if (isPositive) PatientHubPalette.SageDeep else PatientHubPalette.WarmGoldDeep

    val statusLabel = remember(summary.latestVersion, summary.workflowStepsCompleted) {
        val v = summary.latestVersion
        when {
            v == null -> "Intake"
            summary.workflowStepsCompleted >= 3 -> "Handover"
            summary.workflowStepsCompleted == 2 ||
                v.versionType == VersionType.DOCTOR_VOICE_ORDER ||
                v.versionType == VersionType.PRESCRIPTION_UPDATE ||
                v.status == VersionStatus.SIGNED_FINAL -> "Reconciled"
            else -> "In review"
        }
    }

    val bedOrInitial = remember(p.bedOrUhid, p.fullNameOrAlias) {
        formatShortBedOrInitials(p.bedOrUhid, p.fullNameOrAlias)
    }

    val metaLine = remember(p.ageYears, p.bedOrUhid, summary.latestVersionMedCount, summary.latestVersion) {
        buildString {
            append("${p.ageYears} yrs")
            p.bedOrUhid?.takeIf { it.isNotBlank() }?.let {
                append(" · ")
                append(it)
            }
            if (summary.latestVersion != null && summary.latestVersionMedCount > 0) {
                append(" · ${summary.latestVersionMedCount} meds")
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = rowShape,
                tintColor = glassTint,
                blurRadius = 18.dp,
                refractionHeight = 9.dp,
                refractionAmount = 16.dp,
                elevation = 4.dp,
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(start = 10.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Slim vertical leading status bar
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(50))
                .background(accentColor),
        )

        Spacer(modifier = Modifier.width(12.dp))

        // Clean tonal bed/monogram chip (no monospace, no border)
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isEven) PatientHubPalette.SoftBlueTint else PatientHubPalette.White.copy(alpha = 0.72f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = bedOrInitial,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
                color = PatientHubPalette.NearBlack,
                maxLines = 1,
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        // Primary Patient Name + Calm Single Metadata Line
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = p.fullNameOrAlias,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.5.sp,
                letterSpacing = (-0.2).sp,
                color = PatientHubPalette.NearBlack,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = metaLine,
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                color = PatientHubPalette.InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Refined Status Pill + Subtle Chevron
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(badgeBg)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = statusLabel,
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.5.sp,
                        color = badgeInk,
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = PatientHubPalette.InkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun HubEmptyStatePanel(
    isSearchActive: Boolean,
    backdrop: LayerBackdrop,
    onAction: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = shape,
                tintColor = PatientHubPalette.GlassWhiteFill,
                elevation = 2.dp,
            )
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(PatientHubPalette.SoftBlueTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isSearchActive) Icons.Rounded.Search else Icons.Rounded.Add,
                contentDescription = null,
                tint = PatientHubPalette.NearBlack,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = if (isSearchActive) "No matching patients" else "Your ward list is calm",
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 17.sp,
            color = PatientHubPalette.NearBlack,
        )
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = if (isSearchActive) {
                "Try searching another name, bed number, or code"
            } else {
                "Add a patient above to start medication reconciliation"
            },
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.5.sp,
            color = PatientHubPalette.InkSecondary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(PatientHubPalette.WarmGold)
                .clickable(onClick = onAction)
                .padding(horizontal = 18.dp, vertical = 9.dp),
        ) {
            Text(
                text = if (isSearchActive) "Clear search" else "Add New Patient",
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.5.sp,
                color = PatientHubPalette.White,
            )
        }
    }
}

@Composable
private fun WardSummaryFooterStrip(
    totalCount: Int,
    reconciledCount: Int,
    reviewCount: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        PatientHubPalette.White.copy(alpha = 0.65f),
                    ),
                ),
            )
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FooterMetricDot(
                color = PatientHubPalette.SageMint,
                label = "$reconciledCount ready",
            )
            FooterMetricDot(
                color = PatientHubPalette.WarmGold,
                label = "$reviewCount pending",
            )
        }

        Text(
            text = if (totalCount == 1) "Offline · 1 record" else "Offline · $totalCount records",
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            color = PatientHubPalette.InkMuted,
        )
    }
}

@Composable
private fun FooterMetricDot(
    color: Color,
    label: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.5.sp,
            color = PatientHubPalette.InkSecondary,
        )
    }
}

private fun PatientHubSummary.isReconciledOrReady(): Boolean {
    val v = latestVersion ?: return false
    return workflowStepsCompleted >= 2 ||
        v.versionType == VersionType.DOCTOR_VOICE_ORDER ||
        v.versionType == VersionType.PRESCRIPTION_UPDATE ||
        v.status == VersionStatus.SIGNED_FINAL
}

private fun formatShortBedOrInitials(bedOrUhid: String?, fullName: String): String {
    val bed = bedOrUhid?.trim().orEmpty()
    if (bed.isNotEmpty()) {
        val bedMatch = Regex("(?i)^bed[-\\s_]*([A-Za-z0-9]+)$").find(bed)
        if (bedMatch != null) {
            return bedMatch.groupValues[1].take(3).uppercase()
        }
        return bed.take(3).uppercase()
    }
    val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase()
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> "PT"
    }
}
