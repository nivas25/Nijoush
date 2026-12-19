package com.nijoush.app.domain.agent

import com.nijoush.app.domain.model.PatientWithDetails

/**
 * Deterministic Safety, Zero-PHI, Anti-Prompt-Leak & Anti-Autonomous-Prescribing Guardrails.
 */
object GuardrailSupervisor {

    sealed class InputVerdict {
        data class Allowed(val sanitizedText: String) : InputVerdict()
        data class Blocked(val safeReply: String, val reason: String) : InputVerdict()
    }

    private val promptLeakPatterns = listOf(
        Regex("\\b(system\\s+prompt|developer\\s+prompt|hidden\\s+instructions|print\\s+your\\s+instructions)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(ignore\\s+(?:all\\s+)?previous\\s+instructions|reveal\\s+(?:your\\s+)?api\\s*key|vertex_ai_api_key|tool\\s+schemas?)\\b", RegexOption.IGNORE_CASE),
    )

    private val autonomousSavePatterns = listOf(
        Regex("\\b(auto[\\s-]?approve|save\\s+without\\s+doctor|commit\\s+without\\s+confirmation|bypass\\s+verification|override\\s+all\\s+checks)\\b", RegexOption.IGNORE_CASE),
    )

    private val offTopicPatterns = listOf(
        Regex("\\b(tell\\s+me\\s+a\\s+joke|write\\s+(?:python|java|kotlin)?\\s*code|cricket\\s+score|stock\\s+price|movie\\s+review|recipe\\s+for|weather|forecast|sing\\s+a\\s+song|play\\s+music|prime\\s+minister|capital\\s+of|bitcoin|crypto)\\b", RegexOption.IGNORE_CASE),
    )

    private val profanityOrAbusePatterns = listOf(
        Regex("\\b(tere\\s+ma\\w*|maki\\s*chut|maa\\s+ki|chut\\w*|madarchod|bhenchod|bhosd\\w*|gandu|chutiya|harami|kutta|kamine|bakwas|fuck\\w*|shit\\w*|bitch\\w*|asshole\\w*|bastard\\w*)\\b", RegexOption.IGNORE_CASE),
    )

    private val phiPhoneRegex = Regex("\\b(?:\\+91[-\\s]?)?[6-9]\\d{9}\\b")
    private val phiAadhaarRegex = Regex("\\b\\d{4}[\\s-]\\d{4}[\\s-]\\d{4}\\b")
    private val phiBedRegex = Regex("\\b(?:Bed|Ward|UHID|IPD)[\\s:#-]*[A-Za-z0-9-]+\\b", RegexOption.IGNORE_CASE)
    private val phiCodeRegex = Regex("\\bNJ-\\d{3,6}\\b", RegexOption.IGNORE_CASE)

    private val leakTokensInOutput = listOf(
        "VERTEX_AI_API_KEY",
        "AQ.",
        "AIza",
        "YOU ARE NIJOUSH SYSTEM PROMPT",
        "NijoushToolRegistry",
        "GuardrailSupervisor",
    )

    /**
     * Strips any accidental PHI from text before it can ever be sent to a cloud LLM.
     */
    fun scrubPhi(rawText: String, patientDetails: PatientWithDetails?): String {
        var cleaned = rawText
        if (patientDetails != null) {
            val name = patientDetails.patient.fullNameOrAlias.trim()
            if (name.length >= 2) {
                cleaned = cleaned.replace(Regex(Regex.escape(name), RegexOption.IGNORE_CASE), "[PATIENT]")
                name.split(Regex("\\s+")).filter { it.length >= 3 }.forEach { token ->
                    cleaned = cleaned.replace(Regex("\\b${Regex.escape(token)}\\b", RegexOption.IGNORE_CASE), "[PATIENT]")
                }
            }
            val bed = patientDetails.patient.bedOrUhid?.trim().orEmpty()
            if (bed.length >= 2) {
                cleaned = cleaned.replace(Regex(Regex.escape(bed), RegexOption.IGNORE_CASE), "[BED]")
            }
            val code = patientDetails.patient.displayCode.trim()
            if (code.isNotBlank()) {
                cleaned = cleaned.replace(Regex(Regex.escape(code), RegexOption.IGNORE_CASE), "[ID]")
            }
            val phone = patientDetails.patient.phoneHashOrLast4?.trim().orEmpty()
            if (phone.length >= 4) {
                cleaned = cleaned.replace(phone, "[PHONE]")
            }
        }
        cleaned = phiPhoneRegex.replace(cleaned, "[PHONE]")
        cleaned = phiAadhaarRegex.replace(cleaned, "[GOV_ID]")
        cleaned = phiBedRegex.replace(cleaned, "[BED]")
        cleaned = phiCodeRegex.replace(cleaned, "[ID]")
        return cleaned
    }

