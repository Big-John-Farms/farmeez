package app.farmeez.model

/**
 * Enum mapping tables between phone values and Hub values (build plan section 6).
 * Pure string functions so both sides can test the same tables.
 */

/**
 * Phone asset type -> Hub asset type.
 * BUILDING and INFRASTRUCTURE both map to Hub `structure`; the phone value is
 * kept in the payload `details.go_type` so the reverse mapping stays exact.
 */
fun assetTypeToHub(goType: String): String? = when (goType) {
    "FIELD" -> "land"
    "PLANT" -> "plant"
    "ANIMAL" -> "animal"
    "EQUIPMENT" -> "equipment"
    "BUILDING", "INFRASTRUCTURE" -> "structure"
    "INVENTORY_ITEM" -> "inventory"
    "LOCATION" -> "location"
    else -> null
}

/**
 * Hub asset type -> phone asset type. When [goType] is present (from
 * `details.go_type`) it wins; otherwise the Hub type's default is used:
 * land -> FIELD, structure -> BUILDING, water -> INFRASTRUCTURE,
 * group -> ANIMAL (a group of animals).
 */
fun assetTypeFromHub(hubType: String, goType: String?): String = when {
    goType != null -> goType
    hubType == "land" -> "FIELD"
    hubType == "plant" -> "PLANT"
    hubType == "animal" || hubType == "group" -> "ANIMAL"
    hubType == "equipment" -> "EQUIPMENT"
    hubType == "structure" -> "BUILDING"
    hubType == "water" -> "INFRASTRUCTURE"
    hubType == "inventory" -> "INVENTORY_ITEM"
    hubType == "location" -> "LOCATION"
    else -> hubType.uppercase()
}

/** Phone activity type -> Hub log type (the exact activity type rides along as `subtype`). */
fun activityTypeToHubType(activityType: String): String? = when (activityType) {
    "PLANT", "WATER", "PRUNE", "BREEDING" -> "activity"
    "HARVEST" -> "harvest"
    "FERTILIZE", "SPRAY", "FUEL", "PURCHASE" -> "input"
    "FEED" -> "feeding"
    "VACCINATE" -> "treatment"
    "HEALTH_CHECK", "WEIGHT", "NOTE", "INSPECTION" -> "observation"
    "BIRTH", "HATCH" -> "birth"
    "BUTCHER" -> "slaughter"
    "SALE" -> "sale"
    "WATER_CHANGE", "CLEAN", "MAINTENANCE" -> "maintenance"
    "INVENTORY_ADJUSTMENT", "SPOILAGE" -> "activity"
    "DEATH" -> "death"
    "MOVEMENT" -> "movement"
    else -> null
}

/** Hub log type -> phone activity type, used only when `subtype` is null. */
fun activityTypeFromHubType(hubType: String): String = when (hubType) {
    "activity" -> "NOTE"
    "observation" -> "INSPECTION"
    "feeding" -> "FEED"
    "input" -> "FERTILIZE"
    "treatment" -> "HEALTH_CHECK"
    "harvest" -> "HARVEST"
    "birth" -> "BIRTH"
    "death" -> "DEATH"
    "slaughter" -> "BUTCHER"
    "sale" -> "SALE"
    "maintenance" -> "MAINTENANCE"
    "movement" -> "MOVEMENT"
    else -> hubType.uppercase()
}

/** Every phone activity type name (for round-trip fixtures and tests). */
val ALL_ACTIVITY_TYPES: List<String> = listOf(
    "PLANT", "HARVEST", "WATER", "FERTILIZE", "SPRAY", "PRUNE",
    "FEED", "VACCINATE", "HEALTH_CHECK", "WEIGHT", "BREEDING", "BIRTH", "HATCH",
    "BUTCHER", "SALE", "WATER_CHANGE", "CLEAN", "MAINTENANCE", "FUEL", "PURCHASE",
    "INVENTORY_ADJUSTMENT", "SPOILAGE", "NOTE", "INSPECTION", "DEATH", "MOVEMENT"
)

/** Every phone asset type name. */
val ALL_ASSET_TYPES: List<String> = listOf(
    "FIELD", "PLANT", "ANIMAL", "EQUIPMENT", "BUILDING", "INFRASTRUCTURE",
    "INVENTORY_ITEM", "LOCATION"
)
