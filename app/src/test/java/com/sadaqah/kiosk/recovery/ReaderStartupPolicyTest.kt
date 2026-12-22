package com.sadaqah.kiosk.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderStartupPolicyTest {
    @Test
    fun opensReaderPageWhenSumUpCouldNotAnswer() {
        assertTrue(ReaderStartupPolicy.openReaderPage(null))
    }

    @Test
    fun opensReaderPageWhenNoReaderIsSaved() {
        assertTrue(ReaderStartupPolicy.openReaderPage(false))
    }

    @Test
    fun skipsReaderPageWhenReaderIsSaved() {
        assertFalse(ReaderStartupPolicy.openReaderPage(true))
    }
}
