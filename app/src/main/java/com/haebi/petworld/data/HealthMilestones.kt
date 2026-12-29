package com.haebi.petworld.data

import com.haebi.petworld.data.room.HealthEntryEntity
import java.time.LocalDate

internal data class Milestone(val day: LocalDate, val entryId: String, val label: String, val title: String)

internal fun healthMilestones(petId: String, rows: List<HealthEntryEntity>): List<Milestone> {
    val events = mutableListOf<Milestone>()
    for (row in rows) {
        if (row.petId != petId) continue
        fun event(label: String, day: String = row.date) {
            events.add(Milestone(LocalDate.parse(day), row.id, label, row.title))
        }
        when (row.kind) {
            PREVENTION -> row.prevention().run { if (status == "실시") event(category) }
            VISIT -> event(row.visit().category)
            MEDICINE -> {
                val stopped = row.prescription().stopped
                if (stopped.isNotEmpty() && stopped.take(10) < row.date) {
                    event("시작 전 취소", stopped.take(10))
                } else {
                    event("처방 시작")
                    if (stopped.isNotEmpty()) event("처방 중단", stopped.take(10))
                }
            }
        }
    }
    return events.sortedWith(compareBy({ it.day }, { it.label }, { it.title }))
}
