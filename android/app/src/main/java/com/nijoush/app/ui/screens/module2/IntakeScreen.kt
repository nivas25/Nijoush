package com.nijoush.app.ui.screens.module2

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.nijoush.app.data.ai.WavAudioRecorder
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.ExtractionMode
import com.nijoush.app.domain.model.GroundedIntakeMedicine
import com.nijoush.app.ui.screens.module1.NijoushAmbientBackground
import com.nijoush.app.ui.screens.module1.PatientHubPalette
import com.nijoush.app.ui.screens.module1.nijoushLiquidGlass
import com.nijoush.app.ui.screens.module1.nijoushSoftGlassSurface
import com.nijoush.app.ui.theme.RethinkSansFamily
import kotlinx.coroutines.delay
import java.io.File

private val IntakeCardShadow = Color(0x0A141414)
private val IntakeSurfaceSoft = Color(0xFFF3F6FB)
private val IntakeSageBg = Color(0xFFEBF6F5)
private val IntakeBlueBg = Color(0xFFEDF2FA)
private val IntakeBlueInk = Color(0xFF4F6694)
private val IntakeGoldBg = Color(0xFFF8F1EA)
private val IntakeAlertBg = Color(0xFFFDF2F0)
private val IntakeAlertInk = Color(0xFF9E4B3B)
private val IntakeRecordActive = Color(0xFFA64D3E)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntakeScreen(
    uiState: IntakeUiState,
    onBack: () -> Unit,
    onToggleOnlineMode: () -> Unit = {},
    onExtractImages: (List<android.net.Uri>, CaptureSource) -> Unit,
    onExtractAudioFile: (File, onNeedsOfflineSpeech: () -> Unit) -> Unit,
    onOfflineSpeechTranscript: (String) -> Unit,
    onManualSearchChange: (String) -> Unit,
    onAddManualDrug: (DrugWithSalts) -> Unit,
    onUpdateFrequency: (String, String) -> Unit,
    onUpdateTiming: (String, String?) -> Unit,
    onToggleTakingAsPrescribed: (String) -> Unit,
    onRemoveMedicine: (String) -> Unit,
    onOpenVerification: (GroundedIntakeMedicine) -> Unit,
    onCloseVerification: () -> Unit,
    onVerifySearchChange: (String) -> Unit,
    onConfirmVerification: (String, DrugWithSalts?) -> Unit,
    onSaveBaseline: () -> Unit,
) {
    val context = LocalContext.current
    // Single backdrop scoped ONLY to the sticky top bar so scrolling LazyColumn cards stay 100% lag-free!
    val scrollBackdrop = rememberLayerBackdrop()

    var showCameraOverlay by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var hasRecordedThisSession by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    // Isolated float state read ONLY inside Canvas draw lambda — zero LazyColumn recomposition on mic RMS ticks!
    val amplitudeState = remember { mutableFloatStateOf(0f) }
    var recorderRef by remember { mutableStateOf<WavAudioRecorder?>(null) }
    var recordingFileRef by remember { mutableStateOf<File?>(null) }

    val speechFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull().orEmpty()
            if (text.isNotBlank()) onOfflineSpeechTranscript(text)
        }
    }

    val launchOfflineSpeech: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak medicines taken at home")
        }
        runCatching { speechFallbackLauncher.launch(intent) }
    }

    val requestCamera = com.nijoush.app.ui.permissions.rememberGuardedPermissionRequest(
        permission = Manifest.permission.CAMERA,
        featureLabel = "Camera",
        onGranted = { showCameraOverlay = true },
    )

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onExtractImages(uris, CaptureSource.GALLERY_UPLOAD)
        }
    }

    fun startAudioRecording() {
        val dir = File(context.cacheDir, "audio").apply { mkdirs() }
        val outFile = File(dir, "intake_${System.currentTimeMillis()}.wav")
        val rec = WavAudioRecorder()
        val started = rec.start(outFile) { rms ->
            amplitudeState.floatValue = rms
        }
        if (started) {
            recorderRef = rec
            recordingFileRef = outFile
            recordSeconds = 0
            hasRecordedThisSession = true
            isRecording = true
        }
    }

    fun stopAudioRecordingAndExtract() {
        val file = recorderRef?.stopAndWriteWav() ?: recordingFileRef
        recorderRef = null
        isRecording = false
        amplitudeState.floatValue = 0f
        if (file != null && file.exists() && file.length() > 44L) {
            onExtractAudioFile(file, launchOfflineSpeech)
        }
    }

    val requestMicrophone = com.nijoush.app.ui.permissions.rememberGuardedPermissionRequest(
        permission = Manifest.permission.RECORD_AUDIO,
        featureLabel = "Microphone",
        onGranted = { startAudioRecording() },
    )

    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(1000L)
            recordSeconds += 1
        }
        amplitudeState.floatValue = 0f
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorderRef?.stopAndWriteWav() }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Single flat shared Patient Hub ambient gradient layer (eliminates nested RenderNode overhead)
        NijoushAmbientBackground(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(scrollBackdrop),
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .imePadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 92.dp,
                bottom = 128.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
                // 1. Capture Bento Pair (Scan Strips + Upload Gallery)
                item(key = "capture_pair", contentType = "capture") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PremiumCaptureCard(
                            title = "Scan Strips",
                            subtitle = "Camera · Auto-focus",
                            icon = Icons.Rounded.CameraAlt,
                            bgColor = IntakeSageBg,
                            iconTint = PatientHubPalette.SageDeep,
                            backdrop = scrollBackdrop,
                            modifier = Modifier.weight(1f),
                            onClick = { requestCamera() },
                        )
                        PremiumCaptureCard(
                            title = "Upload Rx",
                            subtitle = "Up to 8 photos",
                            icon = Icons.Rounded.PhotoLibrary,
                            bgColor = IntakeBlueBg,
                            iconTint = IntakeBlueInk,
                            backdrop = scrollBackdrop,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                galleryPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        )
                    }
                }

                // 2. Multilingual Voice Note Card (Zero default clutter, live single-line strip)
                item(key = "voice_note", contentType = "voice") {
                    VoiceIntakeCard(
                        isRecording = isRecording,
                        hasRecordedThisSession = hasRecordedThisSession,
                        recordSeconds = recordSeconds,
                        amplitudeState = amplitudeState,
                        transcript = uiState.voiceTranscript,
                        backdrop = scrollBackdrop,
                        onToggleRecord = {
                            if (isRecording) {
                                stopAudioRecordingAndExtract()
                            } else {
                                requestMicrophone()
                            }
                        },
                    )
                }

                // 3. Smooth Extraction & Grounding Shimmer Banner
                if (uiState.isExtracting) {
                    item(key = "extracting_banner", contentType = "extracting") {
                        ExtractingShimmerBanner(
                            isOnline = uiState.isOnlineMode,
                        )
                    }
                }

                // 4. Fallback Notice (if any)
                uiState.fallbackNotice?.let { notice ->
                    item(key = "fallback_notice", contentType = "notice") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(IntakeGoldBg)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                        ) {
                            Text(
                                text = notice,
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.5.sp,
                                color = PatientHubPalette.WarmGoldDeep,
                            )
                        }
                    }
                }

                // 5. Fast Brand Search & Manual Add
                item(key = "manual_search", contentType = "search") {
                    ManualBrandSearchSection(
                        query = uiState.manualSearchQuery,
                        results = uiState.manualSearchResults,
                        onQueryChange = onManualSearchChange,
                        onAddDrug = onAddManualDrug,
                    )
                }

                // 6. Extracted Medicines Header
                if (uiState.medicines.isNotEmpty()) {
                    item(key = "extracted_header", contentType = "header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, start = 2.dp, end = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Extracted Medicines",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 18.sp,
                                letterSpacing = (-0.3).sp,
                                color = PatientHubPalette.NearBlack,
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(IntakeBlueBg)
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = uiState.medicines.size.toString(),
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = IntakeBlueInk,
                                )
                            }
                        }
                    }
                }

                // 7. Clean, Consistent Medicine Cards (No live GPU blur -> silky smooth scroll!)
                items(
                    items = uiState.medicines,
                    key = { it.localId },
                    contentType = { "med_card" },
                ) { med ->
                    ExtractedMedicineCard(
                        med = med,
                        backdrop = scrollBackdrop,
                        onUpdateFrequency = { freq -> onUpdateFrequency(med.localId, freq) },
                        onUpdateTiming = { timing -> onUpdateTiming(med.localId, timing) },
                        onTogglePrescribed = { onToggleTakingAsPrescribed(med.localId) },
                        onOpenVerify = { onOpenVerification(med) },
                        onRemove = { onRemoveMedicine(med.localId) },
                    )
                }
            }

        // STICKY LIQUID GLASS TOP BAR (Only live blur surface on this screen!)
        IntakeStickyGlassTopBar(
            patientName = uiState.patient?.fullNameOrAlias,
            patientAge = uiState.patient?.ageYears,
            isOnlineMode = uiState.isOnlineMode,
            extractionMode = uiState.extractionMode,
            backdrop = scrollBackdrop,
            onBack = onBack,
            onToggleMode = onToggleOnlineMode,
        )

        // FIXED BOTTOM ACTION DOCK
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xECF4F7FC),
                            Color(0xFFF4F7FC),
                        ),
                    ),
                )
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (uiState.unverifiedCount > 0) {
                Text(
                    text = "Verify ${uiState.unverifiedCount} flagged item(s) before saving",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    color = PatientHubPalette.WarmGoldDeep,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (uiState.canSaveBaseline) PatientHubPalette.WarmGold else Color(0xFFD6DCE6),
                    )
                    .clickable(enabled = uiState.canSaveBaseline, onClick = onSaveBaseline),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when {
                        uiState.isSaving -> "Saving Baseline..."
                        uiState.medicines.isEmpty() -> "Add medicines to save baseline"
                        uiState.medicines.size == 1 -> "Confirm & Save Baseline · 1 med"
                        else -> "Confirm & Save Baseline · ${uiState.medicines.size} meds"
                    },
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = if (uiState.canSaveBaseline) PatientHubPalette.White else Color(0xFF6B7280),
                )
            }
        }

        // CameraX Fullscreen Overlay
        if (showCameraOverlay) {
            CameraCaptureOverlay(
                onDismiss = { showCameraOverlay = false },
                onExtractBatch = { uris ->
                    showCameraOverlay = false
                    onExtractImages(uris, CaptureSource.STRIP_CAMERA)
                },
            )
        }

        // Verification Bottom Sheet
        val verifying = uiState.verifyingMedicine
        if (verifying != null) {
            VerificationModalSheet(
                med = verifying,
                searchResults = uiState.verifySheetSearchResults,
                onDismiss = onCloseVerification,
                onSearchChange = onVerifySearchChange,
                onConfirm = { chosen -> onConfirmVerification(verifying.localId, chosen) },
            )
        }
    }
}

