package app.farmeez.go.data

import app.farmeez.go.BuildConfig
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.dao.AnimalDetailsDao
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.dao.EquipmentDetailsDao
import app.farmeez.go.data.local.dao.FieldDetailsDao
import app.farmeez.go.data.local.dao.InventoryDetailsDao
import app.farmeez.go.data.local.dao.PlantDetailsDao
import app.farmeez.go.data.local.entity.AnimalDetailsEntity
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetStatus
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.entity.EquipmentDetailsEntity
import app.farmeez.go.data.local.entity.FieldDetailsEntity
import app.farmeez.go.data.local.entity.InventoryDetailsEntity
import app.farmeez.go.data.local.entity.PlantDetailsEntity
import androidx.room.withTransaction
import javax.inject.Inject
import javax.inject.Singleton

// First-launch demo seed: a brand-new install has zero assets, which leaves the dashboard
// empty and every QR scan "not found". These five rows match the printed QR labels the
// the demo dataset ships with the app (demo labels), so scanning works
// out of the box. Gate = assets table completely empty; never overwrites user data.
@Singleton
class SeedDataInitializer @Inject constructor(
    private val database: FarmDatabase,
    private val assetDao: AssetDao,
    private val plantDetailsDao: PlantDetailsDao,
    private val animalDetailsDao: AnimalDetailsDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val fieldDetailsDao: FieldDetailsDao
) {
    suspend fun seedIfEmpty() {
        // Demo data is for debug builds only; release installs start empty.
        if (!BuildConfig.DEBUG) return
        if (assetDao.count() > 0) return
        database.withTransaction {
            assetDao.insert(jasmineRice)
            assetDao.insert(demoCow)
            assetDao.insert(tractor)
            assetDao.insert(fertilizer)
            assetDao.insert(northField)
            plantDetailsDao.insert(PlantDetailsEntity(assetId = jasmineRice.id, species = "Oryza sativa", variety = "Jasmine 105"))
            animalDetailsDao.insert(AnimalDetailsEntity(assetId = demoCow.id, species = "Bos taurus", breed = "Thai Native"))
            equipmentDetailsDao.insert(EquipmentDetailsEntity(assetId = tractor.id, equipmentType = "Tractor", brand = "Generic", model = "Demo 3301"))
            inventoryDetailsDao.insert(InventoryDetailsEntity(assetId = fertilizer.id, category = "Fertilizer", quantity = 62.0, unit = "kg", minimumStock = 20.0))
            fieldDetailsDao.insert(FieldDetailsEntity(assetId = northField.id, areaValue = 10.0, areaUnit = "rai"))
        }
    }

    private val jasmineRice = AssetEntity(
        id = "seed-plant-jasmine-rice",
        type = AssetType.PLANT,
        name = "Jasmine Rice",
        qrCodeId = "DEMO-CF4A070B",
        status = AssetStatus.HEALTHY
    )
    private val demoCow = AssetEntity(
        id = "seed-animal-demo-cow",
        type = AssetType.ANIMAL,
        name = "Demo Cow",
        qrCodeId = "DEMO-F4DCADAE",
        status = AssetStatus.HEALTHY
    )
    private val tractor = AssetEntity(
        id = "seed-equipment-tractor",
        type = AssetType.EQUIPMENT,
        name = "Tractor",
        qrCodeId = "DEMO-E937CD6E",
        status = AssetStatus.HEALTHY
    )
    private val fertilizer = AssetEntity(
        id = "seed-inventory-fertilizer",
        type = AssetType.INVENTORY_ITEM,
        name = "Fertilizer 46-0-0",
        qrCodeId = "DEMO-EB748684",
        status = AssetStatus.HEALTHY
    )
    private val northField = AssetEntity(
        id = "seed-field-north",
        type = AssetType.FIELD,
        name = "North Field",
        qrCodeId = "DEMO-2062E873",
        status = AssetStatus.HEALTHY
    )
}
