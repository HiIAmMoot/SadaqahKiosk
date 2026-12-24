package com.sadaqah.kiosk.update

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdateWatchdogReceiverTest {

    private val context = RuntimeEnvironment.getApplication()

    private fun packageReplacedAt(ms: Long) {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).lastUpdateTime = ms
    }

    private fun alarmFires() = UpdateWatchdogReceiver().onReceive(context, Intent(UpdateWatchdogReceiver.ACTION))

    @Before
    fun arm() {
        packageReplacedAt(1_000L)
        UpdateWatchdogReceiver.arm(context)
    }

    @Test
    fun anUnreplacedPackageIsCheckedTenMoreTimesAndThenGivenUp() {
        val armedAt = UpdateWatchdogReceiver.installArmedAt(context)
        repeat(UpdateWatchdogDecision.MAX_PENDING_CHECKS) {
            alarmFires()
            assertEquals(armedAt, UpdateWatchdogReceiver.installArmedAt(context))
        }
        alarmFires()
        assertFalse(UpdateWatchdogReceiver.isInstallPending(context))
    }

    /** Re-arming would have recorded the new package time and read it as never replaced. */
    @Test
    fun aBuildReplacedJustBeforeACheckIsStillJudgedOnItsHeartbeatLater() {
        packageReplacedAt(System.currentTimeMillis())
        alarmFires()
        assertTrue(UpdateWatchdogReceiver.isInstallPending(context))
        UpdateWatchdogReceiver.recordHeartbeat(context)
        alarmFires()
        assertFalse(UpdateWatchdogReceiver.isInstallPending(context))
    }
}
