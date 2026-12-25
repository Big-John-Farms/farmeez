package com.farmos.mobile.feature.holds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G22 proof (SRP A2.2): the days typed from the label become the release date, an unknown
 * date stays unknown, a phone never shortens or releases a hold, and the longer of two
 * dates always wins.
 */
class HoldRulesTest {

    @Test
    fun daysFromTheLabelBecomeTheReleaseDate() {
        assertEquals("2027-01-03" to null, HoldRules.releaseDateFromDays("2026-12-20", "14"))
        assertEquals("2026-12-20" to null, HoldRules.releaseDateFromDays("2026-12-20", "0"))
        // The field is never filled in: blank days means an unknown date, not today.
        assertEquals(null to null, HoldRules.releaseDateFromDays("2026-12-20", ""))
        assertEquals(null to null, HoldRules.releaseDateFromDays("2026-12-20", "   "))
        assertEquals(null to HoldError.BAD_DAYS, HoldRules.releaseDateFromDays("2026-12-20", "1.5"))
        assertEquals(null to HoldError.BAD_DAYS, HoldRules.releaseDateFromDays("2026-12-20", "-3"))
        assertEquals(null to HoldError.BAD_DAYS, HoldRules.releaseDateFromDays("2026-12-20", "99999"))
        assertEquals(null to HoldError.BAD_TREATED_ON, HoldRules.releaseDateFromDays("not a date", "5"))
    }

    @Test
    fun aDraftIsValidatedAndTrimmedLikeTheHub() {
        val ok = HoldRules.validateDraft(
            assetId = " a1 ", productName = " Oxytetracycline ", reason = " Wound ",
            outputType = "meat", treatedOnIso = "2026-12-20", releaseDateIso = "2026-12-30",
            releaseSource = " Product label ", note = "  "
        )
        val fields = (ok as HoldValidation.Ok).fields
        assertEquals("a1", fields.assetId)
        assertEquals("Oxytetracycline", fields.productName)
        assertEquals("Wound", fields.reason)
        assertEquals("2026-12-20", fields.treatedOn)
        assertEquals("2026-12-30", fields.releaseDate)
        assertEquals("Product label", fields.releaseSource)
        assertNull("a blank note is no note", fields.note)

        fun error(block: () -> HoldValidation): HoldError? =
            (block() as? HoldValidation.Rejected)?.error

        assertEquals(HoldError.MISSING_ASSET, error {
            HoldRules.validateDraft(null, "P", "R", "meat", "2026-12-20", null, "label", null)
        })
        assertEquals(HoldError.MISSING_PRODUCT, error {
            HoldRules.validateDraft("a", "  ", "R", "meat", "2026-12-20", null, "label", null)
        })
        assertEquals(HoldError.MISSING_REASON, error {
            HoldRules.validateDraft("a", "P", "", "meat", "2026-12-20", null, "label", null)
        })
        assertEquals(HoldError.MISSING_OUTPUT, error {
            HoldRules.validateDraft("a", "P", "R", null, "2026-12-20", null, "label", null)
        })
        assertEquals(HoldError.BAD_TREATED_ON, error {
            HoldRules.validateDraft("a", "P", "R", "meat", null, null, "label", null)
        })
        assertEquals(HoldError.BAD_RELEASE_DATE, error {
            HoldRules.validateDraft("a", "P", "R", "meat", "2026-12-20", "30 Dec", "label", null)
        })
        assertEquals(HoldError.RELEASE_BEFORE_TREATED, error {
            HoldRules.validateDraft("a", "P", "R", "meat", "2026-12-20", "2026-12-19", "label", null)
        })
        assertEquals(HoldError.MISSING_SOURCE, error {
            HoldRules.validateDraft("a", "P", "R", "meat", "2026-12-20", null, " ", null)
        })
        assertEquals(HoldError.SOURCE_TOO_SHORT, error {
            HoldRules.validateDraft("a", "P", "R", "meat", "2026-12-20", null, "x", null)
        })
        assertEquals(HoldError.PRODUCT_TOO_LONG, error {
            HoldRules.validateDraft("a", "p".repeat(129), "R", "meat", "2026-12-20", null, "label", null)
        })
        assertEquals(HoldError.NOTE_TOO_LONG, error {
            HoldRules.validateDraft("a", "P", "R", "meat", "2026-12-20", null, "label", "n".repeat(1001))
        })
        // A release date equal to the treatment date is allowed.
        assertTrue(
            HoldRules.validateDraft("a", "P", "R", "meat", "2026-12-20", "2026-12-20", "label", null)
                is HoldValidation.Ok
        )
    }

    @Test
    fun theLongerOfTwoDatesWins() {
        assertEquals("2027-01-20", HoldRules.mergeReleaseDate("2027-01-10", "2027-01-20"))
        assertEquals("2027-01-20", HoldRules.mergeReleaseDate("2027-01-20", "2027-01-10"))
        assertEquals("2027-01-10", HoldRules.mergeReleaseDate("2027-01-10", "2027-01-10"))
    }

    @Test
    fun anUnknownDateIsNeverReplacedByAGuess() {
        // An empty phone date never erases a known Hub date...
        assertEquals("2027-01-10", HoldRules.mergeReleaseDate("2027-01-10", null))
        assertEquals("2027-01-10", HoldRules.mergeReleaseDate("2027-01-10", ""))
        // ...and a known date may fill an unknown one.
        assertEquals("2027-01-10", HoldRules.mergeReleaseDate(null, "2027-01-10"))
        assertEquals(null, HoldRules.mergeReleaseDate(null, null))
    }

    @Test
    fun aPhoneCanOnlyMakeAHoldLonger() {
        assertNull(HoldRules.checkExtend("2027-01-10", null, "2027-01-20"))
        assertNull(HoldRules.checkExtend("2027-01-10", null, "2027-01-10"))
        assertEquals(HoldError.SHORTEN, HoldRules.checkExtend("2027-01-10", null, "2027-01-09"))
        // A hold released on the Hub can never be touched from the phone.
        assertEquals(HoldError.RELEASED, HoldRules.checkExtend("2027-01-10", "2026-12-21T10:00:00Z", "2027-02-10"))
        // An unknown Hub date stays unknown: the phone cannot add one.
        assertEquals(HoldError.UNKNOWN_DATE, HoldRules.checkExtend(null, null, "2027-01-20"))
        assertEquals(HoldError.BAD_RELEASE_DATE, HoldRules.checkExtend("2027-01-10", null, "tomorrow"))
        assertEquals(HoldError.BAD_RELEASE_DATE, HoldRules.checkExtend("2027-01-10", null, null))
    }

    @Test
    fun aHoldBlocksUntilItIsReleasedOrDeleted() {
        assertTrue(HoldRules.isBlocking(releasedAt = null, deletedAt = null))
        assertTrue(HoldRules.isBlocking(releasedAt = "", deletedAt = null))
        assertFalse(HoldRules.isBlocking(releasedAt = "2026-12-21T10:00:00Z", deletedAt = null))
        assertFalse(HoldRules.isBlocking(releasedAt = null, deletedAt = 100L))
    }
}
