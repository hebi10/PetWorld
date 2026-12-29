package com.haebi.petworld.ui.icons

import com.haebi.petworld.data.CareType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PetIconsTest {
    @Test
    fun navigationIncludesFiveUniqueOutlinedSymbols() {
        assertEquals(5, PetIcons.navigation.size)
        assertEquals(5, PetIcons.navigation.toSet().size)
    }

    @Test
    fun quickEntryUsesTheSameOrderAndSymbolsAsHome() {
        assertEquals(
            listOf(CareType.FOOD, CareType.WATER, CareType.ELIMINATION, CareType.ACTIVITY, CareType.WEIGHT),
            PetIcons.careOptions.map { it.first },
        )
        assertEquals(PetIcons.daily, PetIcons.careOptions.map { it.second })
        assertEquals(PetIcons.navigation.size, PetIcons.selectedNavigation.size)
    }

    @Test
    fun allFiveDailyRecordsHaveIcons() {
        assertEquals(5, PetIcons.daily.size)
        assertEquals(5, PetIcons.daily.toSet().size)
        assertFalse(PetIcons.daily.any { it.name.isBlank() })
    }
}
