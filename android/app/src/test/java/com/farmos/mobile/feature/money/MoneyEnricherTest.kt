package com.farmos.mobile.feature.money

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** G8/G24/G25: sale/purchase AMOUNT rows in THB become Hub log cash details. */
class MoneyEnricherTest {

    private fun qty(measure: String, value: Double, unit: String) = buildJsonObject {
        put("measure", JsonPrimitive(measure))
        put("value", JsonPrimitive(value))
        put("unit", JsonPrimitive(unit))
    }

    private fun payload(type: String, vararg rows: JsonObject) = buildJsonObject {
        put("id", JsonPrimitive("log-1"))
        put("activityType", JsonPrimitive(type))
        put("quantities", JsonArray(rows.toList()))
    }

    @Test
    fun saleMoneyBecomesAmountThbIn_andKeepsQuantityAndMoneyRows() = runBlocking {
        val out = MoneyEnricher.enrich(
            "log",
            payload("SALE", qty("QUANTITY", 2.0, "heads"), qty("AMOUNT", 1250.5, "THB"))
        )
        val details = out["details"]!!.jsonObject
        assertEquals("1250.50", details["amount_thb"]!!.jsonPrimitive.content)
        assertEquals("in", details["cash_direction"]!!.jsonPrimitive.content)
        val quantities = out["quantities"] as JsonArray
        assertEquals(2, quantities.size)
        val quantityRow = quantities[0].jsonObject
        assertEquals("QUANTITY", quantityRow["measure"]!!.jsonPrimitive.content)
        assertEquals(2.0, quantityRow["value"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("heads", quantityRow["unit"]!!.jsonPrimitive.content)
    }

    @Test
    fun saleQuantityWithoutMoneyRowNeverBecomesMoney() = runBlocking {
        // Pre-G24 SALE rows carried the head count in AMOUNT; that is not money.
        val headCount = MoneyEnricher.enrich("log", payload("SALE", qty("AMOUNT", 2.0, "heads")))
        assertFalse("head count must not become amount_thb" in headCount)
        val quantityOnly = MoneyEnricher.enrich("log", payload("SALE", qty("QUANTITY", 2.0, "heads")))
        assertFalse("quantity-only sale has no money" in quantityOnly)
    }

    @Test
    fun purchaseAmountBecomesAmountThbOut_andLeavesNoStockQuantity() = runBlocking {
        val out = MoneyEnricher.enrich("log_supersede", payload("PURCHASE", qty("AMOUNT", 300.0, "THB")))
        val details = out["details"]!!.jsonObject
        assertEquals("300.00", details["amount_thb"]!!.jsonPrimitive.content)
        assertEquals("out", details["cash_direction"]!!.jsonPrimitive.content)
        // G25: the Hub must never read the money amount as a stock quantity.
        assertTrue((out["quantities"] as JsonArray).isEmpty())
    }

    @Test
    fun amountRoundsHalfUpToSatangSameAsHub() = runBlocking {
        val out = MoneyEnricher.enrich("log", payload("SALE", qty("AMOUNT", 12.345, "THB")))
        assertEquals("12.35", out["details"]!!.jsonObject["amount_thb"]!!.jsonPrimitive.contentOrNull)
    }

    @Test
    fun noAmountOrOtherTypeUnchanged() = runBlocking {
        val saleNoAmount = MoneyEnricher.enrich("log", payload("SALE"))
        assertTrue("details" !in saleNoAmount)
        val plant = MoneyEnricher.enrich("log", payload("PLANT", qty("AMOUNT", 10.0, "THB")))
        assertTrue("details" !in plant)
        val task = MoneyEnricher.enrich("task", payload("SALE", qty("AMOUNT", 10.0, "THB")))
        assertTrue("details" !in task)
    }
}
