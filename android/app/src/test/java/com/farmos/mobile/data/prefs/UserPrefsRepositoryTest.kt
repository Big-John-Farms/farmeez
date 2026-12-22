package com.farmos.mobile.data.prefs

import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.ui.theme.FarmeezThemeName
import com.farmos.mobile.ui.theme.UiMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** HC2/HC1 prefs: the Hub card dismissal and the saved farm location round-trip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserPrefsRepositoryTest {

    @Test
    fun defaultThemeIsFarmeezAndModeIsDark() = runBlocking {
        val repo = UserPrefsRepository(ApplicationProvider.getApplicationContext())
        val prefs = repo.prefs.first()
        assertEquals(FarmeezThemeName.FARMEZZ, prefs.themeName)
        assertEquals(UiMode.DARK, prefs.uiMode)
    }

    @Test
    fun hubCardDismissalAndFarmLocationRoundTrip() = runBlocking {
        val repo = UserPrefsRepository(ApplicationProvider.getApplicationContext())
        assertFalse(repo.prefs.first().hubCardDismissed)
        assertNull(repo.prefs.first().farmLat)

        repo.setHubCardDismissed(true)
        repo.setFarmLocation(13.756331, 100.501765)

        val prefs = repo.prefs.first()
        assertTrue(prefs.hubCardDismissed)
        assertEquals(13.756331, prefs.farmLat!!, 1e-9)
        assertEquals(100.501765, prefs.farmLng!!, 1e-9)
    }
}