@Composable
private fun IntakeAmbientGradientBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.verticalGradient(
                0.0f to Color(0xFFFAFBFD),
                0.45f to PatientHubPalette.White,
                0.80f to Color(0xFFF3F6FC),
                1.0f to Color(0xFFEDF4F3),
            ),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SoftBlue.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(w * 0.14f, h * 0.22f),
                radius = w * 0.72f,
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.14f, h * 0.22f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PatientHubPalette.SageMint.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(w * 0.86f, h * 0.72f),
                radius = w * 0.78f,
            ),
            radius = w * 0.78f,
            center = Offset(w * 0.86f, h * 0.72f),
        )
    }
}

@Composable
private fun IntakeStickyGlassTopBar(
    patientName: String?,
    patientAge: Int?,
    isOnlineMode: Boolean,
    extractionMode: ExtractionMode,
    backdrop: LayerBackdrop,
    onBack: () -> Unit,
    onToggleMode: () -> Unit,
) {
    val patientTag = remember(patientName, patientAge) {
        if (patientName.isNullOrBlank()) null
        else if (patientAge != null) "$patientName · $patientAge yrs"
        else patientName
    }
    val adaptiveTagSize = remember(patientTag) {
        when {
            (patientTag?.length ?: 0) > 22 -> 10.5.sp
            (patientTag?.length ?: 0) > 16 -> 11.sp
            else -> 11.5.sp
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xD8FAFBFD),
                        Color(0x80FAFBFD),
                        Color.Transparent,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 20.dp, vertical = 10.dp),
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

            // Center: Title + compact Patient Name·Age Pill directly underneath
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Initial Meds",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    letterSpacing = (-0.3).sp,
                    color = PatientHubPalette.NearBlack,
                    maxLines = 1,
                )
                if (patientTag != null) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(IntakeBlueBg)
                            .padding(horizontal = 10.dp, vertical = 2.5.dp),
                    ) {
                        Text(
                            text = patientTag,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = adaptiveTagSize,
                            color = IntakeBlueInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Right: Refined Cloud / Local Segmented Mode Pill Toggle
            val modeLabel = when {
                isOnlineMode -> "Cloud"
                extractionMode == ExtractionMode.OFFLINE_FALLBACK -> "Basic"
                else -> "Local"
            }
            val modeBg = if (isOnlineMode) IntakeSageBg else IntakeGoldBg
            val modeInk = if (isOnlineMode) PatientHubPalette.SageDeep else PatientHubPalette.WarmGoldDeep

            Row(
                modifier = Modifier
                    .nijoushLiquidGlass(
                        backdrop = backdrop,
                        shape = RoundedCornerShape(50),
                        tintColor = modeBg.copy(alpha = 0.88f),
                        blurRadius = 18.dp,
                        refractionHeight = 7.dp,
                        refractionAmount = 12.dp,
                        elevation = 3.dp,
                    )
                    .clickable(onClick = onToggleMode)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isOnlineMode) Icons.Rounded.CloudDone else Icons.Rounded.Memory,
                    contentDescription = "Extraction mode",
                    tint = modeInk,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = modeLabel,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = modeInk,
                )
            }
        }
    }
}

