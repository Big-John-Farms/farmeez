package com.farmos.mobile.data.report

// docs/02 §15 — a flat report table: header row + string rows. Both CSV and PDF exporters
// consume this shape, so the UI never touches raw entities.
data class ReportTable(
    val title: String,
    val headers: List<String>,
    val rows: List<List<String>>
)
