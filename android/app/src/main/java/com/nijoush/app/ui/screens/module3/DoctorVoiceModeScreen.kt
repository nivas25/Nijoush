package com.nijoush.app.ui.screens.module3

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nijoush.app.data.ai.WavAudioRecorder
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.domain.agent.NijoushAgentState
import com.nijoush.app.domain.clinical.DoctorOrderItem
import com.nijoush.app.domain.clinical.HomeMedDecision
import com.nijoush.app.domain.clinical.HomeMedReviewItem
import com.nijoush.app.domain.clinical.OrderSafetyStatus
import com.nijoush.app.domain.clinical.ReconciliationSummary
import com.nijoush.app.domain.model.DrugWithSalts
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.nijoush.app.ui.screens.module1.NijoushAmbientBackground
import com.nijoush.app.ui.screens.module1.PatientHubPalette
import com.nijoush.app.ui.screens.module1.nijoushLiquidGlass
import com.nijoush.app.ui.screens.module1.nijoushSoftGlassSurface
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.PlusJakartaSansFamily
import com.nijoush.app.ui.theme.RethinkSansFamily
import com.nijoush.app.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import kotlin.math.min

private val PureWhite = Color(0xFFFFFFFF)
private val TonalNeutral = Color(0xFFF3F6FB)
private val TonalRose = Color(0xFFFDF2F0)
private val TonalAmber = Color(0xFFF8F1EA)
private val TonalAqua = Color(0xFFEBF6F5)
private val DraftSectionGlass = Color(0xC6EDF6F5)
private val HomeSectionGlass = Color(0xC6EEF3FA)
private val GlassCardWhite = Color(0xE8FFFFFF)
private val PetrolTeal = Color(0xFF4F827D)
private val HomeSlateHeading = Color(0xFF4F6694)
private val OpalescentAqua = Color(0xFF9ACAC6)
private val CrimsonText = Color(0xFF9E4B3B)
private val AmberText = Color(0xFF9C7656)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DoctorVoiceModeScreen(
    uiState: DoctorVoiceUiState,
    rmsFlow: StateFlow<Float> = remember { MutableStateFlow(uiState.rmsAmplitude) },
    userWordsFlow: StateFlow<String> = remember { MutableStateFlow(uiState.liveTranscript.orEmpty()) },
    nijoushWordsFlow: StateFlow<String> = remember { MutableStateFlow(uiState.copilotStatusLine.orEmpty()) },
    onBack: () -> Unit,
    onToggleOnlineMode: () -> Unit,
    onToggleMute: () -> Unit,
    onSetListening: (Boolean, Float, String?) -> Unit,
    onUpdateRms: (Float) -> Unit,
    onAudioCaptured: (File) -> Unit,
    onSpokenTextReady: (String) -> Unit,
    onContinueHomeMed: (MedicationItemEntity) -> Unit,
    onRemoveOrderItem: (String) -> Unit,
    onUpdateSchedule: (String, String, String?, Int?) -> Unit,
    onToggleAutoStopSwap: (String) -> Unit,
    onOpenSafeSwap: (DoctorOrderItem) -> Unit,
    onCloseSafeSwap: () -> Unit,
    onApplySafeSwap: (String, DoctorOrderItem) -> Unit,
    onOpenSearchSheet: () -> Unit,
    onCloseSearchSheet: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onAddDrugManually: (DrugWithSalts) -> Unit,
    onOpenReviewSheet: () -> Unit,
    onCloseReviewSheet: () -> Unit,
    onSetOverrideReason: (String, String) -> Unit,
    onSetHomeDecision: (String, HomeMedDecision) -> Unit,
    onApproveAndSave: () -> Unit,
) {
    val context = LocalContext.current
    var scheduleEditItem by remember { mutableStateOf<DoctorOrderItem?>(null) }
    var overrideItem by remember { mutableStateOf<DoctorOrderItem?>(null) }

    var mediaRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var wavRecorder by remember { mutableStateOf<WavAudioRecorder?>(null) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var holdStartMs by remember { mutableStateOf(0L) }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }

    fun stopAllCapture(deliverAudio: Boolean) {
        val elapsedMs = if (holdStartMs > 0L) System.currentTimeMillis() - holdStartMs else 0L
        holdStartMs = 0L

        runCatching { speechRecognizer?.stopListening() }
        if (!deliverAudio) {
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
        }

        val wRec = wavRecorder
        wavRecorder = null
        if (wRec != null) {
            val wavFile = wRec.stopAndWriteWav()
            if (deliverAudio && elapsedMs >= 220L && wavFile != null && wavFile.exists() && wavFile.length() > 3200L) {
                onAudioCaptured(wavFile)
            } else {
                onSetListening(false, 0f, if (deliverAudio) "Hold orb while speaking" else null)
            }
            return
        }

        val rec = mediaRecorder
        val file = recordingFile
        mediaRecorder = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
            if (deliverAudio && elapsedMs >= 220L && file != null && file.exists() && file.length() > 1200L) {
                onAudioCaptured(file)
            } else {
                onSetListening(false, 0f, if (deliverAudio) "Hold orb while speaking" else null)
            }
        } else if (speechRecognizer == null) {
            onSetListening(false, 0f, null)
        }
    }

    fun beginHoldVoiceCapture() {
        if (uiState.isListening || uiState.isAnalyzing) return
        holdStartMs = System.currentTimeMillis()
        if (uiState.isOnlineMode) {
            val outFile = File(context.cacheDir, "doc_voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            runCatching {
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioSamplingRate(16000)
                recorder.setAudioEncodingBitRate(32000)
                recorder.setAudioChannels(1)
                recorder.setOutputFile(outFile.absolutePath)
                recorder.prepare()
                recorder.start()
                recordingFile = outFile
                mediaRecorder = recorder
                onSetListening(true, 0.25f, "Listening · Release to send")
            }.onFailure {
                runCatching { recorder.release() }
                holdStartMs = 0L
                onSetListening(false, 0f, "Microphone unavailable")
            }
        } else if (uiState.isOfflineAiReady) {
            val outFile = File(context.cacheDir, "doc_offline_${System.currentTimeMillis()}.wav")
            val wRec = WavAudioRecorder()
            val started = wRec.start(outFile) { rms -> onUpdateRms(rms) }
            if (started) {
                wavRecorder = wRec
                recordingFile = outFile
                onSetListening(true, 0.22f, "Listening (Gemma 4) · Release to send")
            } else {
                holdStartMs = 0L
                onSetListening(false, 0f, "Microphone unavailable")
            }
        } else {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                holdStartMs = 0L
                onSetListening(false, 0f, "Speech recognition unavailable")
                return
            }
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            sr.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        onSetListening(true, 0.2f, "Listening offline · Release to send")
                    }

                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f)
                        onUpdateRms(norm)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        onSetListening(false, 0f, "Didn't catch that — hold orb and speak")
                        runCatching { sr.destroy() }
                        speechRecognizer = null
                    }

                    override fun onResults(results: Bundle?) {
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        onSetListening(false, 0f, text)
                        if (text.isNotBlank()) onSpokenTextReady(text)
                        runCatching { sr.destroy() }
                        speechRecognizer = null
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!partial.isNullOrBlank()) onSetListening(true, rmsFlow.value, partial)
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                },
            )
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            speechRecognizer = sr
            onSetListening(true, 0.18f, "Listening offline · Release to send")
            sr.startListening(intent)
        }
    }

    val requestMicrophone = com.nijoush.app.ui.permissions.rememberGuardedPermissionRequest(
        permission = Manifest.permission.RECORD_AUDIO,
        featureLabel = "Microphone",
        onGranted = {},
    )

    // RMS amplitude sampler for Online MediaRecorder orb visual (no premature silence auto-stop)
    LaunchedEffect(uiState.isListening, uiState.isOnlineMode) {
        if (uiState.isListening && uiState.isOnlineMode) {
            while (true) {
                delay(120L)
                val amp = runCatching { mediaRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                val n = min(1f, amp / 12000f).coerceAtLeast(0.06f)
                onUpdateRms(n)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopAllCapture(deliverAudio = false) }
    }

    val headerBackdrop = rememberLayerBackdrop()

    Box(modifier = Modifier.fillMaxSize()) {
        // Single flat shared Patient Hub ambient gradient layer (fast & consistent across app)
        NijoushAmbientBackground(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(headerBackdrop),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 1. Sticky Liquid Glass Top Bar (Back · Adaptive Patient Pill · Online/Offline + Mute)
            val patient = uiState.patientDetails?.patient
            val patientPillText = remember(patient?.fullNameOrAlias, patient?.ageYears) {
                if (patient != null) "${patient.fullNameOrAlias} · ${patient.ageYears} yrs" else "Doctor Mode"
            }
            val adaptivePillSize = remember(patientPillText) {
                when {
                    patientPillText.length > 22 -> 13.sp
                    patientPillText.length > 16 -> 14.5.sp
                    else -> 16.5.sp
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: Circular Liquid Glass Back Button
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .nijoushLiquidGlass(
                            backdrop = headerBackdrop,
                            shape = CircleShape,
                            tintColor = Color(0xBDFFFFFF),
                            blurRadius = 14.dp,
                            elevation = 3.dp,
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

                // Center: Adaptive Patient Name + Age Pill
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .nijoushLiquidGlass(
                                backdrop = headerBackdrop,
                                shape = RoundedCornerShape(50),
                                tintColor = Color(0xC8FFFFFF),
                                blurRadius = 14.dp,
                                elevation = 3.dp,
                            )
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = patientPillText,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = adaptivePillSize,
                            letterSpacing = (-0.2).sp,
                            color = PatientHubPalette.NearBlack,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Right: Refined Cloud/Local Status Pill + Mute Circle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modeBg = if (uiState.isOnlineMode) TonalAqua else TonalAmber
                    val modeInk = if (uiState.isOnlineMode) PatientHubPalette.SageDeep else PatientHubPalette.WarmGoldDeep
                    Row(
                        modifier = Modifier
                            .nijoushLiquidGlass(
                                backdrop = headerBackdrop,
                                shape = RoundedCornerShape(50),
                                tintColor = modeBg.copy(alpha = 0.88f),
                                blurRadius = 14.dp,
                                elevation = 3.dp,
                            )
                            .clickable(onClick = onToggleOnlineMode)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (uiState.isOnlineMode) Icons.Rounded.CloudDone else Icons.Rounded.Memory,
                            contentDescription = "Engine mode",
                            tint = modeInk,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (uiState.isOnlineMode) "Cloud" else "Local",
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                            color = modeInk,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .nijoushLiquidGlass(
                                backdrop = headerBackdrop,
                                shape = CircleShape,
                                tintColor = Color(0xBDFFFFFF),
                                blurRadius = 14.dp,
                                elevation = 2.dp,
                            )
                            .clickable(onClick = onToggleMute),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (uiState.isMuted) {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = "Mute",
                            tint = if (uiState.isMuted) CrimsonText else PatientHubPalette.NearBlack,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            // 2. Clean Grouped Patient Context Overview (Allergies · Organ/Risk · Conditions)
            val allergies = uiState.patientDetails?.allergies.orEmpty()
            val conditionsList = uiState.patientDetails?.conditions.orEmpty()
                .map { it.conditionCodeOrName }
                .filterNot {
                    it.equals("CKD", ignoreCase = true) ||
                        it.equals("Liver Disease", ignoreCase = true)
                }
            val egfr = patient?.egfrValue
            val riskLabels = buildList {
                if (egfr != null) add("CKD · eGFR ${egfr.toInt()}")
                if (patient?.hasLiverDisease == true) add("Liver Disease")
                if (patient?.isPregnant == true) add("Pregnant")
            }
            if (allergies.isNotEmpty() || riskLabels.isNotEmpty() || conditionsList.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 12.dp)
                        .nijoushLiquidGlass(
                            backdrop = headerBackdrop,
                            shape = RoundedCornerShape(22.dp),
                            tintColor = Color(0xA6FFFFFF),
                            blurRadius = 18.dp,
                            refractionHeight = 9.dp,
                            refractionAmount = 15.dp,
                            elevation = 3.dp,
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Left: Allergies Group
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = if (allergies.isNotEmpty()) CrimsonText else PatientHubPalette.SageDeep,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Allergies",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 11.sp,
                                    color = PatientHubPalette.InkMuted,
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (allergies.isNotEmpty()) {
                                    allergies.joinToString(" · ") { it.substanceOrClass }
                                } else {
                                    "None documented"
                                },
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                color = if (allergies.isNotEmpty()) CrimsonText else PatientHubPalette.SageDeep,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Right: Organ & Risk Group
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.MedicalServices,
                                    contentDescription = null,
                                    tint = if (riskLabels.isNotEmpty()) AmberText else PatientHubPalette.InkMuted,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Organ & Risk",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 11.sp,
                                    color = PatientHubPalette.InkMuted,
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (riskLabels.isNotEmpty()) {
                                    riskLabels.joinToString(" · ")
                                } else {
                                    "No organ flags"
                                },
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                color = if (riskLabels.isNotEmpty()) AmberText else PatientHubPalette.InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (conditionsList.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xAAF3F6FB))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "Conditions: ${conditionsList.joinToString(" · ")}",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                color = PatientHubPalette.NearBlack,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 3. Main Scrollable Clinical Workspace (Distinct Borderless Colored Glass Sections)
            val homeReviews = uiState.reconciliationSummary?.homeMedReviews
                ?: uiState.baselineAudit?.auditedHomeItems
                ?: emptyList()
            val listState = rememberLazyListState()
            LaunchedEffect(uiState.draftItems.size) {
                if (uiState.draftItems.isNotEmpty()) {
                    listState.animateScrollToItem(0)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .animateContentSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // SECTION 1: CURRENT MEDICATIONS (Shown first for immediate baseline context)
                if (homeReviews.isNotEmpty()) {
                    item(key = "section_home") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nijoushLiquidGlass(
                                    backdrop = headerBackdrop,
                                    shape = RoundedCornerShape(26.dp),
                                    tintColor = HomeSectionGlass.copy(alpha = 0.68f),
                                    blurRadius = 18.dp,
                                    refractionHeight = 9.dp,
                                    refractionAmount = 16.dp,
                                    elevation = 4.dp,
                                )
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(PatientHubPalette.SoftBlue),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Current Medications",
                                        fontFamily = RethinkSansFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 16.5.sp,
                                        letterSpacing = (-0.2).sp,
                                        color = PatientHubPalette.NearBlack,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(GlassCardWhite)
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "${homeReviews.size} home",
                                        fontFamily = RethinkSansFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = HomeSlateHeading,
                                    )
                                }
                            }

                            homeReviews.forEach { hr ->
                                CurrentHomeMedTonalRow(
                                    review = hr,
                                    backdrop = headerBackdrop,
                                    onDecision = { dec -> onSetHomeDecision(hr.homeItem.itemId, dec) },
                                )
                            }
                        }
                    }
                }

                // SECTION 2: ACTIVE DRAFT PLAN (Below Current Medications — clean, no example commands)
                item(key = "section_draft") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nijoushLiquidGlass(
                                backdrop = headerBackdrop,
                                shape = RoundedCornerShape(26.dp),
                                tintColor = DraftSectionGlass.copy(alpha = 0.68f),
                                blurRadius = 18.dp,
                                refractionHeight = 9.dp,
                                refractionAmount = 16.dp,
                                elevation = 4.dp,
                            )
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(PatientHubPalette.SageMint),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Active Draft Plan",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.5.sp,
                                    letterSpacing = (-0.2).sp,
                                    color = PatientHubPalette.NearBlack,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(GlassCardWhite)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "${uiState.draftItems.size} ordered",
                                    fontFamily = RethinkSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp,
                                    color = PatientHubPalette.SageDeep,
                                )
                            }
                        }

                        if (uiState.draftItems.isEmpty()) {
                            EmptyDraftTonalPrompt()
                        } else {
                            uiState.draftItems.forEach { item ->
                                BorderlessDraftOrderCard(
                                    item = item,
                                    backdrop = headerBackdrop,
                                    onEditSchedule = { scheduleEditItem = item },
                                    onRemove = { onRemoveOrderItem(item.localId) },
                                    onToggleAutoStopSwap = { onToggleAutoStopSwap(item.localId) },
                                    onSafeSwap = { onOpenSafeSwap(item) },
                                    onOverrideClick = { overrideItem = item },
                                )
                            }
                        }
                    }
                }
            }

            // 4. Ephemeral Word-by-Word Live Speech & Nijoush Reply Stream
            EphemeralWordStreamCaption(
                uiState = uiState,
                userWordsFlow = userWordsFlow,
                nijoushWordsFlow = nijoushWordsFlow,
                onAddDrugManually = onAddDrugManually,
            )

            // 5. Premium Floating Liquid-Glass Bottom Voice Dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .nijoushLiquidGlass(
                        backdrop = headerBackdrop,
                        shape = RoundedCornerShape(32.dp),
                        tintColor = Color(0xD4FFFFFF),
                        blurRadius = 16.dp,
                        elevation = 5.dp,
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: Search Trigger Circle
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(TonalNeutral)
                        .clickable(onClick = onOpenSearchSheet),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search 254k Drug Index",
                        tint = PatientHubPalette.NearBlack,
                        modifier = Modifier.size(21.dp),
                    )
                }

                // Center: Primary Hold-to-Talk Voice Orb
                NijoushPulseOrb(
                    isListening = uiState.isListening,
                    isAnalyzing = uiState.isAnalyzing,
                    rmsFlow = rmsFlow,
                    hasAudioPermission = {
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                    },
                    onRequestPermission = requestMicrophone,
                    onHoldStart = { beginHoldVoiceCapture() },
                    onHoldRelease = { stopAllCapture(deliverAudio = true) },
                )

                // Right: Approve Pill CTA (Warm gold #B28B6A when active orders exist)
                val draftCount = uiState.draftItems.size
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (draftCount > 0) PatientHubPalette.WarmGold else PatientHubPalette.NearBlack,
                        )
                        .clickable(onClick = onOpenReviewSheet)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (draftCount > 0) "Approve · $draftCount" else "Approve",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = PureWhite,
                    )
                }
            }
        }
    }

    // FTS4 Drug Search Sheet
    if (uiState.showSearchSheet) {
        DrugSearchBottomSheet(
            query = uiState.searchQuery,
            results = uiState.searchResults,
            onQueryChange = onSearchQueryChange,
            onSelectDrug = onAddDrugManually,
            onDismiss = onCloseSearchSheet,
        )
    }

    // Safe Swap Alternatives Sheet
    val swapTarget = uiState.swapTargetItem
    if (swapTarget != null) {
        SafeSwapBottomSheet(
            target = swapTarget,
            alternatives = uiState.swapAlternatives,
            onPickAlternative = { onApplySafeSwap(swapTarget.localId, it) },
            onDismiss = onCloseSafeSwap,
        )
    }

    // Inline Schedule Editor Sheet
    val editTarget = scheduleEditItem
    if (editTarget != null) {
        ScheduleEditorSheet(
            item = editTarget,
            onSave = { f, t, d ->
                onUpdateSchedule(editTarget.localId, f, t, d)
                scheduleEditItem = null
            },
            onDismiss = { scheduleEditItem = null },
        )
    }

    // Clinician Override Sheet
    val overrideTarget = overrideItem
    if (overrideTarget != null) {
        OverrideReasonSheet(
            item = overrideTarget,
            onSaveReason = { reason ->
                onSetOverrideReason(overrideTarget.localId, reason)
                overrideItem = null
            },
            onDismiss = { overrideItem = null },
        )
    }

    // Final Confirmation Sheet (8-Point Verification + Continue/Start/Stop/Hold Regimen)
    val summary = uiState.reconciliationSummary
    if (uiState.showReviewSheet && summary != null) {
        FinalConfirmationSheet(
            summary = summary,
            isSaving = uiState.isSaving,
            onSetHomeDecision = onSetHomeDecision,
            onConfirmSave = onApproveAndSave,
            onDismiss = onCloseReviewSheet,
        )
    }
}

