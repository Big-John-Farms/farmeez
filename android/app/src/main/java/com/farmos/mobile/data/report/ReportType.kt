package com.farmos.mobile.data.report

// docs/02 §15 — the 8 report types. Entry names are a UI/data contract: the Reports screen
// and ReportDetailScreen reference them by name (do not rename without updating both sides).
enum class ReportType(
    val label: String,
    val description: String
) {
    ACTIVITY_SUMMARY(
        label = "Activity Summary",
        description = "All activities grouped by type in the selected range"
    ),
    HARVEST_SUMMARY(
        label = "Harvest Summary",
        description = "Harvest yields with quantities and units"
    ),
    INVENTORY_LEVELS(
        label = "Inventory Levels / Usage",
        description = "Current stock, minimums and low-stock status"
    ),
    EQUIPMENT_SERVICE(
        label = "Equipment Service",
        description = "Running hours, service intervals and next service dates"
    ),
    ASSET_REGISTER(
        label = "Animal / Plant Register",
        description = "All assets with their key details and status"
    ),
    TASK_COMPLETION(
        label = "Task Completion",
        description = "Tasks by priority, status and completion"
    ),
    EXPENSE_SUMMARY(
        label = "Expense Summary",
        description = "Inventory usage costs plus purchases and fuel"
    ),
    WORKER_ACTIVITY(
        label = "Worker Activity",
        description = "Activity counts and totals grouped by worker"
    )
}
