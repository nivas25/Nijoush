package com.nijoush.app.di

import android.content.Context
import androidx.room.Room
import com.nijoush.app.data.ai.DoctorSpeechPlayer
import com.nijoush.app.data.ai.agent.LiteRtLmEngineManager
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.data.local.reference.DrugReferenceDatabase
import com.nijoush.app.data.local.reference.DrugReferenceRepositoryImpl
import com.nijoush.app.data.model.OfflineModelManager
import com.nijoush.app.data.perf.EdgePerformanceMonitor
import com.nijoush.app.data.pdf.PdfDownloadManager
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.data.repository.DoctorVoiceCopilotRepository
import com.nijoush.app.data.repository.HandoverRepository
import com.nijoush.app.data.repository.IntakeExtractionRepositoryImpl
import com.nijoush.app.domain.agent.NijoushVoiceOrchestrator
import com.nijoush.app.domain.clinical.ClinicalSafetyEngine
import com.nijoush.app.domain.clinical.ClinicalVerificationEngine
import com.nijoush.app.domain.repository.DrugReferenceRepository
import com.nijoush.app.domain.repository.IntakeExtractionRepository
import com.nijoush.app.domain.repository.PatientRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DatabaseModule(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val patientDatabase: PatientDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            PatientDatabase::class.java,
            "patients.db",
        ).build()
    }

    val patientRepository: PatientRepository by lazy {
        PatientRepositoryImpl(
            db = patientDatabase,
            filesDir = appContext.filesDir,
            cacheDir = appContext.cacheDir,
        )
    }

    val drugReferenceDatabase: DrugReferenceDatabase by lazy {
        DrugReferenceDatabase(appContext)
    }

    val drugReferenceRepository: DrugReferenceRepository by lazy {
        DrugReferenceRepositoryImpl(drugReferenceDatabase)
    }

    val vertexAiClient: VertexAiExpressClient by lazy {
        VertexAiExpressClient()
    }

    val mathematicalDrugMatcher: com.nijoush.app.domain.clinical.MathematicalDrugMatcher by lazy {
        com.nijoush.app.domain.clinical.MathematicalDrugMatcher(drugReferenceRepository)
    }

    val intakeExtractionRepository: IntakeExtractionRepository by lazy {
        IntakeExtractionRepositoryImpl(
            context = appContext,
            drugRepo = drugReferenceRepository,
            vertexClient = vertexAiClient,
            liteRtManager = liteRtLmEngineManager,
            drugMatcher = mathematicalDrugMatcher,
        )
    }

    val clinicalVerificationEngine: ClinicalVerificationEngine by lazy {
        ClinicalVerificationEngine()
    }

    val clinicalSafetyEngine: ClinicalSafetyEngine by lazy {
        clinicalVerificationEngine
    }

    val liteRtLmEngineManager: LiteRtLmEngineManager by lazy {
        LiteRtLmEngineManager(appContext)
    }

    val offlineModelManager: OfflineModelManager by lazy {
        OfflineModelManager(appContext)
    }

    val edgePerformanceMonitor: EdgePerformanceMonitor by lazy {
        EdgePerformanceMonitor(
            context = appContext,
            drugReferenceDatabase = drugReferenceDatabase,
            engineManager = liteRtLmEngineManager,
        )
    }

    val doctorSpeechPlayer: DoctorSpeechPlayer by lazy {
        DoctorSpeechPlayer(appContext, vertexAiClient, appScope)
    }

    fun warmUpOnStartup() {
        val isRobolectric = android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        if (!isRobolectric) {
            edgePerformanceMonitor.markBaseline()
            appScope.launch {
                runCatching { drugReferenceDatabase.getReadableDatabase() }
            }
            doctorSpeechPlayer
        }
    }

    fun prewarmSqliteAfterFirstFrame() {
        appScope.launch {
            runCatching { patientDatabase.patientDao().countPatients() }
            runCatching { drugReferenceDatabase.getReadableDatabase() }
        }
    }

    val nijoushVoiceOrchestrator: NijoushVoiceOrchestrator by lazy {
        NijoushVoiceOrchestrator(
            drugRepo = drugReferenceRepository,
            verificationEngine = clinicalVerificationEngine,
            vertexClient = vertexAiClient,
            liteRtManager = liteRtLmEngineManager,
            drugMatcher = mathematicalDrugMatcher,
        )
    }

    val doctorVoiceCopilotRepository: DoctorVoiceCopilotRepository by lazy {
        DoctorVoiceCopilotRepository(
            drugRepo = drugReferenceRepository,
            safetyEngine = clinicalVerificationEngine,
            vertexClient = vertexAiClient,
        )
    }

    val pdfDownloadManager: PdfDownloadManager by lazy {
        PdfDownloadManager(appContext)
    }

    val handoverRepository: HandoverRepository by lazy {
        HandoverRepository(
            context = appContext,
            patientRepository = patientRepository,
            downloadManager = pdfDownloadManager,
        )
    }
}
