package com.haebi.petworld.ui.theme

import androidx.compose.ui.unit.dp

internal object PetCorners {
    val label = 6.dp
    val control = 12.dp
    val group = 16.dp
    val sheet = 20.dp
}

object PetSpacing {
    val xSmall = 4.dp
    val small = 8.dp
    val medium = 12.dp
    val large = 16.dp
    val xLarge = 24.dp
    val xxLarge = 32.dp
    val minTouchTarget = 48.dp
    val contentMaxWidth = 760.dp
    val expandedContentMaxWidth = 1120.dp
    val careFormMaxWidth = 520.dp
}

fun useCompactPetLayout(screenWidthDp: Int, fontScale: Float): Boolean =
    screenWidthDp < 400 || fontScale >= 1.3f

fun useExpandedPetLayout(screenWidthDp: Int, fontScale: Float): Boolean =
    screenWidthDp >= 600 && fontScale < 1.3f
