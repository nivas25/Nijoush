package com.nijoush.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nijoush.app.data.ai.DoctorSpeechPlayer
import com.nijoush.app.ui.screens.module1.AddPatientScreen
import com.nijoush.app.ui.screens.module1.Module1ViewModel
import com.nijoush.app.ui.screens.module1.ModulePlaceholderScreen
import com.nijoush.app.ui.screens.module1.PatientDetailScreen
import com.nijoush.app.ui.screens.module1.PatientDetailViewModel
import com.nijoush.app.ui.screens.module1.PatientHubScreen
import com.nijoush.app.ui.screens.module2.IntakeScreen
import com.nijoush.app.ui.screens.module2.IntakeViewModel
import com.nijoush.app.ui.screens.module3.DoctorVoiceModeScreen
import com.nijoush.app.ui.screens.module3.DoctorVoiceModeViewModel
import com.nijoush.app.ui.screens.module4.HandoverScreen
import com.nijoush.app.ui.screens.module4.HandoverViewModel
import com.nijoush.app.ui.theme.NijoushTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.WHITE,
                android.graphics.Color.WHITE,
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.WHITE,
                android.graphics.Color.WHITE,
            ),
        )
        window.decorView.post {
            (application as NijoushApplication).databaseModule.prewarmSqliteAfterFirstFrame()
        }

        val app = application as NijoushApplication
        val patientRepo = app.databaseModule.patientRepository
        val drugRepo = app.databaseModule.drugReferenceRepository
        val extractionRepo = app.databaseModule.intakeExtractionRepository
        val safetyEngine = app.databaseModule.clinicalVerificationEngine
        val copilotRepo = app.databaseModule.doctorVoiceCopilotRepository
        val orchestrator = app.databaseModule.nijoushVoiceOrchestrator
        val sharedSpeechPlayer = app.databaseModule.doctorSpeechPlayer
        val vertexClient = app.databaseModule.vertexAiClient
        val isCloudConfigured = vertexClient.isConfigured
        val modelManager = app.databaseModule.offlineModelManager
        val performanceMonitor = app.databaseModule.edgePerformanceMonitor
        val factory = Module1ViewModel.Factory(patientRepo)

        setContent {
            NijoushTheme {
                val navController = rememberNavController()
                val viewModel: Module1ViewModel = viewModel(factory = factory)
                val uiState by viewModel.uiState.collectAsState()

                NavHost(
                    navController = navController,
                    startDestination = "patient_hub",
                ) {
                    composable("patient_hub") {
                        LaunchedEffect(Unit) {
                            viewModel.loadPatients()
                        }
                        PatientHubScreen(
                            uiState = uiState,
                            onSearchQueryChange = viewModel::onSearchQueryChange,
                            onPatientClick = { summary ->
                                navController.navigate("patient_detail/${summary.patient.patientId}")
                            },
                            onAddNewPatientClick = {
                                viewModel.clearDuplicateAndError()
                                navController.navigate("add_patient")
                            },
                            onArchivePatient = viewModel::archivePatient,
                            modelManager = modelManager,
                            performanceMonitor = performanceMonitor,
                            onLoadDemoCase = viewModel::loadCleanDemoCase,
                            onClearAllPatients = viewModel::clearAllPatientProfiles,
                        )
                    }

                    composable("add_patient") {
                        AddPatientScreen(
                            uiState = uiState,
                            onCheckDuplicate = viewModel::checkInlineDuplicate,
                            onOpenExistingPatient = { existing ->
                                navController.navigate("patient_detail/${existing.patientId}") {
                                    popUpTo("add_patient") { inclusive = true }
                                }
                            },
                            onSavePatient = { fullName, bed, age, sex, allergies, hasCkd, egfr, hasLiver, isPregnant, otherConditions, allowSoftDup ->
                                viewModel.saveNewPatient(
                                    fullNameOrAlias = fullName,
                                    bedOrUhid = bed,
                                    ageText = age,
                                    sexCode = sex,
                                    selectedAllergies = allergies,
                                    hasCkd = hasCkd,
                                    egfrText = egfr,
                                    hasLiverDisease = hasLiver,
                                    isPregnant = isPregnant,
                                    otherConditions = otherConditions,
                                    allowSoftDuplicate = allowSoftDup,
                                    onSaved = { saved ->
                                        navController.navigate("patient_detail/${saved.patientId}") {
                                            popUpTo("add_patient") { inclusive = true }
                                        }
                                    },
                                )
                            },
                            onCancel = {
                                viewModel.clearDuplicateAndError()
                                navController.popBackStack()
                            },
                        )
                    }

                    composable(
                        route = "patient_detail/{patientId}",
                        arguments = listOf(navArgument("patientId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val patientId = backStackEntry.arguments?.getString("patientId").orEmpty()
                        val detailVm: PatientDetailViewModel = viewModel(
                            key = "detail_$patientId",
                            factory = PatientDetailViewModel.Factory(patientId, patientRepo),
                        )
                        val detailState by detailVm.uiState.collectAsState()

                        LaunchedEffect(backStackEntry) {
                            detailVm.refresh()
                        }

                        PatientDetailScreen(
                            uiState = detailState,
                            onBack = {
                                viewModel.loadPatients()
                                navController.popBackStack()
                            },
                            onOpenIntake = { navController.navigate("intake/$patientId") },
                            onOpenDoctorVoiceMode = { navController.navigate("doctor_voice/$patientId") },
                            onOpenHandoverPrint = { navController.navigate("handover_print/$patientId") },
                        )
                    }

                    composable(
                        route = "intake/{patientId}",
                        arguments = listOf(navArgument("patientId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val patientId = backStackEntry.arguments?.getString("patientId").orEmpty()
                        val intakeVm: IntakeViewModel = viewModel(
                            key = "intake_$patientId",
                            factory = IntakeViewModel.Factory(
                                patientId = patientId,
                                patientRepository = patientRepo,
                                drugRepo = drugRepo,
                                extractionRepo = extractionRepo,
                                isCloudConfigured = isCloudConfigured,
                            ),
                        )
                        val intakeState by intakeVm.uiState.collectAsState()

                        IntakeScreen(
                            uiState = intakeState,
                            onBack = { navController.popBackStack() },
                            onToggleOnlineMode = intakeVm::toggleOnlineMode,
                            onExtractImages = intakeVm::extractFromImages,
                            onExtractAudioFile = intakeVm::extractFromAudioFile,
                            onOfflineSpeechTranscript = intakeVm::extractFromOfflineSpeechText,
                            onManualSearchChange = intakeVm::onManualSearchQueryChange,
                            onAddManualDrug = intakeVm::addManualDrug,
                            onUpdateFrequency = intakeVm::updateFrequency,
                            onUpdateTiming = intakeVm::updateTiming,
                            onToggleTakingAsPrescribed = intakeVm::toggleTakingAsPrescribed,
                            onRemoveMedicine = intakeVm::removeMedicine,
                            onOpenVerification = intakeVm::openVerificationSheet,
                            onCloseVerification = intakeVm::closeVerificationSheet,
                            onVerifySearchChange = intakeVm::searchInVerificationSheet,
                            onConfirmVerification = intakeVm::confirmMedicineVerification,
                            onSaveBaseline = {
                                intakeVm.saveBaselineToRoom(
                                    onSaved = {
                                        viewModel.loadPatients()
                                        navController.popBackStack()
                                    },
                                )
                            },
                        )
                    }

                    composable(
                        route = "doctor_voice/{patientId}",
                        arguments = listOf(navArgument("patientId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val patientId = backStackEntry.arguments?.getString("patientId").orEmpty()
                        val doctorVm: DoctorVoiceModeViewModel = viewModel(
                            key = "doctor_$patientId",
                            factory = DoctorVoiceModeViewModel.Factory(
                                patientId = patientId,
                                patientRepository = patientRepo,
                                drugRepo = drugRepo,
                                safetyEngine = safetyEngine,
                                copilotRepo = copilotRepo,
                                speechPlayer = sharedSpeechPlayer,
                                isCloudConfigured = isCloudConfigured,
                                orchestrator = orchestrator,
                            ),
                        )
                        val doctorState by doctorVm.uiState.collectAsState()

                        DoctorVoiceModeScreen(
                            uiState = doctorState,
                            rmsFlow = doctorVm.rmsAmplitudeFlow,
                            userWordsFlow = doctorVm.liveUserWordsFlow,
                            nijoushWordsFlow = doctorVm.liveNijoushWordsFlow,
                            onBack = { navController.popBackStack() },
                            onToggleOnlineMode = doctorVm::toggleOnlineMode,
                            onToggleMute = doctorVm::toggleMute,
                            onSetListening = doctorVm::setListeningState,
                            onUpdateRms = doctorVm::updateRms,
                            onAudioCaptured = doctorVm::processAudioRecording,
                            onSpokenTextReady = { text ->
                                doctorVm.processSpokenText(text, usedOnline = false)
                            },
                            onContinueHomeMed = doctorVm::continueHomeMed,
                            onRemoveOrderItem = doctorVm::removeOrderItem,
                            onUpdateSchedule = doctorVm::updateOrderSchedule,
                            onToggleAutoStopSwap = doctorVm::toggleAutoStopHomeSwap,
                            onOpenSafeSwap = doctorVm::openSafeSwapSheet,
                            onCloseSafeSwap = doctorVm::closeSafeSwapSheet,
                            onApplySafeSwap = doctorVm::applySafeSwap,
                            onOpenSearchSheet = doctorVm::openSearchSheet,
                            onCloseSearchSheet = doctorVm::closeSearchSheet,
                            onSearchQueryChange = doctorVm::onSearchQueryChange,
                            onAddDrugManually = doctorVm::addDrugManually,
                            onOpenReviewSheet = doctorVm::openReviewSheet,
                            onCloseReviewSheet = doctorVm::closeReviewSheet,
                            onSetOverrideReason = doctorVm::setOverrideReason,
                            onSetHomeDecision = doctorVm::setHomeDecision,
                            onApproveAndSave = {
                                doctorVm.approveAndSaveOrder(
                                    onSaved = {
                                        viewModel.loadPatients()
                                        navController.popBackStack()
                                    },
                                )
                            },
                        )
                    }

                    composable(
                        route = "handover_print/{patientId}",
                        arguments = listOf(navArgument("patientId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val patientId = backStackEntry.arguments?.getString("patientId").orEmpty()
                        val handoverVm: HandoverViewModel = viewModel(
                            key = "handover_$patientId",
                            factory = HandoverViewModel.Factory(
                                application = app,
                                patientId = patientId,
                                handoverRepository = app.databaseModule.handoverRepository,
                            ),
                        )
                        HandoverScreen(
                            viewModel = handoverVm,
                            onBack = {
                                viewModel.loadPatients()
                                navController.popBackStack()
                            },
                            onHandoverSaved = {
                                viewModel.loadPatients()
                            },
                        )
                    }
                }
            }
        }
    }
}