@Composable
private fun TonalChip(
    text: String,
    bg: Color,
    fg: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = fg,
        )
    }
}

@Composable
private fun CurrentHomeMedTonalRow(
    review: HomeMedReviewItem,
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop? = null,
    onDecision: (HomeMedDecision) -> Unit,
) {
    val h = review.homeItem
    val hasCritical = review.alerts.any { it.severity == "CRITICAL" } && review.decision != HomeMedDecision.STOP && !review.isAutoStoppedBySwap
    val bg = when {
        hasCritical -> TonalRose
        review.isAutoStoppedBySwap || review.decision == HomeMedDecision.STOP -> Color(0xBDFFFFFF)
        review.decision == HomeMedDecision.CONTINUE -> Color(0xE8F3FAF9)
        else -> GlassCardWhite
    }
    val saltsDisplay = review.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (backdrop != null) {
                    Modifier.nijoushLiquidGlass(
                        backdrop = backdrop,
                        shape = RoundedCornerShape(20.dp),
                        tintColor = bg.copy(alpha = 0.78f),
                        blurRadius = 16.dp,
                        refractionHeight = 8.dp,
                        refractionAmount = 14.dp,
                        elevation = 2.dp,
                    )
                } else {
                    Modifier.nijoushSoftGlassSurface(
                        shape = RoundedCornerShape(20.dp),
                        tintColor = bg,
                        elevation = 1.dp,
                    )
                },
            )
            .padding(14.dp),
    ) {
        // Top zone: Brand Name + Strength + Current Dosage Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = h.brandName,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    letterSpacing = (-0.2).sp,
                    color = PatientHubPalette.NearBlack,
                )
                if (saltsDisplay.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = saltsDisplay,
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        color = PatientHubPalette.InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (review.isAutoStoppedBySwap) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(TonalAmber)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Swapped",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.5.sp,
                        color = AmberText,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(TonalNeutral)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = h.frequencyCode.ifBlank { "OD" },
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        color = PatientHubPalette.NearBlack,
                    )
                }
            }
        }

        if (hasCritical) {
            val hazardLine = review.alerts.first { it.severity == "CRITICAL" }.clinicalSummary
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = hazardLine,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.5.sp,
                color = CrimsonText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CrimsonText)
                    .clickable { onDecision(HomeMedDecision.STOP) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Stop Medicine",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = PureWhite,
                )
            }
        } else if (!review.isAutoStoppedBySwap) {
            Spacer(modifier = Modifier.height(12.dp))
            // Bottom zone: Clearly separated equal-width 3-column decision strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(TonalNeutral)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    HomeMedDecision.CONTINUE to "Continue",
                    HomeMedDecision.HOLD to "Hold",
                    HomeMedDecision.STOP to "Stop",
                ).forEach { (dec, label) ->
                    val selected = review.decision == dec
                    val pillBg = when {
                        selected && dec == HomeMedDecision.CONTINUE -> PatientHubPalette.SageMint
                        selected && dec == HomeMedDecision.HOLD -> PatientHubPalette.WarmGold
                        selected && dec == HomeMedDecision.STOP -> CrimsonText
                        else -> Color.Transparent
                    }
                    val pillFg = when {
                        selected && dec == HomeMedDecision.CONTINUE -> PatientHubPalette.NearBlack
                        selected -> PureWhite
                        else -> PatientHubPalette.InkSecondary
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(pillBg)
                            .clickable { onDecision(dec) }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontFamily = RethinkSansFamily,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            fontSize = 12.5.sp,
                            color = pillFg,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDraftTonalPrompt() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xB8FFFFFF))
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null,
            tint = PatientHubPalette.SageDeep,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Hold the microphone below to add medicines",
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.5.sp,
            color = PatientHubPalette.InkSecondary,
        )
    }
}

