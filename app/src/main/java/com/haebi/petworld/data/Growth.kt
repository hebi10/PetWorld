package com.haebi.petworld.data

import com.haebi.petworld.data.room.HealthEntryEntity
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal data class GrowthFacts(
    val reference: LocalDate,
    val adopted: LocalDate?,
    val age: Int?,
    val unit: String?,
    val askClinic: Boolean = false,
) {
    init {
        require(reference.year in 1900..9999 && (adopted == null || adopted.year in 1900..9999))
        require(when (unit) {
            null -> age == null
            "W" -> age != null && age in 0..5218
            "M" -> age != null && age in 0..1200
            "Y" -> age != null && age in 0..100
            else -> false
        }) { "기준일의 추정 나이와 단위를 확인해 주세요." }
    }

    fun toRow(petId: String): HealthEntryEntity = HealthEntryEntity(
        id = "growth:" + petId, petId = petId, kind = "GROWTH",
        date = reference.toString(), title = "성장 정보",
        detail = JSONObject().apply {
            adopted?.let { put("adopted", it.toString()) }
            age?.let { put("age", it) }
            if (askClinic) put("askClinic", true)
            unit?.let { put("unit", it) }
        }.toString(),
    )
}

internal fun growthFacts(row: HealthEntryEntity): GrowthFacts {
    require(row.kind == "GROWTH" && row.id == "growth:" + row.petId && row.photoFile == null)
    val data = JSONObject(row.detail)
    require(data.keys().asSequence().all { it == "adopted" || it == "age" || it == "unit" || it == "askClinic" })
    require(!data.has("askClinic") || data.get("askClinic") is Boolean)
    val age = data.opt("age")
    val unit = data.opt("unit")
    val adopted = data.opt("adopted")
    require(age == null || age is Int)
    require(unit == null || unit is String)
    require(adopted == null || adopted is String)
    return GrowthFacts(
        LocalDate.parse(row.date), (adopted as? String)?.let { LocalDate.parse(it) },
        age as? Int, unit as? String, data.optBoolean("askClinic"),
    )
}

internal fun validateGrowth(row: HealthEntryEntity) {
    growthFacts(row)
}

// Clamp each monthly anniversary independently so Jan 31 → Feb 28/29 counts as a month.
private fun elapsedMonths(from: LocalDate, on: LocalDate): Long {
    val count = (on.year - from.year) * 12L + on.monthValue - from.monthValue
    return if (from.plusMonths(count) > on) count - 1 else count
}

private fun monthsLabel(months: Long, estimated: Boolean): String {
    val prefix = if (estimated) "약 " else if (months < 12) "생후 " else "만 "
    if (months < 12) return prefix + months + "개월"
    val extra = months % 12
    return prefix + (months / 12) + "세" + if (extra == 0L) "" else " ${extra}개월"
}

internal fun growthAge(pet: PetProfile, growth: HealthEntryEntity?, on: LocalDate): String {
    pet.birthday?.let { text ->
        val birth = runCatching { LocalDate.parse(text) }.getOrNull() ?: return "나이 미상"
        if (on < birth) return "나이 미상"
        val months = elapsedMonths(birth, on)
        if (months > 0) return monthsLabel(months, estimated = false)
        val days = ChronoUnit.DAYS.between(birth, on)
        return if (days < 7) "생후 ${days}일" else "생후 ${days / 7}주"
    }

    val facts = growth?.takeIf { it.petId == pet.id && it.kind == "GROWTH" }?.let { growthFacts(it) }
    if (facts == null || facts.age == null) {
        return pet.estimatedAgeYears?.let { "약 ${it}세 (등록 시점)" } ?: "나이 미상"
    }

    // Keep the user's precision. Never persist an invented birthday from an estimate.
    val value = facts.age.toLong()
    val origin = when (facts.unit) {
        "W" -> facts.reference.minusWeeks(value)
        "M" -> facts.reference.minusMonths(value)
        else -> facts.reference.minusYears(value)
    }
    if (on < origin) return "나이 미상"
    return when (facts.unit) {
        "W" -> "약 ${ChronoUnit.WEEKS.between(origin, on)}주"
        "M" -> monthsLabel(elapsedMonths(origin, on), estimated = true)
        else -> "약 ${elapsedMonths(origin, on) / 12}세"
    }
}
