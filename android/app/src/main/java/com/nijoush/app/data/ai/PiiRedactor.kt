package com.nijoush.app.data.ai

/**
 * Local Zero-PHI PII Redactor (DPDP Act 2023 / SPEC.md §3.5).
 * Strips patient names, Indian mobile numbers (including grouped +91 987 654 3210),
 * 12-digit Aadhaar-like numbers (including multi-spaced 1234  5678  9012),
 * and hospital UHID/MRN tags locally before any optional GCP Cloud Boost call,
 * without corrupting drug strengths (e.g., 650, 40/5).
 */
object PiiRedactor {

    data class RedactionResult(
        val sanitizedText: String,
        val hadPii: Boolean,
        val redactedCategories: List<String>
    )

    private val indianMobileRegex = Regex(
        """(?<!\d)(?:\+91[\s.-]*|91[\s-]+|0)?[6-9](?:[\s.-]*\d){9}(?!\d)"""
    )
    private val aadhaarRegex = Regex(
        """(?<!\d)\d{4}(?:[\s.-]+\d{4}){2}(?!\d)|(?<!\d)\d{12}(?!\d)"""
    )
    private val uhidMrnRegex = Regex(
        """(?i)\b(?:UHID|MRN|OPD|IPD|ABHA|PAT(?:IENT)?\s*ID)\s*[:#-]*\s*[A-Z0-9/-]{4,20}\b"""
    )
    private val patientNameLineRegex = Regex(
        """(?im)^\s*(?:Patient\s*Name|Name|Pt\.?\s*Name|S/o|W/o|D/o)\s*[:\-]\s*[^\n]+"""
    )

    fun containsSensitivePii(text: String): Boolean {
        return indianMobileRegex.containsMatchIn(text) ||
            aadhaarRegex.containsMatchIn(text) ||
            uhidMrnRegex.containsMatchIn(text) ||
            patientNameLineRegex.containsMatchIn(text)
    }

    fun redact(text: String): RedactionResult {
        var current = text
        val categories = mutableListOf<String>()

        if (indianMobileRegex.containsMatchIn(current)) {
            categories.add("PHONE")
            current = indianMobileRegex.replace(current, "[REDACTED_PHONE]")
        }
        if (aadhaarRegex.containsMatchIn(current)) {
            categories.add("AADHAAR")
            current = aadhaarRegex.replace(current, "[REDACTED_AADHAAR]")
        }
        if (uhidMrnRegex.containsMatchIn(current)) {
            categories.add("UHID_MRN")
            current = uhidMrnRegex.replace(current, "[REDACTED_ID]")
        }
        if (patientNameLineRegex.containsMatchIn(current)) {
            categories.add("PATIENT_NAME")
            current = patientNameLineRegex.replace(current, "[REDACTED_PATIENT]")
        }

        return RedactionResult(
            sanitizedText = current.trim(),
            hadPii = categories.isNotEmpty(),
            redactedCategories = categories
        )
    }
}
