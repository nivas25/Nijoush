package com.nijoush.app.ui.screens.module1

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.nijoush.app.data.local.patient.entity.PatientEntity
import com.nijoush.app.ui.theme.RethinkSansFamily

private val InputSurface = Color(0xFFF3F5F9)
private val SoftBlueCardWash = Color(0xFFEDF2FA)
private val RiskGoldSoft = Color(0x1AB28B6A)
private val RiskAlertSoft = Color(0xFFFDF3F1)
private val RiskAlertInk = Color(0xFF9C4E3C)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AddPatientScreen(
    uiState: Module1UiState,
    onCheckDuplicate: (bed: String, name: String, age: String, sex: String) -> Unit,
    onOpenExistingPatient: (PatientEntity) -> Unit,
    onSavePatient: (
        fullName: String,
        bedOrUhid: String,
        ageText: String,
        sexCode: String,
        allergies: List<CustomAllergyDraft>,
        hasCkd: Boolean,
        egfrText: String,
        hasLiverDisease: Boolean,
        isPregnant: Boolean,
        otherConditions: List<String>,
        allowSoftDuplicate: Boolean,
    ) -> Unit,
    onCancel: () -> Unit,
) {
    val headerBackdrop = rememberLayerBackdrop()

    var fullName by remember { mutableStateOf("") }
    var bedOrUhid by remember { mutableStateOf("") }
    var ageText by remember { mutableStateOf("") }
    var sexCode by remember { mutableStateOf("M") }

    val presetAllergies = listOf("Penicillin", "Sulfa", "NSAIDs", "Cephalosporins")
    var selectedAllergies by remember {
        mutableStateOf(listOf(CustomAllergyDraft("Penicillin")))
    }
    var showCustomAllergyInput by remember { mutableStateOf(false) }
    var customAllergyText by remember { mutableStateOf("") }
    var customReactionText by remember { mutableStateOf("") }

    var hasCkd by remember { mutableStateOf(false) }
    var egfrText by remember { mutableStateOf("48") }
    var hasLiverDisease by remember { mutableStateOf(false) }
    var isPregnant by remember { mutableStateOf(false) }

    val presetConditions = listOf("Diabetes", "Hypertension", "Asthma")
    var selectedConditions by remember { mutableStateOf(emptyList<String>()) }
    var customConditionText by remember { mutableStateOf("") }

    var showConfirmSheet by remember { mutableStateOf(false) }

    val saveInteraction = remember { MutableInteractionSource() }
    val savePressed by saveInteraction.collectIsPressedAsState()
    val saveScale by animateFloatAsState(
        targetValue = if (savePressed) 0.97f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "save_press_scale",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Single flat shared Patient Hub ambient gradient layer (zero nested double RenderNode overhead!)
        NijoushAmbientBackground(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(headerBackdrop),
        )

        // Scrollable spacious 4-section form
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 84.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
                // SECTION 1: PATIENT IDENTITY
                FormSectionGlassCard(
                    icon = Icons.Rounded.Badge,
                    iconTint = PatientHubPalette.WarmGoldDeep,
                    iconBg = PatientHubPalette.WarmGoldSoft,
                    title = "Patient Identity",
                    subtitle = "Basic ward identification",
                    backdrop = headerBackdrop,
                ) {
                    CalmTextField(
                        label = "Full Name or Alias",
                        value = fullName,
                        placeholder = "e.g. Ramesh K.",
                        onValueChange = {
                            fullName = it
                            onCheckDuplicate(bedOrUhid, it, ageText, sexCode)
                        },
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CalmTextField(
                            label = "Bed / UHID",
                            value = bedOrUhid,
                            placeholder = "Bed-14",
                            modifier = Modifier.weight(1.3f),
                            onValueChange = {
                                bedOrUhid = it
                                onCheckDuplicate(it, fullName, ageText, sexCode)
                            },
                        )
                        CalmTextField(
                            label = "Age (yrs)",
                            value = ageText,
                            placeholder = "68",
                            keyboardType = KeyboardType.Number,
                            modifier = Modifier.weight(0.7f),
                            onValueChange = {
                                ageText = it.filter { ch -> ch.isDigit() }.take(3)
                                onCheckDuplicate(bedOrUhid, fullName, ageText, sexCode)
                            },
                        )
                    }

                    // Duplicate match inline banner
                    uiState.duplicateMatch?.let { match ->
                        Spacer(modifier = Modifier.height(14.dp))
                        val bedPart = match.bedOrUhid?.takeIf { it.isNotBlank() }?.let { "$it · " } ?: ""
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(PatientHubPalette.WarmGoldWash)
                                .padding(14.dp),
                        ) {
                            Text(
                                text = "Possible match: $bedPart${match.fullNameOrAlias} (${match.ageYears}${match.sex})",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.5.sp,
                                color = PatientHubPalette.WarmGoldDeep,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(PatientHubPalette.WarmGold)
                                        .clickable { onOpenExistingPatient(match) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = "Open existing",
                                        fontFamily = RethinkSansFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.5.sp,
                                        color = PatientHubPalette.White,
                                    )
                                }
                                if (!uiState.isHardDuplicate) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(PatientHubPalette.White)
                                            .clickable {
                                                onSavePatient(
                                                    fullName,
                                                    bedOrUhid,
                                                    ageText,
                                                    sexCode,
                                                    selectedAllergies,
                                                    hasCkd,
                                                    egfrText,
                                                    hasLiverDisease,
                                                    isPregnant,
                                                    selectedConditions,
                                                    true,
                                                )
                                            }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = "Save anyway",
                                            fontFamily = RethinkSansFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.5.sp,
                                            color = PatientHubPalette.WarmGoldDeep,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Sex",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = PatientHubPalette.InkSecondary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                            .background(InputSurface)
                            .padding(4.dp),
                    ) {
                        listOf("M" to "Male", "F" to "Female", "O" to "Other").forEach { (code, label) ->
                            val selected = sexCode == code
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) PatientHubPalette.WarmGold else Color.Transparent)
                                    .clickable {
                                        sexCode = code
                                        if (code == "M") isPregnant = false
                                        onCheckDuplicate(bedOrUhid, fullName, ageText, code)
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = if (selected) PatientHubPalette.White else PatientHubPalette.NearBlack,
                                )
                            }
                        }
                    }
                }

                // SECTION 2: KNOWN DRUG ALLERGIES
                FormSectionGlassCard(
                    icon = Icons.Rounded.Shield,
                    iconTint = RiskAlertInk,
                    iconBg = RiskAlertSoft,
                    title = "Known Drug Allergies",
                    subtitle = "Checked automatically during reconciliation",
                    backdrop = headerBackdrop,
                ) {
                    val selectedNames = selectedAllergies.map { it.substance }.toSet()
                    val customSelected = selectedAllergies.filter { it.substance !in presetAllergies }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        presetAllergies.forEach { allergy ->
                            val active = allergy in selectedNames
                            SoftSelectableChip(
                                label = allergy,
                                active = active,
                                activeBg = RiskGoldSoft,
                                activeInk = PatientHubPalette.WarmGoldDeep,
                                removable = false,
                                onClick = {
                                    selectedAllergies = if (active) {
                                        selectedAllergies.filterNot { it.substance == allergy }
                                    } else {
                                        selectedAllergies + CustomAllergyDraft(allergy)
                                    }
                                },
                            )
                        }

                        customSelected.forEach { custom ->
                            val label = if (custom.reaction != "Documented at intake" && custom.reaction.isNotBlank()) {
                                "${custom.substance} · ${custom.reaction}"
                            } else {
                                custom.substance
                            }
                            SoftSelectableChip(
                                label = label,
                                active = true,
                                activeBg = RiskGoldSoft,
                                activeInk = PatientHubPalette.WarmGoldDeep,
                                removable = true,
                                onClick = {
                                    selectedAllergies = selectedAllergies.filterNot {
                                        it.substance.equals(custom.substance, ignoreCase = true)
                                    }
                                },
                            )
                        }

                        // + Custom soft glass pill
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SoftBlueCardWash)
                                .clickable { showCustomAllergyInput = !showCustomAllergyInput }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = PatientHubPalette.NearBlack,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Custom",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.5.sp,
                                color = PatientHubPalette.NearBlack,
                            )
                        }
                    }

                    AnimatedVisibility(visible = showCustomAllergyInput) {
                        Column(
                            modifier = Modifier
                                .padding(top = 14.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(InputSurface.copy(alpha = 0.72f))
                                .padding(14.dp),
                        ) {
                            CalmTextField(
                                label = "Drug or Substance",
                                value = customAllergyText,
                                placeholder = "e.g. Fluoroquinolones",
                                surfaceColor = PatientHubPalette.White,
                                onValueChange = { customAllergyText = it },
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            IntegratedAddInput(
                                value = customReactionText,
                                placeholder = "Reaction (optional, e.g. Rash)",
                                addLabel = "Add",
                                surfaceColor = PatientHubPalette.White,
                                onValueChange = { customReactionText = it },
                                onAdd = {
                                    val substance = customAllergyText.trim()
                                    if (substance.isNotEmpty()) {
                                        val reaction = customReactionText.trim().ifEmpty { "Documented at intake" }
                                        selectedAllergies = selectedAllergies
                                            .filterNot { it.substance.equals(substance, ignoreCase = true) } +
                                            CustomAllergyDraft(substance, reaction)
                                        customAllergyText = ""
                                        customReactionText = ""
                                        showCustomAllergyInput = false
                                    }
                                },
                            )
                        }
                    }
                }

                // SECTION 3: ORGAN & RISK FLAGS
                FormSectionGlassCard(
                    icon = Icons.Rounded.MedicalServices,
                    iconTint = PatientHubPalette.SageDeep,
                    iconBg = PatientHubPalette.SageSoft,
                    title = "Organ & Risk Flags",
                    subtitle = "Guides renal, hepatic & safety dosing limits",
                    backdrop = headerBackdrop,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OrganRiskCardRow(
                            icon = Icons.Rounded.WaterDrop,
                            title = "CKD (Kidney)",
                            purpose = "Affects medication dosing & NSAID safety",
                            checked = hasCkd,
                            onCheckedChange = { hasCkd = it },
                            expandedContent = {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "Latest eGFR value",
                                        fontFamily = RethinkSansFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        color = PatientHubPalette.WarmGoldDeep,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(PatientHubPalette.White)
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                    ) {
                                        BasicTextField(
                                            value = egfrText,
                                            onValueChange = {
                                                egfrText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5)
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            textStyle = TextStyle(
                                                fontFamily = RethinkSansFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 15.sp,
                                                color = PatientHubPalette.NearBlack,
                                            ),
                                            cursorBrush = SolidColor(PatientHubPalette.WarmGold),
                                            modifier = Modifier.width(48.dp),
                                        )
                                        Text(
                                            text = "mL/min",
                                            fontFamily = RethinkSansFamily,
                                            fontWeight = FontWeight.Normal,
                                            fontSize = 12.5.sp,
                                            color = PatientHubPalette.InkSecondary,
                                        )
                                    }
                                }
                            },
                        )

                        OrganRiskCardRow(
                            icon = Icons.Rounded.MedicalServices,
                            title = "Liver Disease",
                            purpose = "Flags hepatotoxic drugs & high-dose limits",
                            checked = hasLiverDisease,
                            onCheckedChange = { hasLiverDisease = it },
                        )

                        if (sexCode != "M") {
                            OrganRiskCardRow(
                                icon = Icons.Rounded.FavoriteBorder,
                                title = "Pregnant",
                                purpose = "Screens out teratogenic medicines",
                                checked = isPregnant,
                                onCheckedChange = { isPregnant = it },
                            )
                        }
                    }
                }

                // SECTION 4: OTHER CONDITIONS & NOTES
                FormSectionGlassCard(
                    icon = Icons.AutoMirrored.Rounded.Notes,
                    iconTint = PatientHubPalette.NearBlack,
                    iconBg = SoftBlueCardWash,
                    title = "Other Conditions & Notes",
                    subtitle = "Long-term context for clinical review",
                    backdrop = headerBackdrop,
                ) {
                    val allConditionChips = (presetConditions + selectedConditions.filterNot { it in presetConditions }).distinct()

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        allConditionChips.forEach { cond ->
                            val active = cond in selectedConditions
                            SoftSelectableChip(
                                label = cond,
                                active = active,
                                activeBg = PatientHubPalette.SageSoft,
                                activeInk = PatientHubPalette.SageDeep,
                                removable = false,
                                onClick = {
                                    selectedConditions = if (active) {
                                        selectedConditions - cond
                                    } else {
                                        selectedConditions + cond
                                    }
                                },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    IntegratedAddInput(
                        value = customConditionText,
                        placeholder = "Add condition or note (e.g. Hypothyroidism)",
                        addLabel = "Add",
                        surfaceColor = InputSurface,
                        onValueChange = { customConditionText = it },
                        onAdd = {
                            val clean = customConditionText.trim()
                            if (clean.isNotEmpty() && clean !in selectedConditions) {
                                selectedConditions = selectedConditions + clean
                                customConditionText = ""
                            }
                        },
                    )
                }

                uiState.formError?.let { err ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(RiskAlertSoft)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = err,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.5.sp,
                            color = RiskAlertInk,
                        )
                    }
                }
            }

        // STICKY GLASS TOP BAR (Content scrolls cleanly underneath and blurs in real time!)
        StickyGlassTopBar(
            nextDisplayCode = uiState.nextDisplayCode,
            backdrop = headerBackdrop,
            onBack = onCancel,
        )

        // FLOATING BOTTOM ACTION DOCK
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xE8F6F8FC),
                            Color(0xFFF6F8FC),
                        ),
                    ),
                )
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.34f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(50))
                        .background(PatientHubPalette.White)
                        .clickable(onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Cancel",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = PatientHubPalette.NearBlack,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(0.66f)
                        .height(52.dp)
                        .scale(saveScale)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    PatientHubPalette.WarmGold,
                                    PatientHubPalette.WarmGoldDeep,
                                ),
                            ),
                        )
                        .clickable(
                            interactionSource = saveInteraction,
                            indication = null,
                        ) {
                            if (fullName.isBlank() || ageText.isBlank()) {
                                onSavePatient(
                                    fullName,
                                    bedOrUhid,
                                    ageText,
                                    sexCode,
                                    selectedAllergies,
                                    hasCkd,
                                    egfrText,
                                    hasLiverDisease,
                                    isPregnant,
                                    selectedConditions,
                                    false,
                                )
                            } else {
                                showConfirmSheet = true
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Save & Open Patient",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        color = PatientHubPalette.White,
                    )
                }
            }
        }
    }

    // FINAL REVIEW & CONFIRM SUMMARY SHEET
    if (showConfirmSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showConfirmSheet = false },
            sheetState = sheetState,
            containerColor = PatientHubPalette.White,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            ReviewConfirmSheetContent(
                displayCode = uiState.nextDisplayCode,
                fullName = fullName.trim(),
                bedOrUhid = bedOrUhid.trim(),
                ageText = ageText.trim(),
                sexLabel = when (sexCode) {
                    "F" -> "Female"
                    "O" -> "Other"
                    else -> "Male"
                },
                allergies = selectedAllergies,
                hasCkd = hasCkd,
                egfrText = egfrText.trim(),
                hasLiverDisease = hasLiverDisease,
                isPregnant = isPregnant,
                conditions = selectedConditions,
                onEdit = { showConfirmSheet = false },
                onConfirm = {
                    showConfirmSheet = false
                    onSavePatient(
                        fullName,
                        bedOrUhid,
                        ageText,
                        sexCode,
                        selectedAllergies,
                        hasCkd,
                        egfrText,
                        hasLiverDisease,
                        isPregnant,
                        selectedConditions,
                        false,
                    )
                },
            )
        }
    }
}

