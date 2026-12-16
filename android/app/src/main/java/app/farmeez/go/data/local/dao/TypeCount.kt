package app.farmeez.go.data.local.dao

import app.farmeez.go.data.local.entity.AssetType

// docs/01 §10 — ReportRepository aggregation projection (GROUP BY type).
data class TypeCount(val type: AssetType, val count: Int)
