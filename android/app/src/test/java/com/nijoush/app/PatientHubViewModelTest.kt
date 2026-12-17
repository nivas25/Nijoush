package com.nijoush.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.ui.screens.module1.Module1ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PatientHubViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var db: PatientDatabase
    private lateinit var repo: PatientRepositoryImpl
    private lateinit var viewModel: Module1ViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PatientDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor { it.run() }
            .setQueryExecutor { it.run() }
            .build()
        repo = PatientRepositoryImpl(db)
        viewModel = Module1ViewModel(repo)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun liveSearch_matchesByNameBedAndDisplayCode() = runTest {
        val loaded = withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                viewModel.uiState.first { !it.isLoading }
            }
        }
        val patients = loaded.patients
        assertTrue(patients.isNotEmpty())

        val ramesh = patients.first { it.patient.fullNameOrAlias.contains("Ramesh") }
        val byName = Module1ViewModel.filterPatients(patients, "ramesh")
        assertTrue(byName.any { it.patient.patientId == ramesh.patient.patientId })

        val bed = ramesh.patient.bedOrUhid!!
        val byBed = Module1ViewModel.filterPatients(patients, bed)
        assertTrue(byBed.any { it.patient.patientId == ramesh.patient.patientId })

        val byCode = Module1ViewModel.filterPatients(patients, ramesh.patient.displayCode)
        assertEquals(1, byCode.size)
        assertEquals(ramesh.patient.patientId, byCode.first().patient.patientId)
    }

    @Test
    fun workflowProgressSteps_reflectZeroOneTwoThreeFromRoomVersionsAndHandover() = runTest {
        val created = repo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Narayana V.",
                ageYears = 61,
                sex = "M",
                bedOrUhid = "Bed-22",
            ),
        ) as DuplicateCheckResult.Created
        val pid = created.patient.patientId

        // Step 0: New patient with 0 versions
        var summary = repo.getAllPatientSummaries().first { it.patient.patientId == pid }
        assertEquals(0, summary.workflowStepsCompleted)

        // Step 1: v1 HOME_BASELINE saved
        repo.commitNewMedicationVersion(
            patientId = pid,
            versionType = VersionType.HOME_BASELINE,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.NURSE,
            clinicianName = "Sister Meena",
            summaryNote = "Home meds",
            items = listOf(
                MedicationItemDraft(
                    brandName = "Thyronorm 50",
                    salts = listOf(SaltSnapshot("Levothyroxine", "levothyroxine", "THYROID", 50.0, "mcg", 0.05, "50 mcg")),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.STRIP_CAMERA,
                ),
            ),
        )
        summary = repo.getAllPatientSummaries().first { it.patient.patientId == pid }
        assertEquals(1, summary.workflowStepsCompleted)
        assertEquals(1, summary.latestVersionMedCount)

        // Step 2: v2 DOCTOR_VOICE_ORDER saved
        val v2 = repo.commitNewMedicationVersion(
            patientId = pid,
            versionType = VersionType.DOCTOR_VOICE_ORDER,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.DOCTOR,
            clinicianName = "Dr. Vikram",
            summaryNote = "Ward round",
            items = listOf(
                MedicationItemDraft(
                    brandName = "Thyronorm 50",
                    salts = listOf(SaltSnapshot("Levothyroxine", "levothyroxine", "THYROID", 50.0, "mcg", 0.05, "50 mcg")),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.CARRIED_OVER,
                ),
            ),
        )
        summary = repo.getAllPatientSummaries().first { it.patient.patientId == pid }
        assertEquals(2, summary.workflowStepsCompleted)

        // Step 3: Handover record saved
        repo.recordHandover(
            HandoverRecordEntity(
                handoverId = UUID.randomUUID().toString(),
                patientId = pid,
                versionId = v2.versionId,
                pdfPath = "/tmp/handover.pdf",
                qrPayloadJson = "{}",
                audioLanguage = "en-IN",
                familyTeachbackConfirmed = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
        summary = repo.getAllPatientSummaries().first { it.patient.patientId == pid }
        assertEquals(3, summary.workflowStepsCompleted)
    }

    @Test
    fun archivePatient_persistsIsArchivedAndRemovesFromActiveList() = runTest {
        val loaded = withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                viewModel.uiState.first { !it.isLoading }
            }
        }
        val target = loaded.patients.first()
        val targetId = target.patient.patientId

        viewModel.archivePatient(targetId)
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                while (viewModel.uiState.value.patients.any { it.patient.patientId == targetId }) {
                    delay(20L)
                }
            }
        }

        assertFalse(viewModel.uiState.value.patients.any { it.patient.patientId == targetId })
        val persisted = repo.getPatientWithDetails(targetId)
        assertNotNull(persisted)
        assertTrue(persisted!!.patient.isArchived)
    }
}
