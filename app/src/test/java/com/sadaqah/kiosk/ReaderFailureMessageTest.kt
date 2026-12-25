package com.sadaqah.kiosk

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderFailureMessageTest {

    private val strings = TranslationManager.stringsFor(Language.DUTCH)

    @Test
    fun knownCausesGetTheirOwnText() {
        assertEquals(strings.cardReaderTimeout, cardReaderFailureMessage("Connection Timeout", -1, strings))
        assertEquals(strings.cardReaderNotFound, cardReaderFailureMessage("Reader not found", -1, strings))
    }

    /** SumUp words its messages in its own language, so none of it is shown. */
    @Test
    fun anythingElseIsOnlyOurOwnText() {
        assertEquals(strings.connectionFailed, cardReaderFailureMessage("Ein Fehler ist aufgetreten", -1, strings))
    }
}
