package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.CareValidation
import com.haebi.petworld.data.FoodKind
import com.haebi.petworld.data.PortionUnit
import com.haebi.petworld.data.milliText
import com.haebi.petworld.data.room.CareEntity
import java.math.BigDecimal

// Reuse serving details only. A meal's consumption is a separate observation.
internal fun CareDraft.withRecentFood(recent: CareEntity?): CareDraft? {
    if (id != null || type != CareType.FOOD || recent == null ||
        recent.petId != petId || recent.type != CareType.FOOD.name
    ) return null
    val kind = FoodKind.entries.firstOrNull { it.name == recent.foodKind } ?: return null
    val unit = PortionUnit.entries.firstOrNull { it.name == recent.foodUnit } ?: return null
    val served = recent.foodServedMilli ?: return null
    return copy(
        foodKind = kind,
        foodProductName = recent.foodProductName.orEmpty(),
        foodUnit = unit,
        amount = milliText(served),
        consumedAmount = "",
    ).takeIf { CareValidation.foodPortionError(it) == null }
}

internal fun CareDraft.withFoodUnit(unit: PortionUnit): CareDraft =
    if (unit == foodUnit) this else copy(foodUnit = unit, amount = "", consumedAmount = "")

// Intake may still be in progress. Validate just the serving before and after each increase.
internal fun CareDraft.addServing(step: Int): CareDraft? {
    if (type != CareType.FOOD || step <= 0) return null
    val serving = copy(consumedAmount = "")
    val current = when {
        amount.isBlank() -> BigDecimal.ZERO
        CareValidation.foodPortionError(serving) != null -> return null
        else -> BigDecimal(amount.trim())
    }
    val increased = current.add(BigDecimal.valueOf(step.toLong())).stripTrailingZeros().toPlainString()
    if (CareValidation.foodPortionError(serving.copy(amount = increased)) != null) return null
    return copy(amount = increased)
}
