package com.nijoush.app.export

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.util.Base64
import com.nijoush.app.data.remote.GcpCloudBoostClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.util.Locale

/**
 * 5-Language Vernacular Patient Discharge Audio Speaker (`hi-IN`, `te-IN`, `kn-IN`, `ta-IN`, `en-IN`).
 * Uses optional Zero-PHI GCP Cloud TTS Neural2/Chirp when configured, with seamless 100% offline
 * Android `TextToSpeech` fallback.
 */
class VernacularAudioSpeaker(
    private val context: Context,
    private val cloudBoostClient: GcpCloudBoostClient? = null
) : Closeable {

    enum class SupportedLanguage(val bcp47: String, val displayName: String, val locale: Locale) {
        ENGLISH_IN("en-IN", "English (India)", Locale("en", "IN")),
        HINDI("hi-IN", "हिन्दी (Hindi)", Locale("hi", "IN")),
        TELUGU("te-IN", "తెలుగు (Telugu)", Locale("te", "IN")),
        KANNADA("kn-IN", "ಕನ್ನಡ (Kannada)", Locale("kn", "IN")),
        TAMIL("ta-IN", "தமிழ் (Tamil)", Locale("ta", "IN"))
    }

    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    private var mediaPlayer: MediaPlayer? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
        }
    }

    suspend fun speakGuidance(
        text: String,
        language: SupportedLanguage,
        preferCloudBoost: Boolean = false
    ): String {
        if (preferCloudBoost && cloudBoostClient?.isConfigured() == true) {
            val cloudResult = cloudBoostClient.requestPatientAudio(
                text = text,
                languageCode = language.bcp47,
                speakingRate = 0.95
            ).getOrNull()

            if (cloudResult != null && !cloudResult.fallbackRequired && !cloudResult.audioB64.isNullOrBlank()) {
                val played = playBase64Mp3(cloudResult.audioB64)
                if (played) return "gcp_cloud_tts:${language.bcp47}"
            }
        }

        speakOfflineAndroidTts(text, language)
        return "android_offline_tts:${language.bcp47}"
    }

    private suspend fun playBase64Mp3(audioB64: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val bytes = Base64.decode(audioB64, Base64.DEFAULT)
            val tmpFile = File.createTempFile("nijoush_tts_", ".mp3", context.cacheDir)
            tmpFile.writeBytes(bytes)
            withContext(Dispatchers.Main) {
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(tmpFile.absolutePath)
                    prepare()
                    start()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun speakOfflineAndroidTts(text: String, language: SupportedLanguage) =
        withContext(Dispatchers.Main) {
            val engine = tts ?: return@withContext
            if (!ttsReady) return@withContext
            val availability = engine.setLanguage(language.locale)
            if (availability == TextToSpeech.LANG_MISSING_DATA || availability == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.language = Locale("en", "IN")
            }
            engine.setSpeechRate(0.92f)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nijoush_patient_card")
        }

    fun stop() {
        try {
            tts?.stop()
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
    }

    override fun close() {
        stop()
        try {
            tts?.shutdown()
            mediaPlayer?.release()
        } catch (_: Exception) {
        } finally {
            tts = null
            mediaPlayer = null
        }
    }
}
