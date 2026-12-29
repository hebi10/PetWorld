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

internal data class ReportScope(
    val from: LocalDate, val to: LocalDate, val parts: Set<ReportPart>,
    val purpose: String = "", val important: Set<String> = emptySet(),
) {
    init {
        require(from <= to && parts.isNotEmpty() && purpose.length <= 120)
        require(ReportPart.CLINIC in parts || purpose.isEmpty() && important.isEmpty())
    }
    fun includes(date: String) = date >= from.toString() && date <= to.toString()
}

internal data class VisitSummary(
    val lines: List<String>, val records: List<CareEntity>, val sources: List<HealthEntryEntity>,
    val cover: List<String> = emptyList(),
) {
    // Preview and PDF share the same frozen, already filtered document.
    val printable: List<String> = if (cover.isEmpty()) lines else
        lines.take(3) + cover + DETAIL_HEADING + lines.drop(3)
}

internal const val DETAIL_HEADING = "■ 상세 기록"

internal fun importantVisits(petId: String, entries: List<HealthEntryEntity>, before: String) =
    entries.filter { it.petId == petId && it.kind == VISIT && it.date < before &&
        it.visit().category in setOf("알레르기", "약물 반응") }.sortedByDescending { it.date }

private fun String.concise(limit: Int = 50): String {
    val oneLine = trim().replace(Regex("\\s+"), " ")
    if (oneLine.length <= limit) return oneLine
    val end = if (oneLine[limit - 1].isHighSurrogate()) limit - 1 else limit
    return oneLine.take(end) + "…"
}

