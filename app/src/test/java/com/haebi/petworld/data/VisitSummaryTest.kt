package com.haebi.petworld.data

import com.haebi.petworld.data.room.RoutineEntity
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
    @Test fun allPetsIncludeUnconfirmedDosesAndSeparateVaccinesEvenWithoutAlerts() {
        val first = Prevention("접종", "", "", "", "예정", "14:00").row("a", "접종 A", date.toString())
        val second = first.copy(id = "second", title = "접종 B")
        val rx = Prescription("메모", date.toString(), listOf("08:00", "22:00"), "", "")
            .row("b", "처방", date.toString())
        val a = HealthState("a", listOf(first, second), ready = true)
        val b = HealthState("b", listOf(rx), ready = true)
        val agenda = healthAgenda(listOf(a, b), created)
        assertEquals(listOf("b", "a", "a", "b"), agenda.map { it.entry.petId })
        assertEquals("미확인", agenda.first().label.substringAfterLast(" · "))
        assertEquals(2, healthAgenda(listOf(a), created).size)
        val done = doseRow(rx, "2026-01-31T08:00", "건너뜀", "", "", "")
        assertEquals("22:00", healthAgenda(listOf(b.copy(entries = listOf(rx, done))), created)
            .single().at.toLocalTime().toString())
        assertTrue(healthAgenda(listOf(a.copy(entries = listOf(rx))), created).isEmpty())
    }

    @Test fun hospitalAppointmentsRequireExplicitInclusionAndBelongToThisPet() {
        val row = RoutineEntity("r", pet.id, "예약 원본", "2026-02-01", "11:00", zoneId = "UTC")
        val appointments = listOf(row, row.copy(petId = "b", title = "다른 동물"), row.copy(zoneId = null, title = "산책"))
            .map { CareDue(it, "2026-02-01T11:00", date.plusDays(1).atTime(11, 0)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), null) }
        fun report(parts: Set<ReportPart>) = visitSummary(pet, emptyList(), emptyList(),
            scope.copy(parts = parts), created, appointments).lines.joinToString()
        assertFalse(report(setOf(ReportPart.UPCOMING)).contains("예약 원본"))
        val shown = report(setOf(ReportPart.BOOKINGS))
        assertTrue(shown.contains("예약 원본"))
        assertFalse(shown.contains("다른 동물") || shown.contains("산책"))
    }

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

    @Test fun coverUsesOnlyChosenSourcesAndKeepsOldReactionsOptIn() {
        val allergy = Visit("", "이전", "보호자 확인", "", "제외할 처방", "경과 관찰", "", "10:00",
            emptyList(), emptyList(), "알레르기").row("a", "오래된 알레르기", "2025-01-01")
        val other = allergy.copy(id = "other", petId = "b", title = "다른 아이")
        val rx = Prescription("원문", date.toString(), listOf("09:00", "22:00"), "가족", "")
            .row("a", "현재 처방", date.toString())
        val entries = listOf(allergy, other, rx)
        val plain = visitSummary(pet, emptyList(), entries, scope, created)
        assertFalse(plain.printable.joinToString().contains("오래된 알레르기"))
        val picked = scope.copy(purpose = "기록 상담", important = setOf(allergy.id))
        val result = visitSummary(pet, emptyList(), entries, picked, created)
        val front = result.printable.takeWhile { it != DETAIL_HEADING }.joinToString()
        assertTrue(front.contains("기록 상담") && front.contains("오래된 알레르기"))
        assertTrue(front.contains("현재 처방") && front.contains("미확인 1회"))
        assertFalse(front.contains("가족"))
        assertEquals(1, result.sources.count { it.id == allergy.id })
        assertEquals(1, result.printable.count { it == DETAIL_HEADING })
        assertTrue(runCatching { visitSummary(pet, emptyList(), entries,
            picked.copy(important = setOf(other.id)), created) }.isFailure)
        val limited = visitSummary(pet, emptyList(), entries, picked.copy(parts = setOf(ReportPart.CLINIC)), created)
        assertFalse(limited.printable.joinToString().contains("제외할 처방"))
        assertFalse(limited.printable.joinToString().contains("현재 처방"))
        assertTrue(runCatching { visitSummary(pet, emptyList(), entries,
            picked.copy(parts = setOf(ReportPart.WEIGHT)), created) }.isFailure)
    }

    @Test fun expiredPrescriptionsAndSameDayObservationsAreCountedInCorrectOrder() {
        val rx = Prescription("메모", "2026-01-30", listOf("11:00", "22:00"), "", "")
            .row("a", "종료한 처방", "2026-01-30")
        val morning = Symptom("09:00", "", "", "").row("a", "아침", date.toString()).copy(id = "z")
        val evening = Symptom("17:00", "", "", "").row("a", "저녁", date.toString()).copy(id = "a")
        val summary = visitSummary(pet, emptyList(), listOf(rx, evening, morning), scope, created)
        assertTrue(summary.cover.any { "현재 처방 0건 · 기간 내 미확인 2회" in it })
        assertTrue(summary.cover.any { "저녁" in it })
        assertFalse(summary.cover.any { "아침" in it })
    }

    @Test fun oldVisitTitlesStayPrivateAndAppointmentsDoNotPointBackInTime() {
        val info = Visit("", "", "", "", "", "경과 관찰", "2026-02-02", "09:00",
            emptyList(), emptyList(), "약물 반응")
        val privateVisit = info.row("a", "이전 약 이름", "2025-12-31")
        val before = Prevention("검진", "", "", "", "예정", "10:00").row("a", "오전 검진", date.toString())
        val summary = visitSummary(pet, emptyList(), listOf(privateVisit, before), scope, created)
        assertTrue(summary.cover.any { "2026-02-02 09:00 · 재진" in it })
        assertFalse(summary.printable.any { "이전 약 이름" in it })
        assertFalse(privateVisit in summary.sources)
        val selected = visitSummary(pet, emptyList(), listOf(privateVisit), scope.copy(important = setOf(privateVisit.id)), created)
        assertTrue(privateVisit in selected.sources)
    }

    @Test fun aReadingFollowsItsOwnDayWithoutImportingAnOlderVisit() {
        val reading = LabReading("2026-01-23", "항목", "5.0", "U/L")
        val info = Visit("이전 병원", "", "", "", "", "종료", "", "09:00",
            emptyList(), emptyList(), "진료", readings = listOf(reading))
        val row = info.row("a", "이전 방문", "2025-12-31")
        val report = visitSummary(pet, emptyList(), listOf(row), scope, created)
        assertTrue(report.lines.any { reading.label() in it })
        assertFalse(report.printable.any { "이전 방문" in it || "이전 병원" in it })
        assertTrue(report.sources.isEmpty())
    }

    @Test fun tomorrowMedicationIsShownWithoutTurningItIntoTodaysTask() {
        val plan = Prescription("기록", "2026-02-03", listOf("08:00", "16:00"), "", "")
            .row("a", "약", "2026-02-01")
        val tasks = healthAgenda(listOf(HealthState("a", listOf(plan), ready = true)), created)
        assertEquals("2026-02-01T08:00", tasks.single().at.toString())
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
