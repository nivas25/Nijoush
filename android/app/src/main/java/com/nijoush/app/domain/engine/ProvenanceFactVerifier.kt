package com.nijoush.app.domain.engine

/**
 * Verifies any optional SLM/LLM-suggested drug or clinical claim against the deterministic
 * SQLite drug catalog, CDSCO banned FDC list, and curated Tier-1 safety rules (SPEC.md §3.4).
 *
 * Unverified claims are strictly blocked and tagged SourceType.UNVERIFIED_BLOCKED so they can
 * never appear as clinical recommendations.
 */
class ProvenanceFactVerifier(
    private val catalogLookup: DrugCatalogLookup,
    private val safetyRules: Tier1SafetyRuleSet
) {

    data class VerifiedClaim(
        val claimText: String,
        val provenance: ProvenanceRecord,
        val matchedDrug: DrugCatalogEntry? = null,
        val matchedRule: Tier1SafetyRule? = null,
        val matchedBan: BannedFdcRecord? = null
    )

    fun verifyBrandClaim(brandQuery: String, claimedSalt: String? = null): VerifiedClaim {
        val lookup = catalogLookup.resolveBrand(brandQuery)
        val entry = lookup.entry
        if (entry == null || lookup.method == ResolutionMethod.UNRESOLVED) {
            return VerifiedClaim(
                claimText = brandQuery,
                provenance = ProvenanceRecord(
                    verified = false,
                    sourceType = SourceType.UNVERIFIED_BLOCKED,
                    sourceId = "UNRESOLVED:${BrandSaltCanonicalizer.normalizeBrand(brandQuery)}",
                    evidenceText = "Blocked: Brand '$brandQuery' not found in offline SQLite drug database."
                )
            )
        }

        if (!claimedSalt.isNullOrBlank()) {
            val targetCanonical = BrandSaltCanonicalizer.canonicalizeSalt(claimedSalt)
            val hasSalt = entry.salts.any {
                BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) == targetCanonical
            }
            if (!hasSalt) {
                return VerifiedClaim(
                    claimText = "$brandQuery -> $claimedSalt",
                    provenance = ProvenanceRecord(
                        verified = false,
                        sourceType = SourceType.UNVERIFIED_BLOCKED,
                        sourceId = "MISMATCH:drug#${entry.id}",
                        evidenceText = "Blocked: Claimed salt '$claimedSalt' does not match verified DB composition (${entry.saltsDisplay}) for '${entry.brandName}'."
                    )
                )
            }
        }

        return VerifiedClaim(
            claimText = "${entry.brandName} (${entry.saltsDisplay})",
            matchedDrug = entry,
            provenance = ProvenanceRecord(
                verified = true,
                sourceType = SourceType.SQLITE_DRUG_DB,
                sourceId = "drug#${entry.id}:${entry.sourceProvenance}",
                evidenceText = "${entry.brandName} verified via ${lookup.method.name}: ${entry.saltsDisplay}"
            )
        )
    }

    fun verifyRuleClaim(ruleId: String): VerifiedClaim {
        val rule = safetyRules.rules.firstOrNull { it.ruleId.equals(ruleId, ignoreCase = true) }
            ?: return VerifiedClaim(
                claimText = ruleId,
                provenance = ProvenanceRecord(
                    verified = false,
                    sourceType = SourceType.UNVERIFIED_BLOCKED,
                    sourceId = "UNVERIFIED_RULE:$ruleId",
                    evidenceText = "Blocked: Clinical rule '$ruleId' not found in verified Tier-1 rulebook."
                )
            )

        return VerifiedClaim(
            claimText = rule.clinicalRationale,
            matchedRule = rule,
            provenance = ProvenanceRecord(
                verified = true,
                sourceType = SourceType.TIER1_RULE,
                sourceId = rule.ruleId,
                evidenceText = "${rule.provenanceSource} (${rule.provenanceUrl})"
            )
        )
    }

    fun verifyBannedFdcClaim(salts: List<SaltComponent>): VerifiedClaim {
        val key = BrandSaltCanonicalizer.buildCanonicalSaltsKey(salts)
        val record = catalogLookup.findBannedFdcBySaltsKey(key)
            ?: return VerifiedClaim(
                claimText = key,
                provenance = ProvenanceRecord(
                    verified = false,
                    sourceType = SourceType.UNVERIFIED_BLOCKED,
                    sourceId = "UNVERIFIED_BAN:$key",
                    evidenceText = "Blocked: Combination '$key' is not listed in CDSCO curated banned FDC table."
                )
            )

        return VerifiedClaim(
            claimText = record.fdcCombination,
            matchedBan = record,
            provenance = ProvenanceRecord(
                verified = true,
                sourceType = SourceType.CDSCO_BANNED_LIST,
                sourceId = record.gazetteNotification,
                evidenceText = "${record.fdcCombination} banned (${record.banDate}): ${record.reason} [${record.sourceUrl}]"
            )
        )
    }
}
