package com.nijoush.app.data.ai.agent

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.nijoush.app.data.perf.ThermalGuard
import com.nijoush.app.domain.agent.PromptDiet
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Singleton manager for on-device Gemma 4 E2B (.litertlm) inference across Module 2 & Module 3.
 *
 * Production safeguards:
 * 1. Lazy initialization (never heats/blocks phone at app launch) + 180s idle unload.
 * 2. Fresh Conversation per request, immediately closed via `.use {}` — prevents context overflow.
 * 3. `maxNumTokens = 4096` + `ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)`.
 * 4. Hardware-aware backends (MediaTek CPU vision / Snapdragon GPU vision; GPU LLM -> CPU(3) fallback).
 * 5. Single global [engineMutex] serializing all init and inference across modules.
 */
class LiteRtLmEngineManager(
    private val context: Context,
) {
    private val engineMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var loadedModelPath: String? = null

    @Volatile
    var audioInputSupported: Boolean = false
        private set

    @Volatile
    var visionInputSupported: Boolean = false
        private set

    @Volatile
    var activeBackendSummary: String = "Idle"
        private set

    @Volatile
    var lastInitError: String? = null
        private set

    @Volatile
    var lastInferenceLatencyMs: Long = -1L
        private set

    @Volatile
    private var lastUsedMs: Long = 0L

    private var idleUnloadJob: Job? = null

    fun resolveModelFile(): File? {
        val modelDirs = listOfNotNull(
            context.getExternalFilesDir("models"),
            File(context.filesDir, "models"),
        )
        val preferredOrder = listOf(
            "gemma-4-E2B-it.litertlm",
            "gemma-4-e2b-it.litertlm",
            "gemma-4-E4B-it.litertlm",
            "gemma-4-e4b-it.litertlm",
        )
        for (dir in modelDirs) {
            if (!dir.exists()) continue
            for (name in preferredOrder) {
                val f = File(dir, name)
                if (f.isFile && f.length() > 10_000_000L) return f
            }
            val anyLitert = dir.listFiles()?.firstOrNull {
                it.isFile && it.name.endsWith(".litertlm", ignoreCase = true) && it.length() > 10_000_000L
            }
            if (anyLitert != null) return anyLitert
        }
        return null
    }

    fun isModelAvailable(): Boolean = resolveModelFile() != null

    /**
     * Kept as lightweight no-op so startup never blocks or overheats device;
     * engine initializes lazily on first real AI turn.
     */
    fun warmUpAsync() {
        // Deliberately lazy-loaded on first inference to avoid startup thermal spike.
    }

    /**
     * Runs a fresh Doctor Mode turn (text or 16 kHz mono PCM WAV audio) returning raw JSON text.
     */
    suspend fun generateDoctorTurnRawJson(
        systemPrompt: String,
        compactClinicalSnapshot: String,
        userText: String? = null,
        audioWavFile: File? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            runCatching {
                val eng = ensureEngineLocked(requireAudio = audioWavFile != null)
                if (audioWavFile != null && !audioInputSupported) {
                    error(lastInitError ?: "Device audio backend unavailable for .litertlm")
                }
                val snapshot = PromptDiet.minify(compactClinicalSnapshot)
                val prompt = PromptDiet.minify(systemPrompt)

                val parts = mutableListOf<Content>()
                if (audioWavFile != null) {
                    require(audioWavFile.exists() && audioWavFile.length() > 44L) {
                        "Recorded WAV audio is empty"
                    }
                    parts += Content.AudioFile(audioWavFile.absolutePath)
                    parts += Content.Text(
                        "$snapshot\nListen to the doctor's voice order above and return ONLY the StructuredDoctorTurn JSON object.",
                    )
                } else {
                    parts += Content.Text(
                        "$snapshot\nDoctor command: \"${userText.orEmpty()}\"\nReturn ONLY the StructuredDoctorTurn JSON object.",
                    )
                }

                sendFreshTurnLocked(
                    eng = eng,
                    systemPrompt = prompt,
                    contents = Contents.of(parts),
                )
            }
        }
    }

    /**
     * Runs a fresh Module 2 Intake vision extraction on sanitized JPEG bytes (longest edge <= 896px).
     */
    suspend fun extractIntakeVisionRawJson(
        systemPrompt: String,
        promptInstruction: String,
        jpegBytes: ByteArray,
    ): Result<String> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            runCatching {
                val eng = ensureEngineLocked(requireAudio = false)
                if (!visionInputSupported) {
                    error(lastInitError ?: "Device vision backend unavailable for .litertlm")
                }
                val contents = Contents.of(
                    listOf(
                        Content.ImageBytes(jpegBytes),
                        Content.Text(PromptDiet.minify(promptInstruction)),
                    ),
                )
                sendFreshTurnLocked(
                    eng = eng,
                    systemPrompt = PromptDiet.minify(systemPrompt),
                    contents = contents,
                )
            }
        }
    }

    /**
     * Runs a fresh Module 2 Intake audio extraction on 16 kHz mono PCM WAV audio.
     */
    suspend fun extractIntakeAudioRawJson(
        systemPrompt: String,
        promptInstruction: String,
        audioWavFile: File,
    ): Result<String> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            runCatching {
                require(audioWavFile.exists() && audioWavFile.length() > 44L) {
                    "Recorded intake WAV audio is empty"
                }
                val eng = ensureEngineLocked(requireAudio = true)
                if (!audioInputSupported) {
                    error(lastInitError ?: "Device audio backend unavailable for .litertlm")
                }
                val contents = Contents.of(
                    listOf(
                        Content.AudioFile(audioWavFile.absolutePath),
                        Content.Text(PromptDiet.minify(promptInstruction)),
                    ),
                )
                sendFreshTurnLocked(
                    eng = eng,
                    systemPrompt = PromptDiet.minify(systemPrompt),
                    contents = contents,
                )
            }
        }
    }

    private fun sendFreshTurnLocked(
        eng: Engine,
        systemPrompt: String,
        contents: Contents,
    ): String {
        val started = SystemClock.elapsedRealtime()
        val disabledThinking = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)
        // Greedy decoding (topK=1, temp=0.0) eliminates 2B token drift on drug names & JSON syntax
        val config = ConversationConfig(
            systemInstruction = Contents.of(systemPrompt),
            samplerConfig = SamplerConfig(
                topK = 1,
                topP = 1.0,
                temperature = 0.0,
            ),
            thinkingConfig = disabledThinking,
            maxOutputToken = 512,
            enableResponseFormat = false,
        )

        val rawResponse = eng.createConversation(config).use { conv ->
            val firstMsg = conv.sendMessage(
                contents,
                thinkingConfig = disabledThinking,
            )
            val firstRaw = firstMsg.toString().trim()
            Log.d(TAG, "Gemma4 raw ($activeBackendSummary): ${firstRaw.take(400)}")
            val candidateJson = extractAndRepairJsonObject(firstRaw)
            if (isBalancedJsonObject(candidateJson)) {
                candidateJson
            } else {
                val repairMsg = conv.sendMessage(
                    "Reply ONLY with ONE valid JSON object: {\"transcript\":\"...\",\"actions\":[{\"type\":\"...\"}]}",
                    thinkingConfig = disabledThinking,
                )
                val secondRaw = repairMsg.toString().trim()
                Log.d(TAG, "Gemma4 repairedRaw: ${secondRaw.take(300)}")
                extractAndRepairJsonObject(secondRaw)
            }
        }

        bumpIdleUnloadLocked()
        lastInferenceLatencyMs = SystemClock.elapsedRealtime() - started
        return rawResponse
    }

    private fun ensureEngineLocked(requireAudio: Boolean): Engine {
        val thermal = ThermalGuard(context).snapshot()
        if (thermal.shouldDeferHeavyWork) {
            runCatching { engine?.close() }
            engine = null
            loadedModelPath = null
            audioInputSupported = false
            visionInputSupported = false
            activeBackendSummary = "Thermal hold (${thermal.label})"
            error("Phone thermal status is ${thermal.label}. On-device AI is paused. The clinical safety engine still runs.")
        }
        val modelFile = resolveModelFile()
            ?: error("No .litertlm model file present in external/internal models folder")

        val existing = engine
        if (existing != null && loadedModelPath == modelFile.absolutePath) {
            if (!requireAudio || audioInputSupported) {
                bumpIdleUnloadLocked()
                return existing
            }
            runCatching { existing.close() }
            engine = null
        } else if (existing != null) {
            runCatching { existing.close() }
            engine = null
        }

        val hw = detectHardwareProfile()
        val cacheDir = File(context.cacheDir, "litertlm_cache").apply { mkdirs() }.absolutePath

        data class BackendAttempt(
            val label: String,
            val llm: Backend,
            val vision: Backend?,
            val audio: Backend?,
        )

        // MediaTek Mali GPUs are unstable/slow with LiteRT-LM speculative GPU kernels; CPU(4) is crisp & reliable.
        // Snapdragon uses GPU LLM + GPU Vision + CPU Audio.
        val attempts = if (hw.isMediaTek) {
            listOf(
                BackendAttempt(
                    label = "${hw.tag}: CPU(4) LLM + CPU(4) Vision + CPU(4) Audio",
                    llm = Backend.CPU(numOfThreads = 4),
                    vision = Backend.CPU(numOfThreads = 4),
                    audio = Backend.CPU(numOfThreads = 4),
                ),
                BackendAttempt(
                    label = "${hw.tag}: CPU(4) Text+Vision",
                    llm = Backend.CPU(numOfThreads = 4),
                    vision = Backend.CPU(numOfThreads = 4),
                    audio = null,
                ),
            )
        } else {
            listOf(
                BackendAttempt(
                    label = "${hw.tag}: GPU LLM + ${if (hw.isSnapdragon) "GPU" else "CPU(3)"} Vision + CPU(3) Audio",
                    llm = Backend.GPU(),
                    vision = hw.preferredVisionBackend,
                    audio = Backend.CPU(numOfThreads = 3),
                ),
                BackendAttempt(
                    label = "${hw.tag}: CPU(4) All Multimodal Fallback",
                    llm = Backend.CPU(numOfThreads = 4),
                    vision = Backend.CPU(numOfThreads = 4),
                    audio = Backend.CPU(numOfThreads = 4),
                ),
                BackendAttempt(
                    label = "${hw.tag}: CPU(4) Text+Vision",
                    llm = Backend.CPU(numOfThreads = 4),
                    vision = Backend.CPU(numOfThreads = 4),
                    audio = null,
                ),
                BackendAttempt(
                    label = "${hw.tag}: CPU(4) Text-Only",
                    llm = Backend.CPU(numOfThreads = 4),
                    vision = null,
                    audio = null,
                ),
            )
        }

        var lastErr: Throwable? = null
        for (attempt in attempts) {
            try {
                val cfg = EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = attempt.llm,
                    visionBackend = attempt.vision,
                    audioBackend = attempt.audio,
                    maxNumTokens = MAX_NUM_TOKENS,
                    maxNumImages = MAX_NUM_IMAGES,
                    cacheDir = cacheDir,
                )
                val eng = Engine(cfg)
                eng.initialize()
                engine = eng
                loadedModelPath = modelFile.absolutePath
                visionInputSupported = attempt.vision != null
                audioInputSupported = attempt.audio != null
                activeBackendSummary = attempt.label
                lastInitError = null
                bumpIdleUnloadLocked()
                Log.i(TAG, "LiteRT-LM initialized: ${attempt.label}")
                return eng
            } catch (err: Throwable) {
                Log.w(TAG, "LiteRT-LM init attempt failed (${attempt.label}): ${err.message}")
                lastErr = err
            }
        }

        lastInitError = lastErr?.message ?: "Failed to initialize LiteRT-LM engine"
        error(lastInitError!!)
    }

    private fun bumpIdleUnloadLocked() {
        lastUsedMs = System.currentTimeMillis()
        idleUnloadJob?.cancel()
        idleUnloadJob = scope.launch {
            delay(IDLE_UNLOAD_MS)
            engineMutex.withLock {
                if (System.currentTimeMillis() - lastUsedMs >= IDLE_UNLOAD_MS) {
                    runCatching { engine?.close() }
                    engine = null
                    loadedModelPath = null
                    audioInputSupported = false
                    visionInputSupported = false
                    activeBackendSummary = "Idle Unloaded"
                    Log.i(TAG, "LiteRT-LM engine unloaded after 180s idle to free RAM & thermals")
                }
            }
        }
    }

    fun release() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        scope.launch {
            engineMutex.withLock {
                runCatching { engine?.close() }
                engine = null
                loadedModelPath = null
                audioInputSupported = false
                visionInputSupported = false
                activeBackendSummary = "Released"
                lastInitError = null
            }
        }
    }

    private data class HardwareProfile(
        val tag: String,
        val isMediaTek: Boolean,
        val isSnapdragon: Boolean,
        val preferredVisionBackend: Backend,
    )

    private fun detectHardwareProfile(): HardwareProfile {
        val socMfg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.orEmpty().lowercase()
        } else {
            ""
        }
        val hw = "${Build.HARDWARE} ${Build.BOARD} ${Build.BRAND}".lowercase()
        val isMediaTek = socMfg.contains("mediatek") || socMfg.contains("mtk") ||
            Regex("\\bmt\\d+").containsMatchIn(hw)
        val isSnapdragon = socMfg.contains("qualcomm") || socMfg.contains("qti") ||
            hw.contains("qcom") || hw.contains("snapdragon") || hw.contains("sm8")
        val visionBackend = when {
            isMediaTek -> Backend.CPU(numOfThreads = 3)
            isSnapdragon -> Backend.GPU()
            else -> Backend.CPU(numOfThreads = 3)
        }
        val tag = when {
            isMediaTek -> "MediaTek"
            isSnapdragon -> "Snapdragon"
            else -> "Generic"
        }
        return HardwareProfile(tag, isMediaTek, isSnapdragon, visionBackend)
    }

    companion object {
        private const val TAG = "LiteRtLmEngine"
        private const val MAX_NUM_TOKENS = 4096
        private const val MAX_NUM_IMAGES = 4
        private const val IDLE_UNLOAD_MS = 180_000L

        /**
         * Cleans markdown fences and repairs minor unclosed brackets/trailing commas from 2B JSON output.
         */
        fun extractAndRepairJsonObject(raw: String): String {
            var cleaned = raw
                .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
                .replace("```", "")
                .trim()

            val firstBrace = cleaned.indexOf('{')
            if (firstBrace < 0) return "{}"
            cleaned = cleaned.substring(firstBrace)

            // Cut after the last matching outer brace if trailing prose exists
            val stack = ArrayDeque<Char>()
            var inString = false
            var escaped = false
            var endIdx = -1
            for (i in cleaned.indices) {
                val c = cleaned[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (c == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (c == '"') {
                    inString = !inString
                    continue
                }
                if (!inString) {
                    when (c) {
                        '{' -> stack.addLast('}')
                        '[' -> stack.addLast(']')
                        '}', ']' -> {
                            if (stack.isNotEmpty() && stack.last() == c) {
                                stack.removeLast()
                                if (stack.isEmpty()) {
                                    endIdx = i
                                    break
                                }
                            }
                        }
                    }
                }
            }

            if (endIdx > 0) {
                cleaned = cleaned.substring(0, endIdx + 1)
            } else {
                // Close any unterminated string or containers
                if (inString) cleaned += "\""
                // Drop trailing comma before closing containers
                cleaned = cleaned.replace(Regex(",\\s*$"), "")
                while (stack.isNotEmpty()) {
                    cleaned += stack.removeLast()
                }
            }

            // Remove trailing commas inside arrays/objects: `,]` -> `]`, `,}` -> `}`
            return cleaned
                .replace(Regex(",\\s*([}\\]])"), "$1")
                .trim()
        }

        fun isBalancedJsonObject(candidate: String): Boolean {
            if (!candidate.startsWith("{") || !candidate.endsWith("}")) return false
            var depth = 0
            var inString = false
            var escaped = false
            for (c in candidate) {
                if (escaped) {
                    escaped = false
                    continue
                }
                if (c == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (c == '"') {
                    inString = !inString
                    continue
                }
                if (!inString) {
                    if (c == '{' || c == '[') depth++
                    if (c == '}' || c == ']') depth--
                    if (depth < 0) return false
                }
            }
            return !inString && depth == 0 && candidate.length > 2
        }
    }
}
