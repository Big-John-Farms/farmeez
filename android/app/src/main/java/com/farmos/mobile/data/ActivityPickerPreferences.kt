package com.farmos.mobile.data

import android.content.Context
import android.content.SharedPreferences
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

// Add-tab activity picker personalization (owner feedback 2026-08-05): star-favorites and
// the drag-reordered asset-type group order, both persisted across launches. SharedPreferences
// is enough — two small string collections, no relational shape.
@Singleton
class ActivityPickerPreferences @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("activity_picker", Context.MODE_PRIVATE)

    fun favoriteActivityNames(): Set<String> =
        prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun saveFavorites(names: Set<String>) {
        prefs.edit().putStringSet(KEY_FAVORITES, names).apply()
    }

    fun groupOrder(): List<AssetType> {
        val raw = prefs.getString(KEY_GROUP_ORDER, null) ?: return DEFAULT_GROUP_ORDER
        val parsed = raw.split(",").mapNotNull { name ->
            runCatching { enumValueOf<AssetType>(name) }.getOrNull()
        }
        return parsed.ifEmpty { DEFAULT_GROUP_ORDER }
    }

    fun saveGroupOrder(types: List<AssetType>) {
        prefs.edit().putString(KEY_GROUP_ORDER, types.joinToString(",")).apply()
    }

    /** B2: last amount recorded for this activity type at this place, if any. */
    fun lastAmount(type: ActivityType, assetId: String): String? =
        prefs.getString(lastAmountKey(type, assetId), null)?.takeIf { it.isNotBlank() }

    fun saveLastAmount(type: ActivityType, assetId: String, amount: String) {
        prefs.edit().putString(lastAmountKey(type, assetId), amount).apply()
    }

    private fun lastAmountKey(type: ActivityType, assetId: String): String =
        "last_amount_${type.name}_$assetId"

    companion object {
        private const val KEY_FAVORITES = "favorite_activities"
        private const val KEY_GROUP_ORDER = "group_order"
        val DEFAULT_GROUP_ORDER: List<AssetType> = listOf(
            AssetType.PLANT, AssetType.ANIMAL, AssetType.EQUIPMENT,
            AssetType.INVENTORY_ITEM, AssetType.FIELD
        )
    }
}
