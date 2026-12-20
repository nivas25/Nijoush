package com.nijoush.app.ui.screens.module4

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nijoush.app.data.pdf.GeneratedPdfArtifact
import com.nijoush.app.data.pdf.HandoverDocumentModel
import com.nijoush.app.data.repository.HandoverBundle
import com.nijoush.app.data.repository.HandoverRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID

enum class HandoverPdfTab {
    PATIENT_CARE_CARD,
    NABH_AUDIT_PDF,
}

enum class HandoverLanguage(
    val code: String,
    val label: String,
    val localeTag: String,
) {
    ENGLISH("EN", "EN", "en-IN"),
    TELUGU("TE", "తెలుగు", "te-IN"),
    KANNADA("KN", "ಕನ್ನಡ", "kn-IN"),
    HINDI("HI", "हिन्दी", "hi-IN"),
    TAMIL("TA", "தமிழ்", "ta-IN"),
}

data class HandoverUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val activeTab: HandoverPdfTab = HandoverPdfTab.PATIENT_CARE_CARD,
    val selectedLanguage: HandoverLanguage = HandoverLanguage.ENGLISH,
    val familyTeachbackConfirmed: Boolean = false,
    val isSpeakingAudio: Boolean = false,
    val isSavingPdf: Boolean = false,
    val bundle: HandoverBundle? = null,
    val lastDownloadedUri: Uri? = null,
    val lastDownloadedLocation: String? = null,
    val snackbarMessage: String? = null,
) {
    val activeArtifact: GeneratedPdfArtifact?
        get() = when (activeTab) {
            HandoverPdfTab.PATIENT_CARE_CARD -> bundle?.patientCarePdf
            HandoverPdfTab.NABH_AUDIT_PDF -> bundle?.nabhAuditPdf
        }

    val documentModel: HandoverDocumentModel?
        get() = bundle?.documentModel
}

