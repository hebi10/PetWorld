package com.haebi.petworld.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape

private val PetShapes = Shapes(
    extraSmall = RoundedCornerShape(PetCorners.label),
    small = RoundedCornerShape(PetCorners.control),
    medium = RoundedCornerShape(PetCorners.control),
    large = RoundedCornerShape(PetCorners.group),
    extraLarge = RoundedCornerShape(PetCorners.sheet),
)

@Composable
fun PetWorldTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = themeMode.shouldUseDark(isSystemInDarkTheme())

    MaterialTheme(
        colorScheme = if (darkTheme) DarkPetColorScheme else LightPetColorScheme,
        typography = PetTypography,
        shapes = PetShapes,
        content = content,
    )
}
