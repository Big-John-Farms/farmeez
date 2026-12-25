package com.farmos.mobile.data.backup

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A2.7 (G31) folder-backup rules without Android: file names, the 7-day reminder edge and
 * the weekly decision. The boundary is tested at 23:59:59 and 00:00:00 of the seventh day.
 */
class PhoneBackupTest {

    private val day = TimeUnit.DAYS.toMillis(1)

    @Test
    fun fileNameCarriesItsTimeAndOnlyOursAreBackupFiles() {
        val t0 = 1_766_470_000_000L
        val name = PhoneBackup.fileNameAt(t0)
        assertTrue(name, PhoneBackup.isBackupFileName(name))
        assertEquals(t0 / 1000 * 1000, PhoneBackup.timeOfFileName(name))
        assertFalse(PhoneBackup.isBackupFileName("backup-20261223-105959.zip"))
        assertFalse(PhoneBackup.isBackupFileName("notes.txt"))
        assertFalse(PhoneBackup.isBackupFileName(null))
        assertNull(PhoneBackup.timeOfFileName("notes.txt"))
    }

    @Test
    fun reminderIsNotDueBeforeSevenDaysAndIsDueAtSevenDays() {
        val t0 = 1_766_470_000_000L
        assertFalse("6 days 23:59:59 is not 7 days", PhoneBackup.isReminderDue(t0, t0 + 7 * day - 1000))
        assertTrue("exactly 7 days is due", PhoneBackup.isReminderDue(t0, t0 + 7 * day))
        assertTrue("8 days is due", PhoneBackup.isReminderDue(t0, t0 + 8 * day))
        assertTrue("never backed up is due", PhoneBackup.isReminderDue(null, t0))
        assertTrue("zero (never) is due", PhoneBackup.isReminderDue(0L, t0))
    }
}
