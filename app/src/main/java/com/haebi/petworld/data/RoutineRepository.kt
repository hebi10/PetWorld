package com.haebi.petworld.data

import androidx.room.withTransaction
import com.haebi.petworld.data.backup.PetWorldMutationGate
import com.haebi.petworld.data.room.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.withLock

internal data class HealthReminderState(
    val enabled: Boolean = false, val time: String? = null, val needsConsent: Boolean = false,
)

internal data class RoutineState(
    val rows: List<RoutineEntity> = emptyList(),
    val events: List<OccurrenceEntity> = emptyList(),
    val hidden: List<HiddenSuggestionEntity> = emptyList(),
    val ready: Boolean = false,
    val failed: Boolean = false,
) {
    fun healthReminder(matches: (RoutineEntity) -> Boolean): HealthReminderState? {
        if (!ready || failed) return null
        val active = rows.filter { !it.paused && matches(it) }
        return HealthReminderState(active.any { it.notify && it.confirmed }, active.firstOrNull()?.time,
            active.any { it.notify && !it.confirmed })
    }

    fun suggestions(pet: PetProfile) = suggestionsFor(pet,
        (hidden.filter { it.petId == pet.id }.map { it.source } +
            rows.filter { it.petId == pet.id }.mapNotNull { it.source }).toSet())
}

internal sealed interface RoutineChange {
    data class Save(val rows: List<RoutineEntity>) : RoutineChange
    data class Reconfirm(val row: RoutineEntity) : RoutineChange
    data class Mark(val event: OccurrenceEntity) : RoutineChange
    data class Hide(val petId: String, val source: String?) : RoutineChange
}

internal class RoutineRepository(private val db: PetWorldDatabase) {
    private val dao = db.routineDao()
    val state = combine(dao.watchRoutines(), dao.watchOccurrences(), dao.watchHidden()) { rows, events, hidden ->
        RoutineState(rows, events, hidden, ready = true)
    }

    private suspend fun active(id: String) = db.petDao().find(id)?.takeUnless { it.isArchived }?.toDomain()
        ?: error("활성 프로필을 확인해 주세요.")

    suspend fun apply(change: RoutineChange) = PetWorldMutationGate.mutex.withLock {
        db.withTransaction {
            when (change) {
                is RoutineChange.Save -> save(change.rows)
                is RoutineChange.Reconfirm -> {
                    val row = change.row
                    val pet = active(row.petId)
                    val current = dao.routines()
                    require(row in current && row.notify && !row.confirmed && !row.paused)
                    require(row in schedulesFor(pet, current))
                    if (row.isHealthAlarm()) {
                        val entry = requireNotNull(db.healthDao().forPet(pet.id).find { row.id.startsWith(it.alarmPrefix()) })
                        require(row.copy(confirmed = true) in healthSchedules(entry, true))
                    }
                    dao.putRoutine(row.copy(confirmed = true))
                }
                is RoutineChange.Hide -> {
                    active(change.petId)
                    if (change.source == null) dao.reveal(change.petId)
                    else dao.hide(HiddenSuggestionEntity(change.petId, change.source))
                }
                is RoutineChange.Mark -> {
                    val event = change.event
                    require(!event.routineId.startsWith("health:"))
                    val pet = active(event.petId)
                    val routines = dao.routines()
                    val old = dao.occurrences().firstOrNull {
                        it.petId == event.petId && it.routineId == event.routineId && it.scheduledAt == event.scheduledAt
                    }
                    val schedule = schedulesFor(pet, routines).firstOrNull { it.id == event.routineId }
                    require(old != null || schedule != null && !schedule.paused)
                    if (old != null && old.status != "PENDING" && event.status != "PENDING") {
                        require(old.status == event.status) { "이미 처리한 일정이에요." }
                        return@withTransaction
                    }
                    validateRoutineData(listOf(pet.toEntity()), routines.filter { it.petId == pet.id },
                        listOf(event), emptyList())
                    dao.putOccurrence(event.copy(
                        notifiedAt = if (event.snoozeUntil != null) null else old?.notifiedAt,
                        title = old?.title ?: schedule!!.title,
                    ))
                }
            }
        }
    }

    private suspend fun save(rows: List<RoutineEntity>) {
        require(rows.isNotEmpty() && rows.map { it.petId }.distinct().size == 1)
        val pet = active(rows.first().petId)
        val existing = dao.routines().associateBy { it.id }.toMutableMap()
        for (row in rows) {
            row.checked()
            val previous = existing[row.id]
            require(previous == null || previous.petId == pet.id && previous.source == row.source)
            if (row.source == "vaccine") {
                require(row.startDate == pet.adoptionChecklist.nextVaccinationDate.toString()) { "접종일을 다시 확인해 주세요." }
            } else if (row.source != null && !row.paused) {
                require(suggestionsFor(pet).any { it.key == row.source }) { "변경된 종류에 맞는 돌봄을 선택해 주세요." }
            }
            require(schedulesFor(pet, existing.values.toList()).none { other ->
                other.id != row.id && (row.source != null && row.source == other.source ||
                    other.title.equals(row.title, ignoreCase = true) && other.time == row.time &&
                    (other.startDate == row.startDate || other.weekdays and row.weekdays != 0))
            }) { "이미 등록한 일정이에요. 기존 일정에서 변경해 주세요." }
            dao.putRoutine(row)
            existing[row.id] = row
        }
    }
}
