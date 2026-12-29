package com.haebi.petworld.data

import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal enum class ReportPart(val label: String) {
    WEIGHT("체중"), DAILY("생활"), PREVENT("예방"), CLINIC("증상·진료"), MEDS("투약"), UPCOMING("다음 일정"),
    BOOKINGS("병원 예약"),
}

internal data class ReportScope(val from: LocalDate, val to: LocalDate, val parts: Set<ReportPart>) {
    init { require(from <= to && parts.isNotEmpty()) }
    fun includes(date: String) = date >= from.toString() && date <= to.toString()
}

internal data class VisitSummary(
    val lines: List<String>, val records: List<CareEntity>, val sources: List<HealthEntryEntity>,
)

private val reportStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

internal fun visitSummary(
    pet: PetProfile, records: List<CareEntity>, entries: List<HealthEntryEntity>,
    scope: ReportScope, created: LocalDateTime, bookings: List<CareDue> = emptyList(),
): VisitSummary {
    require(!pet.isArchived && scope.to <= created.toLocalDate())
    val own = entries.filter { it.petId == pet.id }
    val growth = own.find { it.kind == "GROWTH" }
    val range = own.filter { scope.includes(it.date) }.sortedBy { it.date }
    val care = records.filter {
        it.petId == pet.id && it.localDate() in scope.from..scope.to &&
            (if (it.type == CareType.WEIGHT.name) ReportPart.WEIGHT else ReportPart.DAILY) in scope.parts
    }.sortedBy { it.occurredAt }
    val used = linkedSetOf<HealthEntryEntity>()
    val lines = mutableListOf(
        "${pet.name}의 진료 요약",
        "${scope.from} ~ ${scope.to}  ·  생성 ${created.format(reportStamp)}",
        "${pet.species.label} · ${growthAge(pet, growth, scope.to)} (기간 종료일 기준)",
    )
    fun section(part: ReportPart, content: List<String>) {
        if (part !in scope.parts) return
        lines.add("■ ${part.label}")
        lines.addAll(content.ifEmpty { listOf("기록 없음") })
    }
    if (ReportPart.WEIGHT in scope.parts) {
        val weights = care.filter { it.weightGrams != null }
        val metrics = mutableListOf<String>()
        if (weights.size > 1) {
            val diff = requireNotNull(weights.last().weightGrams) - requireNotNull(weights.first().weightGrams)
            metrics.add("기간 첫 측정 대비 " + (if (diff > 0) "+" else "") + diff + "g")
        }
        for (weight in weights) {
            metrics.add("${weight.localDate()}  ${weight.displayValue()} · ${growthAge(pet, growth, weight.localDate())}")
        }
        section(ReportPart.WEIGHT, metrics)
    }
    if (care.isNotEmpty() || ReportPart.WEIGHT in scope.parts || ReportPart.DAILY in scope.parts) {
        val days = ChronoUnit.DAYS.between(scope.from, scope.to) + 1
        val logged = care.map { it.localDate() }.distinct().size
        lines.add("선택한 생활·체중 항목 기준 기록 ${logged}일 · 미기록 ${days - logged}일")
    }
    if (ReportPart.PREVENT in scope.parts) {
        val rows = range.filter { it.kind == PREVENTION }
        used.addAll(rows)
        section(ReportPart.PREVENT, rows.map { row ->
            val item = row.prevention()
            listOf(row.date, item.category, row.title, item.dose, item.status, item.clinic, item.memo)
                .filter { it.isNotBlank() }.joinToString(" · ")
        })
    }
    if (ReportPart.CLINIC in scope.parts) {
        val rows = range.filter { it.kind == SYMPTOM || it.kind == VISIT }
        used.addAll(rows)
        val standaloneReadings = own.asSequence()
            .filter { it.kind == VISIT && !scope.includes(it.date) }
            .flatMap { it.visit().readings.asSequence() }
            .filter { scope.includes(it.date) }
            .sortedBy { it.date }
            .map { "검사  " + it.label() }
            .toList()
        section(ReportPart.CLINIC, rows.flatMap { row ->
            if (row.kind == SYMPTOM) {
                val item = row.symptom()
                listOf(listOf("${row.date} ${item.time}  관찰", row.title, item.duration, item.frequency, item.note)
                    .filter { it.isNotBlank() }.joinToString(" · "))
            } else row.visit().run {
                buildList {
                    add("${row.date}  $category · ${row.title} · $status")
                    if (clinic.isNotBlank()) add("병원  $clinic")
                    if (reason.isNotBlank()) add("방문 이유  $reason")
                    if (assessment.isNotBlank()) add("병원 설명  $assessment")
                    if (subject.isNotBlank()) add("관리 주제  $subject")
                    if (tests.isNotBlank()) add("검사 결과  $tests")
                    readings.filter { scope.includes(it.date) }.forEach { add("검사  " + it.label()) }
                    if (prescription.isNotBlank() && ReportPart.MEDS in scope.parts) add("처방  $prescription")
                }
            }
        } + standaloneReadings)
    }
    if (ReportPart.MEDS in scope.parts) {
        val meds = mutableListOf<String>()
        for (plan in own.filter { it.kind == MEDICINE }) {
            val rx = plan.prescription()
            if (plan.date > scope.to.toString() || rx.end < scope.from.toString() ||
                (rx.stopped.isNotEmpty() && rx.stopped.take(10) < scope.from.toString())) continue
            used.add(plan)
            val history = doseHistory(plan, own, created).filter { scope.includes(it.slot.take(10)) && it.state != "예정" }
            meds.add("${plan.title} · ${rx.method} · ${rx.times.joinToString()}")
            val status = when {
                rx.stopped.isNotBlank() && rx.stopped.take(10) <= scope.to.toString() -> "중단"
                rx.end < scope.to.toString() -> "종료"
                else -> "기간 내 처방"
            }
            meds.add("$status · 실시 ${history.count { it.state == "실시" }}회 · 건너뜀 ${history.count { it.state == "건너뜀" }}회 · 미확인 ${history.count { it.state == "미확인" }}회")
            history.forEach {
                val actual = it.record?.actual.orEmpty()
                val time = if (actual.isNotEmpty() && scope.includes(actual.take(10))) " · 실제 " + actual.replace('T', ' ') else ""
                meds.add("${it.slot.replace('T', ' ')} 예정 · ${it.state}$time")
            }
        }
        section(ReportPart.MEDS, meds)
    }
    if (ReportPart.UPCOMING in scope.parts || ReportPart.BOOKINGS in scope.parts) {
        val today = created.toLocalDate().toString()
        val future = mutableListOf<Pair<String, HealthEntryEntity?>>()
        if (ReportPart.BOOKINGS in scope.parts) {
            val zone = ZoneId.systemDefault()
            bookings.filter {
                it.routine.petId == pet.id && it.routine.zoneId != null && !it.routine.isHealthAlarm() &&
                    it.routine.source != "vaccine" && !it.routine.paused
            }.forEach { booking ->
                val time = Instant.ofEpochMilli(booking.dueAt).atZone(zone).toLocalDateTime()
                if (time.toLocalDate() >= created.toLocalDate()) {
                    future.add("${time.format(reportStamp)} · 병원 예약 · ${booking.routine.title}" to null)
                }
            }
        }
        if (ReportPart.UPCOMING in scope.parts) for (row in own) {
            val appointment = when {
                row.kind == VISIT && ReportPart.CLINIC in scope.parts -> row.visit().run {
                    if (followUp >= today) "$followUp $time · 재진 · ${row.title}" else null
                }
                row.kind == PREVENTION && ReportPart.PREVENT in scope.parts -> row.prevention().run {
                    if (row.date >= today && status == "예정") "${row.date} $time · $category · ${row.title}" else null
                }
                else -> null
            }
            if (appointment != null) future.add(appointment to row)
        }
        if (ReportPart.UPCOMING in scope.parts && ReportPart.PREVENT in scope.parts) {
            pet.adoptionChecklist.nextVaccinationDate?.takeIf { it.toString() >= today }?.let {
                future.add("$it · 접종 예정 (종류 미상)" to null)
            }
        }
        val displayed = future.sortedBy { it.first }.take(10)
        displayed.mapNotNullTo(used) { it.second }
        section(if (ReportPart.UPCOMING in scope.parts) ReportPart.UPCOMING else ReportPart.BOOKINGS,
            displayed.map { it.first })
    }
    if (ReportPart.DAILY in scope.parts) {
        val daily = care.filter { it.type != CareType.WEIGHT.name }
        section(ReportPart.DAILY, daily.map { row ->
            val whenAt = Instant.ofEpochMilli(row.occurredAt).atZone(ZoneId.of(row.timezoneId))
            "${whenAt.format(reportStamp)} · ${CareType.valueOf(row.type).label} · ${row.displayValue()}"
        })
    }
    lines.add("입력된 기록을 정리한 자료입니다. 미확인은 실시 여부가 확인되지 않은 회차입니다.")
    return VisitSummary(lines, care, used.toList())
}
