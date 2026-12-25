package com.farmos.mobile.feature.holds

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The farm's calendar day for hold checks. The sync contract has no time zone field:
 * HubInfo.time and pull server_time are UTC, and the paired Hub's farm time zone is
 * not stored on the phone. The Hub's documented farm time zone is Asia/Bangkok, so
 * hold status and release dates use that day instead of the phone's current zone.
 */
object FarmDay {
    val zone: ZoneId = ZoneId.of("Asia/Bangkok")

    fun today(now: Instant = Instant.now()): LocalDate = now.atZone(zone).toLocalDate()

    fun todayIso(now: Instant = Instant.now()): String = today(now).toString()

    fun dayOf(epochMillis: Long, zone: ZoneId = this.zone): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toString()

    fun startOfDayMillis(date: LocalDate, zone: ZoneId = this.zone): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()
}
