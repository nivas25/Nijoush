package com.nijoush.app.domain.clinical

import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.repository.DrugReferenceRepository
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class MatchDecisionBand {
    RESOLVED_HIGH_CONFIDENCE, // score >= 0.90f and no hard suffix/strength cap
    NEEDS_VERIFICATION,       // 0.70f <= score < 0.90f -> surface top 3 ranked candidates
    REJECTED_NOISE,           // score < 0.70f -> drop hallucinated word / noise
}

data class ParsedBrandTokens(
    val normalizedFull: String,
    val root: String,
    val suffix: String,
    val numericStrength: Double?,
    val unit: String?,
)

data class ScoredDrugCandidate(
    val drugWithSalts: DrugWithSalts,
    val score: Float,
    val jaroWinklerScore: Float,
    val doubleMetaphoneScore: Float,
    val suffixStrengthScore: Float,
    val guardrailCapped: Boolean,
)

data class DrugMatchDecision(
    val query: String,
    val parsedQuery: ParsedBrandTokens,
    val band: MatchDecisionBand,
    val bestMatch: DrugWithSalts?,
    val bestScore: Float,
    val topCandidates: List<DrugWithSalts>,
    val scoredCandidates: List<ScoredDrugCandidate>,
)

/**
 * Deterministic <10ms mathematical 254k Indian drug resolver sitting in front of [nijoush_drugs.db].
 * Used identically across Module 2 (Intake) & Module 3 (Doctor Mode), Online & Offline.
 */
