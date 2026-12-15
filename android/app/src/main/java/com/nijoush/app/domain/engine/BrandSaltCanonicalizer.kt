package com.nijoush.app.domain.engine

import kotlin.math.abs

/**
 * Deterministic brand & salt canonicalization matching `poc/nijoush_diff_engine.py` & `SPEC.md §3.1`.
 */
object BrandSaltCanonicalizer {

    private val saltAliases: Map<String, String> = mapOf(
        "acetaminophen" to "paracetamol",
        "paracetamol ip" to "paracetamol",
        "clavulanate" to "clavulanic acid",
        "potassium clavulanate" to "clavulanic acid",
        "clavulanate potassium" to "clavulanic acid",
        "clavulanic acid" to "clavulanic acid",
        "acetylsalicylic acid" to "aspirin",
        "acetyl salicylic acid" to "aspirin",
        "aspirin ip" to "aspirin",
        "thyroxine" to "levothyroxine",
        "thyroxine sodium" to "levothyroxine",
        "levothyroxine sodium" to "levothyroxine",
        "domperidone sr" to "domperidone",
        "domperidone sustained release" to "domperidone",
        "amoxycillin" to "amoxicillin",
        "amoxycillin trihydrate" to "amoxicillin",
        "amoxicillin trihydrate" to "amoxicillin",
        "metformin hydrochloride" to "metformin",
        "metformin hcl" to "metformin",
        "metformin sr" to "metformin",
        "metformin pr" to "metformin",
        "metformin er" to "metformin",
        "pantoprazole sodium" to "pantoprazole",
        "pantoprazole gastro resistant" to "pantoprazole",
        "amlodipine besilate" to "amlodipine",
        "amlodipine besylate" to "amlodipine",
        "telmisartan ip" to "telmisartan",
        "olmesartan medoxomil" to "olmesartan",
        "losartan potassium" to "losartan",
        "metoprolol succinate" to "metoprolol",
        "metoprolol tartrate" to "metoprolol",
        "hydrochlorothiazide" to "hydrochlorothiazide",
        "hctz" to "hydrochlorothiazide",
        "chlorpheniramine" to "chlorpheniramine maleate",
        "phenylephrine hcl" to "phenylephrine",
        "phenylephrine hydrochloride" to "phenylephrine",
        "levocetirizine hydrochloride" to "levocetirizine",
        "cetirizine hydrochloride" to "cetirizine",
        "dextromethorphan hydrobromide" to "dextromethorphan",
        "ambroxol hydrochloride" to "ambroxol",
        "guaiphenesin" to "guaifenesin",
        "terbutaline sulphate" to "terbutaline",
        "bromhexine hydrochloride" to "bromhexine",
        "pioglitazone hydrochloride" to "pioglitazone",
        "clopidogrel bisulfate" to "clopidogrel",
        "atorvastatin calcium" to "atorvastatin",
        "rosuvastatin calcium" to "rosuvastatin",
        "codeine phosphate" to "codeine",
        "phenobarbitone sodium" to "phenobarbitone",
        "phenobarbital" to "phenobarbitone",
        "diclofenac sodium" to "diclofenac",
        "diclofenac potassium" to "diclofenac",
        "aceclofenac sr" to "aceclofenac",
        "rabeprazole sodium" to "rabeprazole",
        "omeprazole magnesium" to "omeprazole",
        "esomeprazole magnesium" to "esomeprazole",
        "tramadol hydrochloride" to "tramadol",
        "warfarin sodium" to "warfarin",
        "furosemide" to "furosemide",
        "frusemide" to "furosemide",
        "salbutamol sulphate" to "salbutamol",
        "albuterol" to "salbutamol"
    )

    private val trailingFormModifiers = Regex(
        """\b(ip|bp|usp|sr|er|pr|xr|cr|mr|dt|md|dr|hcl|hydrochloride|hydrobromide|sodium|potassium|trihydrate|besylate|besilate|calcium|maleate|succinate|tartrate|medoxomil|sulphate|sulfate|phosphate|bisulfate)\b"""
    )

    fun tokenizeBrand(raw: String): List<String> {
        return Regex("[a-z0-9]+")
            .findAll(raw.lowercase())
            .map { it.value }
            .filter { it.isNotBlank() }
            .toList()
    }

    /**
     * Lowercase, alphanumeric + single spaces, hyphens collapsed into spaces.
     */
    fun normalizeBrand(raw: String): String {
        return tokenizeBrand(raw).joinToString(" ")
    }

    /**
     * Compact alphanumeric-only brand key (`"Telma-AM"` -> `"telmaam"`).
     */
    fun compactBrand(raw: String): String {
        return tokenizeBrand(raw).joinToString("")
    }

    /**
     * Sanitizes raw user/OCR brand queries for SQLite FTS5 MATCH so hyphens (e.g. "Telma-AM")
     * are never interpreted as FTS5 NOT operators.
     */
    fun sanitizeFtsQuery(raw: String): String {
        val tokens = tokenizeBrand(raw)
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" ") { "\"$it\"*" }
    }

    /**
     * Canonicalizes INN/Indian/British/US salt aliases cleanly.
     */
    fun canonicalizeSalt(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9\\s]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        saltAliases[cleaned]?.let { return it }

        val stripped = cleaned
            .replace(trailingFormModifiers, " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        return saltAliases[stripped] ?: stripped.ifEmpty { cleaned }
    }

    /**
     * Converts mass strengths to milligrams so 50 mcg (0.05 mg) never collides with 50 mg.
     * Non-mass units (IU, %, ml) return null.
     */
    fun normalizeStrengthToMg(value: Double?, unit: String): Double? {
        if (value == null) return null
        return when (unit.trim().lowercase()) {
            "mg" -> value
            "mcg", "ug", "µg" -> value / 1000.0
            "g", "gm", "gms" -> value * 1000.0
            else -> null
        }
    }

    /**
     * Sorted lowercase '+'-joined canonical salts key matching `banned_fdcs.canonical_salts_key`.
     */
    fun buildCanonicalSaltsKey(salts: List<SaltComponent>): String {
        return salts.map { canonicalizeSalt(it.canonicalSalt.ifBlank { it.saltName }) }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .joinToString("+")
    }

    /**
     * Compares two SaltComponents on canonical salt and mass/display strength within 1e-4 mg tolerance.
     */
    fun saltsEquivalent(a: SaltComponent, b: SaltComponent): Boolean {
        val ca = canonicalizeSalt(a.canonicalSalt.ifBlank { a.saltName })
        val cb = canonicalizeSalt(b.canonicalSalt.ifBlank { b.saltName })
        if (ca != cb) return false

        val mgA = a.strengthMg ?: normalizeStrengthToMgFromDisplay(a.displayStrength, a.unit)
        val mgB = b.strengthMg ?: normalizeStrengthToMgFromDisplay(b.displayStrength, b.unit)
        if (mgA != null && mgB != null) {
            return abs(mgA - mgB) <= 1e-4
        }
        return a.unit.equals(b.unit, ignoreCase = true) &&
            a.displayStrength.trim().equals(b.displayStrength.trim(), ignoreCase = true)
    }

    private fun normalizeStrengthToMgFromDisplay(displayStrength: String, unit: String): Double? {
        val match = Regex("([0-9]+(?:\\.[0-9]+)?)").find(displayStrength) ?: return null
        val numeric = match.groupValues[1].toDoubleOrNull() ?: return null
        return normalizeStrengthToMg(numeric, unit)
    }
}
