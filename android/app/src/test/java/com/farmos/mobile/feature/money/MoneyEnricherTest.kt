package com.farmos.mobile.feature.money

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** G8: sale/purchase AMOUNT quantities become Hub log cash details. */
class MoneyEnricherTest {

    private fun payload(type: String, amount: Double?) = buildJsonObject {
        put("id", JsonPrimitive("log-1"))
        put("activityType", JsonPrimitive(type))
        put("quantities", JsonArray(listOfNotNull(
            amount?.let {
                buildJsonObject {
                    put("measure", JsonPrimitive("AMOUNT"))
                    put("value", JsonPrimitive(it))
                    put("unit", JsonPrimitive("THB"))
                }
            }
        )))
    }

    @Test
    fun saleAmountBecomesAmountThbIn() = runBlocking {
        val out = MoneyEnricher.enrich("log", payload("SALE", 1500.0))
        val details = out["details"]!!.jsonObject
        assertEquals(1500.0, details["amount_thb"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("in", details["cash_direction"]!!.jsonPrimitive.content)
    }

    @Test
    fun purchaseAmountBecomesAmountThbOut() = runBlocking {
        val out = MoneyEnricher.enrich("log_supersede", payload("PURCHASE", 300.0))
        val details = out["details"]!!.jsonObject
        assertEquals(300.0, details["amount_thb"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("out", details["cash_direction"]!!.jsonPrimitive.content)
    }

    @Test
    fun noAmountOrOtherTypeUnchanged() = runBlocking {
        val saleNoAmount = MoneyEnricher.enrich("log", payload("SALE", null))
        assertTrue("details" !in saleNoAmount)
        val plant = MoneyEnricher.enrich("log", payload("PLANT", 10.0))
        assertTrue("details" !in plant)
        val task = MoneyEnricher.enrich("task", payload("SALE", 10.0))
        assertTrue("details" !in task)
    }
}
