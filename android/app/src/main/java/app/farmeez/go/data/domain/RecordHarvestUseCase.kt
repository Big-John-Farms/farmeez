package app.farmeez.go.data.domain

import app.farmeez.go.data.local.dao.InventoryDetailsDao
import app.farmeez.go.data.local.entity.ActivityQuantityEntity
import javax.inject.Inject

// docs/02 §5 — harvest stock credit (build56, previously deferred QA): after a HARVEST is
// stored by StoreActivityUseCase, credit the yield into the chosen inventory item. The credit
// is unit-exact: only quantity rows whose unit matches the inventory item's unit (case-
// insensitive) move stock — a "bags" row never inflates a "kg" bin, and a harvest with no
// matching unit simply leaves the item untouched.
class RecordHarvestUseCase @Inject constructor(
    private val inventoryDetailsDao: InventoryDetailsDao
) {
    suspend operator fun invoke(
        harvestedToInventoryId: String,
        quantities: List<ActivityQuantityEntity>
    ) {
        val details = inventoryDetailsDao.getById(harvestedToInventoryId) ?: return
        val matching = quantities.filter {
            it.value > 0 && it.unit.equals(details.unit, ignoreCase = true)
        }
        if (matching.isEmpty()) return
        matching.forEach { inventoryDetailsDao.adjustQuantity(harvestedToInventoryId, it.value) }
    }
}