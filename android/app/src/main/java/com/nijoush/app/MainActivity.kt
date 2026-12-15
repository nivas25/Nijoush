package com.nijoush.app

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.nijoush.app.domain.engine.Bucket
import com.nijoush.app.domain.engine.CapturedMedItem
import com.nijoush.app.domain.engine.PatientContext
import com.nijoush.app.domain.engine.ReconciliationRequest
import com.nijoush.app.domain.engine.ReconciliationResult
import com.nijoush.app.domain.engine.Sex
import com.nijoush.app.ui.screens.BedsideCaptureScreen
import com.nijoush.app.ui.screens.ConfidenceCropModal
import com.nijoush.app.ui.screens.DashboardScreen
import com.nijoush.app.ui.screens.DoctorSignOffScreen
import com.nijoush.app.ui.screens.FamilyCardScreen
import com.nijoush.app.ui.screens.ReconciliationReviewScreen
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.NijoushTheme
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                scrim = android.graphics.Color.TRANSPARENT,
                darkScrim = android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                scrim = android.graphics.Color.TRANSPARENT,
                darkScrim = android.graphics.Color.TRANSPARENT
            )
        )
        super.onCreate(savedInstanceState)

        val app = application as NijoushApp
        setContent {
            NijoushTheme {
                NijoushNavRoot(app = app)
            }
        }
    }
}

private object Routes {
    const val DASHBOARD = "dashboard"
    const val CAPTURE = "capture"
    const val REVIEW = "review"
    const val SIGN_OFF = "sign_off"
    const val FAMILY_CARD = "family_card"
}

@Composable
private fun NijoushNavRoot(app: NijoushApp) {
    val navController = rememberNavController()
    val hazeState = rememberHazeState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var patientContext by remember { mutableStateOf(rameshUnclePatientContext()) }
    val capturedItems = remember { mutableStateListOf<CapturedMedItem>() }
    var activeResult by remember { mutableStateOf<ReconciliationResult?>(null) }
    var itemAwaitingConfirmation by remember { mutableStateOf<CapturedMedItem?>(null) }
    var pendingScanBucket by remember { mutableStateOf(Bucket.DISCHARGE) }
    var recentSessions by remember { mutableStateOf(app.sessionStore.listSessionIds()) }

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(activityResult.data)
            val pages = scanResult?.pages.orEmpty()
            scope.launch {
                for (page in pages) {
                    val image = InputImage.fromFilePath(context, page.imageUri)
                    val routed = app.ocrRouter.recognizeAndRoute(
                        image = image,
                        targetBucket = pendingScanBucket,
                        cropSourceTag = page.imageUri.lastPathSegment
                    )
                    routed.forEach { capturedItems.add(it.item) }
                }
                val firstLowConf = capturedItems.firstOrNull { it.ocrConfidence < 0.90 && !it.nurseConfirmed }
                if (firstLowConf != null) {
                    itemAwaitingConfirmation = firstLowConf
                }
            }
        }
    }

    fun executeReconciliationAndNavigate() {
        val request = ReconciliationRequest(
            patientContext = patientContext,
            capturedItems = capturedItems.toList()
        )
        val result = app.diffEngine.reconcile(request)
        activeResult = result
        app.sessionStore.saveSession(patientContext.patientAlias, result)
        recentSessions = app.sessionStore.listSessionIds()
        navController.navigate(Routes.REVIEW)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NijoushColors.CanvasPorcelain)
    ) {
        // Pure White Liquid-Glass ambient gradient backdrop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            NijoushColors.AmbientMistTop,
                            NijoushColors.CanvasPorcelain,
                            NijoushColors.AmbientMistWarm
                        )
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.DASHBOARD
            ) {
                composable(Routes.DASHBOARD) {
                    DashboardScreen(
                        hazeState = hazeState,
                        dbVersion = app.drugDatabaseHelper.getDbVersion(),
                        slmReadyOnExternalStorage = app.slmManager.isModelAvailable(),
                        recentSessionIds = recentSessions,
                        onStartNewMedRec = {
                            patientContext = PatientContext(
                                patientAlias = "Ward-Bed-08 / Adult",
                                ageYears = 58,
                                sex = Sex.M,
                                allergies = emptyList(),
                                conditions = listOf("hypertension"),
                                egfrMlMin = 72.0
                            )
                            capturedItems.clear()
                            navController.navigate(Routes.CAPTURE)
                        },
                        onRunRameshUncleDemo = {
                            patientContext = rameshUnclePatientContext()
                            capturedItems.clear()
                            capturedItems.addAll(rameshUncleCapturedItems())
                            executeReconciliationAndNavigate()
                        },
                        onOpenRecentSession = { sessionId ->
                            app.sessionStore.loadSession(sessionId)?.let { loaded ->
                                activeResult = loaded
                                navController.navigate(Routes.REVIEW)
                            }
                        }
                    )
                }

                composable(Routes.CAPTURE) {
                    BedsideCaptureScreen(
                        hazeState = hazeState,
                        patientContext = patientContext,
                        capturedItems = capturedItems,
                        onBack = { navController.popBackStack() },
                        onAddManualItem = { raw, bucket, conf ->
                            val item = app.ocrRouter.routeManualOrVoiceEntry(raw, bucket, conf)
                            capturedItems.add(item)
                            if (item.ocrConfidence < 0.90) {
                                itemAwaitingConfirmation = item
                            }
                        },
                        onLaunchDocumentScanner = { bucket ->
                            pendingScanBucket = bucket
                            val activity = context as? Activity ?: return@BedsideCaptureScreen
                            app.ocrRouter.createDocumentScannerClient(activity)
                                .getStartScanIntent(activity)
                                .addOnSuccessListener { intentSender ->
                                    scannerLauncher.launch(
                                        IntentSenderRequest.Builder(intentSender).build()
                                    )
                                }
                        },
                        onRemoveItem = { id ->
                            capturedItems.removeAll { it.itemId == id }
                        },
                        onOpenConfidenceModal = { item ->
                            itemAwaitingConfirmation = item
                        },
                        onRunReconciliation = {
                            val pending = capturedItems.firstOrNull { it.ocrConfidence < 0.90 && !it.nurseConfirmed }
                            if (pending != null) {
                                itemAwaitingConfirmation = pending
                            } else {
                                executeReconciliationAndNavigate()
                            }
                        }
                    )
                }

                composable(Routes.REVIEW) {
                    activeResult?.let { res ->
                        ReconciliationReviewScreen(
                            hazeState = hazeState,
                            result = res,
                            onBack = { navController.popBackStack() },
                            onOpenDoctorSignOff = { navController.navigate(Routes.SIGN_OFF) },
                            onOpenFamilyCard = { navController.navigate(Routes.FAMILY_CARD) }
                        )
                    }
                }

                composable(Routes.SIGN_OFF) {
                    activeResult?.let { res ->
                        DoctorSignOffScreen(
                            hazeState = hazeState,
                            result = res,
                            onBack = { navController.popBackStack() },
                            onGeneratePdf = { doc, reg ->
                                app.pdfGenerator.generate(res, doc, reg)
                            }
                        )
                    }
                }

                composable(Routes.FAMILY_CARD) {
                    activeResult?.let { res ->
                        FamilyCardScreen(
                            hazeState = hazeState,
                            result = res,
                            onBack = { navController.popBackStack() },
                            onSpeakGuidance = { text, lang ->
                                scope.launch {
                                    app.audioSpeaker.speakGuidance(text, lang)
                                }
                            },
                            onStopAudio = { app.audioSpeaker.stop() }
                        )
                    }
                }
            }
        }

        itemAwaitingConfirmation?.let { pendingItem ->
            ConfidenceCropModal(
                item = pendingItem,
                searchCatalog = { q -> app.drugDatabaseHelper.searchDrugsFts(q) },
                onConfirmBrand = { itemId, confirmedBrand ->
                    val idx = capturedItems.indexOfFirst { it.itemId == itemId }
                    if (idx >= 0) {
                        capturedItems[idx] = capturedItems[idx].copy(
                            brandQuery = confirmedBrand,
                            nurseConfirmed = true
                        )
                    }
                    itemAwaitingConfirmation = capturedItems.firstOrNull {
                        it.ocrConfidence < 0.90 && !it.nurseConfirmed
                    }
                },
                onDismiss = { itemAwaitingConfirmation = null }
            )
        }
    }
}

