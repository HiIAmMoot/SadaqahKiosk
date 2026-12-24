package com.sadaqah.kiosk.update

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.SharedPreferences
import android.os.BatteryManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.sadaqah.kiosk.BuildConfig
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.recovery.DailyMaintenanceSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI-facing events surfaced as Toasts / banners by MainActivity. The reasons
 * stay inside the manager for logs; UI maps these enums to localised strings.
 */
sealed class UpdateNotification {
    data object AlreadyLatest : UpdateNotification()
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateNotification()
    data object CheckFailed : UpdateNotification()
    data object BatteryTooLow : UpdateNotification()
    data object NoNetwork : UpdateNotification()
    data object NotDeviceOwner : UpdateNotification()
    /** [reason] is a short fixed constant chosen at the fire site, never the
     *  installer's own status text — that is vendor-supplied and makes a poor
     *  grouping key. Defaulted so existing `is InstallFailed` arms still compile. */
    data class InstallFailed(val reason: String? = null) : UpdateNotification()
}

data class RepoCoords(val owner: String, val name: String) {
    fun toUrl() = "https://github.com/$owner/$name"
}

data class TargetResolution(
    val target: ReleaseInfo?,
    /**
     * True when a preview pin has been superseded and the caller must reset
     * `autoUpdateTargetVersion` to "latest". Skipping that write would leave the
     * pin matching the preview again on the next check, swinging the kiosk
     * between preview and stable every night.
     */
    val pinExpired: Boolean = false
)

/**
 * Whether tonight's maintenance installs the target: a pin and a hotfix go at
 * once, anything else waits out the grace period from when it was first seen.
 */
fun shouldInstallTonight(
    pinned: Boolean,
    hotfix: Boolean,
    detectedAtMs: Long,
    graceDays: Int,
    nowMs: Long
): Boolean =
    pinned || hotfix || (detectedAtMs > 0 && nowMs - detectedAtMs >= graceDays * 86_400_000L)

/**
 * Picks the release every automatic path targets — the update badge, the 02:00
 * maintenance install, the grace-period schedule and "Install now" all read the
 * result via [UpdateManager.latestKnown].
 *
 * Previews are skipped when resolving "latest", so publishing one never reaches
 * the fleet. Pinning to a preview still selects it: a pin is explicit operator
 * consent, which is what makes testing a build on one kiosk possible.
 *
 * A preview pin is deliberately temporary. It expires as soon as a non-preview
 * release *newer than the preview* exists, so a test kiosk rejoins the stable
 * track by itself. Comparing against the preview rather than against the newest
 * stable is what lets you pin a preview that runs ahead of the current stable
 * (`1.3.7-preview` while `1.3.6` is live) without it immediately undoing itself.
 *
 * [eligible] must already be filtered to installable releases, sorted newest-first.
 */
fun resolveUpdateTarget(
    eligible: List<ReleaseInfo>,
    pinned: SemVer?,
    pinnedIsPreview: Boolean = pinned?.isPreview == true
): TargetResolution {
    if (pinned == null) {
        return TargetResolution(eligible.firstOrNull { !it.isPreview })
    }
    if (pinnedIsPreview) {
        val supersededBy = eligible.firstOrNull { !it.isPreview && it.version > pinned }
        if (supersededBy != null) return TargetResolution(supersededBy, pinExpired = true)
    }
    return TargetResolution(eligible.firstOrNull { it.version == pinned })
}

/**
 * Whether [release] is the one the watchdog rolled back. The tag names the exact
 * release; an install armed by a build that stored no tag is matched by version.
 */
fun isQuarantined(release: ReleaseInfo, failedTag: String?, failedVersion: String?): Boolean =
    if (failedTag != null) release.tag == failedTag
    else failedVersion != null && release.version == SemVer.parse(failedVersion)

/** Pinning the rolled-back release anew is the operator asking for another try. */
fun pinLiftsQuarantine(oldPin: String, newPin: String, failedTag: String?, failedVersion: String?): Boolean {
    if (oldPin == newPin) return false
    val failed = (failedTag ?: failedVersion)?.let(SemVer::parse) ?: return false
    return SemVer.parse(newPin) == failed
}

