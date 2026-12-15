package com.nijoush.app

import com.nijoush.app.data.ai.PiiRedactor
import com.nijoush.app.domain.engine.BannedFdcRecord
import com.nijoush.app.domain.engine.BrandSaltCanonicalizer
import com.nijoush.app.domain.engine.Bucket
import com.nijoush.app.domain.engine.CapturedMedItem
import com.nijoush.app.domain.engine.DrugCatalogEntry
import com.nijoush.app.domain.engine.DrugCatalogLookup
import com.nijoush.app.domain.engine.DrugLookupResult
import com.nijoush.app.domain.engine.FindingType
import com.nijoush.app.domain.engine.MolecularDiffEngine
import com.nijoush.app.domain.engine.PatientContext
import com.nijoush.app.domain.engine.ProvenanceFactVerifier
import com.nijoush.app.domain.engine.ReconciliationRequest
import com.nijoush.app.domain.engine.ResolutionMethod
import com.nijoush.app.domain.engine.RuleMatchType
import com.nijoush.app.domain.engine.SaltComponent
import com.nijoush.app.domain.engine.Severity
import com.nijoush.app.domain.engine.Sex
import com.nijoush.app.domain.engine.SourceType
import com.nijoush.app.domain.engine.Tier1SafetyRule
import com.nijoush.app.domain.engine.Tier1SafetyRuleSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MolecularDiffEngineTest {

    private lateinit var engine: MolecularDiffEngine
    private lateinit var verifier: ProvenanceFactVerifier
    private lateinit var catalogLookup: InMemoryDrugCatalogLookup
    private lateinit var safetyRules: Tier1SafetyRuleSet

    @Before
    fun setUp() {
        catalogLookup = InMemoryDrugCatalogLookup()
        safetyRules = Tier1SafetyRuleSet(
            version = "1.0.0",
            rules = listOf(
                Tier1SafetyRule(
                    ruleId = "TIER1_PENICILLIN_ALLERGY",
                    category = "ALLERGY_CONFLICT",
                    severity = Severity.CRITICAL,
                    matchType = RuleMatchType.ALLERGY_KEYWORD,
                    triggerA = listOf("PENICILLIN", "amoxicillin", "ampicillin"),
                    allergyKeyword = "penicillin",
                    clinicalRationale = "Beta-lactam penicillin cross-reactivity risk.",
                    recommendedAction = "Discontinue penicillin derivative immediately.",
                    provenanceSource = "CDSCO / WHO Essential Medicines",
                    provenanceUrl = "https://cdsco.gov.in/"
                ),
                Tier1SafetyRule(
                    ruleId = "TIER1_NSAID_ANTIPLATELET_GI_BLEED",
                    category = "SAFETY_INTERACTION",
                    severity = Severity.CRITICAL,
                    matchType = RuleMatchType.CLASS_PAIR,
                    triggerA = listOf("NSAID"),
                    triggerB = listOf("ANTIPLATELET"),
                    clinicalRationale = "NSAID + antiplatelet increases upper GI bleed risk and antagonizes aspirin.",
                    recommendedAction = "Stop OTC NSAID and evaluate gastroprotection.",
                    provenanceSource = "WHO Pharmacology",
                    provenanceUrl = "https://www.who.int/"
                ),
                Tier1SafetyRule(
                    ruleId = "TIER1_CKD_NSAID",
                    category = "SAFETY_INTERACTION",
                    severity = Severity.CRITICAL,
                    matchType = RuleMatchType.CONDITION_CLASS_PAIR,
                    triggerA = listOf("NSAID"),
                    patientCondition = "ckd",
                    egfrThreshold = 60.0,
                    clinicalRationale = "NSAIDs precipitate acute-on-chronic kidney injury when eGFR < 60.",
                    recommendedAction = "Avoid NSAIDs in CKD; consult nephrology/physician.",
                    provenanceSource = "KDIGO CKD Guidelines",
                    provenanceUrl = "https://kdigo.org/"
                ),
                Tier1SafetyRule(
                    ruleId = "TIER1_PARACETAMOL_MAX_4G",
                    category = "SAFETY_INTERACTION",
                    severity = Severity.CRITICAL,
                    matchType = RuleMatchType.MAX_DAILY_DOSE,
                    triggerA = listOf("paracetamol"),
                    maxDailyMg = 4000.0,
                    clinicalRationale = "Cumulative Paracetamol > 4000 mg/day causes acute hepatotoxicity.",
                    recommendedAction = "Reduce total paracetamol exposure below 4000 mg/day.",
                    provenanceSource = "CDSCO / FDA",
                    provenanceUrl = "https://cdsco.gov.in/"
                ),
                Tier1SafetyRule(
                    ruleId = "TIER1_DUAL_SULFONYLUREA",
                    category = "SAME_CLASS_DUPLICATION",
                    severity = Severity.CRITICAL,
                    matchType = RuleMatchType.SAME_CLASS_DUPLICATION,
                    triggerA = listOf("SULFONYLUREA"),
                    clinicalRationale = "Concurrent dual sulfonylureas cause severe hypoglycemia.",
                    recommendedAction = "Retain only one sulfonylurea agent.",
                    provenanceSource = "RSSDI / ADA",
                    provenanceUrl = "https://www.rssdi.in/"
                ),
                Tier1SafetyRule(
                    ruleId = "TIER1_CKD_STAGE4_METFORMIN",
                    category = "SAFETY_INTERACTION",
                    severity = Severity.CRITICAL,
                    matchType = RuleMatchType.CONDITION_CLASS_PAIR,
                    triggerA = listOf("metformin"),
                    patientCondition = "ckd_stage_4",
                    egfrThreshold = 30.0,
                    clinicalRationale = "Metformin contraindicated in severe renal impairment (eGFR < 30).",
                    recommendedAction = "Hold Metformin and adjust diabetes regimen.",
                    provenanceSource = "US FDA",
                    provenanceUrl = "https://www.fda.gov/"
                )
            )
        )
        engine = MolecularDiffEngine(catalogLookup, safetyRules)
        verifier = ProvenanceFactVerifier(catalogLookup, safetyRules)
    }

    @Test
    fun rameshUncleBenchmark_producesAllRequiredVerifiedFindings() {
        val request = ReconciliationRequest(
            patientContext = PatientContext(
                patientAlias = "Bed-14 / Male 68y",
                ageYears = 68,
                sex = Sex.M,
                allergies = listOf("penicillin"),
                conditions = listOf("hypertension", "type_2_diabetes", "hypothyroidism", "ckd_stage_3"),
                egfrMlMin = 48.0
            ),
            capturedItems = listOf(
                CapturedMedItem("h1", Bucket.HOME, "Telma-AM OD", "Telma-AM", "40/5 mg", 1.0, 0.98, true),
                CapturedMedItem("h2", Bucket.HOME, "Glycomet-GP2 OD", "Glycomet-GP2", "2/500 mg", 1.0, 0.97, true),
                CapturedMedItem("h3", Bucket.HOME, "Thyronorm 50 OD", "Thyronorm 50", "50 mcg", 1.0, 0.96, true),
                CapturedMedItem("h4", Bucket.HOME, "Ecosprin 75 OD", "Ecosprin 75", "75 mg", 1.0, 0.99, true),
                CapturedMedItem("h5", Bucket.HOME, "Pan-D OD", "Pan-D", "40/30 mg", 1.0, 0.96, true),
                CapturedMedItem("v6", Bucket.VOICE, "Combiflam BD", "Combiflam", "400/325 mg", 2.0, 0.95, true),
                CapturedMedItem("d7", Bucket.DISCHARGE, "Augmentin 625 BD", "Augmentin 625", "500/125 mg", 2.0, 0.95, true),
                CapturedMedItem("d8", Bucket.DISCHARGE, "Tazloc-40 OD", "Tazloc-40", "40 mg", 1.0, 0.95, true),
                CapturedMedItem("d9", Bucket.DISCHARGE, "Amlong-5 OD", "Amlong-5", "5 mg", 1.0, 0.96, true),
                CapturedMedItem("d10", Bucket.DISCHARGE, "Glycomet-GP2 OD", "Glycomet-GP2", "2/500 mg", 1.0, 0.98, true),
                CapturedMedItem("d11", Bucket.DISCHARGE, "Ecosprin 75 OD", "Ecosprin 75", "75 mg", 1.0, 0.99, true),
                CapturedMedItem("d12", Bucket.DISCHARGE, "Pantocid-D OD", "Pantocid-D", "40/30 mg", 1.0, 0.96, true)
            )
        )

        val result = engine.reconcile(request)
        assertTrue(result.nabhReady)

        // ALLERGY_CONFLICT: Augmentin 625 vs penicillin
        assertTrue(result.diffFindings.any {
            it.findingType == FindingType.ALLERGY_CONFLICT && it.severity == Severity.CRITICAL
        })

        // SAFETY_INTERACTION: Combiflam + Ecosprin 75 and CKD + NSAID
        assertTrue(result.diffFindings.count { it.findingType == FindingType.SAFETY_INTERACTION } >= 2)

        // OMITTED: Thyronorm 50 only (VOICE Combiflam MUST NOT emit OMITTED)
        val omitted = result.diffFindings.filter { it.findingType == FindingType.OMITTED }
        assertEquals(1, omitted.size)
        assertTrue(omitted.first().involvedSalts.contains("levothyroxine"))

        // BRAND_SWITCH_EQUIVALENCE: Telma-AM -> Tazloc-40 + Amlong-5 AND Pan-D -> Pantocid-D
        val brandSwitches = result.diffFindings.filter { it.findingType == FindingType.BRAND_SWITCH_EQUIVALENCE }
        assertEquals(2, brandSwitches.size)

        // Mutual exclusion: bridged brands must NOT double-emit MATCHED or false DUPLICATE_THERAPY
        assertFalse(result.diffFindings.any { it.findingType == FindingType.DUPLICATE_THERAPY })

        // MATCHED: Glycomet-GP2 and Ecosprin 75
        val matched = result.diffFindings.filter { it.findingType == FindingType.MATCHED }
        assertEquals(2, matched.size)

        // NEWLY_ADDED: Augmentin 625
        val newlyAdded = result.diffFindings.filter { it.findingType == FindingType.NEWLY_ADDED }
        assertEquals(1, newlyAdded.size)
        assertTrue(newlyAdded.first().involvedItemIds.contains("d7"))

        // Exact SummaryCounts parity with poc/sample_verified_output.json
        assertEquals(5, result.summaryCounts.critical)
        assertEquals(1, result.summaryCounts.moderate)
        assertEquals(3, result.summaryCounts.info)
        assertEquals(2, result.summaryCounts.matched)
        assertEquals(1, result.summaryCounts.omitted)
        assertEquals(1, result.summaryCounts.newlyAdded)
        assertEquals(2, result.summaryCounts.brandSwitchOverlaps)
    }

    @Test
    fun tripleFdc_telmaAmh_decomposesAndMatchesThreeSalts() {
        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-02", 62, Sex.F),
            capturedItems = listOf(
                CapturedMedItem("h1", Bucket.HOME, "Telma-AMH OD", "Telma-AMH", "40/5/12.5 mg", 1.0, 0.96, true),
                CapturedMedItem("d1", Bucket.DISCHARGE, "Telmikind-AMH OD", "Telmikind-AMH", "40/5/12.5 mg", 1.0, 0.96, true)
            )
        )

        val result = engine.reconcile(request)
        val switch = result.diffFindings.firstOrNull { it.findingType == FindingType.BRAND_SWITCH_EQUIVALENCE }
        assertTrue(switch != null)
        assertEquals(setOf("telmisartan", "amlodipine", "hydrochlorothiazide"), switch!!.involvedSalts.toSet())
    }

    @Test
    fun bannedFdc_emitsCdscoBannedAlert() {
        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-03", 44, Sex.M),
            capturedItems = listOf(
                CapturedMedItem("d1", Bucket.DISCHARGE, "Banned-APR BD", "Banned-APR", null, 2.0, 0.95, true)
            )
        )

        val result = engine.reconcile(request)
        val banned = result.diffFindings.firstOrNull { it.findingType == FindingType.BANNED_FDC_ALERT }
        assertTrue(banned != null)
        assertEquals(Severity.CRITICAL, banned!!.severity)
        assertEquals(SourceType.CDSCO_BANNED_LIST, banned.provenance.sourceType)
    }

    @Test
    fun paracetamolOver4g_emitsMaxDailyDoseAndDuplicate() {
        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-04", 50, Sex.M),
            capturedItems = listOf(
                CapturedMedItem("d1", Bucket.DISCHARGE, "Dolo 650 QID", "Dolo 650", "650 mg", 4.0, 0.96, true),
                CapturedMedItem("v1", Bucket.VOICE, "Crocin 500 TDS", "Crocin 500", "500 mg", 3.0, 0.95, true)
            )
        )

        val result = engine.reconcile(request)
        assertTrue(result.diffFindings.any { it.findingType == FindingType.DUPLICATE_THERAPY })
        assertTrue(result.diffFindings.any {
            it.findingType == FindingType.SAFETY_INTERACTION && it.title.contains("Max Daily Dose")
        })
    }

    @Test
    fun dualSulfonylurea_emitsSameClassDuplication() {
        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-05", 60, Sex.F),
            capturedItems = listOf(
                CapturedMedItem("d1", Bucket.DISCHARGE, "Amaryl 2 OD", "Amaryl 2", "2 mg", 1.0, 0.97, true),
                CapturedMedItem("d2", Bucket.DISCHARGE, "Glycomet-GP2 OD", "Glycomet-GP2", "2/500 mg", 1.0, 0.97, true)
            )
        )

        // Note: both contain glimepiride (DUPLICATE_THERAPY); test distinct sulfonylureas below
        val distinctReq = ReconciliationRequest(
            patientContext = PatientContext("Bed-05", 60, Sex.F),
            capturedItems = listOf(
                CapturedMedItem("d1", Bucket.DISCHARGE, "Amaryl 2 OD", "Amaryl 2", "2 mg", 1.0, 0.97, true),
                CapturedMedItem("d2", Bucket.DISCHARGE, "Glizid 80 OD", "Glizid 80", "80 mg", 1.0, 0.97, true)
            )
        )
        val result = engine.reconcile(distinctReq)
        assertTrue(result.diffFindings.any { it.findingType == FindingType.SAME_CLASS_DUPLICATION })
    }

    @Test
    fun unitConversion_mcgNeverCollidesWithMg() {
        val mcg50 = BrandSaltCanonicalizer.normalizeStrengthToMg(50.0, "mcg")
        val mg50 = BrandSaltCanonicalizer.normalizeStrengthToMg(50.0, "mg")
        assertEquals(0.05, mcg50!!, 1e-6)
        assertEquals(50.0, mg50!!, 1e-6)

        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-06", 55, Sex.F),
            capturedItems = listOf(
                CapturedMedItem("h1", Bucket.HOME, "Thyronorm 50", "Thyronorm 50", "50 mcg", 1.0, 0.97, true),
                CapturedMedItem("d1", Bucket.DISCHARGE, "Thyronorm 100", "Thyronorm 100", "100 mcg", 1.0, 0.97, true)
            )
        )
        val result = engine.reconcile(request)
        assertTrue(result.diffFindings.any { it.findingType == FindingType.DOSE_MODIFIED })
    }

    @Test
    fun lowOcrConfidenceGate_blocksNabhReadyUntilConfirmed() {
        val unconfirmedReq = ReconciliationRequest(
            patientContext = PatientContext("Bed-07", 61, Sex.M),
            capturedItems = listOf(
                CapturedMedItem("d1", Bucket.DISCHARGE, "Tazloc 40", "Tazloc-40", "40 mg", 1.0, 0.78, false, "crop#1")
            )
        )
        val unconfirmed = engine.reconcile(unconfirmedReq)
        assertEquals(1, unconfirmed.summaryCounts.needsNurseConfirmation)
        assertFalse(unconfirmed.nabhReady)

        val confirmedReq = unconfirmedReq.copy(
            capturedItems = listOf(unconfirmedReq.capturedItems.first().copy(nurseConfirmed = true))
        )
        val confirmed = engine.reconcile(confirmedReq)
        assertEquals(0, confirmed.summaryCounts.needsNurseConfirmation)
        assertTrue(confirmed.nabhReady)
    }

    @Test
    fun unresolvedBrand_neverHallucinatesAndBlocksNabhReady() {
        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-09", 40, Sex.M),
            capturedItems = listOf(
                CapturedMedItem("d1", Bucket.DISCHARGE, "XyzaUnknown 999", "XyzaUnknown 999", null, 1.0, 0.95, true)
            )
        )
        val result = engine.reconcile(request)
        assertEquals(1, result.summaryCounts.unresolvedBrands)
        assertFalse(result.nabhReady)
        val finding = result.diffFindings.first { it.findingType == FindingType.UNRESOLVED_BRAND }
        assertEquals(SourceType.UNVERIFIED_BLOCKED, finding.provenance.sourceType)
        assertTrue(result.resolvedItems.first().salts.isEmpty())
    }

    @Test
    fun provenanceFactVerifier_blocksHallucinatedClaims() {
        val hallucinatedBrand = verifier.verifyBrandClaim("NonExistentMiraclePill")
        assertFalse(hallucinatedBrand.provenance.verified)
        assertEquals(SourceType.UNVERIFIED_BLOCKED, hallucinatedBrand.provenance.sourceType)

        val mismatchedSalt = verifier.verifyBrandClaim("Augmentin 625", claimedSalt = "paracetamol")
        assertFalse(mismatchedSalt.provenance.verified)
        assertEquals(SourceType.UNVERIFIED_BLOCKED, mismatchedSalt.provenance.sourceType)

        val verified = verifier.verifyBrandClaim("Augmentin 625", claimedSalt = "amoxicillin")
        assertTrue(verified.provenance.verified)
        assertEquals(SourceType.SQLITE_DRUG_DB, verified.provenance.sourceType)
    }

    @Test
    fun ftsSanitizerAndPiiRedactor_stripUnsafeCharactersAndPhi() {
        val fts = BrandSaltCanonicalizer.sanitizeFtsQuery("Telma-AM")
        assertFalse(fts.contains("-"))
        assertEquals("\"telma\"* \"am\"*", fts)
        assertEquals("telmaam", BrandSaltCanonicalizer.compactBrand("Telma-AM"))

        // Synced Indian/British salt aliases
        assertEquals("guaifenesin", BrandSaltCanonicalizer.canonicalizeSalt("Guaiphenesin"))
        assertEquals("terbutaline", BrandSaltCanonicalizer.canonicalizeSalt("Terbutaline Sulphate"))
        assertEquals("metoprolol", BrandSaltCanonicalizer.canonicalizeSalt("Metoprolol Succinate"))
        assertEquals("olmesartan", BrandSaltCanonicalizer.canonicalizeSalt("Olmesartan Medoxomil"))
        assertEquals("phenobarbitone", BrandSaltCanonicalizer.canonicalizeSalt("Phenobarbital"))

        val rawLine = "Patient Name: Ramesh Kumar +91 987 654 3210 Aadhaar 1234  5678  9012 Tab Dolo 650 mg Telma-AM 40/5 OD"
        val redacted = PiiRedactor.redact(rawLine)
        assertTrue(redacted.hadPii)
        assertFalse(redacted.sanitizedText.contains("987 654 3210"))
        assertFalse(redacted.sanitizedText.contains("1234  5678  9012"))
        assertTrue(redacted.sanitizedText.contains("650 mg"))
        assertTrue(redacted.sanitizedText.contains("40/5"))
        assertTrue(redacted.sanitizedText.contains("Telma-AM"))
    }

    @Test
    fun stepUpRegimen_telmaAmToTelmaAmh_isNotBrandSwitchEquivalence() {
        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-10", 60, Sex.M),
            capturedItems = listOf(
                CapturedMedItem("h1", Bucket.HOME, "Telma-AM OD", "Telma-AM", "40/5 mg", 1.0, 0.96, true),
                CapturedMedItem("d1", Bucket.DISCHARGE, "Telma-AMH OD", "Telma-AMH", "40/5/12.5 mg", 1.0, 0.96, true)
            )
        )
        val result = engine.reconcile(request)
        assertFalse(result.diffFindings.any { it.findingType == FindingType.BRAND_SWITCH_EQUIVALENCE })
        assertEquals(2, result.diffFindings.count { it.findingType == FindingType.MATCHED })
        val newlyAdded = result.diffFindings.filter { it.findingType == FindingType.NEWLY_ADDED }
        assertEquals(1, newlyAdded.size)
        assertEquals(listOf("hydrochlorothiazide"), newlyAdded.first().involvedSalts)
    }

    @Test
    fun nTo1Merge_tazlocPlusAmlongToTelmaAm_emitsBrandSwitchEquivalence() {
        val request = ReconciliationRequest(
            patientContext = PatientContext("Bed-11", 63, Sex.F),
            capturedItems = listOf(
                CapturedMedItem("h1", Bucket.HOME, "Tazloc-40 OD", "Tazloc-40", "40 mg", 1.0, 0.96, true),
                CapturedMedItem("h2", Bucket.HOME, "Amlong-5 OD", "Amlong-5", "5 mg", 1.0, 0.96, true),
                CapturedMedItem("d1", Bucket.DISCHARGE, "Telma-AM OD", "Telma-AM", "40/5 mg", 1.0, 0.96, true)
            )
        )
        val result = engine.reconcile(request)
        val switches = result.diffFindings.filter { it.findingType == FindingType.BRAND_SWITCH_EQUIVALENCE }
        assertEquals(1, switches.size)
        assertEquals(0, result.diffFindings.count { it.findingType == FindingType.MATCHED })
        assertEquals(0, result.diffFindings.count { it.findingType == FindingType.NEWLY_ADDED })
    }

    @Test
    fun blankAllergyAndPartialCondition_doNotTriggerFalseAlerts() {
        val request = ReconciliationRequest(
            patientContext = PatientContext(
                patientAlias = "Bed-12",
                ageYears = 45,
                sex = Sex.M,
                allergies = listOf("", "   "),
                conditions = listOf("", "stage_4"),
                egfrMlMin = 75.0
            ),
            capturedItems = listOf(
                CapturedMedItem("d1", Bucket.DISCHARGE, "Augmentin 625 BD", "Augmentin 625", "500/125 mg", 2.0, 0.96, true),
                CapturedMedItem("d2", Bucket.DISCHARGE, "Glycomet-GP2 OD", "Glycomet-GP2", "2/500 mg", 1.0, 0.96, true)
            )
        )
        val result = engine.reconcile(request)
        assertFalse(result.diffFindings.any { it.findingType == FindingType.ALLERGY_CONFLICT })
        assertFalse(result.diffFindings.any { it.findingType == FindingType.SAFETY_INTERACTION })
    }

    private class InMemoryDrugCatalogLookup : DrugCatalogLookup {
        private val entries = listOf(
            entry(1, "Telma-AM", listOf(
                salt("Telmisartan", "telmisartan", "ARB", 40.0, "mg", "40 mg"),
                salt("Amlodipine", "amlodipine", "CCB_DHP", 5.0, "mg", "5 mg")
            )),
            entry(2, "Glycomet-GP2", listOf(
                salt("Glimepiride", "glimepiride", "SULFONYLUREA", 2.0, "mg", "2 mg"),
                salt("Metformin", "metformin", "BIGUANIDE", 500.0, "mg", "500 mg")
            )),
            entry(3, "Thyronorm 50", listOf(
                salt("Levothyroxine", "levothyroxine", "THYROID_HORMONE", 0.05, "mg", "50 mcg")
            )),
            entry(4, "Thyronorm 100", listOf(
                salt("Levothyroxine", "levothyroxine", "THYROID_HORMONE", 0.10, "mg", "100 mcg")
            )),
            entry(5, "Ecosprin 75", listOf(
                salt("Aspirin", "aspirin", "ANTIPLATELET", 75.0, "mg", "75 mg")
            )),
            entry(6, "Pan-D", listOf(
                salt("Pantoprazole", "pantoprazole", "PPI", 40.0, "mg", "40 mg"),
                salt("Domperidone", "domperidone", "PROKINETIC", 30.0, "mg", "30 mg")
            )),
            entry(7, "Combiflam", listOf(
                salt("Ibuprofen", "ibuprofen", "NSAID", 400.0, "mg", "400 mg"),
                salt("Paracetamol", "paracetamol", "ANALGESIC_ANTIPYRETIC", 325.0, "mg", "325 mg")
            )),
            entry(8, "Augmentin 625", listOf(
                salt("Amoxicillin", "amoxicillin", "PENICILLIN", 500.0, "mg", "500 mg"),
                salt("Clavulanic Acid", "clavulanic acid", "BETA_LACTAMASE_INHIBITOR", 125.0, "mg", "125 mg")
            )),
            entry(9, "Tazloc-40", listOf(
                salt("Telmisartan", "telmisartan", "ARB", 40.0, "mg", "40 mg")
            )),
            entry(10, "Amlong-5", listOf(
                salt("Amlodipine", "amlodipine", "CCB_DHP", 5.0, "mg", "5 mg")
            )),
            entry(11, "Pantocid-D", listOf(
                salt("Pantoprazole", "pantoprazole", "PPI", 40.0, "mg", "40 mg"),
                salt("Domperidone", "domperidone", "PROKINETIC", 30.0, "mg", "30 mg")
            )),
            entry(12, "Telma-AMH", listOf(
                salt("Telmisartan", "telmisartan", "ARB", 40.0, "mg", "40 mg"),
                salt("Amlodipine", "amlodipine", "CCB_DHP", 5.0, "mg", "5 mg"),
                salt("Hydrochlorothiazide", "hydrochlorothiazide", "THIAZIDE", 12.5, "mg", "12.5 mg")
            )),
            entry(13, "Telmikind-AMH", listOf(
                salt("Telmisartan", "telmisartan", "ARB", 40.0, "mg", "40 mg"),
                salt("Amlodipine", "amlodipine", "CCB_DHP", 5.0, "mg", "5 mg"),
                salt("Hydrochlorothiazide", "hydrochlorothiazide", "THIAZIDE", 12.5, "mg", "12.5 mg")
            )),
            entry(14, "Dolo 650", listOf(
                salt("Paracetamol", "paracetamol", "ANALGESIC_ANTIPYRETIC", 650.0, "mg", "650 mg")
            )),
            entry(15, "Crocin 500", listOf(
                salt("Paracetamol", "paracetamol", "ANALGESIC_ANTIPYRETIC", 500.0, "mg", "500 mg")
            )),
            entry(16, "Amaryl 2", listOf(
                salt("Glimepiride", "glimepiride", "SULFONYLUREA", 2.0, "mg", "2 mg")
            )),
            entry(17, "Glizid 80", listOf(
                salt("Gliclazide", "gliclazide", "SULFONYLUREA", 80.0, "mg", "80 mg")
            )),
            entry(18, "Banned-APR", listOf(
                salt("Aceclofenac", "aceclofenac", "NSAID", 100.0, "mg", "100 mg"),
                salt("Paracetamol", "paracetamol", "ANALGESIC_ANTIPYRETIC", 325.0, "mg", "325 mg"),
                salt("Rabeprazole", "rabeprazole", "PPI", 10.0, "mg", "10 mg")
            ), isBanned = true)
        )

        private val banned = listOf(
            BannedFdcRecord(
                id = 1,
                fdcCombination = "Aceclofenac + Paracetamol + Rabeprazole",
                canonicalSaltsKey = "aceclofenac+paracetamol+rabeprazole",
                gazetteNotification = "S.O. 3541(E) / Aug 2024",
                banDate = "2024-08-12",
                reason = "Irrational NSAID + PPI fixed-dose combination",
                sourceUrl = "https://cdsco.gov.in/"
            )
        )

        override fun getDbVersion(): String = "demo-test-1.0.0"

        override fun resolveBrand(brandQuery: String): DrugLookupResult {
            val norm = BrandSaltCanonicalizer.normalizeBrand(brandQuery)
            val exact = entries.firstOrNull { it.normalizedBrand == norm }
            if (exact != null) return DrugLookupResult(exact, ResolutionMethod.EXACT)
            val fts = entries.firstOrNull { it.normalizedBrand.contains(norm) || norm.contains(it.normalizedBrand) }
            if (fts != null) return DrugLookupResult(fts, ResolutionMethod.FTS5)
            return DrugLookupResult(null, ResolutionMethod.UNRESOLVED)
        }

        override fun findBannedFdcBySaltsKey(canonicalSaltsKey: String): BannedFdcRecord? =
            banned.firstOrNull { it.canonicalSaltsKey == canonicalSaltsKey }

        override fun findBrandByCanonicalSalt(canonicalSalt: String): List<DrugCatalogEntry> =
            entries.filter { e -> e.salts.any { it.canonicalSalt == canonicalSalt } }

        private fun entry(id: Long, brand: String, salts: List<SaltComponent>, isBanned: Boolean = false) =
            DrugCatalogEntry(
                id = id,
                brandName = brand,
                normalizedBrand = BrandSaltCanonicalizer.normalizeBrand(brand),
                manufacturer = "Test Pharma",
                priceInr = 45.0,
                isDiscontinued = false,
                dosageForm = "tablet",
                packSizeLabel = "10 tablets",
                salts = salts,
                saltsDisplay = salts.joinToString(" + ") { "${it.saltName} (${it.displayStrength})" },
                isBannedFdc = isBanned,
                banNotificationRef = null,
                sourceProvenance = "demo_test"
            )

        private fun salt(
            name: String,
            canonical: String,
            atc: String,
            mg: Double?,
            unit: String,
            display: String
        ) = SaltComponent(name, canonical, atc, mg, unit, display)
    }
}
