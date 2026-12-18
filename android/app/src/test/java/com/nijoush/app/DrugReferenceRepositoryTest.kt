package com.nijoush.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.reference.DrugReferenceDatabase
import com.nijoush.app.data.local.reference.DrugReferenceRepositoryImpl
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class DrugReferenceRepositoryTest {

    private var refDb: DrugReferenceDatabase? = null
    private lateinit var repo: DrugReferenceRepositoryImpl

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
    }

    @After
    fun tearDown() {
        refDb?.close()
    }

    @Test
    fun resolvesTelmaAm2SaltAheadOfAmhAndVerifiesSaltsAndCdscoBans() = runTest {
        val meta = repo.getMetadata()
        assertEquals("2026.12.17-full", meta["db_version"])
        assertTrue((meta["drugs_count"]?.toIntOrNull() ?: 0) >= 254012)

        // Telma-AM must resolve to 2-salt Telma-AM (NOT 3-salt Telma-AMH)
        val telmaAm = repo.resolveBrandBestMatch("Telma-AM")
        assertNotNull(telmaAm)
        assertEquals(2, telmaAm!!.salts.size)
        assertEquals(setOf("telmisartan", "amlodipine"), telmaAm.salts.map { it.canonicalSalt }.toSet())

        // Thyronorm 50 -> 50 mcg = 0.05 mg
        val thyronorm = repo.resolveBrandBestMatch("Thyronorm 50")
        assertNotNull(thyronorm)
        assertEquals("levothyroxine", thyronorm!!.salts.first().canonicalSalt)
        assertEquals(0.05, thyronorm.salts.first().mgEquivalent ?: 0.0, 1e-6)

        // Combiflam -> Ibuprofen 400 + Paracetamol 325
        val combiflam = repo.resolveBrandBestMatch("Combiflam")
        assertNotNull(combiflam)
        assertEquals(setOf("ibuprofen", "paracetamol"), combiflam!!.salts.map { it.canonicalSalt }.toSet())

        // Augmentin 625 -> Amoxicillin 500 + Clavulanic Acid 125
        val augmentin = repo.resolveBrandBestMatch("Augmentin 625")
        assertNotNull(augmentin)
        assertEquals(setOf("amoxicillin", "clavulanic acid"), augmentin!!.salts.map { it.canonicalSalt }.toSet())

        // Tazloc-40, Amlong-5, Pan-D
        assertNotNull(repo.resolveBrandBestMatch("Tazloc-40"))
        assertNotNull(repo.resolveBrandBestMatch("Amlong-5"))
        assertNotNull(repo.resolveBrandBestMatch("Pan-D"))

        // CDSCO banned FDC check (Nimesulide + Paracetamol)
        val ban = repo.checkCdscoBan(listOf("nimesulide", "paracetamol"))
        assertNotNull(ban)
        assertEquals("S.O. 2394(E)", ban!!.gazetteRef)
    }
}