/** The release the grace period is counting for, and when it was first seen. */
data class DetectedRelease(val tag: String?, val atMs: Long)

/**
 * What to remember after a check that succeeded with [target]. The time only
 * carries over for the same release; null when there is nothing to install.
 */
fun detectedAfterCheck(stored: DetectedRelease, target: ReleaseInfo?, current: SemVer, nowMs: Long): DetectedRelease? =
    when {
        target == null || target.version == current -> null
        stored.tag == target.tag && stored.atMs > 0 -> stored
        else -> DetectedRelease(target.tag, nowMs)
    }

/**
 * Whether the pin is on a preview: by its tag suffix, or by GitHub's pre-release
 * box. [storedPreviewPin] remembers the latter once the release is no longer listed.
 */
fun pinIsPreview(pinned: SemVer, listed: List<ReleaseInfo>, storedPreviewPin: String?): Boolean =
    pinned.isPreview ||
        (listed.firstOrNull { it.version == pinned }?.isPreview ?: (storedPreviewPin == pinned.toString()))

/** Whether the nightly run may install at all. A pin does not override the auto-update switch. */
fun unattendedInstallAllowed(autoUpdateEnabled: Boolean, quarantined: Boolean): Boolean =
    autoUpdateEnabled && !quarantined

/** Whether a confirmation given for [confirmedTag] still covers the release now shown. */
fun updateConfirmValid(confirmedTag: String?, shownTag: String?): Boolean =
    confirmedTag != null && confirmedTag == shownTag

/** Runs [start] unless a payment is in progress. Returns whether it ran. */
internal fun claimInstall(paymentBusy: () -> Boolean, start: () -> Unit): Boolean {
    if (paymentBusy()) return false
    start()
    return true
}

private const val INSTALL_HOLD_POLL_MS = 5_000L

/** Past the watchdog's last check, in case its alarms run late. */
internal const val INSTALL_HOLD_MAX_MS = (UpdateWatchdogDecision.MAX_PENDING_CHECKS + 2) * 60_000L

/**
 * Waits while a committed install without a status may still replace this process, so no
 * payment starts that it would cut off.
 */
internal suspend fun holdForInstall(
    pending: () -> Boolean,
    sleep: suspend (Long) -> Unit,
    cover: suspend () -> Unit = {}
) {
    if (pending()) cover()
    var waited = 0L
    while (waited < INSTALL_HOLD_MAX_MS && pending()) {
        sleep(INSTALL_HOLD_POLL_MS)
        waited += INSTALL_HOLD_POLL_MS
    }
}

fun parseGitHubRepoUrl(url: String): RepoCoords? {
    val cleaned = url.trim().removeSuffix("/").removeSuffix(".git")
    val regex = Regex("^https?://(?:www\\.)?github\\.com/([^/\\s]+)/([^/\\s]+)$")
    val m = regex.matchEntire(cleaned) ?: return null
    return RepoCoords(m.groupValues[1], m.groupValues[2])
}

