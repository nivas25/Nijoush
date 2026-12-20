package com.nijoush.app.data.repository

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.data.pdf.GeneratedPdfArtifact
import com.nijoush.app.data.pdf.HandoverDataAssembler
import com.nijoush.app.data.pdf.HandoverDocumentModel
import com.nijoush.app.data.pdf.NabhAuditPdfGenerator
import com.nijoush.app.data.pdf.PatientBrochurePdfGenerator
import com.nijoush.app.data.pdf.PdfDownloadManager
import com.nijoush.app.domain.repository.PatientRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs

data class HandoverBundle(
    val documentModel: HandoverDocumentModel,
    val patientCarePdf: GeneratedPdfArtifact,
    val nabhAuditPdf: GeneratedPdfArtifact,
    val latestRecord: HandoverRecordEntity?,
)

/**
 * Generates, caches per exact content signature, downloads, and persists Room HandoverRecords
 * so any version bump, item edit, or teach-back toggle regenerates fresh clinical PDFs automatically.
 */
class HandoverRepository(
    private val context: Context,
    private val patientRepository: PatientRepository,
    val downloadManager: PdfDownloadManager,
    private val brochureGenerator: PatientBrochurePdfGenerator = PatientBrochurePdfGenerator(context),
    private val nabhAuditGenerator: NabhAuditPdfGenerator = NabhAuditPdfGenerator(context),
) {

    private fun handoverCacheDir(): File = File(context.filesDir, "handover_pdfs").apply { mkdirs() }

    suspend fun generateHandoverBundle(
        patientId: String,
        familyTeachbackOverride: Boolean? = null,
    ): HandoverBundle = withContext(Dispatchers.IO) {
        val patientDetails = patientRepository.getPatientWithDetails(patientId)
            ?: error("Patient $patientId not found")
        val timeline = patientRepository.getPatientTimeline(patientId)
        val auditLogs = patientRepository.getAuditLogsForPatient(patientId)
        val handovers = patientRepository.getHandoversForPatient(patientId)
        val latestRecord = handovers.firstOrNull()

        val model = HandoverDataAssembler.assemble(
            patientDetails = patientDetails,
            timeline = timeline,
            auditLogs = auditLogs,
            latestHandover = latestRecord,
            familyTeachbackOverride = familyTeachbackOverride,
        )

        val sigTag = abs(model.contentSignature.hashCode()).toString(16)
        val safeCode = model.displayCode.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val verTag = "v${model.activeVersion.versionNumber}"

        val cacheDir = handoverCacheDir()
        val brochureFile = File(cacheDir, "Nijoush_${safeCode}_${verTag}_CareCard_${sigTag}.pdf")
        val auditFile = File(cacheDir, "Nijoush_${safeCode}_${verTag}_NabhAudit_${sigTag}.pdf")

        // Regenerate whenever target signature file does not yet exist or is empty
        val brochureArtifact = if (brochureFile.exists() && brochureFile.length() > 0L) {
            GeneratedPdfArtifact(
                file = brochureFile,
                pageCount = countPdfPagesSafe(brochureFile),
                byteSize = brochureFile.length(),
            )
        } else {
            brochureGenerator.generate(model, brochureFile)
        }

        val auditArtifact = if (auditFile.exists() && auditFile.length() > 0L) {
            GeneratedPdfArtifact(
                file = auditFile,
                pageCount = countPdfPagesSafe(auditFile),
                byteSize = auditFile.length(),
            )
        } else {
            nabhAuditGenerator.generate(model, auditFile)
        }

        HandoverBundle(
            documentModel = model,
            patientCarePdf = brochureArtifact,
            nabhAuditPdf = auditArtifact,
            latestRecord = latestRecord,
        )
    }

    suspend fun recordHandoverExport(
        model: HandoverDocumentModel,
        pdfPath: String,
        audioLanguage: String,
        familyTeachbackConfirmed: Boolean,
    ): HandoverRecordEntity = withContext(Dispatchers.IO) {
        val existingForVersion = patientRepository.getHandoversForPatient(model.patientId)
            .firstOrNull { it.versionId == model.activeVersion.versionId }

        val record = HandoverRecordEntity(
            handoverId = existingForVersion?.handoverId ?: UUID.randomUUID().toString(),
            patientId = model.patientId,
            versionId = model.activeVersion.versionId,
            pdfPath = pdfPath,
            qrPayloadJson = model.zeroPhiQrJson,
            audioLanguage = audioLanguage,
            familyTeachbackConfirmed = familyTeachbackConfirmed,
            createdAt = System.currentTimeMillis(),
        )
        patientRepository.recordHandover(record)
        record
    }

    fun buildDownloadFileName(model: HandoverDocumentModel, isNabhAudit: Boolean): String {
        val safeCode = model.displayCode.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val ver = "v${model.activeVersion.versionNumber}"
        val kind = if (isNabhAudit) "NABH_Audit" else "Patient_Care_Card"
        return "Nijoush_${safeCode}_${ver}_${kind}.pdf"
    }

    fun buildVernacularCareScript(model: HandoverDocumentModel, langCode: String): String {
        val stops = model.stopMeds.joinToString(", ") { it.brandName }
        val continues = model.continueMeds.joinToString(", ") { it.brandName }
        val starts = model.startNewMeds.joinToString(", ") { it.brandName }
        val helds = model.heldMeds.joinToString(", ") { it.brandName }

        return when (langCode.uppercase()) {
            "TE" -> buildString {
                append("${model.patientNameOrAlias} గారి మందుల మార్గదర్శి. ")
                if (stops.isNotBlank()) append("దయచేసి ఈ పాత మందులు ఆపండి: $stops. ")
                if (continues.isNotBlank()) append("ఈ మందులు కొనసాగించండి: $continues. ")
                if (starts.isNotBlank()) append("కొత్త మందులు ప్రారంభించండి: $starts. ")
                if (helds.isNotBlank()) append("తాత్కాలికంగా నిలిపివేసిన మందులు: $helds. ")
                append("ప్రతి మోతాదు సమయాన్ని జాగ్రత్తగా పాటించండి.")
            }
            "KN" -> buildString {
                append("${model.patientNameOrAlias} ಅವರ ಔಷಧಿ ಮಾರ್ಗದರ್ಶಿ. ")
                if (stops.isNotBlank()) append("ದಯವಿಟ್ಟು ಈ ಹಳೆಯ ಮಾತ್ರೆಗಳನ್ನು ನಿಲ್ಲಿಸಿ: $stops. ")
                if (continues.isNotBlank()) append("ಈ ಔಷಧಿಗಳನ್ನು ಮುಂದುವರಿಸಿ: $continues. ")
                if (starts.isNotBlank()) append("ಹೊಸ ಔಷಧಿಗಳನ್ನು ಪ್ರಾರಂಭಿಸಿ: $starts. ")
                if (helds.isNotBlank()) append("ತಾತ್ಕಾಲಿಕವಾಗಿ ತಡೆಹಿಡಿದ ಔಷಧಿಗಳು: $helds. ")
                append("ವೈದ್ಯರ ಸೂಚನೆಯಂತೆ ಸಮಯಕ್ಕೆ ಸರಿಯಾಗಿ ತೆಗೆದುಕೊಳ್ಳಿ.")
            }
            "HI" -> buildString {
                append("${model.patientNameOrAlias} की दवा मार्गदर्शिका। ")
                if (stops.isNotBlank()) append("कृपया ये पुरानी दवाइयाँ बंद करें: $stops। ")
                if (continues.isNotBlank()) append("ये दवाइयाँ जारी रखें: $continues। ")
                if (starts.isNotBlank()) append("ये नई दवाइयाँ शुरू करें: $starts। ")
                if (helds.isNotBlank()) append("ये दवाइयाँ अभी रोकी गई हैं: $helds। ")
                append("कृपया भोजन और समय के अनुसार नियमित खुराक लें।")
            }
            "TA" -> buildString {
                append("${model.patientNameOrAlias} மருந்து வழிகாட்டி. ")
                if (stops.isNotBlank()) append("தயவுசெய்து இந்த பழைய மாத்திரைகளை நிறுத்தவும்: $stops. ")
                if (continues.isNotBlank()) append("இந்த மருந்துகளைத் தொடரவும்: $continues. ")
                if (starts.isNotBlank()) append("புதிய மருந்துகளைத் தொடங்கவும்: $starts. ")
                if (helds.isNotBlank()) append("தற்காலிகமாக நிறுத்தப்பட்டவை: $helds. ")
                append("மருத்துவர் அறிவுறுத்திய நேரத்தில் எடுக்கவும்.")
            }
            else -> buildString {
                append("Medicine guide for ${model.patientNameOrAlias}, version ${model.activeVersion.versionNumber}. ")
                if (stops.isNotBlank()) append("Stop taking: $stops. Do not double dose. ")
                if (continues.isNotBlank()) append("Continue taking: $continues. ")
                if (starts.isNotBlank()) append("Start new medicines: $starts. ")
                if (helds.isNotBlank()) append("Temporarily held pending review: $helds. ")
                append("Follow morning, afternoon, and night meal timing as printed on your care card.")
            }
        }
    }

    private fun countPdfPagesSafe(file: File): Int = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer -> renderer.pageCount.coerceAtLeast(1) }
        }
    }.getOrElse {
        runCatching {
            val text = file.readText(Charsets.ISO_8859_1)
            Regex("/Type\\s*/Pages[^>]*?/Count\\s+(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
        }.getOrNull()?.coerceAtLeast(1) ?: 1
    }
}
