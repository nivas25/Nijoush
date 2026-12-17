package com.nijoush.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.ui.screens.module1.PatientDetailViewModel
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PatientDetailViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var db: PatientDatabase
    private lateinit var repo: PatientRepositoryImpl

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
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun progressiveWorkflowLocks_unlockStepByStepFromRoomVersions() = runTest {
        val patient = (
            repo.createPatientWithDuplicateCheck(
                PatientProfileInput(
                    fullNameOrAlias = "Srinivas R.",
                    ageYears = 66,
                    sex = "M",
                    bedOrUhid = "Bed-09",
                ),
            ) as DuplicateCheckResult.Created
        ).patient

        val vm = PatientDetailViewModel(patient.patientId, repo)

        // State 1: Brand new patient (0 versions)
        val s0 = vm.uiState.value
        assertTrue(s0.isIntakeUnlocked)
        assertFalse(s0.hasBaseline)
        assertFalse(s0.isDoctorModeUnlocked)
        assertFalse(s0.isHandoverUnlocked)
        assertEquals(0, s0.baselineMedCount)

        // State 2: Commit v1 HOME_BASELINE -> unlocks Doctor Voice Mode only
        repo.commitNewMedicationVersion(
            patientId = patient.patientId,
            versionType = VersionType.HOME_BASELINE,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.NURSE,
            clinicianName = "Sister Anitha",
            summaryNote = "Home strips",
            items = listOf(
                MedicationItemDraft(
                    brandName = "Telma-AM",
                    salts = listOf(
                        SaltSnapshot("Telmisartan", "telmisartan", "ARB", 40.0, "mg", 40.0, "40 mg"),
                        SaltSnapshot("Amlodipine", "amlodipine", "CCB", 5.0, "mg", 5.0, "5 mg"),
                    ),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.STRIP_CAMERA,
                    humanVerified = true,
                ),
                MedicationItemDraft(
                    brandName = "Thyronorm 50",
                    salts = listOf(
                        SaltSnapshot("Levothyroxine", "levothyroxine", "THYROID_HORMONE", 50.0, "mcg", 0.05, "50 mcg"),
                    ),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.STRIP_CAMERA,
                    humanVerified = true,
                ),
            ),
        )
        vm.refresh()

        val s1 = vm.uiState.value
        assertTrue(s1.isIntakeUnlocked)
        assertTrue(s1.hasBaseline)
        assertTrue(s1.isDoctorModeUnlocked)
        assertFalse(s1.hasDoctorReconciliation)
        assertFalse(s1.isHandoverUnlocked)
        assertEquals(2, s1.baselineMedCount)

        // State 3: Commit v2 DOCTOR_VOICE_ORDER -> all 3 unlocked
        repo.commitNewMedicationVersion(
            patientId = patient.patientId,
            versionType = VersionType.DOCTOR_VOICE_ORDER,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.DOCTOR,
            clinicianName = "Dr. Karthik",
            summaryNote = "Reconciled ward order",
            items = emptyList(),
        )
        vm.refresh()

        val s2 = vm.uiState.value
        assertTrue(s2.isIntakeUnlocked)
        assertTrue(s2.isDoctorModeUnlocked)
        assertTrue(s2.hasDoctorReconciliation)
        assertTrue(s2.isHandoverUnlocked)
        assertEquals(2, s2.timeline.size)
    }
}
