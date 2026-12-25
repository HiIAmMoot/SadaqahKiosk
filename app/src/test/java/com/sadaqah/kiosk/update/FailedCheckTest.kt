package com.sadaqah.kiosk.update

import android.content.Context
import com.sadaqah.kiosk.model.Settings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A check that could not read GitHub leaves the running grace period alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FailedCheckTest {

    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences("update_state", Context.MODE_PRIVATE)

    private fun checkReturning(releases: List<ReleaseInfo>?) {
        prefs.edit()
            .putString(UpdateManager.KEY_UPDATE_DETECTED_TAG, "v9.0.0")
            .putLong(UpdateManager.KEY_UPDATE_DETECTED_AT, 1_000L)
            .commit()
        val manager = UpdateManager(
            context = context,
            initialSettings = Settings(),
            isNetworkAvailable = { true },
            onStartInstall = {},
            onFinishInstall = {},
            persistSettings = {},
            onNotification = {},
            listReleases = { releases }
        )
        runBlocking { manager.checkForUpdate().join() }
        manager.dispose()
    }

    @Test
    fun aFailedRequestKeepsTheDetectedReleaseAndItsTime() {
        checkReturning(null)
        assertEquals("v9.0.0", prefs.getString(UpdateManager.KEY_UPDATE_DETECTED_TAG, null))
        assertEquals(1_000L, prefs.getLong(UpdateManager.KEY_UPDATE_DETECTED_AT, 0L))
    }

    @Test
    fun anAnswerWithNothingToInstallClearsThem() {
        checkReturning(emptyList())
        assertEquals(null, prefs.getString(UpdateManager.KEY_UPDATE_DETECTED_TAG, null))
        assertEquals(0L, prefs.getLong(UpdateManager.KEY_UPDATE_DETECTED_AT, 0L))
    }
}
