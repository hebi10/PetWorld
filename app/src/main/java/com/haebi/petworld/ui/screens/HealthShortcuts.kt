package com.haebi.petworld.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.haebi.petworld.data.*
import com.haebi.petworld.ui.components.*
import com.haebi.petworld.ui.theme.PetSpacing
import java.time.LocalDate

@Composable
internal fun FirstHealthSteps(
    pet: PetProfile, book: HealthState, today: LocalDate, hasWeight: Boolean,
    store: PetPhotoStore, save: suspend (HealthChange) -> Result<Unit>,
    weigh: () -> Unit, dismiss: () -> Unit,
) {
    if (!book.ready || book.petId != pet.id) return
    var page by rememberSaveable(pet.id) { mutableStateOf("") }
    val facts = remember(book.growth) { book.growth?.let(::growthFacts) }
    val known = book.entries.count {
        it.kind == PREVENTION && it.prevention().run { category == "접종" && status == "실시" }
    }
    PetSurfaceCard(Modifier.fillMaxWidth()) {
        Text("${pet.name}의 첫 건강 기록", style = MaterialTheme.typography.titleMedium)
        Text("아는 것부터 남겨 주세요. 나중에 건강 탭에서도 입력할 수 있어요.")
        PetSettingsAction("입양 당시 나이", { page = "age" }, value = when {
            facts?.adopted != null -> growthAge(pet, book.growth, facts.adopted)
            facts?.age != null || pet.birthday != null -> "기준일 확인"
            else -> "주·개월·세"
        })
        if (hasWeight) Text("첫 체중 기록 완료") else PetSettingsAction("첫 체중 기록", weigh)
        PetSettingsAction("기존 접종 이력", { page = "past" }, value = if (known == 0) "추가" else "${known}건")
        if (facts?.askClinic == true) {
            Text("병원에 확인할 일 · 나이와 접종 이력")
        } else {
            TextButton(onClick = { page = "question" }) { Text("날짜를 몰라요 · 병원에 확인할 일로 남기기") }
        }
        TextButton(onClick = dismiss) { Text("안내 닫기") }
    }
    val close = { page = "" }
    when (page) {
        "age" -> GrowthEditor(pet, facts, today, { save(HealthChange(it, book.growth)) }, close)
        "past" -> PreventionEditor(pet, null, null, today, false, null, store, save, close, past = true)
        "question" -> HealthDialog("병원에 확인할 일", close, {
            val value = (facts ?: GrowthFacts(today, null, null, null)).copy(askClinic = true)
            save(HealthChange(value.toRow(pet.id), book.growth))
        }) {
            Text("나이와 접종 이력을 확인할 일로 남겨요. 날짜는 비워 두고, 확인한 뒤 건강 탭의 성장 정보에서 해제하세요.")
        }
    }
}

@Composable
internal fun SymptomHistory(
    pet: PetProfile, book: HealthState, range: CareRange, today: LocalDate,
    store: PetPhotoStore, save: suspend (HealthChange) -> Result<Unit>, retry: () -> Unit,
) {
    var open by rememberSaveable(pet.id) { mutableStateOf(false) }
    var selected by rememberSaveable(pet.id) { mutableStateOf<String?>(null) }
    val days = remember(book, range, today) {
        symptomDays(pet.id, book.entries, range.firstDay(today)?.toString(), today.toString())
    }
    TextButton(onClick = { open = true }) { Text("날짜별 증상") }
    if (!open) return
    KeepCareInputVisible(true)
    val state = rememberLazyListState()
    var expanded by rememberSaveable(range, today.toEpochDay()) { mutableStateOf(days.keys.firstOrNull()) }
    val original = book.entries.find { it.petId == pet.id && it.kind == SYMPTOM && it.id == selected }
    if (original != null) {
        key(original.id) { SymptomEditor(pet, original, today, store, save) { selected = null } }
    } else AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("${pet.name}의 증상 · ${range.label}") },
        text = {
            when {
                book.failed -> PetSecondaryButton("증상 다시 불러오기", retry)
                !book.ready -> LinearProgressIndicator()
                days.isEmpty() -> Text("이 기간에 기록한 증상이 없어요.")
                else -> LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
                    for ((day, observations) in days) {
                        item(key = "heading:$day") {
                            TextButton(onClick = { expanded = if (day == expanded) null else day }) {
                                Text("$day · ${observations.size}건 " + if (day == expanded) "접기" else "펼치기")
                            }
                        }
                        if (expanded == day) items(observations, key = { "symptom:" + it.id }) { row ->
                            PetSettingsAction("${row.symptom().time} · ${row.title}", { selected = row.id })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("닫기") } },
    )
}
