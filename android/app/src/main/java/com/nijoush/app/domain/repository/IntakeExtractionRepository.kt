package com.nijoush.app.domain.repository

import android.net.Uri
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.GroundedIntakeMedicine
import com.nijoush.app.domain.model.IntakeExtractionResult
import com.nijoush.app.domain.model.RawExtractedMedicine
import java.io.File

interface IntakeExtractionRepository {
    suspend fun extractFromImageUris(
        uris: List<Uri>,
        captureSource: CaptureSource,
    ): IntakeExtractionResult

    suspend fun extractFromImageUris(
        uris: List<Uri>,
        captureSource: CaptureSource,
        preferOnline: Boolean,
    ): IntakeExtractionResult = extractFromImageUris(uris, captureSource)

    suspend fun extractFromAudioFile(
        audioFile: File,
    ): IntakeExtractionResult

    suspend fun extractFromAudioFile(
        audioFile: File,
        preferOnline: Boolean,
    ): IntakeExtractionResult = extractFromAudioFile(audioFile)

    suspend fun extractFromOfflineTranscript(
        transcript: String,
    ): IntakeExtractionResult

    suspend fun groundManualBrandSelection(
        drugId: Long,
        frequencyCode: String = "1-0-0",
        timingInstruction: String? = null,
    ): GroundedIntakeMedicine?

    suspend fun groundRawMedicines(
        rawList: List<RawExtractedMedicine>,
        captureSource: CaptureSource,
        previewPath: String? = null,
        transcriptSnippet: String? = null,
    ): List<GroundedIntakeMedicine>
}
