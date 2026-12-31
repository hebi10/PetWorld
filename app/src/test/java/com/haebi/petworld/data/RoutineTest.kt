package com.haebi.petworld.data

import com.haebi.petworld.data.room.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class RoutineTest {
    private val pet = PetProfile("abc", "나비", PetSpecies.OTHER, createdAt = 1, updatedAt = 1)
    private val routine = RoutineEntity("walk", pet.id, "산책", "2026-12-21", "09:30", weekdays = 127)
    private val now = Instant.parse("2026-12-21T00:00:00Z")
    private val seoul = ZoneId.of("Asia/Seoul")
    private fun list(r: RoutineEntity = routine, p: PetProfile = pet, events: List<OccurrenceEntity> = emptyList()) =
        upcomingCare(listOf(p), listOf(r), events, now, seoul)

    @Test fun emptyUnsupportedOrHiddenSpeciesNeverLeakSuggestions() {
        assertTrue(suggestionsFor(pet.copy(breed = "토끼")).isEmpty())
        assertTrue(suggestionsFor(pet.copy(speciesDetail = "토끼")).isEmpty())
        val rabbit = pet.copy(species = PetSpecies.SMALL_MAMMAL, speciesDetail = "토끼")
        val options = suggestionsFor(rabbit)
        assertTrue(options.isNotEmpty())
        assertTrue(options.all { it.reviewed && it.reference.startsWith("https://") })
        assertTrue(suggestionsFor(rabbit, options.map { it.key }.toSet()).isEmpty())
        assertTrue(suggestionsFor(rabbit.copy(speciesDetail = "산토끼")).isEmpty())
        assertTrue(suggestionsFor(rabbit.copy(isArchived = true)).isEmpty())
    }

    @Test fun sameNameIsNotIdentityAndNoDefaultAlerts() {
        assertFalse(routine.notify)
        assertFalse(routine.confirmed)
        assertTrue(list(p = pet.copy(id = "different")).isEmpty())
        assertTrue(list(p = pet.copy(isArchived = true)).isEmpty())
        assertTrue(list(routine.copy(paused = true)).isEmpty())
        assertEquals("2026-12-21T09:30", list().first().scheduledAt)
        assertEquals("2026-12-22T09:30", list(routine.copy(weekdays = 2)).first().scheduledAt)
    }

    @Test fun snoozeKeepsKeyAndCompletionAffectsOnlyOneOccurrence() {
        val first = list().first()
        val done = OccurrenceEntity(pet.id, routine.id, first.scheduledAt, "DONE", routine.title)
        assertEquals("2026-12-22T09:30", list(events = listOf(done)).first().scheduledAt)
        assertEquals(first, list(events = listOf(done.copy(petId = "other"))).first())
        val delayed = done.copy(status = "PENDING", snoozeUntil = first.dueAt + 600000)
        assertEquals(first.scheduledAt, list(events = listOf(delayed)).first().scheduledAt)
        assertEquals(delayed.snoozeUntil, list(events = listOf(delayed)).first().dueAt)
        val next = upcomingCare(listOf(pet), listOf(routine),
            listOf(delayed.copy(snoozeUntil = first.dueAt + 86400000)), now.plusSeconds(86400), seoul)
        assertEquals(2, next.count { it.dueAt == first.dueAt + 86400000 })
    }

    @Test fun restoredReminderUsesTheNextUnfinishedOccurrenceAndNeverOptsInAnotherPet() {
        val pending = routine.copy(notify = true, confirmed = false)
        val first = list(pending).first()
        val done = OccurrenceEntity(pet.id, routine.id, first.scheduledAt, "DONE", routine.title)
        val next = nextRestoredReminders(list(pending, events = listOf(done)), now)
        assertEquals(1, next.size)
        assertEquals("2026-12-22T09:30", next.getValue(pet.id to routine.id).scheduledAt)
        assertNull(next["other" to routine.id])
        assertTrue(nextRestoredReminders(list(pending.copy(confirmed = true)), now).isEmpty())
        assertTrue(nextRestoredReminders(list(pending.copy(weekdays = 0)), now.plusSeconds(1800)).isEmpty())
        val delayed = done.copy(status = "PENDING", snoozeUntil = first.dueAt + 600000)
        val waiting = nextRestoredReminders(list(pending, events = listOf(delayed)), now)
        assertEquals(delayed.snoozeUntil, waiting.getValue(pet.id to routine.id).dueAt)
    }

    @Test fun fixedAppointmentsKeepTheirInstantWhenUserTravels() {
        val visit = routine.copy(weekdays = 0, zoneId = "Asia/Seoul")
        assertEquals(list(visit).single().dueAt,
            upcomingCare(listOf(pet), listOf(visit), emptyList(), now, ZoneId.of("UTC")).single().dueAt)
        assertNotEquals(list().first().dueAt,
            upcomingCare(listOf(pet), listOf(routine), emptyList(), now, ZoneId.of("UTC")).first().dueAt)
    }

    @Test fun existingVaccinationDateIsTheOnlyDateSource() {
        val dated = pet.copy(adoptionChecklist = AdoptionChecklist(nextVaccinationDate = LocalDate.parse("2026-12-22")))
        val first = upcomingCare(listOf(dated), emptyList(), emptyList(), now, seoul).single()
        assertFalse(first.routine.notify)
        val updated = dated.copy(adoptionChecklist = AdoptionChecklist(nextVaccinationDate = LocalDate.parse("2026-12-23")))
        val next = upcomingCare(listOf(updated), listOf(first.routine), emptyList(), now, seoul)
        assertEquals("2026-12-23", next.single().scheduledAt.take(10))
        assertTrue(upcomingCare(listOf(pet), listOf(first.routine), emptyList(), now, seoul).isEmpty())
    }
}
