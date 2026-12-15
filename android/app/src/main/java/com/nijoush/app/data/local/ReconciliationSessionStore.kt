package com.nijoush.app.data.local

import android.content.Context
import com.nijoush.app.domain.engine.ReconciliationResult
import com.nijoush.app.domain.engine.Tier1SafetyRuleSet
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persists reconciliation sessions as local JSON files and loads curated Tier-1 safety rules
 * from `assets/tier1_safety_rules.json` (DPDP offline-first compliance).
 */
class ReconciliationSessionStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val sessionsDir: File
        get() = File(context.filesDir, "sessions").apply { mkdirs() }

    fun loadTier1SafetyRules(): Tier1SafetyRuleSet {
        return try {
            context.assets.open("tier1_safety_rules.json").bufferedReader().use { reader ->
                json.decodeFromString<Tier1SafetyRuleSet>(reader.readText())
            }
        } catch (_: Exception) {
            Tier1SafetyRuleSet(version = "fallback-empty", rules = emptyList())
        }
    }

    fun saveSession(sessionId: String, result: ReconciliationResult): File {
        val safeId = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(sessionsDir, "$safeId.json")
        file.writeText(json.encodeToString(result))
        return file
    }

    fun loadSession(sessionId: String): ReconciliationResult? {
        val safeId = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(sessionsDir, "$safeId.json")
        if (!file.exists()) return null
        return try {
            json.decodeFromString<ReconciliationResult>(file.readText())
        } catch (_: Exception) {
            null
        }
    }

    fun listSessionIds(): List<String> {
        return sessionsDir.listFiles { f -> f.extension == "json" }
            ?.sortedByDescending { it.lastModified() }
            ?.map { it.nameWithoutExtension }
            .orEmpty()
    }
}