@Composable
private fun FormAmbientGradientBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.verticalGradient(
                0.0f to PatientHubPalette.WarmWhite,
                0.42f to PatientHubPalette.White,
                0.78f to Color(0xFFF3F6FC),
                1.0f to Color(0xFFEDF4F3),
            ),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.WarmGold.copy(alpha = 0.08f), Color.Transparent),
                center = Offset(w * 0.85f, h * 0.14f),
                radius = w * 0.72f,
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.85f, h * 0.14f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SoftBlue.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(w * 0.14f, h * 0.48f),
                radius = w * 0.78f,
            ),
            radius = w * 0.78f,
            center = Offset(w * 0.14f, h * 0.48f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SageMint.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(w * 0.84f, h * 0.84f),
                radius = w * 0.82f,
            ),
            radius = w * 0.82f,
            center = Offset(w * 0.84f, h * 0.84f),
        )
    }
}

/**
 * Sticky 3-element liquid glass header:
 * Left circular glass Back button · Center "New Patient" pill · Right Patient ID pill.
 */
@Composable
private fun StickyGlassTopBar(
    nextDisplayCode: String,
    backdrop: LayerBackdrop,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xD8FAF9F7),
                        Color(0x88FAF9F7),
                        Color.Transparent,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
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

            // Center: Separate Soft Glass "New Patient" Pill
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
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "New Patient",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.5.sp,
                    letterSpacing = (-0.2).sp,
                    color = PatientHubPalette.NearBlack,
                )
            }

            // Right: Patient ID Pill (no monospace — Rethink Sans!)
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
                    text = nextDisplayCode,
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
private fun FormSectionGlassCard(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    backdrop: LayerBackdrop,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = RoundedCornerShape(24.dp),
                tintColor = Color(0xA8FFFFFF),
                blurRadius = 18.dp,
                refractionHeight = 9.dp,
                refractionAmount = 16.dp,
                elevation = 4.dp,
            )
            .padding(20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.5.sp,
                    letterSpacing = (-0.3).sp,
                    color = PatientHubPalette.NearBlack,
                )
                Text(
                    text = subtitle,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    color = PatientHubPalette.InkSecondary,
                )
            }
        }
        content()
    }
}