class MathematicalDrugMatcher(
    private val drugRepo: DrugReferenceRepository,
) {
    suspend fun resolve(query: String, maxCandidates: Int = 24): DrugMatchDecision {
        val trimmed = query.trim()
        val parsedQuery = decomposeBrandTokens(trimmed)
        if (parsedQuery.root.length < 2) {
            return DrugMatchDecision(
                query = trimmed,
                parsedQuery = parsedQuery,
                band = MatchDecisionBand.REJECTED_NOISE,
                bestMatch = null,
                bestScore = 0f,
                topCandidates = emptyList(),
                scoredCandidates = emptyList(),
            )
        }

        // Candidate retrieval: FTS4 full query + root + 3/4-char prefix fallback for typos
        val candidateMap = LinkedHashMap<Long, DrugWithSalts>()
        suspend fun collect(q: String, limit: Int) {
            if (q.length < 2) return
            for (hit in drugRepo.searchBrandsWithSalts(q, limit = limit)) {
                candidateMap.putIfAbsent(hit.drug.drugId, hit)
            }
        }

        collect(trimmed, 15)
        if (parsedQuery.suffix.isNotEmpty()) {
            collect("${parsedQuery.root} ${parsedQuery.suffix}", 15)
        }
        collect(parsedQuery.root, 15)

        // Typo-tolerant root (fix common OCR/speech digit substitutions) + 4-char / 3-char prefix
        val ocrFixedRoot = fixOcrDigitTypos(parsedQuery.root)
        if (ocrFixedRoot != parsedQuery.root) {
            collect(ocrFixedRoot, 15)
        }
        if (ocrFixedRoot.length >= 4) {
            collect(ocrFixedRoot.take(4), 18)
        }
        if (candidateMap.size < 6 && ocrFixedRoot.length >= 3) {
            collect(ocrFixedRoot.take(3), 18)
        }

        val candidates = candidateMap.values.take(maxCandidates)
        if (candidates.isEmpty()) {
            return DrugMatchDecision(
                query = trimmed,
                parsedQuery = parsedQuery,
                band = MatchDecisionBand.REJECTED_NOISE,
                bestMatch = null,
                bestScore = 0f,
                topCandidates = emptyList(),
                scoredCandidates = emptyList(),
            )
        }

        val queryForScoring = if (ocrFixedRoot != parsedQuery.root) {
            parsedQuery.copy(root = ocrFixedRoot)
        } else {
            parsedQuery
        }

        val scored = candidates
            .map { scoreCandidate(queryForScoring, it) }
            .sortedWith(
                compareByDescending<ScoredDrugCandidate> { it.score }
                    .thenBy { it.drugWithSalts.salts.size }
                    .thenBy { it.drugWithSalts.drug.brandName.length },
            )

        val topThree = scored.take(3).map { it.drugWithSalts }
        val best = scored.first()
        val band = when {
            best.score >= 0.90f && !best.guardrailCapped -> MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE
            best.score >= 0.70f -> MatchDecisionBand.NEEDS_VERIFICATION
            else -> MatchDecisionBand.REJECTED_NOISE
        }

        return DrugMatchDecision(
            query = trimmed,
            parsedQuery = parsedQuery,
            band = band,
            bestMatch = if (band == MatchDecisionBand.REJECTED_NOISE) null else best.drugWithSalts,
            bestScore = best.score,
            topCandidates = if (band == MatchDecisionBand.REJECTED_NOISE) emptyList() else topThree,
            scoredCandidates = scored,
        )
    }

    fun scoreCandidate(query: ParsedBrandTokens, candidate: DrugWithSalts): ScoredDrugCandidate {
        val candParsed = decomposeBrandTokens(candidate.drug.brandName)

        val maxLen = max(query.root.length, candParsed.root.length).coerceAtLeast(1)
        val minLen = min(query.root.length, candParsed.root.length)
        val lenRatio = minLen.toFloat() / maxLen.toFloat()
        // Penalize long garbage strings matching short prefixes (e.g. "bananashampooxyz" vs "banana")
        val lenFactor = if (lenRatio < 0.68f) (lenRatio / 0.68f).coerceIn(0f, 1f) else 1.0f

        val jw = jaroWinkler(query.root, candParsed.root) * lenFactor
        val dm = doubleMetaphoneSimilarity(query.root, candParsed.root) * lenFactor
        var ss = suffixAndStrengthMatch(query, candParsed, candidate)
        if (query.suffix.isEmpty() && query.numericStrength == null) {
            ss *= ((jw + dm) * 0.5f)
        }

        var total = (0.45f * jw) + (0.35f * dm) + (0.20f * ss)

        // Hard suffix, numeric strength & first-character phonetic guardrail:
        // prevents AM vs AMH, GP1 vs GP2, or a misheard first letter ("Tolo" -> "Dolo") auto-adding silently.
        var capped = false
        if (query.root.isNotEmpty() && candParsed.root.isNotEmpty() &&
            !firstCharCompatible(query.root[0], candParsed.root[0])
        ) {
            total = min(total, 0.86f)
            capped = true
        }
        if (query.suffix.isNotEmpty() && !suffixCompatible(query.suffix, candParsed.suffix)) {
            total = min(total, 0.82f)
            capped = true
        }
        if (query.numericStrength != null) {
            val candStrength = candParsed.numericStrength ?: candidate.salts.firstOrNull()?.strengthValue
            if (candStrength != null && abs(query.numericStrength - candStrength) > 0.01) {
                total = min(total, 0.82f)
                capped = true
            } else if (query.unit != null) {
                val qNormUnit = normalizeUnit(query.unit)
                val cUnit = candParsed.unit ?: candidate.salts.firstOrNull()?.unit
                val cNormUnit = normalizeUnit(cUnit)
                if (cNormUnit != null && qNormUnit != null && qNormUnit != cNormUnit) {
                    total = min(total, 0.78f)
                    capped = true
                }
            }
        }

        // Exact full brand / suffix / dosage match bonus within [0, 1] without violating guardrail
        if (!capped && query.suffix.isEmpty() && candParsed.suffix.isEmpty() && query.root == candParsed.root) {
            if (query.numericStrength == null && candParsed.numericStrength == null) {
                total = max(total, 0.96f)
            }
        }

        return ScoredDrugCandidate(
            drugWithSalts = candidate,
            score = total.coerceIn(0f, 1f),
            jaroWinklerScore = jw,
            doubleMetaphoneScore = dm,
            suffixStrengthScore = ss,
            guardrailCapped = capped,
        )
    }

    companion object {
        private val DOSAGE_FORM_WORDS = setOf(
            "tablet", "tablets", "tab", "tabs",
            "capsule", "capsules", "cap", "caps",
            "syrup", "syp", "suspension", "susp", "solution", "sol",
            "injection", "inj", "drops", "drop", "ointment", "oint",
            "cream", "gel", "spray", "inhaler", "rotacap", "rotacaps",
            "respules", "powder", "sachet", "sachets", "strip",
        )

        private val RELEASE_MODIFIER_WORDS = setOf("sr", "pr", "er", "xr", "cr", "mr", "md", "dt")
        private val BENIGN_STRENGTH_MODIFIERS = RELEASE_MODIFIER_WORDS + setOf("duo")

        private val KNOWN_SUFFIXES = setOf(
            "amh", "am", "gp1", "gp2", "gp", "forte", "plus", "duo", "trio",
            "ls", "mt", "cv", "oz", "tz", "ds", "gm", "tr", "az", "d", "h", "m", "v",
            "sr", "pr", "er", "xr", "cr", "mr", "md", "dt",
        )

        private val STRENGTH_UNIT_REGEX =
            Regex("^(\\d+(?:\\.\\d+)?)(mg|mcg|ug|gm|g|ml|iu)?$", RegexOption.IGNORE_CASE)

        private val SPLIT_SUFFIX_NUM_REGEX =
            Regex("^([a-z]+)(\\d+)$", RegexOption.IGNORE_CASE)

        fun fixOcrDigitTypos(text: String): String {
            // Fix digits inside alphabetical runs (e.g., "glyc0met" -> "glycomet")
            val chars = text.toCharArray()
            for (i in chars.indices) {
                val prevAlpha = i > 0 && chars[i - 1].isLetter()
                val nextAlpha = i + 1 < chars.size && chars[i + 1].isLetter()
                if (prevAlpha || nextAlpha) {
                    chars[i] = when (chars[i]) {
                        '0' -> 'o'
                        '1' -> 'i'
                        '5' -> 's'
                        else -> chars[i]
                    }
                }
            }
            return String(chars)
        }

        fun decomposeBrandTokens(raw: String): ParsedBrandTokens {
            val cleaned = raw
                .lowercase()
                .replace(Regex("[/()+,]"), " ")
                .replace("-", " ")
                .replace(Regex("\\s+"), " ")
                .trim()

            if (cleaned.isEmpty()) {
                return ParsedBrandTokens("", "", "", null, null)
            }

            // Merge split GP 2 -> gp2, GP 1 -> gp1 before filtering
            val rawTokens = cleaned.split(" ")
                .map { it.trim('.') }
                .filter { it.isNotEmpty() && !DOSAGE_FORM_WORDS.contains(it) && !it.endsWith("'s") }

            val tokens = mutableListOf<String>()
            var idx = 0
            while (idx < rawTokens.size) {
                val cur = rawTokens[idx]
                val next = rawTokens.getOrNull(idx + 1)
                if (cur == "gp" && (next == "1" || next == "2" || next == "3")) {
                    tokens += "gp$next"
                    idx += 2
                } else {
                    tokens += cur
                    idx += 1
                }
            }

            val rootParts = mutableListOf<String>()
            val suffixParts = mutableListOf<String>()
            var numericStrength: Double? = null
            var unit: String? = null

            for ((i, tok) in tokens.withIndex()) {
                val strengthMatch = STRENGTH_UNIT_REGEX.matchEntire(tok)
                if (strengthMatch != null) {
                    if (numericStrength == null) {
                        numericStrength = strengthMatch.groupValues[1].toDoubleOrNull()
                        val u = strengthMatch.groupValues[2]
                        if (u.isNotEmpty()) unit = u
                    }
                    continue
                }

                // Pure unit token following a number
                if (normalizeUnit(tok) != null && numericStrength != null && unit == null) {
                    unit = tok
                    continue
                }

                // e.g. GP2, M1
                val alphaNum = SPLIT_SUFFIX_NUM_REGEX.matchEntire(tok)
                if (i > 0 && KNOWN_SUFFIXES.contains(tok)) {
                    suffixParts += tok
                    continue
                }
                if (i > 0 && alphaNum != null && KNOWN_SUFFIXES.contains(alphaNum.groupValues[1])) {
                    suffixParts += tok
                    continue
                }

                // If token looks like joined root + suffix e.g. "telmaam" not likely, keep first token in root
                if (i > 0 && tok.length <= 3 && rootParts.isNotEmpty() && !tok.all { it.isDigit() }) {
                    suffixParts += tok
                } else {
                    rootParts += tok
                }
            }

            val root = rootParts.joinToString("")
            // Sort / normalize suffix cleanly without dosage-form noise, ignore trailing release modifier if query didn't include one
            val suffix = suffixParts.joinToString("")
            return ParsedBrandTokens(
                normalizedFull = cleaned,
                root = root,
                suffix = suffix,
                numericStrength = numericStrength,
                unit = unit,
            )
        }

        private fun firstCharCompatible(a: Char, b: Char): Boolean {
            if (a == b) return true
            val pair = setOf(a, b)
            return pair == setOf('c', 'k') ||
                pair == setOf('z', 's') ||
                pair == setOf('p', 'f') ||
                pair == setOf('v', 'w') ||
                pair == setOf('a', 'e')
        }

        private fun suffixCompatible(querySuffix: String, candSuffix: String): Boolean {
            if (querySuffix == candSuffix) return true
            // Ignore optional release modifier suffix on candidate (e.g., query "D" vs cand "DSR" for Pan-D Capsule SR)
            val candBase = stripReleaseModifiers(candSuffix)
            val queryBase = stripReleaseModifiers(querySuffix)
            if (queryBase.isNotEmpty() && queryBase == candBase && !RELEASE_MODIFIER_WORDS.contains(querySuffix)) {
                return true
            }
            return false
        }

        private fun stripReleaseModifiers(s: String): String {
            var res = s
            for (mod in RELEASE_MODIFIER_WORDS) {
                if (res.endsWith(mod) && res.length > mod.length) {
                    res = res.removeSuffix(mod)
                }
            }
            return res
        }

        private fun suffixAndStrengthMatch(
            query: ParsedBrandTokens,
            cand: ParsedBrandTokens,
            candEntity: DrugWithSalts,
        ): Float {
            var score = 1.0f

            // Suffix alignment
            when {
                query.suffix.isEmpty() && cand.suffix.isEmpty() -> score *= 1.0f
                query.suffix == cand.suffix -> score *= 1.0f
                query.suffix.isNotEmpty() && suffixCompatible(query.suffix, cand.suffix) -> score *= 0.94f
                query.suffix.isEmpty() && RELEASE_MODIFIER_WORDS.contains(cand.suffix) -> score *= 0.90f
                query.suffix.isEmpty() && query.numericStrength != null && BENIGN_STRENGTH_MODIFIERS.contains(cand.suffix) -> score *= 0.94f
                query.suffix.isEmpty() && cand.suffix.isNotEmpty() -> {
                    // Query "Telma" should prefer plain "Telma" over "Telma-AM" / "Telma-AMH"
                    score *= 0.45f
                }
                else -> score *= 0.25f
            }

            // Strength alignment
            if (query.numericStrength != null) {
                val candNum = cand.numericStrength ?: candEntity.salts.firstOrNull()?.strengthValue
                if (candNum == null) {
                    score *= 0.70f
                } else if (abs(query.numericStrength - candNum) <= 0.01) {
                    score *= 1.0f
                } else {
                    score *= 0.20f
                }
            } else if (cand.numericStrength != null) {
                // Slight tie-breaker preference when neither adds noise vs multiple strengths
                score *= 0.95f
            }

            // Minor preference for fewer extra words / cleaner match
            return score.coerceIn(0f, 1f)
        }

        private fun normalizeUnit(raw: String?): String? = when (raw?.trim()?.lowercase()) {
            "mg" -> "mg"
            "mcg", "ug" -> "mcg"
            "g", "gm" -> "g"
            "ml" -> "ml"
            "iu" -> "iu"
            else -> null
        }

        fun jaroWinkler(s1: String, s2: String): Float {
            if (s1 == s2) return 1.0f
            if (s1.isEmpty() || s2.isEmpty()) return 0.0f

            val matchDistance = max(0, max(s1.length, s2.length) / 2 - 1)
            val s1Matches = BooleanArray(s1.length)
            val s2Matches = BooleanArray(s2.length)
            var matches = 0

            for (i in s1.indices) {
                val start = max(0, i - matchDistance)
                val end = min(i + matchDistance + 1, s2.length)
                for (j in start until end) {
                    if (s2Matches[j] || s1[i] != s2[j]) continue
                    s1Matches[i] = true
                    s2Matches[j] = true
                    matches++
                    break
                }
            }
            if (matches == 0) return 0.0f

            var t = 0
            var k = 0
            for (i in s1.indices) {
                if (!s1Matches[i]) continue
                while (!s2Matches[k]) k++
                if (s1[i] != s2[k]) t++
                k++
            }
            val m = matches.toFloat()
            val jaro = ((m / s1.length) + (m / s2.length) + ((m - t / 2.0f) / m)) / 3.0f

            var prefix = 0
            for (i in 0 until min(4, min(s1.length, s2.length))) {
                if (s1[i] == s2[i]) prefix++ else break
            }
            return (jaro + prefix * 0.1f * (1.0f - jaro)).coerceIn(0f, 1f)
        }

        fun doubleMetaphoneSimilarity(a: String, b: String): Float {
            if (a == b) return 1.0f
            if (a.isEmpty() || b.isEmpty()) return 0.0f
            val (pa, aa) = doubleMetaphone(a)
            val (pb, ab) = doubleMetaphone(b)
            return maxOf(
                jaroWinkler(pa, pb),
                jaroWinkler(pa, ab),
                jaroWinkler(aa, pb),
                jaroWinkler(aa, ab),
            )
        }

        /**
         * Lightweight pure-Kotlin Double Metaphone adapted for Indian drug brand & salt phonetics.
         */
        fun doubleMetaphone(input: String): Pair<String, String> {
            val w = input.uppercase().replace(Regex("[^A-Z]"), "")
            if (w.isEmpty()) return "" to ""

            val primary = StringBuilder(8)
            val alternate = StringBuilder(8)
            var idx = 0

            fun charAt(pos: Int): Char = if (pos in w.indices) w[pos] else '\u0000'
            fun sliceMatch(pos: Int, vararg opts: String): Boolean =
                opts.any { opt -> pos >= 0 && pos + opt.length <= w.length && w.substring(pos, pos + opt.length) == opt }

            fun isVowel(pos: Int): Boolean = charAt(pos) in "AEIOUY"

            fun add(p: String, a: String = p) {
                primary.append(p)
                alternate.append(a)
            }

            if (sliceMatch(0, "GN", "KN", "PN", "WR", "PS")) idx += 1

            while (idx < w.length && (primary.length < 8 || alternate.length < 8)) {
                val ch = w[idx]
                when (ch) {
                    'A', 'E', 'I', 'O', 'U', 'Y' -> {
                        if (idx == 0) add("A")
                        idx++
                    }
                    'B' -> {
                        add("P")
                        idx += if (charAt(idx + 1) == 'B') 2 else 1
                    }
                    'C' -> {
                        when {
                            sliceMatch(idx, "CH") -> {
                                add("X", "K")
                                idx += 2
                            }
                            sliceMatch(idx, "CI", "CE", "CY") -> {
                                add("S")
                                idx += 1
                            }
                            else -> {
                                add("K")
                                idx += if (sliceMatch(idx, "CK", "CC")) 2 else 1
                            }
                        }
                    }
                    'D' -> {
                        if (sliceMatch(idx, "DG")) {
                            add("J")
                            idx += 2
                        } else {
                            add("T")
                            idx += if (charAt(idx + 1) == 'D') 2 else 1
                        }
                    }
                    'F' -> {
                        add("F")
                        idx += if (charAt(idx + 1) == 'F') 2 else 1
                    }
                    'G' -> {
                        when {
                            charAt(idx + 1) == 'H' -> {
                                if (idx > 0 && !isVowel(idx - 1)) {
                                    idx += 2
                                } else {
                                    add("K")
                                    idx += 2
                                }
                            }
                            charAt(idx + 1) == 'N' -> {
                                add("KN", "N")
                                idx += 2
                            }
                            sliceMatch(idx + 1, "E", "I", "Y") -> {
                                add("K", "J")
                                idx += 1
                            }
                            else -> {
                                add("K")
                                idx += if (charAt(idx + 1) == 'G') 2 else 1
                            }
                        }
                    }
                    'H' -> {
                        if (isVowel(idx + 1) && (idx == 0 || !isVowel(idx - 1))) {
                            add("H")
                        }
                        idx++
                    }
                    'J' -> {
                        add("J", "H")
                        idx += if (charAt(idx + 1) == 'J') 2 else 1
                    }
                    'K' -> {
                        add("K")
                        idx += if (charAt(idx + 1) == 'K') 2 else 1
                    }
                    'L' -> {
                        add("L")
                        idx += if (charAt(idx + 1) == 'L') 2 else 1
                    }
                    'M' -> {
                        add("M")
                        idx += if (charAt(idx + 1) == 'M') 2 else 1
                    }
                    'N' -> {
                        add("N")
                        idx += if (charAt(idx + 1) == 'N') 2 else 1
                    }
                    'P' -> {
                        if (charAt(idx + 1) == 'H') {
                            add("F")
                            idx += 2
                        } else {
                            add("P")
                            idx += if (charAt(idx + 1) == 'P') 2 else 1
                        }
                    }
                    'Q' -> {
                        add("K")
                        idx += if (charAt(idx + 1) == 'Q') 2 else 1
                    }
                    'R' -> {
                        add("R")
                        idx += if (charAt(idx + 1) == 'R') 2 else 1
                    }
                    'S' -> {
                        if (sliceMatch(idx, "SH")) {
                            add("X")
                            idx += 2
                        } else {
                            add("S")
                            idx += if (charAt(idx + 1) == 'S') 2 else 1
                        }
                    }
                    'T' -> {
                        when {
                            sliceMatch(idx, "TH") -> {
                                // In Indian brands (Azithral / Azitral), TH often sounds like 0 or T
                                add("0", "T")
                                idx += 2
                            }
                            sliceMatch(idx, "TIA", "TIO") -> {
                                add("X")
                                idx += 2
                            }
                            else -> {
                                add("T")
                                idx += if (charAt(idx + 1) == 'T') 2 else 1
                            }
                        }
                    }
                    'V' -> {
                        add("F", "V")
                        idx += if (charAt(idx + 1) == 'V') 2 else 1
                    }
                    'W' -> {
                        if (isVowel(idx + 1)) add("A", "F")
                        idx++
                    }
                    'X' -> {
                        add("KS")
                        idx += if (charAt(idx + 1) == 'X') 2 else 1
                    }
                    'Z' -> {
                        add("S")
                        idx += if (charAt(idx + 1) == 'Z') 2 else 1
                    }
                    else -> idx++
                }
            }
            return primary.toString().take(8) to alternate.toString().take(8)
        }
    }
}
