package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `approved review wording`() {
        val de = TranslationManager.stringsFor(Language.GERMAN)
        assertEquals("de minimumDonation", "Mindestspende: €1", de.minimumDonation)
        assertEquals("de maximumDonation", "Höchstspende: €5000", de.maximumDonation)
        assertEquals("de cardReaderTimeout", "Kartenleser reagiert nicht. Prüfen, ob er eingeschaltet und in der Nähe ist.", de.cardReaderTimeout)
        assertEquals("de browseForJsonFile", "📁 JSON-Datei auswählen", de.browseForJsonFile)
        assertEquals("de validJson", "Gültiges JSON", de.validJson)
        assertEquals("de thankYouDuration", "Dankesbildschirm", de.thankYouDuration)
        assertEquals("de bandDonorExperience", "Spendererlebnis", de.bandDonorExperience)
        assertTrue(de.disclosureOffBody.contains("abgesehen von einer lokalen Notiz zu einem Fehler oder Rollback, der einen Neustart des Kiosks erforderlich macht"))
        assertFalse(de.disclosureOffBody.contains("abgesehen von einem lokalen Hinweis auf einen Fehler oder ein Rollback, der schwerwiegend genug ist, um ihn neu zu starten"))

        val fr = TranslationManager.stringsFor(Language.FRENCH)
        assertEquals("fr paymentFailed", "Échec du paiement", fr.paymentFailed)
        assertEquals("fr cardReaderTimeout", "Délai dépassé. Vérifiez que le lecteur est allumé et à proximité.", fr.cardReaderTimeout)
        assertTrue(fr.disclosureOffBody.contains("d'un retour à une version antérieure"))
        assertFalse(fr.disclosureOffBody.contains("d'un rollback"))

        val es = TranslationManager.stringsFor(Language.SPANISH)
        assertEquals("es pleaseWait", "Espera, por favor...", es.pleaseWait)
        assertEquals("es cardReaderTimeout", "El lector no responde. Verifica que esté encendido y cerca.", es.cardReaderTimeout)

        val it = TranslationManager.stringsFor(Language.ITALIAN)
        assertEquals("it cardReaderTimeout", "Il lettore non risponde. Verifica che sia acceso e vicino.", it.cardReaderTimeout)
        assertTrue(it.disclosureOffBody.contains("di un ripristino di una versione precedente"))
        assertFalse(it.disclosureOffBody.contains("di un rollback"))

        val tr = TranslationManager.stringsFor(Language.TURKISH)
        assertEquals("tr chooseAmount", "TUTAR SEÇİN", tr.chooseAmount)
        assertEquals("tr enterAmount", "Tutar girin", tr.enterAmount)
        assertEquals("tr enterValidAmount", "Geçerli tutar girin", tr.enterValidAmount)
        assertEquals("tr resetAveragesConfirm", "Ölçüm dönemi şu andan itibaren yeniden başlatılsın mı? Bağışlar geçmişte kalır; yalnızca ortalamalar sıfırlanır.", tr.resetAveragesConfirm)
        assertTrue(tr.disclosureSendsHealth.contains("bu kioskun çalışma durumuyla ilgili olaylar"))
        assertFalse(tr.disclosureSendsHealth.contains("bu kioskun kendi sağlığıyla ilgili olaylar"))

        val ar = TranslationManager.stringsFor(Language.ARABIC)
        assertEquals("ar paymentSuccessful", "تم الدفع بنجاح", ar.paymentSuccessful)
        assertEquals("ar paymentFailed", "تعذر الدفع", ar.paymentFailed)
        assertEquals("ar notLoggedIn", "لم يتم تسجيل الدخول إلى SumUp", ar.notLoggedIn)
        assertEquals("ar screensaverIdleTimeout", "الخمول قبل شاشة التوقف", ar.screensaverIdleTimeout)
        assertEquals("ar screensaverDuration", "مدة شاشة التوقف", ar.screensaverDuration)
        assertEquals("ar pinApp", "تثبيت التطبيق على الشاشة", ar.pinApp)
        assertEquals("ar unpinApp", "إلغاء تثبيت التطبيق على الشاشة", ar.unpinApp)
        assertEquals("ar resetAveragesConfirm", "هل تريد بدء فترة القياس من الآن؟ تبقى التبرعات في السجل؛ تُصفّر المتوسطات فقط.", ar.resetAveragesConfirm)
        assertEquals("ar analyticsBackingOff", "انتظار قبل إعادة المحاولة", ar.analyticsBackingOff)
        assertTrue(ar.disclosureOffBody.contains("عطل أو رجوع إلى إصدار سابق خطير"))
        assertFalse(ar.disclosureOffBody.contains("عطل أو تراجع خطير"))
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
