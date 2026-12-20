package com.nijoush.app.data.ai

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.nijoush.app.data.remote.VertexAiExpressClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Single unified Indian-English voice ("Nijoush") across BOTH Online and Offline modes.
 * Supports natural medical pronunciation expansion and real-time word-by-word progress callbacks
 * via Android `UtteranceProgressListener.onRangeStart`.
 */
class DoctorSpeechPlayer(
    private val context: Context,
    @Suppress("UNUSED_PARAMETER") private val vertexClient: VertexAiExpressClient,
    private val scope: CoroutineScope,
) {
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private var mediaPlayer: MediaPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var activeUtteranceId: String = ""
    @Volatile private var activeSpokenLength: Int = 1
    @Volatile private var rangeEventsReceived = false
    private var onProgressCallback: ((Float) -> Unit)? = null
    private var onDoneCallback: (() -> Unit)? = null
    private var fallbackWordJob: Job? = null

    init {
        initEngine(preferredEngine = "com.google.android.tts")
    }

    private fun initEngine(preferredEngine: String?) {
        val indianLocale = Locale.forLanguageTag("en-IN")
        tts = TextToSpeech(
            context.applicationContext,
            { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    engine.language = indianLocale
                    val indianVoices = engine.voices
                        ?.filter { v ->
                            v.locale.language.equals("en", ignoreCase = true) &&
                                v.locale.country.equals("IN", ignoreCase = true)
                        }
                        .orEmpty()

                    Log.i(TAG, "Available en-IN voices: ${indianVoices.map { "${it.name}(q=${it.quality},net=${it.isNetworkConnectionRequired})" }}")

                    val bestIndianVoice = indianVoices
                        .sortedWith(
                            compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                                .thenByDescending { it.quality >= Voice.QUALITY_HIGH }
                                .thenByDescending {
                                    it.name.contains("end-local") ||
                                        it.name.contains("enc-local") ||
                                        it.name.contains("ene-local")
                                }
                                .thenByDescending { it.quality }
                                .thenBy { it.name },
                        )
                        .firstOrNull()

                    if (bestIndianVoice != null) {
                        engine.voice = bestIndianVoice
                        Log.i(TAG, "Selected unified Nijoush en-IN voice: ${bestIndianVoice.name}")
                    }
                    engine.setPitch(1.03f)
                    engine.setSpeechRate(1.04f)
                    attachProgressListener(engine)
                    ttsReady = true
                } else if (preferredEngine != null) {
                    Log.w(TAG, "Preferred TTS engine failed (status=$status); falling back to system default")
                    initEngine(preferredEngine = null)
                }
            },
            preferredEngine,
        )
    }

    private fun attachProgressListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    if (utteranceId != activeUtteranceId) return
                    rangeEventsReceived = true
                    fallbackWordJob?.cancel()
                    val frac = (end.toFloat() / activeSpokenLength.coerceAtLeast(1)).coerceIn(0f, 1f)
                    mainHandler.post {
                        if (utteranceId == activeUtteranceId) {
                            onProgressCallback?.invoke(frac)
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != activeUtteranceId) return
                    fallbackWordJob?.cancel()
                    mainHandler.post {
                        if (utteranceId == activeUtteranceId) {
                            onProgressCallback?.invoke(1f)
                            onDoneCallback?.invoke()
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onDone(utteranceId)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    onDone(utteranceId)
                }
            },
        )
    }

    fun speak(
        text: String,
        @Suppress("UNUSED_PARAMETER") preferOnlineTts: Boolean,
        isMuted: Boolean,
        onWordProgress: (Float) -> Unit = {},
        onFinished: () -> Unit = {},
    ) {
        if (text.isBlank()) {
            onFinished()
            return
        }
        stop()

        if (isMuted || !ttsReady) {
            runFallbackWordStream(
                wordCount = text.split(Regex("\\s+")).size,
                onWordProgress = onWordProgress,
                onFinished = onFinished,
            )
            return
        }

        val naturalText = formatForNaturalSpeech(text)
        val uttId = "nijoush_${UUID.randomUUID().toString().take(8)}"
        activeUtteranceId = uttId
        activeSpokenLength = naturalText.length.coerceAtLeast(1)
        rangeEventsReceived = false
        onProgressCallback = onWordProgress
        onDoneCallback = onFinished

        tts?.speak(naturalText, TextToSpeech.QUEUE_FLUSH, null, uttId)

        // Fallback safety ticker ONLY if the device TTS engine does not emit onRangeStart callbacks
        fallbackWordJob = scope.launch {
            delay(360L)
            if (!rangeEventsReceived && activeUtteranceId == uttId) {
                val words = naturalText.split(Regex("\\s+")).size.coerceAtLeast(1)
                for (i in 1..words) {
                    if (activeUtteranceId != uttId || rangeEventsReceived) break
                    val frac = i.toFloat() / words.toFloat()
                    mainHandler.post {
                        if (activeUtteranceId == uttId && !rangeEventsReceived) {
                            onProgressCallback?.invoke(frac)
                        }
                    }
                    delay(180L)
                }
            }
        }
    }

    private fun runFallbackWordStream(
        wordCount: Int,
        onWordProgress: (Float) -> Unit,
        onFinished: () -> Unit,
    ) {
        val total = wordCount.coerceAtLeast(1)
        val token = "muted_${UUID.randomUUID().toString().take(8)}"
        activeUtteranceId = token
        fallbackWordJob = scope.launch {
            for (i in 1..total) {
                if (activeUtteranceId != token) return@launch
                val frac = i.toFloat() / total.toFloat()
                withContext(Dispatchers.Main) { onWordProgress(frac) }
                delay(75L)
            }
            withContext(Dispatchers.Main) { onFinished() }
        }
    }

    @Suppress("unused")
    private suspend fun playWavBytes(wavBytes: ByteArray) = withContext(Dispatchers.IO) {
        val wavFile = File(context.cacheDir, "copilot_reply.wav")
        wavFile.writeBytes(wavBytes)
        withContext(Dispatchers.Main) {
            runCatching {
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(wavFile.absolutePath)
                    prepare()
                    start()
                }
            }
        }
    }

    fun stop() {
        activeUtteranceId = ""
        fallbackWordJob?.cancel()
        fallbackWordJob = null
        onProgressCallback = null
        onDoneCallback = null
        runCatching {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
    }

    companion object {
        private const val TAG = "NijoushTTS"

        /**
         * Converts clinical shorthand & symbols into smooth, human-sounding spoken English
         * so Indian TTS doesn't say "dash", "slash", or robotic letters.
         */
        fun formatForNaturalSpeech(raw: String): String {
            var s = raw
                .replace("—", ", ")
                .replace("--", ", ")
                .replace("[", "")
                .replace("]", "")
                .replace("8/8", "all eight")
                .replace("1-0-0", "once daily")
                .replace("1-0-1", "twice daily")
                .replace("1-1-1", "three times daily")
                .replace("0-0-1", "at bedtime")
                .replace("0-1-0", "at noon")
                .replace(Regex("\\bSOS\\b", RegexOption.IGNORE_CASE), "as needed")
                .replace(Regex("\\bfor\\s+(\\d+)d\\b", RegexOption.IGNORE_CASE), "for $1 days")
                .replace(Regex("(\\d+)\\s*mg\\b", RegexOption.IGNORE_CASE), "$1 milligrams")
                .replace(Regex("(\\d+)\\s*mcg\\b", RegexOption.IGNORE_CASE), "$1 micrograms")
                .replace(Regex("\\beGFR\\b", RegexOption.IGNORE_CASE), "e G F R")
            s = s.replace(Regex("\\s+"), " ").trim()
            return s
        }
    }
}
