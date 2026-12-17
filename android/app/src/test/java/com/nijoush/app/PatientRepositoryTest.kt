package com.nijoush.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity
import com.nijoush.app.domain.model.AllergyInput
import com.nijoush.app.domain.model.AllergySeverity
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.ConditionInput
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.DoctorDecision
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.ProvenanceSource
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class PatientRepositoryTest {

    private lateinit var db: PatientDatabase
    private lateinit var repo: PatientRepositoryImpl

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PatientDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = PatientRepositoryImpl(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun concurrentEmptySeedInsertsOneRamesh() = runTest {
        val first = async(Dispatchers.Default) { repo.ensureInitialWardSeedIfEmpty() }
        val second = async(Dispatchers.Default) { repo.ensureInitialWardSeedIfEmpty() }
        first.await()
        second.await()
        val patients = repo.getAllPatientSummaries()
        assertEquals(1, patients.size)
        assertEquals("Ramesh K.", patients.single().patient.fullNameOrAlias)
        assertEquals("Bed-14", patients.single().patient.bedOrUhid)
        assertEquals(6, patients.single().latestVersionMedCount)
    }

    @Test
    fun duplicateChecks_enforceHardAndSoftMatches() = runTest {
        val first = repo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Ramesh Rao",
                ageYears = 68,
                sex = "M",
                bedOrUhid = "WARD-B14",
                egfrValue = 48.0,
                allergies = listOf(
                    AllergyInput("Penicillin", "Rash & urticaria", AllergySeverity.SEVERE),
                ),
                conditions = listOf(
                    ConditionInput("CKD_STAGE_3", "eGFR 48.0"),
                ),
            ),
        )
        assertTrue(first is DuplicateCheckResult.Created)
        val created = (first as DuplicateCheckResult.Created).patient
        assertEquals("NJ-1001", created.displayCode)

        // Hard duplicate: exact bed_or_uhid
        val hardDup = repo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Different Alias",
                ageYears = 40,
                sex = "F",
                bedOrUhid = "ward-b14",
            ),
        )
        assertTrue(hardDup is DuplicateCheckResult.HardDuplicate)

        // Soft duplicate: same sex, age +/- 2, similar name
        val softDup = repo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Ramesh",
                ageYears = 69,
                sex = "M",
                bedOrUhid = "WARD-B15",
            ),
        )
        assertTrue(softDup is DuplicateCheckResult.SoftDuplicateCandidates)
        assertEquals(1, (softDup as DuplicateCheckResult.SoftDuplicateCandidates).candidates.size)

        // Allow soft duplicate override
        val forced = repo.createPatientWithDuplicateCheck(
            PatientProfileInput(
                fullNameOrAlias = "Ramesh",
                ageYears = 69,
                sex = "M",
                bedOrUhid = "WARD-B15",
            ),
            allowSoftDuplicateCreate = true,
        )
        assertTrue(forced is DuplicateCheckResult.Created)
        assertEquals("NJ-1002", (forced as DuplicateCheckResult.Created).patient.displayCode)
    }

    @Test
    fun medicationVersionControl_tracksLinearHistoryActiveHeadAndDiffInputs() = runTest {
        val patient = (
            repo.createPatientWithDuplicateCheck(
                PatientProfileInput(
                    fullNameOrAlias = "Ramesh Uncle",
                    ageYears = 68,
                    sex = "M",
                    bedOrUhid = "BED-14",
                    egfrValue = 48.0,
                ),
            ) as DuplicateCheckResult.Created
        ).patient

        val telmaGroupId = UUID.randomUUID().toString()
        val thyroGroupId = UUID.randomUUID().toString()

        // v1: HOME_BASELINE
        val v1 = repo.commitNewMedicationVersion(
            patientId = patient.patientId,
            versionType = VersionType.HOME_BASELINE,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.NURSE,
            clinicianName = "Sister Anitha",
            summaryNote = "Home pouch scan",
            items = listOf(
                MedicationItemDraft(
                    logicalDrugGroupId = telmaGroupId,
                    brandName = "Telma-AM",
                    salts = listOf(
                        SaltSnapshot("Telmisartan", "telmisartan", "ARB", 40.0, "mg", 40.0, "40 mg"),
                        SaltSnapshot("Amlodipine", "amlodipine", "CCB", 5.0, "mg", 5.0, "5 mg"),
                    ),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    timingInstruction = "After Food",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.STRIP_CAMERA,
                    ocrConfidence = 0.96f,
                    humanVerified = true,
                ),
                MedicationItemDraft(
                    logicalDrugGroupId = thyroGroupId,
                    brandName = "Thyronorm 50",
                    salts = listOf(
                        SaltSnapshot("Levothyroxine", "levothyroxine", "THYROID_HORMONE", 50.0, "mcg", 0.05, "50 mcg"),
                    ),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    timingInstruction = "Empty Stomach",
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = CaptureSource.STRIP_CAMERA,
                    ocrConfidence = 0.94f,
                    humanVerified = true,
                ),
            ),
        )
        assertEquals(1, v1.versionNumber)
        assertNull(v1.parentVersionId)
        assertTrue(v1.isActiveHead)

        // v2: PRESCRIPTION_UPDATE (Telma-AM held, Tazloc-40 + Amlong-5 active)
        val v2 = repo.commitNewMedicationVersion(
            patientId = patient.patientId,
            versionType = VersionType.PRESCRIPTION_UPDATE,
            status = VersionStatus.DRAFT,
            createdByRole = ClinicianRole.DOCTOR,
            clinicianName = "Dr. Karthik",
            summaryNote = "Swapped Telma-AM to hospital formulary",
            items = listOf(
                MedicationItemDraft(
                    logicalDrugGroupId = telmaGroupId,
                    brandName = "Telma-AM",
                    salts = listOf(
                        SaltSnapshot("Telmisartan", "telmisartan", "ARB", 40.0, "mg", 40.0, "40 mg"),
                        SaltSnapshot("Amlodipine", "amlodipine", "CCB", 5.0, "mg", 5.0, "5 mg"),
                    ),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.HELD,
                    captureSource = CaptureSource.CARRIED_OVER,
                    humanVerified = true,
                    changeReason = "Replaced by Tazloc-40 + Amlong-5",
                ),
                MedicationItemDraft(
                    brandName = "Tazloc-40",
                    salts = listOf(
                        SaltSnapshot("Telmisartan", "telmisartan", "ARB", 40.0, "mg", 40.0, "40 mg"),
                    ),
                    doseText = "1 tab",
                    frequencyCode = "1-0-0",
                    clinicalStatus = MedicationClinicalStatus.NEW,
                    captureSource = CaptureSource.GALLERY_UPLOAD,
                    ocrConfidence = 0.92f,
                    humanVerified = true,
                ),
            ),
        )
        assertEquals(2, v2.versionNumber)
        assertEquals(v1.versionId, v2.parentVersionId)
        assertTrue(v2.isActiveHead)

        // Timeline & head queries
        val timeline = repo.getPatientTimeline(patient.patientId)
        assertEquals(2, timeline.size)
        assertFalse(timeline[0].version.isActiveHead)
        assertTrue(timeline[1].version.isActiveHead)

        val activeMeds = repo.getCurrentActiveMeds(patient.patientId)
        assertEquals(1, activeMeds.size)
        assertEquals("Tazloc-40", activeMeds[0].brandName)

        val heldMeds = repo.getHeldHomeMeds(patient.patientId)
        assertEquals(1, heldMeds.size)
        assertEquals("Telma-AM", heldMeds[0].brandName)

        val diffInputs = repo.getVersionDiffInputs(patient.patientId, v2.versionId)
        assertNotNull(diffInputs.homeBaseline)
        assertEquals(v1.versionId, diffInputs.homeBaseline?.version?.versionId)
        assertEquals(v1.versionId, diffInputs.previousActiveHead?.version?.versionId)
        assertEquals(v2.versionId, diffInputs.draftVersion.version.versionId)

        // Audit log & handover persistence
        repo.recordAuditLogs(
            listOf(
                ReconciliationAuditLogEntity(
                    auditId = UUID.randomUUID().toString(),
                    patientId = patient.patientId,
                    versionId = v2.versionId,
                    conflictType = ConflictType.FDC_SPLIT,
                    provenanceSource = ProvenanceSource.SQLITE_DRUG_DB,
                    ruleOrSourceId = "RULE_BRAND_SWITCH_FDC_SPLIT",
                    clinicalSummary = "Telma-AM split into Tazloc-40 + Amlong-5",
                    doctorDecision = DoctorDecision.SWAPPED,
                    overrideReason = null,
                    decidedAt = System.currentTimeMillis(),
                ),
            ),
        )
        repo.recordHandover(
            HandoverRecordEntity(
                handoverId = UUID.randomUUID().toString(),
                patientId = patient.patientId,
                versionId = v2.versionId,
                pdfPath = "/files/handovers/NJ-1001_v2.pdf",
                qrPayloadJson = "{\"display_code\":\"NJ-1001\",\"version\":2}",
                audioLanguage = "te-IN",
                familyTeachbackConfirmed = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }
}
