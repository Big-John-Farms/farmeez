package com.farmos.mobile.data.local.entity

// docs/01 §1 — activity taxonomy (merged ChatGPT "Activity" / Gemini "Log").
// docs/02 §6–§7 add WEIGHT (animals) and FUEL (equipment) to the quick-action sets.
// build61 adds BREEDING/BIRTH (animals), SPOILAGE (inventory), SALE (plants/animals/equipment).
enum class ActivityType {
    PLANT, HARVEST, WATER, FERTILIZE, SPRAY, PRUNE,
    FEED, VACCINATE, HEALTH_CHECK, WEIGHT, BREEDING, BIRTH, HATCH, BUTCHER, SALE,
    WATER_CHANGE,
    CLEAN, MAINTENANCE, FUEL, PURCHASE, INVENTORY_ADJUSTMENT, SPOILAGE, NOTE, INSPECTION,
    DEATH, MOVEMENT
}
