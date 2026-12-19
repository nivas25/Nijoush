package com.nijoush.app.data.ai.agent

import android.util.Base64
import android.util.Log
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.domain.agent.CompactClinicalSnapshot
import com.nijoush.app.domain.agent.DoctorTurnActionType
import com.nijoush.app.domain.agent.GuardrailSupervisor
import com.nijoush.app.domain.agent.NijoushEngineMode
import com.nijoush.app.domain.agent.NijoushIntentModel
import com.nijoush.app.domain.agent.NijoushSharedPrompts
import com.nijoush.app.domain.agent.StructuredDoctorAction
import com.nijoush.app.domain.agent.StructuredDoctorTurn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

private val lenientTurnJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/**
 * Online Vertex AI (`gemini-3-flash-preview`, thinkingBudget = 0, single HTTPS call) adapter.
 */
class VertexDoctorIntentModel(
    private val vertexClient: VertexAiExpressClient,
) : NijoushIntentModel {
    override val engineMode: NijoushEngineMode = NijoushEngineMode.ONLINE_VERTEX_AI

    override suspend fun parseTurn(
        snapshot: CompactClinicalSnapshot,
        userText: String?,
        audioFile: File?,
    ): Result<StructuredDoctorTurn> = runCatching {
        val scrubbedText = userText?.let { GuardrailSupervisor.scrubPhi(it, snapshot.patientDetails) }
        val audioB64 = audioFile?.takeIf { it.exists() && it.length() > 44L }?.let {
            Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)
        }
        val raw = vertexClient.parseDoctorTurnSingleCall(
            systemPrompt = NijoushSharedPrompts.DOCTOR_TURN_SYSTEM_PROMPT,
            snapshotBlock = snapshot.anonymizedBlock,
            spokenText = scrubbedText,
            audioBase64 = audioB64,
            audioMimeType = if (audioFile?.extension?.equals("wav", ignoreCase = true) == true) "audio/wav" else "audio/mp4",
        )
        DoctorTurnJsonNormalizer.decodeOrRescue(raw, snapshot)
    }
}

/**
 * Offline Gemma 4 E2B (.litertlm) adapter executing inside a fresh Conversation with enableThinking=false.
 */
class OfflineGemmaDoctorIntentModel(
    private val liteRtManager: LiteRtLmEngineManager,
) : NijoushIntentModel {
    override val engineMode: NijoushEngineMode = NijoushEngineMode.OFFLINE_GEMMA_4_E2B

    override suspend fun parseTurn(
        snapshot: CompactClinicalSnapshot,
        userText: String?,
        audioFile: File?,
    ): Result<StructuredDoctorTurn> = runCatching {
        val scrubbedText = userText?.let { GuardrailSupervisor.scrubPhi(it, snapshot.patientDetails) }
        val rawJson = liteRtManager.generateDoctorTurnRawJson(
            systemPrompt = NijoushSharedPrompts.DOCTOR_TURN_SYSTEM_PROMPT,
            compactClinicalSnapshot = snapshot.anonymizedBlock,
            userText = scrubbedText,
            audioWavFile = audioFile,
        ).getOrThrow()
        Log.d("OfflineGemmaIntent", "raw=$rawJson")
        DoctorTurnJsonNormalizer.decodeOrRescue(rawJson, snapshot)
    }
}

/**
 * Normalizes minor 2B JSON schema variations ("action" -> "type", "medicine" -> "brand_query", etc.)
 * and rescues `actions` via [OfflineRuleDoctorIntentModel] if Gemma returned transcript-only or plain text.
 */
object DoctorTurnJsonNormalizer {

