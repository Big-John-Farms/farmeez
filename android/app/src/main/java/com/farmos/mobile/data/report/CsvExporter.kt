package com.farmos.mobile.data.report

import java.io.StringWriter

// docs/02 §15 — flat CSV export. RFC-4180 escaping plus a UTF-8 BOM so Excel/Thai text
// opens correctly (em-dashes and Thai glyphs otherwise garble).
object CsvExporter {

    fun exportCsv(table: ReportTable): String {
        val out = StringWriter()
        out.write("\uFEFF") // UTF-8 BOM
        writeRow(out, table.headers)
        table.rows.forEach { writeRow(out, it) }
        return out.toString()
    }

    private fun writeRow(out: StringWriter, cells: List<String>) {
        out.write(cells.joinToString(",") { escape(it) })
        out.write("\r\n")
    }

    private fun escape(value: String): String {
        // Formula-injection guard: cells beginning with = + - @ (or tab/CR) execute as
        // formulas in Excel/LibreOffice — names and notes are user input. Neutralize by
        // prefixing a single quote.
        val safe = if (value.isNotEmpty() && value.first() in FORMULA_PREFIXES) "'$value" else value
        val needsQuoting = safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuoting) return safe
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    private val FORMULA_PREFIXES = charArrayOf('=', '+', '@', '\t', '\r')
}
