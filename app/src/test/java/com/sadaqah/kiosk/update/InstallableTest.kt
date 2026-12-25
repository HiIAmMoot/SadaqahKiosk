package com.sadaqah.kiosk.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallableTest {

    private val current = SemVer.parse("2.1.3")!!
    private fun installable(target: String) = isInstallable(SemVer.parse(target)!!, current)

    @Test
    fun anyReleaseOfTheSameMajorInstalls() {
        assertTrue(installable("2.1.3"))
        assertTrue(installable("2.1.0"))
        assertTrue(installable("2.0.0"))
        assertTrue(installable("2.0.4-preview"))
        assertTrue(installable("2.2.0"))
    }

    @Test
    fun aHigherMajorIsAnUpgrade() {
        assertTrue(installable("3.0.0"))
    }

    @Test
    fun aLowerMajorIsBlocked() {
        assertFalse(installable("1.9.9"))
        assertFalse(installable("1.5.0"))
    }
}
