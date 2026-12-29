package com.haebi.petworld.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.haebi.petworld.ui.components.PetPrimaryButton
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun HealthPdfExport(lines: List<String>, enabled: Boolean = true, onWriting: (Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    // Do not put medical text into saved state or reconstruct it from a different preview.
    var pending by remember { mutableStateOf<List<String>?>(null) }
    var writing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val create = remember {
        object : ActivityResultContracts.CreateDocument("application/pdf") {
            override fun createIntent(context: Context, input: String): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    }
    val launcher = rememberLauncherForActivityResult(create) { uri ->
        val snapshot = pending
        pending = null
        when {
            uri == null -> message = "저장을 취소했어요."
            snapshot == null -> message = "미리보기를 다시 확인하고 저장해 주세요."
            uri.scheme != "content" -> message = "기기에서 다른 저장 위치를 선택해 주세요."
            !writing -> {
                writing = true
                onWriting(true)
                message = null
                scope.launch {
                    try {
                        exportHealthPdf(context, uri, snapshot)
                        message = "선택한 위치에 PDF를 저장했어요."
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: SecurityException) {
                        message = "선택한 위치에 쓸 수 없어요. 다른 위치를 선택해 주세요."
                    } catch (_: Exception) {
                        message = "저장하지 못했어요. 기기 저장 공간과 저장 위치를 확인해 주세요."
                    } finally {
                        writing = false
                        onWriting(false)
                    }
                }
            }
            else -> Unit
        }
    }
    Text("사진은 제외됩니다. 건강 정보가 담긴 PDF는 암호화되지 않으니 저장 위치를 확인해 주세요.",
        style = MaterialTheme.typography.bodyMedium)
    PetPrimaryButton(
        if (writing) "PDF 저장 중" else "미리보기 내용 PDF 저장",
        onClick = {
            if (enabled && !writing && pending == null && lines.isNotEmpty()) {
                pending = lines.toList()
                message = null
                try {
                    launcher.launch("PetWorld.pdf")
                } catch (_: Exception) {
                    pending = null
                    message = "저장 위치 선택기를 열지 못했어요. 다시 시도해 주세요."
                }
            }
        },
        enabled = enabled && lines.isNotEmpty() && !writing && pending == null,
    )
    message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
}

internal data class PdfLineSlice(val first: Int, val end: Int, val newPage: Boolean)

/** Ranges are half-open and contain whole lines, including lines wrapped inside a long word. */
internal fun healthPdfSlices(
    heights: List<Int>,
    available: Int,
    capacity: Int,
    keepAfter: Int = 0,
): List<PdfLineSlice> {
    require(capacity > 0 && available in 0..capacity && keepAfter >= 0)
    require(heights.all { it in 1..capacity })
    val result = mutableListOf<PdfLineSlice>()
    var room = available
    var first = 0
    val group = heights.sumOf { it.toLong() } + keepAfter
    while (first < heights.size) {
        val next = room < heights[first] || (first == 0 && group <= capacity && group > room)
        if (next) room = capacity
        var end = first
        while (end < heights.size && heights[end] <= room) room -= heights[end++]
        result.add(PdfLineSlice(first, end, next))
        first = end
    }
    return result
}

private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
private const val MARGIN = 44
private const val CONTENT_BOTTOM = 776
private const val CONTENT_HEIGHT = CONTENT_BOTTOM - MARGIN

private fun reportInk(size: Float, bold: Boolean = false, muted: Boolean = false) =
    TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textSize = size
        color = if (muted) Color.rgb(73, 81, 91) else Color.rgb(25, 30, 36)
    }

private class HealthPdfPages(private val pdf: PdfDocument) {
    private val title = reportInk(21f, bold = true)
    private val section = reportInk(14f, bold = true)
    private val metadata = reportInk(10f, muted = true)
    private val body = reportInk(11f)
    private val footer = reportInk(9f, muted = true)
    private var number = 0
    private var page: PdfDocument.Page? = null
    private var y = MARGIN

    fun finish() {
        page?.let { pdf.finishPage(it) }
        page = null
    }

    private fun begin() {
        finish()
        val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, ++number).create()
        val started = pdf.startPage(info)
        page = started
        val mark = "${number}쪽"
        started.canvas.drawText("PetWorld", MARGIN.toFloat(), 805f, footer)
        started.canvas.drawText(mark, PAGE_WIDTH - MARGIN - footer.measureText(mark), 805f, footer)
        y = MARGIN
    }

    fun paragraph(index: Int, source: String) {
        val heading = source.startsWith("■ ")
        val paint = when {
            index == 0 -> title
            heading -> section
            index == 1 -> metadata
            else -> body
        }
        val text = source.removePrefix("■ ").replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, PAGE_WIDTH - MARGIN * 2)
            .setIncludePad(true)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setLineSpacing(2f, 1.12f)
            .build()
        val heights = List(layout.lineCount) { layout.getLineBottom(it) - layout.getLineTop(it) }
        val gap = when {
            page == null -> 0
            heading -> 14
            index == 1 -> 6
            else -> 4
        }
        val slices = healthPdfSlices(
            heights, (CONTENT_BOTTOM - y - gap).coerceAtLeast(0), CONTENT_HEIGHT,
            keepAfter = if (heading || index == 0) 28 else 0,
        )
        for (slice in slices) {
            if (page == null || slice.newPage) begin() else y += gap
            val canvas = requireNotNull(page).canvas
            // Draw only this page's actual text, so PDF text extraction cannot repeat clipped lines.
            for (line in slice.first until slice.end) {
                val start = layout.getLineStart(line)
                var end = layout.getLineEnd(line)
                if (end > start && text[end - 1] == '\n') end--
                val baseline = y + layout.getLineBaseline(line) - layout.getLineTop(line)
                if (end > start) canvas.drawText(text, start, end, MARGIN.toFloat(), baseline.toFloat(), paint)
                y += heights[line]
            }
        }
    }
}

private suspend fun exportHealthPdf(context: Context, uri: Uri, lines: List<String>) {
    writeHealthPdf(lines) { context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException() }
}

internal suspend fun writeHealthPdf(lines: List<String>, open: () -> java.io.OutputStream): Int =
    withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        val pdf = PdfDocument()
        try {
            val pages = HealthPdfPages(pdf)
            try {
                lines.forEachIndexed { index, line ->
                    job.ensureActive()
                    pages.paragraph(index, line)
                }
            } finally {
                pages.finish()
            }
            job.ensureActive()
            open().use { pdf.writeTo(it) }
            pdf.pages.size
        } finally {
            pdf.close()
        }
    }
