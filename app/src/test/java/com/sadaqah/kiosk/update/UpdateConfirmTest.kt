package com.sadaqah.kiosk.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The operator's confirmation is for one release, the one on screen when they gave the PIN. */
class UpdateConfirmTest {

    @Test
    fun itHoldsForTheReleaseItWasOpenedFor() {
        assertTrue(updateConfirmValid(confirmedTag = "v2.1.1", shownTag = "v2.1.1"))
    }

    @Test
    fun itDoesNotCarryOverToAnotherRelease() {
        assertFalse(updateConfirmValid(confirmedTag = "v2.1.1", shownTag = "v2.1.2"))
    }

    @Test
    fun noConfirmationOrNoReleaseIsNotValid() {
        assertFalse(updateConfirmValid(confirmedTag = null, shownTag = null))
        assertFalse(updateConfirmValid(confirmedTag = null, shownTag = "v2.1.1"))
        assertFalse(updateConfirmValid(confirmedTag = "v2.1.1", shownTag = null))
    }
}
