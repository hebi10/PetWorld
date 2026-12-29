package com.haebi.petworld.ui.screens

import androidx.compose.material3.FilterChip
import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.haebi.petworld.data.GrowthFacts
import com.haebi.petworld.data.PREVENTION
import com.haebi.petworld.data.SYMPTOM
import com.haebi.petworld.data.VISIT
import com.haebi.petworld.data.prevention
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.WeightUnit
import com.haebi.petworld.data.displayValue
import com.haebi.petworld.data.growthAge
import com.haebi.petworld.data.growthFacts
import com.haebi.petworld.data.localDate
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.weightUnit
import com.haebi.petworld.ui.components.PetFormOptions
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.theme.PetSpacing
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun growthUnitLabel(unit: String): String = when (unit) {
    "W" -> "주"
    "M" -> "개월"
    else -> "세"
}

@Composable
internal fun GrowthSection(
    pet: PetProfile,
    growth: HealthEntryEntity?,
    records: List<CareEntity>,
    today: LocalDate,
    entries: List<HealthEntryEntity>,
    save: suspend (HealthEntryEntity) -> Result<Unit>,
) {
    key(pet.id) {
        val row = growth?.takeIf { it.petId == pet.id && it.kind == "GROWTH" }
        val facts = remember(row) { row?.let { growthFacts(it) } }
        val weights = remember(records, pet.id) {
            weightTrendData(records.filter { it.petId == pet.id }).entries.asReversed()
        }
        val events = remember(entries, pet.id) {
            entries.filter { it.petId == pet.id &&
                (it.kind == VISIT || it.kind == SYMPTOM || it.kind == PREVENTION && it.prevention().status == "실시")
            }.groupBy { it.date }
        }
        var editing by rememberSaveable { mutableStateOf(false) }
        var visible by rememberSaveable { mutableStateOf(3) }
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        PetSurfaceCard(Modifier.fillMaxWidth()) {
            Text("성장 기록", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(growthAge(pet, row, today), style = MaterialTheme.typography.headlineMedium)
            if (pet.birthday != null) {
                Text("생일  ${pet.birthday}", style = MaterialTheme.typography.bodyMedium)
            } else if (facts?.age != null && facts.unit != null) {
                Text("${facts.reference} 기준 약 ${facts.age}${growthUnitLabel(facts.unit)}",
                    style = MaterialTheme.typography.bodyMedium, color = secondary)
            }
            if (facts?.askClinic == true) Text("병원에 확인할 일 · 나이와 접종 이력")
            facts?.adopted?.let { Text("입양일  $it", style = MaterialTheme.typography.bodyMedium) }
            PetSecondaryButton(
                if (row == null) "성장 정보 입력" else "성장 정보 수정",
                { editing = true }, Modifier.fillMaxWidth(),
            )
            if (weights.isEmpty()) {
                Text("체중을 기록하면 측정 당시의 나이와 변화를 볼 수 있어요.",
                    style = MaterialTheme.typography.bodyMedium, color = secondary)
            } else {
                Text("측정 당시 나이와 체중", style = MaterialTheme.typography.titleSmall)
                weights.take(visible).forEachIndexed { index, reading ->
                    val previous = weights.getOrNull(index + 1)
                    val difference = previous?.let {
                        val unit = if (it.weightUnit() == reading.weightUnit()) it.weightUnit() else WeightUnit.G
                        formatWeightDifference(requireNotNull(reading.weightGrams) - requireNotNull(it.weightGrams), unit)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
                        Text("${reading.displayDateTime()} · ${growthAge(pet, row, reading.localDate())}",
                            style = MaterialTheme.typography.bodyMedium, color = secondary)
                        Text(reading.displayValue() + (difference?.let { "  ·  직전 대비 $it" } ?: ""),
                            style = MaterialTheme.typography.bodyLarge)
                        events[reading.localDate().toString()].orEmpty().forEach { event ->
                            val category = when (event.kind) {
                                VISIT -> "진료"
                                SYMPTOM -> "관찰"
                                else -> event.prevention().category
                            }
                            Text("같은 날 $category · ${event.title}", color = secondary,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (weights.size > visible) TextButton(onClick = { visible += 10 }) {
                    Text("이전 체중 더 보기 (${weights.size - visible}건 남음)")
                }
                if (visible > 3) TextButton(onClick = { visible = 3 }) { Text("최근 3건만 보기") }
            }
        }
        if (editing) GrowthEditor(pet, facts, today, save) { editing = false }
    }
}

@Composable
internal fun GrowthEditor(
    pet: PetProfile,
    facts: GrowthFacts?,
    today: LocalDate,
    save: suspend (HealthEntryEntity) -> Result<Unit>,
    dismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var adopted by rememberSaveable { mutableStateOf(facts?.adopted?.toString()) }
    var reference by rememberSaveable { mutableStateOf((facts?.reference ?: today).toString()) }
    var referenceFollowsAdoption by rememberSaveable { mutableStateOf(facts == null) }
    var askClinic by rememberSaveable { mutableStateOf(facts?.askClinic == true) }
    var age by rememberSaveable { mutableStateOf(facts?.age?.toString().orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(facts?.unit ?: "M") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf<String?>(null) }

    KeepCareInputVisible(true)
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text("${pet.name}의 성장 정보") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                PetSecondaryButton("입양일  ${adopted ?: "선택"}", { picker = "adopted" },
                    Modifier.fillMaxWidth(), !saving)
                if (adopted != null) {
                    TextButton(onClick = { adopted = null; error = null }, enabled = !saving) {
                        Text("입양일 모름")
                    }
                }
                if (pet.birthday != null) {
                    Text("프로필의 생일(${pet.birthday})을 기준으로 나이를 계산해요.",
                        style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text("입양일과 별개로 나이를 추정한 날짜를 선택해 주세요. 나이를 모르면 비워 두세요.",
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = age,
                        onValueChange = { value ->
                            age = value.take(5)
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(), label = { Text("추정 나이 (선택)") },
                        singleLine = true, enabled = !saving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    PetFormOptions("나이 단위", listOf("W", "M", "Y"), unit, ::growthUnitLabel, !saving) {
                        unit = it
                        error = null
                    }
                    PetSecondaryButton("추정 기준일  $reference", { picker = "reference" },
                        Modifier.fillMaxWidth(), !saving)
                    adopted?.takeIf { it != reference }?.let { day ->
                        TextButton(onClick = {
                            reference = day
                            referenceFollowsAdoption = true
                            error = null
                        }, enabled = !saving) {
                            Text("입양일을 기준일로 사용")
                        }
                    }
                }
                FilterChip(selected = askClinic, enabled = !saving, onClick = { askClinic = !askClinic },
                    label = { Text(if (askClinic) "✓ 병원에 확인할 일 · 나이와 접종 이력" else "나이·접종 이력을 병원에 확인할 일로 남기기") })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            PetPrimaryButton(if (saving) "저장 중" else "저장", {
                val adoption = adopted?.let { LocalDate.parse(it) }
                val base = LocalDate.parse(reference)
                val birth = pet.birthday?.let { LocalDate.parse(it) }
                val updated = runCatching {
                    require(age.length <= 4 && age.all { it in '0'..'9' }) { "추정 나이를 숫자로 입력해 주세요." }
                    require(adoption == null || adoption <= today) { "입양일은 오늘까지 선택해 주세요." }
                    require(adoption == null || birth == null || adoption >= birth) { "입양일이 생일보다 빨라요." }
                    require(base <= today || age.isBlank()) { "추정 기준일은 오늘까지 선택해 주세요." }
                    GrowthFacts(base, adoption, age.toIntOrNull(), unit.takeIf { age.isNotBlank() }, askClinic).toRow(pet.id)
                }
                if (updated.isFailure) {
                    error = updated.exceptionOrNull()?.message ?: "성장 정보를 확인해 주세요."
                } else {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            save(updated.getOrThrow()).getOrThrow()
                            dismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "저장하지 못했어요. 내용을 확인한 뒤 다시 시도해 주세요."
                        } finally {
                            saving = false
                        }
                    }
                }
            }, enabled = !saving)
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !saving) { Text("취소") } },
    )

    picker?.let { field ->
        val isAdoption = field == "adopted"
        GrowthPicker(
            if (isAdoption) "입양일 선택" else "추정 기준일 선택",
            if (isAdoption) adopted?.let { LocalDate.parse(it) } ?: today else LocalDate.parse(reference),
            today,
            { day ->
                if (isAdoption) {
                    adopted = day.toString()
                    if (referenceFollowsAdoption) reference = day.toString()
                } else {
                    reference = day.toString()
                    referenceFollowsAdoption = false
                }
                error = null
            },
            { picker = null },
        )
    }
}

@Composable
private fun GrowthPicker(
    title: String,
    initial: LocalDate,
    today: LocalDate,
    onDate: (LocalDate) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val choose by rememberUpdatedState(onDate)
    val dismiss by rememberUpdatedState(close)
    DisposableEffect(context, title, today) {
        val zone = ZoneId.systemDefault()
        val dialog = DatePickerDialog(
            context,
            { _, year, month, day -> choose(LocalDate.of(year, month + 1, day)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth,
        )
        dialog.datePicker.minDate = LocalDate.of(1900, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        dialog.datePicker.maxDate = today.atStartOfDay(zone).toInstant().toEpochMilli()
        dialog.setTitle(title)
        dialog.setOnDismissListener { dismiss() }
        dialog.show()
        onDispose {
            dialog.setOnDismissListener(null)
            dialog.dismiss()
        }
    }
}
