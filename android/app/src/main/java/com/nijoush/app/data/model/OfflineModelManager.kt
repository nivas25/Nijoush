package com.nijoush.app.data.model

import android.content.Context
import android.net.Uri
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Installs gemma-4-E2B-it.litertlm beside the path [com.nijoush.app.data.ai.agent.LiteRtLmEngineManager] already searches.
 * A missing file is a normal state: intake and doctor mode keep their non-LLM fallbacks.
 */
class OfflineModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    data class ModelStatus(
        val installed: Boolean,
        val absolutePath: String?,
        val sizeBytes: Long,
        val freeBytes: Long,
    )

    fun status(): ModelStatus {
        val file = locateInstalled()
        return ModelStatus(
            installed = file != null,
            absolutePath = file?.absolutePath,
            sizeBytes = file?.length() ?: 0L,
            freeBytes = freeBytes(modelsDir()),
        )
    }

    fun modelsDir(): File {
        val dir = appContext.getExternalFilesDir("models") ?: File(appContext.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun downloadPreferred(onProgress: (Float) -> Unit): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = modelsDir()
            ensureSpace(dir, REQUIRED_FREE_BYTES)
            val dest = File(dir, PREFERRED_NAME)
            val temp = File(dir, "$PREFERRED_NAME.partial")
            if (temp.exists()) temp.delete()
            val request = Request.Builder()
                .url(DOWNLOAD_URL)
                .header("User-Agent", "Nijoush/1.0.0 (Android)")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Download failed (HTTP ${response.code}). Import a local .litertlm file instead.")
                }
                val body = response.body ?: error("Empty download response.")
                val contentType = body.contentType()?.toString().orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    error("The model host returned a web page. Import a local .litertlm file instead.")
                }
                val total = body.contentLength()
                if (total in 1 until MIN_MODEL_BYTES) {
                    error("Download was only ${formatBytes(total)}. Import a local .litertlm file instead.")
                }
                body.byteStream().use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var readSum = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            readSum += count
                            if (total > 0L) {
                                onProgress((readSum.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                        output.fd.sync()
                    }
                }
            }
            finishWrite(temp, dest)
            onProgress(1f)
            dest
        }
    }

    suspend fun importLocal(uri: Uri, onProgress: (Float) -> Unit): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = modelsDir()
            val resolver = appContext.contentResolver
            val total = resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            val needed = if (total > 0L) total + (256L * 1024L * 1024L) else REQUIRED_FREE_BYTES
            ensureSpace(dir, needed)
            val dest = File(dir, PREFERRED_NAME)
            val temp = File(dir, "$PREFERRED_NAME.partial")
            if (temp.exists()) temp.delete()
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var readSum = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        readSum += count
                        if (total > 0L) {
                            onProgress((readSum.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.fd.sync()
                }
            } ?: error("Could not read the selected file.")
            finishWrite(temp, dest)
            onProgress(1f)
            dest
        }
    }

    private fun locateInstalled(): File? {
        val preferred = listOf(
            PREFERRED_NAME,
            "gemma-4-e2b-it.litertlm",
            "gemma-4-E4B-it.litertlm",
            "gemma-4-e4b-it.litertlm",
        )
        val dirs = listOfNotNull(
            appContext.getExternalFilesDir("models"),
            File(appContext.filesDir, "models"),
        )
        for (dir in dirs) {
            if (!dir.exists()) continue
            for (name in preferred) {
                val file = File(dir, name)
                if (file.isFile && file.length() > MIN_MODEL_BYTES) return file
            }
            val any = dir.listFiles()?.firstOrNull { candidate ->
                candidate.isFile &&
                    candidate.name.endsWith(".litertlm", ignoreCase = true) &&
                    candidate.length() > MIN_MODEL_BYTES
            }
            if (any != null) return any
        }
        return null
    }

    private fun ensureSpace(dir: File, needed: Long) {
        val free = freeBytes(dir)
        if (free in 0 until needed) {
            error("Not enough free space. Need ${formatBytes(needed)}, free ${formatBytes(free)}.")
        }
    }

    private fun finishWrite(temp: File, dest: File) {
        if (!temp.isFile || temp.length() <= MIN_MODEL_BYTES) {
            temp.delete()
            error("That file is too small to be gemma-4-E2B-it.litertlm.")
        }
        if (dest.exists()) dest.delete()
        check(temp.renameTo(dest)) { "Could not finish saving the model." }
    }

    companion object {
        const val PREFERRED_NAME = "gemma-4-E2B-it.litertlm"
        const val DOWNLOAD_URL =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm?download=true"
        const val MIN_MODEL_BYTES = 10_000_000L
        const val REQUIRED_FREE_BYTES = 3_200_000_000L

        fun freeBytes(dir: File): Long = runCatching {
            StatFs(dir.absolutePath).availableBytes
        }.getOrDefault(-1L)

        fun formatBytes(bytes: Long): String {
            if (bytes < 0L) return "n/a"
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
            return String.format(Locale.US, "%.2f GB", mb / 1024.0)
        }
    }
}
