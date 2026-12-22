package com.farmos.mobile.feature.record

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.dao.PhotoDao
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.repository.AssetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Background photos for the Record tiles: the first farm photo of each asset
 * family (animal, plant, equipment, field, supplies) becomes the tile picture,
 * falling back to the work color when the farm has no such photo.
 */
@HiltViewModel
class RecordViewModel @Inject constructor(
    assetRepository: AssetRepository,
    photoDao: PhotoDao
) : ViewModel() {

    val backgrounds: StateFlow<Map<AssetType, File>> =
        assetRepository.getActive()
            .map { assets ->
                val photos = runCatching { photoDao.getAllOnce() }.getOrDefault(emptyList())
                val byAsset = photos.filter { it.localUri.isNotBlank() }.associateBy { it.assetId }
                val out = mutableMapOf<AssetType, File>()
                val families = listOf(
                    AssetType.ANIMAL, AssetType.PLANT, AssetType.EQUIPMENT,
                    AssetType.FIELD, AssetType.INVENTORY_ITEM
                )
                for (family in families) {
                    val photoPath = assets.asSequence()
                        .filter { it.type == family }
                        .mapNotNull { byAsset[it.id]?.localUri }
                        .firstOrNull { path -> File(path).exists() }
                    if (photoPath != null) out[family] = File(photoPath)
                }
                out
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Which asset family's photo a work tile borrows as its background. */
    fun familyFor(type: com.farmos.mobile.data.local.entity.ActivityType): AssetType? = when (type) {
        com.farmos.mobile.data.local.entity.ActivityType.FEED,
        com.farmos.mobile.data.local.entity.ActivityType.WATER,
        com.farmos.mobile.data.local.entity.ActivityType.VACCINATE,
        com.farmos.mobile.data.local.entity.ActivityType.HEALTH_CHECK,
        com.farmos.mobile.data.local.entity.ActivityType.WEIGHT,
        com.farmos.mobile.data.local.entity.ActivityType.BREEDING,
        com.farmos.mobile.data.local.entity.ActivityType.BIRTH -> AssetType.ANIMAL
        com.farmos.mobile.data.local.entity.ActivityType.HARVEST,
        com.farmos.mobile.data.local.entity.ActivityType.PLANT,
        com.farmos.mobile.data.local.entity.ActivityType.PRUNE,
        com.farmos.mobile.data.local.entity.ActivityType.FERTILIZE,
        com.farmos.mobile.data.local.entity.ActivityType.SPRAY -> AssetType.PLANT
        com.farmos.mobile.data.local.entity.ActivityType.MAINTENANCE,
        com.farmos.mobile.data.local.entity.ActivityType.CLEAN,
        com.farmos.mobile.data.local.entity.ActivityType.FUEL -> AssetType.EQUIPMENT
        com.farmos.mobile.data.local.entity.ActivityType.INSPECTION -> AssetType.FIELD
        com.farmos.mobile.data.local.entity.ActivityType.NOTE -> AssetType.INVENTORY_ITEM
        else -> null
    }
}