@Composable
private fun CalmTextField(
    label: String,
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    surfaceColor: Color = InputSurface,
    keyboardType: KeyboardType = KeyboardType.Text,
    onValueChange: (String) -> Unit,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            color = PatientHubPalette.InkSecondary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(surfaceColor)
                .padding(horizontal = 15.dp, vertical = 13.dp),
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 14.5.sp,
                    color = PatientHubPalette.InkMuted,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                textStyle = TextStyle(
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = PatientHubPalette.NearBlack,
                ),
                cursorBrush = SolidColor(PatientHubPalette.WarmGold),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun IntegratedAddInput(
    value: String,
    placeholder: String,
    addLabel: String,
    surfaceColor: Color,
    onValueChange: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(surfaceColor)
            .padding(start = 15.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.5.sp,
                    color = PatientHubPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = PatientHubPalette.NearBlack,
                ),
                cursorBrush = SolidColor(PatientHubPalette.WarmGold),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(13.dp))
                .background(if (value.isNotBlank()) PatientHubPalette.WarmGold else PatientHubPalette.NearBlack.copy(alpha = 0.08f))
                .clickable(enabled = value.isNotBlank(), onClick = onAdd)
                .padding(horizontal = 15.dp, vertical = 9.dp),
        ) {
            Text(
                text = addLabel,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = if (value.isNotBlank()) PatientHubPalette.White else PatientHubPalette.InkSecondary,
            )
        }
    }
}

