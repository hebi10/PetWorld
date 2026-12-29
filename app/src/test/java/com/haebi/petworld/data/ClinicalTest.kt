package com.haebi.petworld.data

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClinicalTest {
    private val first = Symptom("08:20", "첫 관찰", "2시간", "한 번").row("a", "식욕 변화", "2026-02-01")
    private val second = Symptom("09:30", "다시 관찰", "", "").row("a", "식욕 변화", "2026-02-02")
    private val info = Visit("서울", "관찰 상담", "", "검사 1.2 단위", "", "경과 관찰",
        "2026-02-10", "09:00", listOf(first.id, second.id), emptyList(), "진료")
    private val exam = info.row("a", "상담", "2026-02-02")

    @Test fun oneVisitSupportsMultipleObservationsAndNoDiagnosis() {
        assertEquals(info, exam.visit())
        assertEquals("첫 관찰", first.symptom().note)
        assertEquals("2026-02-10", healthSchedules(exam, true).single().startDate)
        validateClinicalLinks(listOf(first, second, exam))
        assertTrue(healthSchedules(info.copy(followUp = "").row("a", "확인", exam.date), true).isEmpty())
    }

    @Test fun symptomsGroupByObservationDateOnceEvenWhenLinkedToAVisit() {
        val data = listOf(first, second, exam, second, first.copy(petId = "b"))
        val timeline = symptomDays("a", data, null, "2026-02-02")
        assertEquals(listOf("2026-02-02", "2026-02-01"), timeline.keys.toList())
        assertEquals(listOf(second, first), timeline.values.flatten())
        assertEquals(listOf(second), symptomDays("a", data, "2026-02-02", "2026-02-02").values.flatten())
        assertEquals(1, symptomDays("b", data, null, "2026-02-01").size)
    }

    @Test fun historicalTextRemainsIntactAndMeasurementsOnlyCompareMatchingUnitsAndTopics() {
        val value = LabReading("2026-02-01", "검사 A", "1.20", "mg/dL")
        val old = info.copy(subject = "정기 관찰", readings = listOf(value)).row("a", "이전", exam.date)
        val newer = info.copy(subject = "정기 관찰", readings = listOf(
            value.copy(date = exam.date, value = "1.50"), value.copy(value = "20", unit = "U/L")))
            .row("a", "최근", exam.date)
        val other = info.copy(subject = "다른 주제", readings = listOf(value)).row("a", "다른 주제", exam.date)
        val entries = listOf(newer, old, other, old.copy(petId = "b", id = "other"), exam)
        assertEquals("", exam.visit().subject)
        assertEquals(info.tests, old.visit().tests)
        assertEquals(listOf(value), old.visit().readings)
        val series = labSeries(subjectHistory(newer, entries))
        assertEquals(listOf("1.20", "1.50"), series.getValue("검사 A" to "mg/dL").map { it.value })
        assertEquals("20", series.getValue("검사 A" to "U/L").single().value)
        for (bad in listOf("NaN", " ", "1e3", "10mg")) {
            assertTrue(runCatching { value.copy(value = bad) }.isFailure)
        }
        assertTrue(runCatching { value.copy(unit = " ") }.isFailure)
        assertTrue(runCatching { value.copy(date = "2026-02-29") }.isFailure)
    }

    @Test fun chartDatesDoNotInventWeightOrIncludePlannedOrOtherPetsEvents() {
        val rx = Prescription("기록", "2026-02-10", listOf("10:00"), "", exam.id, "2026-02-05T11:00")
            .row("a", "처방", exam.date)
        val plan = Prevention("접종", "", "", "", "예정", "10:00").row("a", "다음", exam.date)
        val done = plan.prevention().copy(status = "실시").row("a", "첫 접종", first.date)
        val events = healthMilestones("a", listOf(exam, rx, done, plan, exam.copy(petId = "b"), first))
        assertEquals(listOf("접종", "진료", "처방 시작", "처방 중단"), events.map { it.label })
        assertEquals("2026-02-05", events.last().day.toString())
        assertEquals(2, events.count { it.entryId == rx.id })
        val cancelled = rx.copy(date = "2026-02-08")
        assertEquals(listOf("시작 전 취소"), healthMilestones("a", listOf(cancelled)).map { it.label })
    }

    @Test fun linksCannotCrossProfilesOrPointToTheFutureOrCycle() {
        for (invalid in listOf(first.copy(petId = "b"), first.copy(date = "2026-02-03"))) {
            assertTrue(runCatching { validateClinicalLinks(listOf(invalid, second, exam)) }.isFailure)
        }
        val loop = info.copy(links = listOf(exam.id)).row("a", "재진", exam.date)
        val cycle = info.copy(links = listOf(loop.id)).row("a", "이전 진료", exam.date, exam)
        assertTrue(runCatching { validateClinicalLinks(listOf(loop, cycle)) }.isFailure)
        assertTrue(runCatching { validateClinicalLinks(listOf(exam)) }.isFailure)
    }
}
