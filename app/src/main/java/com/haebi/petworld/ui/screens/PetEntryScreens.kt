package com.haebi.petworld.ui.screens

import android.app.DatePickerDialog
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.haebi.petworld.data.BirthMode
import com.haebi.petworld.data.NeuterStatus
import com.haebi.petworld.data.PetDraft
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.PetSex
import com.haebi.petworld.data.PetSpecies
import com.haebi.petworld.data.PetValidation
import com.haebi.petworld.data.birthMode
import com.haebi.petworld.data.speciesOptions
import com.haebi.petworld.ui.components.PetAvatar
import com.haebi.petworld.ui.components.PetFormOptions
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.theme.PetSpacing
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun PetWelcomeScreen(
    archivedCount: Int,
    onStart: () -> Unit,
    onManageArchived: () -> Unit,
    backupUi: PetBackupUiState,
    onPickRestore: () -> Unit,
    onLocatePhoto: (String, String?) -> Unit,
) {
    var later by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(PetSpacing.xLarge),
        verticalArrangement = Arrangement.spacedBy(PetSpacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = PetSpacing.xLarge),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
        ) {
            Text(
                when {
                    archivedCount > 0 -> "활성 프로필이 없어요"
                    later -> "오늘의 돌봄"
                    else -> "첫 반려동물을 등록해 주세요"
                },
                style = MaterialTheme.typography.headlineLarge,
            )
            Text(
                when {
                    archivedCount > 0 -> "보관한 프로필을 다시 꺼내거나 새로 등록해 주세요."
                    later -> "반려동물을 등록하면 일정과 생활 기록을 이곳에서 볼 수 있어요."
                    else -> "이름과 종류를 알려주시면 먼저 챙길 일을 제안해 드려요."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PetPrimaryButton(label = "반려동물 등록", onClick = onStart, modifier = Modifier.fillMaxWidth())
        if (archivedCount > 0) {
            PetSecondaryButton(
                label = "보관한 프로필 보기 (${archivedCount})",
                onClick = onManageArchived,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        PetBackupSection(backupUi, onPickRestore, onLocatePhoto, canExport = archivedCount > 0)
        if (!later && archivedCount == 0) TextButton(onClick = { later = true }) { Text("나중에 하기") }
        Text("기록은 이 기기에 저장돼요.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PetProfileEditor(
    existing: PetProfile?,
    photoStore: PetPhotoStore,
    onSave: suspend (PetDraft) -> Result<PetProfile>,
    onSaved: (PetProfile) -> Unit,
    onBack: () -> Unit,
) {
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var species by rememberSaveable(existing?.id) { mutableStateOf(existing?.species) }
    var speciesDetail by rememberSaveable(existing?.id) { mutableStateOf(existing?.speciesDetail.orEmpty()) }
    var custom by rememberSaveable(existing?.id) {
        mutableStateOf(speciesDetail.isNotEmpty() && speciesDetail !in speciesOptions[species].orEmpty())
    }
    var showMore by rememberSaveable(existing?.id) { mutableStateOf(existing != null) }
    var breed by rememberSaveable(existing?.id) { mutableStateOf(existing?.breed.orEmpty()) }
    var birthMode by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.birthMode() ?: BirthMode.UNKNOWN)
    }
    var birthday by rememberSaveable(existing?.id) { mutableStateOf(existing?.birthday.orEmpty()) }
    var ageYears by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.estimatedAgeYears?.toString().orEmpty())
    }
    var sex by rememberSaveable(existing?.id) { mutableStateOf(existing?.sex ?: PetSex.UNKNOWN) }
    var neuter by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.neuterStatus ?: NeuterStatus.UNKNOWN)
    }
    var notes by rememberSaveable(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var photoUri by rememberSaveable(existing?.id) { mutableStateOf<String?>(null) }
    var removePhoto by rememberSaveable(existing?.id) { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var nameWasFocused by remember { mutableStateOf(false) }
    var nameWasBlurred by rememberSaveable(existing?.id) { mutableStateOf(false) }
    var attemptedSave by rememberSaveable(existing?.id) { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val formScrollState = rememberScrollState()
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            photoUri = uri.toString()
            removePhoto = false
        }
    }

    val draft = PetDraft(
        id = existing?.id,
        name = name,
        species = species ?: PetSpecies.OTHER,
        speciesDetail = speciesDetail,
        breed = breed,
        birthMode = birthMode,
        birthday = birthday.takeIf { birthMode == BirthMode.EXACT },
        estimatedAgeYears = ageYears,
        sex = sex,
        neuterStatus = neuter,
        notes = notes,
        newPhotoUri = photoUri,
        removePhoto = removePhoto,
    )
    val nameError = if (nameWasBlurred || attemptedSave) PetValidation.nameError(name) else null
    val isDirty = photoUri != null || removePhoto ||
        name != existing?.name.orEmpty() || breed != existing?.breed.orEmpty() ||
        species != existing?.species || speciesDetail != existing?.speciesDetail.orEmpty() ||
        birthMode != (existing?.birthMode() ?: BirthMode.UNKNOWN) ||
        (birthMode == BirthMode.EXACT && birthday != existing?.birthday.orEmpty()) ||
        (birthMode == BirthMode.ESTIMATED && ageYears != existing?.estimatedAgeYears?.toString().orEmpty()) ||
        sex != (existing?.sex ?: PetSex.UNKNOWN) ||
        neuter != (existing?.neuterStatus ?: NeuterStatus.UNKNOWN) ||
        notes != existing?.notes.orEmpty()
    fun requestBack() {
        if (isSaving) return
        if (isDirty) confirmExit = true else onBack()
    }

    BackHandler { requestBack() }

    Column(
        modifier = Modifier.fillMaxSize().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.weight(1f)
                .widthIn(max = PetSpacing.careFormMaxWidth)
                .fillMaxWidth()
                .verticalScroll(formScrollState)
                .padding(PetSpacing.large),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (existing == null) "반려동물 등록" else "프로필 수정",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineMedium,
                )
                TextButton(onClick = ::requestBack, enabled = !isSaving) { Text("닫기") }
            }

            OutlinedTextField(
                value = name, onValueChange = { name = it.take(41) },
                label = { Text("이름 (필수)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
                    if (nameWasFocused && !focus.isFocused) nameWasBlurred = true
                    nameWasFocused = focus.isFocused
                },
                isError = nameError != null,
                supportingText = if (nameError != null) {
                    { Text(nameError, color = MaterialTheme.colorScheme.error) }
                } else null,
                enabled = !isSaving,
            )
            PetFormOptions(
                title = "종류 (필수)", options = PetSpecies.entries.filterNot { it == PetSpecies.OTHER } + PetSpecies.OTHER,
                selected = species, label = { it.label }, enabled = !isSaving, onSelect = {
                    if (species != it) {
                        species = it
                        speciesDetail = ""
                        custom = false
                    }
                },
            )
            if (species != null && species != PetSpecies.DOG && species != PetSpecies.CAT) {
                val options = speciesOptions[species].orEmpty()
                PetFormOptions(
                    title = "세부 종", options = options + listOf("잘 모르겠어요", "직접 입력"),
                    selected = if (custom) "직접 입력" else speciesDetail.ifBlank { "잘 모르겠어요" },
                    label = { it }, enabled = !isSaving,
                    onSelect = {
                        custom = it == "직접 입력"
                        speciesDetail = it.takeIf { name -> name in options }.orEmpty()
                    },
                )
                if (custom) OutlinedTextField(
                    value = speciesDetail, onValueChange = { speciesDetail = it.take(61) },
                    label = { Text("세부 종 직접 입력") }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, enabled = !isSaving,
                )
            }
            if (existing != null && (species != existing.species || speciesDetail.trim() != existing.speciesDetail)) {
                Text("종류를 변경하면 이전 종에서 제안받은 일정과 알림은 일시 정지돼요. 직접 만든 일정과 기록은 유지돼요.",
                    color = MaterialTheme.colorScheme.error)
            }
            TextButton(onClick = { showMore = !showMore }) {
                Text(if (showMore) "추가 정보 접기" else "사진과 추가 정보 입력 (선택)")
            }
            if (showMore) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PetSpacing.large)) {
                    PetAvatar(
                        photoStore = photoStore,
                        name = name.ifBlank { "반려동물" },
                        photoFile = existing?.photoFile.takeUnless { removePhoto },
                        previewUri = photoUri,
                        size = 64.dp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                        PetSecondaryButton(
                            label = "사진 선택",
                            enabled = !isSaving,
                            onClick = {
                                picker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        )
                        if (photoUri != null || (existing?.photoFile != null && !removePhoto)) {
                            TextButton(onClick = {
                                photoUri = null
                                removePhoto = true
                            }, enabled = !isSaving) { Text("사진 제거") }
                        }
                    }
                }

                OutlinedTextField(
                    value = breed, onValueChange = { breed = it.take(81) },
                    label = { Text("품종 (선택)") },
                    singleLine = true, enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )
                PetFormOptions(
                    title = "나이 정보", options = BirthMode.entries,
                    selected = birthMode, label = { it.label }, enabled = !isSaving, onSelect = { birthMode = it },
                )
                when (birthMode) {
                    BirthMode.EXACT -> {
                        PetSecondaryButton(
                            label = if (birthday.isBlank()) "생일 선택" else "생일: $birthday",
                            onClick = {
                                val initial = runCatching { LocalDate.parse(birthday) }
                                    .getOrDefault(LocalDate.now())
                                DatePickerDialog(
                                    context,
                                    { _, y, m, d ->
                                        birthday = LocalDate.of(y, m + 1, d)
                                            .format(DateTimeFormatter.ISO_LOCAL_DATE)
                                    },
                                    initial.year, initial.monthValue - 1, initial.dayOfMonth,
                                ).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
                            },
                            enabled = !isSaving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    BirthMode.ESTIMATED -> OutlinedTextField(
                        value = ageYears,
                        onValueChange = { ageYears = it.filter(Char::isDigit).take(3) },
                        label = { Text("추정 나이 (세)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    BirthMode.UNKNOWN -> Unit
                }
                PetFormOptions(
                    title = "성별", options = PetSex.entries,
                    selected = sex, label = { it.label }, enabled = !isSaving, onSelect = { sex = it },
                )
                if (species in setOf(PetSpecies.CAT, PetSpecies.DOG, PetSpecies.SMALL_MAMMAL) ||
                    neuter != NeuterStatus.UNKNOWN) PetFormOptions(
                    title = "중성화 여부", options = NeuterStatus.entries,
                    selected = neuter, label = { it.label }, enabled = !isSaving, onSelect = { neuter = it },
                )
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it.take(2001) },
                    label = { Text("주의사항·메모 (선택)") },
                    minLines = 3, maxLines = 6,
                    enabled = !isSaving, modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "프로필과 일상 기록은 기기에 저장됩니다. 일정과 알림은 직접 선택할 수 있어요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(
            modifier = Modifier.widthIn(max = PetSpacing.careFormMaxWidth)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = PetSpacing.large, vertical = PetSpacing.small),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
        ) {
            if (error != null) {
                Text(error.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
            }
            PetPrimaryButton(
                label = if (isSaving) "저장 중..." else if (existing == null) "등록 완료" else "변경 사항 저장",
                modifier = Modifier.fillMaxWidth(),
                enabled = !isSaving,
                onClick = {
                    attemptedSave = true
                    val validation = PetValidation.error(draft) ?: when {
                        species == null -> "종류를 선택해 주세요."
                        custom && speciesDetail.isBlank() -> "세부 종을 입력하거나 ‘잘 모르겠어요’를 선택해 주세요."
                        else -> null
                    }
                    if (validation != null) {
                        val invalidName = validation == PetValidation.nameError(name)
                        error = validation.takeUnless { invalidName }
                        if (invalidName) {
                            scope.launch { formScrollState.scrollTo(0) }
                        }
                    } else {
                        error = null
                        isSaving = true
                        scope.launch {
                            val result = onSave(draft)
                            isSaving = false
                            result.fold(
                                onSuccess = { onSaved(it) },
                                onFailure = { error = it.message ?: "프로필을 저장하지 못했습니다." },
                            )
                        }
                    }
                },
            )
        }
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("변경 내용을 폐기할까요?") },
            text = { Text("저장하지 않은 프로필 정보는 사라집니다.") },
            confirmButton = {
                TextButton(onClick = { confirmExit = false; onBack() }) { Text("변경 폐기") }
            },
            dismissButton = {
                TextButton(onClick = { confirmExit = false }) { Text("계속 작성") }
            },
        )
    }
}
