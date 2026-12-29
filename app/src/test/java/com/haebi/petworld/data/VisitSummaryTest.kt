package com.haebi.petworld.data

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VisitSummaryTest {
    private val pet = PetProfile(id = "a", name = "나비", species = PetSpecies.CAT, createdAt = 1, updatedAt = 1)
    private val date = LocalDate.parse("2026-01-31")
    private val created = date.atTime(21, 0)
    private val scope = ReportScope(date.minusDays(29), date, ReportPart.entries.toSet())
    private fun record(whenAt: LocalDate, amount: String, unit: WeightUnit) =
        CareDraft(petId = "a", type = CareType.WEIGHT,
            occurredAt = whenAt.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            timezoneId = "UTC", amount = amount, weightUnit = unit).toEntity(now = 1800000000000L)

    @Test fun onePetInclusiveDatesMixedUnitsSparseDaysAndNoAttachmentNames() {
        val first = record(date.minusDays(29), "900", WeightUnit.G)
        val last = record(date, "1.1", WeightUnit.KG)
        val outside = record(date.minusDays(30), "422", WeightUnit.G)
        val other = record(date, "750", WeightUnit.G).copy(petId = "b")
        val symptom = Symptom("09:30", "낮에 관찰", "", "").row("a", "물 마시는 모습", date.toString())
        val secret = symptom.copy(petId = "b", title = "다른 아이")
        val report = visitSummary(pet, listOf(other, last, outside, first),
            listOf(symptom.copy(photoFile = "pet_private.jpg"), secret), scope, created)
        val body = report.lines.joinToString()
        assertTrue(body.contains("+200g"))
        assertTrue(body.contains("미기록 28일"))
        assertTrue(body.contains("낮에 관찰"))
        for (value in listOf("422g", "750g", "pet_private", "다른 아이")) assertFalse(body.contains(value))
        assertEquals(2, report.records.size)
    }

    @Test fun upcomingOriginalsMatchOnlyTheTenAppointmentsShownInTheSummary() {
        val appointment = Prevention("검진", "", "", "", "예정", "10:00")
        val future = (1L..11L).map { offset ->
            appointment.row(pet.id, "예약-$offset", date.plusDays(offset).toString())
        }
        val summary = visitSummary(pet, emptyList(), future.reversed(), scope, created)
        assertEquals(future.take(10), summary.sources)
        assertEquals(future.take(10).map { it.date }, summary.lines.filter { "예약-" in it }.map { it.take(10) })
        val withoutUpcoming = scope.copy(parts = setOf(ReportPart.PREVENT))
        assertTrue(visitSummary(pet, emptyList(), future, withoutUpcoming, created).sources.isEmpty())
    }

    @Test fun periodInProgressHasPreviousPrescriptionButNotOtherSectionsOrFutureDoses() {
        val rx = Prescription("병원 지시 메모", "2026-02-05", listOf("07:00", "20:00"), "보호자", "")
            .row("a", "약 A", "2026-01-01")
        val done = doseRow(rx, "2026-01-31T07:00", "실시", "2026-01-31T07:12", "보호자", "")
        val symptom = Symptom("12:00", "제외", "", "").row("a", "제외", date.toString())
        val only = ReportScope(date, date, setOf(ReportPart.MEDS))
        val result = visitSummary(pet, emptyList(), listOf(rx, done, symptom), only, created).lines.joinToString()
        assertTrue(result.contains("약 A"))
        assertTrue(result.contains("07:12"))
        assertTrue(result.contains("미확인 1회"))
        assertFalse(result.contains("제외"))
        assertFalse(result.contains("보호자"))
        assertTrue(runCatching { ReportScope(date, date.minusDays(1), only.parts) }.isFailure)
    }
}
