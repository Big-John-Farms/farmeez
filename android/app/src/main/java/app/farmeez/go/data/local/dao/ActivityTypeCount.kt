package app.farmeez.go.data.local.dao

import app.farmeez.go.data.local.entity.ActivityType

// docs/01 §10 — usage-count projection (GROUP BY activityType) for the Add-tab activity
// picker: most-used activities sort to the top of their asset-type group.
data class ActivityTypeCount(val activityType: ActivityType, val count: Int)