class UpdateManager(
    private val context: Context,
    initialSettings: Settings,
    private val isNetworkAvailable: () -> Boolean,
    private val onStartInstall: (ReleaseInfo) -> Unit,
    private val onFinishInstall: () -> Unit,
    /** Takes a MUTATION, not a finished object, and that is the whole point.
     *  This class keeps its own `settings` snapshot, refreshed only when
     *  MainActivity calls [refreshSettings] from the main thread, while these
     *  writes are issued from a Dispatchers.Default coroutine. Handing over a
     *  whole object built from that snapshot persisted everything it held,
     *  reverting any operator change made since the last refresh -- in
     *  app_prefs and in live Compose state, so the UI moved under the
     *  operator's hands. The realistic case is enabling analytics while the
     *  30-second post-boot check is in flight: analyticsEnabled goes back to
     *  false and the kiosk stops reporting, silently.
     *
     *  A mutation is applied against whatever MainActivity holds at the moment
     *  it runs, so only the field this class means to change is changed. */
    private val persistSettings: ((Settings) -> Settings) -> Unit,
    private val onNotification: (UpdateNotification) -> Unit,
    private val prepareForInstall: () -> Unit = {},
    /** Hides again what [prepareForInstall] brought up, while an unconfirmed install is waited out. */
    private val coverForHold: () -> Unit = {},
    /** True while a donor's payment is queued or open; nothing is installed over it. */
    private val paymentBusy: () -> Boolean = { false },
    /** Null when the releases could not be read. A parameter so a test can fail the request. */
    private val listReleases: suspend (RepoCoords) -> List<ReleaseInfo>? = {
        GitHubReleasesClient(it.owner, it.name).listReleases()
    }
) {
    // @Volatile because persistSettings now writes this from Dispatchers.Default
    // as well as from the main thread. Each scope.launch already supplies a
    // happens-before edge in practice, but that is an accident of how the
    // callers happen to be written rather than a property of this field.
    @Volatile
    private var settings: Settings = initialSettings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs: SharedPreferences =
        context.getSharedPreferences("update_state", Context.MODE_PRIVATE)
    private val downloader = ApkDownloader(context)
    private val validator = ApkValidator(context)
    private val installer = ApkInstaller(context)
    private val backup = BackupStore(context)

    /**
     * Tracks the currently in-flight check so a rapid second tap from the UI
     * cancels the first instead of racing for the result.
     */
    private var inflightCheck: Job? = null

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    var latestKnown by mutableStateOf<ReleaseInfo?>(null)
        private set

    /** All eligible releases sorted newest-first. Powers the target-version dropdown. */
    var availableReleases by mutableStateOf<List<ReleaseInfo>>(emptyList())
        private set

    val currentVersion: SemVer = SemVer.parse(BuildConfig.VERSION_NAME)
        ?: SemVer(0, 0, 0)

    val updateAvailableSince: Long
        get() = prefs.getLong(KEY_UPDATE_DETECTED_AT, 0L)

    fun refreshSettings(s: Settings) {
        val oldPin = settings.autoUpdateTargetVersion
        settings = s
        if (pinLiftsQuarantine(oldPin, s.autoUpdateTargetVersion, failedReleaseTag(), failedReleaseVersion())) {
            liftQuarantine()
        }
    }

    private fun failedReleaseTag(): String? =
        prefs.getString(UpdateWatchdogReceiver.KEY_FAILED_RELEASE_TAG, null)

    private fun failedReleaseVersion(): String? =
        prefs.getString(UpdateWatchdogReceiver.KEY_FAILED_RELEASE_VERSION, null)

    private fun isQuarantinedNow(release: ReleaseInfo): Boolean =
        isQuarantined(release, failedReleaseTag(), failedReleaseVersion())

    private fun liftQuarantine() {
        prefs.edit {
            remove(UpdateWatchdogReceiver.KEY_FAILED_RELEASE_TAG)
            remove(UpdateWatchdogReceiver.KEY_FAILED_RELEASE_VERSION)
        }
    }

    fun hasActionableUpdate(): Boolean {
        val tgt = latestKnown ?: return false
        return tgt.version != currentVersion
    }

    fun isPinned(): Boolean = settings.autoUpdateTargetVersion != "latest"

    fun pinnedTarget(): SemVer? = SemVer.parse(settings.autoUpdateTargetVersion)?.let {
        if (it < MIN_AUTO_UPDATE_VERSION) MIN_AUTO_UPDATE_VERSION else it
    }

    private fun repoCoords(): RepoCoords? = parseGitHubRepoUrl(settings.updateRepoUrl)

    /**
     * True when [target] can be installed silently from the current build.
     *
     * Our release convention is that all releases sharing the same
     * `major.minor` also share the same `versionCode` — so installing any
     * `1.3.X` from any other `1.3.Y` is treated by Android as a reinstall, not
     * a downgrade. Cross-track changes (`1.3.X → 1.4.X`) bump versionCode.
     *
     * As a result:
     *   - Same `(major, minor)` → reinstall (allowed, exact patch level chosen)
     *   - Higher `(major, minor)` → upgrade (allowed)
     *   - Lower `(major, minor)` → real versionCode downgrade (blocked — Android
     *     won't accept it, and the watchdog couldn't roll back from one either)
     */
    private fun isInstallable(target: SemVer): Boolean {
        if (target.major != currentVersion.major) return target.major > currentVersion.major
        if (target.minor != currentVersion.minor) return target.minor > currentVersion.minor
        return true // same major.minor — any patch level is a reinstall
    }

    /** Cancels all in-flight work. Must be called from the owning Activity's onDestroy. */
    fun dispose() {
        scope.cancel()
    }

    /**
     * Wall-clock time the auto-update path will fire, or null if nothing is
     * scheduled. Only returns non-null when auto-update is enabled AND target
     * is "latest" — pinned versions are user-driven so we don't claim them as
     * "scheduled" in the UI.
     */
    fun nextScheduledInstallTime(): Long? {
        if (!hasActionableUpdate()) return null
        if (!settings.autoUpdateEnabled) return null
        if (isPinned()) return null
        if (latestKnown?.let(::isQuarantinedNow) == true) return null
        val detectedAt = updateAvailableSince
        if (detectedAt == 0L) return null
        if (latestKnown?.isHotfix == true) return nextDailyMaintenanceAfter(System.currentTimeMillis())
        val graceExpiry = detectedAt + settings.autoUpdateGraceDays * 24L * 60 * 60 * 1000
        return nextDailyMaintenanceAfter(graceExpiry)
    }

    /** Returns the next maintenance instant (02:00 plus this kiosk's minute) at-or-after [fromMillis]. */
    private fun nextDailyMaintenanceAfter(fromMillis: Long): Long {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = fromMillis
            set(java.util.Calendar.HOUR_OF_DAY, DailyMaintenanceSchedule.HOUR)
            set(
                java.util.Calendar.MINUTE,
                DailyMaintenanceSchedule.offsetMinutesFor(settings.kioskCode, settings.installId)
            )
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis < fromMillis) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    // ── Check ──────────────────────────────────────────────────────────────────

    /**
     * Single-flight. A second call while one is in-flight cancels the first
     * before starting the new one, so [state], [latestKnown], and the
     * detected-at marker stay consistent.
     *
     * [silent] = no UI notifications (used for the startup and 02:00 checks).
     */
    fun checkForUpdate(silent: Boolean = true): Job {
        inflightCheck?.cancel()
        val job = scope.launch {
            state = UpdateState.Checking
            val coords = repoCoords()
            if (coords == null) {
                Log.e("UpdateManager", "Invalid repo URL: '${settings.updateRepoUrl}'")
                if (!silent) onNotification(UpdateNotification.CheckFailed)
                state = UpdateState.Idle
                return@launch
            }
            try {
                val all = listReleases(coords)
                if (all == null) {
                    // What is already known and its grace time stay as they are.
                    if (!silent) onNotification(UpdateNotification.CheckFailed)
                    state = UpdateState.Idle
                    return@launch
                }
                // Eligible = anything we could actually install on this device.
                // Patch-level "downgrades" within the same major.minor track are
                // fine because they share versionCode (Android sees them as
                // reinstalls). Cross-track downgrades stay blocked.
                val eligible = all
                    .filter { it.version >= MIN_AUTO_UPDATE_VERSION }
                    .filter { isInstallable(it.version) }
                    .sortedByDescending { it.version }
                availableReleases = eligible

                val pinned = pinnedTarget()
                val pinnedIsPreview = pinned != null &&
                    pinIsPreview(pinned, all, prefs.getString(KEY_PREVIEW_PIN, null))
                prefs.edit {
                    if (pinnedIsPreview) putString(KEY_PREVIEW_PIN, pinned.toString()) else remove(KEY_PREVIEW_PIN)
                }
                val resolution = resolveUpdateTarget(eligible, pinned, pinnedIsPreview)
                if (resolution.pinExpired) {
                    Log.d("UpdateManager", "Preview pin '${settings.autoUpdateTargetVersion}' superseded — reverting to latest")
                    try { persistSettings { it.copy(autoUpdateTargetVersion = "latest") } }
                    catch (e: Exception) {
                        Log.e("UpdateManager", "persistSettings (expire preview pin) failed: ${e.message}")
                    }
                }
                val target = resolution.target
                val stored = DetectedRelease(prefs.getString(KEY_UPDATE_DETECTED_TAG, null), updateAvailableSince)
                // Drop any stale download if the target changed since we last looked.
                if (target != null && stored.tag != null && stored.tag != target.tag) {
                    Log.d("UpdateManager", "Resolved target changed (${stored.tag} → ${target.tag}) — cleaning download")
                    downloader.cleanupExcept(target.version)
                }
                val detected = detectedAfterCheck(stored, target, currentVersion, System.currentTimeMillis())
                prefs.edit {
                    if (detected == null) {
                        remove(KEY_UPDATE_DETECTED_AT)
                        remove(KEY_UPDATE_DETECTED_TAG)
                    } else {
                        putLong(KEY_UPDATE_DETECTED_AT, detected.atMs)
                        putString(KEY_UPDATE_DETECTED_TAG, detected.tag)
                    }
                }
                latestKnown = target

                if (!silent) {
                    onNotification(
                        if (target != null && detected != null) UpdateNotification.UpdateAvailable(target)
                        else UpdateNotification.AlreadyLatest
                    )
                }
                if (target == null) Log.d("UpdateManager", "No eligible release found")
                state = UpdateState.Idle
            } catch (e: Exception) {
                Log.e("UpdateManager", "checkForUpdate failed: ${e.message}")
                if (!silent) onNotification(UpdateNotification.CheckFailed)
                state = UpdateState.Idle
            }
        }
        inflightCheck = job
        return job
    }

    // ── Daily maintenance (02:00-02:30) ──────────────────────────────────────────────

    suspend fun runDailyMaintenance() {
        checkForUpdate(silent = true).join()
        val target = latestKnown ?: return
        if (target.version == currentVersion) return
        if (!preflightOk(silent = true)) return

        // No download either: with auto-update off, or for a rolled-back release,
        // only Install now installs.
        val quarantined = isQuarantinedNow(target)
        if (!unattendedInstallAllowed(settings.autoUpdateEnabled, quarantined)) {
            Log.d("UpdateManager", "Not installing v${target.version} unattended (autoUpdate=${settings.autoUpdateEnabled}, rolledBack=$quarantined)")
            return
        }

        val shouldInstall = shouldInstallTonight(
            pinned = isPinned(),
            hotfix = target.isHotfix,
            detectedAtMs = updateAvailableSince,
            graceDays = settings.autoUpdateGraceDays,
            nowMs = System.currentTimeMillis()
        )

        val apk = downloader.download(target) { /* nightly silent */ }
        if (apk == null) {
            Log.w("UpdateManager", "Daily download failed for v${target.version}")
            // Only consumed when this download was actually for installing
            // tonight (shouldInstall) — a pre-caching download outside the
            // grace window was never an install attempt.
            if (shouldInstall) consumeSkipSignatureCheckOnce()
            return
        }
        if (shouldInstall) installResolved(target, apk)
        else Log.d("UpdateManager", "v${target.version} downloaded; install deferred (grace window)")
    }

    // ── User-initiated install ─────────────────────────────────────────────────

    fun startUpdateNow(): Job = scope.launch {
        val target = latestKnown
        if (target == null) {
            Log.w("UpdateManager", "startUpdateNow with no target — run a check first")
            onNotification(UpdateNotification.CheckFailed)
            withContext(Dispatchers.Main) { onFinishInstall() }
            return@launch
        }
        if (!preflightOk(silent = false)) {
            withContext(Dispatchers.Main) { onFinishInstall() }
            return@launch
        }
        // Tapping Install now is the operator asking for another try.
        if (isQuarantinedNow(target)) liftQuarantine()

        state = UpdateState.Downloading(target, 0)
        val apk = downloader.download(target) { pct ->
            state = UpdateState.Downloading(target, pct)
        }
        if (apk == null) {
            Log.e("UpdateManager", "Download failed for v${target.version}")
            onNotification(UpdateNotification.InstallFailed("download_failed"))
            state = UpdateState.Idle
            // An operator-initiated call is always an install attempt, unlike
            // the nightly path's pre-caching download — see consumeSkipSignatureCheckOnce.
            consumeSkipSignatureCheckOnce()
            withContext(Dispatchers.Main) { onFinishInstall() }
            return@launch
        }
        installResolved(target, apk)
    }

    /**
     * Clears `skipApkSignatureCheckOnce` and persists the change, if it was
     * set. Called on every exit from an install attempt that read it,
     * including a failed download that never reached [installResolved] at
     * all — "once" means one attempt, not one success. Leaving it set across
     * a failed attempt would let the next unattended 02:00 run silently
     * accept an APK signed by any key, against a `updateRepoUrl` an operator
     * can already edit.
     */
    private fun consumeSkipSignatureCheckOnce() {
        // No early-out on the local snapshot. It would read a value that can
        // be staler than the one the mutation writes against, and the two
        // disagree in the direction that matters: a snapshot still saying
        // false while the live value is true would skip the clear and leave
        // the bypass armed. The mutation is idempotent, so running it when
        // the flag is already false costs one redundant write on a path that
        // runs at most once per install attempt.
        //
        // Non-suspending on purpose: this is called from a `finally` that must
        // still run when the scope has been cancelled, and again immediately
        // before installer.install() where it has to complete before the
        // process can be replaced. Both rule out hopping threads to get here.
        try {
            persistSettings { it.copy(skipApkSignatureCheckOnce = false) }
        } catch (e: Exception) {
            Log.e("UpdateManager", "persistSettings (clear skip-sig) failed: ${e.message}")
        }
    }

    private suspend fun installResolved(target: ReleaseInfo, apkFile: java.io.File) {
        // Captured before any early return so the finally below always
        // consumes what was true when this attempt started, not whatever
        // settings happens to hold by the time it runs.
        val hadSkipSignatureCheck = settings.skipApkSignatureCheckOnce
        // The process is replaced out from under a real success, so the
        // watchdog must survive to check the new build's heartbeat; every
        // other exit — including a cancelled scope — must disarm it, or a
        // torn-down attempt leaves the marker armed and the watchdog "rolls
        // back" the version that is still running 60s later.
        // True from the commit until the installer reports a failure.
        var installMayHappen = false
        try {
            // Safety net for stale pins to a different major.minor track that
            // would slip past the dropdown filter.
            if (!isInstallable(target.version)) {
                Log.w("UpdateManager", "Cross-track downgrade refused — target=${target.version} current=$currentVersion")
                onNotification(UpdateNotification.InstallFailed("downgrade_blocked"))
                state = UpdateState.Idle
                withContext(Dispatchers.Main) { onFinishInstall() }
                return
            }

            // Within the same major.minor track the new APK shares versionCode
            // with the installed one, so the validator's `newCode < installedCode`
            // check passes without needing allowDowngrade. If a build accidentally
            // bumped versionCode within a track, this keeps validation strict.
            val validation = validator.validate(
                apkFile = apkFile,
                allowDowngrade = false,
                skipSignatureCheck = hadSkipSignatureCheck
            )
            if (validation is ApkValidator.Result.Reject) {
                Log.e("UpdateManager", "Validation rejected: ${validation.reason}")
                onNotification(UpdateNotification.InstallFailed("validation_rejected"))
                state = UpdateState.Idle
                withContext(Dispatchers.Main) { onFinishInstall() }
                return
            }

            state = UpdateState.ReadyToInstall(target, apkFile.absolutePath)
            // Checked and claimed in one main-thread step: onStartInstall covers the
            // donation grid, so no payment can start after it.
            val claimed = withContext(Dispatchers.Main) {
                claimInstall(paymentBusy) { onStartInstall(target) }
            }
            if (!claimed) {
                Log.w("UpdateManager", "Payment in progress — install of v${target.version} deferred")
                state = UpdateState.Idle
                withContext(Dispatchers.Main) { onFinishInstall() }
                return
            }
            state = UpdateState.Installing(target)

            backup.saveCurrentApk()
            // Read by the new build if the watchdog has to roll it back.
            prefs.edit().putString(UpdateWatchdogReceiver.KEY_INSTALL_TAG, target.tag).commit()

            // UI callback — switch to main thread because the body touches the
            // Window/Activity (system bars, lock task). Synchronous so the install
            // commit doesn't race the teardown.
            try {
                withContext(Dispatchers.Main) { prepareForInstall() }
            } catch (e: Exception) {
                Log.w("UpdateManager", "prepareForInstall threw: ${e.message}")
            }

            // Cleared HERE, not only in the finally below, and the difference is
            // the whole point. persistSettings lands in saveSettings, which uses
            // apply() -- an async write handed to QueuedWork. On the success path
            // the finally runs microseconds before PackageInstaller replaces this
            // process, and exit does not drain that queue, so the clear can be
            // lost and the bypass survives into the next unattended 02:00 run.
            // That is the exact hole this flag's "once" exists to close.
            //
            // Safe to clear before the install: validation at :401 already read
            // the captured local, not this field, so nothing downstream consults
            // it again. The finally still covers every failure path, and is a
            // no-op once this has run.
            consumeSkipSignatureCheckOnce()

            val result = withContext(Dispatchers.IO) {
                // Armed once the APK is staged, so its 60 s start at the commit.
                installer.install(apkFile) {
                    UpdateWatchdogReceiver.arm(context, delayMs = 60_000L)
                    installMayHappen = true
                }
            }
            when (result) {
                is ApkInstaller.Result.Success -> {
                    Log.d("UpdateManager", "Install commit returned SUCCESS")
                    downloader.cleanupAll()
                    // Process dies here; PackageReplacedReceiver relaunches us.
                }
                ApkInstaller.Result.Unknown -> {
                    // Left armed: if this still installs and does not start, it is rolled back.
                    Log.w("UpdateManager", "No install status for v${target.version} — watchdog stays armed")
                    onNotification(UpdateNotification.InstallFailed("status_unknown"))
                    // The updating screen stays over the grid until the watchdog is done
                    // with it, unless the install replaces this process first.
                    holdForInstall(
                        pending = { UpdateWatchdogReceiver.isInstallPending(context) },
                        sleep = { delay(it) },
                        cover = { withContext(Dispatchers.Main) { coverForHold() } }
                    )
                    state = UpdateState.Idle
                    withContext(Dispatchers.Main) { onFinishInstall() }
                }
                is ApkInstaller.Result.Failed -> {
                    installMayHappen = false
                    Log.e("UpdateManager", "Install failed status=${result.status} msg=${result.message}")
                    onNotification(UpdateNotification.InstallFailed("commit_failed"))
                    state = UpdateState.Idle
                    withContext(Dispatchers.Main) { onFinishInstall() }
                }
            }
        } finally {
            if (!installMayHappen) {
                UpdateWatchdogReceiver.disarm(context)
            }
            // Unconditional. Guarding this on `hadSkipSignatureCheck` reinstates,
            // one frame up, exactly the stale-snapshot early-out that was deleted
            // from inside consumeSkipSignatureCheckOnce: that local was captured
            // at :390 from this class's own copy of settings, so an operator who
            // arms the bypass after the capture has it survive a failed attempt
            // into the next unattended 02:00 run. The mutation is idempotent.
            consumeSkipSignatureCheckOnce()
        }
    }

    // ── Preflight ──────────────────────────────────────────────────────────────

    private fun preflightOk(silent: Boolean): Boolean {
        if (!isDeviceOwner()) {
            Log.w("UpdateManager", "Not device-owner — silent install unavailable, skipping")
            if (!silent) onNotification(UpdateNotification.NotDeviceOwner)
            return false
        }
        if (!isNetworkAvailable()) {
            Log.d("UpdateManager", "Preflight: no network")
            if (!silent) onNotification(UpdateNotification.NoNetwork)
            return false
        }
        val battery = batteryPct()
        if (battery < 30) {
            Log.d("UpdateManager", "Preflight: battery too low ($battery%)")
            if (!silent) onNotification(UpdateNotification.BatteryTooLow)
            return false
        }
        return true
    }

    private fun isDeviceOwner(): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        return dpm.isDeviceOwnerApp(context.packageName)
    }

    private fun batteryPct(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            ?: return 100
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (pct < 0) 100 else pct
    }

    companion object {
        const val KEY_UPDATE_DETECTED_AT = "update_detected_at_ms"
        const val KEY_UPDATE_DETECTED_TAG = "update_detected_tag"
        private const val KEY_PREVIEW_PIN = "update_preview_pin"
    }
}
