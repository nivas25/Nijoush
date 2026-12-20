package com.nijoush.app.data.pdf

import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.local.patient.entity.MedicationVersionEntity
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity
import com.nijoush.app.domain.clinical.SaltNormalizer
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.DoctorDecision
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.PatientTimelineEntry
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.model.VersionType
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class HandoverActionCategory {
    STOP,
    CONTINUE,
    START_NEW,
    HELD,
}

data class DailyRoutineSlots(
    val morning: Boolean,
    val afternoon: Boolean,
    val night: Boolean,
    val asNeeded: Boolean,
    val summaryLabel: String,
)

data class HandoverMedEntry(
    val itemId: String,
    val brandName: String,
    val salts: List<SaltSnapshot>,
    val saltsFormatted: String,
    val doseText: String,
    val frequencyCode: String,
    val timingInstruction: String?,
    val route: String,
    val durationDays: Int?,
    val sourceLabel: String,
    val category: HandoverActionCategory,
    val rationale: String,
    val routine: DailyRoutineSlots,
)

data class HandoverDocumentModel(
    val patientId: String,
    val displayCode: String,
    val patientNameOrAlias: String,
    val ageYears: Int,
    val sex: String,
    val bedOrUhid: String?,
    val egfrValue: Double?,
    val hasLiverDisease: Boolean,
    val isPregnant: Boolean,
    val allergySummary: List<String>,
    val conditionSummary: List<String>,
    val safetyBannerText: String?,
    val activeVersion: MedicationVersionEntity,
    val baselineVersionNumber: Int?,
    val formattedDate: String,
    val formattedTimestamp: String,
    val stopMeds: List<HandoverMedEntry>,
    val continueMeds: List<HandoverMedEntry>,
    val startNewMeds: List<HandoverMedEntry>,
    val heldMeds: List<HandoverMedEntry>,
    val allMatrixMeds: List<HandoverMedEntry>,
    val auditLogs: List<ReconciliationAuditLogEntity>,
    val familyTeachbackConfirmed: Boolean,
    val zeroPhiQrJson: String,
    val contentSignature: String,
)

/**
 * Pure assembler converting live Room patient, timeline, audit, and handover entities
 * into validated, deduplicated, human-readable medical print models + Zero-PHI QR text.
 */
object HandoverDataAssembler {

    private val json = Json { ignoreUnknownKeys = true }

    fun assemble(
        patientDetails: PatientWithDetails,
        timeline: List<PatientTimelineEntry>,
        auditLogs: List<ReconciliationAuditLogEntity>,
        latestHandover: HandoverRecordEntity?,
        familyTeachbackOverride: Boolean? = null,
    ): HandoverDocumentModel {
        val activeEntry = timeline.lastOrNull { it.version.isActiveHead }
            ?: timeline.lastOrNull()
            ?: error("Cannot generate handover without an active medication version.")

        val baselineEntry = timeline.firstOrNull { it.version.versionType == VersionType.HOME_BASELINE }
        val activeVersion = activeEntry.version
        val teachback = familyTeachbackOverride ?: latestHandover?.familyTeachbackConfirmed ?: false

        val cleanPatientName = capitalizeDisplayName(patientDetails.patient.fullNameOrAlias)

        val entries = buildEntries(activeEntry, baselineEntry)
        val stopMeds = entries.filter { it.category == HandoverActionCategory.STOP }
        val continueMeds = entries.filter { it.category == HandoverActionCategory.CONTINUE }
        val startNewMeds = entries.filter { it.category == HandoverActionCategory.START_NEW }
        val heldMeds = entries.filter { it.category == HandoverActionCategory.HELD }

        val allergies = patientDetails.allergies
            .map { it.substanceOrClass.replace(Regex("(?i)\\s*allergy$"), "").trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.US) }