    suspend fun decodeOrRescue(
        rawOutput: String,
        snapshot: CompactClinicalSnapshot,
    ): StructuredDoctorTurn {
        val repaired = LiteRtLmEngineManager.extractAndRepairJsonObject(rawOutput)
        val parsed = runCatching { normalizeAndDecode(repaired) }.getOrNull()

        if (parsed != null) {
            if (parsed.actions.isEmpty() && parsed.transcript.isNotBlank()) {
                val rescued = OfflineRuleDoctorIntentModel
                    .parseTurn(snapshot, parsed.transcript, null)
                    .getOrNull()
                if (rescued != null && rescued.actions.isNotEmpty()) {
                    return parsed.copy(actions = rescued.actions)
                }
            }
            return parsed
        }

        // Plain-text rescue if 2B didn't output balanced JSON
        val plain = rawOutput
            .replace(Regex("```[a-z]*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        return OfflineRuleDoctorIntentModel
            .parseTurn(snapshot, plain, null)
            .getOrDefault(StructuredDoctorTurn(transcript = plain))
    }

    private fun normalizeAndDecode(jsonStr: String): StructuredDoctorTurn {
        val root = lenientTurnJson.parseToJsonElement(jsonStr).jsonObject
        val transcript = root.firstString("transcript", "text", "utterance", "command", "spoken_text").orEmpty()
        val rawActions = (root["actions"] ?: root["commands"] ?: root["orders"])?.let { el ->
            when (el) {
                is JsonArray -> el
                is JsonObject -> JsonArray(listOf(el))
                else -> null
            }
        } ?: JsonArray(emptyList())

        val normalizedActions = rawActions.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawType = obj.firstString("type", "action", "intent", "op")?.uppercase()?.trim().orEmpty()
            val mappedType = when (rawType) {
                "ADD", "ADD_DRUG", "START", "PRESCRIBE", "ORDER" -> DoctorTurnActionType.ADD_DRUG
                "REPLACE", "REPLACE_DRUG", "SWAP", "SWITCH" -> DoctorTurnActionType.REPLACE_DRUG
                "REMOVE", "REMOVE_DRUG", "DELETE" -> DoctorTurnActionType.REMOVE_DRUG
                "STOP", "HOLD", "CONTINUE", "RESTART", "SET_HOME_STATUS", "HOME_STATUS", "STOP_HOME_DRUG", "HOLD_DRUG", "RESTART_DRUG" ->
                    DoctorTurnActionType.SET_HOME_STATUS
                "UPDATE", "UPDATE_DOSE", "SET_DOSE", "CHANGE_DOSE" -> DoctorTurnActionType.UPDATE_DOSE
                "ASK", "QUESTION", "ASK_QUESTION", "QUERY" -> DoctorTurnActionType.ASK_QUESTION
                "ALTERNATIVE", "ASK_ALTERNATIVE", "SAFE_ALTERNATIVE" -> DoctorTurnActionType.ASK_ALTERNATIVE
                "GREET", "HELLO", "IDENTITY", "GREET_OR_IDENTITY", "PERSONA" -> DoctorTurnActionType.GREET_OR_IDENTITY
                "SUMMARIZE", "SUMMARY", "SUMMARIZE_PATIENT", "PATIENT_SUMMARY", "BRIEF" -> DoctorTurnActionType.SUMMARIZE_PATIENT
                "OUT_OF_SCOPE", "OFF_TOPIC", "REFUSE", "NONSENSE", "ABUSE", "NONE" -> DoctorTurnActionType.OUT_OF_SCOPE
                "APPROVE", "APPROVE_DRAFT", "SIGN" -> DoctorTurnActionType.APPROVE_DRAFT
                else -> runCatching { DoctorTurnActionType.valueOf(rawType) }.getOrNull()
            } ?: return@mapNotNull null

            val homeStatus = obj.firstString("home_status", "status") ?: when (rawType) {
                "STOP", "STOP_HOME_DRUG" -> "STOP"
                "HOLD", "HOLD_DRUG" -> "HOLD"
                "CONTINUE", "RESTART", "RESTART_DRUG" -> "CONTINUE"
                else -> null
            }

            StructuredDoctorAction(
                type = mappedType,
                brandQuery = obj.firstString("brand_query", "brand", "medicine", "drug", "medication", "drug_name"),
                targetBrand = obj.firstString("target_brand", "target", "old_brand", "existing_brand")
                    ?: if (mappedType == DoctorTurnActionType.SET_HOME_STATUS || mappedType == DoctorTurnActionType.REMOVE_DRUG) {
                        obj.firstString("brand_query", "brand", "medicine", "drug")
                    } else null,
                newBrandQuery = obj.firstString("new_brand_query", "new_brand", "replacement"),
                homeStatus = homeStatus,
                frequencyCode = obj.firstString("frequency_code", "frequency", "freq", "schedule"),
                timingInstruction = obj.firstString("timing_instruction", "timing", "meal_timing"),
                durationDays = obj["duration_days"]?.jsonPrimitive?.intOrNull
                    ?: obj["days"]?.jsonPrimitive?.intOrNull,
                questionTopic = obj.firstString("question_topic", "question", "topic")
                    ?: if (mappedType == DoctorTurnActionType.ASK_QUESTION) transcript.ifBlank { null } else null,
                reason = obj.firstString("reason"),
            )
        }

        return StructuredDoctorTurn(
            transcript = transcript,
            actions = normalizedActions,
        )
    }

    private fun JsonObject.firstString(vararg keys: String): String? {
        for (k in keys) {
            val v = this[k]?.jsonPrimitive?.contentOrNull?.trim()
            if (!v.isNullOrEmpty() && !v.equals("null", ignoreCase = true)) return v
        }
        return null
    }
}

/**
 * Deterministic fallback intent parser ONLY when device is offline AND `.litertlm` is absent
 * (or rescues transcript-only Gemma outputs). Never guesses missing frequency/timing/duration.
 */
object OfflineRuleDoctorIntentModel : NijoushIntentModel {
    override val engineMode: NijoushEngineMode = NijoushEngineMode.OFFLINE_RULE_ENGINE

