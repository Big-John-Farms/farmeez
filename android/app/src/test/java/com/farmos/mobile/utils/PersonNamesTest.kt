package com.farmos.mobile.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonNamesTest {

    @Test
    fun nicknameWinsWhenNotBlank() {
        assertEquals("Kob", personDisplayName("Somchai Jaidee", "  Kob  "))
        assertEquals("Somchai", personDisplayName("Somchai Jaidee", "   "))
        assertEquals("Somchai", personDisplayName("Somchai Jaidee", null))
    }

    @Test
    fun englishFullNamesUseFirstNameWithoutTitle() {
        assertEquals("Somchai", personDisplayName("Somchai Jaidee"))
        assertEquals("Somchai", personDisplayName("Khun Somchai Jaidee"))
        assertEquals("somchai", personDisplayName("khun somchai jaidee"))
        assertEquals("Kob", personDisplayName("Nai Kob S."))
        assertEquals("Malee", personDisplayName("Nang Sao Malee Wong"))
        assertEquals("Malee", personDisplayName("Nang Malee"))
        assertEquals("Khun", personDisplayName("Khun"))
        assertEquals("", personDisplayName("   ", "  "))
    }

    @Test
    fun thaiFullNamesStripThaiTitlesWithOrWithoutSpace() {
        assertEquals("สมชาย", personDisplayName("สมชาย ใจดี"))
        assertEquals("สมชาย", personDisplayName("คุณสมชาย ใจดี"))
        assertEquals("สมชาย", personDisplayName("คุณ สมชาย ใจดี"))
        assertEquals("สมชาย", personDisplayName("นายสมชาย"))
        assertEquals("มาลี", personDisplayName("นางสาวมาลี ใจดี"))
        assertEquals("มาลี", personDisplayName("นางมาลี"))
    }
}