        val egfrValue = patientDetails.patient.egfrValue
        val hasEgfr = egfrValue != null
        val conditions = buildList {
            if (egfrValue != null) {
                val rounded = if (egfrValue % 1.0 == 0.0) egfrValue.toInt().toString() else String.format(Locale.US, "%.1f", egfrValue)
                add("CKD (eGFR $rounded)")
            }
            if (patientDetails.patient.hasLiverDisease) add("Liver Disease")
            if (patientDetails.patient.isPregnant) add("Pregnant")
            patientDetails.conditions.forEach { cond ->
                val raw = cond.conditionCodeOrName.trim()
                val skipCkd = hasEgfr && raw.equals("CKD", ignoreCase = true)
                val skipLiver = patientDetails.patient.hasLiverDisease && raw.equals("Liver Disease", ignoreCase = true)
                if (raw.isNotBlank() && !skipCkd && !skipLiver) {
                    add(raw)
                }
            }
        }.distinctBy { it.lowercase(Locale.US) }

        val safetyParts = buildList {
            if (allergies.isNotEmpty()) {
                add("${allergies.joinToString(", ")} Allergy")
            }
            addAll(conditions)
        }
        val safetyBannerText = if (safetyParts.isNotEmpty()) safetyParts.joinToString(" · ") else null