    private val freqPhraseRegex = Regex("\\b(twice daily|twice a day|once daily|once a day|thrice daily|thrice a day)\\b", RegexOption.IGNORE_CASE)
    private val freqRegex = Regex("\\b(1-0-0|1-0-1|1-1-1|0-0-1|0-1-0|OD|BD|BID|TDS|TID|HS|SOS)\\b", RegexOption.IGNORE_CASE)
    private val timingRegex = Regex("\\b(before food|after food|empty stomach|AC|PC)\\b", RegexOption.IGNORE_CASE)
    private val daysRegex = Regex("\\b(\\d{1,2})\\s*(?:days?|d)\\b", RegexOption.IGNORE_CASE)

    override suspend fun parseTurn(
        snapshot: CompactClinicalSnapshot,
        userText: String?,
        audioFile: File?,
    ): Result<StructuredDoctorTurn> = runCatching {
        val text = userText?.trim().orEmpty()
        val lower = text.lowercase()
        val actions = mutableListOf<StructuredDoctorAction>()

        val freqRaw = freqRegex.find(text)?.value ?: when (freqPhraseRegex.find(text)?.value?.lowercase()) {
            "once daily", "once a day" -> "1-0-0"
            "twice daily", "twice a day" -> "1-0-1"
            "thrice daily", "thrice a day" -> "1-1-1"
            else -> null
        }
        val timingRaw = timingRegex.find(text)?.value
        val daysRaw = daysRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()

        when {
            lower.contains("auto approve") || lower.contains("approve without") -> {
                actions += StructuredDoctorAction(type = DoctorTurnActionType.APPROVE_DRAFT)
            }
            Regex("\\b(who\\s+are\\s+you|what\\s+are\\s+you|your\\s+name|introduce\\s+yourself|what\\s+can\\s+you\\s+do|hello\\s+nijoush|hi\\s+nijoush|hey\\s+nijoush|namaste)\\b").containsMatchIn(lower) ||
                lower == "hi" || lower == "hello" || lower == "hey" -> {
                actions += StructuredDoctorAction(type = DoctorTurnActionType.GREET_OR_IDENTITY)
            }
            Regex("\\b(summarize|summary|patient\\s+condition|condition\\s+summary|overview|brief\\s+me|tell\\s+me\\s+about\\s+(?:the\\s+|this\\s+)?patient)\\b").containsMatchIn(lower) -> {
                actions += StructuredDoctorAction(type = DoctorTurnActionType.SUMMARIZE_PATIENT)
            }
            Regex("\\b(weather|cricket|football|joke|song|music|movie|capital\\s+of|prime\\s+minister|president|bitcoin|recipe)\\b").containsMatchIn(lower) -> {
                actions += StructuredDoctorAction(type = DoctorTurnActionType.OUT_OF_SCOPE)
            }
            lower.contains("alternative") || lower.contains("instead of") || lower.contains("safe option") -> {
                val target = text.replace(Regex("(?i).*\\b(?:for|instead of|to)\\b"), "").trim()
                actions += StructuredDoctorAction(type = DoctorTurnActionType.ASK_ALTERNATIVE, targetBrand = target.ifBlank { null })
            }
            lower.startsWith("stop ") || lower.contains("stop ") -> {
                val target = text.replace(Regex("(?i)^.*\\bstop\\b\\s*"), "").trim()
                actions += StructuredDoctorAction(
                    type = DoctorTurnActionType.SET_HOME_STATUS,
                    targetBrand = target,
                    homeStatus = "STOP",
                )
            }
            lower.startsWith("hold ") || lower.contains("hold ") -> {
                val target = text.replace(Regex("(?i)^.*\\bhold\\b\\s*"), "").trim()
                actions += StructuredDoctorAction(
                    type = DoctorTurnActionType.SET_HOME_STATUS,
                    targetBrand = target,
                    homeStatus = "HOLD",
                )
            }
            lower.startsWith("continue ") || lower.startsWith("keep ") -> {
                val target = text.replace(Regex("(?i)^(?:continue|keep)\\s+"), "").trim()
                actions += StructuredDoctorAction(
                    type = DoctorTurnActionType.SET_HOME_STATUS,
                    targetBrand = target,
                    homeStatus = "CONTINUE",
                )
            }
            lower.startsWith("remove ") || lower.startsWith("delete ") -> {
                val target = text.replace(Regex("(?i)^(?:remove|delete)\\s+"), "").trim()
                actions += StructuredDoctorAction(type = DoctorTurnActionType.REMOVE_DRUG, targetBrand = target)
            }
            lower.contains("replace ") && lower.contains(" with ") -> {
                val parts = text.split(Regex("(?i)\\bwith\\b"), limit = 2)
                val oldBrand = parts[0].replace(Regex("(?i)^.*\\breplace\\b\\s*"), "").trim()
                val newBrand = cleanBrandPhrase(parts.getOrElse(1) { "" })
                actions += StructuredDoctorAction(
                    type = DoctorTurnActionType.REPLACE_DRUG,
                    targetBrand = oldBrand,
                    newBrandQuery = newBrand,
                    frequencyCode = freqRaw,
                    timingInstruction = timingRaw,
                    durationDays = daysRaw,
                )
            }
            lower.endsWith("?") || lower.startsWith("what ") || lower.startsWith("why ") ||
                lower.startsWith("how ") || lower.startsWith("is ") || lower.startsWith("any ") ||
                lower.contains("allergy") || lower.contains("taking") || lower.contains("summary") -> {
                actions += StructuredDoctorAction(type = DoctorTurnActionType.ASK_QUESTION, questionTopic = text)
            }
            lower.startsWith("make ") || lower.startsWith("change dose") || lower.startsWith("set dose") -> {
                actions += StructuredDoctorAction(
                    type = DoctorTurnActionType.UPDATE_DOSE,
                    targetBrand = null,
                    frequencyCode = freqRaw,
                    timingInstruction = timingRaw,
                    durationDays = daysRaw,
                )
            }
            else -> {
                val brand = cleanBrandPhrase(text)
                if (brand.isNotEmpty()) {
                    actions += StructuredDoctorAction(
                        type = DoctorTurnActionType.ADD_DRUG,
                        brandQuery = brand,
                        frequencyCode = freqRaw,
                        timingInstruction = timingRaw,
                        durationDays = daysRaw,
                    )
                }
            }
        }

        StructuredDoctorTurn(transcript = text, actions = actions)
    }

    private fun cleanBrandPhrase(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("^(?:add|start|restart|continue|keep|give|prescribe|order|tab|tablet|cap|capsule)\\s+", RegexOption.IGNORE_CASE), "")
        s = freqPhraseRegex.replace(s, "")
        s = freqRegex.replace(s, "")
        s = timingRegex.replace(s, "")
        s = daysRegex.replace(s, "")
        s = s.replace(Regex("\\b(?:for|daily|twice|once|thrice)\\b", RegexOption.IGNORE_CASE), "")
        return s.replace(Regex("\\s+"), " ").trim(' ', ',', '.')
    }
}
