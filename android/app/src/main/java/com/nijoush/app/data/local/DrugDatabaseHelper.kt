package com.nijoush.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nijoush.app.domain.engine.BannedFdcRecord
import com.nijoush.app.domain.engine.BrandSaltCanonicalizer
import com.nijoush.app.domain.engine.DrugCatalogEntry
import com.nijoush.app.domain.engine.DrugCatalogLookup
import com.nijoush.app.domain.engine.DrugLookupResult
import com.nijoush.app.domain.engine.ResolutionMethod
import com.nijoush.app.domain.engine.SaltComponent
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Native SQLiteOpenHelper providing direct FTS5 MATCH queries against `demo_subset.db`
 * copied from `assets/` on first launch (SPEC.md §3.1 & §4), with exact parity to `DrugLookupRepository`.
 */
class DrugDatabaseHelper(
    private val context: Context
) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION), DrugCatalogLookup {

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        const val DB_NAME = "demo_subset.db"
        const val ASSET_DB_NAME = "demo_subset.db"
        const val DB_VERSION = 1
    }

    init {
        ensurePrepopulatedDatabase()
    }

    private fun ensurePrepopulatedDatabase() {
        val dbFile: File = context.getDatabasePath(DB_NAME)
        if (dbFile.exists() && dbFile.length() > 0L) return

        dbFile.parentFile?.mkdirs()
        try {
            context.assets.open(ASSET_DB_NAME).use { input ->
                FileOutputStream(dbFile).use { output ->
                    input.copyTo(output)
                }
            }
        } catch (_: Exception) {
            // Asset may not be present before sync; onCreate creates empty FTS5 schema safely.
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS db_metadata (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS drugs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                brand_name TEXT NOT NULL,
                normalized_brand TEXT NOT NULL,
                manufacturer TEXT,
                price_inr REAL,
                is_discontinued INTEGER NOT NULL DEFAULT 0,
                dosage_form TEXT,
                pack_size_label TEXT,
                salts_json TEXT NOT NULL,
                salts_display TEXT NOT NULL,
                salt_count INTEGER NOT NULL,
                is_banned_fdc INTEGER NOT NULL DEFAULT 0,
                ban_notification_ref TEXT,
                source_provenance TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_drugs_norm_brand ON drugs(normalized_brand)")
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS drugs_fts USING fts5(
                brand_name,
                normalized_brand,
                salts_display,
                manufacturer,
                content='drugs',
                content_rowid='id',
                tokenize='unicode61 remove_diacritics 2'
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS banned_fdcs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fdc_combination TEXT NOT NULL,
                canonical_salts_key TEXT NOT NULL,
                gazette_notification TEXT NOT NULL,
                ban_date TEXT NOT NULL,
                reason TEXT NOT NULL,
                source_url TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_banned_salts_key ON banned_fdcs(canonical_salts_key)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Pre-populated reference DB upgrades replace file cleanly when db_version advances.
    }

    override fun getDbVersion(): String {
        val db = readableDatabase
        return try {
            db.rawQuery("SELECT value FROM db_metadata WHERE key = 'db_version' LIMIT 1", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else "demo-offline-1.0.0"
            }
        } catch (_: Exception) {
            "demo-offline-1.0.0"
        }
    }

    override fun resolveBrand(brandQuery: String): DrugLookupResult {
        val tokens = BrandSaltCanonicalizer.tokenizeBrand(brandQuery)
        if (tokens.isEmpty()) return DrugLookupResult(null, ResolutionMethod.UNRESOLVED)

        val normQ = tokens.joinToString(" ")
        val compQ = tokens.joinToString("")
        val db = readableDatabase

        // 1a. Exact normalized_brand match
        db.rawQuery(
            "SELECT * FROM drugs WHERE normalized_brand = ? LIMIT 1",
            arrayOf(normQ)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return DrugLookupResult(readDrugEntry(cursor), ResolutionMethod.EXACT)
            }
        }

        // 1b. Compact alphanumeric exact match (e.g., "TelmaAM" -> "telmaam")
        db.rawQuery(
            "SELECT * FROM drugs WHERE REPLACE(normalized_brand, ' ', '') = ? LIMIT 1",
            arrayOf(compQ)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return DrugLookupResult(readDrugEntry(cursor), ResolutionMethod.EXACT)
            }
        }

        // 2a. Sanitized FTS5 AND MATCH (quoted tokens so '-' never acts as NOT)
        val ftsAndQuery = tokens.joinToString(" ") { "\"$it\"" }
        try {
            val candidates = queryFtsCandidates(db, ftsAndQuery, limit = 8)
            val best = candidates.maxByOrNull { similarity(compQ, BrandSaltCanonicalizer.compactBrand(it.brandName)) }
            if (best != null && similarity(compQ, BrandSaltCanonicalizer.compactBrand(best.brandName)) >= 0.72) {
                return DrugLookupResult(best, ResolutionMethod.FTS5)
            }
        } catch (_: Exception) {
        }

        // 2b. FTS5 OR/prefix fallback for OCR variants / suffixes (e.g. "Augmentin 625 Duo")
        val ftsOrQuery = tokens.joinToString(" OR ") { "\"$it\"*" }
        try {
            val candidatesOr = queryFtsCandidates(db, ftsOrQuery, limit = 12)
            val bestOr = candidatesOr.maxByOrNull { similarity(compQ, BrandSaltCanonicalizer.compactBrand(it.brandName)) }
            if (bestOr != null && similarity(compQ, BrandSaltCanonicalizer.compactBrand(bestOr.brandName)) >= 0.82) {
                return DrugLookupResult(bestOr, ResolutionMethod.FTS5)
            }
        } catch (_: Exception) {
        }

        // 3. High-threshold fuzzy brand scan (handles minor OCR character substitutions)
        val firstPrefix = if (tokens[0].length >= 3) tokens[0].take(3) else tokens[0]
        val fuzzyPool = mutableListOf<DrugCatalogEntry>()
        db.rawQuery(
            "SELECT * FROM drugs WHERE normalized_brand LIKE ? LIMIT 150",
            arrayOf("$firstPrefix%")
        ).use { cursor ->
            while (cursor.moveToNext()) {
                fuzzyPool.add(readDrugEntry(cursor))
            }
        }
        if (fuzzyPool.isEmpty()) {
            db.rawQuery("SELECT * FROM drugs LIMIT 500", null).use { cursor ->
                while (cursor.moveToNext()) {
                    fuzzyPool.add(readDrugEntry(cursor))
                }
            }
        }

        var bestFuzzy: DrugCatalogEntry? = null
        var bestRatio = 0.0
        for (entry in fuzzyPool) {
            val ratio = max(
                similarity(normQ, entry.normalizedBrand),
                similarity(compQ, BrandSaltCanonicalizer.compactBrand(entry.brandName))
            )
            if (ratio > bestRatio) {
                bestRatio = ratio
                bestFuzzy = entry
            }
        }

        if (bestFuzzy != null && bestRatio >= 0.82) {
            return DrugLookupResult(bestFuzzy, ResolutionMethod.FUZZY)
        }

        return DrugLookupResult(null, ResolutionMethod.UNRESOLVED)
    }

    private fun queryFtsCandidates(db: SQLiteDatabase, matchQuery: String, limit: Int): List<DrugCatalogEntry> {
        val list = mutableListOf<DrugCatalogEntry>()
        db.rawQuery(
            """
            SELECT d.* FROM drugs_fts
            JOIN drugs d ON d.id = drugs_fts.rowid
            WHERE drugs_fts MATCH ?
            ORDER BY bm25(drugs_fts)
            LIMIT ?
            """.trimIndent(),
            arrayOf(matchQuery, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(readDrugEntry(cursor))
            }
        }
        return list
    }

    fun searchDrugsFts(query: String, limit: Int = 20): List<DrugCatalogEntry> {
        val fts = BrandSaltCanonicalizer.sanitizeFtsQuery(query)
        if (fts.isBlank()) return emptyList()
        return try {
            queryFtsCandidates(readableDatabase, fts, limit)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun findBannedFdcBySaltsKey(canonicalSaltsKey: String): BannedFdcRecord? {
        if (canonicalSaltsKey.isBlank()) return null
        readableDatabase.rawQuery(
            "SELECT * FROM banned_fdcs WHERE canonical_salts_key = ? LIMIT 1",
            arrayOf(canonicalSaltsKey)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return BannedFdcRecord(
                    id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    fdcCombination = cursor.getString(cursor.getColumnIndexOrThrow("fdc_combination")),
                    canonicalSaltsKey = cursor.getString(cursor.getColumnIndexOrThrow("canonical_salts_key")),
                    gazetteNotification = cursor.getString(cursor.getColumnIndexOrThrow("gazette_notification")),
                    banDate = cursor.getString(cursor.getColumnIndexOrThrow("ban_date")),
                    reason = cursor.getString(cursor.getColumnIndexOrThrow("reason")),
                    sourceUrl = cursor.getString(cursor.getColumnIndexOrThrow("source_url"))
                )
            }
        }
        return null
    }

    override fun findBrandByCanonicalSalt(canonicalSalt: String): List<DrugCatalogEntry> {
        return searchDrugsFts(canonicalSalt, limit = 10)
    }

    private fun readDrugEntry(cursor: android.database.Cursor): DrugCatalogEntry {
        val saltsJson = cursor.getString(cursor.getColumnIndexOrThrow("salts_json"))
        val salts = try {
            json.decodeFromString<List<SaltComponent>>(saltsJson)
        } catch (_: Exception) {
            emptyList()
        }
        val priceIdx = cursor.getColumnIndexOrThrow("price_inr")
        val mfgIdx = cursor.getColumnIndexOrThrow("manufacturer")
        val formIdx = cursor.getColumnIndexOrThrow("dosage_form")
        val packIdx = cursor.getColumnIndexOrThrow("pack_size_label")
        val banIdx = cursor.getColumnIndexOrThrow("ban_notification_ref")

        return DrugCatalogEntry(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            brandName = cursor.getString(cursor.getColumnIndexOrThrow("brand_name")),
            normalizedBrand = cursor.getString(cursor.getColumnIndexOrThrow("normalized_brand")),
            manufacturer = if (cursor.isNull(mfgIdx)) null else cursor.getString(mfgIdx),
            priceInr = if (cursor.isNull(priceIdx)) null else cursor.getDouble(priceIdx),
            isDiscontinued = cursor.getInt(cursor.getColumnIndexOrThrow("is_discontinued")) != 0,
            dosageForm = if (cursor.isNull(formIdx)) null else cursor.getString(formIdx),
            packSizeLabel = if (cursor.isNull(packIdx)) null else cursor.getString(packIdx),
            salts = salts,
            saltsDisplay = cursor.getString(cursor.getColumnIndexOrThrow("salts_display")),
            isBannedFdc = cursor.getInt(cursor.getColumnIndexOrThrow("is_banned_fdc")) != 0,
            banNotificationRef = if (cursor.isNull(banIdx)) null else cursor.getString(banIdx),
            sourceProvenance = cursor.getString(cursor.getColumnIndexOrThrow("source_provenance"))
        )
    }

    private fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1.0
        val dist = levenshtein(a, b)
        return 1.0 - dist.toDouble() / maxLen.toDouble()
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}
