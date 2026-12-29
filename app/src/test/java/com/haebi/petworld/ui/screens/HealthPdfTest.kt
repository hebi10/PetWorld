package com.haebi.petworld.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthPdfTest {
    @Test fun exactFitDoesNotCreateAnEmptyLastPage() {
        val slices = healthPdfSlices(listOf(16, 18, 16), 50, 60)
        assertEquals(listOf(PdfLineSlice(0, 3, false)), slices)
    }

    @Test fun headingStaysWithFirstContentLineWhenPageIsAlmostFull() {
        assertEquals(
            listOf(PdfLineSlice(0, 1, true)),
            healthPdfSlices(listOf(22), 31, 80, keepAfter = 18),
        )
        assertEquals(
            listOf(PdfLineSlice(0, 1, false)),
            healthPdfSlices(listOf(22), 40, 80, keepAfter = 18),
        )
    }

    @Test fun longParagraphKeepsEveryWrappedLineOnceAcrossPages() {
        val heights = List(2001) { 14 + it % 4 }
        val slices = healthPdfSlices(heights, 3, 710)
        assertTrue(slices.size > 40)
        assertEquals(heights.indices.toList(), slices.flatMap { (it.first until it.end).toList() })
        slices.forEach {
            assertTrue(it.newPage)
            assertTrue(heights.subList(it.first, it.end).sum() in 1..710)
        }
    }

    @Test fun aParagraphCanStartInTheSpaceLeftOnAPreviousPage() {
        val slices = healthPdfSlices(listOf(15, 14, 17, 15), 29, 46)
        assertEquals(listOf(PdfLineSlice(0, 2, false), PdfLineSlice(2, 4, true)), slices)
    }

    @Test fun impossibleLineHeightNeverLoopsOrSilentlyTruncates() {
        assertTrue(runCatching { healthPdfSlices(listOf(400), 0, 300) }.isFailure)
        assertTrue(healthPdfSlices(emptyList(), 0, 300).isEmpty())
    }
}
