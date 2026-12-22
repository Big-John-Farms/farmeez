package com.farmos.mobile.data.local

import app.farmeez.model.wholeFarmAssetId
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType

/** Whole-farm placeholder asset (plan 5.6): activities with no asset point here. */
fun wholeFarmPlaceholderAsset(hubId: String, now: Long = System.currentTimeMillis()): AssetEntity =
    AssetEntity(
        id = wholeFarmAssetId(hubId),
        type = AssetType.LOCATION,
        name = "ทั้งฟาร์ม / Whole farm",
        nameTh = "ทั้งฟาร์ม",
        createdAt = now,
        updatedAt = now
    )
