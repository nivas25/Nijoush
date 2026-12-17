package com.nijoush.app.data.local.reference

import android.database.Cursor
import com.nijoush.app.domain.model.BannedFdcInfo
import com.nijoush.app.domain.model.DrugSearchResult
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.SafetyRuleRecord
import com.nijoush.app.domain.model.SaltSnapshot
import com.nijoush.app.domain.repository.DrugReferenceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DrugReferenceRepositoryImpl(
    private val refDb: DrugReferenceDatabase,
) : DrugReferenceRepository {

    override suspend fun searchBrandsFts(
        query: String,
        limit: Int,
    ): List<DrugSearchResult> = withContext(Dispatchers.IO) {
        val tokens = sanitizeTokens(query)
        if (tokens.isEmpty()) return@withContext emptyList()

        val ftsQuery = tokens.joinToString(" ") { "$it*" }
        val normPrefix = tokens.joinToString(" ")
        val db = refDb.getReadableDatabase()

        val sql = """
            SELECT
                d.id, d.brand_name, d.normalized_brand, d.manufacturer, d.pack_size,
                d.is_discontinued, d.is_cdsco_banned, d.ban_notification_ref,
                d.salts_display, d.salt_count
            FROM drugs_fts f
            INNER JOIN drugs d ON d.id = f.docid
            WHERE drugs_fts MATCH ?
            ORDER BY
                CASE WHEN d.normalized_brand = ? THEN 0
                     WHEN d.normalized_brand LIKE ? THEN 1
                     WHEN d.normalized_brand LIKE ? THEN 2
                     ELSE 3 END,
                d.is_discontinued ASC,
                LENGTH(d.brand_name) ASC
            LIMIT ?
        """.trimIndent()

        val results = mutableListOf<DrugSearchResult>()
        db.rawQuery(sql, arrayOf(ftsQuery, normPrefix, "$normPrefix %", "$normPrefix%", limit.toString())).use { c ->
            while (c.moveToNext()) {
                results += cursorToSearchResult(c)
            }
        }
        results
    }

    override suspend fun searchBrandsWithSalts(
        query: String,
        limit: Int,
    ): List<DrugWithSalts> = searchBrandsFts(query, limit).mapNotNull { getDrugWithSalts(it.drugId) }

    override suspend fun getDrugWithSalts(drugId: Long): DrugWithSalts? = withContext(Dispatchers.IO) {
        val db = refDb.getReadableDatabase()
        val drugSql = """
            SELECT
                id, brand_name, normalized_brand, manufacturer, pack_size,
                is_discontinued, is_cdsco_banned, ban_notification_ref,
                salts_display, salt_count, raw_composition, source_provenance
            FROM drugs
            WHERE id = ?
            LIMIT 1
        """.trimIndent()

        var searchResult: DrugSearchResult? = null
        var rawComp = ""
        var provenance = ""
        db.rawQuery(drugSql, arrayOf(drugId.toString())).use { c ->
            if (c.moveToFirst()) {
                searchResult = cursorToSearchResult(c)
                rawComp = c.getString(10) ?: ""
                provenance = c.getString(11) ?: ""
            }
        }
        val found = searchResult ?: return@withContext null

        val saltsSql = """
            SELECT salt_name, canonical_salt, atc_class, strength_value, unit, mg_equivalent, display_strength
            FROM drug_salts
            WHERE drug_id = ?
            ORDER BY id ASC
        """.trimIndent()

        val salts = mutableListOf<SaltSnapshot>()
        db.rawQuery(saltsSql, arrayOf(drugId.toString())).use { c ->
            while (c.moveToNext()) {
                salts += SaltSnapshot(
                    saltName = c.getString(0),
                    canonicalSalt = c.getString(1),
                    atcClass = c.getString(2),
                    strengthValue = if (c.isNull(3)) null else c.getDouble(3),
                    unit = c.getString(4),
                    mgEquivalent = if (c.isNull(5)) null else c.getDouble(5),
                    displayStrength = c.getString(6) ?: "",
                )
            }
        }

        DrugWithSalts(
            drug = found,
            rawComposition = rawComp,
            sourceProvenance = provenance,
            salts = salts,
        )
    }

    override suspend fun resolveBrandBestMatch(brandQuery: String): DrugWithSalts? = withContext(Dispatchers.IO) {
        val norm = normalizeBrand(brandQuery)
        if (norm.isEmpty()) return@withContext null

        val db = refDb.getReadableDatabase()
        val exactSql = """
            SELECT id FROM drugs
            WHERE normalized_brand = ?
            ORDER BY is_discontinued ASC, id ASC
            LIMIT 1
        """.trimIndent()

        var matchedId: Long? = null
        db.rawQuery(exactSql, arrayOf(norm)).use { c ->
            if (c.moveToFirst()) matchedId = c.getLong(0)
        }

        if (matchedId == null) {
            matchedId = searchBrandsFts(brandQuery, limit = 1).firstOrNull()?.drugId
        }

        // Indian STT phonetic & split-word recovery (e.g., "a zip roll 500" -> "Azithral 500", "tell ma am" -> "Telma AM")
        if (matchedId == null) {
            val cleaned = applyIndianPhoneticFixes(norm)
            if (cleaned != norm) {
                db.rawQuery(exactSql, arrayOf(cleaned)).use { c ->
                    if (c.moveToFirst()) matchedId = c.getLong(0)
                }
                if (matchedId == null) {
                    matchedId = searchBrandsFts(cleaned, limit = 1).firstOrNull()?.drugId
                }
            }
            if (matchedId == null) {
                matchedId = fuzzyPhoneticSearchId(db, cleaned)
            }
        }
        matchedId?.let { getDrugWithSalts(it) }
    }

    private fun applyIndianPhoneticFixes(norm: String): String {
        var s = norm
        val replacements = listOf(
            Regex("\\ba\\s*zip\\s*roll\\b") to "azithral",
            Regex("\\baziprol\\b") to "azithral",
            Regex("\\bazithro\\b") to "azithral",
            Regex("\\btell\\s+ma\\b") to "telma",
            Regex("\\btel\\s+ma\\b") to "telma",
            Regex("\\btask\\s+lock\\b") to "tazloc",
            Regex("\\btas\\s+lock\\b") to "tazloc",
            Regex("\\bthyroid\\s+norm\\b") to "thyronorm",
            Regex("\\baugment\\s+in\\b") to "augmentin",
            Regex("\\bcombi\\s+flame?\\b") to "combiflam",
            Regex("\\bcombiflame\\b") to "combiflam",
            Regex("\\beco\\s+sprin\\b") to "ecosprin",
            Regex("\\bpanto\\s+cid\\b") to "pantocid",
            Regex("\\bglyco\\s+met\\b") to "glycomet",
            Regex("\\bam\\s+long\\b") to "amlong",
            Regex("\\bpan\\s+tea\\b") to "pan d",
            Regex("\\ba\\s+m\\b") to "am",
        )
        replacements.forEach { (pat, rep) ->
            s = pat.replace(s, rep)
        }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun fuzzyPhoneticSearchId(db: android.database.sqlite.SQLiteDatabase, query: String): Long? {
        val tokens = query.split(" ").filter { it.isNotBlank() }
        val head = tokens.firstOrNull()?.takeIf { it.length >= 2 } ?: return null
        val targetNumbers = tokens.filter { it.all(Char::isDigit) }
        val targetJoined = tokens.joinToString("")
        val targetSkel = consonantSkeleton(targetJoined)

        val prefix2 = head.take(2)
        val candidates = mutableListOf<Pair<Long, String>>()
        val sql = """
            SELECT id, normalized_brand FROM drugs
            WHERE normalized_brand LIKE ?
            ORDER BY is_discontinued ASC, LENGTH(brand_name) ASC
            LIMIT 120
        """.trimIndent()
        db.rawQuery(sql, arrayOf("$prefix2%")).use { c ->
            while (c.moveToNext()) {
                candidates += c.getLong(0) to c.getString(1)
            }
        }
        if (candidates.isEmpty()) return null

        var bestId: Long? = null
        var bestScore = 0.0
        for ((id, candNorm) in candidates) {
            val candTokens = candNorm.split(" ")
            val candNumbers = candTokens.filter { it.all(Char::isDigit) }
            // Protect numeric strength suffixes (e.g., 50 vs 100, 625 vs 375)
            if (targetNumbers.isNotEmpty() && candNumbers.isNotEmpty() && targetNumbers != candNumbers) {
                continue
            }
            val candJoined = candTokens.joinToString("")
            val strSim = normalizedLevenshteinSimilarity(targetJoined, candJoined)
            val skelSim = normalizedLevenshteinSimilarity(targetSkel, consonantSkeleton(candJoined))
            val combined = 0.55 * strSim + 0.45 * skelSim
            if (combined > bestScore) {
                bestScore = combined
                bestId = id
            }
        }
        return if (bestScore >= 0.72) bestId else null
    }

    private fun consonantSkeleton(s: String): String {
        val normalized = s.lowercase()
            .replace("ph", "f")
            .replace("z", "s")
            .replace("k", "c")
            .replace("q", "c")
            .replace("w", "v")
        return normalized.filterIndexed { i, ch ->
            i == 0 || ch.isDigit() || ch !in "aeiouy"
        }
    }

    private fun normalizedLevenshteinSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1.0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = i - 1
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return 1.0 - dp[b.length].toDouble() / maxLen.toDouble()
    }

    override suspend fun checkCdscoBan(canonicalSalts: List<String>): BannedFdcInfo? = withContext(Dispatchers.IO) {
        if (canonicalSalts.isEmpty()) return@withContext null
        val key = canonicalSalts.map { it.trim().lowercase() }.distinct().sorted().joinToString("+")
        val db = refDb.getReadableDatabase()
        val sql = """
            SELECT canonical_salts_key, combination_display, gazette_ref, ban_date, reason
            FROM banned_fdcs
            WHERE canonical_salts_key = ?
            LIMIT 1
        """.trimIndent()

        db.rawQuery(sql, arrayOf(key)).use { c ->
            if (c.moveToFirst()) {
                BannedFdcInfo(
                    canonicalSaltsKey = c.getString(0),
                    combinationDisplay = c.getString(1),
                    gazetteRef = c.getString(2),
                    banDate = c.getString(3),
                    reason = c.getString(4),
                )
            } else {
                null
            }
        }
    }

    override suspend fun getTier1SafetyRules(): List<SafetyRuleRecord> = withContext(Dispatchers.IO) {
        val db = refDb.getReadableDatabase()
        val sql = """
            SELECT rule_id, rule_type, severity, title, trigger_json, clinical_rationale, recommended_action, source_citation
            FROM safety_rules
            ORDER BY rule_id ASC
        """.trimIndent()
        val rules = mutableListOf<SafetyRuleRecord>()
        db.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                rules += SafetyRuleRecord(
                    ruleId = c.getString(0),
                    ruleType = c.getString(1),
                    severity = c.getString(2),
                    title = c.getString(3),
                    triggerJson = c.getString(4),
                    clinicalRationale = c.getString(5),
                    recommendedAction = c.getString(6),
                    sourceCitation = c.getString(7),
                )
            }
        }
        rules
    }

    override suspend fun getMetadata(): Map<String, String> = withContext(Dispatchers.IO) {
        val db = refDb.getReadableDatabase()
        val out = linkedMapOf<String, String>()
        db.rawQuery("SELECT key, value FROM db_metadata ORDER BY key ASC", null).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = c.getString(1)
            }
        }
        out
    }

    private fun cursorToSearchResult(c: Cursor): DrugSearchResult = DrugSearchResult(
        drugId = c.getLong(0),
        brandName = c.getString(1),
        normalizedBrand = c.getString(2),
        manufacturer = c.getString(3),
        packSize = c.getString(4),
        isDiscontinued = c.getInt(5) == 1,
        isCdscoBanned = c.getInt(6) == 1,
        banNotificationRef = c.getString(7),
        saltsDisplay = c.getString(8),
        saltCount = c.getInt(9),
    )

    private fun normalizeBrand(raw: String): String =
        raw.lowercase()
            .replace("-", " ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun sanitizeTokens(raw: String): List<String> =
        normalizeBrand(raw)
            .split(" ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}
