package com.farmos.mobile.data.alarms

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmParsingTest {
    private fun row(json: String) = parseAlarm(Json.parseToJsonElement(json))

    @Test
    fun readsTheUrgentFields() {
        val alarm = row(
            """{"id":7,"serial":"KIT1","point":"do_falling","value":1.8,"severity":"critical",
               "message":"Pond oxygen low","first_step":"Turn on the aerator","rings":true,
               "acknowledged_by":"Mali","place":"Pond 2","triggered_at":"2026-12-21T22:00:00+07:00"}"""
        )!!
        assertEquals(7, alarm.id)
        assertEquals("do_falling", alarm.point)
        assertEquals(1.8, alarm.value!!, 0.001)
        assertEquals("Turn on the aerator", alarm.firstStep)
        assertEquals("Mali", alarm.acknowledgedBy)
        assertEquals("Pond 2", alarm.place)
        assertTrue(alarm.rings)
        assertTrue("ISO time is parsed", alarm.triggeredAt > 0)
    }

    @Test
    fun ringsIsTrueOnlyWhenTheHubSaysSo() {
        assertTrue(row("""{"id":1,"rings":true}""")!!.rings)
        assertTrue(row("""{"id":1,"rings":2}""")!!.rings)
        assertFalse(row("""{"id":1,"rings":false}""")!!.rings)
        assertFalse(row("""{"id":1,"rings":0}""")!!.rings)
        assertFalse(row("""{"id":1}""")!!.rings)
    }

    @Test
    fun resolvedRowsAndRowsWithoutAnIdAreIgnored() {
        assertNull(row("""{"id":1,"rings":true,"resolved_at":"2026-12-21T22:10:00+07:00"}"""))
        assertNull(row("""{"rings":true}"""))
    }

    @Test
    fun bothOxygenPointsAreKept() {
        assertEquals("do_lost", row("""{"id":2,"point":"do_lost","rings":true}""")!!.point)
        assertEquals("do_mg_l", row("""{"id":3,"point":"do_mg_l","rings":true}""")!!.point)
    }

    @Test
    fun aPondAtOnePointEightMgPerLitreCarriesEverythingTheOverlayShows() {
        val alarm = row(
            """{"id":11,"serial":"KIT1","point":"do_mg_l","value":1.8,"severity":"critical",
               "message":"Dissolved oxygen is low","first_step":"Turn on the aerator",
               "rings":true,"place":"Pond 2","triggered_at":"2026-12-21T22:00:00+07:00"}"""
        )!!
        assertEquals("do_mg_l", alarm.point)
        assertEquals(1.8, alarm.value!!, 0.001)
        assertEquals("Pond 2", alarm.place)
        assertEquals("Turn on the aerator", alarm.firstStep)
        assertTrue(alarm.rings)
    }
}