private fun rameshUnclePatientContext() = PatientContext(
    patientAlias = "Bed-14_Male_68y",
    ageYears = 68,
    sex = Sex.M,
    allergies = listOf("penicillin"),
    conditions = listOf("hypertension", "type_2_diabetes", "hypothyroidism", "ckd_stage_3"),
    egfrMlMin = 48.0
)

private fun rameshUncleCapturedItems(): List<CapturedMedItem> = listOf(
    CapturedMedItem("home_1", Bucket.HOME, "Telma-AM OD", "Telma-AM", "40/5 mg", 1.0, 0.98, true),
    CapturedMedItem("home_2", Bucket.HOME, "Glycomet-GP2 OD", "Glycomet-GP2", "2/500 mg", 1.0, 0.97, true),
    CapturedMedItem("home_3", Bucket.HOME, "Thyronorm 50 OD", "Thyronorm 50", "50 mcg", 1.0, 0.96, true),
    CapturedMedItem("home_4", Bucket.HOME, "Ecosprin 75 OD", "Ecosprin 75", "75 mg", 1.0, 0.99, true),
    CapturedMedItem("home_5", Bucket.HOME, "Pan-D OD", "Pan-D", "40/30 mg", 1.0, 0.96, true),
    CapturedMedItem("voice_6", Bucket.VOICE, "Combiflam BD (knee pain)", "Combiflam", "400/325 mg", 2.0, 0.95, true),
    CapturedMedItem("disc_7", Bucket.DISCHARGE, "Augmentin 625 BD", "Augmentin 625", "500/125 mg", 2.0, 0.95, true),
    CapturedMedItem("disc_8", Bucket.DISCHARGE, "Tazloc-40 OD", "Tazloc-40", "40 mg", 1.0, 0.94, true),
    CapturedMedItem("disc_9", Bucket.DISCHARGE, "Amlong-5 OD", "Amlong-5", "5 mg", 1.0, 0.96, true),
    CapturedMedItem("disc_10", Bucket.DISCHARGE, "Glycomet-GP2 OD", "Glycomet-GP2", "2/500 mg", 1.0, 0.98, true),
    CapturedMedItem("disc_11", Bucket.DISCHARGE, "Ecosprin 75 OD", "Ecosprin 75", "75 mg", 1.0, 0.99, true),
    CapturedMedItem("disc_12", Bucket.DISCHARGE, "Pantocid-D OD", "Pantocid-D", "40/30 mg", 1.0, 0.96, true)
)
