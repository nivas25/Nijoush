package com.nijoush.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.ai.agent.DoctorTurnJsonNormalizer
import com.nijoush.app.data.ai.agent.LiteRtLmEngineManager
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.data.local.reference.DrugReferenceDatabase
import com.nijoush.app.data.local.reference.DrugReferenceRepositoryImpl
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.domain.agent.CompactClinicalSnapshot
import com.nijoush.app.domain.agent.DoctorTurnActionType
import com.nijoush.app.domain.agent.NijoushEngineMode
import com.nijoush.app.domain.agent.NijoushIntentModel
import com.nijoush.app.domain.agent.NijoushVoiceOrchestrator
import com.nijoush.app.domain.agent.StructuredDoctorAction
import com.nijoush.app.domain.agent.StructuredDoctorTurn
import com.nijoush.app.domain.clinical.ClinicalVerificationEngine
import com.nijoush.app.domain.clinical.MathematicalDrugMatcher
import com.nijoush.app.domain.clinical.OrderSafetyStatus
import com.nijoush.app.domain.model.AllergyInput
import com.nijoush.app.domain.model.AllergySeverity
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class OnlineOfflineParityTest {

    private var refDb: DrugReferenceDatabase? = null
    private lateinit var patientDb: PatientDatabase
    private lateinit var drugRepo: DrugReferenceRepositoryImpl
    private lateinit var patientRepo: PatientRepositoryImpl
    private val engine = ClinicalVerificationEngine()

    @Before
    fun setup() {
        val dbFile = listOf(
            File("../../data/nijoush_drugs.db"),
            File("../data/nijoush_drugs.db"),
            File("data/nijoush_drugs.db"),
        ).firstOrNull { it.exists() && it.length() > 0L }
        Assume.assumeTrue("Full nijoush_drugs.db not present on host", dbFile != null)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = DrugReferenceDatabase(context = context, explicitDbFile = dbFile)
        refDb = db
        drugRepo = DrugReferenceRepositoryImpl(db)
        patientDb = Room.inMemoryDatabaseBuilder(context, PatientDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor { it.run() }
            .setQueryExecutor { it.run() }
            .build()
        patientRepo = PatientRepositoryImpl(patientDb)
    }

    @After
    fun tearDown() {
        patientDb.close()
        refDb?.close()
    }

    @Test
    fun onlineAndOfflineModelsProduceIdenticalResultForUnscheduledSafeOrderAndFollowUp() = runTest {
        val created = patientRepo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Ramesh K.",
                ageYears = 68,
                sex = "M",
                bedOrUhid = "Bed-14",
                egfrValue = 48.0,
                allergies = listOf(AllergyInput("Penicillin", "Rash", AllergySeverity.SEVERE)),
            ),
        ) as DuplicateCheckResult.Created
        val patientId = created.patient.patientId

        val telma = drugRepo.resolveBrandBestMatch("Telma-AM")!!
        patientRepo.commitNewMedicationVersion(
            patientId = patientId,
            versionType = VersionType.HOME_BASELINE,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.NURSE,
            clinicianName = "Nurse",
            summaryNote = "Home baseline",
            items = listOf(
                MedicationItemDraft(
                    refDrugId = telma.drug.drugId,
                    brandName = telma.drug.brandName,
                    salts = telma.salts,
                    doseText = telma.salts.joinToString(" + ") { it.displayStrength },
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.STRIP_CAMERA,
                ),
            ),
        )
        val details = patientRepo.getPatientWithDetails(patientId)!!
        val homeItems = patientRepo.getPatientTimeline(patientId).first().items
        val rules = drugRepo.getTier1SafetyRules()

        val turnNoDose = StructuredDoctorTurn(
            transcript = "Add Azithral 500",
            actions = listOf(
                StructuredDoctorAction(
                    type = DoctorTurnActionType.ADD_DRUG,
                    brandQuery = "Azithral 500",
                    frequencyCode = null,
                    timingInstruction = null,
                    durationDays = null,
                ),
            ),
        )
        val followUpDose = StructuredDoctorTurn(
            transcript = "Make it BD for 5 days",
            actions = listOf(
                StructuredDoctorAction(
                    type = DoctorTurnActionType.UPDATE_DOSE,
                    targetBrand = null,
                    frequencyCode = "BD",
                    durationDays = 5,
                ),
            ),
        )

        var step = 0
        val scriptedOnline = object : NijoushIntentModel {
            override val engineMode = NijoushEngineMode.ONLINE_VERTEX_AI
            override suspend fun parseTurn(snapshot: CompactClinicalSnapshot, userText: String?, audioFile: File?) =
                Result.success(if (step == 0) turnNoDose else followUpDose)
        }
        val scriptedOffline = object : NijoushIntentModel {
            override val engineMode = NijoushEngineMode.OFFLINE_GEMMA_4_E2B
            override suspend fun parseTurn(snapshot: CompactClinicalSnapshot, userText: String?, audioFile: File?) =
                Result.success(if (step == 0) turnNoDose else followUpDose)
        }

        val orchestrator = NijoushVoiceOrchestrator(
            drugRepo = drugRepo,
            verificationEngine = engine,
            vertexClient = VertexAiExpressClient(""),
            drugMatcher = MathematicalDrugMatcher(drugRepo),
            onlineModelOverride = scriptedOnline,
            offlineModelOverride = scriptedOffline,
        )

        val onlineTurn1 = orchestrator.processTextTurn("Add Azithral 500", true, details, homeItems, rules, emptyList(), emptyMap())
        val offlineTurn1 = orchestrator.processTextTurn("Add Azithral 500", false, details, homeItems, rules, emptyList(), emptyMap())

        // Neither guesses frequency; both ask follow-up & produce identical draft + reply!
        assertEquals(onlineTurn1.reply, offlineTurn1.reply)
        assertEquals(1, onlineTurn1.updatedDraft.size)
        assertEquals(1, offlineTurn1.updatedDraft.size)
        assertEquals("", onlineTurn1.updatedDraft[0].frequencyCode)
        assertEquals("", offlineTurn1.updatedDraft[0].frequencyCode)
        assertTrue(onlineTurn1.reply.contains("all clear", ignoreCase = true))
        assertTrue(onlineTurn1.reply.contains("What dose schedule", ignoreCase = true))

        // Follow-up schedule update parity
        step = 1
        val onlineTurn2 = orchestrator.processTextTurn("Make it BD for 5 days", true, details, homeItems, rules, onlineTurn1.updatedDraft, onlineTurn1.updatedHomeDecisions)
        val offlineTurn2 = orchestrator.processTextTurn("Make it BD for 5 days", false, details, homeItems, rules, offlineTurn1.updatedDraft, offlineTurn1.updatedHomeDecisions)
        assertEquals(onlineTurn2.reply, offlineTurn2.reply)
        assertEquals("1-0-1", onlineTurn2.updatedDraft[0].frequencyCode)
        assertEquals("1-0-1", offlineTurn2.updatedDraft[0].frequencyCode)
        assertEquals(5, onlineTurn2.updatedDraft[0].durationDays)
        assertEquals(5, offlineTurn2.updatedDraft[0].durationDays)
    }

    @Test
    fun penicillinAllergyTriggersIdenticalCriticalBlockAndSafeAlternativesAcrossOnlineAndOffline() = runTest {
        val created = patientRepo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Ananya S.",
                ageYears = 54,
                sex = "F",
                egfrValue = 72.0,
                allergies = listOf(AllergyInput("Penicillin", "Anaphylaxis", AllergySeverity.SEVERE)),
            ),
        ) as DuplicateCheckResult.Created
        val details = patientRepo.getPatientWithDetails(created.patient.patientId)!!
        val rules = drugRepo.getTier1SafetyRules()

        val augTurn = StructuredDoctorTurn(
            transcript = "Start Augmentin 625 BD",
            actions = listOf(
                StructuredDoctorAction(
                    type = DoctorTurnActionType.ADD_DRUG,
                    brandQuery = "Augmentin 625",
                    frequencyCode = "BD",
                ),
            ),
        )
        val orchestrator = NijoushVoiceOrchestrator(
            drugRepo = drugRepo,
            verificationEngine = engine,
            vertexClient = VertexAiExpressClient(""),
            drugMatcher = MathematicalDrugMatcher(drugRepo),
            onlineModelOverride = object : NijoushIntentModel {
                override val engineMode = NijoushEngineMode.ONLINE_VERTEX_AI
                override suspend fun parseTurn(s: CompactClinicalSnapshot, u: String?, a: File?) = Result.success(augTurn)
            },
            offlineModelOverride = object : NijoushIntentModel {
                override val engineMode = NijoushEngineMode.OFFLINE_GEMMA_4_E2B
                override suspend fun parseTurn(s: CompactClinicalSnapshot, u: String?, a: File?) = Result.success(augTurn)
            },
        )

        val onlineRes = orchestrator.processTextTurn("Start Augmentin 625 BD", true, details, emptyList(), rules, emptyList(), emptyMap())
        val offlineRes = orchestrator.processTextTurn("Start Augmentin 625 BD", false, details, emptyList(), rules, emptyList(), emptyMap())

        assertEquals(onlineRes.reply, offlineRes.reply)
        assertEquals(OrderSafetyStatus.NOT_OK, onlineRes.updatedDraft[0].safetyStatus)
        assertEquals(OrderSafetyStatus.NOT_OK, offlineRes.updatedDraft[0].safetyStatus)
        assertFalse(onlineRes.safeAlternatives.isEmpty())
        assertEquals(
            onlineRes.safeAlternatives.map { it.brandName },
            offlineRes.safeAlternatives.map { it.brandName },
        )
    }

    @Test
    fun kotlinJsonRepairFixesTruncated2BModelOutput() {
        val broken2B = """
            ```json
            {"transcript": "Add Telma AM OD", "actions": [{"type": "ADD_DRUG", "brand_query": "Telma-AM", "frequency_code": "OD",}
        """.trimIndent()
        val repaired = LiteRtLmEngineManager.extractAndRepairJsonObject(broken2B)
        assertTrue(LiteRtLmEngineManager.isBalancedJsonObject(repaired))

        val decoded = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
            .decodeFromString(StructuredDoctorTurn.serializer(), repaired)
        assertEquals("Add Telma AM OD", decoded.transcript)
        assertEquals(1, decoded.actions.size)
        assertEquals("Telma-AM", decoded.actions[0].brandQuery)
        assertEquals("OD", decoded.actions[0].frequencyCode)
    }

    @Test
    fun offlineNormalizerRescues2BAliasKeysAndTranscriptOnlyOutputs() = runTest {
        val snap = CompactClinicalSnapshot("PATIENT: 68y M | Allergies:Penicillin", null)
        val aliasJson = """{"utterance":"Add Dolo 650","actions":[{"action":"ADD","medicine":"Dolo 650"}]}"""
        val res1 = DoctorTurnJsonNormalizer.decodeOrRescue(aliasJson, snap)
        assertEquals(1, res1.actions.size)
        assertEquals(DoctorTurnActionType.ADD_DRUG, res1.actions[0].type)
        assertEquals("Dolo 650", res1.actions[0].brandQuery)

        val transcriptOnly = """{"transcript":"Stop Combiflam","actions":[]}"""
        val res2 = DoctorTurnJsonNormalizer.decodeOrRescue(transcriptOnly, snap)
        assertEquals(1, res2.actions.size)
        assertEquals(DoctorTurnActionType.SET_HOME_STATUS, res2.actions[0].type)
        assertEquals("STOP", res2.actions[0].homeStatus)
    }

    @Test
    fun nijoushPersonaSummaryAndProfanityEmptyTargetSafetyWorkCleanly() = runTest {
        val created = patientRepo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Ramesh K.",
                ageYears = 68,
                sex = "M",
                bedOrUhid = "Bed-14",
                egfrValue = 48.0,
                allergies = listOf(AllergyInput("Penicillin", "Rash", AllergySeverity.SEVERE)),
            ),
        ) as DuplicateCheckResult.Created
        val patientId = created.patient.patientId
        val telma = drugRepo.resolveBrandBestMatch("Telma-AM")!!
        val combiflam = drugRepo.resolveBrandBestMatch("Combiflam")!!
        patientRepo.commitNewMedicationVersion(
            patientId = patientId,
            versionType = VersionType.HOME_BASELINE,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.NURSE,
            clinicianName = "Nurse",
            summaryNote = "Home meds",
            items = listOf(
                MedicationItemDraft(
                    refDrugId = telma.drug.drugId,
                    brandName = "Telma-AM",
                    salts = telma.salts,
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.STRIP_CAMERA,
                ),
                MedicationItemDraft(
                    refDrugId = combiflam.drug.drugId,
                    brandName = "Combiflam",
                    salts = combiflam.salts,
                    doseText = "1 tab",
                    frequencyCode = "SOS",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.VOICE_NOTE,
                ),
            ),
        )
        val details = patientRepo.getPatientWithDetails(patientId)!!
        val homeItems = patientRepo.getPatientTimeline(patientId).first().items
        val rules = drugRepo.getTier1SafetyRules()

        val orchestrator = NijoushVoiceOrchestrator(
            drugRepo = drugRepo,
            verificationEngine = engine,
            vertexClient = VertexAiExpressClient(""),
            drugMatcher = MathematicalDrugMatcher(drugRepo),
        )

        // 1. Persona / identity reply (must NOT dump patient demographics)
        val idRes = orchestrator.processTextTurn("Who are you?", false, details, homeItems, rules, emptyList(), emptyMap())
        assertTrue(idRes.reply.contains("Nijoush", ignoreCase = true))
        assertFalse(idRes.reply.contains("68-year-old", ignoreCase = true))

        // 2. Natural patient summary (clinician-friendly, non-telemetry)
        val sumRes = orchestrator.processTextTurn("Summarize the patient condition", false, details, homeItems, rules, emptyList(), emptyMap())
        assertTrue(sumRes.reply.contains("68-year-old", ignoreCase = true))
        assertTrue(sumRes.reply.contains("Penicillin", ignoreCase = true))
        assertTrue(sumRes.reply.contains("Combiflam", ignoreCase = true))

        // 3. Add a med, then test profanity + empty REMOVE_DRUG safety: must NOT delete draft item!
        val addRes = orchestrator.processTextTurn("Add Azithral 500 BD for 5 days", false, details, homeItems, rules, emptyList(), emptyMap())
        assertEquals(1, addRes.updatedDraft.size)

        val abuseRes = orchestrator.processTextTurn("tere maki chut", false, details, homeItems, rules, addRes.updatedDraft, addRes.updatedHomeDecisions)
        assertTrue(abuseRes.guardrailBlocked)
        assertEquals(1, abuseRes.updatedDraft.size)

        val emptyRemoveRes = orchestrator.executeStructuredTurn(
            turn = StructuredDoctorTurn("remove", listOf(StructuredDoctorAction(type = DoctorTurnActionType.REMOVE_DRUG, targetBrand = ""))),
            engineMode = NijoushEngineMode.OFFLINE_GEMMA_4_E2B,
            patientDetails = details,
            homeBaselineItems = homeItems,
            safetyRules = rules,
            currentDraft = addRes.updatedDraft,
            currentHomeDecisions = addRes.updatedHomeDecisions,
        )
        assertEquals(1, emptyRemoveRes.updatedDraft.size)
    }
}
