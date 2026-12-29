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
