package com.haebi.petworld.data

import java.time.LocalDate
import java.util.UUID

enum class PetSpecies(val label: String) {
    CAT("고양이"), DOG("강아지"), OTHER("기타"),
    SMALL_MAMMAL("소동물"), BIRD("조류"), REPTILE("파충류"), AMPHIBIAN("양서류"),
    FISH("어류"), INVERTEBRATE("무척추동물")
}

enum class PetSex(val label: String) {
    UNKNOWN("모름"), FEMALE("암컷"), MALE("수컷")
}

enum class NeuterStatus(val label: String) {
    UNKNOWN("모름"), YES("완료"), NO("하지 않음")
}

enum class BirthMode(val label: String) {
    UNKNOWN("모름"), EXACT("생일"), ESTIMATED("추정 나이")
}

data class AdoptionChecklist(
    val vaccinationHistoryChecked: Boolean = false,
    val nextVaccinationDate: LocalDate? = null,
    val firstCheckupBooked: Boolean = false,
    val clinicName: String = "",
    val clinicPhone: String = "",
)

internal fun AdoptionChecklist.validationError(): String? {
    val name = clinicName.trim()
    val phone = clinicPhone.trim()
    return when {
        name.length > 80 -> "병원 이름은 80자 이내로 입력해 주세요."
        phone.isEmpty() && name.isNotEmpty() -> "병원 전화번호를 입력해 주세요."
        phone.isNotEmpty() && (
            phone.length > 40 || !phone.matches(Regex("[+]?[0-9 ()-]+")) ||
                phone.count { it in '0'..'9' } !in 3..20
            ) -> "병원 전화번호를 확인해 주세요."
        nextVaccinationDate?.let { it.year !in 1900..9999 } == true -> "접종 날짜를 확인해 주세요."
        else -> null
    }
}

data class PetProfile(
    val id: String,
    val name: String,
    val species: PetSpecies,
    val breed: String = "",
    val birthday: String? = null,
    val estimatedAgeYears: Int? = null,
    val sex: PetSex = PetSex.UNKNOWN,
    val neuterStatus: NeuterStatus = NeuterStatus.UNKNOWN,
    val notes: String = "",
    val photoFile: String? = null,
    val isArchived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val adoptionChecklist: AdoptionChecklist = AdoptionChecklist(),
    val speciesDetail: String = "",
)

data class PetDraft(
    val id: String? = null,
    val name: String,
    val species: PetSpecies,
    val breed: String,
    val birthMode: BirthMode,
    val birthday: String?,
    val estimatedAgeYears: String,
    val sex: PetSex,
    val neuterStatus: NeuterStatus,
    val notes: String,
    val newPhotoUri: String? = null,
    val removePhoto: Boolean = false,
    val speciesDetail: String = "",
)

object PetValidation {
    fun nameError(name: String): String? {
        val value = name.trim()
        return when {
            value.isBlank() -> "이름을 입력해 주세요."
            value.length > 40 -> "이름은 40자 이내로 입력해 주세요."
            else -> null
        }
    }

    fun error(draft: PetDraft, today: LocalDate = LocalDate.now()): String? {
        nameError(draft.name)?.let { return it }
        if (draft.speciesDetail.trim().length > 60) return "세부 종은 60자 이내로 입력해 주세요."
        if (draft.breed.length > 80) return "품종은 80자 이내로 입력해 주세요."
        if (draft.notes.length > 2_000) return "주의사항은 2,000자 이내로 입력해 주세요."
        if (draft.birthMode == BirthMode.EXACT) {
            val date = try { LocalDate.parse(draft.birthday.orEmpty()) } catch (_: Exception) { null }
            if (date == null || date.isAfter(today) || date.year < 1900) {
                return "생일을 올바르게 선택해 주세요."
            }
        }
        if (draft.birthMode == BirthMode.ESTIMATED) {
            val years = draft.estimatedAgeYears.toIntOrNull()
            if (years == null || years !in 0..100) {
                return "추정 나이는 0~100세 사이로 입력해 주세요."
            }
        }
        return null
    }
}

fun PetProfile.birthMode(): BirthMode = when {
    birthday != null -> BirthMode.EXACT
    estimatedAgeYears != null -> BirthMode.ESTIMATED
    else -> BirthMode.UNKNOWN
}

fun PetProfile.ageLabel(today: LocalDate = LocalDate.now()): String {
    if (birthday != null) {
        val birth = runCatching { LocalDate.parse(birthday) }.getOrNull()
            ?: return "나이 미상"
        val years = java.time.Period.between(birth, today).years
        return if (years >= 0) "만 ${years}세" else "나이 미상"
    }
    return if (estimatedAgeYears != null) "약 ${estimatedAgeYears}세 (등록 시점)"
    else "나이 미상"
}

fun chooseActivePet(profiles: List<PetProfile>, preferredId: String?): PetProfile? =
    profiles.firstOrNull { !it.isArchived && it.id == preferredId }
        ?: profiles.firstOrNull { !it.isArchived }
