package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.FoodKind
import com.haebi.petworld.data.PortionUnit
import com.haebi.petworld.data.toDraft
import com.haebi.petworld.data.toEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CareFoodInputTest {
    private val now = 1_800_000_000_000L
    private val draft = CareDraft(
        petId = "cat",
        type = CareType.FOOD,
        occurredAt = now,
        timezoneId = "Asia/Seoul",
    )
    private val recent = draft.copy(
        occurredAt = now - 86_400_000L,
        timezoneId = "UTC",
        foodKind = FoodKind.WET,
        foodProductName = "참치",
        foodUnit = PortionUnit.ML,
        amount = "40.125",
        consumedAmount = "30",
        note = "어제",
    ).toEntity(now = now - 86_400_000L)

    @Test
    fun recentFoodCopiesOnlyServingFieldsAndStartsANewRecord() {
        val started = draft.copy(amount = "20", consumedAmount = "15", note = "오늘")
        val loaded = checkNotNull(started.withRecentFood(recent.copy(photoFile = "old.jpg")))
        assertEquals(
            draft.copy(
                foodKind = FoodKind.WET,
                foodProductName = "참치",
                foodUnit = PortionUnit.ML,
                amount = "40.125",
                note = "오늘",
            ),
            loaded,
        )
        val saved = loaded.toEntity(now = now)
        assertNotEquals(recent.id, saved.id)
        assertNull(saved.foodConsumedMilli)
        assertNull(saved.photoFile)
        assertEquals(now, saved.occurredAt)
    }

    @Test
    fun recentFoodRejectsEditsOtherPetsAndIncompleteOrUnrelatedRecords() {
        assertNull(recent.toDraft().withRecentFood(recent))
        assertNull(draft.copy(type = CareType.WATER).withRecentFood(recent))
        assertNull(draft.withRecentFood(null))
        assertNull(draft.withRecentFood(recent.copy(petId = "dog")))
        assertNull(draft.withRecentFood(recent.copy(type = CareType.WATER.name)))
        assertNull(draft.withRecentFood(recent.copy(foodUnit = "unknown")))
        assertNull(draft.withRecentFood(recent.copy(foodKind = null)))
        assertNull(draft.withRecentFood(recent.copy(foodServedMilli = null)))
        assertNull(draft.withRecentFood(recent.copy(foodServedMilli = 0L)))
    }

    @Test
    fun onlyServingChangesWhenAddingAnExactPortion() {
        val meal = draft.copy(amount = "40.125", consumedAmount = "30", foodUnit = PortionUnit.ML)
        val first = checkNotNull(meal.addServing(10))
        assertEquals(meal.copy(amount = "50.125"), first)
        assertEquals(meal.copy(amount = "80.125"), first.addServing(30))
        assertEquals(draft.copy(amount = "10"), draft.addServing(10))
        assertEquals("1000000", draft.copy(amount = "999970").addServing(30)?.amount)
        assertNull(draft.copy(amount = "999970.001").addServing(30))
        assertNull(draft.copy(amount = "4.1234").addServing(10))
        assertNull(draft.copy(amount = "잘못된 값").addServing(10))
    }

    @Test
    fun changingUnitClearsBothQuantitiesButKeepingItChangesNothing() {
        val meal = draft.copy(amount = "40", consumedAmount = "0", foodProductName = "사료")
        assertEquals(meal, meal.withFoodUnit(PortionUnit.G))
        assertEquals(
            draft.copy(foodUnit = PortionUnit.ML, foodProductName = "사료"),
            meal.withFoodUnit(PortionUnit.ML),
        )
        assertEquals(0L, meal.toEntity(now = now).foodConsumedMilli)
        assertNull(meal.copy(consumedAmount = "").toEntity(now = now).foodConsumedMilli)
    }
}