@Composable
private fun PremiumCaptureCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    bgColor: Color,
    iconTint: Color,
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = RoundedCornerShape(22.dp),
                tintColor = bgColor.copy(alpha = 0.72f),
                blurRadius = 18.dp,
                refractionHeight = 9.dp,
                refractionAmount = 16.dp,
                elevation = 4.dp,
            )
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(PatientHubPalette.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = iconTint,
                modifier = Modifier.size(21.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.5.sp,
            letterSpacing = (-0.2).sp,
            color = PatientHubPalette.NearBlack,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            color = PatientHubPalette.InkSecondary,
        )
    }
}

@Composable
private fun VoiceIntakeCard(
    isRecording: Boolean,
    hasRecordedThisSession: Boolean,
    recordSeconds: Int,
    amplitudeState: State<Float>,
    transcript: String?,
    backdrop: LayerBackdrop,
    onToggleRecord: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = RoundedCornerShape(24.dp),
                tintColor = Color(0xA6FFFFFF),
                blurRadius = 18.dp,
                refractionHeight = 9.dp,
                refractionAmount = 16.dp,
                elevation = 4.dp,
            )
            .padding(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Voice Intake",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    letterSpacing = (-0.2).sp,
                    color = PatientHubPalette.NearBlack,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Speak home or OTC medicines · EN, TE, KN, HI, TA",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    color = PatientHubPalette.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (isRecording) IntakeRecordActive else PatientHubPalette.NearBlack)
                    .clickable(onClick = onToggleRecord),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (isRecording) "Stop recording" else "Start recording",
                    tint = PatientHubPalette.White,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        // Live Single-Line Strip: clears any prior text the instant user starts speaking!
        AnimatedVisibility(visible = isRecording || (!transcript.isNullOrBlank() && hasRecordedThisSession)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isRecording) IntakeAlertBg else IntakeSurfaceSoft)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (isRecording) {
                    Text(
                        text = "Listening · ${recordSeconds}s",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = IntakeRecordActive,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    // Isolated Canvas waveform — recomposes 0 parent composables during audio RMS ticks!
                    IsolatedWaveformBars(
                        amplitudeState = amplitudeState,
                        barColor = IntakeRecordActive,
                    )
                } else {
                    Text(
                        text = transcript.orEmpty().replace('\n', ' ').trim(),
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.5.sp,
                        color = PatientHubPalette.NearBlack,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun IsolatedWaveformBars(
    amplitudeState: State<Float>,
    barColor: Color,
) {
    val multipliers = remember { floatArrayOf(0.45f, 0.85f, 1.0f, 0.72f, 0.50f) }
    Canvas(modifier = Modifier.size(width = 36.dp, height = 20.dp)) {
        val norm = (amplitudeState.value / 0.14f).coerceIn(0.20f, 1f)
        val barWidth = size.width / (multipliers.size * 2f - 1f)
        multipliers.forEachIndexed { idx, m ->
            val h = (size.height * norm * m).coerceAtLeast(size.height * 0.22f)
            val x = idx * barWidth * 2f
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
private fun ExtractingShimmerBanner(isOnline: Boolean) {
    val stages = remember(isOnline) {
        if (isOnline) {
            listOf("Reading prescription...", "Matching 254k Indian salts...", "Verifying strengths...")
        } else {
            listOf("Processing on device...", "Grounding drug index...", "Checking units...")
        }
    }
    var stageIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(stages) {
        while (true) {
            delay(1300L)
            stageIdx = (stageIdx + 1) % stages.size
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "extract_beam")
    val beamProgress by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "beam_offset",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(IntakeBlueBg)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        AnimatedContent(
            targetState = stages[stageIdx],
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(200)) },
            label = "extract_stage",
        ) { label ->
            Text(
                text = label,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.5.sp,
                color = IntakeBlueInk,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        // Smooth horizontal shimmer progress bar
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50)),
        ) {
            drawRect(color = PatientHubPalette.White.copy(alpha = 0.72f))
            val startX = size.width * beamProgress
            val beamW = size.width * 0.42f
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        PatientHubPalette.SoftBlue,
                        PatientHubPalette.SageMint,
                        Color.Transparent,
                    ),
                    startX = startX,
                    endX = startX + beamW,
                ),
            )
        }
    }
}

