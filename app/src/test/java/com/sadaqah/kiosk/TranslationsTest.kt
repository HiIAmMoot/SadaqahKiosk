package com.sadaqah.kiosk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** All fifteen disclosure members, listed once so both tests below walk the same set. */
private fun disclosureMembers(s: Strings): List<String> = listOf(
    s.disclosureTitle,
    s.disclosureIntro,
    s.disclosureSendsHeading,
    s.disclosureSendsAmount,
    s.disclosureSendsIdentity,
    s.disclosureSendsHealth,
    s.disclosureIdentified,
    s.disclosureNeverHeading,
    s.disclosureNeverBody,
    s.disclosureDestinationHeading,
    s.disclosureOffBody,
    s.disclosurePrivacyLabel,
    s.disclosureTermsLabel,
    s.disclosureDismiss,
    s.disclosureReopen,
)

class TranslationsTest {

    @Test
    fun `custom amount wording is the short form`() {
        val expected = mapOf(
            Language.DUTCH   to Triple("ANDER BEDRAG", "ANDER", "BEDRAG"),
            Language.ENGLISH to Triple("CUSTOM AMOUNT", "CUSTOM", "AMOUNT"),
            Language.GERMAN  to Triple("ANDERER BETRAG", "ANDERER", "BETRAG"),
            Language.FRENCH  to Triple("AUTRE MONTANT", "AUTRE", "MONTANT"),
            Language.SPANISH to Triple("OTRO IMPORTE", "OTRO", "IMPORTE"),
            Language.ITALIAN to Triple("ALTRO IMPORTO", "ALTRO", "IMPORTO"),
            Language.TURKISH to Triple("DİĞER TUTAR", "DİĞER", "TUTAR"),
            Language.ARABIC  to Triple("مبلغ آخر", "مبلغ", "آخر"),
        )
        expected.forEach { (lang, t) ->
            val s = TranslationManager.stringsFor(lang)
            assertEquals("${lang.code} customAmount", t.first, s.customAmount)
            assertEquals("${lang.code} line1", t.second, s.customAmountLine1)
            assertEquals("${lang.code} line2", t.third, s.customAmountLine2)
        }
    }

    /**
     * A member present but empty compiles and ships a blank screen. The
     * interface catches a *missing* override; nothing catches an empty one.
     */
    @Test
    fun `every language defines every disclosure member`() {
        Language.entries.forEach { language ->
            val s = TranslationManager.stringsFor(language)
            disclosureMembers(s).forEachIndexed { i, value ->
                assertTrue("${language.code} member $i is blank", value.isNotBlank())
            }
        }
    }

    /**
     * URLs come from settings and differ per deployment. A hardcoded one in
     * copy would be wrong in every fork, and this phase's whole posture is that
     * the recipient is the endpoint the operator typed.
     */
    @Test
    fun `no translated disclosure copy contains a url`() {
        Language.entries.forEach { language ->
            val s = TranslationManager.stringsFor(language)
            disclosureMembers(s).forEach {
                assertFalse("${language.code}: copy must not embed a URL", it.contains("http"))
            }
        }
    }
}
