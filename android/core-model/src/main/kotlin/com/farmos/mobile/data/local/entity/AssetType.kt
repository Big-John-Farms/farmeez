package com.farmos.mobile.data.local.entity

import kotlinx.serialization.Serializable

// docs/01 §1 — asset taxonomy (ChatGPT Doc 01 asset list, consolidated).
// @Serializable so it can be passed through type-safe navigation routes.
@Serializable
enum class AssetType { FIELD, PLANT, ANIMAL, EQUIPMENT, BUILDING, INFRASTRUCTURE, INVENTORY_ITEM, LOCATION }