private val reportStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private data class Appointment(
    val day: LocalDate, val time: LocalTime?, val title: String, val source: HealthEntryEntity? = null,
) {
    val label: String get() = (if (time == null) day.toString() else day.atTime(time).format(reportStamp)) + " · " + title
    fun ahead(at: LocalDateTime) = day > at.toLocalDate() ||
        (day == at.toLocalDate() && time != null && time >= at.toLocalTime().truncatedTo(ChronoUnit.MINUTES))
}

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
    val important = importantVisits(pet.id, own, scope.from.toString()).filter { it.id in scope.important }
    require(important.size == scope.important.size)
    val cover = mutableListOf<String>()
    val active = mutableListOf<String>()
    var unconfirmed = 0
    if (ReportPart.CLINIC in scope.parts) {
        cover.add("■ 방문 이유")
        cover.add("상담 목적  " + scope.purpose.ifBlank { "직접 입력하지 않음" }.concise(90))
        if (important.isNotEmpty()) {
            cover.add("■ 직접 선택한 과거 이력 · ${important.size}건")
            important.take(2).forEach { cover.add("${it.date} · ${it.visit().category} · ${it.title.concise(28)}") }
            if (important.size > 2) cover.add("외 ${important.size - 2}건은 상세 기록에서 확인하세요.")
        }
    }
    if (scope.parts.any { it in setOf(ReportPart.CLINIC, ReportPart.WEIGHT, ReportPart.DAILY) }) {
        cover.add("■ 선택 기간의 최근 변화")
        if (ReportPart.CLINIC in scope.parts) {
            val last = range.filter { it.kind == SYMPTOM }
                .maxWithOrNull(compareBy({ it.date }, { it.symptom().time }, { it.id }))
            cover.add(if (last == null) "관찰한 증상 기록 없음" else "증상  ${last.date} · ${last.title.concise(36)}")
            range.lastOrNull { it.kind == VISIT }?.let {
                cover.add("최근 진료  ${it.date} · ${it.title.concise(32)} · ${it.visit().status}")
            }
        }
        if (ReportPart.DAILY in scope.parts) {
            val daily = care.filter { it.type != CareType.WEIGHT.name }
            cover.add("생활 기록  ${daily.size}건 · 기록한 날 ${daily.map { it.localDate() }.distinct().size}일")
        }
    }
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
        val last = weights.lastOrNull()
        cover.add(if (last == null) "체중 기록 없음" else "체중  ${last.localDate()} · ${last.displayValue()}" +
            if (weights.size > 1) " · ${metrics.first()}" else " · 1회 측정")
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
        val last = rows.lastOrNull { it.prevention().status == "실시" }
        if (last != null) cover.add("최근 예방  ${last.date} · ${last.title.concise(38)}")
        else cover.add("기간 내 예방 실시 기록 없음")
        section(ReportPart.PREVENT, rows.map { row ->
            val item = row.prevention()
            listOf(row.date, item.category, row.title, item.dose, item.status, item.clinic, item.memo)
                .filter { it.isNotBlank() }.joinToString(" · ")
        })
    }
    if (ReportPart.CLINIC in scope.parts) {
        val rows = range.filter { it.kind == SYMPTOM || it.kind == VISIT }
        val independentReadings = own.filter { it.kind == VISIT && !scope.includes(it.date) }
            .filter { it.visit().category !in setOf("알레르기", "약물 반응") || it.id in scope.important }
            .flatMap { it.visit().readings }.filter { scope.includes(it.date) }.sortedBy { it.date }
        if (scope.purpose.isNotBlank()) lines.add("방문 이유  ${scope.purpose}")
        if (important.isNotEmpty()) {
            used.addAll(important)
            lines.add("■ 직접 선택한 과거 이력")
            important.forEach { item ->
                val entry = item.visit()
                lines.add("${item.date} · ${entry.category} · ${item.title}")
                listOf(entry.subject, entry.reason, entry.assessment, entry.tests).filter { it.isNotBlank() }
                    .forEach { lines.add("기록  $it") }
                entry.readings.filterNot { scope.includes(it.date) }.forEach { lines.add("검사  " + it.label()) }
                if (ReportPart.MEDS in scope.parts && entry.prescription.isNotBlank()) {
                    lines.add("처방  ${entry.prescription}")
                }
            }
        }
        used.addAll(rows)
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
        } + independentReadings.map { "기간 내 검사  " + it.label() })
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
            val missed = history.count { it.state == "미확인" }
            unconfirmed += missed
            if (status == "기간 내 처방") {
                active.add("${plan.title.concise(30)} · 미확인 ${missed}회")
            }
            meds.add("$status · 실시 ${history.count { it.state == "실시" }}회 · 건너뜀 ${history.count { it.state == "건너뜀" }}회 · 미확인 ${history.count { it.state == "미확인" }}회")
            history.forEach {
                val actual = it.record?.actual.orEmpty()
                val time = when {
                    actual.isEmpty() -> ""
                    scope.includes(actual.take(10)) -> " · 실제 " + actual.replace('T', ' ')
                    else -> " · 예정일 기준 집계, 실제일은 기간 밖"
                }
                meds.add("${it.slot.replace('T', ' ')} 예정 · ${it.state}$time")
            }
        }
        val reference = if (scope.to == created.toLocalDate()) "현재 처방" else "기간 종료일 처방"
        cover.add("■ $reference ${active.size}건 · 기간 내 미확인 ${unconfirmed}회")
        cover.addAll(active.take(3))
        if (active.size > 3) cover.add("외 ${active.size - 3}건은 상세 기록에서 확인하세요.")
        section(ReportPart.MEDS, meds)
    }
    if (ReportPart.UPCOMING in scope.parts || ReportPart.BOOKINGS in scope.parts) {
        val today = created.toLocalDate().toString()
        val appointments = mutableListOf<Appointment>()
        if (ReportPart.BOOKINGS in scope.parts) {
            val zone = ZoneId.systemDefault()
            bookings.filter {
                it.routine.petId == pet.id && it.routine.zoneId != null && !it.routine.isHealthAlarm() &&
                    it.routine.source != "vaccine" && !it.routine.paused
            }.forEach { booking ->
                val at = Instant.ofEpochMilli(booking.dueAt).atZone(zone)
                if (at.toLocalDate() >= created.toLocalDate()) {
                    appointments.add(Appointment(at.toLocalDate(), at.toLocalTime(), "병원 예약 · ${booking.routine.title}"))
                }
            }
        }
        if (ReportPart.UPCOMING in scope.parts) {
            for (row in own) when {
                row.kind == VISIT && ReportPart.CLINIC in scope.parts -> row.visit().run {
                    if (followUp >= today) {
                        val include = scope.includes(row.date) || row.id in scope.important
                        appointments.add(Appointment(LocalDate.parse(followUp), LocalTime.parse(time),
                            if (include) "재진 · ${row.title}" else "재진", row.takeIf { include }))
                    }
                }
                row.kind == PREVENTION && ReportPart.PREVENT in scope.parts -> row.prevention().run {
                    if (row.date >= today && status == "예정") {
                        appointments.add(Appointment(LocalDate.parse(row.date), LocalTime.parse(time),
                            "$category · ${row.title}", row))
                    }
                }
            }
            if (ReportPart.PREVENT in scope.parts) {
                pet.adoptionChecklist.nextVaccinationDate?.takeIf { it.toString() >= today }?.let {
                    appointments.add(Appointment(it, null, "접종 예정 (종류 미상)"))
                }
            }
        }
        val order = compareBy<Appointment>({ it.day }, { it.time }, { it.title })
        val (next, earlier) = appointments.sortedWith(order).partition { it.ahead(created) }
        val displayed = (next + earlier).take(10).sortedWith(order)
        cover.add("■ 다음 예약")
        cover.add(next.firstOrNull()?.label?.concise(65) ?: "선택한 항목에 남은 예약 시각 없음")
        displayed.mapNotNullTo(used) { it.source }
        section(if (ReportPart.UPCOMING in scope.parts) ReportPart.UPCOMING else ReportPart.BOOKINGS,
            displayed.map { it.label })
    }
    if (ReportPart.DAILY in scope.parts) {
        val daily = care.filter { it.type != CareType.WEIGHT.name }
        section(ReportPart.DAILY, daily.map { row ->
            val whenAt = Instant.ofEpochMilli(row.occurredAt).atZone(ZoneId.of(row.timezoneId))
            "${whenAt.format(reportStamp)} · ${CareType.valueOf(row.type).label} · ${row.displayValue()}"
        })
    }
    lines.add("입력된 기록을 정리한 자료입니다. 미확인은 실시 여부가 확인되지 않은 회차입니다.")
    cover.add("보호자가 선택한 기록입니다. 전체 내용은 다음 쪽에서 확인하세요.")
    return VisitSummary(lines, care, used.toList(), cover)
}
