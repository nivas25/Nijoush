package com.nijoush.app.data.local.patient

import androidx.room.withTransaction
import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.local.patient.entity.MedicationVersionEntity
import com.nijoush.app.data.local.patient.entity.PatientAllergyEntity
import com.nijoush.app.data.local.patient.entity.PatientConditionEntity
import com.nijoush.app.data.local.patient.entity.PatientEntity
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity
import com.nijoush.app.domain.model.AllergyInput
import com.nijoush.app.domain.model.AllergySeverity
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.ConditionInput
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientHubSummary
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.PatientTimelineEntry
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.model.VersionDiffInputs
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.domain.repository.PatientRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class PatientRepositoryImpl(
    private val db: PatientDatabase,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val filesDir: File? = null,
    private val cacheDir: File? = null,
) : PatientRepository {

    private val patientDao = db.patientDao()
    private val versionDao = db.medicationVersionDao()
    private val seedMutex = Mutex()

    override suspend fun createPatientWithDuplicateCheck(
        input: PatientProfileInput,
        allowSoftDuplicateCreate: Boolean,
    ): DuplicateCheckResult = db.withTransaction {
        // 1. Hard duplicate check on exact bed_or_uhid
        val normalizedBed = input.bedOrUhid?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedBed != null) {
            val existing = patientDao.findByExactBedOrUhid(normalizedBed)
            if (existing != null) {
                return@withTransaction DuplicateCheckResult.HardDuplicate(existing)
            }
        }

        // 2. Soft duplicate check (same sex, age +/- 2 years, similar name/alias)
        if (!allowSoftDuplicateCreate) {
            val candidates = patientDao.findSoftDuplicateCandidates(
                sex = input.sex.trim(),
                minAge = (input.ageYears - 2).coerceAtLeast(0),
                maxAge = input.ageYears + 2,
            ).filter { candidate ->
                isSimilarName(candidate.fullNameOrAlias, input.fullNameOrAlias)
            }
            if (candidates.isNotEmpty()) {
                return@withTransaction DuplicateCheckResult.SoftDuplicateCandidates(candidates)
            }
        }

        val now = System.currentTimeMillis()
        val patientId = UUID.randomUUID().toString()
        val nextSeq = 1001 + patientDao.countPatients()
        val displayCode = "NJ-$nextSeq"

        val entity = PatientEntity(
            patientId = patientId,
            displayCode = displayCode,
            bedOrUhid = normalizedBed,
            phoneHashOrLast4 = input.phoneHashOrLast4?.trim(),
            fullNameOrAlias = input.fullNameOrAlias.trim(),
            ageYears = input.ageYears,
            sex = input.sex.trim().uppercase(),
            egfrValue = input.egfrValue,
            isPregnant = input.isPregnant,
            hasLiverDisease = input.hasLiverDisease,
            createdAt = now,
            updatedAt = now,
            isArchived = false,
        )
        patientDao.insertPatient(entity)

        if (input.allergies.isNotEmpty()) {
            patientDao.insertAllergies(
                input.allergies.map {
                    PatientAllergyEntity(
                        allergyId = UUID.randomUUID().toString(),
                        patientId = patientId,
                        substanceOrClass = it.substanceOrClass.trim(),
                        reactionDescription = it.reactionDescription.trim(),
                        severity = it.severity,
                    )
                },
            )
        }

        if (input.conditions.isNotEmpty()) {
            patientDao.insertConditions(
                input.conditions.map {
                    PatientConditionEntity(
                        conditionId = UUID.randomUUID().toString(),
                        patientId = patientId,
                        conditionCodeOrName = it.conditionCodeOrName.trim(),
                        notes = it.notes?.trim(),
                    )
                },
            )
        }

        DuplicateCheckResult.Created(entity)
    }

    override suspend fun getPatientWithDetails(patientId: String): PatientWithDetails? {
        val patient = patientDao.getPatientById(patientId) ?: return null
        return PatientWithDetails(
            patient = patient,
            allergies = patientDao.getAllergiesForPatient(patientId),
            conditions = patientDao.getConditionsForPatient(patientId),
        )
    }

    override suspend fun getAllPatientSummaries(): List<PatientHubSummary> =
        patientDao.getAllActivePatients().map { p ->
            val versions = versionDao.getVersionsForPatient(p.patientId)
            val handovers = versionDao.getHandoversForPatient(p.patientId)
            val latest = versionDao.getActiveHeadVersion(p.patientId) ?: versions.lastOrNull()
            val latestMedCount = if (latest != null) versionDao.getItemsForVersion(latest.versionId).size else 0

            val hasBaseline = versions.any {
                it.versionType == VersionType.HOME_BASELINE || it.versionNumber >= 1
            }
            val hasDoctor = hasBaseline && versions.any {
                it.versionType == VersionType.DOCTOR_VOICE_ORDER ||
                    it.versionType == VersionType.PRESCRIPTION_UPDATE ||
                    it.versionType == VersionType.FINAL_HANDOVER
            }
            val hasHandover = handovers.isNotEmpty() || versions.any {
                it.versionType == VersionType.FINAL_HANDOVER
            }
            val stepsCompleted = when {
                hasHandover -> 3
                hasDoctor -> 2
                hasBaseline -> 1
                else -> 0
            }

            PatientHubSummary(
                patient = p,
                allergies = patientDao.getAllergiesForPatient(p.patientId),
                conditions = patientDao.getConditionsForPatient(p.patientId),
                latestVersion = latest,
                latestVersionMedCount = latestMedCount,
                workflowStepsCompleted = stepsCompleted,
            )
        }

    override suspend fun archivePatient(patientId: String) {
        patientDao.archivePatient(patientId, System.currentTimeMillis())
    }

    override suspend fun getNextDisplayCode(): String =
        "NJ-${1001 + patientDao.countPatients()}"

    override suspend fun ensureInitialWardSeedIfEmpty() {
        // Hub init and the first composition both call this. The count check
        // has to sit inside the lock or a clean install inserts Ramesh twice.
        seedMutex.withLock {
            if (patientDao.countPatients() > 0) return
            if (filesDir != null && File(filesDir, SKIP_AUTOSEED).exists()) return
            insertFlagshipRamesh()
        }
    }

    override suspend fun loadCleanDemoCase(): String = seedMutex.withLock {
        val existing = patientDao.findByExactBedOrUhid(FLAGSHIP_BED)
        if (existing != null) {
            return@withLock if (existing.fullNameOrAlias.contains("Ramesh", ignoreCase = true)) {
                "Ramesh K. is already on Bed-14."
            } else {
                "Bed-14 is already assigned to ${existing.fullNameOrAlias}."
            }
        }
        insertFlagshipRamesh()
        filesDir?.let { File(it, SKIP_AUTOSEED).delete() }
        "Loaded Ramesh K. · Bed-14 · v1 home meds."
    }

    override suspend fun clearAllPatientProfiles() {
        db.withTransaction {
            versionDao.deleteAllItems()
            versionDao.detachVersionParents()
            versionDao.deleteAllHandovers()
            versionDao.deleteAllAuditLogs()
            versionDao.deleteAllVersions()
            patientDao.deleteAllAllergies()
            patientDao.deleteAllConditions()
            patientDao.deleteAllPatients()
        }
        wipeCachedPdfs()
        filesDir?.let { File(it, SKIP_AUTOSEED).writeText("cleared") }
    }

    private suspend fun insertFlagshipRamesh() = db.withTransaction {
        val now = System.currentTimeMillis()
        val displayCode = if (patientDao.countPatients() == 0) "NJ-1042" else getNextDisplayCode()
        val patientId = UUID.randomUUID().toString()
        val patient = PatientEntity(
            patientId = patientId,
            displayCode = displayCode,
            bedOrUhid = FLAGSHIP_BED,
            phoneHashOrLast4 = null,
            fullNameOrAlias = "Ramesh K.",
            ageYears = 68,
            sex = "M",
            egfrValue = 48.0,
            isPregnant = false,
            hasLiverDisease = false,
            createdAt = now,
            updatedAt = now,
        )
        patientDao.insertPatient(patient)
        patientDao.insertAllergies(
            listOf(
                PatientAllergyEntity(
                    UUID.randomUUID().toString(),
                    patientId,
                    "Penicillin",
                    "Rash & urticaria",
                    AllergySeverity.SEVERE,
                ),
            ),
        )
        patientDao.insertConditions(
            listOf(
                PatientConditionEntity(
                    UUID.randomUUID().toString(),
                    patientId,
                    "CKD",
                    "eGFR 48 mL/min",
                ),
            ),
        )
        val versionId = UUID.randomUUID().toString()
        versionDao.insertVersion(
            MedicationVersionEntity(
                versionId = versionId,
                patientId = patientId,
                versionNumber = 1,
                parentVersionId = null,
                versionType = VersionType.HOME_BASELINE,
                status = VersionStatus.CONFIRMED,
                createdByRole = ClinicianRole.NURSE,
                clinicianName = "Sister Anitha",
                summaryNote = "v1 home baseline",
                isActiveHead = true,
                createdAt = now,
                signedAt = now,
            ),
        )
        versionDao.insertItems(flagshipHomeMeds(versionId))
    }

    private fun flagshipHomeMeds(versionId: String): List<MedicationItemEntity> {
        return flagshipDrafts().map { draft ->
            MedicationItemEntity(
                itemId = UUID.randomUUID().toString(),
                versionId = versionId,
                logicalDrugGroupId = UUID.randomUUID().toString(),
                refDrugId = draft.refDrugId,
                brandName = draft.brandName,
                saltsJson = json.encodeToString(draft.salts),
                doseText = draft.doseText,
                frequencyCode = draft.frequencyCode,
                timingInstruction = draft.timingInstruction,
                route = draft.route,
                durationDays = draft.durationDays,
                clinicalStatus = draft.clinicalStatus,
                captureSource = draft.captureSource,
                ocrConfidence = draft.ocrConfidence,
                humanVerified = true,
                takingAsPrescribed = true,
                changeReason = null,
            )
        }
    }

    private fun wipeCachedPdfs() {
        listOfNotNull(
            filesDir?.let { File(it, "handover_pdfs") },
            cacheDir?.let { File(it, "handover_pdfs") },
            cacheDir?.let { File(it, "pdfs") },
        ).forEach { dir ->
            if (dir.exists()) dir.deleteRecursively()
        }
        cacheDir?.listFiles()
            ?.filter { it.isFile && it.extension.equals("pdf", ignoreCase = true) }
            ?.forEach { it.delete() }
    }

    override suspend fun commitNewMedicationVersion(
        patientId: String,
        versionType: VersionType,
        status: VersionStatus,
        createdByRole: ClinicianRole,
        clinicianName: String,
        summaryNote: String?,
        items: List<MedicationItemDraft>,
    ): MedicationVersionEntity = db.withTransaction {
        val now = System.currentTimeMillis()
        val previousHead = versionDao.getActiveHeadVersion(patientId)
        val nextVersionNumber = versionDao.getMaxVersionNumber(patientId) + 1
        val newVersionId = UUID.randomUUID().toString()

        if (previousHead != null) {
            versionDao.clearActiveHead(patientId)
        }

        val newVersion = MedicationVersionEntity(
            versionId = newVersionId,
            patientId = patientId,
            versionNumber = nextVersionNumber,
            parentVersionId = previousHead?.versionId,
            versionType = versionType,
            status = status,
            createdByRole = createdByRole,
            clinicianName = clinicianName.trim(),
            summaryNote = summaryNote?.trim(),
            isActiveHead = true,
            createdAt = now,
            signedAt = if (status == VersionStatus.SIGNED_FINAL) now else null,
        )
        versionDao.insertVersion(newVersion)

        val itemEntities = items.map { draft ->
            MedicationItemEntity(
                itemId = UUID.randomUUID().toString(),
                versionId = newVersionId,
                logicalDrugGroupId = draft.logicalDrugGroupId ?: UUID.randomUUID().toString(),
                refDrugId = draft.refDrugId,
                brandName = draft.brandName.trim(),
                saltsJson = json.encodeToString(draft.salts),
                doseText = draft.doseText.trim(),
                frequencyCode = draft.frequencyCode.trim(),
                timingInstruction = draft.timingInstruction?.trim(),
                route = draft.route.trim(),
                durationDays = draft.durationDays,
                clinicalStatus = draft.clinicalStatus,
                captureSource = draft.captureSource,
                ocrConfidence = draft.ocrConfidence,
                humanVerified = draft.humanVerified,
                takingAsPrescribed = draft.takingAsPrescribed,
                changeReason = draft.changeReason?.trim(),
            )
        }
        if (itemEntities.isNotEmpty()) {
            versionDao.insertItems(itemEntities)
        }

        newVersion
    }

    override suspend fun getPatientTimeline(patientId: String): List<PatientTimelineEntry> {
        val versions = versionDao.getVersionsForPatient(patientId)
        return versions.map { ver ->
            PatientTimelineEntry(
                version = ver,
                items = versionDao.getItemsForVersion(ver.versionId),
            )
        }
    }

    override suspend fun getCurrentActiveMeds(patientId: String): List<MedicationItemEntity> =
        versionDao.getCurrentActiveMeds(patientId)

    override suspend fun getHeldHomeMeds(patientId: String): List<MedicationItemEntity> =
        versionDao.getHeldHomeMeds(patientId)

    override suspend fun getVersionDiffInputs(
        patientId: String,
        draftVersionId: String,
    ): VersionDiffInputs {
        val homeVer = versionDao.getHomeBaselineVersion(patientId)
        val draftVer = requireNotNull(versionDao.getVersionById(draftVersionId)) {
            "Draft version $draftVersionId not found"
        }
        val prevVer = draftVer.parentVersionId?.let { versionDao.getVersionById(it) }
            ?: versionDao.getActiveHeadVersion(patientId)?.takeIf { it.versionId != draftVersionId }

        return VersionDiffInputs(
            homeBaseline = homeVer?.let { PatientTimelineEntry(it, versionDao.getItemsForVersion(it.versionId)) },
            previousActiveHead = prevVer?.let { PatientTimelineEntry(it, versionDao.getItemsForVersion(it.versionId)) },
            draftVersion = PatientTimelineEntry(draftVer, versionDao.getItemsForVersion(draftVer.versionId)),
        )
    }

    override suspend fun recordAuditLogs(logs: List<ReconciliationAuditLogEntity>) {
        if (logs.isNotEmpty()) {
            versionDao.insertAuditLogs(logs)
        }
    }

    override suspend fun getAuditLogsForPatient(patientId: String): List<ReconciliationAuditLogEntity> =
        versionDao.getAuditLogsForPatient(patientId)

    override suspend fun recordHandover(handover: HandoverRecordEntity) {
        versionDao.insertHandover(handover)
    }

    override suspend fun getHandoversForPatient(patientId: String): List<HandoverRecordEntity> =
        versionDao.getHandoversForPatient(patientId)

    private fun isSimilarName(existing: String, incoming: String): Boolean {
        val a = existing.lowercase().replace(Regex("[^a-z0-9 ]"), " ").trim().split(Regex("\\s+")).toSet()
        val b = incoming.lowercase().replace(Regex("[^a-z0-9 ]"), " ").trim().split(Regex("\\s+")).toSet()
        if (a.isEmpty() || b.isEmpty()) return false
        val intersection = a.intersect(b).size
        val minSize = minOf(a.size, b.size)
        return intersection > 0 && (intersection.toDouble() / minSize) >= 0.5
    }

    private fun flagshipDrafts(): List<MedicationItemDraft> {
        fun salt(
            name: String,
            canonical: String,
            atc: String,
            strength: Double,
            unit: String,
            mg: Double,
            display: String,
        ) = SaltSnapshot(name, canonical, atc, strength, unit, mg, display)

        fun med(
            brand: String,
            salts: List<SaltSnapshot>,
            dose: String,
            frequency: String,
            timing: String?,
            source: CaptureSource,
        ) = MedicationItemDraft(
            brandName = brand,
            salts = salts,
            doseText = dose,
            frequencyCode = frequency,
            timingInstruction = timing,
            clinicalStatus = MedicationClinicalStatus.ACTIVE,
            captureSource = source,
            humanVerified = true,
        )

        return listOf(
            med(
                "Telma-AM",
                listOf(
                    salt("Telmisartan", "telmisartan", "ARB", 40.0, "mg", 40.0, "40 mg"),
                    salt("Amlodipine", "amlodipine", "CCB", 5.0, "mg", 5.0, "5 mg"),
                ),
                "1 tab",
                "1-0-0",
                null,
                CaptureSource.STRIP_CAMERA,
            ),
            med(
                "Glycomet-GP2",
                listOf(
                    salt("Metformin", "metformin", "BIGUANIDE", 500.0, "mg", 500.0, "500 mg"),
                    salt("Glimepiride", "glimepiride", "SULFONYLUREA", 2.0, "mg", 2.0, "2 mg"),
                ),
                "1 tab",
                "1-0-0",
                "After Food",
                CaptureSource.STRIP_CAMERA,
            ),
            med(
                "Thyronorm 50 mcg",
                listOf(salt("Levothyroxine", "levothyroxine", "THYROID_HORMONE", 50.0, "mcg", 0.05, "50 mcg")),
                "1 tab",
                "1-0-0",
                "Empty Stomach",
                CaptureSource.STRIP_CAMERA,
            ),
            med(
                "Ecosprin 75",
                listOf(salt("Aspirin", "aspirin", "ANTIPLATELET", 75.0, "mg", 75.0, "75 mg")),
                "1 tab",
                "0-1-0",
                "After Food",
                CaptureSource.STRIP_CAMERA,
            ),
            med(
                "Pan-D",
                listOf(
                    salt("Pantoprazole", "pantoprazole", "PPI", 40.0, "mg", 40.0, "40 mg"),
                    salt("Domperidone", "domperidone", "PROKINETIC", 30.0, "mg", 30.0, "30 mg"),
                ),
                "1 cap",
                "1-0-0",
                "Before Food",
                CaptureSource.STRIP_CAMERA,
            ),
            med(
                "Combiflam",
                listOf(
                    salt("Ibuprofen", "ibuprofen", "NSAID", 400.0, "mg", 400.0, "400 mg"),
                    salt("Paracetamol", "paracetamol", "ANALGESIC", 325.0, "mg", 325.0, "325 mg"),
                ),
                "1 tab",
                "SOS",
                "After Food",
                CaptureSource.VOICE_NOTE,
            ),
        )
    }

    private companion object {
        const val FLAGSHIP_BED = "Bed-14"
        const val SKIP_AUTOSEED = "clinical_seed_suppressed"
    }
}
