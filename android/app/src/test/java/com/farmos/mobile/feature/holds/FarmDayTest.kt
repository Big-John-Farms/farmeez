package com.farmos.mobile.feature.holds

import com.farmos.mobile.data.holds.HoldGateRules
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import java.time.Instant
import java.time.ZoneOffset
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** hold checks compare days on the farm calendar, not the phone's zone. */
class FarmDayTest {

    // 18:30 UTC is 25 Dec in UTC (a phone set to UTC) and already 26 Dec in the farm zone.
    private val instant = Instant.parse("2026-12-25T18:30:00Z")
    private val millis = instant.toEpochMilli()

    @Test
    fun farmDayDiffersFromThePhoneDayAcrossMidnight() {
        assertEquals("2026-12-25", instant.atZone(ZoneOffset.UTC).toLocalDate().toString())
        assertEquals("2026-12-26", FarmDay.todayIso(instant))
        assertEquals("2026-12-26", FarmDay.dayOf(millis))
        assertEquals("2026-12-25", FarmDay.dayOf(millis, ZoneOffset.UTC))
    }

    @Test
    fun holdStatusUsesFarmDayWhenThePhoneIsStillOnYesterday() {
        val hold = TreatmentHoldEntity(
            id = "hold-1", assetId = "animal-1", productName = "Oxytetracycline",
            reason = "Wound", outputType = "meat", treatedOn = "2026-12-20",
            releaseDate = "2026-12-26", releaseSource = "Product label"
        )
        val phoneDay = "2026-12-25"
        val farmDay = FarmDay.todayIso(instant)
        assertEquals("2026-12-26", farmDay)

        // Phone day would still call the hold active; the farm day is the release day.
        assertEquals(HoldStatus.ACTIVE, HoldStatusRules.statusOf(null, hold.releaseDate, phoneDay))
        assertEquals(1, HoldStatusRules.daysLeft(hold.releaseDate, phoneDay))
        val view = HoldStatusRules.view(hold, farmDay)
        assertEquals(HoldStatus.DUE_REVIEW, view.status)
        assertNull(view.daysLeft)
        assertNull(view.daysOver)
    }

    @Test
    fun gateDayOfUsesFarmZoneEvenWhenThePhoneZoneIsUtc() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("2026-12-25", Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString())
            assertEquals("2026-12-26", HoldGateRules.dayOf(millis))
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