class HandoverViewModel(
    application: Application,
    private val patientId: String,
    private val handoverRepository: HandoverRepository,
    private val enableTts: Boolean = true,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(HandoverUiState())
    val uiState: StateFlow<HandoverUiState> = _uiState.asStateFlow()

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false

    init {
        if (enableTts) {
            initTts()
        }
        loadOrRegenerate(teachbackOverride = null)
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(getApplication<Application>()) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    tts?.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                _uiState.update { it.copy(isSpeakingAudio = true) }
                            }

                            override fun onDone(utteranceId: String?) {
                                _uiState.update { it.copy(isSpeakingAudio = false) }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                _uiState.update { it.copy(isSpeakingAudio = false) }
                            }
                        },
                    )
                }
            }
        }
    }

    fun loadOrRegenerate(teachbackOverride: Boolean? = _uiState.value.bundle?.documentModel?.familyTeachbackConfirmed) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                handoverRepository.generateHandoverBundle(
                    patientId = patientId,
                    familyTeachbackOverride = teachbackOverride,
                )
            }.onSuccess { bundle ->
                val savedLang = bundle.latestRecord?.audioLanguage
                    ?.let { code -> HandoverLanguage.entries.firstOrNull { it.code == code } }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        bundle = bundle,
                        familyTeachbackConfirmed = bundle.documentModel.familyTeachbackConfirmed,
                        selectedLanguage = savedLang ?: state.selectedLanguage,
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Unable to build clinical handover PDF",
                    )
                }
            }
        }
    }

    fun selectTab(tab: HandoverPdfTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectLanguage(lang: HandoverLanguage) {
        if (_uiState.value.isSpeakingAudio) {
            stopAudio()
        }
        _uiState.update { it.copy(selectedLanguage = lang) }
    }

    fun toggleFamilyTeachback(confirmed: Boolean, onRoomUpdated: () -> Unit = {}) {
        val currentModel = _uiState.value.documentModel ?: return
        val activeFile = _uiState.value.activeArtifact?.file?.absolutePath.orEmpty()
        viewModelScope.launch {
            runCatching {
                handoverRepository.recordHandoverExport(
                    model = currentModel,
                    pdfPath = activeFile,
                    audioLanguage = _uiState.value.selectedLanguage.code,
                    familyTeachbackConfirmed = confirmed,
                )
                handoverRepository.generateHandoverBundle(
                    patientId = patientId,
                    familyTeachbackOverride = confirmed,
                )
            }.onSuccess { updatedBundle ->
                _uiState.update {
                    it.copy(
                        familyTeachbackConfirmed = confirmed,
                        bundle = updatedBundle,
                        snackbarMessage = if (confirmed) {
                            "Family STOP-pill teach-back confirmed & PDFs updated"
                        } else {
                            "Teach-back confirmation cleared & PDFs updated"
                        },
                    )
                }
                onRoomUpdated()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(snackbarMessage = err.message ?: "Failed to update teach-back")
                }
            }
        }
    }

    fun togglePlayAudio() {
        if (_uiState.value.isSpeakingAudio) {
            stopAudio()
            return
        }
        val model = _uiState.value.documentModel ?: return
        val lang = _uiState.value.selectedLanguage
        val script = handoverRepository.buildVernacularCareScript(model, lang.code)

        val engine = tts
        if (!enableTts || !ttsReady || engine == null) {
            _uiState.update {
                it.copy(snackbarMessage = "Audio script (${lang.label}): $script")
            }
            return
        }
        val locale = Locale.forLanguageTag(lang.localeTag)
        val langResult = engine.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.language = Locale.forLanguageTag("en-IN")
        }
        engine.setSpeechRate(0.95f)
        _uiState.update { it.copy(isSpeakingAudio = true) }
        engine.speak(script, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    fun stopAudio() {
        runCatching { tts?.stop() }
        _uiState.update { it.copy(isSpeakingAudio = false) }
    }

    fun downloadActivePdf(onRoomUpdated: () -> Unit = {}) {
        val state = _uiState.value
        val model = state.documentModel ?: return
        val artifact = state.activeArtifact ?: return
        val isNabh = state.activeTab == HandoverPdfTab.NABH_AUDIT_PDF
        val downloadName = handoverRepository.buildDownloadFileName(model, isNabh)

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPdf = true) }
            runCatching {
                val downloaded = handoverRepository.downloadManager.saveToDownloads(
                    sourceFile = artifact.file,
                    downloadFileName = downloadName,
                )
                handoverRepository.recordHandoverExport(
                    model = model,
                    pdfPath = downloaded.displayLocation,
                    audioLanguage = state.selectedLanguage.code,
                    familyTeachbackConfirmed = state.familyTeachbackConfirmed,
                )
                downloaded
            }.onSuccess { downloaded ->
                _uiState.update {
                    it.copy(
                        isSavingPdf = false,
                        lastDownloadedUri = downloaded.contentUri,
                        lastDownloadedLocation = downloaded.displayLocation,
                        snackbarMessage = "Saved to ${downloaded.displayLocation}",
                    )
                }
                onRoomUpdated()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSavingPdf = false,
                        snackbarMessage = "Download failed: ${err.message ?: "unknown error"}",
                    )
                }
            }
        }
    }

    fun buildOpenIntent(): Intent? {
        val artifact = _uiState.value.activeArtifact ?: return null
        return handoverRepository.downloadManager.buildOpenIntent(
            contentUri = _uiState.value.lastDownloadedUri,
            fallbackFile = artifact.file,
        )
    }

    fun buildShareIntent(): Intent? {
        val artifact = _uiState.value.activeArtifact ?: return null
        val model = _uiState.value.documentModel ?: return null
        val label = if (_uiState.value.activeTab == HandoverPdfTab.NABH_AUDIT_PDF) {
            "NABH Audit PDF · ${model.displayCode}"
        } else {
            "Patient Care Card · ${model.displayCode}"
        }
        return handoverRepository.downloadManager.buildShareIntent(artifact.file, label)
    }

    fun triggerPrint(activityContext: Context) {
        val artifact = _uiState.value.activeArtifact ?: return
        val model = _uiState.value.documentModel ?: return
        val jobName = if (_uiState.value.activeTab == HandoverPdfTab.NABH_AUDIT_PDF) {
            "Nijoush_NABH_${model.displayCode}"
        } else {
            "Nijoush_CareCard_${model.displayCode}"
        }
        handoverRepository.downloadManager.printPdf(activityContext, artifact.file, jobName)
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    override fun onCleared() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        super.onCleared()
    }

    class Factory(
        private val application: Application,
        private val patientId: String,
        private val handoverRepository: HandoverRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HandoverViewModel(application, patientId, handoverRepository) as T
        }
    }
}
