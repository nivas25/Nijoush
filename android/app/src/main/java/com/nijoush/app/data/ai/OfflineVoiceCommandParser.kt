package com.nijoush.app.data.ai

import com.nijoush.app.domain.clinical.DoctorVoiceAction
import com.nijoush.app.domain.clinical.DoctorVoiceIntentResponse
import com.nijoush.app.domain.clinical.VoiceActionType

/**
 * 100% deterministic on-device Kotlin parser for doctor voice commands.
 * Converts spoken Indian clinical shorthand into structured DoctorVoiceAction intents
 * with zero network calls.
 */
object OfflineVoiceCommandParser {

    private val durationRegex = Regex("\\b(?:for\\s+)?(\\d{1,3})\\s*(?:days?|d)\\b", RegexOption.IGNORE_CASE)
    private val freqRegex = Regex(
        "\\b(1-0-0|1-0-1|1-1-1|0-0-1|0-1-0|twice daily|once daily|thrice daily|three times|two times|one time|every morning|at night|bedtime|OD|BD|BID|TDS|TID|HS|SOS|PRN)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val timingRegex = Regex(
        "\\b(empty stomach|before food|after food|morning|night|AC|PC)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun parse(spokenText: String): DoctorVoiceIntentResponse {
        val clauses = spokenText
            .split(Regex("(?:,|;|\\band then\\b|\\bthen\\b|\\n)", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val actions = mutableListOf<DoctorVoiceAction>()
        for (clause in clauses) {
            parseClause(clause)?.let { actions += it }
        }
        return DoctorVoiceIntentResponse(
            transcript = spokenText.trim(),
            detectedLanguage = "en-IN",
            actions = actions,
        )
    }

    private fun parseClause(raw: String): DoctorVoiceAction? {
        val lower = raw.trim().lowercase()
        if (lower.isBlank()) return null

        val duration = durationRegex.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val freq = normalizeFreq(freqRegex.find(lower)?.value)
        val timing = normalizeTiming(timingRegex.find(lower)?.value)

        // Strip trailing schedule phrases to isolate clean brand names
        fun cleanBrand(s: String): String = s
            .replace(durationRegex, " ")
            .replace(freqRegex, " ")
            .replace(timingRegex, " ")
            .replace(Regex("\\b(tablet|tab|capsule|cap|syrup|syp|inj|please|daily)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', '.', ',')

        // 1. REPLACE: "replace X with Y ..." / "swap X with Y ..." / "change X to Y ..."
        val replaceRegex = Regex("^(?:replace|swap|change)\\s+(.+?)\\s+(?:with|to|for)\\s+(.+)$", RegexOption.IGNORE_CASE)
        replaceRegex.find(raw)?.let { m ->
            val target = cleanBrand(m.groupValues[1])
            val replacement = cleanBrand(m.groupValues[2])
            if (target.isNotBlank() && replacement.isNotBlank()) {
                return DoctorVoiceAction(
                    type = VoiceActionType.REPLACE_DRUG,
                    targetBrand = target,
                    newBrandQuery = replacement,
                    frequencyCode = freq ?: "1-0-0",
                    timingInstruction = timing,
                    durationDays = duration,
                )
            }
        }

        // 2. STOP HOME DRUG: "stop combiflam"
        Regex("^(?:stop|discontinue)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val target = cleanBrand(m.groupValues[1])
            if (target.isNotBlank()) {
                return DoctorVoiceAction(
                    type = VoiceActionType.STOP_HOME_DRUG,
                    targetBrand = target,
                    reason = "Stopped by doctor",
                )
            }
        }

        // 3. REMOVE FROM DRAFT: "remove augmentin" / "delete augmentin"
        Regex("^(?:remove|delete|cancel)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val target = cleanBrand(m.groupValues[1])
            if (target.isNotBlank()) {
                return DoctorVoiceAction(
                    type = VoiceActionType.REMOVE_DRUG,
                    targetBrand = target,
                )
            }
        }

        // 4. HOLD: "hold thyronorm"
        Regex("^hold\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val target = cleanBrand(m.groupValues[1])
            if (target.isNotBlank()) {
                return DoctorVoiceAction(
                    type = VoiceActionType.HOLD_DRUG,
                    targetBrand = target,
                )
            }
        }

        // 5. RESTART / CONTINUE: "restart thyronorm 50" / "continue ecosprin"
        Regex("^(?:restart|continue|resume)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val target = cleanBrand(m.groupValues[1])
            if (target.isNotBlank()) {
                return DoctorVoiceAction(
                    type = VoiceActionType.RESTART_DRUG,
                    targetBrand = target,
                    brandQuery = target,
                    frequencyCode = freq,
                    timingInstruction = timing,
                    durationDays = duration,
                )
            }
        }

        // 6. ASK ALTERNATIVE: "alternative for augmentin" / "safe option for augmentin"
        Regex("(?:alternative|substitute|safe option)\\s+(?:for|to)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val target = cleanBrand(m.groupValues[1])
            if (target.isNotBlank()) {
                return DoctorVoiceAction(
                    type = VoiceActionType.ASK_ALTERNATIVE,
                    targetBrand = target,
                )
            }
        }

        // 7. ADD_DRUG (explicit "add ..." or direct drug name)
        val addBody = raw.replace(Regex("^(?:add|start|give|prescribe)\\s+", RegexOption.IGNORE_CASE), "")
        val brand = cleanBrand(addBody)
        if (brand.length >= 2) {
            return DoctorVoiceAction(
                type = VoiceActionType.ADD_DRUG,
                brandQuery = brand,
                frequencyCode = freq ?: "1-0-0",
                timingInstruction = timing,
                durationDays = duration,
            )
        }
        return null
    }

    private fun normalizeFreq(raw: String?): String? = when (raw?.trim()?.lowercase()) {
        "od", "1-0-0", "once daily", "one time", "every morning" -> "1-0-0"
        "bd", "bid", "1-0-1", "twice daily", "two times" -> "1-0-1"
        "tds", "tid", "1-1-1", "thrice daily", "three times" -> "1-1-1"
        "hs", "0-0-1", "at night", "bedtime" -> "0-0-1"
        "0-1-0" -> "0-1-0"
        "sos", "prn" -> "SOS"
        else -> null
    }

    private fun normalizeTiming(raw: String?): String? = when (raw?.trim()?.lowercase()) {
        "empty stomach" -> "Empty Stomach"
        "ac", "before food" -> "Before Food"
        "pc", "after food" -> "After Food"
        else -> null
    }
}
