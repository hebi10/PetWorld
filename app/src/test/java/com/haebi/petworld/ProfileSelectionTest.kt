package com.haebi.petworld

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.BirthMode
import com.haebi.petworld.data.CareRepository
import com.haebi.petworld.data.NeuterStatus
import com.haebi.petworld.data.PetDraft
import com.haebi.petworld.data.PetRepository
import com.haebi.petworld.data.PetSex
import com.haebi.petworld.data.PetSpecies
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.chooseActivePet
import com.haebi.petworld.data.room.PetWorldDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfileSelectionTest {
    @Test fun editingArchivedProfileKeepsTheActivePet() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val pets = PetRepository(context, database)
        val preferences = ThemePreferences(context)
        val model = withContext(Dispatchers.Default) {
            MainViewModel(context, preferences, pets, CareRepository(context, database))
        }
        try {
            pets.save(draft("A"))
            val active = pets.save(draft("B"))
            val archived = pets.save(draft("C"))
            pets.setArchived(archived.id, true)
            preferences.selectPet(active.id)

            val updated = withTimeout(20_000L) { model.savePet(draft("C edited", archived.id)) }.getOrThrow()

            assertTrue(updated.isArchived)
            assertEquals("C edited", updated.name)
            val selected = preferences.selectedPetId.first()
            assertEquals(active.id, selected)
            assertEquals(active.id, chooseActivePet(pets.profiles.value, selected)?.id)
        } finally {
            model.viewModelScope.cancel()
            preferences.selectPet(null)
            database.close()
        }
    }

    private fun draft(name: String, id: String? = null) = PetDraft(
        id = id,
        name = name,
        species = PetSpecies.CAT,
        breed = "",
        birthMode = BirthMode.UNKNOWN,
        birthday = null,
        estimatedAgeYears = "",
        sex = PetSex.UNKNOWN,
        neuterStatus = NeuterStatus.UNKNOWN,
        notes = "",
    )
}
