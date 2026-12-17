package com.nijoush.app.data.local.reference

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

/**
 * Thread-safe, main-thread-safe opener for the read-only reference database (nijoush_drugs.db).
 * Extracts nijoush_drugs.db.gz (or raw nijoush_drugs.db) from APK assets into app internal storage
 * on first launch or version bump using an atomic temp-file rename.
 */
class DrugReferenceDatabase(
    private val context: Context,
    private val expectedVersion: String = DEFAULT_EXPECTED_VERSION,
    private val explicitDbFile: File? = null,
) {
    private val openMutex = Mutex()

    @Volatile
    private var cachedDb: SQLiteDatabase? = null

    @Volatile
    var lastOpenLatencyMs: Long = -1L
        private set

    suspend fun getReadableDatabase(): SQLiteDatabase {
        cachedDb?.takeIf { it.isOpen }?.let { return it }
        return openMutex.withLock {
            cachedDb?.takeIf { it.isOpen }?.let { return@withLock it }
            val started = SystemClock.elapsedRealtime()
            withContext(Dispatchers.IO) {
                val targetFile = explicitDbFile ?: ensureExtractedDatabase()
                require(targetFile.exists() && targetFile.length() > 0L) {
                    "Reference drug database not found at ${targetFile.absolutePath}"
                }
                val db = SQLiteDatabase.openDatabase(
                    targetFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY,
                )
                cachedDb = db
                lastOpenLatencyMs = SystemClock.elapsedRealtime() - started
                db
            }
        }
    }

    private fun ensureExtractedDatabase(): File {
        val refDir = File(context.filesDir, "reference").apply { mkdirs() }
        val dbFile = File(refDir, DB_FILE_NAME)

        val currentVersion = if (dbFile.exists() && dbFile.length() > 0L) {
            readInstalledVersion(dbFile)
        } else {
            null
        }
        if (currentVersion == expectedVersion) {
            return dbFile
        }

        val assetList = runCatching { context.assets.list("")?.toSet().orEmpty() }.getOrDefault(emptySet())
        val hasGzip = DB_GZ_FILE_NAME in assetList
        val hasRaw = DB_FILE_NAME in assetList

        if (!hasGzip && !hasRaw) {
            if (dbFile.exists() && dbFile.length() > 0L) {
                return dbFile
            }
            error(
                "Neither $DB_GZ_FILE_NAME nor $DB_FILE_NAME found in assets/ or ${dbFile.absolutePath}.",
            )
        }

        val tempFile = File(refDir, "$DB_FILE_NAME.tmp")
        if (tempFile.exists()) tempFile.delete()

        if (hasGzip) {
            context.assets.open(DB_GZ_FILE_NAME).use { rawIn ->
                GZIPInputStream(rawIn, 64 * 1024).use { gzIn ->
                    FileOutputStream(tempFile).use { output ->
                        gzIn.copyTo(output, bufferSize = 64 * 1024)
                        output.fd.sync()
                    }
                }
            }
        } else {
            context.assets.open(DB_FILE_NAME).use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.fd.sync()
                }
            }
        }

        if (dbFile.exists()) {
            dbFile.delete()
        }
        check(tempFile.renameTo(dbFile)) {
            "Failed to atomically move extracted DB to ${dbFile.absolutePath}"
        }
        return dbFile
    }

    private fun readInstalledVersion(dbFile: File): String? = runCatching {
        SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY,
        ).use { db ->
            db.rawQuery(
                "SELECT value FROM db_metadata WHERE key = 'db_version' LIMIT 1",
                null,
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }
    }.getOrNull()

    fun close() {
        cachedDb?.takeIf { it.isOpen }?.close()
        cachedDb = null
    }

    companion object {
        const val DB_FILE_NAME = "nijoush_drugs.db"
        const val DB_GZ_FILE_NAME = "nijoush_drugs.db.gz"
        const val DEFAULT_EXPECTED_VERSION = "2026.12.17-full"
    }
}
