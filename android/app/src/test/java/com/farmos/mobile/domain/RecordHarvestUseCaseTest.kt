package com.farmos.mobile.domain

import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// build56 — docs/02 §5 harvest→stock credit semantics: only unit-matching, positive
// quantity rows move the bin; nothing happens for a missing target item.
class RecordHarvestUseCaseTest {

    private class FakeInventoryDao(
        var details: InventoryDetailsEntity? = null
    ) : InventoryDetailsDao {
        val adjustments = mutableListOf<Pair<String, Double>>()
        override suspend fun getById(assetId: String): InventoryDetailsEntity? = details
        override suspend fun adjustQuantity(assetId: String, delta: Double) {
            adjustments += assetId to delta
        }

        override suspend fun insert(details: InventoryDetailsEntity) = Unit
        override suspend fun update(details: InventoryDetailsEntity) = Unit
        override fun getLowStockAssets(): Flow<List<AssetWithInventoryDetails>> =
            throw UnsupportedOperationException()
        override suspend fun getAllDetails(): List<InventoryDetailsEntity> = emptyList()
        override fun getExpiring(now: Long, horizon: Long): Flow<List<InventoryDetailsEntity>> =
            throw UnsupportedOperationException()
    }

    private fun qty(activityId: String, unit: String, value: Double) =
        ActivityQuantityEntity(activityId = activityId, measure = "WEIGHT", value = value, unit = unit)

    @Test
    fun `credits rows in the stock item's unit, ignores mismatched units`() = runBlocking {
        val dao = FakeInventoryDao(details = InventoryDetailsEntity(assetId = "bin", category = "Rice", quantity = 10.0, unit = "kg"))
        val useCase = RecordHarvestUseCase(dao)

        useCase(
            harvestedToInventoryId = "bin",
            quantities = listOf(
                qty("a", "kg", 50.0),
                qty("a", "bags", 3.0),
                qty("a", "kg", 5.0)
            )
        )

        assertEquals(listOf("bin" to 50.0, "bin" to 5.0), dao.adjustments)
    }

    @Test
    fun `does not credit when units never match`() = runBlocking {
        val dao = FakeInventoryDao(details = InventoryDetailsEntity(assetId = "bin", category = "Rice", quantity = 10.0, unit = "kg"))
        val useCase = RecordHarvestUseCase(dao)

        useCase(harvestedToInventoryId = "bin", quantities = listOf(qty("a", "bags", 3.0)))

        assertTrue(dao.adjustments.isEmpty())
    }

    @Test
    fun `does not credit when the target stock item is missing`() = runBlocking {
        val dao = FakeInventoryDao(details = null)
        val useCase = RecordHarvestUseCase(dao)

        useCase(harvestedToInventoryId = "nope", quantities = listOf(qty("a", "kg", 50.0)))

        assertTrue(dao.adjustments.isEmpty())
    }

    @Test
    fun `unit match is case-insensitive`() = runBlocking {
        val dao = FakeInventoryDao(details = InventoryDetailsEntity(assetId = "bin", category = "Rice", quantity = 10.0, unit = "Kg"))
        val useCase = RecordHarvestUseCase(dao)

        useCase(harvestedToInventoryId = "bin", quantities = listOf(qty("a", "kg", 7.0)))

        assertEquals(listOf("bin" to 7.0), dao.adjustments)
    }

    @Test
    fun `zero or negative rows never credit`() = runBlocking {
        val dao = FakeInventoryDao(details = InventoryDetailsEntity(assetId = "bin", category = "Rice", quantity = 10.0, unit = "kg"))
        val useCase = RecordHarvestUseCase(dao)

        useCase(
            harvestedToInventoryId = "bin",
            quantities = listOf(qty("a", "kg", 0.0), qty("a", "kg", -4.0))
        )

        assertTrue(dao.adjustments.isEmpty())
    }
}