package app.farmeez.go.data.report

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// docs/02 §15 — formatted PDF export for printing/sharing, pure android.graphics.pdf
// (no third-party lib). Writes to cacheDir/reports/ so FileProvider cache-path shares it.
// build49 — farm header block (name + date range), light warm paper tint, day-first dates.
// build59 — the page follows the app's dark/light theme setting (Settings > Appearance).
object PdfExporter {

    private const val PAGE_MARGIN = 40
    private const val ROW_HEIGHT = 22
    private const val HEADER_HEIGHT = 30
    private const val FOOTER_HEIGHT = 24

    fun exportPdf(
        context: Context,
        table: ReportTable,
        farmName: String? = null,
        rangeLabel: String? = null,
        dark: Boolean = false
    ): File {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val slug = table.title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val file = File(dir, "$slug-$stamp.pdf")

        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 portrait
        var rowIndex = 0
        var pageNumber = 1

        while (rowIndex < table.rows.size || pageNumber == 1) {
            val page = document.startPage(pageInfo)
            rowIndex += drawPage(page, table, rowIndex, pageNumber, farmName, rangeLabel, dark)
            document.finishPage(page)
            pageNumber++
        }

        try {
            FileOutputStream(file).use { document.writeTo(it) }
        } finally {
            document.close()
        }
        return file
    }

    private fun drawPage(
        page: PdfDocument.Page,
        table: ReportTable,
        startRow: Int,
        pageNumber: Int,
        farmName: String?,
        rangeLabel: String?,
        dark: Boolean
    ): Int {
        val canvas = page.canvas
        val width = page.info.pageWidth
        val height = page.info.pageHeight

        // Theme-aware page palette (docs/03 §2): light = warm rice-parchment, dark =
        // paddy-green OLED blacks with high-contrast text.
        val pageBg = if (dark) Color.rgb(0x0C, 0x1A, 0x10) else Color.rgb(0xFC, 0xFA, 0xF3)
        val titleColor = if (dark) Color.rgb(0xF2, 0xEF, 0xE6) else Color.rgb(0x1A, 0x2E, 0x1E)
        val farmColor = if (dark) Color.rgb(0x5E, 0xA8, 0x4A) else Color.rgb(0x4C, 0x7A, 0x3D)
        val cellColor = if (dark) Color.rgb(0xF2, 0xEF, 0xE6) else Color.rgb(0x22, 0x24, 0x22)
        val stripeColor = if (dark) Color.rgb(0x1A, 0x2E, 0x1E) else Color.rgb(0xF0, 0xF4, 0xEC)
        val footerColor = if (dark) Color.rgb(0xA8, 0xB3, 0xA3) else Color.rgb(0x88, 0x88, 0x88)
        canvas.drawRect(
            0f, 0f, width.toFloat(), height.toFloat(),
            Paint().apply { color = pageBg }
        )

        val titlePaint = Paint().apply {
            color = titleColor
            textSize = 20f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val farmPaint = Paint().apply {
            color = farmColor
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val headerPaint = Paint().apply {
            color = Color.WHITE
            textSize = 11f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val cellPaint = Paint().apply {
            color = cellColor
            textSize = 10f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val footerPaint = Paint().apply {
            color = footerColor
            textSize = 8f
        }
        // Thai glyphs render via the system sans-serif fallback; keep the same typeface so
        // mixed EN/TH rows align on one line height.
        cellPaint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)

        // Farm header block: name → title → range + generated-at (day-first).
        var y = 26f
        if (!farmName.isNullOrBlank()) {
            canvas.drawText(farmName, PAGE_MARGIN.toFloat(), y, farmPaint)
            y += 18f
        }
        canvas.drawText(table.title, PAGE_MARGIN.toFloat(), y, titlePaint)
        y += 16f
        val now = SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date())
        val rangePart = rangeLabel?.takeIf { it.isNotBlank() }?.let { "Range: $it   " } ?: ""
        footerPaint.textSize = 9f
        canvas.drawText("${rangePart}Generated: $now", PAGE_MARGIN.toFloat(), y, footerPaint)
        y += 10f

        // Header band
        val headerTop = y.toInt()
        val headerBottom = headerTop + HEADER_HEIGHT
        canvas.drawRect(
            PAGE_MARGIN.toFloat(), headerTop.toFloat(),
            (width - PAGE_MARGIN).toFloat(), headerBottom.toFloat(),
            Paint().apply { color = Color.rgb(0x4C, 0x7A, 0x3D) } // rice-leaf green
        )
        var x = PAGE_MARGIN
        table.headers.forEach { header ->
            val colW = columnWidth(table.headers.size, width)
            canvas.drawText(
                ellipsize(header, headerPaint, colW - CELL_PADDING * 2),
                x.toFloat(), (headerTop + 20).toFloat(), headerPaint
            )
            x += colW
        }

        // Rows (striped), skipping to this page's start — fit only what the page holds so
        // the pagination advance never skips rows (previously rows lost on short pages).
        val maxRows = (height - FOOTER_HEIGHT - headerBottom) / ROW_HEIGHT
        val visibleRows = table.rows.drop(startRow).take(maxRows)
        visibleRows.forEachIndexed { idx, row ->
            val rowTop = headerBottom + idx * ROW_HEIGHT
            if (idx % 2 == 1) {
                canvas.drawRect(
                    PAGE_MARGIN.toFloat(), rowTop.toFloat(),
                    (width - PAGE_MARGIN).toFloat(), (rowTop + ROW_HEIGHT).toFloat(),
                    Paint().apply { color = stripeColor }
                )
            }
            var cx = PAGE_MARGIN
            val colW = columnWidth(table.headers.size, width)
            row.forEachIndexed { _, cell ->
                val text = cell.ifEmpty { "—" }
                // Fixed column widths: long/Thai names must be ellipsized or they bleed into
                // the next column and corrupt the printed report.
                canvas.drawText(
                    ellipsize(text, cellPaint, colW - CELL_PADDING * 2),
                    (cx + CELL_PADDING).toFloat(), (rowTop + 16).toFloat(), cellPaint
                )
                cx += colW
            }
        }

        // Footer
        canvas.drawText(
            "Page $pageNumber",
            (width - PAGE_MARGIN - 40).toFloat(),
            (height - 10).toFloat(),
            footerPaint
        )
        return visibleRows.size
    }

    private fun columnWidth(columnCount: Int, pageWidth: Int): Int {
        if (columnCount == 0) return 0
        val usable = pageWidth - 2 * PAGE_MARGIN
        return usable / columnCount
    }

    /** Clips to [maxWidthPx] with a trailing ellipsis (handles Thai combining marks via measureText). */
    private fun ellipsize(text: String, paint: Paint, maxWidthPx: Int): String {
        if (maxWidthPx <= 0 || paint.measureText(text) <= maxWidthPx) return text
        var end = text.length
        while (end > 0 && paint.measureText(text.take(end) + "…") > maxWidthPx) end--
        return text.take(end) + "…"
    }

    private const val CELL_PADDING = 4
}
