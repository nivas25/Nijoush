package com.nijoush.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nijoush.app.data.local.patient.PatientDatabase
import com.nijoush.app.data.local.patient.PatientRepositoryImpl
import com.nijoush.app.ui.screens.module1.CustomAllergyDraft
import com.nijoush.app.ui.screens.module1.HubFilter
import com.nijoush.app.ui.screens.module1.Module1ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class Module1ViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var db: PatientDatabase
    private lateinit var repo: PatientRepositoryImpl
    private lateinit var viewModel: Module1ViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PatientDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor { it.run() }
            .setQueryExecutor { it.run() }
            .build()
        repo = PatientRepositoryImpl(db)
        viewModel = Module1ViewModel(repo)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun endToEndNewPatientSavePersistsCustomAllergiesCkdEgfrConditionsAndUpdatesHub() = runTest {
        val loadedState = withTimeout(5_000L) {
            viewModel.uiState.first { !it.isLoading }
        }
        assertEquals(1, loadedState.patients.size)
        assertEquals("Ramesh K.", loadedState.patients.single().patient.fullNameOrAlias)

        var savedId: String? = null
        viewModel.saveNewPatient(
            fullNameOrAlias = "Kaveriamma N.",
            bedOrUhid = "Bed-19",
            ageText = "71",
            sexCode = "F",
            selectedAllergies = listOf(
                CustomAllergyDraft("Penicillin"),
                CustomAllergyDraft("Fluoroquinolones", "Angioedema"),
            ),
            hasCkd = true,
            egfrText = "39",
            hasLiverDisease = false,
            isPregnant = false,
            otherConditions = listOf("Diabetes", "Hypothyroidism"),
            allowSoftDuplicate = false,
            onSaved = { savedId = it.patientId },
        )

        withTimeout(5_000L) {
            while (savedId == null) {
                delay(20L)
            }
        }
        assertNotNull(savedId)

        // Verify persisted in Room patients.db via direct re-query
        val reloaded = repo.getPatientWithDetails(savedId!!)
        assertNotNull(reloaded)
        assertEquals("Kaveriamma N.", reloaded!!.patient.fullNameOrAlias)
        assertEquals("Bed-19", reloaded.patient.bedOrUhid)
        assertEquals(71, reloaded.patient.ageYears)
        assertEquals(39.0, reloaded.patient.egfrValue ?: 0.0, 1e-6)
        assertFalse(reloaded.patient.isPregnant)

        assertEquals(2, reloaded.allergies.size)
        assertTrue(reloaded.allergies.any { it.substanceOrClass == "Fluoroquinolones" && it.reactionDescription == "Angioedema" })

        assertEquals(3, reloaded.conditions.size) // CKD + Diabetes + Hypothyroidism
        assertTrue(reloaded.conditions.any { it.conditionCodeOrName == "CKD" })
        assertTrue(reloaded.conditions.any { it.conditionCodeOrName == "Diabetes" })
        assertTrue(reloaded.conditions.any { it.conditionCodeOrName == "Hypothyroidism" })

        // Verify PatientHub state & counts updated
        val state = viewModel.uiState.value
        assertEquals(2, state.patients.size)
        assertTrue(state.patients.any { it.patient.fullNameOrAlias == "Kaveriamma N." })

        // Verify search query & filter
        viewModel.onSearchQueryChange("Kaveri")
        viewModel.onFilterSelect(HubFilter.ALERTS)
        assertEquals("Kaveri", viewModel.uiState.value.searchQuery)
        assertEquals(HubFilter.ALERTS, viewModel.uiState.value.selectedFilter)

        // Verify duplicate detection triggers on matching Bed-19
        viewModel.checkInlineDuplicate(bedOrUhid = "Bed-19", nameOrAlias = "Other", ageText = "50", sexCode = "M")
        assertNotNull(viewModel.uiState.value.duplicateMatch)
        assertTrue(viewModel.uiState.value.isHardDuplicate)
    }
}
