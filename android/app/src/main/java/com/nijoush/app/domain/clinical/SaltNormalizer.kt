package com.nijoush.app.domain.clinical

import com.nijoush.app.domain.model.SaltSnapshot
import java.util.Locale
import kotlin.math.abs

object SaltNormalizer {

    private val saltAliases = mapOf(
        "amoxycillin" to "amoxicillin",
        "amoxicillin trihydrate" to "amoxicillin",
        "amoxycillin trihydrate" to "amoxicillin",
        "clavulanate" to "clavulanic acid",
        "clavulanate potassium" to "clavulanic acid",
        "potassium clavulanate" to "clavulanic acid",
        "thyroxine" to "levothyroxine",
        "thyroxine sodium" to "levothyroxine",
        "levothyroxine sodium" to "levothyroxine",
        "acetaminophen" to "paracetamol",
        "paracetamol ip" to "paracetamol",
        "acetylsalicylic acid" to "aspirin",
        "acetyl salicylic acid" to "aspirin",
        "amlodipine besilate" to "amlodipine",
        "amlodipine besylate" to "amlodipine",
        "telmisartan ip" to "telmisartan",
        "losartan potassium" to "losartan",
        "metformin hydrochloride" to "metformin",
        "metformin hcl" to "metformin",
        "pantoprazole sodium" to "pantoprazole",
        "pantoprazole sodium sesquihydrate" to "pantoprazole",
        "rabeprazole sodium" to "rabeprazole",
        "domperidone sr" to "domperidone",
        "atorvastatin calcium" to "atorvastatin",
        "rosuvastatin calcium" to "rosuvastatin",
        "diclofenac sodium" to "diclofenac",
        "diclofenac potassium" to "diclofenac",
        "sodium valproate" to "valproate",
        "valproic acid" to "valproate",
        "warfarin sodium" to "warfarin",
        "azithromycin dihydrate" to "azithromycin",
    )

    val allergyClassMap: Map<String, Set<String>> = mapOf(
        "penicillin" to setOf(
            "amoxicillin", "ampicillin", "cloxacillin", "piperacillin",
            "penicillin", "benzathine penicillin", "amoxicillin+clavulanic acid",
        ),
        "sulfa" to setOf(
            "sulfamethoxazole", "sulfasalazine", "sulfadiazine", "cotrimoxazole", "trimethoprim",
        ),
        "nsaids" to setOf(
            "ibuprofen", "diclofenac", "aceclofenac", "naproxen", "aspirin",
            "ketorolac", "indomethacin", "piroxicam", "mefenamic acid", "nimesulide", "etoricoxib",
        ),
        "nsaid" to setOf(
            "ibuprofen", "diclofenac", "aceclofenac", "naproxen", "aspirin",
            "ketorolac", "indomethacin", "piroxicam", "mefenamic acid", "nimesulide", "etoricoxib",
        ),
        "cephalosporins" to setOf(
            "cefixime", "ceftriaxone", "cefuroxime", "cephalexin",
            "cefpodoxime", "cefotaxime", "cefoperazone",
        ),
        "cephalosporin" to setOf(
            "cefixime", "ceftriaxone", "cefuroxime", "cephalexin",
            "cefpodoxime", "cefotaxime", "cefoperazone",
        ),
    )

    private val saltToAtcClass = mapOf(
        "ibuprofen" to "NSAID",
        "diclofenac" to "NSAID",
        "aceclofenac" to "NSAID",
        "naproxen" to "NSAID",
        "nimesulide" to "NSAID",
        "etoricoxib" to "NSAID",
        "ketorolac" to "NSAID",
        "mefenamic acid" to "NSAID",
        "aspirin" to "ANTIPLATELET",
        "clopidogrel" to "ANTIPLATELET",
        "prasugrel" to "ANTIPLATELET",
        "ticagrelor" to "ANTIPLATELET",
        "warfarin" to "ANTICOAGULANT",
        "acenocoumarol" to "ANTICOAGULANT",
        "apixaban" to "ANTICOAGULANT",
        "rivaroxaban" to "ANTICOAGULANT",
        "dabigatran" to "ANTICOAGULANT",
        "amoxicillin" to "PENICILLIN",
        "ampicillin" to "PENICILLIN",
        "cloxacillin" to "PENICILLIN",
        "piperacillin" to "PENICILLIN",
        "cefixime" to "CEPHALOSPORIN",
        "ceftriaxone" to "CEPHALOSPORIN",
        "cefuroxime" to "CEPHALOSPORIN",
        "cephalexin" to "CEPHALOSPORIN",
        "sulfamethoxazole" to "SULFONAMIDE",
        "sulfasalazine" to "SULFONAMIDE",
        "azithromycin" to "MACROLIDE",
        "clarithromycin" to "MACROLIDE",
        "erythromycin" to "MACROLIDE",
        "ciprofloxacin" to "FLUOROQUINOLONE",
        "levofloxacin" to "FLUOROQUINOLONE",
        "metformin" to "BIGUANIDE",
        "glimepiride" to "SULFONYLUREA",
        "gliclazide" to "SULFONYLUREA",
        "glipizide" to "SULFONYLUREA",
        "glibenclamide" to "SULFONYLUREA",
        "telmisartan" to "ARB",
        "losartan" to "ARB",
        "olmesartan" to "ARB",
        "ramipril" to "ACEI",
        "enalapril" to "ACEI",
        "amlodipine" to "CCB",
        "diltiazem" to "NON_DHP_CCB",
        "verapamil" to "NON_DHP_CCB",
        "metoprolol" to "BETA_BLOCKER",
        "atenolol" to "BETA_BLOCKER",
        "spironolactone" to "K_SPARING_DIURETIC",
        "pantoprazole" to "PPI",
        "omeprazole" to "PPI",
        "rabeprazole" to "PPI",
        "esomeprazole" to "PPI",
        "atorvastatin" to "STATIN",
        "rosuvastatin" to "STATIN",
        "simvastatin" to "STATIN",
        "levothyroxine" to "THYROID_HORMONE",
        "alprazolam" to "SEDATIVE",
        "diazepam" to "SEDATIVE",
        "lorazepam" to "SEDATIVE",
        "clonazepam" to "SEDATIVE",
        "zolpidem" to "SEDATIVE",
        "chlorpheniramine" to "ANTICHOLINERGIC",
        "diphenhydramine" to "ANTICHOLINERGIC",
        "amitriptyline" to "ANTICHOLINERGIC",
        "hydroxyzine" to "ANTICHOLINERGIC",
        "valproate" to "TERATOGEN_HIGH",
        "isotretinoin" to "TERATOGEN_HIGH",
        "methotrexate" to "TERATOGEN_HIGH",
    )

