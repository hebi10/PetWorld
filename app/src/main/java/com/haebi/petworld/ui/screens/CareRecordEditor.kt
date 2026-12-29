package com.haebi.petworld.ui.screens

import com.haebi.petworld.ui.components.PetSegmentedOptions
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.haebi.petworld.data.ActivityKind
import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.CareValidation
import com.haebi.petworld.data.EliminationKind
import com.haebi.petworld.data.FoodKind
import com.haebi.petworld.data.FoodPortionError
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.PortionUnit
import com.haebi.petworld.data.StoolCondition
import com.haebi.petworld.data.WeightUnit
import com.haebi.petworld.data.careNumberInput
import com.haebi.petworld.data.convertedWeightInput
import com.haebi.petworld.data.displayValue
import com.haebi.petworld.data.isConfirmedNoIntake
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.toDraft
import com.haebi.petworld.ui.components.PetFormOptions
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.theme.PetSpacing
import kotlinx.coroutines.launch
import java.time.ZoneId

@Composable
private fun <T> ChoiceRow(
    label: String,
    selected: T,
    options: List<T>,
    text: (T) -> String,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    PetFormOptions(title = label, selected = selected, options = options, label = text,
        enabled = enabled, onSelect = onSelect)
}

@Composable
private fun CareFormFields(content: @Composable ColumnScope.() -> Unit) {
    PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            content = content,
        )
    }
}

@Composable
private fun CareFormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    supportingText: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 1,
    suffixText: String? = null,
    isError: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = value,
        enabled = enabled,
        onValueChange = onValueChange,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
        ),
        keyboardActions = KeyboardActions(onDone = { keyboardController?.hide() }),
        supportingText = if (supportingText == null) null else {
            { Text(supportingText, style = MaterialTheme.typography.bodyMedium) }
        },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        suffix = if (suffixText == null) null else {
            { Text(suffixText, style = MaterialTheme.typography.bodyMedium) }
        },
        shape = MaterialTheme.shapes.medium,
        isError = isError,
        modifier = modifier,
    )
}