@Composable
private fun SoftSelectableChip(
    label: String,
    active: Boolean,
    activeBg: Color,
    activeInk: Color,
    removable: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) activeBg else InputSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (active && !removable) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = activeInk,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = label,
            fontFamily = RethinkSansFamily,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 13.5.sp,
            color = if (active) activeInk else PatientHubPalette.NearBlack,
        )
        if (removable) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove",
                tint = activeInk,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun OrganRiskCardRow(
    icon: ImageVector,
    title: String,
    purpose: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    expandedContent: (@Composable () -> Unit)? = null,
) {
    val bg = if (checked) PatientHubPalette.WarmGoldWash else InputSurface.copy(alpha = 0.78f)
    val iconTint = if (checked) PatientHubPalette.WarmGoldDeep else PatientHubPalette.InkSecondary
    val iconBg = if (checked) PatientHubPalette.White else Color(0xFFE7ECF3)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = PatientHubPalette.NearBlack,
                )
                Text(
                    text = purpose,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    color = PatientHubPalette.InkSecondary,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PatientHubPalette.White,
                    checkedTrackColor = PatientHubPalette.WarmGold,
                    uncheckedThumbColor = PatientHubPalette.White,
                    uncheckedTrackColor = Color(0xFFD5DCE6),
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }
        if (expandedContent != null) {
            AnimatedVisibility(visible = checked) {
                expandedContent()
            }
        }
    }
}

