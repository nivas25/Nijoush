package com.nijoush.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.reference.DrugReferenceDatabase
import com.nijoush.app.data.local.reference.DrugReferenceRepositoryImpl
import com.nijoush.app.domain.clinical.MatchDecisionBand
import com.nijoush.app.domain.clinical.MathematicalDrugMatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MathematicalDrugMatcherTest {

    private var refDb: DrugReferenceDatabase? = null
    private lateinit var repo: DrugReferenceRepositoryImpl
    private lateinit var matcher: MathematicalDrugMatcher

    @Before
    fun setup() {
        val dbFile = listOf(
            File("../../data/nijoush_drugs.db"),
            File("../data/nijoush_drugs.db"),
            File("data/nijoush_drugs.db"),
        ).firstOrNull { it.exists() && it.length() > 0L }
        Assume.assumeTrue("Full nijoush_drugs.db not present on host", dbFile != null)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = DrugReferenceDatabase(context = context, explicitDbFile = dbFile)
        refDb = db
        repo = DrugReferenceRepositoryImpl(db)
        matcher = MathematicalDrugMatcher(repo)
    }

    @After
    fun tearDown() {
        refDb?.close()
    }

    @Test
    fun resolvesCoreIndianBrandsWithHighConfidenceAndExactSuffixes() = runTest {
        val telmaAm = matcher.resolve("Telma-AM")
        assertEquals(MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE, telmaAm.band)
        assertNotNull(telmaAm.bestMatch)
        assertTrue(telmaAm.bestScore >= 0.90f)
        assertEquals(2, telmaAm.bestMatch!!.salts.size)
        assertEquals(setOf("telmisartan", "amlodipine"), telmaAm.bestMatch!!.salts.map { it.canonicalSalt }.toSet())

        val thyronorm = matcher.resolve("Thyronorm 50")
        assertEquals(MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE, thyronorm.band)
        assertTrue(thyronorm.bestScore >= 0.90f)

        val panD = matcher.resolve("Pan-D")
        assertEquals(MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE, panD.band)
        assertTrue(panD.bestMatch!!.drug.brandName.contains("Pan-D", ignoreCase = true))

        val augmentin = matcher.resolve("Augmentin 625")
        assertEquals("Augmentin 625 band=${augmentin.band} score=${augmentin.bestScore} top=${augmentin.bestMatch?.drug?.brandName}", MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE, augmentin.band)
        assertTrue(augmentin.bestMatch!!.salts.any { it.canonicalSalt == "amoxicillin" })

        for (q in listOf("Tazloc-40", "Amlong-5", "Pantocid-D", "Ecosprin 75", "Azithral 500")) {
            val res = matcher.resolve(q)
            assertEquals(
                "Query $q expected HIGH_CONFIDENCE but got ${res.band} (${res.bestScore}, best=${res.bestMatch?.drug?.brandName})",
                MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE,
                res.band,
            )
        }
    }

    @Test
    fun hardSuffixGuardrailCapsWrongVariantBelow082() = runTest {
        val telmaAmhCand = repo.searchBrandsWithSalts("Telma-AMH", limit = 5)
            .firstOrNull { it.drug.brandName.contains("AMH", ignoreCase = true) }
        assertNotNull(telmaAmhCand)

        val queryTokens = MathematicalDrugMatcher.decomposeBrandTokens("Telma-AM")
        val scoredWrongVariant = matcher.scoreCandidate(queryTokens, telmaAmhCand!!)
        assertTrue(
            "Telma-AM scored against Telma-AMH must be capped <= 0.82f, was ${scoredWrongVariant.score}",
            scoredWrongVariant.score <= 0.82f && scoredWrongVariant.guardrailCapped,
        )

        val gp1Query = MathematicalDrugMatcher.decomposeBrandTokens("Glycomet-GP1")
        val gp2Cand = repo.searchBrandsWithSalts("Glycomet-GP2", limit = 5)
            .firstOrNull { it.drug.brandName.contains("2", ignoreCase = true) }
        if (gp2Cand != null) {
            val scoredGpMismatch = matcher.scoreCandidate(gp1Query, gp2Cand)
            assertTrue(
                "Glycomet-GP1 against GP2 must be capped <= 0.82f, was ${scoredGpMismatch.score}",
                scoredGpMismatch.score <= 0.82f && scoredGpMismatch.guardrailCapped,
            )
        }
    }

    @Test
    fun phoneticAndOcrTypoToleranceRecoversCandidatesViaJaroWinklerAndDoubleMetaphone() = runTest {
        val ocrTypo = matcher.resolve("Glyc0met GP2")
        assertTrue(ocrTypo.band != MatchDecisionBand.REJECTED_NOISE)
        assertTrue(ocrTypo.topCandidates.any { it.drug.brandName.contains("Glycomet", ignoreCase = true) })

        val phonetic = matcher.resolve("Augmenten 625")
        assertTrue(phonetic.band != MatchDecisionBand.REJECTED_NOISE)
        assertTrue(phonetic.topCandidates.any { it.drug.brandName.contains("Augmentin", ignoreCase = true) })
    }

    @Test
    fun rejectsHallucinatedNonDrugNoiseBelow070() = runTest {
        val garbage = matcher.resolve("banana shampooxyz")
        assertEquals(MatchDecisionBand.REJECTED_NOISE, garbage.band)
        assertNull(garbage.bestMatch)
        assertTrue(garbage.topCandidates.isEmpty())

        val chatter = matcher.resolve("please pass coffee cup")
        assertEquals(MatchDecisionBand.REJECTED_NOISE, chatter.band)
        assertNull(chatter.bestMatch)

        // Wrong first letter ("Tolo 650" vs "Dolo 650") must NOT silently auto-add >= 0.90
        val misheard = matcher.resolve("Tolo 650")
        assertTrue(misheard.band != MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE)
    }
}