@Composable
private fun BorderlessDraftOrderCard(
    item: DoctorOrderItem,
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop,
    onEditSchedule: () -> Unit,
    onRemove: () -> Unit,
    onToggleAutoStopSwap: () -> Unit,
    onSafeSwap: () -> Unit,
    onOverrideClick: () -> Unit,
) {
    val bg = when (item.safetyStatus) {
        OrderSafetyStatus.NOT_OK -> TonalRose
        OrderSafetyStatus.SWAP_WARNING, OrderSafetyStatus.CAUTION -> TonalAmber
        OrderSafetyStatus.OK -> GlassCardWhite
    }
    val statusText = when (item.safetyStatus) {
        OrderSafetyStatus.OK -> "8/8 Clear"
        OrderSafetyStatus.NOT_OK -> "Blocked"
        OrderSafetyStatus.SWAP_WARNING -> "Replaces Home"
        OrderSafetyStatus.CAUTION -> "Note"
    }
    val statusBg = when (item.safetyStatus) {
        OrderSafetyStatus.OK -> TonalAqua
        OrderSafetyStatus.NOT_OK -> Color(0xFFF9DDD8)
        OrderSafetyStatus.SWAP_WARNING -> TonalAmber
        OrderSafetyStatus.CAUTION -> Color(0xFFEAF0FA)
    }
    val statusFg = when (item.safetyStatus) {
        OrderSafetyStatus.OK -> PetrolTeal
        OrderSafetyStatus.NOT_OK -> CrimsonText
        OrderSafetyStatus.SWAP_WARNING -> AmberText
        OrderSafetyStatus.CAUTION -> HomeSlateHeading
    }
    val saltsDisplay = item.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nijoushLiquidGlass(
                backdrop = backdrop,
                shape = RoundedCornerShape(22.dp),
                tintColor = bg.copy(alpha = 0.80f),
                blurRadius = 16.dp,
                refractionHeight = 8.dp,
                refractionAmount = 14.dp,
                elevation = 2.dp,
            )
            .padding(16.dp),
    ) {
        // ZONE 1: MEDICINE IDENTITY + STATUS
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.brandName,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                    letterSpacing = (-0.2).sp,
                    color = PatientHubPalette.NearBlack,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (saltsDisplay.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = saltsDisplay,
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        color = PatientHubPalette.InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = statusText,
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        color = statusFg,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xD8FFFFFF))
                        .clickable(onClick = onRemove),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Remove",
                        tint = PatientHubPalette.InkSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        // ZONE 2: SHORT, VISUALLY DISTINCT CLINICAL NOTE (max 1 line per alert, max 2 alerts)
        if (item.alerts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item.alerts.take(2).forEach { alert ->
                    val shortNote = alert.title.ifBlank { alert.clinicalSummary }
                    val isCrit = alert.severity == "CRITICAL"
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isCrit) Color(0xFFF9E5E1) else Color(0xE8FFFFFF))
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = shortNote,
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            color = if (isCrit) CrimsonText else AmberText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // ZONE 3: STRUCTURED DOSAGE & TIMING PANEL (Tap to edit cleanly)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xC8F3F6FB))
                .clickable(onClick = onEditSchedule)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Dosage & Timing",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    color = PatientHubPalette.InkMuted,
                )
                Text(
                    text = "Edit",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    color = HomeSlateHeading,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DraftScheduleCell(
                    label = "Dose",
                    value = item.frequencyCode.ifBlank { "Set" },
                    modifier = Modifier.weight(1f),
                )
                DraftScheduleCell(
                    label = "Timing",
                    value = item.timingInstruction?.takeIf { it.isNotBlank() } ?: "Anytime",
                    modifier = Modifier.weight(1.3f),
                )
                DraftScheduleCell(
                    label = "Duration",
                    value = item.durationDays?.let { "$it days" } ?: "Ongoing",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // ZONE 4: TARGETED ACTIONS (Only shown when conflict or swap exists)
        if (item.safetyStatus == OrderSafetyStatus.NOT_OK) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(PatientHubPalette.SageMint)
                        .clickable(onClick = onSafeSwap)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Safe Swap",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = PatientHubPalette.NearBlack,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(PureWhite)
                        .clickable(onClick = onRemove)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Remove",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = CrimsonText,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(PureWhite)
                        .clickable(onClick = onOverrideClick)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (item.overrideReason.isNullOrBlank()) "Override" else "Overridden",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        color = PatientHubPalette.InkSecondary,
                    )
                }
            }
        } else if (item.matchedHomeSwapIds.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            val homeBrand = item.alerts.firstOrNull { !it.matchedHomeBrand.isNullOrBlank() }?.matchedHomeBrand ?: "Home Med"
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (item.autoStopHomeSwap) PatientHubPalette.SageMint else PureWhite)
                    .clickable(onClick = onToggleAutoStopSwap)
                    .padding(horizontal = 13.dp, vertical = 7.dp),
            ) {
                Text(
                    text = if (item.autoStopHomeSwap) "Auto-Stop $homeBrand" else "Link Stop $homeBrand",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = PatientHubPalette.NearBlack,
                )
            }
        }
    }
}

