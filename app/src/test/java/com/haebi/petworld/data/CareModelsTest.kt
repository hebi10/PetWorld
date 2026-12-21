package com.haebi.petworld.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CareModelsTest {
    private val now = 1_800_000_000_000L

    private fun draft(type: CareType, amount: String = "1") = CareDraft(
        petId = "pet-a",
        type = type,
        occurredAt = now - 1_000L,
        timezoneId = "Asia/Seoul",
        amount = amount,
    )

    @Test fun foodSeparatesServedConsumedAndUnknown() {
        val offered = draft(CareType.FOOD, "50.125").toEntity(now = now)
        assertEquals(50_125L, offered.foodServedMilli)
        assertNull(offered.foodConsumedMilli)
        assertEquals("제공 50.125g · 섭취 미측정", summarizeCare(CareType.FOOD, listOf(offered)))

        val confirmedNone = draft(CareType.FOOD, "50")
            .copy(consumedAmount = "0").toEntity(now = now)
        assertEquals(0L, confirmedNone.foodConsumedMilli)
        assertTrue(confirmedNone.displayValue().contains("섭취 0g"))
    }

    @Test fun foodMlPortionsPreserveUnitAndMeasuredConsumption() {
        val meal = draft(CareType.FOOD, "55.75")
            .copy(foodUnit = PortionUnit.ML, consumedAmount = "20.5")
            .toEntity(now = now)

        assertEquals("ML", meal.foodUnit)
        assertEquals(55_750L, meal.foodServedMilli)
        assertEquals(20_500L, meal.foodConsumedMilli)
        assertEquals("55.75", meal.toDraft().amount)
        assertEquals("20.5", meal.toDraft().consumedAmount)
        assertEquals(PortionUnit.ML, meal.toDraft().foodUnit)
        assertTrue(meal.displayValue().contains("제공 55.75mL · 섭취 20.5mL"))
    }

    @Test fun rejectsExcessConsumptionAndNegativeQuantity() {
        assertNotNull(CareValidation.error(
            draft(CareType.FOOD, "40").copy(consumedAmount = "50"), now
        ))
        assertNotNull(CareValidation.error(draft(CareType.FOOD, "-3"), now))
        assertNotNull(CareValidation.error(draft(CareType.FOOD, "1.1234"), now))
    }

    @Test fun mealQuantityErrorsNameTheInputThatNeedsCorrection() {
        val meal = draft(CareType.FOOD, "")
        assertEquals("제공량을 올바르게 입력해 주세요.", CareValidation.error(meal, now))
        assertEquals(FoodPortionError.PROVIDED_AMOUNT, CareValidation.foodPortionError(meal))
        val invalidConsumption = meal.copy(amount = "40", consumedAmount = "50")
        assertEquals("섭취량은 0 이상, 제공량 이하여야 합니다.", CareValidation.error(invalidConsumption, now))
        assertEquals(FoodPortionError.CONSUMED_OUT_OF_RANGE, CareValidation.foodPortionError(invalidConsumption))
    }

    @Test fun waterMissingAndMeasuredZeroStayDifferent() {
        val unknown = draft(CareType.WATER, "").copy(waterMeasured = false).toEntity(now = now)
        val measuredZero = draft(CareType.WATER, "0").toEntity(now = now)
        assertNull(unknown.waterMl)
        assertEquals(0L, measuredZero.waterMl)
        assertEquals("0mL · 미측정 1건", summarizeCare(CareType.WATER, listOf(unknown, measuredZero)))
    }

    @Test fun weightUsesWholeGramsAndRestoresInputUnit() {
        val weight = draft(CareType.WEIGHT, "4.615").toEntity(now = now)
        assertEquals(4_615L, weight.weightGrams)
        assertEquals("4.615kg", weight.displayValue())
        assertEquals("4.615", weight.toDraft().amount)
        assertNotNull(CareValidation.error(draft(CareType.WEIGHT, "0"), now))
    }

    @Test fun changingWeightUnitsNeverDropsTheSmallestReadingOrRoundsInvalidInput() {
        assertEquals("1", convertedWeightInput("0.001", WeightUnit.KG, WeightUnit.G))
        assertEquals("0.001", convertedWeightInput("1", WeightUnit.G, WeightUnit.KG))
        assertEquals("4.615", convertedWeightInput("4615", WeightUnit.G, WeightUnit.KG))
        assertEquals("", convertedWeightInput("", WeightUnit.KG, WeightUnit.G))
        assertNull(convertedWeightInput("0.0009", WeightUnit.KG, WeightUnit.G))
        assertNull(convertedWeightInput("1.2", WeightUnit.G, WeightUnit.KG))
        val small = draft(CareType.WEIGHT, "1").copy(weightUnit = WeightUnit.G).toEntity(now = now)
        assertEquals("1g", weightText(requireNotNull(small.weightGrams), small.weightUnit()))
        assertEquals("1g", small.displayValue())
        assertEquals("0.001kg", weightText(1, WeightUnit.KG))
    }

    @Test fun missingNumericValuesDoNotBecomeReportedZeroes() {
        val missing = draft(CareType.WEIGHT).toEntity(now = now).copy(weightGrams = null)
        val unknownDuration = draft(CareType.ACTIVITY).toEntity(now = now).copy(activityMinutes = null)
        assertEquals("체중 미측정", missing.displayValue())
        assertEquals("체중 미측정", summarizeCare(CareType.WEIGHT, listOf(missing)))
        assertEquals("놀이 시간 미측정", unknownDuration.displayValue())
        assertEquals("미측정 1건", summarizeCare(CareType.ACTIVITY, listOf(unknownDuration)))
    }

    @Test fun unknownConsumptionAndConfirmedZeroUseTheServedUnitWithoutInventingIntake() {
        val meal = draft(CareType.FOOD, "0.5").copy(foodUnit = PortionUnit.ML)
        assertTrue(isConfirmedNoIntake("0.0"))
        assertFalse(isConfirmedNoIntake(""))
        assertFalse(isConfirmedNoIntake("0.001"))
        val observations = listOf(meal.toEntity(now = now), meal.copy(consumedAmount = "0").toEntity(now = now))
        assertEquals("제공 1mL · 섭취 0mL (미측정 1건)", summarizeCare(CareType.FOOD, observations))
    }

    @Test fun extraTimeOrInvalidUnitsDoNotWrite() {
        val future = draft(CareType.ACTIVITY, "30").copy(occurredAt = now + 400_000L)
        assertNotNull(CareValidation.error(future, now))
        assertNull(CareValidation.error(draft(CareType.ACTIVITY, "30"), now))
        assertNotNull(CareValidation.error(draft(CareType.ELIMINATION, "0"), now))
    }

    @Test fun oversizedPastedQuantitiesCannotBecomeValidByDroppingTheLastDigit() {
        assertNotNull(CareValidation.error(draft(CareType.ELIMINATION, careNumberInput("1001")), now))
        assertNotNull(CareValidation.error(draft(CareType.ACTIVITY, careNumberInput("14401")), now))
        val extraDigits = careNumberInput("1.0000000000000000000000001")
        assertNotNull(CareValidation.error(draft(CareType.WEIGHT, extraDigits), now))
        assertNotNull(CareValidation.error(draft(CareType.FOOD).copy(consumedAmount = extraDigits), now))
        assertNotNull(CareValidation.error(draft(CareType.WATER, ""), now))
        assertEquals("0.001", careNumberInput("0.001"))
    }


    @Test fun latestRecordUsesOccurrenceAndOnlyTheSelectedPet() {
        val earliest = draft(CareType.FOOD).copy(occurredAt = now - 10_000L).toEntity(now = now)
        val latestMeal = draft(CareType.FOOD).toEntity(now = now - 500L)
        val foreignMeal = latestMeal.copy(petId = "pet-b", occurredAt = now, createdAt = now)
        val water = draft(CareType.WATER).toEntity(now = now)

        val latest = latestCareByType(listOf(earliest, foreignMeal, water, latestMeal), "pet-a")

        assertEquals(mapOf("FOOD" to latestMeal, "WATER" to water), latest)
        assertTrue(latestCareByType(listOf(earliest), "pet-without-records").isEmpty())
    }

    @Test fun stoolConditionIsOptionalAndBelongsOnlyToStoolRecords() {
        val stool = draft(CareType.ELIMINATION).copy(eliminationKind = EliminationKind.STOOL)
        val observed = stool.copy(stoolCondition = StoolCondition.SOFT).toEntity(now = now)

        assertEquals("SOFT", observed.stoolCondition)
        assertEquals(StoolCondition.SOFT, observed.toDraft().stoolCondition)
        assertEquals("대변 1회 · 무름", observed.displayValue())
        assertNull(stool.toEntity(now = now).stoolCondition)
        assertNull(observed.copy(stoolCondition = null).toDraft().stoolCondition)
        assertNotNull(CareValidation.error(
            stool.copy(eliminationKind = EliminationKind.URINE, stoolCondition = StoolCondition.SOFT), now
        ))
    }

    @Test fun eliminationSummaryDistinguishesEachMissingKind() {
        val urine = draft(CareType.ELIMINATION).toEntity(now = now)
        val stool = draft(CareType.ELIMINATION, "2")
            .copy(eliminationKind = EliminationKind.STOOL).toEntity(now = now)

        assertEquals("소변 1회 · 대변 기록 없음", summarizeCare(CareType.ELIMINATION, listOf(urine)))
        assertEquals("소변 기록 없음 · 대변 2회", summarizeCare(CareType.ELIMINATION, listOf(stool)))
        assertEquals("소변 1회 · 대변 2회", summarizeCare(CareType.ELIMINATION, listOf(stool, urine)))
        assertEquals("기록 없음", summarizeCare(CareType.ELIMINATION, emptyList()))
    }

    @Test fun summaryUsesOnlyCorrectRecordTypeAndDate() {
        val food = draft(CareType.FOOD, "25").toEntity(now = now)
        val water = draft(CareType.WATER, "120").toEntity(now = now)
        val all = listOf(food, water)
        assertEquals("120mL", summarizeCare(CareType.WATER, all))
        assertEquals("기록 없음", summarizeCare(CareType.WEIGHT, all))
        val expectedDay = java.time.Instant.ofEpochMilli(food.occurredAt)
            .atZone(ZoneId.of("Asia/Seoul")).toLocalDate()
        assertEquals(expectedDay, food.localDate())
    }
}
