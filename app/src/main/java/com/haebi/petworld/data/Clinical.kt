package com.haebi.petworld.data

import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal const val SYMPTOM = "SYMPTOM"
internal const val VISIT = "VISIT"

internal data class Symptom(val time: String, val note: String, val duration: String, val frequency: String) {
    init {
        require(time.length == 5 && LocalTime.parse(time).toString() == time)
        require(note.length <= 1000 && duration.length <= 80 && frequency.length <= 80)
    }
    fun row(petId: String, title: String, date: String, old: HealthEntryEntity? = null) =
        HealthEntryEntity(old?.id ?: UUID.randomUUID().toString(), petId, SYMPTOM, date,
            title.trim(), JSONObject().apply {
                put("time", time)
                put("note", note)
                put("duration", duration)
                put("frequency", frequency)
            }.toString(), old?.photoFile)
}

internal fun HealthEntryEntity.symptom() = JSONObject(detail).run {
    Symptom(getString("time"), getString("note"), getString("duration"), getString("frequency"))
}

internal fun symptomDays(
    petId: String, entries: List<HealthEntryEntity>, from: String?, to: String,
): Map<String, List<HealthEntryEntity>> = entries.asSequence()
    .filter { it.petId == petId && it.kind == SYMPTOM && (from == null || it.date >= from) && it.date <= to }
    .distinctBy { it.id }
    .sortedWith(compareByDescending<HealthEntryEntity> { it.date }.thenByDescending { it.symptom().time })
    .groupBy { it.date }

internal data class LabReading(val date: String, val name: String, val value: String, val unit: String) {
    init {
        require(LocalDate.parse(date).year in 1900..9999)
        require(name.isNotBlank() && name.length <= 48 && name == name.trim())
        require(unit.isNotBlank() && unit.length <= 24 && unit == unit.trim())
        require(value.length <= 24 && Regex("[+-]?[0-9]+([.][0-9]+)?").matches(value))
    }

    fun label() = "$date · $name  $value $unit"
    fun json() = JSONObject().put("date", date).put("name", name).put("value", value).put("unit", unit)
}

internal fun subjectHistory(selected: HealthEntryEntity, rows: List<HealthEntryEntity>): List<HealthEntryEntity> {
    val subject = selected.visit().subject
    if (subject.isBlank()) return listOf(selected)
    return rows.filter { it.kind == VISIT && it.petId == selected.petId && it.visit().subject == subject }
        .sortedByDescending { it.date }
}

internal fun labSeries(visits: List<HealthEntryEntity>): Map<Pair<String, String>, List<LabReading>> =
    visits.flatMap { it.visit().readings }.sortedBy { it.date }.groupBy { it.name to it.unit }

internal data class Visit(
    val clinic: String, val reason: String, val assessment: String, val tests: String,
    val prescription: String, val status: String, val followUp: String, val time: String,
    val links: List<String>, val careIds: List<String>, val category: String,
    val subject: String = "", val readings: List<LabReading> = emptyList(),
) {
    init {
        require(subject.length <= 60 && subject == subject.trim() && readings.size <= 30)
        require(clinic.length <= 80 && listOf(reason, assessment, tests, prescription).all { it.length <= 1000 })
        require(status in setOf("진행 중", "경과 관찰", "종료"))
        require(category in setOf("진료", "검진", "수술", "알레르기", "약물 반응"))
        require(followUp.isEmpty() || LocalDate.parse(followUp).year in 1900..9999)
        require(time.length == 5 && LocalTime.parse(time).toString() == time)
        for (ids in listOf(links, careIds)) {
            require(ids.size <= 100 && ids.distinct().size == ids.size && ids.all { it.isNotBlank() && it.length <= 160 })
        }
    }
    fun row(petId: String, title: String, date: String, old: HealthEntryEntity? = null) =
        HealthEntryEntity(old?.id ?: UUID.randomUUID().toString(), petId, VISIT, date, title.trim(),
            JSONObject().apply {
                put("clinic", clinic)
                put("reason", reason)
                put("assessment", assessment)
                put("tests", tests)
                put("prescription", prescription)
                put("status", status)
                put("followUp", followUp)
                put("time", time)
                put("links", JSONArray(links))
                put("careIds", JSONArray(careIds))
                put("category", category)
                if (subject.isNotEmpty()) put("subject", subject)
                if (readings.isNotEmpty()) put("readings", JSONArray(readings.map { it.json() }))
            }.toString(), old?.photoFile)
}

private fun JSONArray.ids(): List<String> = List(length()) { getString(it) }

internal fun HealthEntryEntity.visit() = JSONObject(detail).run {
    val labs = if (!has("readings")) emptyList() else getJSONArray("readings").let { list ->
        require(list.length() <= 30)
        List(list.length()) { index ->
            val item = list.getJSONObject(index)
            LabReading(item.get("date") as String, item.get("name") as String,
                item.get("value") as String, item.get("unit") as String)
        }
    }
    Visit(getString("clinic"), getString("reason"), getString("assessment"),
        getString("tests"), getString("prescription"), getString("status"),
        getString("followUp"), getString("time"), getJSONArray("links").ids(),
        getJSONArray("careIds").ids(), getString("category"),
        if (has("subject")) get("subject") as String else "", labs)
}

// Validate both directions on edits, including a corrected observation date.
// An explicitly removed care entry can be absent. It must never resolve to another pet.
internal fun validateClinicalLinks(rows: List<HealthEntryEntity>, records: List<CareEntity> = emptyList()) {
    val byId = rows.associateBy { it.id }
    val care = records.associateBy { it.id }
    val counts = mutableMapOf<String, Int>()
    val children = mutableMapOf<String, MutableList<String>>()
    for (row in rows.filter { it.kind == VISIT }) {
        val visit = row.visit()
        require(visit.followUp.isEmpty() || visit.followUp >= row.date)
        counts[row.id] = 0
        visit.careIds.forEach { id -> require(care[id]?.let { it.petId == row.petId } != false) }
        for (id in visit.links) {
            val previous = requireNotNull(byId[id])
            require(previous.kind == SYMPTOM || previous.kind == VISIT)
            require(previous.petId == row.petId && previous.date <= row.date)
            if (previous.kind == VISIT) {
                counts[row.id] = counts.getValue(row.id) + 1
                children.getOrPut(id) { mutableListOf() }.add(row.id)
            }
        }
    }
    val ready = ArrayDeque(counts.filterValues { it == 0 }.keys)
    var seen = 0
    while (ready.isNotEmpty()) {
        seen++
        for (child in children[ready.removeFirst()].orEmpty()) {
            counts[child] = counts.getValue(child) - 1
            if (counts[child] == 0) ready.addLast(child)
        }
    }
    require(seen == counts.size)
}