@Composable
private fun FoodPortionFields(
    draft: CareDraft,
    onUnitChange: (PortionUnit) -> Unit,
    onServedChange: (String) -> Unit,
    onConsumedChange: (String) -> Unit,
    issue: FoodPortionError?,
    validationAttempt: Int,
    enabled: Boolean,
) {
    val unit = draft.foodUnit
    val served = draft.amount
    val consumed = draft.consumedAmount
    val providedFocus = remember { FocusRequester() }
    val consumedFocus = remember { FocusRequester() }
    val providedScroll = remember { BringIntoViewRequester() }
    val consumedScroll = remember { BringIntoViewRequester() }
    val providedHasError = issue == FoodPortionError.PROVIDED_AMOUNT
    LaunchedEffect(validationAttempt, issue) {
        if (issue == null) return@LaunchedEffect
        if (providedHasError) {
            providedFocus.requestFocus()
            providedScroll.bringIntoView()
        } else {
            consumedFocus.requestFocus()
            consumedScroll.bringIntoView()
        }
    }

    val providedField: @Composable (Modifier) -> Unit = { modifier ->
        CareFormTextField(
            value = served,
            enabled = enabled,
            onValueChange = onServedChange,
            label = "제공량 (${unit.label}) · 필수",
            keyboardType = KeyboardType.Decimal,
            suffixText = unit.label,
            isError = providedHasError,
            modifier = modifier.bringIntoViewRequester(providedScroll).focusRequester(providedFocus),
        )
    }
    val consumedField: @Composable (Modifier) -> Unit = { modifier ->
        CareFormTextField(
            value = consumed,
            enabled = enabled,
            onValueChange = onConsumedChange,
            label = "섭취량 (${unit.label}) · 선택",
            keyboardType = KeyboardType.Decimal,
            suffixText = unit.label,
            isError = issue != null && !providedHasError,
            modifier = modifier.bringIntoViewRequester(consumedScroll).focusRequester(consumedFocus),
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        ) {
            Text("급여량", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            PetSegmentedOptions(PortionUnit.entries, unit, { it.label },
                modifier = Modifier.widthIn(max = 136.dp).semantics { contentDescription = "급여 단위" },
                enabled = enabled, onSelect = onUnitChange)
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // The breakpoint is measured before the card's horizontal inset.
            val stacked = maxWidth + PetSpacing.large * 2 < 360.dp || LocalDensity.current.fontScale >= 1.3f
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    providedField(Modifier.fillMaxWidth())
                    consumedField(Modifier.fillMaxWidth())
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    providedField(Modifier.weight(1f))
                    consumedField(Modifier.weight(1f))
                }
            }
        }
        Text("제공량 더하기", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        ) {
            for (step in listOf(10, 30)) {
                val next = draft.addServing(step)
                PetSecondaryButton(
                    label = "+$step${unit.label}",
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = "제공량 $step${unit.label} 더하기"
                    },
                    enabled = enabled && next != null,
                    onClick = { next?.let { onServedChange(it.amount) } },
                )
            }
        }
        val noIntake = isConfirmedNoIntake(consumed)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PetSecondaryButton(
                label = "다 먹음",
                modifier = Modifier.weight(1f),
                enabled = enabled && CareValidation.foodPortionError(draft) != FoodPortionError.PROVIDED_AMOUNT,
                onClick = { onConsumedChange(served) },
            )
            Row(
                modifier = Modifier.weight(1f).heightIn(min = PetSpacing.minTouchTarget)
                    .toggleable(value = noIntake, enabled = enabled, role = Role.Checkbox) { checked ->
                        onConsumedChange(if (checked) "0" else "")
                    },
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = noIntake, onCheckedChange = null, enabled = enabled)
                Text("안 먹음 (0${unit.label})", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(
            "섭취량을 모르면 비워 두세요. 단위를 바꾸면 두 값을 다시 입력해야 합니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun CareRecordEditor(
    pet: PetProfile,
    type: CareType,
    existing: CareEntity?,
    photoStore: PetPhotoStore,
    onSave: suspend (CareDraft) -> Result<CareEntity>,
    onSaved: (CareEntity) -> Unit,
    onBack: () -> Unit,
    targetLabel: String = pet.name,
    recentFood: CareEntity? = null,
    prefillFood: Boolean = false,
) {
    val startedAt = rememberSaveable(pet.id, type, existing?.id) { System.currentTimeMillis() }
    val startedZone = rememberSaveable(pet.id, type, existing?.id) { ZoneId.systemDefault().id }
    val original = remember(pet.id, type, existing?.id) {
        existing?.toDraft() ?: CareDraft(
            petId = pet.id,
            type = type,
            occurredAt = startedAt,
            timezoneId = startedZone,
            amount = if (type == CareType.ELIMINATION) "1" else "",
        )
    }
    val recentMeal = remember(original, recentFood) { original.withRecentFood(recentFood) }
    // Only a deliberate selection in the record sheet can seed a new draft.
    // Never key rememberSaveable on the recent record, which may refresh while typing.
    val initial = if (prefillFood && recentMeal != null) recentMeal else original
    var amount by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf(initial.amount) }
    var consumed by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(original.consumedAmount)
    }
    var foodProductName by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(initial.foodProductName)
    }
    var foodKind by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(initial.foodKind)
    }
    var foodUnit by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(initial.foodUnit)
    }
    var measured by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(original.waterMeasured)
    }
    var eliminationKind by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(original.eliminationKind)
    }
    var stoolCondition by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(original.stoolCondition)
    }
    var activityKind by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(original.activityKind)
    }
    var weightUnit by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(original.weightUnit)
    }
    var note by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf(original.note) }
    var occurredAt by rememberSaveable(pet.id, type, existing?.id) {
        mutableStateOf(original.occurredAt)
    }
    var photoUri by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf<String?>(null) }
    var removePhoto by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf(false) }
    var saving by remember(pet.id, type, existing?.id) { mutableStateOf(false) }
    var error by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf<String?>(null) }
    var foodPortionError by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf<FoodPortionError?>(null) }
    var validationAttempt by remember(pet.id, type, existing?.id) { mutableStateOf(0) }
    val keyboard = LocalSoftwareKeyboardController.current
    var confirmExit by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf(false) }
    var confirmRecent by rememberSaveable(pet.id, type, existing?.id, recentFood?.id, recentFood?.updatedAt) {
        mutableStateOf(false)
    }
    var pendingUnit by rememberSaveable(pet.id, type, existing?.id) { mutableStateOf<PortionUnit?>(null) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) { photoUri = uri.toString(); removePhoto = false }
    }
    val zone = remember(original.timezoneId) {
        runCatching { ZoneId.of(original.timezoneId) }.getOrDefault(ZoneId.systemDefault())
    }

    val isStool = type == CareType.ELIMINATION && eliminationKind == EliminationKind.STOOL
    val draft = CareDraft(
        id = original.id,
        petId = pet.id,
        type = type,
        occurredAt = occurredAt,
        timezoneId = original.timezoneId,
        amount = amount,
        consumedAmount = consumed,
        foodKind = foodKind,
        foodProductName = foodProductName,
        foodUnit = foodUnit,
        waterMeasured = measured,
        eliminationKind = eliminationKind,
        stoolCondition = stoolCondition.takeIf { isStool },
        activityKind = activityKind,
        weightUnit = weightUnit,
        note = note,
        newPhotoUri = photoUri,
        removePhoto = removePhoto,
    )

    fun clearPortionError() {
        if (foodPortionError != null) {
            foodPortionError = null
            error = null
        }
    }

    fun applyFood(values: CareDraft) {
        foodKind = values.foodKind
        foodProductName = values.foodProductName
        foodUnit = values.foodUnit
        amount = values.amount
        consumed = values.consumedAmount
        foodPortionError = null
        error = null
    }

    fun dismiss() {
        if (saving) return
        if (draft != original) confirmExit = true else onBack()
    }
    BackHandler { dismiss() }

    Column(
        modifier = Modifier.fillMaxSize().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.weight(1f)
                .widthIn(max = PetSpacing.careFormMaxWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(PetSpacing.large),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.large),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                Text(
                    "${pet.name} · ${type.label} ${if (existing == null) "기록" else "수정"}",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(onClick = ::dismiss, enabled = !saving) { Text("닫기") }
            }

            if (existing != null) {
                Text(
                    "수정 전 · ${existing.displayValue()}\n${existing.displayDateTime()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            CareFormFields {
                when (type) {
                    CareType.FOOD -> {
                        if (recentMeal != null) {
                            PetSecondaryButton(
                                label = "최근 식사 불러오기 · ${recentMeal.foodKind.label} " +
                                    "${recentMeal.amount}${recentMeal.foodUnit.label}",
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !saving,
                                onClick = {
                                    if (draft == original) applyFood(recentMeal) else confirmRecent = true
                                },
                            )
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.3f) {
                                ChoiceRow("종류", foodKind, FoodKind.entries, { it.label }, !saving) { foodKind = it }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
                                    Text("종류", style = MaterialTheme.typography.labelLarge)
                                    PetSegmentedOptions(FoodKind.entries, foodKind, { it.label },
                                        enabled = !saving) { foodKind = it }
                                }
                            }
                        }
                        CareFormTextField(
                            value = foodProductName,
                            enabled = !saving,
                            onValueChange = {
                                foodProductName = it.take(101)
                                if (foodPortionError == null) error = null
                            },
                            label = "제품명 (선택)",
                        )
                        FoodPortionFields(
                            draft = draft,
                            enabled = !saving,
                            issue = foodPortionError,
                            validationAttempt = validationAttempt,
                            onUnitChange = { selectedUnit ->
                                if (foodUnit != selectedUnit) {
                                    if (amount.isNotBlank() || consumed.isNotBlank()) {
                                        pendingUnit = selectedUnit
                                    } else {
                                        applyFood(draft.withFoodUnit(selectedUnit))
                                    }
                                }
                            },
                            onServedChange = { amount = careNumberInput(it); clearPortionError() },
                            onConsumedChange = { consumed = careNumberInput(it); clearPortionError() },
                        )
                    }
                    CareType.WATER -> {
                        ChoiceRow("섭취량 측정 여부", measured, listOf(true, false),
                            { if (it) "측정됨" else "미측정" }, !saving) { measured = it; error = null }
                        if (measured) {
                            CareFormTextField(
                                value = amount,
                                enabled = !saving,
                                onValueChange = { amount = careNumberInput(it); error = null },
                                label = "음수량 (mL) · 필수",
                                supportingText = "마신 양만 입력하세요. 마시지 않은 것을 확인했다면 0mL입니다.",
                                keyboardType = KeyboardType.Number,
                                suffixText = "mL",
                            )
                        } else {
                            Text(
                                "측정하지 않은 음수량은 미측정으로 기록됩니다.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    CareType.ELIMINATION -> {
                        ChoiceRow("종류", eliminationKind, EliminationKind.entries, { it.label }, !saving) { kind ->
                            eliminationKind = kind
                            if (kind != EliminationKind.STOOL) stoolCondition = null
                        }
                        CareFormTextField(
                            value = amount,
                            enabled = !saving,
                            onValueChange = { amount = careNumberInput(it); error = null },
                            label = "횟수 (회)",
                            keyboardType = KeyboardType.Number,
                            suffixText = "회",
                        )
                        if (isStool) {
                            PetFormOptions<StoolCondition?>(
                                title = "대변 상태 (선택)",
                                options = StoolCondition.entries,
                                selected = stoolCondition,
                                label = { it?.label.orEmpty() },
                                enabled = !saving,
                                onSelect = { stoolCondition = it },
                            )
                            if (stoolCondition != null) {
                                TextButton(onClick = { stoolCondition = null }, enabled = !saving) {
                                    Text("선택 해제")
                                }
                            }
                        }
                        CareEliminationPhotoField(
                            photoStore = photoStore,
                            enabled = !saving,
                            photoFile = existing?.photoFile,
                            previewUri = photoUri,
                            removePhoto = removePhoto,
                            onChoosePhoto = {
                                picker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onRemovePhoto = { photoUri = null; removePhoto = true },
                        )
                    }
                    CareType.ACTIVITY -> {
                        ChoiceRow("활동", activityKind, ActivityKind.entries,
                            { it.label }, !saving) { activityKind = it }
                        CareFormTextField(
                            value = amount,
                            enabled = !saving,
                            onValueChange = { amount = careNumberInput(it); error = null },
                            label = "지속시간 (분)",
                            keyboardType = KeyboardType.Number,
                            suffixText = "분",
                        )
                    }
                    CareType.WEIGHT -> {
                        ChoiceRow("단위", weightUnit, WeightUnit.entries, { it.label }, !saving) { unit ->
                            val converted = convertedWeightInput(amount, weightUnit, unit)
                            if (converted == null) {
                                error = "단위를 바꾸려면 현재 값을 1g 단위로 입력하거나 비워 주세요."
                            } else {
                                amount = converted
                                weightUnit = unit
                                error = null
                            }
                        }
                        CareFormTextField(
                            value = amount,
                            enabled = !saving,
                            onValueChange = { amount = careNumberInput(it); error = null },
                            label = "체중 (${weightUnit.label})",
                            supportingText = "단위를 바꿔도 같은 체중으로 변환됩니다. 1g부터 기록할 수 있습니다.",
                            keyboardType = KeyboardType.Decimal,
                            suffixText = weightUnit.label,
                        )
                    }
                }
            }
            CareFormFields {
                CareObservationDateTime(
                    occurredAt = occurredAt,
                    enabled = !saving,
                    zone = zone,
                    onOccurredAtChange = {
                        occurredAt = it
                        if (foodPortionError == null) error = null
                    },
                )
                CareFormTextField(
                    value = note,
                    enabled = !saving,
                    onValueChange = {
                        note = it.take(2_001)
                        if (foodPortionError == null) error = null
                    },
                    label = "관찰 메모 (선택)",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 6,
                )
            }
        }
        Column(
            modifier = Modifier.widthIn(max = PetSpacing.careFormMaxWidth)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = PetSpacing.large, vertical = PetSpacing.small),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
        ) {
            if (error != null) {
                Text(
                    error.orEmpty(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "저장 대상 · $targetLabel",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            PetPrimaryButton(
                label = if (saving) "저장 중..." else if (existing == null) "기록 저장" else "변경 저장",
                enabled = !saving, modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (saving) return@PetPrimaryButton
                    val issue = CareValidation.error(draft)
                    if (issue != null) {
                        error = issue
                        foodPortionError = if (type == CareType.FOOD) {
                            CareValidation.foodPortionError(draft)?.takeIf { it.message == issue }
                        } else null
                        validationAttempt++
                    } else {
                        error = null
                        foodPortionError = null
                        keyboard?.hide()
                        saving = true
                        scope.launch {
                            onSave(draft).fold(
                                onSuccess = onSaved,
                                onFailure = { error = it.message ?: "기록을 저장하지 못했습니다." },
                            )
                            saving = false
                        }
                    }
                },
            )
        }
    }

    val nextUnit = pendingUnit
    val replacement = if (nextUnit != null) draft.withFoodUnit(nextUnit) else recentMeal?.takeIf { confirmRecent }
    if (replacement != null && !saving) {
        fun cancelChange() {
            confirmRecent = false
            pendingUnit = null
        }
        AlertDialog(
            onDismissRequest = ::cancelChange,
            title = {
                Text(if (nextUnit != null) "단위를 ${nextUnit.label}로 바꿀까요?" else "최근 식사를 불러올까요?")
            },
            text = {
                Text(
                    if (nextUnit != null) {
                        "제공량과 섭취량이 지워집니다. 새 단위로 다시 입력해 주세요."
                    } else {
                        "종류, 제품명, 단위, 제공량을 최근 식사 값으로 바꾸고 섭취량은 비웁니다. " +
                            "작성 중인 관찰 시각과 메모는 유지됩니다."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = { applyFood(replacement); cancelChange() }) {
                    Text(if (nextUnit != null) "단위 변경" else "불러오기")
                }
            },
            dismissButton = { TextButton(onClick = ::cancelChange) { Text("취소") } },
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("저장하지 않고 나가시겠습니까?") },
            text = { Text("변경한 기록은 저장되지 않습니다.") },
            confirmButton = {
                TextButton(onClick = { confirmExit = false; onBack() }) { Text("변경 폐기") }
            },
            dismissButton = {
                TextButton(onClick = { confirmExit = false }) { Text("계속 작성") }
            },
        )
    }
}
