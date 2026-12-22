package com.farmos.mobile.ui.theme

import com.farmos.mobile.data.prefs.UserPrefsRepository
import org.junit.Assert.assertEquals
import org.junit.Test

/** Ten design-5 themes; old twelve-theme / old phone names map to the nearest current theme. */
class ThemeTokensV2Test {

    @Test
    fun tenThemesAndLegacyNamesMapLikeTheWebConsole() {
        assertEquals(
            listOf(
                "FARMEZZ", "POND", "MANGO", "ORCHID", "CHALK",
                "FUN", "SONGKRAN", "LOYKRATHONG", "NIGHTMARKET", "MUAYTHAI"
            ),
            FarmeezThemeName.entries.map { it.name }
        )
        assertEquals(FarmeezThemeName.FARMEZZ, UserPrefsRepository.normalizeTheme(null))
        assertEquals(FarmeezThemeName.FARMEZZ, UserPrefsRepository.normalizeTheme("farmeez"))
        for (old in listOf("RAINFOREST", "BANANA", "BAMBOO", "LEMONGRASS", "TEA", "PADDY", "rainforest", "Paddy")) {
            assertEquals(old, FarmeezThemeName.FARMEZZ, UserPrefsRepository.normalizeTheme(old))
        }
        for (old in listOf("DURIAN", "TEAK", "SOIL", "durian", "teak")) {
            assertEquals(old, FarmeezThemeName.MANGO, UserPrefsRepository.normalizeTheme(old))
        }
        assertEquals(FarmeezThemeName.CHALK, UserPrefsRepository.normalizeTheme("BUFFALO"))
        assertEquals(FarmeezThemeName.CHALK, UserPrefsRepository.normalizeTheme("buffalo"))
        assertEquals(FarmeezThemeName.ORCHID, UserPrefsRepository.normalizeTheme("LOTUS"))
        assertEquals(FarmeezThemeName.ORCHID, UserPrefsRepository.normalizeTheme("lotus"))
        assertEquals(FarmeezThemeName.POND, UserPrefsRepository.normalizeTheme("pond"))
        assertEquals(FarmeezThemeName.MANGO, UserPrefsRepository.normalizeTheme("mango"))
        assertEquals(FarmeezThemeName.ORCHID, UserPrefsRepository.normalizeTheme("orchid"))
        assertEquals(FarmeezThemeName.CHALK, UserPrefsRepository.normalizeTheme("chalk"))
        assertEquals(FarmeezThemeName.FUN, UserPrefsRepository.normalizeTheme("TUKTUK"))
        assertEquals(FarmeezThemeName.FUN, UserPrefsRepository.normalizeTheme("tuktuk"))
        assertEquals(FarmeezThemeName.FUN, UserPrefsRepository.normalizeTheme("fun"))
        assertEquals(FarmeezThemeName.SONGKRAN, UserPrefsRepository.normalizeTheme("songkran"))
        assertEquals(FarmeezThemeName.LOYKRATHONG, UserPrefsRepository.normalizeTheme("loykrathong"))
        assertEquals(FarmeezThemeName.NIGHTMARKET, UserPrefsRepository.normalizeTheme("nightmarket"))
        assertEquals(FarmeezThemeName.MUAYTHAI, UserPrefsRepository.normalizeTheme("muaythai"))
        assertEquals(FarmeezThemeName.POND, UserPrefsRepository.normalizeTheme("OCEAN"))
        assertEquals(FarmeezThemeName.POND, UserPrefsRepository.normalizeTheme("OREAN"))
        assertEquals(FarmeezThemeName.POND, UserPrefsRepository.normalizeTheme("SKY"))
        assertEquals(FarmeezThemeName.FARMEZZ, UserPrefsRepository.normalizeTheme("unknown-name"))
    }

    @Test
    fun everyThemeHasDarkAndLightTokens() {
        FarmeezThemeName.entries.forEach { theme ->
            val dark = farmeezColors(theme, dark = true)
            val light = farmeezColors(theme, dark = false)
            assert(dark.bg != light.bg) { "theme $theme dark/light bg should differ" }
            assert(dark.ink != light.ink) { "theme $theme dark/light ink should differ" }
        }
    }

    @Test
    fun farmeezDarkMatchesApprovedDesign5Values() {
        val c = farmeezColors(FarmeezThemeName.FARMEZZ, dark = true)
        assertEquals(0xFF07170A.toInt(), c.bg.value.shr(32).toInt())
        assertEquals(0xFF142B19.toInt(), c.surface.value.shr(32).toInt())
        assertEquals(0xFFA5D046.toInt(), c.primary.value.shr(32).toInt())
    }
}
