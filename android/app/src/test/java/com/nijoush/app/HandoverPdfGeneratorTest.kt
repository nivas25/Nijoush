package com.nijoush.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity
import com.nijoush.app.data.pdf.HandoverDataAssembler
import com.nijoush.app.data.pdf.NabhAuditPdfGenerator
import com.nijoush.app.data.pdf.PatientBrochurePdfGenerator
import com.nijoush.app.data.pdf.PdfDownloadManager
import com.nijoush.app.data.pdf.PdfQrRenderer
import com.nijoush.app.data.repository.HandoverRepository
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
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class HandoverPdfGeneratorTest {

    private lateinit var context: Context
    private lateinit var db: PatientDatabase
    private lateinit var repo: PatientRepositoryImpl
    private lateinit var handoverRepo: HandoverRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PatientDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor { it.run() }
            .setQueryExecutor { it.run() }
            .build()
        repo = PatientRepositoryImpl(db)
        handoverRepo = HandoverRepository(
            context = context,
            patientRepository = repo,
            downloadManager = PdfDownloadManager(context),
            brochureGenerator = PatientBrochurePdfGenerator(context) { TestPdfBackend() },
            nabhAuditGenerator = NabhAuditPdfGenerator(context) { TestPdfBackend() },
        )
        File(context.filesDir, "handover_pdfs").deleteRecursively()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun salt(name: String, value: Double, unit: String, mgEq: Double, atc: String = "UNKNOWN"): SaltSnapshot {
        val disp = if (unit.equals("mcg", ignoreCase = true)) "${value.toInt()} mcg ($mgEq mg)" else "${value.toInt()} mg"
        return SaltSnapshot(
            saltName = name,
            canonicalSalt = name.lowercase(),
            atcClass = atc,
            strengthValue = value,
            unit = unit,
            mgEquivalent = mgEq,
            displayStrength = disp,
        )
    }

    private fun itemDraft(
        brand: String,
        salts: List<SaltSnapshot>,
        freq: String,
        timing: String?,
        status: MedicationClinicalStatus,
        source: CaptureSource,
        reason: String? = null,
        durationDays: Int? = null,
    ) = MedicationItemDraft(
        brandName = brand,
        salts = salts,
        doseText = salts.joinToString(" + ") { it.displayStrength },
        frequencyCode = freq,
        timingInstruction = timing,
        route = "Oral",
        durationDays = durationDays,
        clinicalStatus = status,
        captureSource = source,
        humanVerified = true,
        changeReason = reason,
    )

    private fun assertValidPdfBytesAndSizeLimit(file: File, maxKb: Long = 600L) {
        assertTrue("Expected PDF to exist: ${file.absolutePath}", file.exists())
        assertTrue("Expected non-empty PDF: ${file.length()} bytes", file.length() > 512L)
        assertTrue(
            "Expected PDF < $maxKb KB, got ${file.length() / 1024L} KB",
            file.length() < maxKb * 1024L,
        )
        val header = file.inputStream().use { inp ->
            val buf = ByteArray(5)
            inp.read(buf)
            String(buf, Charsets.US_ASCII)
        }
        assertEquals("Expected %PDF- magic header", "%PDF-", header)
    }

    @Test
    fun standardFiveMedCase_fitsOnSinglePage_under600Kb_deduplicated_andCleanQrText() = runTest {
        val created = (
            repo.createPatientWithDuplicateCheck(
                PatientProfileInput(
                    fullNameOrAlias = "nivas",
                    ageYears = 36,
                    sex = "M",
                    bedOrUhid = "Bed-07",
                    egfrValue = 48.0,
                    hasLiverDisease = true,
                    allergies = listOf(
                        AllergyInput("Penicillin", "Rash", AllergySeverity.SEVERE),
                        AllergyInput("Sulfa", "Hives", AllergySeverity.MODERATE),
                        AllergyInput("NSAIDs", "Bronchospasm", AllergySeverity.SEVERE),
                        AllergyInput("Cephalosporins", "Rash", AllergySeverity.MODERATE),
                    ),
                    conditions = listOf(
                        ConditionInput("CKD"),
                        ConditionInput("Liver Disease"),
                        ConditionInput("Hypertension"),
                    ),
                ),
            ) as DuplicateCheckResult.Created
        ).patient

        val telista = itemDraft(
            brand = "Telista 40 Tablet",
            salts = listOf(salt("Telmisartan", 40.0, "mg", 40.0, "ARB")),
            freq = "1-0-0",
            timing = "After Food",
            status = MedicationClinicalStatus.STOPPED,
            source = CaptureSource.CARRIED_OVER,
            reason = "Discontinued at reconciliation - do not take",
        )
        val ecosprin75 = itemDraft(
            brand = "Ecosprin 75 Tablet",
            salts = listOf(salt("Aspirin", 75.0, "mg", 75.0, "ANTIPLATELET")),
            freq = "1-0-0",
            timing = "After Food",
            status = MedicationClinicalStatus.STOPPED,
            source = CaptureSource.CARRIED_OVER,
            reason = "Replaced by Ecosprin 150 Tablet - do not take both",
        )
        val dolo = itemDraft(
            brand = "Dolo 650 Tablet",
            salts = listOf(salt("Paracetamol", 650.0, "mg", 650.0)),
            freq = "1-1-1",
            timing = "After Food",
            status = MedicationClinicalStatus.NEW,
            source = CaptureSource.DOCTOR_VOICE_AI,
            durationDays = 3,
        )
        val epsinil = itemDraft(
            brand = "Epsinil 2mg Tablet",
            salts = listOf(salt("Trihexyphenidyl", 2.0, "mg", 2.0)),
            freq = "1-0-0",
            timing = "Before Food",
            status = MedicationClinicalStatus.NEW,
            source = CaptureSource.DOCTOR_VOICE_AI,
            durationDays = 7,
        )
        val ecosprin150 = itemDraft(
            brand = "Ecosprin 150 Tablet",
            salts = listOf(salt("Aspirin", 150.0, "mg", 150.0, "ANTIPLATELET")),
            freq = "OD",
            timing = "After Food",
            status = MedicationClinicalStatus.NEW,
            source = CaptureSource.DOCTOR_VOICE_AI,
        )

        val v1 = repo.commitNewMedicationVersion(
            patientId = created.patientId,
            versionType = VersionType.DOCTOR_VOICE_ORDER,
            status = VersionStatus.SIGNED_FINAL,
            createdByRole = ClinicianRole.DOCTOR,
            clinicianName = "Resident Doctor",
            summaryNote = "5-med reconciliation order",
            items = listOf(telista, ecosprin75, dolo, epsinil, ecosprin150),
        )

        val logs = listOf(
            ConflictType.HEPATIC_RISK to DoctorDecision.OVERRIDDEN_WITH_REASON,
            ConflictType.ALLERGY_CONFLICT to DoctorDecision.ACCEPTED_STOP,
            ConflictType.BRAND_SWAP to DoctorDecision.SWAPPED,
            ConflictType.INCOMPLETE_ORDER to DoctorDecision.RESTARTED,
            ConflictType.CKD_RISK to DoctorDecision.KEPT_HELD,
        ).mapIndexed { i, (cType, dec) ->
            ReconciliationAuditLogEntity(
                auditId = UUID.randomUUID().toString(),
                patientId = created.patientId,
                versionId = v1.versionId,
                conflictType = cType,
                provenanceSource = ProvenanceSource.TIER1_RULE,
                ruleOrSourceId = "RULE_CHECK_${i + 1}",
                clinicalSummary = "Check ${i + 1}: Paracetamol 650 mg reviewed for safety.",
                doctorDecision = dec,
                overrideReason = if (dec == DoctorDecision.OVERRIDDEN_WITH_REASON) "Short-term fever control" else null,
                decidedAt = System.currentTimeMillis(),
            )
        }
        repo.recordAuditLogs(logs)

        val bundle = handoverRepo.generateHandoverBundle(created.patientId)
        val model = bundle.documentModel

        // Auto-capitalized name & deduplicated conditions
        assertEquals("Nivas", model.patientNameOrAlias)
        assertEquals(listOf("CKD (eGFR 48)", "Liver Disease", "Hypertension"), model.conditionSummary)
        assertEquals(1, model.conditionSummary.count { it.contains("CKD", ignoreCase = true) })
        assertEquals(1, model.conditionSummary.count { it.contains("Liver", ignoreCase = true) })

        // Clean text spacing hygiene
        val doloEntry = model.startNewMeds.first { it.brandName.contains("Dolo") }
        assertTrue("Expected spaced salt text, got '${doloEntry.saltsFormatted}'", doloEntry.saltsFormatted.contains("Paracetamol 650 mg"))
        assertFalse(doloEntry.saltsFormatted.contains("Paracetamol650"))
        assertEquals("Stopped", HandoverDataAssembler.formatDecisionLabel(DoctorDecision.ACCEPTED_STOP))
        assertEquals("Overridden", HandoverDataAssembler.formatDecisionLabel(DoctorDecision.OVERRIDDEN_WITH_REASON))
        assertEquals("Tier-1 Safety Rule", NabhAuditPdfGenerator.provenanceLabel(ProvenanceSource.TIER1_RULE))
        assertEquals("254k Drug DB", NabhAuditPdfGenerator.provenanceLabel(ProvenanceSource.SQLITE_DRUG_DB))
        assertEquals("Reconciliation Diff", NabhAuditPdfGenerator.provenanceLabel(ProvenanceSource.DETERMINISTIC_DIFF))
        assertEquals("CDSCO Sec. 26A", NabhAuditPdfGenerator.provenanceLabel(ProvenanceSource.CDSCO_BANNED_LIST))
        assertEquals("STOPP/START v3", NabhAuditPdfGenerator.provenanceLabel(ProvenanceSource.STOPP_START_V3))
        assertEquals("STOPPED", NabhAuditPdfGenerator.decisionStamp(DoctorDecision.ACCEPTED_STOP))
        assertEquals("OVERRIDDEN", NabhAuditPdfGenerator.decisionStamp(DoctorDecision.OVERRIDDEN_WITH_REASON))
        assertEquals("0.05 mg", NabhAuditPdfGenerator.hygienic(".05 mg"))
        assertEquals("Liver Disease", NabhAuditPdfGenerator.hygienic("LiverDisease"))
        val printed = buildString {
            append(model.conditionSummary.joinToString(" "))
            append(model.allergySummary.joinToString(" "))
            model.allMatrixMeds.forEach {
                append(it.saltsFormatted)
                append(it.rationale)
                append(it.brandName)
                append(it.sourceLabel)
            }
            model.auditLogs.forEach {
                append(NabhAuditPdfGenerator.provenanceLabel(it.provenanceSource))
                append(NabhAuditPdfGenerator.decisionStamp(it.doctorDecision))
                append(NabhAuditPdfGenerator.hygienic(it.clinicalSummary))
                append(it.overrideReason.orEmpty())
            }
        }
        listOf(
            "SQLITEDRUGDB",
            "TIER1RULE",
            "DETERMINISTICDIFF",
            "OVERRIDDENWITHREASON",
            "ACCEPTEDSTOP",
            "LiverDisease",
            "NABHCompliance",
            "followlisted",
            "Paracetamol650",
        ).forEach { banned ->
            assertFalse("Printed audit text contains raw token $banned", printed.contains(banned))
        }

        // Human-readable structured Zero-PHI QR verification
        val qrText = model.zeroPhiQrJson
        assertTrue(qrText.startsWith("NIJOUSH RX v1 | ID: ${created.displayCode}"))
        assertTrue(qrText.contains("STOP TAKING:"))
        assertTrue(qrText.contains("ACTIVE MEDICINES:"))
        assertTrue(qrText.contains("Dolo 650 Tablet (Paracetamol 650 mg) | 1-1-1 | 3d"))
        assertFalse("QR must not contain patient name", qrText.contains("Nivas", ignoreCase = true))
        assertFalse("QR must not contain bed/UHID", qrText.contains("Bed-07", ignoreCase = true))

        val parsed = PdfQrRenderer.parseZeroPhiQr(qrText)
        assertEquals(1, parsed.versionNumber)
        assertEquals(created.displayCode, parsed.displayCode)
        assertEquals(2, parsed.stopMeds.size)
        assertEquals(3, parsed.activeMeds.size)

        // MUST fit on EXACTLY 1 crisp A4 page for both PDFs and stay < 600 KB
        assertValidPdfBytesAndSizeLimit(bundle.patientCarePdf.file, maxKb = 500L)
        assertValidPdfBytesAndSizeLimit(bundle.nabhAuditPdf.file, maxKb = 500L)
        assertEquals(
            "Expected 5-med Patient Care Card to fit on 1 page, got ${bundle.patientCarePdf.pageCount}",
            1,
            bundle.patientCarePdf.pageCount,
        )
        assertEquals(
            "Expected 5-med NABH Audit PDF to fit on 1 page, got ${bundle.nabhAuditPdf.pageCount}",
            1,
            bundle.nabhAuditPdf.pageCount,
        )

        println(
            "5-med Care PDF: ${bundle.patientCarePdf.pageCount} page (${bundle.patientCarePdf.byteSize / 1024L} KB / ${bundle.patientCarePdf.byteSize} bytes)",
        )
        println(
            "5-med NABH PDF: ${bundle.nabhAuditPdf.pageCount} page (${bundle.nabhAuditPdf.byteSize / 1024L} KB / ${bundle.nabhAuditPdf.byteSize} bytes)",
        )
    }

    @Test
    fun polypharmacy14Meds_breaksCleanlyAcrossMultiplePages_forBothPdfs() = runTest {
        val created = (
            repo.createPatientWithDuplicateCheck(
                PatientProfileInput(
                    fullNameOrAlias = "venkatesh b.",
                    ageYears = 74,
                    sex = "M",
                    bedOrUhid = "ICU-02",
                    egfrValue = 36.0,
                    allergies = listOf(AllergyInput("Sulfa", "Hives", AllergySeverity.MODERATE)),
                ),
            ) as DuplicateCheckResult.Created
        ).patient

        val meds = buildList {
            for (i in 1..4) {
                add(
                    itemDraft(
                        brand = "OldDrug-$i",
                        salts = listOf(salt("Telmisartan", 40.0, "mg", 40.0)),
                        freq = "1-0-0",
                        timing = "After Food",
                        status = MedicationClinicalStatus.STOPPED,
                        source = CaptureSource.CARRIED_OVER,
                        reason = "Stopped duplicate FDC #$i at discharge reconciliation review with documented clinician rationale.",
                    ),
                )
            }
            for (i in 1..5) {
                add(
                    itemDraft(
                        brand = "KeepMed-$i",
                        salts = listOf(salt("Metformin", 500.0, "mg", 500.0)),
                        freq = "1-0-1",
                        timing = "After Food",
                        status = MedicationClinicalStatus.ACTIVE,
                        source = CaptureSource.CARRIED_OVER,
                    ),
                )
            }
            for (i in 1..5) {
                add(
                    itemDraft(
                        brand = "NewWardMed-$i",
                        salts = listOf(salt("Atorvastatin", 20.0, "mg", 20.0), salt("Aspirin", 75.0, "mg", 75.0)),
                        freq = "1-1-1",
                        timing = "Before Food",
                        status = MedicationClinicalStatus.NEW,
                        source = CaptureSource.DOCTOR_VOICE_AI,
                        durationDays = 14,
                    ),
                )
            }
        }

        val v1 = repo.commitNewMedicationVersion(
            patientId = created.patientId,
            versionType = VersionType.DOCTOR_VOICE_ORDER,
            status = VersionStatus.SIGNED_FINAL,
            createdByRole = ClinicianRole.DOCTOR,
            clinicianName = "Dr. Meera Iyer",
            summaryNote = "14-drug polypharmacy reconciliation",
            items = meds,
        )

        val logs = (1..10).map { i ->
            ReconciliationAuditLogEntity(
                auditId = UUID.randomUUID().toString(),
                patientId = created.patientId,
                versionId = v1.versionId,
                conflictType = ConflictType.STOPP_GERIATRIC,
                provenanceSource = ProvenanceSource.STOPP_START_V3,
                ruleOrSourceId = "STOPP_$i",
                clinicalSummary = "Polypharmacy geriatric review finding #$i on ${created.displayCode} with eGFR 36 mL/min requiring documented renal monitoring.",
                doctorDecision = DoctorDecision.OVERRIDDEN_WITH_REASON,
                overrideReason = "Clinician documented renal dose monitoring plan for ward stay",
                decidedAt = System.currentTimeMillis(),
            )
        }
        repo.recordAuditLogs(logs)

        val bundle = handoverRepo.generateHandoverBundle(created.patientId)
        assertValidPdfBytesAndSizeLimit(bundle.patientCarePdf.file, maxKb = 500L)
        assertValidPdfBytesAndSizeLimit(bundle.nabhAuditPdf.file, maxKb = 500L)
        assertTrue(
            "Expected >= 2 pages on 14-med Care Card, got ${bundle.patientCarePdf.pageCount}",
            bundle.patientCarePdf.pageCount >= 2,
        )
        assertTrue(
            "Expected >= 2 pages on 14-med NABH Audit, got ${bundle.nabhAuditPdf.pageCount}",
            bundle.nabhAuditPdf.pageCount >= 2,
        )

        println(
            "14-med Care PDF: ${bundle.patientCarePdf.pageCount} pages (${bundle.patientCarePdf.byteSize} bytes), NABH PDF: ${bundle.nabhAuditPdf.pageCount} pages (${bundle.nabhAuditPdf.byteSize} bytes)",
        )
    }

    @Test
    fun savingNewVersionOrTogglingTeachback_regeneratesDistinctPdfArtifacts() = runTest {
        val created = (
            repo.createPatientWithDuplicateCheck(
                PatientProfileInput("meena s.", 61, "F", "Bed-08"),
            ) as DuplicateCheckResult.Created
        ).patient

        repo.commitNewMedicationVersion(
            patientId = created.patientId,
            versionType = VersionType.HOME_BASELINE,
            status = VersionStatus.CONFIRMED,
            createdByRole = ClinicianRole.NURSE,
            clinicianName = "Nurse Priya",
            summaryNote = "v1 baseline",
            items = listOf(
                itemDraft(
                    brand = "Amlong-5",
                    salts = listOf(salt("Amlodipine", 5.0, "mg", 5.0)),
                    freq = "1-0-0",
                    timing = "After Food",
                    status = MedicationClinicalStatus.ACTIVE,
                    source = CaptureSource.STRIP_CAMERA,
                ),
            ),
        )

        val v1Bundle = handoverRepo.generateHandoverBundle(created.patientId, familyTeachbackOverride = false)
        assertFalse(v1Bundle.documentModel.familyTeachbackConfirmed)

        val teachbackBundle = handoverRepo.generateHandoverBundle(created.patientId, familyTeachbackOverride = true)
        assertTrue(teachbackBundle.documentModel.familyTeachbackConfirmed)
        assertNotEquals(v1Bundle.patientCarePdf.file.absolutePath, teachbackBundle.patientCarePdf.file.absolutePath)

        repo.commitNewMedicationVersion(
            patientId = created.patientId,
            versionType = VersionType.DOCTOR_VOICE_ORDER,
            status = VersionStatus.SIGNED_FINAL,
            createdByRole = ClinicianRole.DOCTOR,
            clinicianName = "Dr. Karthik",
            summaryNote = "v2 updated",
            items = listOf(
                itemDraft(
                    brand = "Tazloc-40",
                    salts = listOf(salt("Telmisartan", 40.0, "mg", 40.0)),
                    freq = "1-0-0",
                    timing = "After Food",
                    status = MedicationClinicalStatus.NEW,
                    source = CaptureSource.DOCTOR_VOICE_AI,
                ),
            ),
        )

        val v2Bundle = handoverRepo.generateHandoverBundle(created.patientId)
        assertEquals(2, v2Bundle.documentModel.activeVersion.versionNumber)
        assertTrue(v2Bundle.patientCarePdf.file.name.contains("_v2_"))
        assertTrue(v2Bundle.nabhAuditPdf.file.name.contains("_v2_"))
        assertNotEquals(v1Bundle.patientCarePdf.file.absolutePath, v2Bundle.patientCarePdf.file.absolutePath)
    }
}
