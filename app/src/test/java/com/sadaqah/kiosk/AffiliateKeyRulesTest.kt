package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AffiliateKeyRulesTest {
    @Test
    fun `field shows when no key is saved`() {
        assertTrue(AffiliateKeyRules.showKeyField(null))
        assertTrue(AffiliateKeyRules.showKeyField("  "))
    }

    @Test
    fun `field hides when a key is saved`() {
        assertFalse(AffiliateKeyRules.showKeyField("sup_afk_abc"))
    }

    @Test
    fun `editing only while logged out`() {
        assertTrue(AffiliateKeyRules.canEdit(false))
        assertFalse(AffiliateKeyRules.canEdit(true))
    }

    @Test
    fun `mask keeps start and last four`() {
        assertEquals("sup_afk_••••••••WXYZ", AffiliateKeyRules.mask("sup_afk_1234567890WXYZ"))
    }

    @Test
    fun `short key is fully hidden`() {
        assertEquals("••••••••", AffiliateKeyRules.mask("sup_afk_1234"))
        assertEquals("••••••••", AffiliateKeyRules.mask(""))
    }

    @Test
    fun `normalise trims pasted whitespace`() {
        assertEquals("sup_afk_x", AffiliateKeyRules.normalise("  sup_afk_x\n"))
    }

    @Test
    fun `normalise refuses blank`() {
        assertNull(AffiliateKeyRules.normalise(" \n "))
    }

    @Test
    fun `login uses the saved key even when the typed key is empty`() {
        assertEquals("sup_afk_saved", AffiliateKeyRules.loginKey("sup_afk_saved", ""))
    }

    @Test
    fun `login uses the typed key trimmed when none is saved`() {
        assertEquals("sup_afk_typed", AffiliateKeyRules.loginKey("", " sup_afk_typed\n"))
    }
}
