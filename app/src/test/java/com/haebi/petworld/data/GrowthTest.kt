package com.haebi.petworld.data

import com.haebi.petworld.data.room.HealthEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GrowthTest {
    private val pet = PetProfile(
        id = "a", name = "나비", species = PetSpecies.CAT, createdAt = 1L, updatedAt = 1L,
    )
    private val anchor = LocalDate.of(2024, 3, 31)
    private fun row(detail: String) = HealthEntryEntity(
        id = "growth:a", petId = "a", kind = "GROWTH", title = "성장 정보",
        date = anchor.toString(), detail = detail,
    )

    @Test fun exactAgeUsesTheObservationDayAndCalendarAnniversaries() {
        val born = pet.copy(birthday = "2024-01-31")
        assertEquals("나이 미상", growthAge(born, null, LocalDate.of(2024, 1, 30)))
        assertEquals("생후 4일", growthAge(born, null, LocalDate.of(2024, 2, 4)))
        assertEquals("생후 2주", growthAge(born, null, LocalDate.of(2024, 2, 14)))
        assertEquals("생후 1개월", growthAge(born, null, LocalDate.of(2024, 2, 29)))
        assertEquals("생후 2개월", growthAge(born, null, anchor))
        assertEquals("생후 11개월", growthAge(born, null, LocalDate.of(2025, 1, 30)))
        assertEquals("만 1세", growthAge(born, null, LocalDate.of(2025, 1, 31)))
        assertEquals("만 1세", growthAge(pet.copy(birthday = "2024-02-29"), null, LocalDate.of(2025, 2, 28)))
    }

    @Test fun monthEstimateDoesNotSubstituteAdoptionForBirthOrOverrideExactAge() {
        val facts = GrowthFacts(anchor, anchor.minusDays(2), 2, "M")
        val saved = facts.toRow(pet.id)
        assertEquals(facts, growthFacts(saved))
        assertEquals("약 2개월", growthAge(pet, saved, anchor))
        assertEquals("약 3개월", growthAge(pet, saved, anchor.plusMonths(1)))
        assertEquals("약 1개월", growthAge(pet, saved, anchor.minusMonths(1)))
        assertEquals("나이 미상", growthAge(pet, saved, anchor.minusMonths(3)))
        assertEquals("생후 2주", growthAge(pet.copy(birthday = "2024-03-17"), saved, anchor))
    }

    @Test fun weekAndYearEstimatesHonorOriginalPrecisionAndOwner() {
        val estimate = row("""{"age":8,"unit":"W"}""")
        assertEquals("약 9주", growthAge(pet, estimate, anchor.plusDays(7)))
        assertEquals("나이 미상", growthAge(pet.copy(id = "b"), estimate, anchor))
        assertEquals("약 5세", growthAge(pet, row("""{"age":4,"unit":"Y"}"""), anchor.plusMonths(15)))
    }

    @Test fun unansweredClinicQuestionsSurviveWithoutInventingDates() {
        val pending = GrowthFacts(anchor, null, null, null, askClinic = true)
        assertEquals(pending, growthFacts(pending.toRow("a")))
        assertEquals("나이 미상", growthAge(pet, pending.toRow("a"), anchor))
        assertTrue(!growthFacts(row("{}")).askClinic)
        assertTrue(runCatching { growthFacts(row("""{"askClinic":"true"}""")) }.isFailure)
    }

    @Test fun legacyAndUnknownAgesStayUnspecified() {
        val onlyAdoption = row("""{"adopted":"2024-03-31"}""")
        assertEquals("나이 미상", growthAge(pet, onlyAdoption, anchor))
        assertEquals("약 0세 (등록 시점)", growthAge(pet.copy(estimatedAgeYears = 0), onlyAdoption, anchor.plusYears(1)))
    }

    @Test fun inconsistentOrInvalidGrowthRecordsAreRejected() {
        val good = row("""{"age":3,"unit":"M"}""")
        validateGrowth(good)
        listOf(
            row("""{"age":-1,"unit":"M"}"""), row("""{"age":"2","unit":"W"}"""),
            row("""{"age":3,"unit":"days"}"""), row("""{"unit":"M"}"""), row("""{"age":1}"""),
            row("""{"adopted":"2024-02-31"}"""), good.copy(id = "growth:b"),
            good.copy(date = "invalid"), good.copy(photoFile = "invalid.jpg"),
        ).forEach { candidate -> assertTrue(runCatching { validateGrowth(candidate) }.isFailure) }
    }
}