@Composable
private fun ManualBrandSearchSection(
    query: String,
    results: List<DrugWithSalts>,
    onQueryChange: (String) -> Unit,
    onAddDrug: (DrugWithSalts) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .shadow(
                    elevation = 2.dp,
                    shape = RoundedCornerShape(18.dp),
                    ambientColor = IntakeCardShadow,
                    spotColor = IntakeCardShadow,
                )
                .clip(RoundedCornerShape(18.dp))
                .background(PatientHubPalette.White)
                .padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Search",
                tint = PatientHubPalette.InkMuted,
                modifier = Modifier.size(19.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search Indian brand or salt to add manually",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.sp,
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
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.5.sp,
                        color = PatientHubPalette.NearBlack,
                    ),
                    cursorBrush = SolidColor(PatientHubPalette.WarmGold),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear",
                        tint = PatientHubPalette.InkSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (results.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 3.dp,
                        shape = RoundedCornerShape(20.dp),
                        ambientColor = IntakeCardShadow,
                        spotColor = IntakeCardShadow,
                    )
                    .clip(RoundedCornerShape(20.dp))
                    .background(PatientHubPalette.White)
                    .padding(vertical = 6.dp),
            ) {
                results.forEachIndexed { idx, hit ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAddDrug(hit) }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = hit.drug.brandName,
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                                color = PatientHubPalette.NearBlack,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = hit.drug.saltsDisplay,
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 12.sp,
                                color = IntakeBlueInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(IntakeSageBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add",
                                tint = PatientHubPalette.SageDeep,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                    if (idx < results.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(1.dp)
                                .background(Color(0xFFF0F3F8)),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtractedMedicineCard(
    med: GroundedIntakeMedicine,
    backdrop: LayerBackdrop,
    onUpdateFrequency: (String) -> Unit,
    onUpdateTiming: (String?) -> Unit,
    onTogglePrescribed: () -> Unit,
    onOpenVerify: () -> Unit,
    onRemove: () -> Unit,
) {
    val sourceLabel = remember(med.captureSource) {
        when (med.captureSource) {
            CaptureSource.STRIP_CAMERA -> "Camera"
            CaptureSource.GALLERY_UPLOAD -> "Gallery"
            CaptureSource.VOICE_NOTE -> "Voice"
            CaptureSource.MANUAL_ENTRY -> "Manual"
            else -> "Intake"
        }
    }
    val saltsSummary = remember(med.salts, med.strengthText) {
        if (med.salts.isNotEmpty()) {
            med.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" }
        } else {
            med.strengthText ?: "Unmatched brand — tap Verify"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = RoundedCornerShape(24.dp),
                tintColor = Color(0xA6FFFFFF),
                blurRadius = 18.dp,
                refractionHeight = 9.dp,
                refractionAmount = 16.dp,
                elevation = 4.dp,
            )
            .padding(16.dp),
    ) {
        // AREA 1 — MEDICINE IDENTITY (Name, Source, Salt/Strength, Verification Status)
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = med.brandName,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.5.sp,
                    letterSpacing = (-0.25).sp,
                    color = PatientHubPalette.NearBlack,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(IntakeSurfaceSoft)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = sourceLabel,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.sp,
                            color = PatientHubPalette.InkSecondary,
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(IntakeSurfaceSoft)
                            .clickable(onClick = onRemove),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove",
                            tint = PatientHubPalette.InkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = saltsSummary,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = IntakeBlueInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (med.requiresVerification && !med.humanVerified) {
                    val pct = (med.confidence * 100).toInt()
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(IntakeGoldBg)
                            .clickable(onClick = onOpenVerify)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = PatientHubPalette.WarmGoldDeep,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (med.refDrugId == null) "Verify · Unmatched" else "Verify · $pct%",
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                            color = PatientHubPalette.WarmGoldDeep,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(IntakeSageBg)
                            .clickable(onClick = onOpenVerify)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = PatientHubPalette.SageDeep,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Verified",
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                            color = PatientHubPalette.SageDeep,
                        )
                    }
                }

                if (med.hasMcgUnitCheck) {
                    val mcgSalt = med.salts.firstOrNull { it.unit.equals("mcg", ignoreCase = true) }
                    val label = if (mcgSalt?.mgEquivalent != null) {
                        "${mcgSalt.displayStrength} (${mcgSalt.mgEquivalent} mg)"
                    } else {
                        "Unit check: mcg"
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(IntakeBlueBg)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.5.sp,
                            color = IntakeBlueInk,
                        )
                    }
                }

                if (med.isCdscoBanned) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(IntakeAlertBg)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "CDSCO Banned",
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                            color = IntakeAlertInk,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // AREA 2 — SEPARATED DOSAGE & TIMING PANEL
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(IntakeSurfaceSoft)
                .padding(12.dp),
        ) {
            Text(
                text = "Dosage & Timing",
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                color = PatientHubPalette.InkSecondary,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
            )

            // 4-Column Frequency Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("1-0-0", "1-0-1", "0-0-1", "SOS").forEach { freq ->
                    val active = med.frequencyCode == freq
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (active) PatientHubPalette.NearBlack else PatientHubPalette.White)
                            .clickable { onUpdateFrequency(freq) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = freq,
                            fontFamily = RethinkSansFamily,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            fontSize = 12.sp,
                            color = if (active) PatientHubPalette.White else PatientHubPalette.NearBlack,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 3-Column Timing Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("Empty Stomach", "Before Food", "After Food").forEach { timing ->
                    val active = med.timingInstruction == timing
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (active) IntakeSageBg else PatientHubPalette.White)
                            .clickable { onUpdateTiming(if (active) null else timing) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = timing,
                            fontFamily = RethinkSansFamily,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 11.5.sp,
                            color = if (active) PatientHubPalette.SageDeep else PatientHubPalette.InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Adherence Toggle inside the Dosage Panel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PatientHubPalette.White.copy(alpha = 0.72f))
                    .clickable(onClick = onTogglePrescribed)
                    .padding(horizontal = 12.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Taking as prescribed",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    color = PatientHubPalette.NearBlack,
                )
                Switch(
                    checked = med.takingAsPrescribed,
                    onCheckedChange = { onTogglePrescribed() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = PatientHubPalette.White,
                        checkedTrackColor = PatientHubPalette.SageMint,
                        uncheckedThumbColor = PatientHubPalette.White,
                        uncheckedTrackColor = Color(0xFFD6DCE6),
                        uncheckedBorderColor = Color.Transparent,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VerificationModalSheet(
    med: GroundedIntakeMedicine,
    searchResults: List<DrugWithSalts>,
    onDismiss: () -> Unit,
    onSearchChange: (String) -> Unit,
    onConfirm: (DrugWithSalts?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchText by remember { mutableStateOf("") }
    var selectedCandidate by remember(med.localId) {
        mutableStateOf(searchResults.firstOrNull { it.drug.drugId == med.refDrugId } ?: searchResults.firstOrNull())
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
                .padding(horizontal = 22.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "Verify Medicine",
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                color = PatientHubPalette.NearBlack,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Extracted: \"${med.rawText}\"",
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                color = PatientHubPalette.InkSecondary,
            )

            med.sourcePreviewPath?.let { path ->
                Spacer(modifier = Modifier.height(10.dp))
                AsyncImage(
                    model = path,
                    contentDescription = "Captured prescription crop",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop,
                )
            }

            med.voiceTranscriptSnippet?.let { snippet ->
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(IntakeSurfaceSoft)
                        .padding(12.dp),
                ) {
                    Text(
                        text = snippet,
                        fontFamily = RethinkSansFamily,
                        fontSize = 13.sp,
                        color = PatientHubPalette.NearBlack,
                    )
                }
            }

            if (med.hasMcgUnitCheck) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(IntakeBlueBg)
                        .padding(12.dp),
                ) {
                    Text(
                        text = "Unit Check: confirm microgram strength (50 mcg = 0.05 mg).",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.5.sp,
                        color = IntakeBlueInk,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(IntakeSurfaceSoft)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = PatientHubPalette.InkMuted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchText.isEmpty()) {
                        Text(
                            text = "Search another brand...",
                            fontFamily = RethinkSansFamily,
                            fontSize = 13.5.sp,
                            color = PatientHubPalette.InkMuted,
                        )
                    }
                    BasicTextField(
                        value = searchText,
                        onValueChange = {
                            searchText = it
                            onSearchChange(it)
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = RethinkSansFamily,
                            fontSize = 14.sp,
                            color = PatientHubPalette.NearBlack,
                        ),
                        cursorBrush = SolidColor(PatientHubPalette.WarmGold),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            searchResults.take(4).forEach { candidate ->
                val isSelected = selectedCandidate?.drug?.drugId == candidate.drug.drugId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) IntakeSageBg else Color.Transparent)
                        .clickable { selectedCandidate = candidate }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = { selectedCandidate = candidate },
                        colors = RadioButtonDefaults.colors(selectedColor = PatientHubPalette.SageDeep),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = candidate.drug.brandName,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = PatientHubPalette.NearBlack,
                        )
                        Text(
                            text = candidate.drug.saltsDisplay,
                            fontFamily = RethinkSansFamily,
                            fontSize = 12.sp,
                            color = PatientHubPalette.InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PatientHubPalette.WarmGold)
                    .clickable { onConfirm(selectedCandidate) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Confirm Medicine",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = PatientHubPalette.White,
                )
            }
        }
    }
}
