package com.haebi.petworld.data

internal val speciesOptions = mapOf(
    PetSpecies.SMALL_MAMMAL to listOf("토끼", "햄스터", "기니피그", "친칠라", "페럿"),
    PetSpecies.BIRD to listOf("사랑앵무", "왕관앵무", "문조"),
    PetSpecies.REPTILE to listOf("레오파드게코", "크레스티드게코", "거북", "뱀"),
    PetSpecies.AMPHIBIAN to listOf("개구리", "도롱뇽", "아홀로틀"),
    PetSpecies.FISH to listOf("금붕어", "구피", "베타"),
    PetSpecies.INVERTEBRATE to listOf("새우", "달팽이", "곤충"),
)

internal val PetProfile.kind: String get() = speciesDetail.ifBlank { species.label }

internal fun PetProfile.identity(others: List<PetProfile>): String {
    val namesakes = others.filter { it.name == name }
    val tag = if (namesakes.size > 1) " · ${namesakes.indexOfFirst { it.id == id } + 1}번" else ""
    return "$name · $kind$tag"
}

// Versioned, editorially checked husbandry prompts. No prescribed intervals, doses or targets.
internal data class Suggestion(
    val key: String, val group: PetSpecies, val detail: String, val title: String,
    val reason: String, val reference: String, val reviewed: Boolean = false,
)

internal val careCatalog = listOf(
    Suggestion("walk-v1", PetSpecies.DOG, "", "산책 준비",
        "오늘의 컨디션과 날씨에 맞춰 산책할 수 있는지 살펴보세요. 걸은 시간은 활동 기록에 따로 남겨요.",
        "https://www.pdsa.org.uk/get-involved/our-campaigns/weigh-up/your-dog/your-dogs-body-shape/how-to-exercise-your-dog", true),
    Suggestion("litter-v1", PetSpecies.CAT, "", "화장실 상태 확인",
        "화장실을 편하게 쓸 수 있도록 오염된 곳을 살펴보세요. 배변을 직접 확인했을 때만 기록해요.",
        "https://www.cats.org.uk/help-and-advice/cat-behaviour/toileting", true),
    Suggestion("hay-v1", PetSpecies.SMALL_MAMMAL, "토끼", "건초 확인",
        "건초를 계속 먹을 수 있도록 남은 양과 상태를 확인해요.",
        "https://education.rspca.org.uk/en/web/rspca/adviceandwelfare/pets/rabbits/diet", true),
    Suggestion("rabbit-water-v1", PetSpecies.SMALL_MAMMAL, "토끼", "물그릇 확인",
        "깨끗한 물을 마실 수 있는지 살펴보세요. 물을 바꾼 양은 마신 양과 달라요.",
        "https://education.rspca.org.uk/en/web/rspca/adviceandwelfare/pets/rabbits/diet", true),
    Suggestion("rabbit-stool-v1", PetSpecies.SMALL_MAMMAL, "토끼", "배변 관찰",
        "평소와 비교할 수 있도록 배변 모습과 달라진 점을 메모해요.",
        "https://education.rspca.org.uk/en/web/rspca/adviceandwelfare/pets/rabbits/diet", true),
    Suggestion("bedding-v1", PetSpecies.SMALL_MAMMAL, "햄스터", "바닥재와 은신처 확인",
        "쉬는 공간에 오염된 바닥재나 남은 먹이가 있는지 확인해요.",
        "https://www.bluecross.org.uk/advice/hamster/hamster-care", true),
    Suggestion("budgie-v1", PetSpecies.BIRD, "사랑앵무", "물그릇과 횃대 확인",
        "마시는 물이 깨끗한지, 발을 딛는 횃대가 손상되지 않았는지 살펴보세요.",
        "https://www.petmd.com/bird/budgie-care-sheet", true),
    Suggestion("gecko-v1", PetSpecies.REPTILE, "레오파드게코", "사육장 온도 확인",
        "온도 차이를 비교할 수 있도록 측정한 위치와 온도를 함께 메모해요.",
        "https://www.rspca.org.uk/adviceandwelfare/pets/other/leopardgecko", true),
    Suggestion("goldfish-v1", PetSpecies.FISH, "금붕어", "수질과 여과기 확인",
        "여과기 작동 상태를 살펴보고 수질을 측정했다면 수조 이름과 결과를 메모해요.",
        "https://kb.rspca.org.au/categories/companion-animals/fish/how-should-i-care-for-my-goldfish", true),
)

internal fun suggestionsFor(
    pet: PetProfile, hidden: Set<String> = emptySet(), catalog: List<Suggestion> = careCatalog,
): List<Suggestion> = catalog.filter {
    !pet.isArchived && it.reviewed && it.key !in hidden &&
        pet.species == it.group && pet.speciesDetail == it.detail
}.take(3)