        val ts = activeVersion.signedAt ?: activeVersion.createdAt
        val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)
        val fullFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
        val formattedDate = dateFmt.format(Date(ts))
        val formattedTimestamp = fullFmt.format(Date(ts))

        // Clean human-readable structured Zero-PHI QR payload (strictly NO patient name, bed, phone, or UHID)
        val qrText = PdfQrRenderer.encodeZeroPhiText(
            versionNumber = activeVersion.versionNumber,
            displayCode = patientDetails.patient.displayCode,
            dateLabel = formattedDate,
            allergies = allergies,
            risks = conditions,
            stopMeds = stopMeds,
            activeMeds = continueMeds + startNewMeds,
            heldMeds = heldMeds,
        )

        val versionLogs = auditLogs.filter { it.versionId == activeVersion.versionId }
            .ifEmpty { auditLogs }

        val contentSignature = buildString {
            append(patientDetails.patient.patientId)
            append('|').append(activeVersion.versionId)
            append('|').append(activeVersion.versionNumber)
            append('|').append(teachback)
            append('|').append(entries.joinToString(",") { "${it.itemId}:${it.category}:${it.frequencyCode}:${it.timingInstruction}:${it.rationale}" }.hashCode())
            append('|').append(versionLogs.size)
            append('|').append("print_v2")
        }

        return HandoverDocumentModel(
            patientId = patientDetails.patient.patientId,
            displayCode = patientDetails.patient.displayCode,
            patientNameOrAlias = cleanPatientName,
            ageYears = patientDetails.patient.ageYears,
            sex = patientDetails.patient.sex,
            bedOrUhid = patientDetails.patient.bedOrUhid,
            egfrValue = patientDetails.patient.egfrValue,
            hasLiverDisease = patientDetails.patient.hasLiverDisease,
            isPregnant = patientDetails.patient.isPregnant,
            allergySummary = allergies,
            conditionSummary = conditions,
            safetyBannerText = safetyBannerText,
            activeVersion = activeVersion,
            baselineVersionNumber = baselineEntry?.version?.versionNumber,
            formattedDate = formattedDate,
            formattedTimestamp = formattedTimestamp,
            stopMeds = stopMeds,
            continueMeds = continueMeds,
            startNewMeds = startNewMeds,
            heldMeds = heldMeds,
            allMatrixMeds = stopMeds + continueMeds + startNewMeds + heldMeds,
            auditLogs = versionLogs,
            familyTeachbackConfirmed = teachback,
            zeroPhiQrJson = qrText,
            contentSignature = contentSignature,
        )
    }

    fun capitalizeDisplayName(raw: String): String {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isBlank()) return "Patient"
        return trimmed.split(" ").joinToString(" ") { word ->
            word.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
            }
        }
    }

    fun cleanPrintText(raw: String): String =
        raw.replace("—", " - ")
            .replace("--", " - ")
            .replace(Regex("[ \\t]+"), " ")
            .trim()

    fun formatConflictTitle(type: ConflictType): String = when (type) {
        ConflictType.ALLERGY_CONFLICT -> "Allergy Conflict"
        ConflictType.BRAND_SWAP -> "Brand Swap"
        ConflictType.FDC_SPLIT -> "FDC Split"
        ConflictType.CKD_RISK -> "Renal / CKD Risk"
        ConflictType.HEPATIC_RISK -> "Hepatic Risk"
        ConflictType.TERATOGEN_RISK -> "Pregnancy Risk"
        ConflictType.DDI -> "Drug Interaction"
        ConflictType.THERAPEUTIC_DUPLICATION -> "Duplicate Class"
        ConflictType.OMITTED_HOME_MED -> "Omitted Home Med"
        ConflictType.CDSCO_BANNED -> "CDSCO Banned FDC"
        ConflictType.STOPP_GERIATRIC -> "Geriatric Safety"
        ConflictType.INCOMPLETE_ORDER -> "Incomplete Order"
        ConflictType.TIMING_GUIDANCE -> "Timing Guidance"
    }

    fun formatDecisionLabel(decision: DoctorDecision): String = when (decision) {
        DoctorDecision.ACCEPTED_STOP -> "Stopped"
        DoctorDecision.SWAPPED -> "Swapped"
        DoctorDecision.RESTARTED -> "Restarted"
        DoctorDecision.KEPT_HELD -> "Held"
        DoctorDecision.OVERRIDDEN_WITH_REASON -> "Overridden"
    }

    private fun buildEntries(
        activeEntry: PatientTimelineEntry,
        baselineEntry: PatientTimelineEntry?,
    ): List<HandoverMedEntry> {
        val activeItems = activeEntry.items
        val baselineGroupIds = baselineEntry?.items?.map { it.logicalDrugGroupId }?.toSet().orEmpty()
        val mapped = activeItems.map { item -> toHandoverEntry(item) }.toMutableList()

        if (baselineEntry != null && activeEntry.version.versionId != baselineEntry.version.versionId) {
            val activeGroups = activeItems.map { it.logicalDrugGroupId }.toSet()
            val activeBrands = activeItems.map { it.brandName.lowercase(Locale.US) }.toSet()
            baselineEntry.items.forEach { baseItem ->
                val present = baseItem.logicalDrugGroupId in activeGroups ||
                    baseItem.brandName.lowercase(Locale.US) in activeBrands
                if (!present && baseItem.logicalDrugGroupId in baselineGroupIds) {
                    mapped += toHandoverEntry(
                        item = baseItem.copy(
                            clinicalStatus = MedicationClinicalStatus.HELD,
                            changeReason = baseItem.changeReason
                                ?: "Omitted from active order - confirm with doctor before restarting",
                        ),
                    )
                }
            }
        }
        return mapped
    }

    private fun toHandoverEntry(item: MedicationItemEntity): HandoverMedEntry {
        val parsedSalts = runCatching {
            json.decodeFromString<List<SaltSnapshot>>(item.saltsJson)
        }.getOrDefault(emptyList()).map { SaltNormalizer.normalizeSalt(it) }

        val saltsFormatted = if (parsedSalts.isNotEmpty()) {
            parsedSalts.joinToString(" + ") { salt ->
                val titleSalt = salt.saltName.ifBlank { salt.canonicalSalt.replaceFirstChar { c -> c.uppercase() } }
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val strengthPart = when {
                    salt.displayStrength.isNotBlank() -> salt.displayStrength
                    salt.mgEquivalent != null -> SaltNormalizer.formatMgAmount(salt.mgEquivalent)
                    else -> ""
                }.replace(Regex("\\s+"), " ").trim()
                if (strengthPart.isNotBlank()) "$titleSalt $strengthPart" else titleSalt
            }
        } else {
            cleanPrintText(item.doseText.ifBlank { "Composition verified at bedside" })
        }

        val category = when (item.clinicalStatus) {
            MedicationClinicalStatus.STOPPED -> HandoverActionCategory.STOP
            MedicationClinicalStatus.NEW -> HandoverActionCategory.START_NEW
            MedicationClinicalStatus.HELD -> HandoverActionCategory.HELD
            MedicationClinicalStatus.ACTIVE, MedicationClinicalStatus.MODIFIED -> HandoverActionCategory.CONTINUE
        }

        val sourceLabel = when (item.captureSource) {
            CaptureSource.STRIP_CAMERA -> "Home Strip"
            CaptureSource.GALLERY_UPLOAD -> "Rx Photo"
            CaptureSource.VOICE_NOTE -> "Patient Voice"
            CaptureSource.DOCTOR_VOICE_AI -> "Doctor Order"
            CaptureSource.MANUAL_ENTRY -> "Manual Entry"
            CaptureSource.CARRIED_OVER -> "Home Baseline"
        }

        val rawRationale = item.changeReason?.takeIf { it.isNotBlank() } ?: when (category) {
            HandoverActionCategory.STOP -> "Discontinued at reconciliation - do not take both"
            HandoverActionCategory.HELD -> "Temporarily held pending doctor review"
            HandoverActionCategory.START_NEW -> "Newly prescribed - follow listed schedule"
            HandoverActionCategory.CONTINUE -> "Continued from home baseline"
        }

        return HandoverMedEntry(
            itemId = item.itemId,
            brandName = cleanPrintText(item.brandName),
            salts = parsedSalts,
            saltsFormatted = cleanPrintText(saltsFormatted),
            doseText = cleanPrintText(item.doseText),
            frequencyCode = item.frequencyCode.ifBlank { "OD" },
            timingInstruction = item.timingInstruction?.takeIf { it.isNotBlank() }
                ?: SaltNormalizer.recommendedTimingForSalts(parsedSalts),
            route = item.route.ifBlank { "Oral" },
            durationDays = item.durationDays,
            sourceLabel = sourceLabel,
            category = category,
            rationale = cleanPrintText(rawRationale),
            routine = parseRoutineSlots(item.frequencyCode),
        )
    }

    fun parseRoutineSlots(frequencyCode: String): DailyRoutineSlots {
        val clean = frequencyCode.trim().uppercase(Locale.US)
        return when {
            clean == "SOS" || clean == "PRN" -> DailyRoutineSlots(
                morning = false, afternoon = false, night = false, asNeeded = true, summaryLabel = "SOS",
            )
            clean == "OD" || clean == "1-0-0" || clean == "QAM" -> DailyRoutineSlots(
                morning = true, afternoon = false, night = false, asNeeded = false, summaryLabel = "1-0-0",
            )
            clean == "HS" || clean == "0-0-1" || clean == "QPM" -> DailyRoutineSlots(
                morning = false, afternoon = false, night = true, asNeeded = false, summaryLabel = "0-0-1",
            )
            clean == "BD" || clean == "1-0-1" -> DailyRoutineSlots(
                morning = true, afternoon = false, night = true, asNeeded = false, summaryLabel = "1-0-1",
            )
            clean == "TDS" || clean == "TID" || clean == "1-1-1" -> DailyRoutineSlots(
                morning = true, afternoon = true, night = true, asNeeded = false, summaryLabel = "1-1-1",
            )
            Regex("^\\d+-\\d+-\\d+$").matches(clean) -> {
                val parts = clean.split("-").map { it.toIntOrNull() ?: 0 }
                val m = parts.getOrElse(0) { 0 } > 0
                val a = parts.getOrElse(1) { 0 } > 0
                val n = parts.getOrElse(2) { 0 } > 0
                DailyRoutineSlots(m, a, n, asNeeded = !m && !a && !n, summaryLabel = clean)
            }
            else -> DailyRoutineSlots(
                morning = true, afternoon = false, night = false, asNeeded = false, summaryLabel = clean.ifBlank { "1-0-0" },
            )
        }
    }
}
