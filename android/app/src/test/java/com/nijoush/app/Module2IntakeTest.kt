package com.nijoush.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.ai.ImageSanitizer
import com.nijoush.app.data.ai.OfflineMedicationParser
import com.nijoush.app.data.ai.SanitizedImageResult
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.data.local.reference.DrugReferenceDatabase
import com.nijoush.app.data.local.reference.DrugReferenceRepositoryImpl
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.data.repository.IntakeExtractionRepositoryImpl
import com.nijoush.app.domain.agent.CompactClinicalSnapshot
import com.nijoush.app.domain.agent.NijoushSharedPrompts
import com.nijoush.app.domain.clinical.MathematicalDrugMatcher
import com.nijoush.app.domain.model.BannedFdcInfo
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.DrugSearchResult
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.ExtractionMode
import com.nijoush.app.domain.model.GroundedIntakeMedicine
import com.nijoush.app.domain.model.IntakeExtractionResult
import com.nijoush.app.domain.model.IntakeVisionResult
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.RawExtractedMedicine
import com.nijoush.app.domain.model.SafetyRuleRecord
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.repository.DrugReferenceRepository
import com.nijoush.app.domain.repository.IntakeExtractionRepository
import com.nijoush.app.ui.screens.module1.PatientDetailViewModel
import com.nijoush.app.ui.screens.module2.IntakeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import java.io.ByteArrayOutputStream
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class Module2IntakeTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var db: PatientDatabase
    private lateinit var patientRepo: PatientRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PatientDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor { it.run() }
            .setQueryExecutor { it.run() }
            .build()
        patientRepo = PatientRepositoryImpl(db)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun liveVertexAiSmokeTest_extractsStructuredIndianPrescriptionJson() = runTest {
        Assume.assumeTrue("VERTEX_AI_API_KEY not configured", BuildConfig.VERTEX_AI_API_KEY.isNotBlank())
        val client = VertexAiExpressClient()
        val parsed = client.extractFromPrescriptionText(
            "Tab Telma-AM 1-0-0 PC\nThyronorm 50mcg OD AC\nCombiflam SOS",
        )
        println("[LIVE VERTEX AI] model=${BuildConfig.VERTEX_AI_MODEL} parsed=$parsed")
        assertTrue(parsed.size >= 3)
        assertTrue(parsed.any { it.brandName.contains("Telma", ignoreCase = true) })
        assertTrue(parsed.any { it.brandName.contains("Thyronorm", ignoreCase = true) })
        assertTrue(parsed.any { it.brandName.contains("Combiflam", ignoreCase = true) })

        val t0 = System.currentTimeMillis()
        val doctorJson = client.parseDoctorTurnSingleCall(
            systemPrompt = NijoushSharedPrompts.DOCTOR_TURN_SYSTEM_PROMPT,
            snapshotBlock = "CLINICAL SNAPSHOT (Zero-PHI): 68y M | eGFR:48 | Liver:N | Preg:N | Allergies:Penicillin | Home:Telma-AM | Draft:None",
            spokenText = "Start Azithral 500",
        )
        val latencyMs = System.currentTimeMillis() - t0
        println("[LIVE VERTEX BENCHMARK] model=${BuildConfig.VERTEX_AI_MODEL} thinkingBudget=0 latency=${latencyMs}ms reply=$doctorJson")
        assertTrue(doctorJson.contains("Azithral", ignoreCase = true))
    }

    @Test
    fun imageSanitizer_rejectsBlurryImageAndAcceptsSharpStripAsPureJpeg() {
        // Blurry / flat greyscale image
        val blurryBmp = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(210, 210, 210))
        }
        val blurryBytes = ByteArrayOutputStream().apply {
            blurryBmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
        }.toByteArray()
        blurryBmp.recycle()

        val blurryRes = ImageSanitizer.sanitizeBytesForIntake(blurryBytes, checkBlur = true)
        assertTrue(blurryRes is SanitizedImageResult.Blurry)

        // Sharp high-contrast printed strip pixel pattern (> 896px edge gets scaled down <= 896px)
        val sharpW = 1200
        val sharpH = 900
        val sharpPixels = IntArray(sharpW * sharpH) { idx ->
            val x = idx % sharpW
            val y = idx / sharpW
            if (((x / 12) + (y / 12)) % 2 == 0) Color.WHITE else Color.BLACK
        }
        val sharpBmp = Bitmap.createBitmap(sharpW, sharpH, Bitmap.Config.ARGB_8888).apply {
            setPixels(sharpPixels, 0, sharpW, 0, 0, sharpW, sharpH)
        }
        val sharpBytes = ByteArrayOutputStream().apply {
            sharpBmp.compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        sharpBmp.recycle()

        val cleanRes = ImageSanitizer.sanitizeBytesForIntake(sharpBytes, checkBlur = true)
        assertTrue(cleanRes is SanitizedImageResult.Clean)
        val clean = cleanRes as SanitizedImageResult.Clean
        // Verify pure JPEG magic header (FF D8 FF)
        assertEquals(0xFF.toByte(), clean.jpegBytes[0])
        assertEquals(0xD8.toByte(), clean.jpegBytes[1])
        assertEquals(0xFF.toByte(), clean.jpegBytes[2])
        assertTrue(clean.laplacianVariance >= ImageSanitizer.DEFAULT_BLUR_VARIANCE_THRESHOLD)
    }

    @Test
    fun intakeRepository_rejectsNonMedicalImageAndFiltersNoiseViaMathematicalMatcher() = runTest {
        val dbFile = listOf(
            File("../../data/nijoush_drugs.db"),
            File("../data/nijoush_drugs.db"),
            File("data/nijoush_drugs.db"),
        ).firstOrNull { it.exists() && it.length() > 0L }
        Assume.assumeTrue("Full nijoush_drugs.db not present on host", dbFile != null)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val refDb = DrugReferenceDatabase(context = context, explicitDbFile = dbFile)
        try {
            val realDrugRepo = DrugReferenceRepositoryImpl(refDb)
            val intakeRepo = IntakeExtractionRepositoryImpl(
                context = context,
                drugRepo = realDrugRepo,
                vertexClient = VertexAiExpressClient(""),
                drugMatcher = MathematicalDrugMatcher(realDrugRepo),
            )

            // Non-medical rejection check
            val rejected = intakeRepo.evaluateIntakeVisionResult(
                visionResult = IntakeVisionResult(
                    isValidMedicalImage = false,
                    imageType = "NON_MEDICAL",
                    rejectionReason = "Photo is a selfie, not a medicine strip",
                    medicines = emptyList(),
                ),
                mode = ExtractionMode.OFFLINE_GEMMA_4_E2B,
                captureSource = CaptureSource.STRIP_CAMERA,
                previewPath = null,
            )
            assertTrue(rejected.isRejected)
            assertEquals("Photo is a selfie, not a medicine strip", rejected.rejectionReason)
            assertTrue(rejected.medicines.isEmpty())

            // Grounding: crisp Telma-AM -> auto-verified; Thyronorm 50mcg -> requires verification; hallucinated noise -> discarded
            val grounded = intakeRepo.groundRawMedicines(
                rawList = listOf(
                    RawExtractedMedicine("Telma-AM", ocrConfidence = 0.96f),
                    RawExtractedMedicine("Thyronorm 50", strengthText = "50 mcg", ocrConfidence = 0.95f),
                    RawExtractedMedicine("banana shampooxyz", ocrConfidence = 0.99f),
                ),
                captureSource = CaptureSource.STRIP_CAMERA,
            )
            assertEquals(2, grounded.size)
            assertFalse(grounded[0].requiresVerification)
            assertTrue(grounded[1].requiresVerification)
            assertTrue(grounded[1].hasMcgUnitCheck)
        } finally {
            refDb.close()
        }
    }

    @Test
    fun offlineFallbackParser_parsesIndianShorthandAndFlagsVerification() {
        val raw = "Tab Telma-AM 1-0-0\nThyronorm 50mcg OD\nCombiflam SOS"
        val parsed = OfflineMedicationParser.parseLines(raw, baseConfidence = 0.78f)
        assertEquals(3, parsed.size)
        assertEquals("Telma-AM", parsed[0].brandName)
        assertEquals("1-0-0", parsed[0].frequencyCode)
        assertEquals("Thyronorm 50", parsed[1].brandName)
        assertEquals("1-0-0", parsed[1].frequencyCode)
        assertEquals("Combiflam", parsed[2].brandName)
        assertEquals("SOS", parsed[2].frequencyCode)
        assertTrue(parsed.all { it.ocrConfidence < 0.90f })
    }

    @Test
    fun intakeViewModel_blocksUnverifiedSaveThenUnlocksDoctorModeOnSave() = runTest {
        val patient = (
            patientRepo.createPatientWithDuplicateCheck(
                PatientProfileInput("Ramesh K.", 68, "M", bedOrUhid = "Bed-14"),
            ) as DuplicateCheckResult.Created
        ).patient

        val inMemoryDrugRepo = object : DrugReferenceRepository {
            private val telma = DrugWithSalts(
                drug = DrugSearchResult(1L, "Telma-AM Tablet", "telma am tablet", "Glenmark", "15 tabs", false, false, null, "Telmisartan 40 mg + Amlodipine 5 mg", 2),
                rawComposition = "Telmisartan 40mg + Amlodipine 5mg",
                sourceProvenance = "indian_medicine_dataset",
                salts = listOf(
                    SaltSnapshot("Telmisartan", "telmisartan", "ARB", 40.0, "mg", 40.0, "40 mg"),
                    SaltSnapshot("Amlodipine", "amlodipine", "CCB", 5.0, "mg", 5.0, "5 mg"),
                ),
            )
            override suspend fun searchBrandsFts(query: String, limit: Int) = listOf(telma.drug)
            override suspend fun searchBrandsWithSalts(query: String, limit: Int) = listOf(telma)
            override suspend fun getDrugWithSalts(drugId: Long) = telma
            override suspend fun resolveBrandBestMatch(brandQuery: String) = telma
            override suspend fun checkCdscoBan(canonicalSalts: List<String>): BannedFdcInfo? = null
            override suspend fun getTier1SafetyRules(): List<SafetyRuleRecord> = emptyList()
            override suspend fun getMetadata(): Map<String, String> = emptyMap()
        }

        val fakeExtraction = object : IntakeExtractionRepository {
            override suspend fun extractFromImageUris(uris: List<android.net.Uri>, captureSource: CaptureSource) =
                IntakeExtractionResult(ExtractionMode.VERTEX_AI, emptyList())
            override suspend fun extractFromAudioFile(audioFile: File) =
                IntakeExtractionResult(ExtractionMode.VERTEX_AI, emptyList())
            override suspend fun extractFromOfflineTranscript(transcript: String): IntakeExtractionResult {
                val meds = OfflineMedicationParser.parseLines(transcript, 0.78f).map { raw ->
                    GroundedIntakeMedicine(
                        localId = "id_${raw.brandName}",
                        brandName = raw.brandName,
                        rawText = raw.rawText,
                        strengthText = raw.strengthText,
                        frequencyCode = raw.frequencyCode ?: "1-0-0",
                        timingInstruction = raw.timingInstruction,
                        route = "Oral",
                        captureSource = CaptureSource.VOICE_NOTE,
                        refDrugId = 1L,
                        matchedBrandName = "Telma-AM Tablet",
                        salts = inMemoryDrugRepo.getDrugWithSalts(1L).salts,
                        confidence = 0.78f,
                        requiresVerification = true,
                        humanVerified = false,
                    )
                }
                return IntakeExtractionResult(ExtractionMode.OFFLINE_FALLBACK, meds, transcript = transcript)
            }
            override suspend fun groundManualBrandSelection(drugId: Long, frequencyCode: String, timingInstruction: String?) = null
            override suspend fun groundRawMedicines(rawList: List<RawExtractedMedicine>, captureSource: CaptureSource, previewPath: String?, transcriptSnippet: String?) = emptyList<GroundedIntakeMedicine>()
        }

        val intakeVm = IntakeViewModel(patient.patientId, patientRepo, inMemoryDrugRepo, fakeExtraction, isCloudConfigured = true)
        intakeVm.extractFromOfflineSpeechText("Tab Telma-AM 1-0-0")

        // Unverified <90% item must block save
        assertEquals(1, intakeVm.uiState.value.medicines.size)
        assertEquals(1, intakeVm.uiState.value.unverifiedCount)
        assertFalse(intakeVm.uiState.value.canSaveBaseline)

        // Confirm medicine -> unlocks save
        intakeVm.confirmMedicineVerification("id_Telma-AM", null)
        assertEquals(0, intakeVm.uiState.value.unverifiedCount)
        assertTrue(intakeVm.uiState.value.canSaveBaseline)

        // Save baseline -> commits v1 HOME_BASELINE & unlocks Doctor Voice Mode
        var saved = false
        intakeVm.saveBaselineToRoom(onSaved = { saved = true })
        assertTrue(saved)

        val detailVm = PatientDetailViewModel(patient.patientId, patientRepo)
        assertTrue(detailVm.uiState.value.hasBaseline)
        assertTrue(detailVm.uiState.value.isDoctorModeUnlocked)
        assertFalse(detailVm.uiState.value.isHandoverUnlocked)
    }
}