@Composable
private fun DraftScheduleCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(PureWhite)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 10.sp,
            color = PatientHubPalette.InkMuted,
        )
        Text(
            text = value,
            fontFamily = RethinkSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = PatientHubPalette.NearBlack,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EphemeralWordStreamCaption(
    uiState: DoctorVoiceUiState,
    userWordsFlow: StateFlow<String>,
    nijoushWordsFlow: StateFlow<String>,
    onAddDrugManually: (DrugWithSalts) -> Unit,
) {
    val liveUserWords by userWordsFlow.collectAsState()
    val liveNijoushWords by nijoushWordsFlow.collectAsState()
    val hasWords = liveUserWords.isNotBlank() || liveNijoushWords.isNotBlank()

    AnimatedVisibility(
        visible = hasWords || uiState.isListening || uiState.isAnalyzing || uiState.verificationCandidates.isNotEmpty(),
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(500)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (liveUserWords.isNotBlank()) {
                Text(
                    text = liveUserWords,
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    color = Color(0xFF64748B),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (uiState.isAnalyzing || uiState.agentState == NijoushAgentState.PROCESSING || uiState.agentState == NijoushAgentState.EXECUTING_TOOLS) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 2.dp,
                        color = PetrolTeal,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Nijoush is checking...",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = PetrolTeal,
                    )
                }
            } else if (liveNijoushWords.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = liveNijoushWords,
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = PetrolTeal,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!uiState.isListening && !uiState.isAnalyzing && uiState.verificationCandidates.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    uiState.verificationCandidates.forEach { cand ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(TonalAqua)
                                .clickable { onAddDrugManually(cand) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "+ ${cand.drug.brandName}",
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.5.sp,
                                color = PetrolTeal,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NijoushPulseOrb(
    isListening: Boolean,
    isAnalyzing: Boolean,
    rmsFlow: StateFlow<Float>,
    hasAudioPermission: () -> Boolean,
    onRequestPermission: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldRelease: () -> Unit,
) {
    val rmsState = rmsFlow.collectAsState()
    val inf = rememberInfiniteTransition(label = "orb")
    val pulse by inf.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.24f else 1.04f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "pulse",
    )

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            if (isListening) {
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .graphicsLayer {
                            val s = (1f + rmsState.value * 0.25f) * pulse * 0.88f
                            scaleX = s
                            scaleY = s
                        }
                        .clip(CircleShape)
                        .background(OpalescentAqua.copy(alpha = 0.24f)),
                )
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(if (isListening) Color(0xFFD92D4B) else PetrolTeal)
                    .pointerInput(isAnalyzing) {
                        if (isAnalyzing) return@pointerInput
                        detectTapGestures(
                            onPress = {
                                if (!hasAudioPermission()) {
                                    onRequestPermission()
                                    return@detectTapGestures
                                }
                                onHoldStart()
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    onHoldRelease()
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (isAnalyzing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = PureWhite,
                    )
                } else {
                    Icon(
                        imageVector = if (isListening) Icons.Outlined.Stop else Icons.Outlined.Mic,
                        contentDescription = "Hold to speak",
                        tint = PureWhite,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = when {
                isAnalyzing -> "Checking..."
                isListening -> "Release"
                else -> "Hold"
            },
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp,
            color = if (isListening) CrimsonText else NijoushColors.SlateSecondary,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrugSearchBottomSheet(
    query: String,
    results: List<DrugWithSalts>,
    onQueryChange: (String) -> Unit,
    onSelectDrug: (DrugWithSalts) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PureWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "Search 254,012 Indian Brands",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = NijoushColors.ObsidianBlack,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TonalNeutral)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = NijoushColors.SlateSecondary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(10.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = PlusJakartaSansFamily, fontSize = 15.sp, color = NijoushColors.ObsidianBlack),
                    cursorBrush = SolidColor(PetrolTeal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.height(300.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(results, key = { it.drug.drugId }) { d ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(TonalNeutral)
                            .clickable { onSelectDrug(d) }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = d.drug.brandName,
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = NijoushColors.ObsidianBlack,
                            )
                            Text(
                                text = d.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" },
                                fontFamily = PlusJakartaSansFamily,
                                fontSize = 12.5.sp,
                                color = NijoushColors.SlateSecondary,
                            )
                        }
                        Icon(Icons.Outlined.Add, contentDescription = "Add", tint = PetrolTeal)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SafeSwapBottomSheet(
    target: DoctorOrderItem,
    alternatives: List<DoctorOrderItem>,
    onPickAlternative: (DoctorOrderItem) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PureWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Verified Safe Swaps for ${target.brandName}",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = NijoushColors.ObsidianBlack,
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (alternatives.isEmpty()) {
                Text(
                    text = "No safe automatic alternatives matched. Use Search to choose manually.",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 14.sp,
                    color = NijoushColors.SlateSecondary,
                )
            } else {
                alternatives.forEach { alt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(TonalAqua)
                            .clickable { onPickAlternative(alt) }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = alt.brandName,
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = NijoushColors.ObsidianBlack,
                            )
                            Text(
                                text = alt.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" },
                                fontFamily = PlusJakartaSansFamily,
                                fontSize = 12.5.sp,
                                color = PetrolTeal,
                            )
                        }
                        Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = PetrolTeal)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditorSheet(
    item: DoctorOrderItem,
    onSave: (String, String?, Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    var freq by remember { mutableStateOf(item.frequencyCode.ifBlank { "1-0-0" }) }
    var timing by remember { mutableStateOf(item.timingInstruction) }
    var days by remember { mutableStateOf(item.durationDays) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PureWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Schedule · ${item.brandName}",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = NijoushColors.ObsidianBlack,
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text("Frequency", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = NijoushColors.SlateSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("1-0-0", "1-0-1", "1-1-1", "0-0-1", "SOS").forEach { f ->
                    val sel = freq == f
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) PetrolTeal else TonalNeutral)
                            .clickable { freq = f }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(f, fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = if (sel) PureWhite else NijoushColors.ObsidianBlack)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text("Food Timing", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = NijoushColors.SlateSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Empty Stomach", "Before Food", "After Food").forEach { t ->
                    val sel = timing == t
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) PetrolTeal else TonalNeutral)
                            .clickable { timing = if (sel) null else t }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(t, fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = if (sel) PureWhite else NijoushColors.ObsidianBlack)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text("Duration", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = NijoushColors.SlateSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 5, 7, 14, 30).forEach { d ->
                    val sel = days == d
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) PetrolTeal else TonalNeutral)
                            .clickable { days = if (sel) null else d }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("${d}d", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = if (sel) PureWhite else NijoushColors.ObsidianBlack)
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PetrolTeal)
                    .clickable { onSave(freq, timing, days) },
                contentAlignment = Alignment.Center,
            ) {
                Text("Apply Schedule", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = PureWhite)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverrideReasonSheet(
    item: DoctorOrderItem,
    onSaveReason: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var reason by remember { mutableStateOf(item.overrideReason.orEmpty()) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PureWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text("Clinical Override Justification", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = NijoushColors.ObsidianBlack)
            Spacer(modifier = Modifier.height(6.dp))
            Text("Document reason for overriding ${item.brandName} alert:", fontFamily = PlusJakartaSansFamily, fontSize = 13.sp, color = NijoushColors.SlateSecondary)
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(TonalNeutral)
                    .padding(14.dp),
            ) {
                BasicTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    textStyle = TextStyle(fontFamily = PlusJakartaSansFamily, fontSize = 14.5.sp, color = NijoushColors.ObsidianBlack),
                    cursorBrush = SolidColor(PetrolTeal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (reason.isNotBlank()) PetrolTeal else Color(0xFFCBD5E1))
                    .clickable(enabled = reason.isNotBlank()) { onSaveReason(reason.trim()) },
                contentAlignment = Alignment.Center,
            ) {
                Text("Save Override Reason", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = PureWhite)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FinalConfirmationSheet(
    summary: ReconciliationSummary,
    isSaving: Boolean,
    onSetHomeDecision: (String, HomeMedDecision) -> Unit,
    onConfirmSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val passedCount = summary.eightPointChecks.count { it.passed }
    val totalChecks = summary.eightPointChecks.size.coerceAtLeast(8)

    val homeBrandsContinuing = summary.homeMedReviews
        .filter { !it.isAutoStoppedBySwap && it.decision == HomeMedDecision.CONTINUE }
    val startNewItems = summary.evaluatedDraftItems.filter { d ->
        homeBrandsContinuing.none { it.homeItem.brandName.equals(d.brandName, ignoreCase = true) }
    }
    val stopItems = summary.homeMedReviews.filter {
        it.isAutoStoppedBySwap || it.decision == HomeMedDecision.STOP
    }
    val holdItems = summary.homeMedReviews.filter {
        !it.isAutoStoppedBySwap && it.decision == HomeMedDecision.HOLD
    }
    val undecidedItems = summary.homeMedReviews.filter {
        it.requiresClinicianDecision && it.decision == HomeMedDecision.UNDECIDED
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PureWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Final Confirmation",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                color = NijoushColors.ObsidianBlack,
            )
            Spacer(modifier = Modifier.height(12.dp))

            // 8-Point Verification Summary Banner
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (summary.canApproveOrder) TonalAqua else TonalRose)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (summary.canApproveOrder) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = if (summary.canApproveOrder) PetrolTeal else CrimsonText,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (summary.canApproveOrder) {
                        "$passedCount/$totalChecks Clinical Checks Passed"
                    } else {
                        summary.blockingReason ?: "$passedCount/$totalChecks Checks Passed"
                    },
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.5.sp,
                    color = if (summary.canApproveOrder) PetrolTeal else CrimsonText,
                )
            }

            if (summary.eightPointChecks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(TonalNeutral)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    summary.eightPointChecks.forEach { chk ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${chk.checkNumber}. ${chk.checkName}",
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.5.sp,
                                color = NijoushColors.ObsidianBlack,
                            )
                            Text(
                                text = chk.detail,
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                color = if (chk.passed) PetrolTeal else CrimsonText,
                            )
                        }
                    }
                }
            }

            // Undecided Home Items requiring quick decision right here
            if (undecidedItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text("Resolve Home Meds", fontFamily = PlusJakartaSansFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AmberText)
                Spacer(modifier = Modifier.height(6.dp))
                undecidedItems.forEach { hr ->
                    CurrentHomeMedTonalRow(
                        review = hr,
                        onDecision = { dec -> onSetHomeDecision(hr.homeItem.itemId, dec) },
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            // Grouped Regimen: CONTINUE / START NEW / STOP / HOLD
            if (homeBrandsContinuing.isNotEmpty()) {
                RegimenGroupHeader("Continue", PetrolTeal)
                homeBrandsContinuing.forEach {
                    RegimenSummaryLine(it.homeItem.brandName, "${it.homeItem.frequencyCode} · ${it.homeItem.timingInstruction ?: "As prescribed"}", TonalAqua)
                }
            }

            if (startNewItems.isNotEmpty()) {
                RegimenGroupHeader("Start New", PetrolTeal)
                startNewItems.forEach { d ->
                    val meta = listOfNotNull(d.frequencyCode, d.timingInstruction, d.durationDays?.let { "${it}d" }).joinToString(" · ")
                    RegimenSummaryLine(d.brandName, "${d.doseText} · $meta", TonalNeutral)
                }
            }

            if (stopItems.isNotEmpty()) {
                RegimenGroupHeader("Stop", CrimsonText)
                stopItems.forEach { hr ->
                    val reason = hr.swappedByBrand?.let { "Replaced by $it" } ?: hr.alerts.firstOrNull()?.title ?: "Discontinued"
                    RegimenSummaryLine(hr.homeItem.brandName, reason, TonalRose)
                }
            }

            if (holdItems.isNotEmpty()) {
                RegimenGroupHeader("Hold", AmberText)
                holdItems.forEach { hr ->
                    RegimenSummaryLine(hr.homeItem.brandName, "Temporarily held", TonalAmber)
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (summary.canApproveOrder && !isSaving) PetrolTeal else Color(0xFFCBD5E1))
                    .clickable(enabled = summary.canApproveOrder && !isSaving, onClick = onConfirmSave),
                contentAlignment = Alignment.Center,
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = PureWhite)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Check, contentDescription = null, tint = PureWhite, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Confirm & Save",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = PureWhite,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RegimenGroupHeader(title: String, color: Color) {
    Spacer(modifier = Modifier.height(14.dp))
    Text(
        text = title,
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 13.5.sp,
        color = color,
    )
    Spacer(modifier = Modifier.height(6.dp))
}

@Composable
private fun RegimenSummaryLine(brand: String, detail: String, bg: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = brand,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = NijoushColors.ObsidianBlack,
        )
        Text(
            text = detail,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            color = NijoushColors.SlateSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