@Composable
private fun ReviewConfirmSheetContent(
    displayCode: String,
    fullName: String,
    bedOrUhid: String,
    ageText: String,
    sexLabel: String,
    allergies: List<CustomAllergyDraft>,
    hasCkd: Boolean,
    egfrText: String,
    hasLiverDisease: Boolean,
    isPregnant: Boolean,
    conditions: List<String>,
    onEdit: () -> Unit,
    onConfirm: () -> Unit,
) {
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
            Text(
                text = "Review Patient",
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 22.sp,
                letterSpacing = (-0.4).sp,
                color = PatientHubPalette.NearBlack,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(SoftBlueCardWash)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = displayCode,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = PatientHubPalette.NearBlack,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(InputSurface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ReviewRow(
                label = "Patient",
                value = buildString {
                    append(fullName)
                    append(" · $ageText yrs · $sexLabel")
                    if (bedOrUhid.isNotBlank()) append(" · $bedOrUhid")
                },
            )
            ReviewRow(
                label = "Allergies",
                value = if (allergies.isEmpty()) "None documented" else allergies.joinToString(", ") { it.substance },
            )
            val riskList = buildList {
                if (hasCkd) add("CKD (eGFR ${egfrText.ifBlank { "pending" }})")
                if (hasLiverDisease) add("Liver Disease")
                if (isPregnant) add("Pregnant")
            }
            ReviewRow(
                label = "Organ & Risk",
                value = if (riskList.isEmpty()) "None flagged" else riskList.joinToString(", "),
            )
            ReviewRow(
                label = "Conditions",
                value = if (conditions.isEmpty()) "None added" else conditions.joinToString(", "),
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(0.36f)
                    .height(50.dp)
                    .clip(RoundedCornerShape(50))
                    .background(SoftBlueCardWash)
                    .clickable(onClick = onEdit),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Edit",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = PatientHubPalette.NearBlack,
                )
            }
            Box(
                modifier = Modifier
                    .weight(0.64f)
                    .height(50.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PatientHubPalette.WarmGold)
                    .clickable(onClick = onConfirm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Confirm",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = PatientHubPalette.White,
                )
            }
        }
    }
}

@Composable
private fun ReviewRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            color = PatientHubPalette.InkSecondary,
            modifier = Modifier.width(96.dp),
        )
        Text(
            text = value,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.5.sp,
            color = PatientHubPalette.NearBlack,
            modifier = Modifier.weight(1f),
        )
    }
}
