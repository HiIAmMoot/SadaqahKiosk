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
    fun `German no-internet text is Kein Internet`() {
        assertEquals(
            "de noInternetConnection",
            "Kein Internet",
            TranslationManager.stringsFor(Language.GERMAN).noInternetConnection
        )
    }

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
    fun `min and max texts use the given currency symbol`() {
        Language.entries.forEach { lang ->
            val s = TranslationManager.stringsFor(lang)
            assertTrue("${lang.code} minMaxAmount uses symbol", s.minMaxAmount("$").contains("$1"))
            assertTrue("${lang.code} minimumDonation uses symbol", s.minimumDonation("$").contains("$1"))
            assertTrue("${lang.code} maximumDonation uses symbol", s.maximumDonation("$").contains("$5000"))
            assertFalse("${lang.code} minMaxAmount has no euro", s.minMaxAmount("$").contains("€"))
            assertFalse("${lang.code} minimumDonation has no euro", s.minimumDonation("$").contains("€"))
            assertFalse("${lang.code} maximumDonation has no euro", s.maximumDonation("$").contains("€"))
        }

        assertEquals("nl minimumDonation", "Minimale donatie is €1", DutchStrings.minimumDonation("€"))
        assertEquals("de minimumDonation", "Mindestspende: €1", GermanStrings.minimumDonation("€"))

        val euroTexts = mapOf(
            Language.DUTCH to Triple("(€1 - €5000)", "Minimale donatie is €1", "Maximale donatie is €5000"),
            Language.ENGLISH to Triple("(€1 - €5000)", "Minimum donation is €1", "Maximum donation is €5000"),
            Language.GERMAN to Triple("(€1 - €5000)", "Mindestspende: €1", "Höchstspende: €5000"),
            Language.FRENCH to Triple("(€1 - €5000)", "Don minimum €1", "Don maximum €5000"),
            Language.SPANISH to Triple("(€1 - €5000)", "Donación mínima €1", "Donación máxima €5000"),
            Language.ITALIAN to Triple("(€1 - €5000)", "Donazione minima €1", "Donazione massima €5000"),
            Language.TURKISH to Triple("(€1 - €5000)", "Minimum bağış €1", "Maksimum bağış €5000"),
            Language.ARABIC to Triple("(€1 - €5000)", "الحد الأدنى للتبرع €1", "الحد الأقصى للتبرع €5000"),
        )
        euroTexts.forEach { (lang, expected) ->
            val s = TranslationManager.stringsFor(lang)
            assertEquals("${lang.code} minMaxAmount EUR", expected.first, s.minMaxAmount("€"))
            assertEquals("${lang.code} minimumDonation EUR", expected.second, s.minimumDonation("€"))
            assertEquals("${lang.code} maximumDonation EUR", expected.third, s.maximumDonation("€"))
        }
    }

    @Test
    fun `approved review wording`() {
        val de = TranslationManager.stringsFor(Language.GERMAN)
        assertEquals("de minimumDonation", "Mindestspende: €1", de.minimumDonation("€"))
        assertEquals("de maximumDonation", "Höchstspende: €5000", de.maximumDonation("€"))
        assertEquals("de cardReaderTimeout", "Kartenleser reagiert nicht. Prüfen, ob er eingeschaltet und in der Nähe ist.", de.cardReaderTimeout)
        assertEquals("de browseForJsonFile", "📁 JSON-Datei auswählen", de.browseForJsonFile)
        assertEquals("de validJson", "Gültiges JSON", de.validJson)
        assertEquals("de thankYouDuration", "Dankesbildschirm", de.thankYouDuration)
        assertEquals("de bandDonorExperience", "Spendererlebnis", de.bandDonorExperience)
        assertTrue("de disclosureOffBody new fragment", de.disclosureOffBody.contains("abgesehen von einer lokalen Notiz zu einem Fehler oder Rollback, der einen Neustart des Kiosks erforderlich macht"))
        assertFalse("de disclosureOffBody old fragment", de.disclosureOffBody.contains("abgesehen von einem lokalen Hinweis auf einen Fehler oder ein Rollback, der schwerwiegend genug ist, um ihn neu zu starten"))

        val fr = TranslationManager.stringsFor(Language.FRENCH)
        assertEquals("fr paymentFailed", "Échec du paiement", fr.paymentFailed)
        assertEquals("fr cardReaderTimeout", "Délai dépassé. Vérifiez que le lecteur est allumé et à proximité.", fr.cardReaderTimeout)
        assertTrue("fr disclosureOffBody new fragment", fr.disclosureOffBody.contains("d'un retour à une version antérieure"))
        assertFalse("fr disclosureOffBody old fragment", fr.disclosureOffBody.contains("d'un rollback"))

        val es = TranslationManager.stringsFor(Language.SPANISH)
        assertEquals("es pleaseWait", "Espera, por favor...", es.pleaseWait)
        assertEquals("es cardReaderTimeout", "El lector no responde. Verifica que esté encendido y cerca.", es.cardReaderTimeout)

        val it = TranslationManager.stringsFor(Language.ITALIAN)
        assertEquals("it cardReaderTimeout", "Il lettore non risponde. Verifica che sia acceso e vicino.", it.cardReaderTimeout)
        assertTrue("it disclosureOffBody new fragment", it.disclosureOffBody.contains("di un ripristino di una versione precedente"))
        assertFalse("it disclosureOffBody old fragment", it.disclosureOffBody.contains("di un rollback"))
        // Italian review 2026-12-10: plural welcome, and labels that had the wrong meaning.
        assertEquals("it welcome", "BENVENUTI", it.welcome)
        assertEquals("it tfAllTime", "Da sempre", it.tfAllTime)
        assertEquals("it logOut", "Esci", it.logOut)
        assertEquals("it frequencyCountHeader", "Numero", it.frequencyCountHeader)
        assertEquals("it confirmDowngradeMessage", "Questa versione verrà installata alla prossima manutenzione.", it.confirmDowngradeMessage)

        val tr = TranslationManager.stringsFor(Language.TURKISH)
        assertEquals("tr chooseAmount", "TUTAR SEÇİN", tr.chooseAmount)
        assertEquals("tr enterAmount", "Tutar girin", tr.enterAmount)
        assertEquals("tr enterValidAmount", "Geçerli tutar girin", tr.enterValidAmount)
        assertEquals("tr resetAveragesConfirm", "Ölçüm dönemi şu andan itibaren yeniden başlatılsın mı? Bağışlar geçmişte kalır; yalnızca ortalamalar sıfırlanır.", tr.resetAveragesConfirm)
        assertTrue("tr disclosureSendsHealth new fragment", tr.disclosureSendsHealth.contains("bu kioskun çalışma durumuyla ilgili olaylar"))
        assertFalse("tr disclosureSendsHealth old fragment", tr.disclosureSendsHealth.contains("bu kioskun kendi sağlığıyla ilgili olaylar"))

        val ar = TranslationManager.stringsFor(Language.ARABIC)
        assertEquals("ar pleaseWait", "يرجى الانتظار...", ar.pleaseWait)
        assertEquals("ar paymentSuccessful", "تم الدفع بنجاح", ar.paymentSuccessful)
        assertEquals("ar paymentFailed", "تعذر الدفع", ar.paymentFailed)
        assertEquals("ar notLoggedIn", "لم يتم تسجيل الدخول إلى SumUp", ar.notLoggedIn)
        assertEquals("ar screensaverIdleTimeout", "الخمول قبل شاشة التوقف", ar.screensaverIdleTimeout)
        assertEquals("ar screensaverDuration", "مدة شاشة التوقف", ar.screensaverDuration)
        assertEquals("ar pinApp", "تثبيت التطبيق على الشاشة", ar.pinApp)
        assertEquals("ar unpinApp", "إلغاء تثبيت التطبيق على الشاشة", ar.unpinApp)
        assertEquals("ar resetAveragesConfirm", "هل تريد بدء فترة القياس من الآن؟ تبقى التبرعات في السجل؛ تُصفّر المتوسطات فقط.", ar.resetAveragesConfirm)
        assertEquals("ar analyticsBackingOff", "انتظار قبل إعادة المحاولة", ar.analyticsBackingOff)
        assertTrue("ar disclosureOffBody new fragment", ar.disclosureOffBody.contains("عطل أو رجوع إلى إصدار سابق خطير"))
        assertFalse("ar disclosureOffBody old fragment", ar.disclosureOffBody.contains("عطل أو تراجع خطير"))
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

    /** The operator disclosure lists the kiosk name among what is sent, in every language. */
    @Test
    fun `the disclosure names the kiosk name in every language`() {
        val expected = mapOf(
            Language.ENGLISH to "This kiosk's install id, its kiosk code if one is set, and the kiosk name set in Settings.",
            Language.DUTCH   to "De installatie-ID van deze kiosk, de kioskcode indien ingesteld, en de kiosknaam uit de instellingen.",
            Language.GERMAN  to "Die Installations-ID dieses Kiosks, falls festgelegt der Kiosk-Code, und der in den Einstellungen festgelegte Kiosk-Name.",
            Language.FRENCH  to "L'ID d'installation de ce kiosque, son code de kiosque s'il en a un, et le nom du kiosque défini dans les paramètres.",
            Language.SPANISH to "El ID de instalación de este kiosco, su código de kiosco si tiene uno configurado, y el nombre del kiosco definido en los ajustes.",
            Language.ITALIAN to "L'ID di installazione di questo chiosco, il suo codice se impostato, e il nome del chiosco scelto nelle impostazioni.",
            Language.TURKISH to "Bu kioskun kurulum kimliği, varsa kiosk kodu ve ayarlarda belirlenen kiosk adı.",
            Language.ARABIC  to "معرّف التثبيت لهذا الكشك، ورمز الكشك إن وُجد، واسم الكشك المحدد في الإعدادات.",
        )
        assertEquals("every language is covered", Language.entries.toSet(), expected.keys)
        expected.forEach { (lang, text) ->
            assertEquals("${lang.code} disclosureSendsIdentity", text, TranslationManager.stringsFor(lang).disclosureSendsIdentity)
        }
    }

    /** SumUp's error text is sent since 2.1.0, so no language may still promise that nothing
     *  of SumUp's transactions is, and each has to say the text goes out. */
    @Test
    fun `the disclosure says SumUp's messages are sent`() {
        Language.entries.forEach { language ->
            val s = TranslationManager.stringsFor(language)
            assertFalse("${language.code} still promises it", s.disclosureNeverBody.contains("SumUp"))
            assertTrue("${language.code} does not say it", s.disclosureSendsHealth.contains("SumUp"))
        }
    }

    /** A checkout without a clear result goes out with our reference, amount and currency. */
    @Test
    fun `the disclosure says what an unclear payment sends`() {
        val expected = mapOf(
            Language.DUTCH   to "Bij een betaling zonder duidelijke uitkomst ook onze betalingsreferentie, het bedrag en de valuta.",
            Language.ENGLISH to "For a payment without a clear result, also our payment reference, the amount and the currency.",
            Language.GERMAN  to "Bei einer Zahlung ohne klares Ergebnis auch unsere Zahlungsreferenz, Betrag und Währung.",
            Language.FRENCH  to "Pour un paiement sans résultat clair, aussi notre référence de paiement, le montant et la devise.",
            Language.SPANISH to "Si un pago queda sin resultado claro, también nuestra referencia de pago, el importe y la moneda.",
            Language.ITALIAN to "Per un pagamento senza esito chiaro, anche il nostro riferimento di pagamento, l'importo e la valuta.",
            Language.TURKISH to "Sonucu belli olmayan bir ödemede ayrıca bizim ödeme referansımız, tutar ve para birimi.",
            Language.ARABIC  to "وعند دفعة بلا نتيجة واضحة، يُرسل أيضًا مرجع الدفع الخاص بنا والمبلغ والعملة.",
        )
        assertEquals("every language is covered", Language.entries.toSet(), expected.keys)
        expected.forEach { (lang, sentence) ->
            assertTrue(
                "${lang.code} disclosureSendsHealth does not say it",
                TranslationManager.stringsFor(lang).disclosureSendsHealth.endsWith(" $sentence")
            )
        }
    }

    /** The affiliate key settings screen ships in every language, with the approved nl/en wording. */
    @Test
    fun `every language defines the affiliate key texts`() {
        Language.entries.forEach { language ->
            val s = TranslationManager.stringsFor(language)
            listOf(s.affiliateKeySettings, s.affiliateKeyLogOutToEdit, s.affiliateKeyEmpty).forEachIndexed { i, v ->
                assertTrue("${language.code} affiliate key text $i is blank", v.isNotBlank())
            }
        }
        assertEquals("SumUp affiliate key", EnglishStrings.affiliateKeySettings)
        assertEquals("Log out to change the key", EnglishStrings.affiliateKeyLogOutToEdit)
        assertEquals("SumUp affiliate key", DutchStrings.affiliateKeySettings)
        assertEquals("Log uit om de key te wijzigen", DutchStrings.affiliateKeyLogOutToEdit)
    }
}
