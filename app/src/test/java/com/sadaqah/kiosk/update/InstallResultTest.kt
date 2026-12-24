package com.sadaqah.kiosk.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Test

class InstallResultTest {

    @Test
    fun aSuccessStatusIsSuccess() {
        assertEquals(ApkInstaller.Result.Success, installResult(PackageInstaller.STATUS_SUCCESS, ""))
    }

    @Test
    fun aFailureStatusIsAFailure() {
        assertEquals(
            ApkInstaller.Result.Failed(PackageInstaller.STATUS_FAILURE_INVALID, "bad apk"),
            installResult(PackageInstaller.STATUS_FAILURE_INVALID, "bad apk")
        )
        assertEquals(
            ApkInstaller.Result.Failed(PackageInstaller.STATUS_PENDING_USER_ACTION, "user_action_required"),
            installResult(PackageInstaller.STATUS_PENDING_USER_ACTION, "")
        )
    }

    /** No status in time: the install may still happen. */
    @Test
    fun noStatusIsUnknownNotFailed() {
        assertEquals(ApkInstaller.Result.Unknown, installResult(null, ""))
    }
}
