package com.haebi.petworld.data

import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.room.RoutineEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.*
import java.time.temporal.ChronoUnit
import java.util.UUID

internal const val MEDICINE = "MEDICINE"
internal const val DOSE = "DOSE"

internal data class Prescription(
    val method: String, val end: String, val times: List<String>, val owner: String,
    val visitId: String, val stopped: String = "",
) {
    init {
        require(method.isNotBlank() && method.length <= 1000 && owner.length <= 60)
        require(LocalDate.parse(end).year in 1900..9999)
        require(times.size in 1..8 && times == times.distinct().sorted())
        require(times.all { it.length == 5 && LocalTime.parse(it).toString() == it })
        require(stopped.isEmpty() || LocalDateTime.parse(stopped).year in 1900..9999)
    }

    fun row(petId: String, name: String, start: String, old: HealthEntryEntity? = null) =
        HealthEntryEntity(old?.id ?: UUID.randomUUID().toString(), petId, MEDICINE, start, name.trim(),
            JSONObject().apply {
                put("method", method)
                put("end", end)
                put("times", JSONArray(times))
                put("owner", owner)
                put("visit", visitId)
                put("stopped", stopped)
            }.toString())
}

internal fun HealthEntryEntity.prescription() = JSONObject(detail).run {
    val hours = getJSONArray("times")
    Prescription(getString("method"), getString("end"), List(hours.length()) { hours.getString(it) },
        getString("owner"), getString("visit"), optString("stopped"))
}

internal fun HealthEntryEntity.slots(): List<String> {
    val info = prescription()
    val first = LocalDate.parse(date)
    val length = ChronoUnit.DAYS.between(first, LocalDate.parse(info.end))
    require(length in 0L..365L)
    return (0L..length).flatMap { day ->
        info.times.map { first.plusDays(day).toString() + "T" + it }
    }.takeWhile { info.stopped.isEmpty() || it <= info.stopped }
}

internal data class Dose(
    val planId: String, val slot: String, val status: String, val actual: String,
    val owner: String, val note: String,
) {
    init {
        require(slot.length == 16 && LocalDateTime.parse(slot).year in 1900..9999)
        require(status == "실시" || status == "건너뜀")
        require(if (status == "실시") actual.length == 16 && LocalDateTime.parse(actual).year in 1900..9999
            else actual.isEmpty())
        require(owner.length <= 60 && note.length <= 500)
    }
}

internal fun HealthEntryEntity.dose() = JSONObject(detail).asDose()

private fun JSONObject.asDose() = run {
    Dose(getString("plan"), getString("slot"), getString("status"), getString("actual"),
        getString("owner"), getString("note"))
}

internal data class DoseCorrection(val before: Dose, val reason: String, val changedAt: String)

internal fun HealthEntryEntity.corrections(): List<DoseCorrection> {
    val value = JSONObject(detail)
    if (!value.has("corrections")) return emptyList()
    val log = value.getJSONArray("corrections")
    val current = value.asDose()
    return List(log.length()) { index ->
        val item = log.getJSONObject(index)
        val previous = item.getJSONObject("before").asDose()
        val reason = item.getString("reason")
        val changedAt = item.getString("changedAt")
        require(previous.planId == current.planId && previous.slot == current.slot)
        require(reason.isNotBlank() && reason.length <= 200)
        LocalDateTime.parse(changedAt)
        DoseCorrection(previous, reason, changedAt)
    }
}

// Preserve the stable occurrence ID. History is produced here from the persisted snapshot only.
internal fun HealthEntryEntity.correcting(original: HealthEntryEntity, reason: String): HealthEntryEntity {
    require(kind == DOSE && original.kind == DOSE && id == original.id && petId == original.petId)
    require(reason.isNotBlank() && reason.length <= 200 && !JSONObject(detail).has("corrections"))
    val old = original.dose()
    val current = dose()
    require(old.planId == current.planId && old.slot == current.slot && old != current)
    val previous = JSONObject(original.detail)
    original.corrections()
    val log = if (previous.has("corrections")) previous.getJSONArray("corrections") else JSONArray()
    previous.remove("corrections")
    log.put(JSONObject().apply {
        put("before", previous)
        put("reason", reason.trim())
        put("changedAt", LocalDateTime.now().toString())
    })
    return copy(detail = JSONObject(detail).put("corrections", log).toString())
}

internal fun doseKey(id: String, slot: String) = "dose:$id:$slot"

internal fun doseRow(
    plan: HealthEntryEntity, slot: String, status: String, actual: String, owner: String, note: String,
): HealthEntryEntity {
    require(plan.kind == MEDICINE && slot in plan.slots())
    return HealthEntryEntity(doseKey(plan.id, slot), plan.petId, DOSE, slot.take(10), plan.title,
        JSONObject().apply {
            put("plan", plan.id)
            put("slot", slot)
            put("status", status)
            put("actual", actual)
            put("owner", owner)
            put("note", note)
        }.toString()).also { it.dose() }
}

internal data class DoseState(val slot: String, val state: String, val record: Dose?)

internal data class DoseProgress(
    val done: Int, val skipped: Int, val missing: Int, val planned: Int,
    val lastUnconfirmed: String?, val next: String?,
) {
    val total get() = done + skipped + missing + planned
}

internal fun doseProgress(history: List<DoseState>): DoseProgress {
    val counts = history.groupingBy { it.state }.eachCount()
    return DoseProgress(
        counts["실시"] ?: 0, counts["건너뜀"] ?: 0, counts["미확인"] ?: 0, counts["예정"] ?: 0,
        history.lastOrNull { it.state == "미확인" }?.slot, history.firstOrNull { it.state == "예정" }?.slot,
    ).also { check(it.total == history.size) }
}

internal fun doseHistory(plan: HealthEntryEntity, entries: List<HealthEntryEntity>, now: LocalDateTime): List<DoseState> {
    val registry = entries.filter { it.petId == plan.petId && it.kind == DOSE }.associateBy { it.id }
    val cutoff = now.truncatedTo(ChronoUnit.MINUTES).toString()
    return plan.slots().map { slot ->
        val entry = registry[doseKey(plan.id, slot)]?.dose()
        DoseState(slot, entry?.status ?: if (slot <= cutoff) "미확인" else "예정", entry)
    }
}

internal fun validateDoses(rows: List<HealthEntryEntity>) {
    val byId = rows.associateBy { it.id }
    val plans = rows.filter { it.kind == MEDICINE }.associate { plan ->
        val visitId = plan.prescription().visitId
        if (visitId.isNotEmpty()) {
            val visit = requireNotNull(byId[visitId])
            require(visit.kind == VISIT && visit.petId == plan.petId && visit.date <= plan.date)
        }
        plan.id to plan.slots().toHashSet()
    }
    rows.filter { it.kind == DOSE }.forEach { row ->
        val dose = row.dose()
        row.corrections()
        val plan = requireNotNull(byId[dose.planId])
        require(row.petId == plan.petId && row.id == doseKey(plan.id, dose.slot))
        require(row.date == dose.slot.take(10) && dose.slot in plans.getValue(plan.id))
    }
}

internal fun HealthEntryEntity.medicationSchedules(notify: Boolean): List<RoutineEntity> {
    val info = prescription()
    if (info.stopped.isNotBlank()) return emptyList()
    return info.times.map { hour ->
        alarm(hour, notify, slot = hour).copy(weekdays = 127, source = "health@${info.end}")
    }
}