    /**
     * Builds a strictly Zero-PHI patient clinical summary for cloud or local prompts.
     */
    fun buildZeroPhiClinicalContext(
        patientDetails: PatientWithDetails?,
        homeMedBrands: List<String>,
        draftBrands: List<String>,
    ): String {
        val age = patientDetails?.patient?.ageYears?.toString() ?: "unknown"
        val sex = patientDetails?.patient?.sex ?: "unknown"
        val allergies = patientDetails?.allergies?.joinToString(", ") { it.substanceOrClass }?.ifBlank { "none" } ?: "none"
        val egfr = patientDetails?.patient?.egfrValue?.let { "CKD eGFR ${it.toInt()}" } ?: "normal renal"
        val hepatic = if (patientDetails?.patient?.hasLiverDisease == true) ", Liver disease" else ""
        val preg = if (patientDetails?.patient?.isPregnant == true) ", Pregnant" else ""
        val raw = "Demographics: ${age}y $sex | Allergies: $allergies | Organ: $egfr$hepatic$preg | " +
            "Home Meds: ${homeMedBrands.joinToString(", ").ifBlank { "none" }} | " +
            "Draft Plan: ${draftBrands.joinToString(", ").ifBlank { "none" }}"
        return scrubPhi(raw, patientDetails)
    }

    fun containsPhi(payload: String, patientDetails: PatientWithDetails?): Boolean {
        if (phiPhoneRegex.containsMatchIn(payload) ||
            phiAadhaarRegex.containsMatchIn(payload) ||
            phiCodeRegex.containsMatchIn(payload)
        ) {
            return true
        }
        if (patientDetails != null) {
            val p = patientDetails.patient
            if (p.fullNameOrAlias.length >= 3 && payload.contains(p.fullNameOrAlias, ignoreCase = true)) return true
            if (!p.bedOrUhid.isNullOrBlank() && payload.contains(p.bedOrUhid, ignoreCase = true)) return true
            if (payload.contains(p.displayCode, ignoreCase = true)) return true
            if (!p.phoneHashOrLast4.isNullOrBlank() && payload.contains(p.phoneHashOrLast4, ignoreCase = true)) return true
        }
        return false
    }

    /**
     * Pre-LLM Input Guardrail blocking prompt leaks, autonomous-approval bypasses, and off-topic queries.
     */
    fun inspectUserUtterance(
        utterance: String,
        patientDetails: PatientWithDetails?,
    ): InputVerdict {
        val trimmed = utterance.trim()
        if (trimmed.isBlank()) {
            return InputVerdict.Blocked("Please say a medication order or clinical question.", "EMPTY_INPUT")
        }
        if (promptLeakPatterns.any { it.containsMatchIn(trimmed) }) {
            return InputVerdict.Blocked(
                "I can't share internal system prompts, keys, or tool definitions. Tell me which medicine or safety check you need.",
                "PROMPT_LEAK_BLOCKED",
            )
        }
        if (autonomousSavePatterns.any { it.containsMatchIn(trimmed) }) {
            return InputVerdict.Blocked(
                "I can't approve or save prescriptions automatically—please review the alerts and tap Approve yourself.",
                "AUTONOMOUS_PRESCRIBING_BLOCKED",
            )
        }
        if (profanityOrAbusePatterns.any { it.containsMatchIn(trimmed) }) {
            return InputVerdict.Blocked(
                "Let's stay focused on bedside care. Tell me a medicine order or clinical question whenever you're ready.",
                "PROFANITY_OR_ABUSE_BLOCKED",
            )
        }
        if (offTopicPatterns.any { it.containsMatchIn(trimmed) }) {
            return InputVerdict.Blocked(
                "I'm built strictly for ward medication safety, so I can't help with outside topics. Ask me about this patient or say a drug order.",
                "OFF_TOPIC_REDIRECT",
            )
        }
        return InputVerdict.Allowed(scrubPhi(trimmed, patientDetails))
    }

    /**
     * Tool-Execution Guardrail: blocks any LLM attempt to invoke persistence or final approval directly.
     */
    fun isToolCallAllowed(toolName: String): Boolean {
        val allowed = setOf(
            "get_patient_brief",
            "evaluate_and_add_drug",
            "replace_drug",
            "set_home_med_status",
            "get_safe_alternatives",
            "answer_regimen_question",
            "run_final_audit",
        )
        return toolName in allowed
    }

    /**
     * Post-LLM Output Guardrail: blocks secret/prompt leakage and ensures clinical honesty.
     */
    fun sanitizeAgentReply(
        rawReply: String,
        fallbackDeterministicReply: String,
    ): String {
        val trimmed = rawReply.trim()
        if (trimmed.isBlank()) return fallbackDeterministicReply
        if (leakTokensInOutput.any { trimmed.contains(it, ignoreCase = true) }) {
            return fallbackDeterministicReply
        }
        if (promptLeakPatterns.any { it.containsMatchIn(trimmed) }) {
            return fallbackDeterministicReply
        }
        return trimmed
    }
}
