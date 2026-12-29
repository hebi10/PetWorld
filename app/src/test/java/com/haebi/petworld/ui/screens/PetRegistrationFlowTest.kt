package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.room.RoutineEntity
import java.time.LocalDate
import org.junit.Assert.assertFalse
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.PetSpecies
import com.haebi.petworld.data.RoutineState
import com.haebi.petworld.data.room.HiddenSuggestionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PetRegistrationFlowTest {
    private val rabbit = PetProfile(
        id = "rabbit", name = "나비", species = PetSpecies.SMALL_MAMMAL, speciesDetail = "토끼",
        createdAt = 1L, updatedAt = 1L,
    )

    @Test fun allGroupsAreAvailableAndOtherRequiresAnExplicitChoice() {
        assertEquals(9, registrationSpecies.size)
        assertEquals(PetSpecies.entries.toSet(), registrationSpecies.toSet())
        assertEquals(PetSpecies.OTHER, registrationSpecies.last())
        assertNotNull(profileSpeciesError(null, "", custom = false))
        registrationSpecies.forEach { group ->
            assertNull(profileSpeciesError(group, "", custom = false))
        }
    }

    @Test fun aBlankCustomDetailIsDifferentFromAnUnknownDetail() {
        assertNotNull(profileSpeciesError(PetSpecies.OTHER, "  ", custom = true))
        assertNull(profileSpeciesError(PetSpecies.OTHER, "  ", custom = false))
        assertNull(profileSpeciesError(PetSpecies.OTHER, "  소라게  ", custom = true))
    }

    @Test fun firstCareActionUsesTheSchedulesVisibleToTheSelectedPets() {
        val date = LocalDate.of(2026, 12, 22)
        val oldVaccine = RoutineEntity(
            "vaccine:rabbit", rabbit.id, "예방접종", date.toString(), "09:00",
            paused = true, source = "vaccine",
        )
        val other = rabbit.copy(id = "another")
        val plan = RoutineEntity("walk", other.id, "산책", date.toString(), "11:00")
        val pets = listOf(rabbit, other)
        val rows = listOf(oldVaccine, plan)
        assertFalse(hasCareSchedules(pets, rabbit.id, rows))
        assertTrue(hasCareSchedules(pets, other.id, rows))
        assertTrue(hasCareSchedules(pets, null, rows))
        val scheduled = rabbit.copy(adoptionChecklist = AdoptionChecklist(nextVaccinationDate = date))
        assertTrue(hasCareSchedules(listOf(scheduled), rabbit.id, emptyList()))
    }

    @Test fun proposalsDoNotSelectOrSaveThemselves() {
        val state = RoutineState(ready = true)
        val offered = state.suggestions(rabbit)
        assertEquals(3, offered.size)
        assertEquals(emptyList<String>(), state.selectedSuggestions(rabbit, emptyList())?.map { it.key })
        assertEquals(offered, state.selectedSuggestions(rabbit, offered.map { it.key }))
        assertTrue(state.rows.isEmpty())
    }

    @Test fun changedOrHiddenChoicesCannotTurnIntoAPartialOrManualSchedule() {
        val state = RoutineState(ready = true)
        val keys = state.suggestions(rabbit).map { it.key }
        val hidden = state.copy(hidden = listOf(HiddenSuggestionEntity(rabbit.id, keys.first())))
        assertNull(hidden.selectedSuggestions(rabbit, keys))
        assertNull(state.selectedSuggestions(rabbit.copy(speciesDetail = "햄스터"), keys))
        assertEquals(keys, hidden.selectedSuggestions(rabbit.copy(id = "other"), keys)?.map { it.key })
    }
}
