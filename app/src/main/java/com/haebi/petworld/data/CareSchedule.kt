package com.haebi.petworld.data

import com.haebi.petworld.data.room.*
import java.time.*

internal fun vaccineId(petId: String) = "vaccine:$petId"

// Never infer a medical date or make a copy that drifts away from the profile.
internal fun schedulesFor(pet: PetProfile, rows: List<RoutineEntity>): List<RoutineEntity> {
    val owned = rows.filter { it.petId == pet.id }
    val regular = owned.filter { it.source != "vaccine" }
    val date = pet.adoptionChecklist.nextVaccinationDate?.toString() ?: return regular
    val id = vaccineId(pet.id)
    val settings = owned.firstOrNull { it.id == id && it.startDate == date }
    return regular + (settings ?: RoutineEntity(id, pet.id, "예방접종", date, "09:00", source = "vaccine"))
}

internal data class CareDue(
    val routine: RoutineEntity,
    val scheduledAt: String,
    val dueAt: Long,
    val occurrence: OccurrenceEntity?,
)

private const val CARE_WINDOW_DAYS = 10L

private fun RoutineEntity.healthEndDate(): String? =
    source?.takeIf { isHealthAlarm() && it.startsWith("health@") }?.substringAfter('@')

private fun RoutineEntity.firstDateInWindow(today: LocalDate): LocalDate =
    maxOf(LocalDate.parse(startDate), today.minusDays(2))

internal fun RoutineEntity.hasDatesBeyondWindow(now: Instant, zone: ZoneId): Boolean {
    val end = healthEndDate() ?: return true
    val localZone = zoneId?.let(ZoneId::of) ?: zone
    val first = firstDateInWindow(now.atZone(localZone).toLocalDate())
    return LocalDate.parse(end) > first.plusDays(CARE_WINDOW_DAYS)
}

private fun RoutineEntity.matches(date: LocalDate): Boolean {
    if (healthEndDate()?.let { date.toString() > it } == true) return false
    val start = LocalDate.parse(startDate)
    return if (weekdays == 0) date == start
        else date >= start && weekdays and (1 shl (date.dayOfWeek.value - 1)) != 0
}

internal fun upcomingCare(
    pets: List<PetProfile>,
    routines: List<RoutineEntity>,
    occurrences: List<OccurrenceEntity>,
    now: Instant,
    zone: ZoneId,
): List<CareDue> {
    val earliest = now.minusSeconds(86400).toEpochMilli()
    val result = mutableListOf<CareDue>()
    val events = occurrences.groupBy { it.petId to it.routineId }
    val byPet = routines.groupBy { it.petId }
    for (pet in pets.filterNot { it.isArchived }) {
        for (routine in schedulesFor(pet, byPet[pet.id].orEmpty())) {
            if (routine.paused) continue
            val localZone = routine.zoneId?.let(ZoneId::of) ?: zone
            val here = now.atZone(localZone).toLocalDate()
            val first = routine.firstDateInWindow(here)
            val rows = events[pet.id to routine.id].orEmpty().associateBy { it.scheduledAt }
            val dates = (0L..CARE_WINDOW_DAYS).mapTo(linkedSetOf()) { first.plusDays(it) }
            rows.values.filter { it.status == "PENDING" && (it.snoozeUntil ?: 0L) >= earliest }
                .mapTo(dates) { LocalDateTime.parse(it.scheduledAt).toLocalDate() }
            for (date in dates) {
                if (!routine.matches(date)) continue
                val local = date.atTime(LocalTime.parse(routine.time))
                val key = local.toString()
                val state = rows[key]
                if (state != null && state.status != "PENDING") continue
                val due = state?.snoozeUntil ?: local.atZone(localZone).toInstant().toEpochMilli()
                if (due >= earliest) result.add(CareDue(routine, key, due, state))
            }
        }
    }
    return result.sortedWith(compareBy({ it.dueAt }, { it.routine.id }))
}

// Each row grants consent for one routine, not for every date in the preview window.
internal fun nextRestoredReminders(due: List<CareDue>, now: Instant): Map<Pair<String, String>, CareDue> =
    due.asSequence()
        .filter { it.routine.notify && !it.routine.confirmed && !it.routine.paused &&
            it.dueAt > now.toEpochMilli() && it.occurrence?.notifiedAt == null }
        .distinctBy { it.routine.petId to it.routine.id } // upcomingCare is sorted by actual deadline.
        .associateBy { it.routine.petId to it.routine.id }

internal fun RoutineEntity.keepPendingConsent(previous: RoutineEntity?, edited: Boolean): RoutineEntity {
    if (edited || notify || previous == null || !previous.notify || previous.confirmed || previous.paused) return this
    if (id != previous.id || petId != previous.petId || source != previous.source ||
        startDate != previous.startDate || time != previous.time || weekdays != previous.weekdays) return this
    return copy(notify = true, confirmed = false)
}

internal fun RoutineEntity.checked(): RoutineEntity {
    require(id.isNotBlank() && id.length <= 200 && petId.isNotBlank())
    require(title.isNotBlank() && title.length <= 80 && title == title.trim()) { "일정 이름을 80자 이내로 입력해 주세요." }
    require(LocalDate.parse(startDate).year in 1900..9999)
    require(time.length == 5 && LocalTime.parse(time).toString() == time)
    require(weekdays in 0..127)
    require(zoneId == null || (ZoneId.of(zoneId).id == zoneId && weekdays == 0))
    healthEndDate()?.let { end ->
        require(weekdays == 127 && LocalDate.parse(end) >= LocalDate.parse(startDate))
    }
    require(!confirmed || notify)
    require(source == null || (source.isNotBlank() && source.length <= 120))
    if (source == "vaccine") {
        require(id == vaccineId(petId) && weekdays == 0 && title == "예방접종")
    } else require(!id.startsWith("vaccine:"))
    return this
}

internal fun validateRoutineData(
    pets: List<PetEntity>,
    routines: List<RoutineEntity>,
    occurrences: List<OccurrenceEntity>,
    hidden: List<HiddenSuggestionEntity>,
) {
    val ids = pets.mapTo(hashSetOf()) { it.id }
    val owners = routines.associate { it.id to it.petId }
    require(owners.size == routines.size)
    routines.forEach {
        require(it.petId in ids)
        it.checked()
    }
    val keys = hashSetOf<Triple<String, String, String>>()
    occurrences.forEach {
        require(it.petId in ids && (owners[it.routineId] == it.petId || it.routineId == vaccineId(it.petId)))
        require(keys.add(Triple(it.petId, it.routineId, it.scheduledAt)))
        require(it.scheduledAt.length == 16 && LocalDateTime.parse(it.scheduledAt).year in 1900..9999)
        require(it.status in setOf("PENDING", "DONE", "SKIPPED"))
        require(it.title.isNotBlank() && it.title.length <= 80 && it.note.length <= 500)
        require(listOfNotNull(it.snoozeUntil, it.notifiedAt).all { instant -> instant in 1..253402300799999L })
    }
    require(hidden.distinct().size == hidden.size)
    hidden.forEach { require(it.petId in ids && it.source.isNotBlank() && it.source.length <= 120) }
}