    val pregnancyContraindicatedSalts: Set<String> = setOf(
        "telmisartan", "losartan", "olmesartan", "ramipril", "enalapril",
        "atorvastatin", "rosuvastatin", "simvastatin",
        "warfarin", "acenocoumarol", "valproate", "isotretinoin", "methotrexate",
        "ibuprofen", "diclofenac", "aceclofenac", "naproxen",
    )

    val hepaticCautionSalts: Set<String> = setOf(
        "paracetamol", "atorvastatin", "rosuvastatin", "simvastatin",
        "methotrexate", "valproate", "nimesulide",
    )

    fun canonicalizeSaltName(raw: String): String {
        val cleaned = raw.trim().lowercase().replace(Regex("\\s+"), " ")
        return saltAliases[cleaned] ?: cleaned
    }

    /** Formats numeric mg equivalents strictly with leading zeros (e.g., 0.05 mg, never .05 mg). */
    fun formatMgAmount(mgValue: Double): String {
        val formatted = when {
            mgValue >= 1000.0 && abs(mgValue % 1.0) < 1e-4 -> String.format(Locale.US, "%.0f", mgValue)
            abs(mgValue % 1.0) < 1e-4 -> String.format(Locale.US, "%.0f", mgValue)
            abs((mgValue * 10) % 1.0) < 1e-4 -> String.format(Locale.US, "%.1f", mgValue)
            abs((mgValue * 100) % 1.0) < 1e-4 -> String.format(Locale.US, "%.2f", mgValue)
            else -> String.format(Locale.US, "%.3f", mgValue).trimEnd('0').trimEnd('.')
        }
        val normalized = if (formatted.startsWith(".")) "0$formatted" else formatted
        return "$normalized mg"
    }

    fun normalizeSalt(salt: SaltSnapshot): SaltSnapshot {
        val canon = canonicalizeSaltName(salt.canonicalSalt.ifBlank { salt.saltName })
        val unitLower = salt.unit?.trim()?.lowercase()
        val mgEq = salt.mgEquivalent ?: when (unitLower) {
            "mg" -> salt.strengthValue
            "mcg", "ug" -> salt.strengthValue?.div(1000.0)
            "g", "gm", "gms" -> salt.strengthValue?.times(1000.0)
            else -> null
        }
        val atc = if (salt.atcClass.isBlank() || salt.atcClass == "UNKNOWN") {
            saltToAtcClass[canon] ?: "UNKNOWN"
        } else {
            salt.atcClass.uppercase()
        }
        val cleanedDisplay = if (mgEq != null && (unitLower == "mcg" || unitLower == "ug")) {
            val orig = salt.strengthValue?.let { v ->
                if (abs(v % 1.0) < 1e-4) String.format(Locale.US, "%.0f", v) else v.toString()
            } ?: ""
            if (orig.isNotBlank()) "$orig mcg (${formatMgAmount(mgEq)})" else salt.displayStrength
        } else {
            salt.displayStrength
        }
        return salt.copy(
            canonicalSalt = canon,
            atcClass = atc,
            mgEquivalent = mgEq,
            displayStrength = cleanedDisplay,
        )
    }

    fun effectiveClasses(salts: List<SaltSnapshot>): Set<String> = buildSet {
        salts.forEach { s ->
            val norm = normalizeSalt(s)
            if (norm.atcClass != "UNKNOWN") add(norm.atcClass)
            saltToAtcClass[norm.canonicalSalt]?.let { add(it) }
        }
    }

    fun sameSaltSet(a: List<SaltSnapshot>, b: List<SaltSnapshot>): Boolean {
        val setA = a.map { canonicalizeSaltName(it.canonicalSalt) }.toSet()
        val setB = b.map { canonicalizeSaltName(it.canonicalSalt) }.toSet()
        return setA.isNotEmpty() && setA == setB
    }

    fun strengthMatches(a: SaltSnapshot, b: SaltSnapshot): Boolean {
        val na = normalizeSalt(a)
        val nb = normalizeSalt(b)
        val ma = na.mgEquivalent
        val mb = nb.mgEquivalent
        if (ma == null || mb == null) return true
        return abs(ma - mb) <= 0.001
    }

    fun recommendedTimingForSalts(salts: List<SaltSnapshot>): String? {
        val norm = salts.map { normalizeSalt(it) }
        val names = norm.map { it.canonicalSalt }.toSet()
        val classes = effectiveClasses(norm)
        return when {
            "levothyroxine" in names -> "Empty Stomach"
            "PPI" in classes || "domperidone" in names -> "Before Food"
            "NSAID" in classes || "metformin" in names -> "After Food"
            else -> null
        }
    }
}
