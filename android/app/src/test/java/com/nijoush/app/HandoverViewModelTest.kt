package com.nijoush.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.data.pdf.NabhAuditPdfGenerator
import com.nijoush.app.data.pdf.PatientBrochurePdfGenerator
import com.nijoush.app.data.pdf.PdfDownloadManager
import com.nijoush.app.data.repository.HandoverRepository
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.ui.screens.module4.HandoverLanguage
import com.nijoush.app.ui.screens.module4.HandoverPdfTab
import com.nijoush.app.ui.screens.module4.HandoverViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HandoverViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: PatientDatabase
    private lateinit var repo: PatientRepositoryImpl
    private lateinit var handoverRepo: HandoverRepository

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, PatientDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor { it.run() }
            .setQueryExecutor { it.run() }
            .build()
        repo = PatientRepositoryImpl(db)
        handoverRepo = HandoverRepository(
            context = app,
            patientRepository = repo,
            downloadManager = PdfDownloadManager(app),
            brochureGenerator = PatientBrochurePdfGenerator(app) { TestPdfBackend() },
            nabhAuditGenerator = NabhAuditPdfGenerator(app) { TestPdfBackend() },
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun handoverViewModel_persistsTeachbackAndHandoverRecord_andUnlocksHubThirdStep() = runTest {
        val patient = (
            repo.createPatientWithDuplicateCheck(
                PatientProfileInput("Ramesh K.", 68, "M", "Bed-14", egfrValue = 48.0),
            ) as DuplicateCheckResult.Created
        ).patient

        repo.commitNewMedicationVersion(
            patientId = patient.patientId,
            versionType = VersionType.HOME_BASELINE,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.NURSE,
            clinicianName = "Nurse Ananya",
            summaryNote = "v1 home baseline",
            items = listOf(
                MedicationItemDraft(
                    brandName = "Combiflam",
                    salts = listOf(SaltSnapshot("Ibuprofen", "ibuprofen", "NSAID", 400.0, "mg", 400.0, "400 mg")),
                    doseText = "400 mg",
                    frequencyCode = "SOS",
                    timingInstruction = "After Food",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.VOICE_NOTE,
                ),
            ),
        )

        repo.commitNewMedicationVersion(
            patientId = patient.patientId,
            versionType = VersionType.DOCTOR_VOICE_ORDER,
            status = VersionStatus.SIGNED_FINAL,
            createdByRole = ClinicianRole.DOCTOR,
            clinicianName = "Dr. Sharma",
            summaryNote = "v2 stopped Combiflam",
            items = listOf(
                MedicationItemDraft(
                    brandName = "Combiflam",
                    salts = listOf(SaltSnapshot("Ibuprofen", "ibuprofen", "NSAID", 400.0, "mg", 400.0, "400 mg")),
                    doseText = "400 mg",
                    frequencyCode = "SOS",
                    timingInstruction = "After Food",
                    clinicalStatus = MedicationClinicalStatus.STOPPED,
                    captureSource = CaptureSource.CARRIED_OVER,
                    changeReason = "Stopped for CKD safety",
                ),
                MedicationItemDraft(
                    brandName = "Dolo 650",
                    salts = listOf(SaltSnapshot("Paracetamol", "paracetamol", "UNKNOWN", 650.0, "mg", 650.0, "650 mg")),
                    doseText = "650 mg",
                    frequencyCode = "SOS",
                    timingInstruction = "After Food",
                    clinicalStatus = MedicationClinicalStatus.NEW,
                    captureSource = CaptureSource.DOCTOR_VOICE_AI,
                    durationDays = 5,
                ),
            ),
        )

        // Before handover recorded, Hub workflowStepsCompleted is 2
        val beforeHub = repo.getAllPatientSummaries().first { it.patient.patientId == patient.patientId }
        assertEquals(2, beforeHub.workflowStepsCompleted)

        val vm = HandoverViewModel(
            application = app,
            patientId = patient.patientId,
            handoverRepository = handoverRepo,
            enableTts = false,
        )
        val loadedState = withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                vm.uiState.first { !it.isLoading }
            }
        }

        assertFalse(loadedState.isLoading)
        assertNotNull(loadedState.bundle)
        assertEquals(HandoverPdfTab.PATIENT_CARE_CARD, loadedState.activeTab)

        // Toggle family teach-back -> persists HandoverRecordEntity & refreshes PDF.
        // The Room write resumes on the test dispatcher after Dispatchers.IO, so pump
        // that dispatcher while wall-clock time passes. A one-shot StateFlow collector
        // can also observe the teach-back flag before the callback write is visible.
        val roomHookFired = java.util.concurrent.atomic.AtomicBoolean(false)
        vm.selectLanguage(HandoverLanguage.TELUGU)
        vm.toggleFamilyTeachback(true) { roomHookFired.set(true) }
        val deadline = System.currentTimeMillis() + 20_000L
        var updatedState = vm.uiState.value
        while (System.currentTimeMillis() < deadline) {
            updatedState = vm.uiState.value
            val snack = updatedState.snackbarMessage
            if (snack != null && snack.startsWith("Failed")) {
                error(snack)
            }
            if (updatedState.familyTeachbackConfirmed && roomHookFired.get()) break
            testScheduler.advanceUntilIdle()
            Thread.sleep(40)
        }
        if (!updatedState.familyTeachbackConfirmed || !roomHookFired.get()) {
            error(
                "Teach-back did not persist. confirmed=${updatedState.familyTeachbackConfirmed} " +
                    "roomHook=${roomHookFired.get()} snack=${updatedState.snackbarMessage} error=${updatedState.errorMessage}",
            )
        }

        assertTrue(roomHookFired.get())
        assertTrue(updatedState.familyTeachbackConfirmed)

        val records = repo.getHandoversForPatient(patient.patientId)
        assertEquals(1, records.size)
        assertTrue(records.first().familyTeachbackConfirmed)
        assertEquals("TE", records.first().audioLanguage)

        val afterHub = repo.getAllPatientSummaries().first { it.patient.patientId == patient.patientId }
        assertEquals(3, afterHub.workflowStepsCompleted)

        // Verify tab switch and vernacular scripts
        vm.selectTab(HandoverPdfTab.NABH_AUDIT_PDF)
        assertEquals(vm.uiState.value.bundle?.nabhAuditPdf, vm.uiState.value.activeArtifact)

        val model = vm.uiState.value.documentModel!!
        HandoverLanguage.entries.forEach { lang ->
            val script = handoverRepo.buildVernacularCareScript(model, lang.code)
            assertTrue("Expected non-empty script for ${lang.code}", script.isNotBlank())
        }
    }
}
