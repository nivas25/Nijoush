package com.nijoush.app.data.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors

/**
 * Manages optional on-device LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android:0.19.1`)
 * inference for noisy handwritten prescription normalization and vernacular patient summaries.
 *
 * HARD RULES (SPEC.md §1 & §4):
 * 1. NEVER bundle `.litertlm` weights in `assets/`; load ONLY from external device storage.
 * 2. Initialize and execute strictly on a dedicated single-thread background executor.
 * 3. All SLM outputs MUST pass through `ProvenanceFactVerifier` before clinical display.
 */
class LiteRtSlmManager(
    private val context: Context
) : Closeable {

    private val singleThreadExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nijoush-litertlm-worker").apply { isDaemon = true }
    }
    private val slmDispatcher: ExecutorCoroutineDispatcher = singleThreadExecutor.asCoroutineDispatcher()

    private var engine: Engine? = null
    private var loadedModelPath: String? = null

    fun defaultExternalModelFile(fileName: String = DEFAULT_MODEL_FILENAME): File {
        val modelsDir = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
        modelsDir.mkdirs()
        return File(modelsDir, fileName)
    }

    fun isModelAvailable(modelFile: File = defaultExternalModelFile()): Boolean {
        return modelFile.exists() && modelFile.isFile && modelFile.length() > 0L
    }

    suspend fun initializeFromExternalPath(
        modelPath: String = defaultExternalModelFile().absolutePath,
        preferGpu: Boolean = true
    ): Result<Unit> = withContext(slmDispatcher) {
        runCatching {
            require(!modelPath.contains("android_asset", ignoreCase = true) && !modelPath.startsWith("assets/")) {
                "Security/APK rule violation: .litertlm weights must NEVER be loaded from assets/."
            }
            val file = File(modelPath)
            require(file.exists() && file.isFile) {
                "External .litertlm model not found at: $modelPath"
            }

            if (engine != null && loadedModelPath == modelPath) {
                return@runCatching
            }

            engine?.close()
            engine = null

            val primaryConfig = EngineConfig(
                modelPath = file.absolutePath,
                backend = if (preferGpu) Backend.GPU() else Backend.CPU(),
                maxNumTokens = 2048
            )

            val created = try {
                Engine(primaryConfig).also { it.initialize() }
            } catch (gpuError: Exception) {
                if (!preferGpu) throw gpuError
                val cpuConfig = EngineConfig(
                    modelPath = file.absolutePath,
                    backend = Backend.CPU(),
                    maxNumTokens = 2048
                )
                Engine(cpuConfig).also { it.initialize() }
            }

            engine = created
            loadedModelPath = file.absolutePath
        }
    }

    suspend fun extractCandidateBrandLine(noisyOcrLine: String): Result<String> = withContext(slmDispatcher) {
        runCatching {
            val activeEngine = checkNotNull(engine) {
                "LiteRT-LM Engine is not initialized. Place .litertlm weights in external storage first."
            }
            val redactedInput = PiiRedactor.redact(noisyOcrLine).sanitizedText
            val prompt = buildString {
                append("Normalize this single noisy Indian prescription line into ONLY `BrandName | Dose | Frequency` without inventing salts:\n")
                append(redactedInput)
            }
            activeEngine.createConversation().use { conversation ->
                val response = conversation.sendMessage(prompt)
                response.toString().trim()
            }
        }
    }

    override fun close() {
        try {
            engine?.close()
        } catch (_: Exception) {
        } finally {
            engine = null
            loadedModelPath = null
            slmDispatcher.close()
        }
    }

    companion object {
        const val DEFAULT_MODEL_FILENAME = "medgemma_1b_q4.litertlm"
    }
}
