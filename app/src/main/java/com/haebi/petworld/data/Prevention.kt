package com.haebi.petworld.data

import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.room.RoutineEntity
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal const val PREVENTION = "PREVENTION"

internal data class Prevention(
    val category: String,
    val dose: String,
    val clinic: String,
    val memo: String,
    val status: String,
    val time: String,
    val scheduled: String = "",
    val previousId: String = "",
) {
    init {
        require(category in setOf("접종", "검진", "구충"))
        require(status in setOf("예정", "실시", "취소"))
        require(time.length == 5 && LocalTime.parse(time).toString() == time)
        require(scheduled.isEmpty() || LocalDate.parse(scheduled).year in 1900..9999)
        require(dose.length <= 20 && clinic.length <= 80 && memo.length <= 1000)
    }

    fun row(petId: String, name: String, date: String, old: HealthEntryEntity? = null) =
        HealthEntryEntity(old?.id ?: UUID.randomUUID().toString(), petId, PREVENTION, date,
            name.trim(), JSONObject().apply {
                put("category", category)
                put("dose", dose)
                put("clinic", clinic)
                put("memo", memo)
                put("status", status)
                put("time", time)
                put("scheduled", scheduled)
                put("previousId", previousId)
            }.toString(), old?.photoFile)
}

internal fun HealthEntryEntity.prevention(): Prevention = JSONObject(detail).run {
    Prevention(getString("category"), getString("dose"), getString("clinic"), getString("memo"),
        getString("status"), getString("time"), getString("scheduled"), optString("previousId"))
}

internal fun HealthEntryEntity.canFollow(parent: HealthEntryEntity): Boolean =
    kind == PREVENTION && parent.kind == PREVENTION && petId == parent.petId &&
        id != parent.id && date > parent.date && parent.prevention().status == "실시" &&
        prevention().run { previousId.isEmpty() && status == "예정" && category == parent.prevention().category }

internal fun HealthEntryEntity.linkAfter(parent: HealthEntryEntity): HealthEntryEntity {
    require(canFollow(parent))
    return prevention().copy(previousId = parent.id).row(petId, title, date, this)
}

internal fun checkPreventionLinks(rows: List<HealthEntryEntity>) {
    val library = rows.filter { it.kind == PREVENTION }.associateBy { it.id }
    val active = mutableSetOf<String>()
    for (entry in library.values) {
        val event = entry.prevention()
        if (event.previousId.isEmpty()) continue
        if (event.status != "취소") require(active.add(event.previousId))
        val parent = requireNotNull(library[event.previousId])
        require(parent.petId == entry.petId && parent.date < entry.date && parent.prevention().status == "실시")
    }
}

// Managed alarms use the same device consent and rescheduling path as ordinary care.
// Only the health book can change their dates or mark a procedure as performed.
internal fun RoutineEntity.isHealthAlarm() = id.startsWith("health:") && (source == "health" || source?.startsWith("health@") == true)
internal fun HealthEntryEntity.alarmPrefix() = "health:$id:"
internal fun HealthEntryEntity.alarm(time: String, notify: Boolean, day: String = date, slot: String = "0") =
    RoutineEntity(alarmPrefix() + slot, petId, title, day, time, notify = notify,
        confirmed = notify, source = "health").checked()

internal fun healthSchedules(row: HealthEntryEntity, notify: Boolean): List<RoutineEntity> = when (row.kind) {
    PREVENTION -> row.prevention().let {
        if (it.status == "예정") listOf(row.alarm(it.time, notify)) else emptyList()
    }
    MEDICINE -> row.medicationSchedules(notify)
    VISIT -> row.visit().let {
        if (it.followUp.isNotEmpty()) listOf(row.alarm(it.time, notify, it.followUp)) else emptyList()
    }
    else -> emptyList()
}
