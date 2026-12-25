package com.sadaqah.kiosk.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Silently installs an APK via PackageInstaller. Requires device-owner
 * privileges to actually be silent — UpdateManager enforces that upstream.
 */
class ApkInstaller(private val context: Context) {

    sealed class Result {
        data object Success : Result()
        data class Failed(val status: Int, val message: String) : Result()
        /** Committed, but no status arrived: Android may still install it. */
        data object Unknown : Result()
    }

    companion object {
        private const val INSTALL_STATUS_TIMEOUT_MS = 45_000L
    }

    /** [beforeCommit] runs once the APK is staged, right before the commit. */
    suspend fun install(apkFile: File, beforeCommit: () -> Unit = {}): Result = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = try { installer.createSession(params) } catch (e: Exception) {
            Log.e("ApkInstaller", "createSession failed: ${e.message}")
            return@withContext Result.Failed(-1, "createSession: ${e.message}")
        }

        val deferred = CompletableDeferred<Result>()
        val action = "com.sadaqah.kiosk.INSTALL_COMPLETE.$sessionId"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                Log.d("ApkInstaller", "session=$sessionId status=$status msg=$msg")
                deferred.complete(installResult(status, msg))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, IntentFilter(action))
        }

        try {
            installer.openSession(sessionId).use { session ->
                apkFile.inputStream().use { input ->
                    session.openWrite("apk", 0, apkFile.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                val piFlags =
                    PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(
                    context, sessionId,
                    Intent(action).setPackage(context.packageName),
                    piFlags
                )
                beforeCommit()
                session.commit(pi.intentSender)
                // A missing status broadcast (observed on some OEM ROMs when
                // the installer service is killed mid-verification) must not
                // suspend forever: that leaves showUpdatingOverlay up with no
                // recovery route besides the watchdog.
                //
                // This bounds only the wait for the broadcast after commit, not
                // the install, which is why running out of time is Unknown.
                withTimeoutOrNull(INSTALL_STATUS_TIMEOUT_MS) { deferred.await() }
                    ?: installResult(null, "")
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Log.e("ApkInstaller", "session commit failed: ${e.message}")
            Result.Failed(-1, "commit: ${e.message}")
        } finally {
            // Always remove the receiver, including the exception-before-await
            // path that used to leak it.
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        }
    }
}

/** [status] is PackageInstaller's answer to the commit, or null if none arrived in time. */
internal fun installResult(status: Int?, message: String): ApkInstaller.Result = when (status) {
    null -> ApkInstaller.Result.Unknown
    PackageInstaller.STATUS_SUCCESS -> ApkInstaller.Result.Success
    PackageInstaller.STATUS_PENDING_USER_ACTION -> ApkInstaller.Result.Failed(status, "user_action_required")
    else -> ApkInstaller.Result.Failed(status, message)
}
