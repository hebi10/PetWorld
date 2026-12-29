package com.haebi.petworld.data

import com.haebi.petworld.data.room.HealthEntryEntity
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal data class HealthTask(val entry: HealthEntryEntity, val at: LocalDateTime, val label: String)

// The book owns these tasks. Notification consent affects delivery only.
internal fun healthAgenda(books: List<HealthState>, now: LocalDateTime): List<HealthTask> {
    val today = now.toLocalDate().toString()
    val result = mutableListOf<HealthTask>()
    for (book in books) {
        if (!book.ready || book.failed) continue
        val own = book.entries.filter { it.petId == book.petId }
        val logged = own.filter { it.kind == DOSE }.mapTo(hashSetOf()) { it.id }
        for (row in own) when (row.kind) {
            PREVENTION -> row.prevention().let { info ->
                if (info.status == "예정") {
                    val label = if (row.date < today) "${info.category} · 실시 여부 확인" else info.category
                    result.add(HealthTask(row, LocalDateTime.parse("${row.date}T${info.time}"), label))
                }
            }
            VISIT -> row.visit().let { info ->
                if (info.followUp >= today) {
                    result.add(HealthTask(row, LocalDateTime.parse("${info.followUp}T${info.time}"), "재진"))
                }
            }
            MEDICINE -> {
                val rx = row.prescription()
                if (rx.end < today || rx.stopped.isNotEmpty()) continue
                var prior = 0
                var last: String? = null
                val first = java.time.LocalDate.parse(row.date)
                val end = minOf(now.toLocalDate(), java.time.LocalDate.parse(rx.end))
                for (day in 0L..ChronoUnit.DAYS.between(first, end)) {
                    val date = first.plusDays(day).toString()
                    for (time in rx.times) {
                        val slot = "${date}T$time"
                        if (doseKey(row.id, slot) in logged) continue
                        if (date < today) {
                            prior++
                            last = slot
                        } else {
                            val at = LocalDateTime.parse(slot)
                            result.add(HealthTask(row, at, if (at <= now) "투약 · 미확인" else "투약 · 예정"))
                        }
                    }
                }
                last?.let { result.add(HealthTask(row, LocalDateTime.parse(it), "지난 투약 · 미확인 ${prior}회")) }
                val length = ChronoUnit.DAYS.between(first, java.time.LocalDate.parse(rx.end))
                val tomorrow = maxOf(0L, ChronoUnit.DAYS.between(first, now.toLocalDate()) + 1)
                for (day in tomorrow..length) {
                    val date = first.plusDays(day)
                    val time = rx.times.firstOrNull { doseKey(row.id, "${date}T$it") !in logged } ?: continue
                    result.add(HealthTask(row, LocalDateTime.parse("${date}T$time"), "투약 · 예정"))
                    break
                }
            }
        }
    }
    return result.sortedBy { it.at }
}
