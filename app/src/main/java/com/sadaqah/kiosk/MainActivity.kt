package com.sadaqah.kiosk

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.Manifest
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import android.util.Log
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager.Authenticators.*
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.sadaqah.kiosk.model.migrateScreensaverIdle
import com.sadaqah.kiosk.model.shouldRunScreensaverMigration
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.model.SettingsBootstrap
import com.sadaqah.kiosk.model.SettingsImport
import com.sadaqah.kiosk.provisioning.ProvisioningLoader
import com.sadaqah.kiosk.provisioning.ProvisioningOutcome
import com.sadaqah.kiosk.provisioning.ProvisioningResult
import com.sadaqah.kiosk.ui.theme.SadaqahKioskTheme
import com.google.gson.Gson
import com.sadaqah.kiosk.donations.DonationHistory
import com.sadaqah.kiosk.recovery.*
import com.sadaqah.kiosk.screens.*
import com.sadaqah.kiosk.settingsio.ImportResult
import com.sadaqah.kiosk.settingsio.ReportingImport
import com.sadaqah.kiosk.settingsio.SettingsExportFile
import com.sadaqah.kiosk.telemetry.*
import com.sadaqah.kiosk.update.FirstFrameStartup
import com.sadaqah.kiosk.update.ReleaseInfo
import com.sadaqah.kiosk.update.SemVer
import com.sadaqah.kiosk.update.UpdateManager
import com.sadaqah.kiosk.update.UpdateState
import com.sadaqah.kiosk.update.UpdateWatchdogReceiver
import com.sadaqah.kiosk.update.updateConfirmValid
import java.time.Instant
import com.sumup.merchant.reader.api.SumUpAPI
import com.sumup.merchant.reader.api.SumUpLogin
import com.sumup.merchant.reader.api.SumUpPayment
import com.sumup.merchant.reader.models.SavedCardReaderDetailsResult
import com.sumup.merchant.reader.ReaderModuleCoreState
import com.sumup.reader.sdk.api.SumUpState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.math.BigDecimal
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.Executors

private const val INACTIVITY_BOUNCE_MS = 5L * 60 * 1000 // 5 min on settings / custom-amount → back to donation
/** How long the screen must be untouched before the app retries a login by itself. */
private const val LOGIN_RETRY_IDLE_MS = 60_000L
private const val SESSION_UNPROVEN_KEY = "sumup_session_unproven"
private const val LOGIN_FORM_FAILURES_KEY = "sumup_login_form_failures"
private const val LOGIN_NEEDED_AT_KEY = "sumup_login_needed_at"
/** Long enough for the donor to read that the payment failed. */
private const val SESSION_RESTART_DELAY_MS = 5_000L
/** When SumUp last logged in for real, to learn how long its token lives. */
private const val SUMUP_LOGIN_AT_KEY = "sumup_login_at"
/** Why the app last restarted itself for a fresh session, for the next start to read. */
private const val FRESH_SESSION_REASON_KEY = "sumup_fresh_session_reason"
/** A restart for a fresh SumUp session is still owed; see [SessionRefresh]. */
private const val SESSION_REFRESH_PENDING_KEY = "sumup_refresh_pending"
/** The currency of donations recorded before each one stored its own. */
private const val LEGACY_CURRENCY_KEY = "legacy_donation_currency"
private const val PENDING_CHECKOUT_KEY = "pending_checkout"
/** Hash of the destination the activation belongs to. */
private const val TELEMETRY_DESTINATION_KEY = "telemetry_destination"
private const val SCREENSAVER_IDLE_MIGRATED_KEY = "screensaver_idle_migrated_2_0_4"

/** How often a flush is retried while the screensaver stays up. The screensaver
 *  coming up already flushes once; this exists because that attempt can be
 *  refused by a per-table backoff of up to 60 minutes, and only the tables
 *  actually backed off would otherwise sit untried until 02:00 — a donation
 *  queued behind a refused diagnostics table is not waiting on that ceiling
 *  at all. */
private const val TELEMETRY_FLUSH_TICK_MS = 30L * 60 * 1000 // 30 min

/** Quiet time after the last settings save before the kiosk name is checked, so typing a name is one row. */
private const val KIOSK_NAME_SETTLE_MS = 3_000L

/** How long the Bluetooth radio may stay off before the watchdog switches it back on.
 *  The kiosk cannot take donations without it, so recovery is worth more than patience.
 *  Comfortably clear of the ~5 s deliberate cycle in [MainActivity.cycleBluetoothAdapter]. */
private const val BLUETOOTH_OFF_RECOVERY_MS = 60L * 1000

/** Key for the last provisioning run id this device has already started
 *  handling. Durable, unlike the triggering intent: a config-change
 *  recreation re-delivers the ORIGINAL launching intent from
 *  ActivityClientRecord, which `Activity.setIntent()` cannot touch, so gating
 *  re-entry on the intent lets a recreation restart an in-progress (or
 *  already-finished) run. This is the same run id the result file uses for
 *  correlation. */
private const val PROVISIONING_CONSUMED_RUN_ID_KEY = "provisioning_consumed_run_id"

/** Outlives any single Activity instance on purpose: a provisioning run must
 *  survive the config-change recreation that a locale or font-size change
 *  would otherwise trigger mid-import (the manifest only handles rotation,
 *  screen size and dark mode in place), which `lifecycleScope` — cancelled
 *  at `onDestroy` — cannot. Never explicitly cancelled: every path through
 *  `runProvisioning` ends in `Runtime.getRuntime().exit(0)`, so nothing
 *  outlives the one attempt it was created for. */
private val provisioningScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** True from the moment [MainActivity.runProvisioning] starts until the process
 *  exits.
 *
 *  File-scoped for the same reason [provisioningScope] is: a config change
 *  recreates the Activity, and the guard has to outlive the instance that set
 *  it. The durable run-id record stops a recreation from *re-entering*
 *  provisioning, but that is the whole of what it does — once the id is
 *  consumed, `isProvisioningRequested` returns false and the recreated instance
 *  would fall through to the ordinary boot path and run it CONCURRENTLY with the
 *  still-running provisioning coroutine. Both write `app_prefs`, and the device
 *  can end up holding an installId that the result file does not name, which is
 *  the split identity this whole feature exists to prevent.
 *
 *  Never cleared: `runProvisioning` always ends in `Runtime.getRuntime().exit(0)`,
 *  so the flag dies with the process it describes. */
@Volatile
private var provisioningInFlight = false

/** Set by the first [MainActivity.onCreate] of this process, so a recreation can be told
 *  from a restart. */
private var processStarted = false

/** The two reads [AnalyticsPresenter.view] needs beyond `settings`, cached
 *  together so they land in Activity state as one atomic assignment rather
 *  than two (which would let composition observe one refreshed and one
 *  stale). Deliberately not a data class: [TelemetryConfig]'s own `toString`
 *  redacts the key, and a generated holder `toString`/`equals` would print or
 *  compare the config directly, defeating that. */
private class AnalyticsSnapshot(val config: TelemetryConfig?, val status: TelemetryStatus)

class MainActivity : FragmentActivity() {
    private lateinit var prefs: SharedPreferences

    private var biometricPrompt: BiometricPrompt? = null
    private var authTimeoutJob: Job? = null
    private var connectivityManager: ConnectivityManager? = null
    private var autoPinJob: Job? = null
    private var pairingUnpinJob: Job? = null
    /** Reads Android's lock state back after a pin attempt; see [startAppPinning]. */
    private var pinVerifyJob: Job? = null
    /** Staff unpinned by hand in settings. Ends after 5 min without a touch, and
     *  when the screensaver or the nightly run starts. */
    private var manualUnpinHold = false
    /** Open from the moment SumUp's checkout launches until its result arrives. */
    private val openCheckout = OpenCheckout(SystemClock::elapsedRealtime, ::onCheckoutResultLost)
    private val checkoutOpen: Boolean get() = openCheckout.isOpen
    /** elapsedRealtime before which the card reader counts as settling; see [PaymentGate]. */
    private var paymentReadyAtMs = 0L
    /** The tapped amount waiting for the reader to settle; the UI ignores taps while set. */
    private var pendingPaymentAmount by mutableStateOf<String?>(null)
    private var pendingPaymentJob: Job? = null
    /** A checkout lost the SumUp session and neither a payment nor a real login has succeeded
     *  since; see [SessionRecovery]. On disk, because the repair is a process restart. */
    private var sessionUnproven: Boolean
        get() = sessionUnprovenState
        set(value) {
            sessionUnprovenState = value
            prefs.edit { putBoolean(SESSION_UNPROVEN_KEY, value) }
        }
    private var sessionRefreshPending: Boolean
        get() = sessionRefreshPendingState
        set(value) {
            sessionRefreshPendingState = value
            prefs.edit { putBoolean(SESSION_REFRESH_PENDING_KEY, value) }
        }
    // Compose state so the screen follows the two flags; loaded in onCreate.
    private var sessionUnprovenState by mutableStateOf(false)
    private var sessionRefreshPendingState by mutableStateOf(false)
    private val sessionBlocked: Boolean
        get() = SessionRefresh.blocks(sessionUnproven, sessionRefreshPending, settings.testMode)
    /** True while nightly maintenance runs; taps are refused so none can start in the middle of it. */
    private var maintenanceHold = false
    /** Completed by the login result while a silent login is waited for; see [silentLoginAttempt]. */
    private var silentLoginResult: CompletableDeferred<LoginOutcome>? = null
    /** Closes an interactive SumUp login screen left open; see [authenticate]. */
    private var interactiveLoginTimeoutJob: Job? = null
    private var wifiReconnectJob: Job? = null
    private var bluetoothReceiver: BroadcastReceiver? = null
    private var networkDismissJob: Job? = null
    private var restartCountResetJob: Job? = null
    private var silentLoginWatchdogJob: Job? = null
    private var loginRetryJob: Job? = null
    private var loginInFlight = false
    private val loginBackoff = LoginBackoff()
    private val expiryBreaker = ExpiryBreaker()
    /** Held by whoever is logging in again behind the maintenance screen, so two such paths
     *  can't end each other's screen or login. */
    private val reinitMutex = Mutex()
    private var firstFrameDone = false
    private var loginClosedForOutage = false
    /** The nightly maintenance loop (02:00-02:30). Held so there is exactly one of it
     *  (see [scheduleDailyLoginReset]) and so [onDestroy] can stop it. */
    private var dailyMaintenanceJob: Job? = null
    private var connectivityPollJob: Job? = null
    private var wifiCycleJob: Job? = null
    private var bluetoothCycleJob: Job? = null
    private var radioGraceJob: Job? = null
    private var savedNetworkFallbackJob: Job? = null
    private var cardReaderPageTimeoutJob: Job? = null
    private var bluetoothWatchdogJob: Job? = null

    /** Labels for a finishActivity() the app issues itself, so the result can be
     *  told from one the operator caused. One slot per request code: a reinit can
     *  have a login and a reader close in flight at once, and a single slot would
     *  let the later arm evict the earlier and then be discarded as a mismatch.
     *
     *  Armed ONLY when that activity is actually outstanding. finishActivity is a
     *  no-op otherwise, and an arm with no callback coming would survive to
     *  mislabel the next genuine failure — which is exactly what resetScreensaver
     *  would do on every screensaver dismissal. The login slot is additionally
     *  cleared immediately before each openLoginActivity launch (see authenticate()),
     *  closing that window for request code 1; the reader slot has no such clear
     *  and relies on isConnectingCardReader instead. */
    private var syntheticCloseReader: String? = null   // request code 2
    private var syntheticCloseLogin: String? = null    // request code 1

    private val bluetoothRecoveryManager = BluetoothRecoveryManager(BLUETOOTH_OFF_RECOVERY_MS)

    /** The checkout out with SumUp, on disk so a recreated activity can still record it. */
    private val pendingCheckouts = PendingCheckoutStore(
        read = { prefs.getString(PENDING_CHECKOUT_KEY, null) },
        // commit: the record must be on disk before SumUp takes the screen.
        write = { json -> prefs.edit(commit = true) { putString(PENDING_CHECKOUT_KEY, json) } }
    )
    lateinit var donationHistory: DonationHistory
        private set
    private lateinit var restartManager: RestartManager
    private lateinit var networkRecoveryManager: NetworkRecoveryManager

    // Telemetry (phase 2c wiring — see TelemetryManager for the send sequence).
    // Constructed lazily, off the same filesDir/{context} mechanisms the rest of
    // the app already uses: a subdirectory beside DonationHistory's, the Keystore
    // for credentials, plain prefs for status.
    private val telemetryOutbox: TelemetryOutbox by lazy {
        TelemetryOutbox(
            File(File(filesDir, "telemetry").apply { mkdirs() }, "outbox.jsonl"),
            protectedTables = setOf(TelemetryTables.DONATIONS),
            onDropped = ::onOutboxDropped
        )
    }
    // Backs both the crash handler and the diagnostic helper below. A field
    // assigned in onCreate, not a property initializer: filesDir is unusable
    // before attachBaseContext runs, which is before field initializers do.
    // Shares onOutboxDropped with telemetryOutbox above: 3c-i turned this
    // instance from a dying-thread-only crash sink into a routine append path
    // for every recovery diagnostic, so a compaction it triggers can now shed
    // donation rows exactly as easily as the other instance can, and
    // droppedCount is the operator's only visibility into that loss.
    private lateinit var crashOutbox: TelemetryOutbox

    /** Can fire from a background thread and from inside the outbox's own
     *  lock, so this stays a small, non-blocking update on the status store
     *  and never calls back into the outbox. Going through update() rather
     *  than a hand-written read-then-write also closes the race between two
     *  of these landing concurrently (Ruling BA) and the larger one against an
     *  in-flight flush (TelemetryManager.flush reads its own snapshot before a
     *  network call that can run for minutes) — both are now the same
     *  "someone else wrote first" case update() exists to handle. */
    private fun onOutboxDropped(count: Int) {
        telemetryStatusStore.update { it.copy(droppedCount = it.droppedCount + count) }
    }

    private val telemetryCredentials: TelemetryCredentials by lazy {
        TelemetryCredentials(KeystoreSecretStore(this))
    }
    private val telemetryStatusStore: TelemetryStatusStore by lazy { PrefsStatusStore(this) }
    private val destinationBinding: DestinationBinding by lazy {
        DestinationBinding(
            telemetryCredentials, telemetryOutbox, telemetryStatusStore,
            readBound = { prefs.getString(TELEMETRY_DESTINATION_KEY, null) },
            writeBound = { prefs.edit { putString(TELEMETRY_DESTINATION_KEY, it) } },
            clearActivation = {
                if (settings.analyticsActivatedAtMs != 0L) {
                    settings = settings.copy(analyticsActivatedAtMs = 0L)
                    saveSettings(settings)
                }
            }
        )
    }
    private val telemetryManager: TelemetryManager by lazy {
        TelemetryManager(
            outbox = telemetryOutbox,
            credentials = telemetryCredentials,
            statusStore = telemetryStatusStore,
            posterFor = { UrlConnectionPoster() },
            runtime = {
                destinationBinding.adopt()
                TelemetryRuntime(
                    enabled = settings.analyticsEnabled,
                    activated = settings.analyticsActivatedAtMs != 0L,
                    identity = EventIdentity.from(settings, BuildConfig.VERSION_NAME),
                    privacyPolicyUrl = settings.analyticsPrivacyPolicyUrl,
                    termsUrl = settings.analyticsTermsUrl,
                    boundDestination = prefs.getString(TELEMETRY_DESTINATION_KEY, null)
                )
            },
            networkAvailable = { isOnlineNow() },
            onActivated = { destinationBinding.confirm(it) }
        )
    }

    /**
     * Serialises every flush against every other flush and against `activate()`.
     *
     * [TelemetryManager] documents itself as unsafe for concurrent callers: it
     * keeps its last upload outcome and last attempted ids in plain fields, and
     * `activate()` reads them to tell a row it never sent apart from one it sent
     * and could not confirm. Before this phase only the Test button called into
     * it; now a timer does too, and two callers on `Dispatchers.IO` could
     * interleave and let one read the other's outcome. One thread makes that
     * impossible by construction rather than by a lock no test can reach.
     *
     * Held through a `lazy` rather than `by lazy` so [onDestroy] can close it
     * only if something actually used it — a kiosk that never configures
     * analytics never spawns the thread.
     */
    private val telemetryFlushDispatcherLazy = lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "telemetry-flush") }
            .asCoroutineDispatcher()
    }
    private val telemetryFlushDispatcher get() = telemetryFlushDispatcherLazy.value
    private var telemetryFlushTickerJob: Job? = null
    private val kioskNameDebouncer = Debouncer(lifecycleScope, KIOSK_NAME_SETTLE_MS) { reportKioskName(force = false) }

    var settings: Settings by mutableStateOf(Settings())
    var isLoggedIn by mutableStateOf(false)
    /** True only while the automatic start-up login waits for SumUp's answer; swaps the
     *  login screen for the plain start-up screen. Cleared by every path that ends the attempt. */
    var startupLoginWaiting by mutableStateOf(false)
    var affiliateKey by mutableStateOf("")
    /** The key stored in prefs ("affiliate_key"), not the text being typed; drives AffiliateKeyRules. */
    var savedAffiliateKey by mutableStateOf("")
    var isEditingSettings by mutableStateOf(false)
    var isPickingColor by mutableStateOf(false)
    var colorLabel by mutableStateOf("")
    var resetState by mutableStateOf(false)
    var mustRefresh by mutableStateOf(false)
    var showThankYou by mutableStateOf(false)
    private var maintenanceState by mutableStateOf<MaintenanceReason?>(null)
    var maintenanceReason: MaintenanceReason?
        get() = maintenanceState
        set(value) {
            if (value != null) dropPendingPayment() else if (maintenanceState != null) holdPayments()
            maintenanceState = value
        }
    var showCustomAmountScreen by mutableStateOf(false)
    var customAmountInput by mutableStateOf("")
    private var screensaverState by mutableStateOf(false)
    var isScreensaverActive: Boolean
        get() = screensaverState
        set(value) {
            if (screensaverState && !value) screensaverEndedAt = SystemClock.elapsedRealtime()
            screensaverState = value
        }

    // For SumUp diagnostics, all elapsedRealtime; 0 = not in this process.
    private var screensaverEndedAt = 0L
    private var readerPreparedAt = 0L
    private var bluetoothCycledAt = 0L
    /** The login now out with SumUp, for its `sumup_login` row. */
    private var loginTrigger = LoginTrigger.MANUAL
    private var loginSilent = false
    private var loginStartedAt = 0L
    /** False once the network drops while that login is out. */
    private var loginNetworkHeld = true
    private val loginReportLimiter = LoginReportLimiter()
    private val checkoutReportLimiter = CheckoutReportLimiter()
    private val sessionExpiredReportLimiter = SessionExpiredReportLimiter()
    var lastInteractionTime by mutableLongStateOf(System.currentTimeMillis())
    var isNetworkAvailable by mutableStateOf(true)
    var firstLogIn by mutableStateOf(true)
    private var autoLoginPending = false
    var isPinned by mutableStateOf(false)
    var isBluetoothEnabled by mutableStateOf(false)
    var isCardReaderConnected by mutableStateOf(false)
    var isReconnectingWifi by mutableStateOf(false)
    var isConnectingCardReader by mutableStateOf(false)
    var showSetupStatus by mutableStateOf(false)
    var showDonationHistory by mutableStateOf(false)
    var showAffiliateKeySettings by mutableStateOf(false)
    var showAnalyticsSettings by mutableStateOf(false)
    // Null means "no disclosure to show" — set only from onShowAnalyticsSettings's
    // exit branch (consuming disclosurePendingUrl) or from the explicit reopen row,
    // never restored across process death: the trigger is a save, not a visit.
    // Cleared wherever the settings stack is torn down out from under the
    // operator (inactivity bounce, screensaver) so a stale disclosure never
    // opens on a later, unrelated visit.
    var disclosureView by mutableStateOf<DisclosureView?>(null)
    // Armed by a successful destination save, carrying the exact URL the save
    // just verified — not a boolean re-deriving it later from analyticsSnapshot,
    // which is only refreshed asynchronously (Keystore decrypt + outbox parse)
    // and can still hold the *previous* destination, or none yet, at the moment
    // this is consumed. Consumed (and cleared) the moment the operator
    // deliberately leaves the analytics screen, not on every keystroke that
    // follows in the policy-URL fields.
    var disclosurePendingUrl by mutableStateOf<String?>(null)
    // The two expensive reads behind the analytics screen (Keystore decrypt,
    // full outbox parse) cached in Activity state so composition only ever
    // does the pure AnalyticsPresenter.view call. Null means "not loaded" —
    // either the screen has never been opened, or closeAnalyticsSettings()
    // just cleared it so the decrypted key isn't held for the process's life.
    // Refreshed by refreshAnalyticsSnapshot(); never read from a Keystore or
    // the outbox directly inside setContent.
    private var analyticsSnapshot by mutableStateOf<AnalyticsSnapshot?>(null)
    // "Now" as the presenter sees it — stamped alongside analyticsSnapshot, and
    // ticked once a second by the backoff ticker (see startAnalyticsBackoffTicker)
    // instead of being read fresh from System.currentTimeMillis() in composition.
    private var analyticsNowMs by mutableLongStateOf(System.currentTimeMillis())
    private var analyticsBackoffTickerJob: Job? = null
    var analyticsTestState by mutableStateOf<TestConnectionState>(TestConnectionState.Idle)
    var setupStatusFromOffline by mutableStateOf(false)
    /** Release the operator opened the update confirmation for; null when it is closed. */
    var updateConfirmTag by mutableStateOf<String?>(null)
    var showUpdatingOverlay by mutableStateOf(false)
    lateinit var updateManager: UpdateManager
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        ColorHistory.init(prefs)
        sessionUnprovenState = prefs.getBoolean(SESSION_UNPROVEN_KEY, false)
        sessionRefreshPendingState = prefs.getBoolean(SESSION_REFRESH_PENDING_KEY, false)
        // A fresh process logs in to SumUp afresh, which is all an owed restart was for.
        if (!processStarted) {
            processStarted = true
            sessionRefreshPending = false
        }
        // Stamped on the first start that finds saved settings, before provisioning or an
        // import can change the currency.
        if (!prefs.contains(LEGACY_CURRENCY_KEY)) {
            prefs.getString("settings", null)?.let {
                val currency = parseStoredSettings(it).currency
                prefs.edit { putString(LEGACY_CURRENCY_KEY, currency) }
            }
        }
        // Recreated while SumUp is in front: its result is still coming.
        val restoredAtMs = System.currentTimeMillis()
        pendingCheckouts.peek()
            ?.takeIf { it.stillOpen(recreated = savedInstanceState != null, nowMs = restoredAtMs) }
            ?.let { openCheckout.opened(ageMs = (restoredAtMs - it.startedAtMs).coerceAtLeast(0L)) }

        // Provision, then restart. Deliberately not applied into this onCreate:
        // SecretsCrypto runs 600_000 PBKDF2 iterations, which is seconds on kiosk
        // hardware and a guaranteed ANR on the main thread — and onCreate reads
        // `settings` into seven consumers with contradictory ordering needs
        // (SettingsBootstrap must follow provisioning, LogoColorExtractor
        // must precede it, and RestartManager /
        // NetworkRecoveryManager / UpdateManager each snapshot settings by value
        // at construction). There is no slot that satisfies all of them.
        //
        // Restarting dissolves that instead of solving it: boot 2 is an ordinary
        // startup reading provisioned settings from disk in the normal order. It
        // also fixes the migration blocks below, which string-match the STORED
        // json — after a restart that json already holds the provisioned values,
        // so they no longer overwrite what provisioning just applied.
        // Checked BEFORE isProvisioningRequested, which is what makes it cover
        // two different races rather than one. A recreation re-delivers the same
        // intent, whose run id is already consumed, so it would fall through to
        // the normal boot path and run it alongside the provisioning coroutine.
        // A second trigger carrying a DIFFERENT run id — an impatient operator
        // re-running the script — would instead pass isProvisioningRequested and
        // start a second concurrent runProvisioning. Both end with two writers on
        // app_prefs. Ordering this first refuses both: while a run is in flight
        // this Activity does nothing but hold the screen, and the coroutine that
        // owns the outcome ends the process either way.
        if (provisioningInFlight) {
            showProvisioningScreen()
            return
        }

        if (isProvisioningRequested(intent)) {
            runProvisioning(intent)
            return
        }

        // Whitelist this app for silent lock task mode (no blue notification)
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(this, KioskDeviceAdminReceiver::class.java)
        if (dpm.isDeviceOwnerApp(packageName)) {
            // Whitelist SumUp so its login / card-reader activities can launch under
            // lock task without us first having to drop pinning.
            dpm.setLockTaskPackages(admin, arrayOf(packageName, "com.sumup.merchant.reader"))

            // Silently grant the wifi-scan permissions so the saved-network fallback
            // can call WifiManager.startScan() / scanResults without a runtime prompt.
            val grantList = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                grantList += Manifest.permission.NEARBY_WIFI_DEVICES
            }
            for (perm in grantList) {
                try {
                    dpm.setPermissionGrantState(admin, packageName, perm,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
                } catch (e: Exception) {
                    Log.w("DeviceOwner", "Could not auto-grant $perm: ${e.message}")
                }
            }
        }

        // Initialise connectivity manager up-front so the network gate inside
        // authenticate() and other SumUp calls reflects reality at startup.
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        isNetworkAvailable = isOnlineNow()

        val json = prefs.getString("settings", null)
        settings = parseStoredSettings(json)

        if (json.isNullOrEmpty()) {
            // First startup: auto-detect from device locale, default to English if no match
            val deviceLocale = java.util.Locale.getDefault().language
            val detectedLanguage = TranslationManager.fromCode(deviceLocale)
            TranslationManager.setLanguage(detectedLanguage)
            settings = settings.copy(language = detectedLanguage.code)
            saveSettings(settings)
        } else {
            TranslationManager.setLanguage(TranslationManager.fromCode(settings.language))
        }

        // Deliberately below the settings load above, not beside the
        // connectivity setup where it used to sit. `settings` is a field with a
        // default initialiser, so reading settings.testMode before the stored
        // JSON is parsed always saw `false`: the bypass never fired on a cold
        // start, the else branch always ran, and authenticate() went out to
        // SumUp for real — opening the SDK's own login activity on top of a
        // kiosk that was supposed to be in test mode.
        //
        // authenticate() carries the same guard internally and was reading the
        // same unloaded value, so neither layer caught it.
        var loginAfterFirstFrame = false
        // Read once: only the start that follows the restart is that restart's.
        val startupTrigger = when (prefs.getString(FRESH_SESSION_REASON_KEY, null)) {
            null -> LoginTrigger.STARTUP
            "session_lost" -> LoginTrigger.RECOVERY
            else -> LoginTrigger.NIGHTLY_RESTART
        }
        prefs.edit { remove(FRESH_SESSION_REASON_KEY) }
        savedAffiliateKey = prefs.getString("affiliate_key", null).orEmpty()
        // Loaded in test mode too: switching test mode off later lands on a login
        // screen that hides the field, so the key must already be in place.
        if (savedAffiliateKey.isNotEmpty()) {
            affiliateKey = savedAffiliateKey
            CrashContext.affiliateKey = affiliateKey
        }
        if (settings.testMode) {
            isLoggedIn = true
            isCardReaderConnected = true
        } else {
            val storedKey = prefs.getString("affiliate_key", null)
            if (!storedKey.isNullOrEmpty()) {
                affiliateKey = storedKey
                CrashContext.affiliateKey = affiliateKey
                loginAfterFirstFrame = true
                autoLoginPending = true
            }
        }

        // Armed here, not only from authenticate(), because authenticate returns
        // early both in test mode and when there is no network -- so a kiosk that
        // restarted during an outage would come back with nothing scheduled and
        // stay that way until an operator logged in by hand. That is the same
        // silent death this loop exists to prevent, reached from a different
        // door. Safe to call unconditionally: arming is idempotent, so the
        // startup login's own call after the first frame changes nothing.
        scheduleDailyLoginReset(affiliateKey)

        // Kick off logo colour extraction so the picker has swatches ready
        // by the time the operator opens it. Idempotent — repeat calls on
        // the same URI are no-ops.
        LogoColorExtractor.refresh(this, settings.logoUri)

        donationHistory = DonationHistory(this) { prefs.getString(LEGACY_CURRENCY_KEY, null) }
        // Bootstrap this device's own installId and donation-stats anchor. Runs
        // unconditionally — not gated on "did we have stored settings?" — so a
        // genuinely fresh install gets both on its first boot, not its second.
        // Reset Averages will re-set the anchor later.
        val bootstrap = SettingsBootstrap.apply(settings, System.currentTimeMillis()) {
            java.util.UUID.randomUUID().toString()
        }
        if (bootstrap.changed) {
            settings = bootstrap.settings
            saveSettings(settings)
        }

        // The crash handler is process-global and outlives this Activity, which
        // is recreated on any configuration change. It reads this holder rather
        // than the Activity so it can never report against a dead instance.
        // Kept as an explicit seed rather than relying on saveSettings alone: on
        // a plain restart with no migration due, settings is loaded but never
        // saved this onCreate, and the handler installed below must still have
        // a holder to read.
        CrashContext.settings = settings

        // Install once: onCreate runs again on every Activity recreation, and a
        // handler whose `previous` is the last one would build a chain that
        // grows with each. Freshness comes from CrashContext, refreshed above.
        // Assigned unconditionally, ahead of the handler-install check below:
        // this Activity instance is recreated on every configuration change,
        // and a diagnostic reported from the new instance needs an outbox even
        // on a recreation that finds a handler already installed and skips
        // that block.
        // Its own instance, constructed eagerly: sharing the lazy telemetryOutbox
        // would let a crash — or a diagnostic — be what triggers its
        // initialisation, and lazy's SYNCHRONIZED mode can block if another
        // thread is mid-init. The outbox's lock is keyed on the file, so two
        // instances over one path are safe.
        //
        // The onDropped lambda below reads only CrashContext, making it
        // non-capturing. But the slot assigned here holds a bound reference to
        // this Activity's method, retaining one instance by design. Repointing
        // on every recreation prevents the reference from going stale across
        // configuration changes — a problem CrashContext.kt documents in detail.
        // The touch this closure makes when it fires — telemetryStatusStore's
        // `by lazy` and a possible first-load getSharedPreferences — runs from
        // inside the outbox's own monitor, on whatever thread dropped the
        // event, including a dying one. It can fire from any compaction now —
        // an interval sweep or a peek, not only an append that crossed
        // compactSlack — but it is still bounded by KioskCrashHandler's own
        // catch(Throwable), so it can delay the chain but never break it.
        CrashContext.onOutboxDropped = ::onOutboxDropped
        crashOutbox = TelemetryOutbox(
            File(File(filesDir, "telemetry").apply { mkdirs() }, "outbox.jsonl"),
            protectedTables = setOf(TelemetryTables.DONATIONS),
            onDropped = { CrashContext.onOutboxDropped?.invoke(it) }
        )

        val existingHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (existingHandler !is KioskCrashHandler) {
            Thread.setDefaultUncaughtExceptionHandler(
                KioskCrashHandler(
                    previous = existingHandler,
                    outbox = crashOutbox,
                    settings = { CrashContext.settings },
                    affiliateKey = { CrashContext.affiliateKey },
                    appVersion = BuildConfig.VERSION_NAME
                )
            )
        }

        // Migration: GSON ignores Kotlin data-class defaults when deserialising, so
        // an install predating this field has 0 for it. Fill that in.
        //
        // Gated on ABSENCE, not on the value being below 300, and the difference
        // matters. A value test never stops being true, so it is not a migration
        // at all — it is a floor re-imposed on every boot, and it silently
        // overwrites any shorter threshold a provisioning payload or an imported
        // settings file deliberately set. Provisioning restarts into an ordinary
        // boot by design, so a provisioned kiosk passes through here on boot 2
        // and loses the value while its result file still reports APPLIED. The
        // device-check harness documents this as the reason its round-trip check
        // demands a clean device; that is the harness working around this line.
        //
        // The historical 120s installs this originally also caught are already
        // migrated: the old test rewrote them to 300 on first boot under any
        // build carrying it, and 300 is not below 300.
        if (json != null && !json.contains("\"longDowntimeThresholdSec\"")) {
            settings = settings.copy(longDowntimeThresholdSec = 300)
            saveSettings(settings)
        }

        // Migration: existing v1.3.0 installs saved settings JSON without the
        // auto-update fields. GSON returns Boolean=false / String="" for those.
        // Restore intended defaults if the saved JSON doesn't mention them.
        var migrated = settings
        var dirty = false
        if (json != null) {
            if (!json.contains("\"autoUpdateEnabled\"")) {
                migrated = migrated.copy(autoUpdateEnabled = true); dirty = true
            }
            if (!json.contains("\"autoUpdateTargetVersion\"") || migrated.autoUpdateTargetVersion.isBlank()) {
                migrated = migrated.copy(autoUpdateTargetVersion = "latest"); dirty = true
            }
            // Absence only. `<= 0` made this a floor rather than a migration,
            // and 0 is a value the settings screen explicitly accepts and
            // persists (it validates `parsed in 0..90`). An operator who set the
            // grace period to 0 had it rewritten to 14 on the next restart, with
            // the input field re-seeded from settings so nothing on screen said
            // it had happened — on a kiosk that restarts nightly, after failures,
            // and after every update.
            if (!json.contains("\"autoUpdateGraceDays\"")) {
                migrated = migrated.copy(autoUpdateGraceDays = 14); dirty = true
            }
            if (!json.contains("\"updateRepoUrl\"") || migrated.updateRepoUrl.isBlank()) {
                // Reconstruct from older split fields if they exist; otherwise default.
                val ownerMatch = Regex("\"updateRepoOwner\"\\s*:\\s*\"([^\"]+)\"").find(json)
                val nameMatch = Regex("\"updateRepoName\"\\s*:\\s*\"([^\"]+)\"").find(json)
                val url = if (ownerMatch != null && nameMatch != null) {
                    "https://github.com/${ownerMatch.groupValues[1]}/${nameMatch.groupValues[1]}"
                } else {
                    "https://github.com/HiIAmMoot/SadaqahKiosk"
                }
                migrated = migrated.copy(updateRepoUrl = url); dirty = true
            }
            if (!json.contains("\"analyticsEnabled\"")) {
                migrated = migrated.copy(analyticsEnabled = false); dirty = true
            }
        }
        if (dirty) {
            settings = migrated
            saveSettings(settings)
        }

        // Migration: the screensaver default moved from 10 minutes to an hour.
        // Runs once, on the first start with saved settings, so 600 chosen by
        // hand or imported after that is left alone.
        if (shouldRunScreensaverMigration(
                hasSavedJson = json != null,
                alreadyMigrated = prefs.getBoolean(SCREENSAVER_IDLE_MIGRATED_KEY, false),
            )
        ) {
            val saved = settings.screensaverIdleTimeoutSec
                .takeIf { json?.contains("\"screensaverIdleTimeoutSec\"") == true }
            val idleSec = migrateScreensaverIdle(saved)
            if (idleSec != settings.screensaverIdleTimeoutSec) {
                settings = settings.copy(screensaverIdleTimeoutSec = idleSec)
                saveSettings(settings)
            }
            prefs.edit { putBoolean(SCREENSAVER_IDLE_MIGRATED_KEY, true) }
        }

        val store = SharedPreferencesStore(prefs)
        restartManager = RestartManager(store, settings)
        networkRecoveryManager = NetworkRecoveryManager(settings)

        drainUpdateDiagnostics()
        reportKioskName(force = false)
        // A checkout cut off by a crash, restart or power loss may still have been charged.
        pendingCheckouts.takeLeftover(recreated = savedInstanceState != null)
            ?.let { reportCheckout(DiagnosticKind.CHECKOUT_INTERRUPTED, it) }

        updateManager = UpdateManager(
            context = this,
            initialSettings = settings,
            isNetworkAvailable = { isNetworkAvailable },
            onStartInstall = { showUpdatingOverlay = true },
            onFinishInstall = { restoreAfterFailedUpdate() },
            // Applied against the LIVE `settings`, not against the snapshot
            // UpdateManager was holding when it decided to write. See
            // persistSettings' KDoc there.
            //
            // Applied synchronously on the caller's thread rather than posted
            // to the main looper, which would be the tidier answer for the
            // Compose write but would break a guarantee that matters more:
            // consumeSkipSignatureCheckOnce is called immediately before
            // installer.install(), and posting would let the install proceed
            // while the clear was still queued. Compose's snapshot state
            // tolerates a write from another thread; a lost signature-bypass
            // clear does not.
            persistSettings = { mutate ->
                onSettingsChange(mutate(settings))
                // Drained, not merely issued early. saveSettings uses apply(), and
                // one of this lambda's two callers clears the APK signature-check
                // bypass immediately before installer.install() replaces the
                // process — which does not drain QueuedWork. Placing that call
                // early buys time for the async write, but time is a hope, not a
                // guarantee, and a lost clear leaves the bypass armed for the next
                // unattended 02:00 install. Both callers are rare and already off
                // the main thread, so a synchronous drain costs nothing that
                // matters.
                prefs.edit(commit = true) {}
            },
            onNotification = { n -> showUpdateNotification(n) },
            prepareForInstall = { prepareForSelfUpdate() },
            coverForHold = { hideSystemBars() },
            paymentBusy = { paymentBusy() }
        )

        // Fire an initial check 30s after startup so we don't slow boot or step
        // on the rest of the startup work.
        lifecycleScope.launch {
            delay(30_000L)
            updateManager.checkForUpdate()
        }

        enableEdgeToEdge()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        startConnectivityPolling()
        startTelemetryFlushTicker()
        if (!isNetworkAvailable) {
            handleNetworkLost()
            startWifiCyclingWhileOffline()
            startSavedNetworkFallback()
        }

        isBluetoothEnabled = bluetoothAdapter()?.isEnabled == true
        // Seed the watchdog so a device that boots with the radio already off
        // still recovers, rather than waiting for a STATE_OFF that never comes.
        if (!isBluetoothEnabled) bluetoothRecoveryManager.onBluetoothOff()

        bluetoothReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                isBluetoothEnabled = state == BluetoothAdapter.STATE_ON
                radioGraceJob?.cancel()
                if (!isBluetoothEnabled) {
                    // No autoPinJob cancel: Bluetooth off no longer blocks pinning.
                    bluetoothRecoveryManager.onBluetoothOff()
                } else {
                    // The radio came back outside a deliberate cycle, which wakes the
                    // reader itself.
                    if (!isBluetoothCycling()) {
                        // Held from now, so no tap starts a checkout during the grace.
                        holdPayments()
                        radioGraceJob = lifecycleScope.launch {
                            delay(PaymentGate.RADIO_GRACE_MS)
                            prepareCardReader()
                            holdPayments()
                        }
                    }
                    bluetoothRecoveryManager.onBluetoothOn()
                    scheduleAutoPinIfReady()
                }
            }
        }
        registerReceiver(bluetoothReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        startBluetoothWatchdog()

        scheduleAutoPinIfReady()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN), 100)
        }

        setContent {
            SadaqahKioskTheme {
                LaunchedEffect(Unit) {
                    var prepareCounter = 0
                    // lastInteractionTime of the quiet stretch already re-pinned for.
                    var idleRepinTried = 0L
                    while (true) {
                        delay(10000L) // Check every 10 seconds
                        val idleTime = System.currentTimeMillis() - lastInteractionTime
                        val screensaverDelay = settings.screensaverIdleTimeoutSec * 1000L

                        var screensaverJustRan = false
                        // Not during a checkout: its touches never reach us, and the
                        // screensaver takes the reader away.
                        if (idleTime > screensaverDelay && !isScreensaverActive && isLoggedIn && !isEditingSettings && !showThankYou && maintenanceReason == null && !checkoutOpen) {
                            isScreensaverActive = true
                            updateConfirmTag = null
                            discardCustomAmount()
                            Log.d("Screensaver", "Activated after idle")
                            dropPendingPayment()
                            disconnectCardReader()
                            // The app's own definition of "nobody is using this",
                            // and it has already released the card reader on the
                            // line above — so a flush here cannot contend for the
                            // network with a live transaction.
                            flushTelemetry("screensaver")
                            // Same as activateScreensaver(): ends a manual unpin
                            // and catches a pin Android dropped.
                            manualUnpinHold = false
                            ensurePinned("screensaver")
                            screensaverJustRan = true
                        }

                        // A deliberate unpin doesn't stay open forever. The
                        // idle re-pin below then pins.
                        if (PinPolicy.manualHoldExpired(manualUnpinHold, idleTime)) {
                            manualUnpinHold = false
                            Log.d("ScreenPin", "Manual unpin ended after ${idleTime}ms idle")
                        }

                        // One try per quiet stretch; an ignored request has its
                        // own retry in startAppPinning.
                        val locked = isLockTaskActive()
                        if (locked) {
                            idleRepinTried = 0L
                        } else if (PinPolicy.idleRepinDue(
                                idleMs = idleTime,
                                lastInteractionTime = lastInteractionTime,
                                triedFor = idleRepinTried,
                                systemLocked = locked,
                                shouldBePinned = PinPolicy.shouldBePinned(pinInputs(locked)),
                                autoPinPending = autoPinJob?.isActive == true,
                                lockTaskPermitted = isLockTaskPermitted(),
                                screensaverJustRan = screensaverJustRan,
                            )
                        ) {
                            idleRepinTried = lastInteractionTime
                            ensurePinned("idle")
                        }

                        // Inactivity bounce: after 5 min of no interaction on either
                        // the settings stack or the custom-amount numpad, drop back
                        // to the donation grid so a forgotten/abandoned session
                        // doesn't hang the kiosk in those screens.
                        val onSettingsStack = isEditingSettings
                        val onCustomAmount = showCustomAmountScreen
                        // A newer release closes a confirmation given for the old one.
                        if (!updateConfirmValid(updateConfirmTag, updateManager.latestKnown?.tag)) {
                            updateConfirmTag = null
                        }
                        val onUpdateConfirm = updateConfirmTag != null
                        if (idleTime > INACTIVITY_BOUNCE_MS && (onSettingsStack || onCustomAmount || onUpdateConfirm)) {
                            Log.d("InactivityBounce", "Returning to donation grid after ${idleTime}ms idle")
                            showCustomAmountScreen = false
                            customAmountInput = ""
                            updateConfirmTag = null
                            isEditingSettings = false
                            if (onSettingsStack) holdPayments()
                            isPickingColor = false
                            showSetupStatus = false
                            setupStatusFromOffline = false
                            showDonationHistory = false
                            showAffiliateKeySettings = false
                            closeAnalyticsSettings()
                            // A stale disclosure or a stale arm-to-show-it must not
                            // survive this — the trigger is a save during a real
                            // visit, not whatever happened to be sitting in state
                            // when a forgotten session got bounced.
                            disclosureView = null
                            disclosurePendingUrl = null
                            // Reset so the screensaver doesn't immediately fire on top of the bounce.
                            lastInteractionTime = System.currentTimeMillis()
                        }

                        retryLoginWhenDue()
                        restartIfSessionRefreshDue()

                        val onDonationScreen = isLoggedIn && !isEditingSettings && !showThankYou && maintenanceReason == null
                        if (onDonationScreen || isScreensaverActive) {
                            prepareCounter++
                            if (prepareCounter >= 30) { // 30 × 10s = 5 minutes
                                prepareCounter = 0
                                if (!renewExpiredSession()) prepareCardReader()
                            }
                        } else {
                            prepareCounter = 0
                        }
                    }
                }

                AppUI(
                    isLoggedIn = isLoggedIn,
                    startupLoginWaiting = startupLoginWaiting,
                    isEditingSettings = isEditingSettings,
                    isPickingColor = isPickingColor,
                    onToggleSettings = { onToggleSettings() },
                    affiliateKey = affiliateKey,
                    onAffiliateKeyChange = { affiliateKey = it; CrashContext.affiliateKey = affiliateKey },
                    onLogin = { },
                    authenticate = {
                        affiliateKey = AffiliateKeyRules.loginKey(savedAffiliateKey, affiliateKey)
                        CrashContext.affiliateKey = affiliateKey
                        authenticate(affiliateKey)
                    },
                    connectCardReader = { connectCardReader() },
                    makePayment = { amount -> makePayment(amount) },
                    pendingPaymentAmount = pendingPaymentAmount,
                    settings = settings,
                    onSettingsChange = { onSettingsChange(it) },
                    openColorPicker = { label -> openColorPicker(label) },
                    onResetApp = { resetApp() },
                    getColorSetting = { label -> getColorSettingFromLabel(label) },
                    setColorSetting = { label, color -> setColorSettingFromLabel(label, color) },
                    colorLabel = colorLabel,
                    mustRefresh = mustRefresh,
                    onRefresh = { setRefresh() },
                    showThankYou = showThankYou,
                    authenticateWithBiometrics = ::authenticateWithBiometrics,
                    showCustomAmountScreen = showCustomAmountScreen,
                    customAmountInput = customAmountInput,
                    onCustomAmountChange = { customAmountInput = it },
                    onCustomAmountSubmit = { processCustomAmount(it) },
                    onShowCustomAmountScreen = { showCustomAmountScreen = it },
                    reinitSumUp = ::reinitSumUp,
                    maintenanceReason = maintenanceReason,
                    sessionBlocked = sessionBlocked,
                    onOfflineSettingsClick = ::onOfflineSettingsClick,
                    isScreensaverActive = isScreensaverActive,
                    onResetScreensaver = ::resetScreensaver,
                    onExportSettings = { include, password -> exportSettings(include, password) },
                    onImportSettings = { json, password -> importSettings(json, password) },
                    onImportSettingsOnly = { json -> importSettingsOnly(json) },
                    isNetworkAvailable = isNetworkAvailable,
                    isPinned = isPinned,
                    isBluetoothEnabled = isBluetoothEnabled,
                    isCardReaderConnected = isCardReaderConnected,
                    showSetupStatus = showSetupStatus,
                    onShowSetupStatus = { showSetupStatus = it },
                    showDonationHistory = showDonationHistory,
                    onShowDonationHistory = { showDonationHistory = it },
                    showAffiliateKeySettings = showAffiliateKeySettings,
                    onShowAffiliateKeySettings = { showAffiliateKeySettings = it },
                    savedAffiliateKey = savedAffiliateKey,
                    onSaveAffiliateKey = { saveAffiliateKey(it) },
                    donationHistory = donationHistory,
                    showAnalyticsSettings = showAnalyticsSettings,
                    onShowAnalyticsSettings = { opening ->
                        if (opening) {
                            openAnalyticsSettings()
                        } else {
                            // Consumed here, on the deliberate exit, not inside
                            // closeAnalyticsSettings() itself — that function is
                            // also called by the inactivity bounce and by the
                            // screensaver path, and firing the disclosure there
                            // would throw it up during a teardown to the
                            // donation grid rather than a real visit. Reads the
                            // URL the arming save already verified, not the
                            // async-refreshed snapshot — that can still hold
                            // nothing, or the previous destination, at this point.
                            disclosurePendingUrl?.let { url ->
                                disclosureView = DisclosurePresenter.view(settings, url)
                            }
                            disclosurePendingUrl = null
                            closeAnalyticsSettings()
                        }
                    },
                    // Pure and cheap: both expensive inputs are already sitting in
                    // analyticsSnapshot/analyticsNowMs, refreshed by the entry points
                    // above rather than read here. See AnalyticsSnapshot's KDoc.
                    analyticsView = AnalyticsPresenter.view(
                        settings,
                        analyticsSnapshot?.config,
                        analyticsSnapshot?.status ?: TelemetryStatus(),
                        analyticsNowMs,
                        ZoneId.systemDefault(),
                        Locale.getDefault()
                    ),
                    analyticsTestState = analyticsTestState,
                    onAnalyticsToggleEnabled = { enabled -> onSettingsChange(settings.copy(analyticsEnabled = enabled)) },
                    onAnalyticsSaveDestination = { url, key ->
                        val verdict = saveTelemetryDestination(url, key)
                        refreshAnalyticsSnapshot()
                        // Only a stored destination is worth disclosing: a save
                        // the credentials layer rejected configured nothing, so
                        // naming a destination that was never kept would be
                        // worse than showing nothing. Armed with the URL itself,
                        // not shown yet — see onShowAnalyticsSettings's exit
                        // branch, which is what actually computes and shows the
                        // view once the visit that made this save is really
                        // over. Carrying verdict.normalised here, rather than
                        // re-deriving it from analyticsSnapshot at exit, matters:
                        // that snapshot only refreshes asynchronously behind a
                        // Keystore decrypt and a full outbox parse, so at exit it
                        // can still be blank (first-ever configuration) or the
                        // previous destination (re-pointing an existing kiosk).
                        if (verdict is UrlVerdict.Valid) {
                            disclosurePendingUrl = verdict.normalised
                        }
                        verdict
                    },
                    onAnalyticsTestConnection = ::onAnalyticsTestConnection,
                    // Normalised on the way in, not just validated. KioskCode's
                    // advisory check trims before matching, so an untrimmed code
                    // "looks conventional", raises no warning, and then ships on
                    // every row that kiosk sends — splitting one kiosk into two
                    // groups for whoever queries the table, with nothing on
                    // screen saying so.
                    onAnalyticsKioskCodeChange = { code ->
                        onSettingsChange(
                            settings.copy(
                                kioskCode = KioskCode.normalize(code),
                                // Typing here is the operator claiming the code for
                                // this kiosk, which is exactly the condition the
                                // imported-code warning exists to flag. Clearing it
                                // on edit is what stops the warning outliving it.
                                kioskCodeFromImport = false
                            )
                        )
                    },
                    onAnalyticsPolicyUrlsChange = { privacy, terms ->
                        onSettingsChange(settings.copy(analyticsPrivacyPolicyUrl = privacy, analyticsTermsUrl = terms))
                    },
                    onShowDisclosure = {
                        disclosureView = DisclosurePresenter.view(settings, analyticsSnapshot?.config?.baseUrl.orEmpty())
                    },
                    onAnalyticsClearCredentials = ::onAnalyticsClearCredentials,
                    disclosureView = disclosureView,
                    onDismissDisclosure = { disclosureView = null },
                    setupStatusFromOffline = setupStatusFromOffline,
                    onExitSetupStatus = ::exitSetupStatus,
                    onUnpinApp = ::unpinApp,
                    onPinApp = ::pinAppByHand,
                    onReconnectWifi = ::startWifiReconnectFlow,
                    onEnableBluetooth = ::enableBluetooth,
                    onDisableBluetooth = ::disableBluetooth,
                    onActivateScreensaver = ::activateScreensaver,
                    onTestModeChange = { enabled ->
                        onSettingsChange(settings.copy(testMode = enabled))
                        if (enabled) {
                            isLoggedIn = true
                            isCardReaderConnected = true
                        } else {
                            isLoggedIn = false
                            isCardReaderConnected = false
                        }
                    },
                    onLogout = { logout() },
                    updateState = updateManager.state,
                    showUpdatingOverlay = showUpdatingOverlay,
                    showUpdateConfirm = updateConfirmValid(updateConfirmTag, updateManager.latestKnown?.tag),
                    latestUpdate = updateManager.latestKnown,
                    hasUpdateAvailable = updateManager.hasActionableUpdate() && !settings.hideUpdatePrompts,
                    currentVersionLabel = updateManager.currentVersion,
                    availableReleases = updateManager.availableReleases,
                    scheduledInstallAtMs = updateManager.nextScheduledInstallTime(),
                    onUpdateBadgeTapped = ::onUpdateBadgeTapped,
                    onUpdateConfirmInstall = ::onUpdateConfirmInstall,
                    onUpdateConfirmLater = ::onUpdateConfirmLater,
                    onManualCheckForUpdates = ::manualCheckForUpdates
                )
            }
        }

        // Heartbeat for the update watchdog: prove that the freshly-installed
        // APK (or any startup, really) reached running state. Deliberately not
        // recorded right after onCreate starts — setContent only queues
        // composition, it does not prove anything reached the screen, and a
        // build that crashes during composition or on its first frame would
        // still have written this and been waved through as healthy. Waiting
        // for the decorView's first predraw ties it to an actual frame having
        // been laid out, which "reached this line" never did.
        FirstFrameStartup.onFirstFrame(
            window.decorView,
            heartbeat = { UpdateWatchdogReceiver.recordHeartbeat(this) },
            afterFirstFrame = {
                firstFrameDone = true
                if (loginAfterFirstFrame) authenticate(affiliateKey, startup = true, trigger = startupTrigger)
            }
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 3) openCheckout.closed()
        if (requestCode == 1) {
            loginInFlight = false
            startupLoginWaiting = false
        }
        val strings = TranslationManager.currentStrings()

        Log.d("ActivityResult", "requestCode=$requestCode resultCode=$resultCode")

        // Consumed before any branching, for the code being delivered only — the
        // other slot belongs to an activity that has not returned yet.
        val closedBy = when (requestCode) {
            1 -> syntheticCloseLogin.also { syntheticCloseLogin = null }
            2 -> syntheticCloseReader.also { syntheticCloseReader = null }
            else -> null
        }

        when (requestCode) {
            1 -> {
                cancelSilentLoginWatchdog()
                interactiveLoginTimeoutJob?.cancel()
                interactiveLoginTimeoutJob = null
                reportLoginResult(resultCode, data, closedBy)
                val loginSucceeded = LoginResult.isLoggedIn(
                    resultCode,
                    data != null,
                    data?.getIntExtra(SumUpAPI.Response.RESULT_CODE, -1) ?: -1
                )
                if (loginSucceeded) countLoginForm(closedBy, succeeded = true)
                if (PinPolicy.isLoginTimeoutClose(closedBy, loginSucceeded)) {
                    // Closed by our own 10-min timeout: nobody was logging in,
                    // so this is no SumUp failure. Back to the kiosk, relock.
                    Log.d("SumUpLogin", "Login screen closed after timeout — suppressing")
                    // This close settles any outage close racing it too; a stale
                    // flag would swallow the next real login.
                    loginClosedForOutage = false
                    stopPairingUnpin()
                    scheduleAutoPinIfReady()
                } else if (SilentLogin.isLateTimeoutClose(closedBy, loginSucceeded)) {
                    Log.d("SumUpLogin", "Late result of a timed-out silent login \u2014 suppressing")
                    stopPairingUnpin()
                    scheduleAutoPinIfReady()
                } else if (loginClosedForOutage) {
                    loginClosedForOutage = false
                    Log.d("SumUpLogin", "Login result for outage-closed window — suppressing")
                    stopPairingUnpin()
                    scheduleAutoPinIfReady()
                    // The network may have returned before this close arrived; the
                    // retry then found loginInFlight still set and gave up.
                    if (isNetworkAvailable && autoLoginPending && !isLoggedIn) scheduleStartupLoginRetry()
                } else if (!isNetworkAvailable) {
                    Log.d("SumUpLogin", "Login result while offline — suppressing")
                    stopPairingUnpin()
                    scheduleAutoPinIfReady()
                } else if (LoginResult.isLoggedIn(
                        resultCode,
                        data != null,
                        data?.getIntExtra(SumUpAPI.Response.RESULT_CODE, -1) ?: -1
                    )
                ) {
                    Toast.makeText(this, strings.logInSuccessful, Toast.LENGTH_SHORT).show()
                    prefs.edit() { putString("affiliate_key", affiliateKey) }
                    savedAffiliateKey = affiliateKey
                    isLoggedIn = true
                    autoLoginPending = false
                    // Not clearCounters(): a successful login only proves the
                    // SumUp session came back, not that the fault is gone — a
                    // flaky reader routinely lets login through and then fails
                    // again. Zeroing restart_count here would make
                    // MAX_RESTARTS unreachable for that entire fault class.
                    // See RestartManager.clearReinitFailures's KDoc.
                    val alreadyLoggedIn = LoginResult.isAlreadyLoggedIn(
                        resultCode,
                        data?.getIntExtra(SumUpAPI.Response.RESULT_CODE, -1) ?: -1
                    )
                    if (SessionRecovery.clearsReinitFailures(sessionUnproven, alreadyLoggedIn)) {
                        restartManager.clearReinitFailures()
                        scheduleRestartCounterReset()
                    }
                    sessionUnproven = SessionRecovery.staysUnproven(sessionUnproven, alreadyLoggedIn)
                    if (!alreadyLoggedIn) prefs.edit { putLong(SUMUP_LOGIN_AT_KEY, System.currentTimeMillis()) }
                    if (firstLogIn) {
                        firstLogIn = false
                        if (ReaderStartupPolicy.openReaderPage(hasSavedCardReader())) {
                            connectCardReader()
                            // connectCardReader() returns early (Bluetooth off,
                            // offline) without opening the reader page that would
                            // otherwise end this login's pairing unpin.
                            if (PinPolicy.endPairingAfterFirstLogin(readerPageOpening = isConnectingCardReader)) {
                                stopPairingUnpin()
                                scheduleAutoPinIfReady()
                            }
                        } else {
                            Log.d("SumUpReader", "Paired reader saved — waking it instead of opening the reader page")
                            stopPairingUnpin()
                            scheduleAutoPinIfReady()
                            prepareCardReader()
                        }
                    } else {
                        stopPairingUnpin()
                        scheduleAutoPinIfReady()
                    }
                } else {
                    stopPairingUnpin()
                    scheduleAutoPinIfReady()
                    val errorMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE) ?: "Unknown error"
                    val errorCode = data?.getIntExtra(SumUpAPI.Response.RESULT_CODE, -1) ?: -1
                    logSumUpFailure("SumUpLogin", "Login failed", errorCode, data)
                    countLoginForm(closedBy, succeeded = false)
                    // Not SumUp's message: it comes in SumUp's own language. It is in the log.
                    Toast.makeText(this, strings.logInFailed, Toast.LENGTH_LONG).show()
                    val result = restartManager.recordReinitFailure()
                    val snapshot = sumUpSnapshot(data)
                    val sumUpMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE)
                    reportRestart(
                        result,
                        DiagnosticKind.SUMUP_REINIT_FAILED,
                        {
                            withSumUp(
                                DiagnosticEvents.sumUpFailureDetail(
                                    errorCode,
                                    DiagnosticEvents.classifySumUpResult(errorCode, errorMessage),
                                    closedBy = closedBy
                                ),
                                snapshot,
                                sumUpMessage
                            )
                        },
                        "reinit_failures"
                    )
                    handleRestartResult(result, "reinit_failures")
                }
                silentLoginResult?.complete(
                    SilentLogin.outcome(
                        loggedIn = loginSucceeded,
                        interrupted = closedBy == "teardown" || !isNetworkAvailable
                    )
                )
            }
            2 -> {
                cardReaderPageTimeoutJob?.cancel()
                val readerConnected = try {
                    SumUpAPI.isCardReaderConnected()
                } catch (e: Exception) { false }
                isConnectingCardReader = false
                stopPairingUnpin()
                scheduleAutoPinIfReady()
                if (resultCode == 1 || readerConnected) {
                    isCardReaderConnected = true
                    restartManager.clearCardReaderFailures()
                    scheduleRestartCounterReset()
                    Toast.makeText(this, strings.deviceConnectionSuccessful, Toast.LENGTH_SHORT).show()
                    lifecycleScope.launch {
                        delay(3000)
                        prepareCardReader()
                    }
                } else {
                    isCardReaderConnected = false
                    val errorMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE) ?: "Unknown error"
                    val errorCode = data?.getIntExtra(SumUpAPI.Response.RESULT_CODE, -1) ?: -1
                    logSumUpFailure("SumUpReader", "Card reader connect failed", errorCode, data)
                    Toast.makeText(
                        this, cardReaderFailureMessage(errorMessage, errorCode, strings), Toast.LENGTH_LONG
                    ).show()
                    val result = restartManager.recordCardReaderFailure()
                    val snapshot = sumUpSnapshot(data)
                    val sumUpMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE)
                    reportRestart(
                        result,
                        DiagnosticKind.CARD_READER_CONNECT_FAILED,
                        {
                            withSumUp(
                                DiagnosticEvents.sumUpFailureDetail(
                                    errorCode,
                                    DiagnosticEvents.classifySumUpResult(errorCode, errorMessage),
                                    closedBy = closedBy
                                ),
                                snapshot,
                                sumUpMessage
                            )
                        },
                        "card_reader_failures"
                    )
                    handleRestartResult(result, "card_reader_failures")
                }
            }
            3 -> {
                // SumUp's screen took the touches, so idle time starts again here.
                lastInteractionTime = System.currentTimeMillis()
                if (resultCode == 1 && data != null) {
                    Toast.makeText(this, strings.paymentSuccessful, Toast.LENGTH_SHORT).show()
                    // Broad clear is deliberate here, unlike the login-success
                    // branch above: a completed payment exercises the reader,
                    // the reinit path and the network round-trip together, so
                    // it is real evidence the kiosk is healthy end to end, not
                    // just that login succeeded.
                    restartManager.clearCounters()
                    scheduleRestartCounterReset()
                    sessionUnproven = false
                    expiryBreaker.reset()
                    pendingCheckouts.settle { checkout ->
                        val amount = runCatching { BigDecimal(checkout.amountPlain) }.getOrNull()
                            ?: return@settle
                        // Append to donation history if tracking is on.
                        if (settings.donationTrackingEnabled) {
                            donationHistory.append(amount, checkout.currency)
                        }
                        // A sibling of the line above, never nested inside it:
                        // donationTrackingEnabled governs the on-panel history
                        // screen and nothing else. Tying telemetry to it would mean
                        // an operator who hides the local history for privacy at the
                        // panel silently stops all remote reporting too. Telemetry
                        // has its own master switch, checked inside eventFor.
                        appendDonationTelemetry(amount, checkout.currency)
                    }
                    showThankYouScreen()
                } else {
                    val errorMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE) ?: "Unknown error"
                    val errorCode = data?.getIntExtra(SumUpAPI.Response.RESULT_CODE, -1) ?: -1
                    // Money may have moved: no donation record and no replay, but leave a
                    // trail to check against SumUp's dashboard.
                    if (errorCode == SumUpAPI.Response.ResultCode.ERROR_UNKNOWN_TRANSACTION_STATUS) {
                        pendingCheckouts.peek()?.let {
                            reportCheckout(DiagnosticKind.CHECKOUT_STATUS_UNKNOWN, it, data)
                        }
                    }
                    pendingCheckouts.discard()
                    logSumUpFailure("SumUpPayment", "Payment failed", errorCode, data)

                    val userMessage = when (errorCode) {
                        SumUpAPI.Response.ResultCode.ERROR_TRANSACTION_FAILED -> strings.transactionDeclined
                        SumUpAPI.Response.ResultCode.ERROR_NO_CONNECTIVITY -> strings.noInternetConnection
                        SumUpAPI.Response.ResultCode.ERROR_NOT_LOGGED_IN -> strings.notLoggedIn
                        SumUpAPI.Response.ResultCode.ERROR_GEOLOCATION_REQUIRED -> strings.locationRequired
                        else -> "${strings.paymentFailed} ($errorCode)"
                    }
                    Toast.makeText(this, userMessage, Toast.LENGTH_LONG).show()
                    val snapshot = sumUpSnapshot(data, phase = "checkout")
                    val sumUpMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE)
                    val cause = DiagnosticEvents.classifySumUpResult(errorCode, errorMessage)
                    if (checkoutReportLimiter.allow(SystemClock.elapsedRealtime())) {
                        reportDiagnostic(
                            DiagnosticKind.CHECKOUT_FAILED,
                            detail = {
                                withSumUp(
                                    DiagnosticEvents.sumUpFailureDetail(errorCode, cause, closedBy = null),
                                    snapshot,
                                    sumUpMessage
                                )
                            },
                            severity = DiagnosticEvents.checkoutSeverity(errorCode, cause)
                        )
                    }
                    // isCardReaderConnected (the field) is unusable here: disconnectCardReader()
                    // sets it false from the idle screensaver path and never restores it, so it
                    // reads false in steady state and would fire on every declined card. Ask the
                    // SDK directly, same call as the poll and the code-2 arm above.
                    val readerPresent = try {
                        SumUpAPI.isCardReaderConnected()
                    } catch (t: Throwable) { false }
                    if (!readerPresent) {
                        reportDiagnostic(DiagnosticKind.CHECKOUT_NO_READER, detail = {
                            withSumUp(
                                DiagnosticEvents.checkoutNoReaderDetail(errorCode, cause),
                                snapshot,
                                sumUpMessage
                            )
                        })
                    }
                    if (isLoggedIn && SessionRecovery.onCheckoutFailure(errorCode, sdkReportsLoggedIn())) {
                        recoverLostSession(errorCode, errorMessage, data)
                    }
                }
            }
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun sdkReportsLoggedIn(): Boolean = try {
        SumUpAPI.isLoggedIn()
    } catch (t: Throwable) {
        true
    }

    /**
     * Stops payments after a checkout showed the session is gone, and restarts the app for a
     * fresh one. A silent login is only the fallback when a restart is refused. The failed
     * donation is not replayed.
     */
    private fun recoverLostSession(errorCode: Int, errorMessage: String, data: Intent?) {
        Log.w("SumUpLogin", "Session lost during checkout (code $errorCode)")
        val snapshot = sumUpSnapshot(data, phase = "checkout")
        val sumUpMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE)
        dropPendingPayment()
        isLoggedIn = false
        sessionUnproven = true
        // So a network restore or the backoff retries the login if nothing below can.
        autoLoginPending = true
        // Owed until a fresh process starts, which clears it. Set now, so it survives this one
        // dying before the restart below.
        sessionRefreshPending = true
        // Offline there is nothing to restart for yet, and no restart is counted.
        val restart = if (isNetworkAvailable) restartManager.recordSessionRestart() else null
        reportRestart(
            restart ?: RestartResult.BELOW_THRESHOLD,
            DiagnosticKind.SUMUP_REINIT_FAILED,
            {
                withSumUp(
                    DiagnosticEvents.sumUpFailureDetail(
                        errorCode,
                        DiagnosticEvents.classifySumUpResult(errorCode, errorMessage),
                        closedBy = null
                    ),
                    snapshot,
                    sumUpMessage
                )
            },
            "session_lost"
        )
        if (restart == null) return
        if (restart == RestartResult.RESTART) {
            lifecycleScope.launch {
                reinitMutex.withLock {
                    maintenanceReason = MaintenanceReason.Reinitializing
                    delay(SESSION_RESTART_DELAY_MS)
                    relaunchForFreshSession("session_lost")
                }
            }
        } else {
            Log.w("SumUpLogin", "Restart refused ($restart) \u2014 logging in again instead")
            reloginSilently()
        }
    }

    /**
     * Logs in again when SumUp says it is logged out. Checked from the idle loop and before a
     * checkout.
     * @return whether the session had expired
     */
    private fun renewExpiredSession(): Boolean {
        val expired = SessionExpiry.hasExpired(
            testMode = settings.testMode,
            appLoggedIn = isLoggedIn,
            online = isNetworkAvailable,
            paymentOrMaintenance = paymentBusy() || maintenanceHold || maintenanceReason != null,
            sdkLoggedIn = ::sdkReportsLoggedIn
        )
        if (!expired) return false
        Log.w("SumUpLogin", "SumUp says it is logged out \u2014 logging in again")
        expiryBreaker.expired(SystemClock.elapsedRealtime())
        if (sessionExpiredReportLimiter.allow(SystemClock.elapsedRealtime())) {
            val lastLoginAt = prefs.getLong(SUMUP_LOGIN_AT_KEY, 0L)
            val snapshot = sumUpSnapshot()
            reportDiagnostic(DiagnosticKind.SUMUP_SESSION_EXPIRED, detail = {
                withSumUp(
                    DiagnosticEvents.sessionExpiredDetail(System.currentTimeMillis(), lastLoginAt),
                    snapshot,
                    message = null
                )
            })
        }
        isLoggedIn = false
        autoLoginPending = true
        reloginSilently()
        return true
    }

    /** Called from the idle loop: makes up an owed restart once nothing is in the way. */
    private fun restartIfSessionRefreshDue() {
        val due = SessionRefresh.due(
            pending = sessionRefreshPending,
            inputs = NightlyRefreshPolicy.Inputs(
                testMode = settings.testMode,
                loggedIn = isLoggedIn,
                online = isNetworkAvailable,
                updating = showUpdatingOverlay,
                editingSettings = isEditingSettings,
                maintenanceActive = maintenanceHold || maintenanceReason != null || reinitMutex.isLocked,
                paymentOpen = paymentBusy() || showThankYou,
            ),
            idleMs = System.currentTimeMillis() - lastInteractionTime,
            blocked = sessionBlocked
        )
        // Touches in SumUp's screens and the Wi-Fi panel don't reach the idle clock.
        if (!due || loginInFlight || isConnectingCardReader || isReconnectingWifi) return
        SessionRefresh.relaunchIfAllowed(restartManager) { relaunchForFreshSession("owed") }
    }

    /** A silent login behind the maintenance screen. */
    private fun reloginSilently() {
        lifecycleScope.launch {
            reinitMutex.withLock {
                maintenanceReason = MaintenanceReason.Reinitializing
                try {
                    reauthenticateSilently(LoginTrigger.RECOVERY)
                    if (isLoggedIn) prepareCardReader()
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    // Nothing catches it above us; the backoff tries again.
                    Log.e("SumUpLogin", "Silent re-login threw: ${t::class.java.name}: ${t.message}")
                } finally {
                    if (maintenanceReason == MaintenanceReason.Reinitializing) maintenanceReason = null
                }
            }
        }
    }

    private fun countLoginForm(closedBy: String?, succeeded: Boolean) {
        val previous = prefs.getInt(LOGIN_FORM_FAILURES_KEY, 0)
        val count = LoginGiveUp.formFailures(
            previous, loginSilent, closedBy, succeeded, loginNetworkHeld
        )
        // On disk: restarts don't bring stored credentials back.
        if (count != previous) prefs.edit { putInt(LOGIN_FORM_FAILURES_KEY, count) }
    }

    private fun reportLoginNeeded(reason: String) {
        val now = System.currentTimeMillis()
        if (!LoginGiveUp.reportDue(now, prefs.getLong(LOGIN_NEEDED_AT_KEY, 0L))) return
        prefs.edit { putLong(LOGIN_NEEDED_AT_KEY, now) }
        Log.w("SumUpLogin", "Staff have to log in ($reason)")
        val snapshot = sumUpSnapshot()
        reportDiagnostic(DiagnosticKind.SUMUP_LOGIN_NEEDED, detail = {
            withSumUp(DiagnosticEvents.loginNeededDetail(reason), snapshot, message = null)
        })
    }

    /** Called from the idle loop: a logged-out kiosk keeps trying on a [LoginBackoff]. */
    private fun retryLoginWhenDue() {
        val waiting = !settings.testMode && !isLoggedIn && autoLoginPending
        val gaveUp = restartManager.gaveUpReported
        if (waiting && !loginInFlight) {
            val formFailures = prefs.getInt(LOGIN_FORM_FAILURES_KEY, 0)
            LoginGiveUp.staffReason(gaveUp, formFailures)?.let(::reportLoginNeeded)
            if (LoginGiveUp.stopsRetrying(formFailures)) return
        }
        val due = loginBackoff.due(
            nowMs = SystemClock.elapsedRealtime(),
            waiting = waiting,
            // Not while someone may be working the screen, or another login is under way.
            mayRun = isNetworkAvailable && !loginInFlight && firstFrameDone && !isEditingSettings &&
                maintenanceReason == null && !reinitMutex.isLocked &&
                System.currentTimeMillis() - lastInteractionTime >= LOGIN_RETRY_IDLE_MS,
            hourly = gaveUp
        )
        if (!due) return
        Log.i("SumUpLogin", "Still logged out \u2014 trying the silent login again")
        lifecycleScope.launch {
            reinitMutex.withLock {
                if (!isLoggedIn) silentLoginAttempt(LoginTrigger.BACKOFF)
                if (isLoggedIn) prepareCardReader()
            }
        }
    }

    /**
     * A silent login that waits for SumUp's answer, with one retry. Callers hold the
     * maintenance screen up around it.
     */
    private suspend fun reauthenticateSilently(trigger: LoginTrigger): LoginOutcome = SilentLogin.withOneRetry(
        attempt = { silentLoginAttempt(trigger) },
        mayRetry = {
            isNetworkAvailable && !loginInFlight &&
                maintenanceReason == MaintenanceReason.Reinitializing
        },
        sleep = { delay(it) }
    )

    private suspend fun silentLoginAttempt(trigger: LoginTrigger): LoginOutcome {
        if (!isNetworkAvailable) return LoginOutcome.Interrupted
        val pending = CompletableDeferred<LoginOutcome>()
        silentLoginResult?.complete(LoginOutcome.Interrupted)
        silentLoginResult = pending
        try {
            authenticate(affiliateKey, silent = true, trigger = trigger)
        } catch (t: Throwable) {
            Log.e("SumUpLogin", "Silent login did not start: ${t::class.java.name}: ${t.message}")
            if (silentLoginResult === pending) silentLoginResult = null
            countSilentLoginTimeout()
            isLoggedIn = false
            autoLoginPending = true
            return LoginOutcome.Failed
        }
        // Test mode logs in on the spot and launches nothing.
        if (settings.testMode) pending.complete(LoginOutcome.Success)
        var outcome = withTimeoutOrNull(SilentLogin.RESULT_TIMEOUT_MS) { pending.await() }
        if (silentLoginResult === pending) silentLoginResult = null
        if (outcome == null) {
            // Or no login would ever be tried again: the screen never answered.
            loginInFlight = false
            startupLoginWaiting = false
            syntheticCloseLogin = SilentLogin.TIMEOUT_CLOSE_LABEL
            finishActivity(1)
            outcome = if (isNetworkAvailable) LoginOutcome.Failed else LoginOutcome.Interrupted
            if (outcome == LoginOutcome.Failed) {
                Log.w("SumUpLogin", "Silent login gave no result")
                countSilentLoginTimeout()
            }
        }
        if (outcome == LoginOutcome.Failed) {
            isLoggedIn = false
            // So a network restore retries it.
            autoLoginPending = true
        }
        return outcome
    }

    /** A login result counts its own failure; a login that never answered is counted here. */
    private fun countSilentLoginTimeout() {
        val result = restartManager.recordReinitFailure()
        val snapshot = sumUpSnapshot()
        reportRestart(
            result,
            DiagnosticKind.SUMUP_REINIT_FAILED,
            {
                withSumUp(
                    DiagnosticEvents.sumUpFailureDetail(
                        DiagnosticEvents.SUMUP_CODE_NO_RESULT,
                        DiagnosticEvents.classifySumUpResult(DiagnosticEvents.SUMUP_CODE_NO_RESULT, null),
                        closedBy = "login_watchdog"
                    ),
                    snapshot,
                    message = null
                )
            },
            "reinit_failures"
        )
        handleRestartResult(result, "reinit_failures")
    }

    /**
     * The kiosk's state for a SumUp diagnostic, read on the main thread at the moment of the
     * failure. Every read is guarded: a diagnostic must not break the path it reports.
     */
    private fun sumUpSnapshot(result: Intent? = null, phase: String? = null): SumUpContext {
        fun <T> read(value: () -> T?): T? = try { value() } catch (t: Throwable) { null }
        val now = SystemClock.elapsedRealtime()
        fun since(at: Long) = DiagnosticEvents.secondsSince(at, now)
        return SumUpContext(
            sdkLoggedIn = read { SumUpAPI.isLoggedIn() },
            readerConnected = read { SumUpAPI.isCardReaderConnected() },
            btOn = read { bluetoothAdapter()?.isEnabled },
            netValidated = read { isOnlineNow() },
            appPhase = read {
                phase ?: DiagnosticEvents.appPhase(
                    checkoutOpen, maintenanceReason?.name, isEditingSettings, isScreensaverActive
                )
            },
            sinceLoginS = read {
                DiagnosticEvents.secondsSince(prefs.getLong(SUMUP_LOGIN_AT_KEY, 0L), System.currentTimeMillis())
            },
            sincePrepareS = since(readerPreparedAt),
            sinceBtCycleS = since(bluetoothCycledAt),
            sinceScreensaverS = since(screensaverEndedAt),
            uptimeS = read { (now - android.os.Process.getStartElapsedRealtime()) / 1000 },
            restartCount = read { restartManager.restartCount },
            resultExtras = read { result?.extras?.keySet()?.sorted() }
        )
    }

    /** See [DiagnosticEvents.withSumUp]. Falls back to the bare detail if that fails. */
    private fun withSumUp(detail: String, context: SumUpContext, message: String?): String = try {
        DiagnosticEvents.withSumUp(detail, context, message, affiliateKey.ifBlank { CrashContext.affiliateKey })
    } catch (t: Throwable) {
        detail
    }

    /** Every login result, so the field shows how long a token lasts. */
    private fun reportLoginResult(resultCode: Int, data: Intent?, closedBy: String?) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (!loginReportLimiter.allow(loginTrigger, now)) return
            // Built now: a successful result moves the last login time right after this.
            val detail = DiagnosticEvents.loginDetail(
                sdkCode = data?.getIntExtra(SumUpAPI.Response.RESULT_CODE, resultCode) ?: resultCode,
                silent = loginSilent,
                trigger = loginTrigger,
                sinceFreshLoginS = DiagnosticEvents.secondsSince(
                    prefs.getLong(SUMUP_LOGIN_AT_KEY, 0L), System.currentTimeMillis()
                ),
                durationMs = if (loginStartedAt > 0L) now - loginStartedAt else null,
                closedBy = closedBy
            )
            reportDiagnostic(DiagnosticKind.SUMUP_LOGIN, detail = { detail })
        } catch (t: Throwable) {
            Log.e("Telemetry", "login result not reported: ${t::class.java.name}")
        }
    }

    /** Stored for the next start to send: the process is about to exit. */
    private fun reportSessionRestart(reason: String) {
        try {
            PendingDiagnosticStore(UpdateWatchdogReceiver.prefs(this)).add(
                listOf(
                    PendingDiagnostic(
                        java.util.UUID.randomUUID().toString(),
                        DiagnosticKind.SUMUP_SESSION_RESTART,
                        System.currentTimeMillis(),
                        DiagnosticEvents.sessionRestartDetail(reason, sumUpSnapshot())
                    )
                )
            )
        } catch (t: Throwable) {
            Log.e("Telemetry", "session restart not recorded: ${t::class.java.name}")
        }
    }

    /**
     * @notice Writes SumUp's own result text to logcat, so a bench session can see
     *  it in full. Diagnostics carry it capped and with the key blanked, see
     *  [DiagnosticEvents.INCLUDE_SUMUP_TEXT].
     * @dev Logs the raw extra, not the "Unknown error" fallback, so a missing
     *  message reads as null.
     */
    private fun logSumUpFailure(tag: String, what: String, code: Int, data: Intent?) {
        Log.e(tag, "$what - Code: $code, SumUp message: ${data?.getStringExtra(SumUpAPI.Response.MESSAGE)}")
    }

    /** What Android says, not what [isPinned] remembers. See [PinPolicy]. */
    private fun isLockTaskActive(): Boolean =
        getSystemService(ActivityManager::class.java)?.lockTaskModeState !=
            ActivityManager.LOCK_TASK_MODE_NONE

    /** True for a device owner kiosk, where pinning needs no confirmation. */
    private fun isLockTaskPermitted(): Boolean =
        getSystemService(DevicePolicyManager::class.java)
            ?.isLockTaskPermitted(packageName) == true

    private fun pinInputs(systemLocked: Boolean) = PinPolicy.Inputs(
        systemLocked = systemLocked,
        pairingActive = pairingUnpinJob != null,
        systemSettingsOpen = isReconnectingWifi,
        updating = showUpdatingOverlay,
        manualUnpinHold = manualUnpinHold,
    )

    /**
     * Brings [isPinned] in line with Android and relocks when nothing is
     * deliberately keeping the kiosk unpinned. Called at fixed moments (resume,
     * screensaver, nightly, auto-pin timer, network back) and after a minute
     * without a touch.
     */
    fun ensurePinned(reason: String) {
        val locked = isLockTaskActive()
        if (isPinned != locked) {
            Log.w("ScreenPin", "Pin state desync fixed ($reason): button said $isPinned, Android says $locked")
            isPinned = locked
        }
        if (PinPolicy.needsPin(pinInputs(locked))) {
            Log.d("ScreenPin", "Relocking ($reason)")
            startAppPinning()
        }
    }

    /** The Pin button in settings: also ends a manual unpin. */
    fun pinAppByHand() {
        manualUnpinHold = false
        startAppPinning()
    }

    fun startAppPinning() {
        if (isLockTaskActive()) {
            isPinned = true
            return
        }
        try {
            startLockTask()
        } catch (e: Exception) {
            // Thrown when another task is in front. Not fatal: the verify
            // below sees the kiosk still unlocked and schedules a retry.
            Log.w("ScreenPin", "startLockTask failed: ${e.message}")
        }
        // Optimistic for the button; Android may still ignore the request
        // (for example while a system panel is on top), so read it back.
        isPinned = true
        Log.d("ScreenPin", "App pinned")
        pinVerifyJob?.cancel()
        pinVerifyJob = lifecycleScope.launch {
            delay(PinPolicy.PIN_VERIFY_DELAY_MS)
            val locked = isLockTaskActive()
            isPinned = locked
            if (!locked && PinPolicy.retryIgnoredPin(isLockTaskPermitted(), PinPolicy.shouldBePinned(pinInputs(locked)))) {
                Log.w("ScreenPin", "Pin request was ignored by Android; retrying via auto-pin")
                scheduleAutoPinIfReady()
            }
        }
    }

    private fun stopLockTaskSafely() {
        if (isLockTaskActive()) {
            try {
                stopLockTask()
            } catch (e: Exception) {
                Log.w("ScreenPin", "stopLockTask failed: ${e.message}")
            }
        }
        isPinned = false
    }

    fun stopAppPinning() {
        pinVerifyJob?.cancel()
        stopLockTaskSafely()
        Log.d("ScreenPin", "App unpinned")
    }

    fun startPairingUnpin(showBars: Boolean = true) {
        autoPinJob?.cancel()
        stopAppPinning()
        if (showBars) showSystemBars()
        pairingUnpinJob?.cancel()
        pairingUnpinJob = lifecycleScope.launch {
            while (true) {
                delay(5000L)
                if (isLockTaskActive()) {
                    stopLockTaskSafely()
                    Log.d("ScreenPin", "Pairing unpin: forced unpin")
                }
            }
        }
        Log.d("ScreenPin", "Pairing unpin started")
    }

    fun stopPairingUnpin() {
        pairingUnpinJob?.cancel()
        pairingUnpinJob = null
        hideSystemBars()
        Log.d("ScreenPin", "Pairing unpin stopped")
    }

    /** Relocks a minute from now. Offline or Bluetooth off no longer blocks
     *  it: an offline kiosk stays pinned too (owner, 2026-12-10). */
    fun scheduleAutoPinIfReady() {
        if (isLockTaskActive() || isConnectingCardReader) return
        autoPinJob?.cancel()
        autoPinJob = lifecycleScope.launch {
            delay(60_000L)
            ensurePinned("auto")
        }
        Log.d("ScreenPin", "Auto-pin scheduled in 60s")
    }

    fun openSystemSettings(intent: Intent) {
        isReconnectingWifi = true
        stopAppPinning()
        startActivity(intent)

        wifiReconnectJob?.cancel()
        wifiReconnectJob = lifecycleScope.launch {
            delay(120_000L)
            if (isReconnectingWifi) {
                isReconnectingWifi = false
                ensurePinned("settings timeout")
            }
        }
        Log.d("ScreenPin", "Opened system settings — 2min re-pin timeout started")
    }

    fun scheduleCardReaderPoll(btManager: android.bluetooth.BluetoothManager?, gattBefore: Set<String>) {
        lifecycleScope.launch {
            delay(500)
            if (!isConnectingCardReader) return@launch
            val sdkConnected = try {
                SumUpAPI.isCardReaderConnected()
            } catch (e: Exception) { false }
            val gattNow = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            ) {
                @SuppressLint("MissingPermission")
                val devices = btManager?.getConnectedDevices(BluetoothProfile.GATT)
                    ?.map { it.address }?.toSet() ?: emptySet()
                devices
            } else emptySet()
            val newGattDevice = (gattNow - gattBefore).isNotEmpty()
            if (sdkConnected || newGattDevice) {
                delay(3000)
                if (isConnectingCardReader) syntheticCloseReader = "reader_poll"
                finishActivity(2)
            } else {
                scheduleCardReaderPoll(btManager, gattBefore)
            }
        }
    }

    fun startWifiReconnectFlow() {
        openSystemSettings(Intent(AndroidSettings.Panel.ACTION_WIFI))
    }

    private fun isDeviceOwner(): Boolean =
        (getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager)
            ?.isDeviceOwnerApp(packageName) == true

    private fun bluetoothAdapter(): BluetoothAdapter? =
        (getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter

    /**
     * Flips the radio without any UI. Only device owners may do this silently,
     * so callers that can't fall back gracefully must check [isDeviceOwner]
     * first. Returns whether the adapter accepted the request.
     */
    @SuppressLint("MissingPermission")
    private fun setBluetoothEnabledHeadless(enabled: Boolean): Boolean {
        val adapter = bluetoothAdapter()
        if (adapter == null) {
            Log.w("Bluetooth", "BluetoothAdapter unavailable")
            return false
        }
        return try {
            @Suppress("DEPRECATION")
            val ok = if (enabled) adapter.enable() else adapter.disable()
            Log.d("Bluetooth", "adapter.${if (enabled) "enable" else "disable"}() → $ok")
            ok
        } catch (e: SecurityException) {
            Log.e("Bluetooth", "SecurityException toggling bluetooth: ${e.message}")
            false
        } catch (e: Exception) {
            Log.e("Bluetooth", "Error toggling bluetooth: ${e.message}")
            false
        }
    }

    /**
     * Operator tapped the Bluetooth button on the setup-status screen. On a
     * device-owner install this flips the radio in place; otherwise we hand off
     * to the system Bluetooth panel exactly as before, since a plain install
     * has no way to do it silently.
     */
    private fun onBluetoothToggleRequested(enable: Boolean) {
        if (isDeviceOwner() && setBluetoothEnabledHeadless(enable)) return
        openSystemSettings(Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS))
    }

    fun enableBluetooth() = onBluetoothToggleRequested(enable = true)

    fun disableBluetooth() = onBluetoothToggleRequested(enable = false)

    /**
     * Switches the radio back on when it has been off longer than
     * [BLUETOOTH_OFF_RECOVERY_MS]. Runs only on device-owner installs — without
     * that privilege the only recovery is the system panel, and opening it
     * unattended would drop an unmanned kiosk onto an Android settings screen.
     */
    private fun startBluetoothWatchdog() {
        if (!isDeviceOwner()) {
            Log.d("BluetoothWatchdog", "Not device owner — auto re-enable unavailable")
            return
        }
        bluetoothWatchdogJob?.cancel()
        bluetoothWatchdogJob = lifecycleScope.launch {
            while (true) {
                delay(10_000L)
                // Never race the deliberate off → on cycle; it re-enables by itself.
                val action = bluetoothRecoveryManager.evaluate(
                    cycleInProgress = bluetoothCycleJob?.isActive == true
                )
                if (action == BluetoothRecoveryAction.ReEnable) {
                    Log.w("BluetoothWatchdog", "Bluetooth off too long — re-enabling")
                    setBluetoothEnabledHeadless(true)
                    // Only the first re-enable of an outage. The manager counts
                    // them; a radio that stays dead must not fill the queue.
                    if (bluetoothRecoveryManager.reEnablesThisOutage == 1) {
                        reportDiagnostic(DiagnosticKind.BLUETOOTH_WATCHDOG_FIRED, detail = {
                            DiagnosticEvents.bluetoothWatchdogDetail(
                                bluetoothRecoveryManager.lastOffMs
                            )
                        })
                    }
                }
            }
        }
    }

    /** The Unpin button in settings. Holds until 5 min pass without a touch in
     *  the app (owner, 2026-12-24); the screensaver and the nightly run end it
     *  too. Touches in other apps don't count. */
    fun unpinApp() {
        manualUnpinHold = true
        autoPinJob?.cancel()
        stopAppPinning()
    }

    /** A half-typed amount belongs to a donor who has walked away. The numpad
     *  also draws in front of the screensaver, so it has to close with it. */
    private fun discardCustomAmount() {
        showCustomAmountScreen = false
        customAmountInput = ""
    }

    fun activateScreensaver() {
        dropPendingPayment()
        isEditingSettings = false
        // The key screen holds a half-typed key; don't reopen it with the next settings visit.
        showAffiliateKeySettings = false
        // Same reasoning as the inactivity bounce: leaving the settings stack
        // here is not a dismissal, so a disclosure (or an armed-but-unshown one)
        // must not linger to surface on whatever settings screen is opened next.
        disclosureView = null
        disclosurePendingUrl = null
        isScreensaverActive = true
        updateConfirmTag = null
        discardCustomAmount()
        if (isConnectingCardReader) syntheticCloseReader = "screensaver"
        finishActivity(2)
        disconnectCardReader()
        // Nobody is working on the kiosk any more: a manual unpin ends here,
        // and this is the regular moment to catch a pin Android dropped.
        manualUnpinHold = false
        ensurePinned("screensaver")
        // Same reasoning as the idle path: the reader is released, so this is a
        // safe moment. Not funnelled through a shared helper with that site —
        // one lives inside a composition-scoped LaunchedEffect and this is an
        // activity method, and a wrapper across that boundary costs more than
        // the duplicated call.
        flushTelemetry("screensaver")
    }

    fun disconnectCardReader() {
        if (paymentBusy()) {
            Log.w("CardReader", "Payment in progress \u2014 reader left connected")
            return
        }
        ReaderModuleCoreState.Instance()?.daggerHandler?.sumUpHelperComponent?.getReaderCoreManager()?.let { rm ->
            Log.d("CardReader", "Disconnecting card reader")
            rm.disconnect()
        }
        isCardReaderConnected = false
        // SDK-level disconnect alone has been unreliable: the reader sometimes
        // believes it is still connected and silently stops accepting commands.
        // Power-cycling the BT radio (device-owner privilege, no user prompt)
        // is what reliably clears that stuck state.
        cycleBluetoothAdapter()
    }

    private fun cycleBluetoothAdapter() {
        bluetoothCycleJob?.cancel()
        bluetoothCycleJob = lifecycleScope.launch {
            if (bluetoothAdapter() == null) {
                Log.w("BluetoothCycle", "BluetoothAdapter unavailable — skip cycle")
                return@launch
            }
            setBluetoothEnabledHeadless(false)
            // Wait for the STATE_OFF broadcast (updates isBluetoothEnabled = false)
            // before turning it back on, so the radio is genuinely off mid-cycle.
            val offDeadline = System.currentTimeMillis() + 5_000L
            while (isBluetoothEnabled && System.currentTimeMillis() < offDeadline) {
                delay(200L)
            }
            delay(1000L)
            setBluetoothEnabledHeadless(true)
            // Wait for STATE_ON so callers that join() this job know the radio
            // is actually back up, not just that enable() was queued.
            val onDeadline = System.currentTimeMillis() + 8_000L
            while (!isBluetoothEnabled && System.currentTimeMillis() < onDeadline) {
                delay(200L)
            }
            Log.d("BluetoothCycle", "Cycle complete — adapter ON: $isBluetoothEnabled")
            bluetoothCycledAt = SystemClock.elapsedRealtime()
            // The settle pause starts here, after the last preparation of the reader.
            if (isBluetoothEnabled) {
                delay(PaymentGate.RADIO_GRACE_MS)
                wakeCardReader()
            }
            holdPayments()
        }
    }

    fun authenticate(
        affiliateKey: String,
        silent: Boolean = false,
        startup: Boolean = false,
        trigger: LoginTrigger = LoginTrigger.MANUAL
    ) {
        if (settings.testMode) {
            isLoggedIn = true
            isCardReaderConnected = true
            return
        }
        // Hard gate: any SumUp call while offline can clobber the cached login
        // and force a manual email/password re-entry next time. Bail early.
        if (!isNetworkAvailable) {
            Log.w("SumUpLogin", "authenticate skipped — no network (silent=$silent)")
            if (!silent) {
                val strings = TranslationManager.currentStrings()
                Toast.makeText(this, strings.noInternetConnection, Toast.LENGTH_LONG).show()
            }
            return
        }
        // The watchdog's own arming is deferred past the launch below (silent
        // branch only cancels here) — arming before openLoginActivity could
        // never return would leave a stale job if init or the launch threw.
        if (silent) {
            silentLoginWatchdogJob?.cancel()
        } else {
            // The automatic start-up login stays quiet: no system bars. The unpin itself still
            // runs so SumUp's real login form is usable if its saved credentials are gone.
            startPairingUnpin(showBars = !startup)
        }
        // If openLoginActivity ever returns without launching, the watchdog
        // below arms a label that finishActivity cannot clear — and the next
        // genuine login failure then reports as self-inflicted. Whether the SDK
        // can do that is unknowable from this repo, and this does not need to
        // know: every genuine code-1 result comes from a launch, and every
        // launch now clears first — placed ahead of init/builder too, so a throw
        // from either still leaves no stale label (though also no launch, so no
        // result to mislabel either way).
        //
        // One case it does not cover: a re-entrant authenticate while a login is
        // still outstanding erases a legitimately armed label, so a synthetic
        // close reads as genuine. That is the safe direction — a missing
        // discriminator, not a false one.
        syntheticCloseLogin = null
        SumUpState.init(this)
        val sumupLogin = SumUpLogin.builder(affiliateKey).build()
        SumUpAPI.openLoginActivity(this@MainActivity, sumupLogin, 1)
        loginInFlight = true
        loginTrigger = trigger
        loginSilent = silent
        loginStartedAt = SystemClock.elapsedRealtime()
        loginNetworkHeld = true
        if (startup) startupLoginWaiting = true
        interactiveLoginTimeoutJob?.cancel()
        if (!silent) {
            // An open login screen keeps the kiosk unpinned (pairing unpin);
            // close it if it is left, like the card reader page's timeout.
            // The result handler treats this close as neither success nor
            // failure (PinPolicy.isLoginTimeoutClose).
            interactiveLoginTimeoutJob = lifecycleScope.launch {
                delay(PinPolicy.LOGIN_SCREEN_TIMEOUT_MS)
                if (loginInFlight) {
                    Log.d("SumUpLogin", "Login screen left open for 10 min — closing")
                    syntheticCloseLogin = PinPolicy.LOGIN_TIMEOUT_LABEL
                    finishActivity(1)
                }
                // Backstop: never leave the plain start-up screen up if no result arrives.
                startupLoginWaiting = false
            }
        }
        if (silent) {
            // Reinit / scheduled refresh: keep pinning, rely on cached SumUp credentials
            // for a transparent re-auth behind the maintenance screen. Whitelisted SumUp
            // package can launch under lock task. Watchdog dismisses the activity if it
            // stalls (e.g. cached creds expired and SumUp shows the real login form).
            silentLoginWatchdogJob = lifecycleScope.launch {
                delay(LoginGiveUp.WATCHDOG_MS)
                Log.w("SumUpLogin", "Silent login watchdog — forcing finish on stuck login")
                // No isOutstanding check needed: none of this job's three cancel
                // sites can leave this line reachable with no login outstanding.
                // cancelSilentLoginWatchdog() (code-1 arm) only runs once the
                // result has arrived, so the login is already settled by then; the
                // re-arm above (this function, silent branch) replaces this job
                // with one that arms in its own right; onDestroy's cancel stops
                // the job before it ever reaches here. Reaching this line
                // uncancelled therefore still means the login is outstanding —
                // and this job is only ever scheduled after openLoginActivity
                // above returns, the same ordering that closed the analogous gap
                // on the code-2 side (isConnectingCardReader moved past
                // openCardReaderPage), so a throw from the call itself can never
                // arm it. The no-launch case is covered by the clear right before
                // openLoginActivity above.
                syntheticCloseLogin = LoginGiveUp.FORM_CLOSE_LABEL
                finishActivity(1)
            }
        }
        Log.d("SumUpTest", "Login started (silent=$silent)...")
        scheduleDailyLoginReset(affiliateKey)
    }

    /** Whether SumUp has a paired card reader saved; null if the SDK could not answer. */
    private fun hasSavedCardReader(): Boolean? = try {
        SumUpAPI.getSavedCardReaderDetails() is SavedCardReaderDetailsResult.SavedCardReaderDetails
    } catch (e: Exception) {
        Log.w("SumUpReader", "Saved reader check failed: ${e.message}")
        null
    }

    fun connectCardReader() {
        if (settings.testMode) {
            isCardReaderConnected = true
            Toast.makeText(this, TranslationManager.currentStrings().testModeCardReaderSimulated, Toast.LENGTH_SHORT).show()
            return
        }
        if (!isNetworkAvailable) {
            val strings = TranslationManager.currentStrings()
            Toast.makeText(this, strings.noInternetConnection, Toast.LENGTH_LONG).show()
            Log.w("SumUpReader", "Card reader connection attempted with no network")
            return
        }
        if (!isBluetoothEnabled) {
            val strings = TranslationManager.currentStrings()
            Toast.makeText(this, strings.enableBluetooth, Toast.LENGTH_SHORT).show()
            Log.w("SumUpReader", "Card reader connection attempted with Bluetooth disabled")
            return
        }
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
        val gattBefore = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        ) {
            @SuppressLint("MissingPermission")
            val devices = btManager?.getConnectedDevices(BluetoothProfile.GATT)
                ?.map { it.address }?.toSet() ?: emptySet()
            devices
        } else emptySet()
        startPairingUnpin()
        SumUpAPI.openCardReaderPage(this@MainActivity, 2)
        // Set after the launch, not before: arming first would latch this
        // true for the life of the process if openCardReaderPage returned
        // without starting an activity, mislabelling every later screensaver
        // arm that reads it (:1005, :1772).
        isConnectingCardReader = true
        scheduleCardReaderPoll(btManager, gattBefore)
        // 10-minute timeout: if the operator walks away from the SumUp pairing
        // dialog, force-close it. prepareCardReader() runs every 5 min and
        // will pick the reader up silently in the background once it's nearby.
        cardReaderPageTimeoutJob?.cancel()
        cardReaderPageTimeoutJob = lifecycleScope.launch {
            delay(10 * 60 * 1000L)
            if (isConnectingCardReader) {
                Log.d("SumUpReader", "Card reader page timed out after 10 min — closing")
                val snapshot = sumUpSnapshot()
                reportDiagnostic(DiagnosticKind.CARD_READER_PAGE_TIMEOUT, detail = {
                    withSumUp(DiagnosticEvents.pageTimeoutDetail(), snapshot, message = null)
                })
                syntheticCloseReader = "pairing_timeout"
                finishActivity(2)
            }
        }
    }

    /**
     * Arms the nightly maintenance window (02:00-02:30, a fixed minute per kiosk), and keeps it armed.
     *
     * **Idempotent by design.** Calling this while the loop is running is a
     * no-op, and that is load-bearing rather than tidy: the loop calls
     * [performReinit], which calls [authenticate], which calls this. Cancelling
     * and relaunching here would kill the very coroutine mid-pass, losing that
     * night’s update maintenance — turning a missed night into a broken
     * one. It also stops a kiosk that logs in repeatedly from accumulating one
     * nightly coroutine per login, which the previous version did.
     *
     * **Why it loops.** This used to be armed once and re-armed only from
     * [authenticate], but [performReinit] returns early when there is no
     * network, so it never reached that call. A kiosk that happened to be
     * offline at its window therefore ran no nightly reinit and installed no updates
     * until its process next started — silently, and for as long as a pinned
     * kiosk goes without restarting. Being offline at its window now costs one night.
     *
     * [affiliateKey] is unused by the loop itself ([performReinit] reads the
     * property); it is kept because the single caller already passes it.
     */
    fun scheduleDailyLoginReset(affiliateKey: String) {
        if (dailyMaintenanceJob?.isActive == true) return
        dailyMaintenanceJob = lifecycleScope.launch {
            while (isActive) {
                // Read from the current settings each pass, so a kiosk code set
                // later applies from the next night.
                val offsetMinutes = DailyMaintenanceSchedule.offsetMinutesFor(
                    settings.kioskCode, settings.installId
                )
                Log.i("NightlyRefresh", "Next maintenance at 02:%02d".format(offsetMinutes))
                delay(DailyMaintenanceSchedule.millisUntilNext(System.currentTimeMillis(), offsetMinutes = offsetMinutes))

                // Held before waiting, so no new payment starts from here on.
                maintenanceHold = true
                try {
                    runNightlyMaintenance()
                } finally {
                    maintenanceHold = false
                    holdPayments()
                }
            }
            // The floor. A kiosk busy enough never to idle for
            // screensaverIdleTimeoutSec during opening hours reports here and
            // nowhere else, so this must sit outside the try above — an update
            // maintenance failure must not also cost the nightly flush.
            flushTelemetry("nightly")
        }
    }

    /** Back to real payments. The maintenance that follows logs SumUp in again. */
    private fun endTestMode() {
        Log.w("TestMode", "Switching test mode off for the night")
        onSettingsChange(settings.copy(testMode = false))
        isLoggedIn = false
        isCardReaderConnected = false
        // So a login that cannot happen now is retried.
        autoLoginPending = affiliateKey.isNotBlank()
    }

    /** One night's maintenance, run while new payments are held. */
    private suspend fun runNightlyMaintenance() {
        // Left on by mistake it would thank donors for money that was never taken.
        if (settings.testMode) endTestMode()

        // Owed from here: any way out of tonight without a restart leaves it for the idle loop.
        if (!settings.testMode) sessionRefreshPending = true

        // An install or restart now would lose an open payment's result.
        if (paymentBusy()) Log.i("NightlyRefresh", "Payment open \u2014 waiting before maintenance")
        if (!CheckoutWait.awaitIdle(::paymentBusy) { delay(it) }) {
            Log.w("NightlyRefresh", "Payment still open \u2014 no maintenance tonight")
            return
        }

        // A kiosk that sat in its screensaver all evening gets its pin
        // checked here at least once a day. Nobody unpins by hand to
        // keep it open overnight, so a forgotten manual unpin ends too.
        manualUnpinHold = false
        ensurePinned("nightly")

        // Update maintenance runs first: check, download,
        // install if grace expired / pinning differs. UpdateManager handles
        // all preflight (battery, network, device-owner). An install restarts
        // the app anyway; if it does, nothing below runs.
        try {
            updateManager.refreshSettings(settings)
            updateManager.runDailyMaintenance()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            // As above: ending this loop silently disables auto-update.
            Log.e("UpdateManager", "Daily maintenance threw: ${t::class.java.name}: ${t.message}")
        }
        // A logged-in, online, idle kiosk restarts its process for a fresh
        // SumUp session (see NightlyRefreshPolicy); otherwise the old
        // in-process reinit runs.
        val refresh = NightlyRefreshPolicy.shouldRestart(
            NightlyRefreshPolicy.Inputs(
                testMode = settings.testMode,
                loggedIn = isLoggedIn,
                online = isNetworkAvailable,
                updating = showUpdatingOverlay,
                editingSettings = isEditingSettings,
                maintenanceActive = maintenanceReason != null,
                paymentOpen = paymentBusy(),
            )
        )
        if (paymentBusy()) {
            // Neither a restart nor the reinit below: both would cut the payment off.
            Log.w("NightlyRefresh", "Payment open \u2014 no restart or reinit tonight")
        } else if (refresh) {
            relaunchForFreshSession("nightly")
        } else {
            Log.d("SumUpDebug", "Scheduled reinit at 2am")
            // Guarded, unlike before: this used to sit outside any try, which
            // was survivable when the coroutine ended after a single pass. In
            // a loop an escape here would end the loop for good — exactly the
            // failure this rewrite exists to remove.
            try {
                performReinit()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // Throwable, not Exception: an Error here would end the loop,
                // and the only thing that re-arms it is authenticate(), which
                // a pinned kiosk may never call again. One bad night must not
                // cost every future one.
                Log.e("SumUpDebug", "Nightly reinit threw: ${t::class.java.name}: ${t.message}")
            }
        }
    }

    fun onOfflineSettingsClick() {
        authenticateWithBiometrics(
            this,
            onSuccess = {
                // Leave maintenanceReason untouched — AppUI now renders the
                // settings tree above the NoInternet branch, so this open is
                // non-destructive and exiting settings lands back on
                // NoInternetScreen until the network is restored.
                dropPendingPayment()
                isEditingSettings = true
                showSetupStatus = true
                setupStatusFromOffline = true
            },
            onError = { error -> Toast.makeText(this, error, Toast.LENGTH_SHORT).show() }
        )
    }

    fun exitSetupStatus() {
        showSetupStatus = false
        setupStatusFromOffline = false
        isEditingSettings = false
        holdPayments()
    }

    private fun cancelSilentLoginWatchdog() {
        silentLoginWatchdogJob?.cancel()
        silentLoginWatchdogJob = null
    }

    fun makePayment(amount: String) {
        val strings = TranslationManager.currentStrings()

        if (settings.testMode) {
            Log.d("TestMode", "Simulated payment: $amount ${settings.currency}")
            showThankYouScreen()
            return
        }

        if (!isNetworkAvailable) {
            Toast.makeText(this, strings.noInternetConnection, Toast.LENGTH_LONG).show()
            Log.w("SumUpPayment", "Payment attempted with no network")
            return
        }

        val now = SystemClock.elapsedRealtime()
        val decision = PaymentGate.decide(
            nowMs = now,
            readyAtMs = paymentReadyAtMs,
            bluetoothCycling = isBluetoothCycling(),
            pendingExists = pendingPaymentAmount != null,
            maintenanceHold = maintenanceHold,
            bluetoothOn = isBluetoothEnabled,
        )
        when (decision) {
            PaymentGate.Decision.StartNow -> startCheckout(amount)
            PaymentGate.Decision.Queue -> queuePayment(amount, queuedAtMs = now)
            PaymentGate.Decision.Ignore -> Unit
            PaymentGate.Decision.Held ->
                Toast.makeText(this, strings.reinitializing, Toast.LENGTH_SHORT).show()
        }
    }

    /** A donor's payment is waiting to start or is on screen; disruptive work waits. */
    private fun paymentBusy(): Boolean = checkoutOpen || pendingPaymentAmount != null

    private fun isBluetoothCycling(): Boolean = bluetoothCycleJob?.isActive == true

    private fun holdPayments() {
        paymentReadyAtMs = SystemClock.elapsedRealtime() + PaymentGate.SETTLE_MS
    }

    private fun queuePayment(amount: String, queuedAtMs: Long) {
        pendingPaymentAmount = amount
        Log.d("SumUpPayment", "Payment held until the card reader has settled")
        pendingPaymentJob = lifecycleScope.launch {
            var now: Long
            var step: PaymentGate.Step
            do {
                delay(PaymentGate.POLL_MS)
                if (!isNetworkAvailable || !isLoggedIn || maintenanceReason != null) {
                    Log.w("SumUpPayment", "Held payment dropped \u2014 kiosk offline, logged out or in maintenance")
                    clearPendingPayment()
                    return@launch
                }
                now = SystemClock.elapsedRealtime()
                step = PaymentGate.queueStep(
                    now, paymentReadyAtMs, isBluetoothCycling(), isBluetoothEnabled, queuedAtMs
                )
            } while (step == PaymentGate.Step.Wait)
            if (step == PaymentGate.Step.Drop) {
                Log.w("SumUpPayment", "Held payment dropped \u2014 Bluetooth still not up after ${now - queuedAtMs}ms")
                clearPendingPayment()
                // So the donor knows nothing was charged and can tap again.
                Toast.makeText(this@MainActivity, TranslationManager.currentStrings().paymentFailed, Toast.LENGTH_LONG).show()
                return@launch
            }
            if (!PaymentGate.isSettled(now, paymentReadyAtMs, isBluetoothCycling(), isBluetoothEnabled)) {
                Log.w("SumUpPayment", "Not settled after ${now - queuedAtMs}ms \u2014 starting the payment anyway")
            }
            clearPendingPayment()
            startCheckout(amount)
        }
    }

    private fun dropPendingPayment() {
        pendingPaymentJob?.cancel()
        clearPendingPayment()
    }

    private fun clearPendingPayment() {
        pendingPaymentJob = null
        if (pendingPaymentAmount == null) return
        pendingPaymentAmount = null
        // A custom amount keeps its numpad open while it is held.
        showCustomAmountScreen = false
        customAmountInput = ""
    }

    private fun startCheckout(amount: String) {
        if (checkoutOpen) {
            Log.w("SumUpPayment", "Checkout already open \u2014 not starting another")
            return
        }
        // Once the breaker trips, SumUp's own answer decides; see [ExpiryBreaker].
        if (!expiryBreaker.tripped && renewExpiredSession()) {
            Toast.makeText(this, TranslationManager.currentStrings().reinitializing, Toast.LENGTH_SHORT).show()
            return
        }

        val title = if (!settings.kioskName.isNullOrBlank()) {
            "SK - ${settings.kioskName}"
        } else {
            "SK Donatie"
        }

        val currency = when (settings.currency) {
            "USD" -> SumUpPayment.Currency.USD
            "GBP" -> SumUpPayment.Currency.GBP
            else -> SumUpPayment.Currency.EUR
        }

        val record = PendingCheckout(
            id = PendingCheckout.newId(),
            amountPlain = amount,
            currency = settings.currency,
            startedAtMs = System.currentTimeMillis()
        )

        val paymentBuilder = SumUpPayment.builder()
            .total(BigDecimal(amount))
            .currency(currency)
            .title(title)
            .foreignTransactionId(record.id)
            .skipSuccessScreen()
            .skipFailedScreen()

        if (!settings.kioskName.isNullOrBlank()) {
            paymentBuilder.addAdditionalInfo("KioskNaam", settings.kioskName)
        }

        val payment = paymentBuilder.build()
        pendingCheckouts.save(record)
        try {
            SumUpAPI.checkout(this@MainActivity, payment, 3)
        } catch (t: Throwable) {
            pendingCheckouts.discard()
            Log.e("SumUpPayment", "Checkout did not start: ${t::class.java.name}: ${t.message}")
            Toast.makeText(this, TranslationManager.currentStrings().paymentFailed, Toast.LENGTH_LONG).show()
            return
        }
        // Set after the launch, so a checkout that never started blocks nothing.
        openCheckout.opened()
        Log.d("SumUpPayment", "Payment initiated - Amount: \u20ac$amount, Title: $title")
    }

    /** A checkout whose money may have moved without a donation record. */
    private fun reportCheckout(kind: DiagnosticKind, checkout: PendingCheckout, data: Intent? = null) {
        Log.w("SumUpPayment", "${kind.wire}: ${checkout.id}, ${checkout.amountPlain} ${checkout.currency}")
        val snapshot = sumUpSnapshot(data)
        val sumUpMessage = data?.getStringExtra(SumUpAPI.Response.MESSAGE)
        reportDiagnostic(kind, detail = { withSumUp(checkout.diagnosticDetail(), snapshot, sumUpMessage) })
    }

    private fun onCheckoutResultLost() {
        Log.e("SumUpPayment", "No checkout result after 10 min \u2014 taking payments again")
        // The record stays: a success that still arrives is recorded from it, and otherwise
        // the next fresh start reports and drops it.
        val checkout = pendingCheckouts.peek()
        val snapshot = sumUpSnapshot(phase = "checkout")
        reportDiagnostic(DiagnosticKind.CHECKOUT_RESULT_LOST, detail = {
            checkout?.let { withSumUp(it.diagnosticDetail(), snapshot, message = null) }
        })
    }

    fun processCustomAmount(amount: String) {
        val strings = TranslationManager.currentStrings()
        val numericAmount = amount.toIntOrNull()

        when {
            numericAmount == null || numericAmount < 1 -> {
                Toast.makeText(this, strings.minimumDonation(getCurrencySymbol(settings.currency)), Toast.LENGTH_SHORT).show()
            }
            numericAmount > 5000 -> {
                Toast.makeText(this, strings.maximumDonation(getCurrencySymbol(settings.currency)), Toast.LENGTH_SHORT).show()
            }
            else -> {
                makePayment(amount)
                // Held: the numpad stays, showing progress, until the checkout starts.
                if (pendingPaymentAmount == null) {
                    showCustomAmountScreen = false
                    customAmountInput = ""
                }
            }
        }
    }

    fun reinitSumUp() {
        if (settings.testMode) {
            Toast.makeText(this, TranslationManager.currentStrings().testModeReinitSkipped, Toast.LENGTH_SHORT).show()
            return
        }
        val strings = TranslationManager.currentStrings()
        if (!isNetworkAvailable) {
            Toast.makeText(this, strings.noInternetConnection, Toast.LENGTH_LONG).show()
            Log.w("SumUpDebug", "Manual reinit skipped — no network")
            return
        }
        lifecycleScope.launch {
            Toast.makeText(this@MainActivity, strings.reinitializing, Toast.LENGTH_SHORT).show()
            Log.d("SumUpDebug", "Manual reinit triggered")
            if (performReinit()) {
                Toast.makeText(this@MainActivity, strings.reinitialized, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** @return whether the SumUp session came back and the reinit ran to the end. */
    suspend fun performReinit(): Boolean {
        // Last line of defense: caller already gates, but the 02:00 scheduled
        // reinit and the post-outage AutoReinit path land here directly.
        if (!isNetworkAvailable) {
            Log.w("SumUpDebug", "performReinit skipped — no network")
            return false
        }
        if (!CheckoutWait.awaitIdle(::paymentBusy) { delay(it) }) {
            Log.w("SumUpDebug", "performReinit skipped \u2014 payment still open")
            return false
        }
        return reinitMutex.withLock {
            // A payment can have started while waiting for the lock.
            if (paymentBusy()) return@withLock false
            maintenanceReason = MaintenanceReason.Reinitializing
            try {
                val outcome = reauthenticateSilently(LoginTrigger.REINIT)
                if (outcome != LoginOutcome.Success) {
                    Log.w("SumUpDebug", "Reinit stopped — silent login $outcome")
                    // The login screen takes over, so no payment can start without a session.
                    return@withLock false
                }

                // Reorder rationale: do auth FIRST while BT is still up, then tear the
                // card reader down and power-cycle the radio. This avoids the SumUp SDK
                // re-authing against a freshly-cycled BT stack mid-bring-up.
                disconnectCardReader() // fires the BT cycle (off → STATE_OFF → on → STATE_ON)
                bluetoothCycleJob?.join() // wait until adapter is verifiably back ON

                // The end of the Bluetooth cycle has already woken the reader.
                Log.d("SumUpDebug", "Reinit complete")
                true
            } finally {
                // Also after a throw, or the maintenance screen never leaves. Only our own
                // state: a NetworkOutage that started mid-reinit keeps the offline screen.
                if (maintenanceReason == MaintenanceReason.Reinitializing) maintenanceReason = null
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (pairingUnpinJob == null) hideSystemBars()
        if (isReconnectingWifi) {
            isReconnectingWifi = false
            wifiReconnectJob?.cancel()
        }
        // Back in front (from a settings panel, SumUp, or the screen waking):
        // the moment a dropped pin can actually be restored. Skipped while
        // provisioning, which relaunches the app itself, and while a delayed
        // auto-pin is pending: SumUp's results arrive just before this
        // onResume and deliberately schedule the relock a minute out (SumUp
        // may chain into its next screen), and boot does the same.
        if (!provisioningInFlight && autoPinJob?.isActive != true) ensurePinned("resume")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pairingUnpinJob == null) hideSystemBars()
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
        // Refresh the global idle timer on every touch DOWN so screen-level
        // timeouts (screensaver, inactivity bounce) reflect actual user
        // interaction rather than only the few buttons that explicitly call
        // resetScreensaver().
        if (ev?.action == android.view.MotionEvent.ACTION_DOWN) {
            lastInteractionTime = System.currentTimeMillis()
        }
        return super.dispatchTouchEvent(ev)
    }

    // ── Network disconnect / restore handling ──────────────────────────────────

    /**
     * True only when the active network is both connected AND has been validated
     * by Android's captive-portal probe. Catches "wifi connected but no internet"
     * (router up, upstream dead) which a NET_CAPABILITY_INTERNET check misses.
     */
    private fun isOnlineNow(): Boolean {
        val cm = connectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
               caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun startConnectivityPolling() {
        connectivityPollJob?.cancel()
        connectivityPollJob = lifecycleScope.launch {
            while (true) {
                val online = isOnlineNow()
                if (online != isNetworkAvailable) {
                    isNetworkAvailable = online
                    Log.d("NetworkPoll", "Connectivity changed → online=$online")
                    if (online) {
                        wifiCycleJob?.cancel()
                        savedNetworkFallbackJob?.cancel()
                        if (isReconnectingWifi) {
                            isReconnectingWifi = false
                            wifiReconnectJob?.cancel()
                            delay(2000L)
                            ensurePinned("network back")
                        } else {
                            scheduleAutoPinIfReady()
                        }
                        handleNetworkRestored()
                    } else {
                        loginNetworkHeld = false
                        // No autoPinJob cancel: an offline kiosk stays pinned too.
                        handleNetworkLost()
                        startWifiCyclingWhileOffline()
                        startSavedNetworkFallback()
                    }
                }
                delay(1_000L)
            }
        }
    }

    private fun startWifiCyclingWhileOffline() {
        wifiCycleJob?.cancel()
        wifiCycleJob = lifecycleScope.launch {
            while (!isNetworkAvailable) {
                delay(30_000L)
                if (isNetworkAvailable) break
                if (WifiHeal.shouldAct(isNetworkAvailable, isReconnectingWifi)) cycleWifi()
            }
            Log.d("WifiCycle", "Stopped — network restored")
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun cycleWifi() {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm == null) {
            Log.w("WifiCycle", "WifiManager unavailable")
            return
        }
        try {
            val offOk = wm.setWifiEnabled(false)
            Log.d("WifiCycle", "setWifiEnabled(false) → $offOk")
            delay(3000L)
            val onOk = wm.setWifiEnabled(true)
            Log.d("WifiCycle", "setWifiEnabled(true) → $onOk")
        } catch (e: SecurityException) {
            Log.e("WifiCycle", "SecurityException toggling wifi: ${e.message}")
        } catch (e: Exception) {
            Log.e("WifiCycle", "Error toggling wifi: ${e.message}")
        }
    }

    /**
     * Fallback for devices that stop attempting to reconnect to wifi on their own.
     * 5 minutes after going offline (and every 5 minutes thereafter while still offline),
     * scan for in-range networks and try each saved config one-by-one. Won't prompt for
     * new networks or passwords — only attempts configs already saved on the device.
     */
    private fun startSavedNetworkFallback() {
        savedNetworkFallbackJob?.cancel()
        savedNetworkFallbackJob = lifecycleScope.launch {
            delay(5 * 60 * 1000L)
            while (!isNetworkAvailable) {
                if (WifiHeal.shouldAct(isNetworkAvailable, isReconnectingWifi)) {
                    tryConnectToSavedInRangeNetworks()
                }
                if (isNetworkAvailable) break
                delay(5 * 60 * 1000L)
            }
            Log.d("WifiFallback", "Stopped — network restored or job cancelled")
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryConnectToSavedInRangeNetworks() {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm == null) {
            Log.w("WifiFallback", "WifiManager unavailable")
            return
        }

        // Pause the radio-toggle cycle so it doesn't fight our scan / enableNetwork calls.
        // Will be resumed below if we exit without restoring connectivity.
        wifiCycleJob?.cancel()

        if (!wm.isWifiEnabled) {
            @Suppress("DEPRECATION")
            wm.setWifiEnabled(true)
            delay(3000L)
        }

        val savedConfigs: List<WifiConfiguration> = try {
            @Suppress("DEPRECATION")
            wm.configuredNetworks ?: emptyList()
        } catch (e: Exception) {
            Log.e("WifiFallback", "Cannot read configuredNetworks: ${e.message}")
            if (!isNetworkAvailable) startWifiCyclingWhileOffline()
            return
        }
        if (savedConfigs.isEmpty()) {
            Log.d("WifiFallback", "No saved networks on device")
            if (!isNetworkAvailable) startWifiCyclingWhileOffline()
            return
        }
        Log.d("WifiFallback", "Device has ${savedConfigs.size} saved network configs")

        val scanResults = scanForWifi(wm)
        if (scanResults.isEmpty()) {
            Log.d("WifiFallback", "Scan returned no in-range networks")
            if (!isNetworkAvailable) startWifiCyclingWhileOffline()
            return
        }

        val savedBySsid: Map<String, WifiConfiguration> = savedConfigs
            .filter { !it.SSID.isNullOrBlank() }
            .associateBy { it.SSID.removeSurrounding("\"") }

        val candidates: List<Pair<String, WifiConfiguration>> = scanResults
            .sortedByDescending { it.level }
            .mapNotNull { sr ->
                val ssid = sr.SSID?.removeSurrounding("\"") ?: return@mapNotNull null
                savedBySsid[ssid]?.let { ssid to it }
            }
            .distinctBy { it.first }

        if (candidates.isEmpty()) {
            Log.d("WifiFallback", "No saved networks are currently in range")
            if (!isNetworkAvailable) startWifiCyclingWhileOffline()
            return
        }
        Log.d("WifiFallback", "Will try ${candidates.size} saved in-range networks: ${candidates.map { it.first }}")

        for ((ssid, config) in candidates) {
            if (isNetworkAvailable) {
                Log.d("WifiFallback", "Network restored during attempts — stopping")
                return
            }
            // The panel may have been opened while this round was scanning or waiting.
            if (!WifiHeal.shouldAct(isNetworkAvailable, isReconnectingWifi)) break
            Log.d("WifiFallback", "Attempting $ssid (netId=${config.networkId})")
            val enableOk = try {
                @Suppress("DEPRECATION")
                wm.enableNetwork(config.networkId, true)
            } catch (e: Exception) {
                Log.e("WifiFallback", "enableNetwork($ssid) threw: ${e.message}")
                false
            }
            Log.d("WifiFallback", "enableNetwork($ssid) → $enableOk")
            if (!enableOk) continue

            var waited = 0L
            while (waited < 25_000L) {
                delay(2_000L)
                waited += 2_000L
                if (isNetworkAvailable) {
                    Log.d("WifiFallback", "Connected via $ssid after ${waited}ms")
                    return
                }
            }
            Log.d("WifiFallback", "Timed out on $ssid (likely wrong password or weak signal) — trying next")
        }

        Log.d("WifiFallback", "Exhausted all saved in-range networks without success")
        if (!isNetworkAvailable) startWifiCyclingWhileOffline()
    }

    @SuppressLint("MissingPermission")
    private suspend fun scanForWifi(wm: WifiManager): List<ScanResult> {
        val deferred = CompletableDeferred<List<ScanResult>>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val success = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, true)
                val results: List<ScanResult> = try {
                    if (success) wm.scanResults ?: emptyList() else emptyList()
                } catch (e: Exception) {
                    Log.e("WifiFallback", "scanResults read failed: ${e.message}")
                    emptyList()
                }
                try { unregisterReceiver(this) } catch (_: Exception) {}
                deferred.complete(results)
            }
        }
        registerReceiver(receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))

        // The unregister lives in a finally, not only on the two paths that
        // used to carry it. onReceive and the timeout branch both handle their
        // own exit, but neither runs when this coroutine is CANCELLED while
        // suspended in await(): withTimeoutOrNull swallows only its own
        // TimeoutCancellationException, and an external one propagates straight
        // past both. That cancellation is the normal case rather than an edge
        // one — savedNetworkFallbackJob is cancelled by startConnectivityPolling
        // on the offline→online transition, which is precisely the event this
        // scan is waiting for, as well as by its own re-arm, by onDestroy, and
        // by lifecycleScope on every configuration change that recreates this
        // Activity (locale, font size). The receiver closes over the
        // Activity, so a leak here retains a destroyed one.
        //
        // Unregistering twice is harmless — the second throws and is swallowed
        // — which is why the existing onReceive call can stay where it is.
        // ApkInstaller.install does the same thing for the same reason.
        try {
            val started = try {
                @Suppress("DEPRECATION")
                wm.startScan()
            } catch (e: Exception) {
                Log.e("WifiFallback", "startScan threw: ${e.message}")
                false
            }
            Log.d("WifiFallback", "startScan() → $started")

            val result = withTimeoutOrNull(15_000L) { deferred.await() }
            if (result == null) {
                Log.w("WifiFallback", "Scan broadcast timed out — using cached scanResults")
                return try { wm.scanResults ?: emptyList() } catch (_: Exception) { emptyList() }
            }
            return result
        } finally {
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
        }
    }

    fun handleNetworkLost() {
        val action = networkRecoveryManager.onNetworkLost(isLoggedIn, settings.testMode)
        if (action != NetworkLostAction.Ignore) loginRetryJob?.cancel()
        when (action) {
            NetworkLostAction.Ignore -> return
            NetworkLostAction.ShowOfflineBeforeLogin,
            NetworkLostAction.ShowMaintenanceAndDismissSumUp -> showOfflineAndDismissSumUp()
        }
    }

    private fun showOfflineAndDismissSumUp() {
        maintenanceReason = MaintenanceReason.NetworkOutage
        if (!isLoggedIn && loginInFlight) loginClosedForOutage = true
        Log.d("NetworkRecovery", "Network lost — showing offline screen, dismissing SumUp activities")
        networkDismissJob?.cancel()
        networkDismissJob = lifecycleScope.launch {
            repeat(6) { // Try for ~30 seconds
                // Close SumUp in either state: an interactive login can be open
                // pre-login, while the silent watchdog identifies an outstanding
                // reinit only after login. The result handler labels outage closes
                // independently of whether connectivity has already returned.
                if (silentLoginWatchdogJob?.isActive == true) syntheticCloseLogin = "teardown"
                finishActivity(1)
                delay(5000L)
            }
        }
    }

    /** Retries the automatic start-up login shortly after the network is back. */
    private fun scheduleStartupLoginRetry() {
        loginRetryJob?.cancel()
        loginRetryJob = lifecycleScope.launch {
            delay(2000L)
            val storedKey = prefs.getString("affiliate_key", null)
            if (storedKey.isNullOrEmpty()) return@launch
            if (shouldRetryStartupLogin(autoLoginPending, isLoggedIn, isNetworkAvailable, loginInFlight, firstFrameDone)) {
                authenticate(storedKey, startup = true, trigger = LoginTrigger.STARTUP)
            }
        }
    }

    fun handleNetworkRestored() {
        networkDismissJob?.cancel()
        val wasTracking = networkRecoveryManager.isTrackingOutage
        when (val action = networkRecoveryManager.onNetworkRestored(isLoggedIn, retryLogin = autoLoginPending)) {
            NetworkRestoredAction.Ignore -> {
                if (wasTracking && maintenanceReason == MaintenanceReason.NetworkOutage) {
                    maintenanceReason = null
                }
            }
            is NetworkRestoredAction.ReturnToLogin -> {
                loginRetryJob?.cancel()
                if (maintenanceReason == MaintenanceReason.NetworkOutage) {
                    maintenanceReason = null
                }
                if (action.retryLogin && !firstFrameDone) {
                    Log.d("NetworkRecovery", "Login retry deferred to first-frame startup")
                } else if (action.retryLogin) {
                    scheduleStartupLoginRetry()
                }
            }
            NetworkRestoredAction.ResumeNormally -> {
                if (maintenanceReason == MaintenanceReason.NetworkOutage) {
                    maintenanceReason = null
                }
                Log.d("NetworkRecovery", "Short downtime — resuming normally")
            }
            NetworkRestoredAction.AutoReinit -> {
                Log.d("NetworkRecovery", "Long downtime — auto-reinitializing")
                reportDiagnostic(DiagnosticKind.NETWORK_OUTAGE, detail = {
                    DiagnosticEvents.networkOutageDetail(
                        downtimeMs = networkRecoveryManager.lastOutageMs,
                        // The manager's own threshold, not the Activity's live
                        // Settings field: a provisioning import can change the
                        // latter mid-session, after the comparison already ran.
                        thresholdMs = networkRecoveryManager.longDowntimeThresholdMs
                    )
                })
                lifecycleScope.launch {
                    delay(2000L) // Brief pause for network to stabilise
                    performReinit()
                }
            }
        }
        // Outside the `when`, so every restore path flushes: exactly when a
        // backlog can finally move. Edge-triggered — the connectivity poll calls
        // this only on a genuine online/offline transition (`online !=
        // isNetworkAvailable`), so it does not fire every second while online.
        // The kiosk was offline a moment ago, so it was not mid-transaction.
        flushTelemetry("network-restored")
    }

    // ── Auto-restart on unrecoverable conditions ─────────────────────────────

    /**
     * Executes [RestartReporting.restartReport]'s decision; makes none of its
     * own.
     *
     * The whole body is wrapped, not just the marker write: this call sits
     * immediately before [handleRestartResult] may trigger [hardRestart], and
     * a throw anywhere in here — the decision, the write, or the dispatch —
     * must not be what stops the kiosk from restarting. [detail] is a lambda
     * for the same reason [reportDiagnostic]'s is: built eagerly, it would run
     * in the caller's frame, before this guard exists.
     */
    private fun reportRestart(
        result: RestartResult,
        kind: DiagnosticKind,
        detail: () -> String,
        reason: String
    ) {
        try {
            val now = System.currentTimeMillis()
            val report = RestartReporting.restartReport(
                result = result,
                causing = PendingDiagnostic(java.util.UUID.randomUUID().toString(), kind, now, detail()),
                reason = reason,
                alreadyGaveUp = restartManager.gaveUpReported,
                nowMs = now,
                idFor = { java.util.UUID.randomUUID().toString() }
            )
            // toMarker is empty on arms that do not mark (everything except RESTART),
            // so this guard skips a synchronous disk write on those.
            if (report.toMarker.isNotEmpty()) {
                // Same prefs file drainUpdateDiagnostics() reads at startup —
                // see PendingDiagnosticStore's own comment on why that file,
                // not `prefs`.
                PendingDiagnosticStore(UpdateWatchdogReceiver.prefs(this)).add(report.toMarker)
            }
            report.toReportNow.forEach { entry ->
                reportDiagnostic(entry.kind, { entry.detailJson }, entry.occurredAtMs)
            }
            if (report.gaveUpReported) restartManager.markGaveUpReported()
        } catch (t: Throwable) {
            Log.e("AutoRestart", "reportRestart failed: ${t::class.java.name}")
        }
    }

    fun handleRestartResult(result: RestartResult, reason: String) {
        when (result) {
            RestartResult.BELOW_THRESHOLD -> {}
            RestartResult.RESTART -> {
                Log.w("AutoRestart", "Threshold reached — hard restart — reason: $reason")
                hardRestart(reason)
            }
            RestartResult.COOLDOWN_ACTIVE ->
                Log.w("AutoRestart", "Threshold reached but cooldown active — reason: $reason")
            RestartResult.MAX_RESTARTS -> {
                Log.e("AutoRestart", "Threshold reached but max restarts hit — giving up — reason: $reason")
                maintenanceReason = null
            }
        }
    }

    fun scheduleRestartCounterReset() {
        restartCountResetJob?.cancel()
        restartCountResetJob = lifecycleScope.launch {
            delay(settings.restartCountResetSec * 1000L)
            restartManager.clearCounters()
            Log.d("AutoRestart", "Restart counters cleared — system healthy")
        }
    }

    fun hardRestart(reason: String) {
        Log.w("AutoRestart", "Hard restarting app (restart #${restartManager.restartCount}) — reason: $reason")
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(intent)
        // restartManager just wrote restart_count/last_restart_timestamp through
        // SharedPreferencesStore, which uses apply() — a background, async write.
        // exit(0) below does not drain QueuedWork (only the pause/stop path
        // ActivityThread never runs here does), so without this drain the write
        // races the process death and is dropped, silently uncounting this
        // restart. Same hazard, same fix as relaunchAfterProvisioning's commit()
        // below — see its comment. Draining here rather than making the store
        // itself commit-synchronous keeps every other RestartManager write
        // (a card reader failure or a successful login, both far more frequent
        // than a hard restart) off the main thread.
        prefs.edit(commit = true) {}
        Runtime.getRuntime().exit(0)
    }

    /**
     * Restart for a fresh SumUp session, nightly (see NightlyRefreshPolicy) or after a checkout
     * lost it. Separate from [hardRestart] so it is not counted again by RestartManager.
     */
    private fun relaunchForFreshSession(reason: String) {
        Log.i("SumUpLogin", "Restarting the app for a fresh SumUp session ($reason)")
        reportSessionRestart(reason)
        prefs.edit { putString(FRESH_SESSION_REASON_KEY, reason) }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(intent)
        // Same reason as hardRestart: apply() writes sit in QueuedWork, which exit(0) does not
        // drain; commit an empty edit to flush them before the process dies.
        prefs.edit(commit = true) {}
        Runtime.getRuntime().exit(0)
    }

    /** Restart after provisioning. Separate from [hardRestart] so the restart
     *  does not read as an auto-recovery event: hardRestart logs under
     *  "AutoRestart" against restartManager's counter, and a provisioning
     *  relaunch is neither a failure nor something the give-up latch should
     *  ever see. */
    private fun relaunchAfterProvisioning() {
        Log.i("Provisioning", "Provisioning complete, restarting into a normal boot")
        // saveSettings and the affiliate-key write inside importSettings both
        // use apply(), which hands the disk write to QueuedWork's background
        // thread; the Runtime.exit(0) at the end of this method does not drain
        // that queue (only ActivityThread's pause/stop handling does, which
        // exit(0) skips). A synchronous no-op commit() blocks until every prior
        // write to this SharedPreferences file — settings included — is
        // actually on disk, so the one write this whole feature exists to make
        // cannot be lost to a race with the process exit.
        //
        // The try covers the commit as well as the launch, because neither may
        // stop that exit(0). This method runs from a `finally` specifically so
        // the process always dies, and anything escaping here leaves the kiosk
        // on the "Provisioning…" screen with nothing left to relaunch it — the
        // exact stranding the finally exists to prevent. commit() swallows IO
        // failures and returns false rather than throwing, so including it is
        // defensive; it costs nothing, and excluding it would read to the next
        // reader as a deliberate judgement that it cannot throw.
        try {
            prefs.edit(commit = true) {}
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            startActivity(intent)
        } catch (t: Throwable) {
            Log.e("Provisioning", "Could not complete the relaunch: ${t::class.simpleName}")
        }
        Runtime.getRuntime().exit(0)
    }

    /** Parses the persisted settings JSON, or `Settings()` when nothing is
     *  stored yet (a genuinely fresh device). Pulled out of onCreate's own load
     *  so provisioning's decision can read the exact same thing rather than
     *  the field's construction-time default.
     *
     *  `current` matters here specifically because `SettingsImport.merge`
     *  preserves `installId`, `donationStatsStartedAtMs` and
     *  `analyticsActivatedAtMs` FROM `current` — never from the imported file.
     *  Handing it a blank `Settings()` makes a second provisioning run on an
     *  already-booted kiosk look like a brand new device: `SettingsBootstrap`
     *  then mints a fresh installId, silently splitting that device's history
     *  in two, which is exactly what those fields' preservation exists to
     *  prevent. This file has shipped that exact class of bug before — `:343`
     *  once read `settings.testMode` before the stored JSON was parsed, so the
     *  branch was dead on every cold start — so do not move this call back
     *  above the settings load, and do not let the provisioning gate above
     *  read `settings` directly again. */
    private fun parseStoredSettings(json: String?): Settings =
        if (!json.isNullOrEmpty()) Gson().fromJson(json, Settings::class.java) else Settings()

    private val provisioningDir: File
        get() = File(getExternalFilesDir(null), "provisioning")

    private fun isProvisioningRequested(source: Intent): Boolean {
        val runId = source.getStringExtra("provision_run_id")
        if (runId.isNullOrBlank() || source.getStringExtra("provision_password") == null) return false
        // Gated on the durable record from runProvisioning, not on whether this
        // is the "first" read of the intent: see PROVISIONING_CONSUMED_RUN_ID_KEY's
        // doc for why the intent itself cannot be trusted here.
        return runId != prefs.getString(PROVISIONING_CONSUMED_RUN_ID_KEY, null)
    }

    private fun showProvisioningScreen() {
        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                Text("Provisioning…", color = Color.White, fontSize = 24.sp)
            }
        }
    }

    private fun runProvisioning(source: Intent) {
        val runId = source.getStringExtra("provision_run_id").orEmpty()
        val password = source.getStringExtra("provision_password")
        val codeOverride = source.getStringExtra("provision_kiosk_code")
        val nameOverride = source.getStringExtra("provision_kiosk_name")

        // Recorded synchronously, before any async work starts, so a
        // config-change recreation — which re-delivers this same intent from
        // ActivityClientRecord regardless of anything this instance does —
        // cannot re-enter runProvisioning for the same run. See
        // PROVISIONING_CONSUMED_RUN_ID_KEY's doc.
        prefs.edit(commit = true) { putString(PROVISIONING_CONSUMED_RUN_ID_KEY, runId) }

        // Set before the coroutine launches, so a recreation that happens while
        // the import is still running sees it. See provisioningInFlight's doc.
        provisioningInFlight = true

        showProvisioningScreen()

        // provisioningScope, not lifecycleScope: a locale or font-size change
        // recreates this Activity and would cancel a lifecycleScope coroutine
        // mid-import —
        // the same "stuck on the Provisioning… screen forever" outcome the
        // try/finally below exists to prevent, just triggered by the platform
        // instead of a throw. See provisioningScope's doc.
        provisioningScope.launch {
            var current = Settings()
            try {
                val outcome = withContext(Dispatchers.Default) {
                    // Off the main thread because SecretsCrypto runs 600_000 PBKDF2
                    // iterations — seconds on kiosk hardware, and an ANR here would
                    // kill the process with settings possibly written and the result
                    // certainly not.
                    val payloadFile = File(provisioningDir, "kiosk.json")
                    val json = if (payloadFile.isFile) payloadFile.readText() else null
                    // The device's REAL stored settings, not the `settings` field's
                    // construction-time default — see parseStoredSettings's doc.
                    // Threaded into applyProvisioning below so the same value
                    // backs both this decision and the intermediate write
                    // importSettings performs there.
                    current = parseStoredSettings(prefs.getString("settings", null))
                    ProvisioningLoader.decide(current, json, password, codeOverride, nameOverride)
                }
                applyProvisioning(runId, outcome, password, current)
            } catch (t: Throwable) {
                // Catches Throwable, not Exception: an operator-supplied logo
                // large enough to make BitmapFactory.decodeFile throw
                // OutOfMemoryError on kiosk hardware throws an Error, not an
                // Exception, and a truncated payload push can throw on
                // readText() too. Whatever goes wrong, a result must still be
                // written and the process must still relaunch — the onCreate
                // gate returns before KioskCrashHandler is installed this
                // boot, so nothing else is watching this coroutine, and an
                // uncaught throw here would otherwise leave the kiosk sitting
                // on the black "Provisioning…" screen forever.
                // The class name only, not the throwable itself: Log.e's
                // (msg, Throwable) overload prints t.message to logcat, the
                // same detail kept out of the result file below for the same
                // reason (a message can carry a filesystem path).
                Log.e("Provisioning", "Provisioning failed: ${t::class.simpleName}")
                writeProvisioningResult(
                    ProvisioningResult(
                        runId = runId, status = ProvisioningResult.FAILED,
                        at = Instant.now().toString(), appVersion = BuildConfig.VERSION_NAME,
                        // Only the throwable's class, never its message: a
                        // message can carry a filesystem path into a file an
                        // adb script reads off the device.
                        reason = "internal_error:${t::class.simpleName}"
                    )
                )
            } finally {
                relaunchAfterProvisioning()
            }
        }
    }

    private suspend fun applyProvisioning(
        runId: String,
        outcome: ProvisioningOutcome,
        password: String?,
        current: Settings
    ) {
        val now = Instant.now().toString()
        if (outcome is ProvisioningOutcome.Failed) {
            // The payload is deliberately kept so the operator can retry with a
            // corrected password rather than re-pushing.
            writeProvisioningResult(
                ProvisioningResult(
                    runId = runId, status = ProvisioningResult.FAILED, at = now,
                    appVersion = BuildConfig.VERSION_NAME, reason = outcome.reason
                )
            )
            return
        }

        val apply = outcome as ProvisioningOutcome.Apply
        val payloadFile = File(provisioningDir, "kiosk.json")

        // `settings` is still its construction-time default here — the
        // onCreate gate returns before the normal load runs. Assign the
        // device's REAL settings before importSettings merges onto it below:
        // SettingsImport.merge takes installId / donationStatsStartedAtMs /
        // analyticsActivatedAtMs FROM `current`, so importSettings's own
        // intermediate saveSettings call would otherwise persist a blank
        // installId. Any interruption between that write and the final
        // saveSettings further down — a crash, a power cut, the very throw
        // runProvisioning's catch block now guards against — would leave the
        // device provisioned but with a blank installId, and the next boot's
        // SettingsBootstrap mints a fresh one, splitting its history. Same bug
        // class as parseStoredSettings's doc, one level further down the call
        // stack: do not let this line read the old default again.
        settings = current

        // Routed through importSettings rather than reimplemented: :1979 sets
        // CrashContext.affiliateKey, and a parallel path that skipped it would
        // disarm the crash handler's scrub for exactly the key just imported,
        // shipping the payment credential into crash reports on every kiosk.
        val imported = withContext(Dispatchers.Default) {
            importSettings(payloadFile.readText(), password)
        }
        val credentialsOk = imported is ImportResult.Success

        // importSettings merges without the overrides, so re-apply them over it.
        // Keeps what the import decided about activation: apply.settings was
        // merged before it, and would bring back the old destination's.
        settings = apply.settings.copy(analyticsActivatedAtMs = settings.analyticsActivatedAtMs)
        // installId must exist before the result names it: on a first provision
        // the device has never completed a boot, so SettingsBootstrap has never
        // run and the field is still blank.
        val bootstrapped = SettingsBootstrap.apply(settings, System.currentTimeMillis()) {
            java.util.UUID.randomUUID().toString()
        }
        settings = bootstrapped.settings

        val logo = copyProvisionedLogo()
        settings = settings.copy(logoUri = logo?.uri)
        saveSettings(settings)

        val destinationConfigured = telemetryCredentials.isConfigured()
        val reporting = (imported as? ImportResult.Success)?.reporting ?: ReportingImport.NOT_IN_FILE
        if (reporting == ReportingImport.NOT_STORED) {
            // Either the Keystore refused it (real on a freshly reset tablet) or
            // the URL itself is no good; only the second is fixed by taking the
            // export again, so they are named apart. The settings write above is
            // not rolled back: an accurately reported failure is better.
            val url = (imported as ImportResult.Success).secrets[SettingsExportFile.KEY_TELEMETRY_URL].orEmpty()
            writeProvisioningResult(
                ProvisioningResult(
                    runId = runId, status = ProvisioningResult.FAILED, at = now,
                    appVersion = BuildConfig.VERSION_NAME,
                    reason = if (TelemetryUrl.check(url) is UrlVerdict.Valid) {
                        "credential_store_failed"
                    } else {
                        "destination_rejected"
                    }
                )
            )
            return
        }

        writeProvisioningResult(
            ProvisioningResult(
                runId = runId, status = ProvisioningResult.APPLIED, at = now,
                appVersion = BuildConfig.VERSION_NAME,
                installId = settings.installId,
                kioskCode = settings.kioskCode,
                kioskName = settings.kioskName.orEmpty(),
                affiliateKeyRestored = credentialsOk && affiliateKey.isNotBlank(),
                destinationConfigured = destinationConfigured,
                destinationRestoredFromPayload = reporting == ReportingImport.STORED,
                activated = settings.analyticsActivatedAtMs != 0L,
                logoApplied = logo != null,
                logoDecodable = logo?.decodable == true,
                ignoredTargetVersion = (imported as? ImportResult.Success)?.ignoredPin
            )
        )

        // Best-effort: nothing re-reads this directory outside a provisioning
        // run (isProvisioningRequested gates on PROVISIONING_CONSUMED_RUN_ID_KEY,
        // not on this file's presence), so a leftover payload or logo is inert.
        // A delete failure here must not throw past the APPLIED result just
        // written above and be mistaken by the caller's catch block for a
        // failed run.
        try {
            payloadFile.delete()
            File(provisioningDir, "logo").delete()
        } catch (t: Throwable) {
            Log.w("Provisioning", "Could not clean up the provisioning payload: ${t.message}")
        }
    }

    private fun writeProvisioningResult(result: ProvisioningResult) {
        try {
            provisioningDir.mkdirs()
            File(provisioningDir, "provision-result.json").writeText(result.toJson())
        } catch (e: Exception) {
            // Not rolled back: the import succeeded, and undoing it would be
            // worse than an unreported success.
            Log.w("Provisioning", "Could not write the result file: ${e.message}")
        }
    }

    private data class ProvisionedLogo(val uri: String, val decodable: Boolean)

    /** Copies the pushed image into internal storage and returns where it
     *  landed, or null when no image was pushed.
     *
     *  The destination is a FIXED name with NO extension, and the directory is
     *  emptied first: a preserved extension would defeat the fixed name, so
     *  re-provisioning a .png over a .jpg would leave the .jpg behind forever,
     *  unreferenced. LogoColorExtractor.decode infers format from content. */
    private fun copyProvisionedLogo(): ProvisionedLogo? {
        val source = File(provisioningDir, "logo")
        if (!source.isFile) return null
        return try {
            val dir = File(filesDir, "logo").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val dest = File(dir, "kiosk-logo")
            source.copyTo(dest, overwrite = true)
            ProvisionedLogo(
                uri = Uri.fromFile(dest).toString(),
                decodable = BitmapFactory.decodeFile(dest.absolutePath) != null
            )
        } catch (t: Throwable) {
            // Catches Throwable, not Exception: an operator-supplied image
            // large enough to make BitmapFactory.decodeFile throw
            // OutOfMemoryError on kiosk hardware throws an Error, which a
            // narrower catch would miss — and a bad logo must degrade to "no
            // logo applied", not abort a provisioning run whose settings have
            // already been written by the time this runs.
            Log.w("Provisioning", "Could not copy the logo: ${t.message}")
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bluetoothReceiver?.let { unregisterReceiver(it) }
        autoPinJob?.cancel()
        pairingUnpinJob?.cancel()
        pinVerifyJob?.cancel()
        interactiveLoginTimeoutJob?.cancel()
        wifiReconnectJob?.cancel()
        networkDismissJob?.cancel()
        restartCountResetJob?.cancel()
        silentLoginWatchdogJob?.cancel()
        connectivityPollJob?.cancel()
        wifiCycleJob?.cancel()
        bluetoothCycleJob?.cancel()
        savedNetworkFallbackJob?.cancel()
        cardReaderPageTimeoutJob?.cancel()
        bluetoothWatchdogJob?.cancel()
        dailyMaintenanceJob?.cancel()
        telemetryFlushTickerJob?.cancel()
        // Only if something actually flushed — otherwise this would spawn the
        // thread purely in order to shut it down.
        if (telemetryFlushDispatcherLazy.isInitialized()) telemetryFlushDispatcher.close()
        if (::updateManager.isInitialized) updateManager.dispose()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun showSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
    }

    fun resetScreensaver() {
        lastInteractionTime = System.currentTimeMillis()
        if (isScreensaverActive) {
            isScreensaverActive = false
            Log.d("Screensaver", "Deactivated by user interaction")
            // This runs on every dismissal, almost always with no pairing page open —
            // finishActivity is then a no-op and no callback ever arrives, so the arm
            // must be conditional or a stale "screensaver" label would sit here forever
            // and get approved by the next genuine code-2 failure.
            if (isConnectingCardReader) syntheticCloseReader = "screensaver"
            finishActivity(2)
            // Always land on the donation grid when dismissing the screensaver,
            // regardless of where the operator had navigated to before walking
            // away. Anything left open in the settings stack is dropped.
            showCustomAmountScreen = false
            customAmountInput = ""
            isEditingSettings = false
            isPickingColor = false
            showSetupStatus = false
            setupStatusFromOffline = false
            showDonationHistory = false
            showAffiliateKeySettings = false
            closeAnalyticsSettings()
            // Load-bearing, not just consistent with the other two teardown
            // sites (the inactivity bounce, and activateScreensaver()):
            // disclosureView's own render branch (`disclosureView != null`)
            // and disclosurePendingUrl's only arming site (onAnalyticsSaveDestination,
            // reachable only while showAnalyticsSettings is true) both sit
            // nested inside isEditingSettings — they are siblings, not one
            // gated on the other, but neither can be non-null once
            // isEditingSettings is false. isEditingSettings is set false a few
            // lines above, so whenever the settings stack got torn down out
            // from under the operator with one of these still set, this is
            // one of the three places that clears it. Without that, a
            // disclosure armed or shown during this visit would still be
            // sitting in state the next time settings is opened, on a later,
            // unrelated visit. Guarded by the enclosing `if
            // (isScreensaverActive)`, so it can only run once the screensaver
            // has actually taken over — never wiping a disclosure a
            // still-present operator is looking at.
            disclosureView = null
            disclosurePendingUrl = null
            holdPayments()
            prepareCardReader()
        }
    }

    fun prepareCardReader() {
        // While the radio is cycling, the end of the cycle does this.
        if (!isBluetoothCycling()) wakeCardReader()
    }

    private fun wakeCardReader() {
        if (PaymentGate.mayPrepare(
                testMode = settings.testMode,
                loggedIn = isLoggedIn,
                readerConnected = isCardReaderConnected,
                online = isNetworkAvailable,
                checkoutOpen = checkoutOpen,
                bluetoothOn = isBluetoothEnabled,
            )
        ) {
            SumUpAPI.prepareForCheckout()
            readerPreparedAt = SystemClock.elapsedRealtime()
            holdPayments()
            Log.d("SumUpPayment", "Card reader prepared for checkout")
        }
    }

    /**
     * Serialises settings, encrypting secrets under [password] when
     * [includeSecrets] is set. Runs key derivation, so call it off the UI thread.
     */
    fun exportSettings(includeSecrets: Boolean, password: String): String {
        val secrets = if (includeSecrets) {
            buildMap {
                if (affiliateKey.isNotBlank()) put(SettingsExportFile.KEY_AFFILIATE, affiliateKey)
                // The reporting destination travels with the credentials it
                // belongs to. Without it, the documented fleet workflow —
                // configure one kiosk, export, import onto the rest — produced
                // kiosks that looked configured and silently never reported,
                // because the destination lives in the Keystore and nothing
                // carried it across. `build` drops blank values, so an
                // unconfigured kiosk simply contributes nothing here.
                telemetryCredentials.load()?.let { config ->
                    put(SettingsExportFile.KEY_TELEMETRY_URL, config.baseUrl)
                    put(SettingsExportFile.KEY_TELEMETRY_KEY, config.publishableKey)
                }
            }
        } else {
            emptyMap()
        }
        return SettingsExportFile.build(settings, secrets, password.ifBlank { null })
    }

    /**
     * Applies an exported file. Nothing is written until the whole file has been
     * parsed and decrypted, so a wrong password leaves the device untouched.
     * Runs key derivation, so call it off the UI thread.
     */
    fun importSettings(jsonString: String, password: String?): ImportResult {
        val result = SettingsExportFile.parse(jsonString, password)
        if (result !is ImportResult.Success) return result

        val ignoredPin = logIgnoredPin(result.settings)
        settings = SettingsImport.merge(settings, result.settings)
        saveSettings(settings)
        TranslationManager.setLanguage(TranslationManager.fromCode(settings.language))

        result.secrets[SettingsExportFile.KEY_AFFILIATE]?.takeIf { it.isNotBlank() }?.let { key ->
            affiliateKey = key
            prefs.edit { putString("affiliate_key", key) }
            savedAffiliateKey = key
            // A stale key here disarms the crash handler's exact-match scrub
            // for exactly the key that was just imported.
            CrashContext.affiliateKey = key
        }

        // Goes through the credentials layer rather than writing the Keystore
        // directly, so an imported URL faces exactly the same validation an
        // operator-typed one does. A file carrying a destination this build
        // rejects leaves the previous one in place rather than half-applying.
        val reporting = SettingsExportFile.restoreReporting(result.secrets) { url, key ->
            saveTelemetryDestination(url, key).also { verdict ->
                if (verdict is UrlVerdict.Invalid) {
                    Log.w("SettingsImport", "Imported telemetry destination not stored: ${verdict.reason}")
                }
            }
        }
        // Also after a failure: a failed store clears the previous destination.
        if (reporting != ReportingImport.NOT_IN_FILE) refreshAnalyticsSnapshot()
        return result.copy(reporting = reporting, ignoredPin = ignoredPin)
    }

    private fun logIgnoredPin(imported: Settings): String? = SettingsImport.ignoredPin(imported)?.also {
        Log.w("SettingsImport", "Update pin $it is older than this app \u2014 kept on latest")
    }

    private fun saveTelemetryDestination(url: String, key: String): UrlVerdict = try {
        destinationBinding.save(url, key)
    } catch (t: Throwable) {
        // Dropping the old queue writes to disk. The binding is then left on the
        // old destination, which keeps flush() from sending to the new one.
        Log.e("Telemetry", "saving the destination failed: ${t::class.java.name}")
        UrlVerdict.Invalid("This device could not store the credentials securely.")
    }

    /** Applies configuration from an export while leaving its encrypted secrets behind. */
    fun importSettingsOnly(jsonString: String): ImportResult {
        val result = SettingsExportFile.parseSettingsOnly(jsonString)
        if (result !is ImportResult.Success) return result
        val ignoredPin = logIgnoredPin(result.settings)
        settings = SettingsImport.merge(settings, result.settings)
        saveSettings(settings)
        TranslationManager.setLanguage(TranslationManager.fromCode(settings.language))
        return result.copy(ignoredPin = ignoredPin)
    }

    fun authenticateWithBiometrics(context: Context, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (settings.testMode) {
            onSuccess()
            return
        }
        val activity = context as? FragmentActivity ?: run {
            onSuccess()
            return
        }

        val executor = ContextCompat.getMainExecutor(context)

        // A timeout left over from the last prompt would close this one early.
        cancelAuthTimeout()
        biometricPrompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    cancelAuthTimeout()
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    cancelAuthTimeout()
                    biometricPrompt?.cancelAuthentication()
                    onError(errString.toString())
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verify Identity")
            .setSubtitle("Please authenticate to edit settings")
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()

        biometricPrompt?.authenticate(promptInfo)

        authTimeoutJob = lifecycleScope.launch {
            delay(30_000L)
            biometricPrompt?.cancelAuthentication()
            isEditingSettings = false
            val strings = TranslationManager.currentStrings()
            Toast.makeText(this@MainActivity, strings.authenticationTimedOut, Toast.LENGTH_SHORT).show()
        }
    }

    fun cancelAuthTimeout() {
        authTimeoutJob?.cancel()
    }

    fun onToggleSettings() {
        val wasEditing = isEditingSettings
        isEditingSettings = !isEditingSettings
        resetState = false
        if (wasEditing) {
            prepareCardReader()
            holdPayments()
        } else {
            dropPendingPayment()
        }
    }

    fun onSettingsChange(newSettings: Settings) {
        val previousLogoUri = settings.logoUri
        settings = newSettings
        saveSettings(settings) // also refreshes CrashContext.settings
        if (::updateManager.isInitialized) updateManager.refreshSettings(settings)
        if (newSettings.logoUri != previousLogoUri) {
            LogoColorExtractor.refresh(this, newSettings.logoUri)
        }
    }

    // ── Analytics settings entry points (called from UI) ───────────────────────

    /**
     * Loads the two expensive analytics inputs (Keystore decrypt, full outbox
     * parse) off the main thread and stamps `analyticsNowMs` alongside them as
     * one atomic assignment, then runs [then]. Every action that used to bump
     * `analyticsRefreshVersion` — save, test, clear — now goes through this
     * instead, so those reads happen once per action rather than once per
     * recomposition of the whole app.
     */
    private fun refreshAnalyticsSnapshot(then: (() -> Unit)? = null) {
        lifecycleScope.launch {
            // Checked BEFORE the work, not only after it: since phase 3a every
            // automatic flush calls this, and `load()` is a Keystore decrypt while
            // `status()` parses the whole outbox file. Returning here is what makes
            // those costs belong to the analytics screen rather than to every
            // flush a closed-screen kiosk performs. The identical check below is
            // NOT redundant — it catches the operator backing out mid-flight.
            if (then == null && !showAnalyticsSettings) return@launch
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    AnalyticsSnapshot(telemetryCredentials.load(), telemetryManager.status())
                }
                // Guards the one case `then` doesn't cover: onAnalyticsTestConnection's
                // network call can outlive the screen (operator backs out mid-test).
                // Without this, its completion would land here and repopulate the
                // holder with a freshly-decrypted key after closeAnalyticsSettings()
                // nulled it — reviving exactly what that null was for. `then != null`
                // is the open flow, where showAnalyticsSettings is still false at this
                // point by design (see openAnalyticsSettings), so it must not be caught
                // by this check.
                if (then == null && !showAnalyticsSettings) return@launch
                analyticsSnapshot = snapshot
                analyticsNowMs = System.currentTimeMillis()
                then?.invoke()
                startAnalyticsBackoffTickerIfNeeded()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // status() reads the outbox file and load() touches the Keystore;
                // this coroutine is its own, so flushTelemetry's catch cannot cover
                // it, and nothing above has a caller left to handle a throw. An
                // escape reaches the default handler and kills an unattended kiosk.
                // Only the class name — never lastError, never a key, never a payload.
                Log.e("Telemetry", "analytics snapshot refresh failed: ${t::class.java.name}")
            }
        }
    }

    /** Refreshes *before* showing the screen, in the continuation, so it never
     *  renders a frame from a null/stale holder — a configured kiosk flashing
     *  "Not configured" for one frame would be worse than the few milliseconds
     *  of delay this costs. */
    fun openAnalyticsSettings() {
        refreshAnalyticsSnapshot { showAnalyticsSettings = true }
    }

    /** Nulls the holder so the decrypted key is not held for the rest of the
     *  process's life, clears a test-connection result that may describe a
     *  press from long before this visit, and stops the backoff ticker rather
     *  than leaving it running against a screen nobody can see. */
    fun closeAnalyticsSettings() {
        showAnalyticsSettings = false
        analyticsSnapshot = null
        analyticsTestState = TestConnectionState.Idle
        analyticsBackoffTickerJob?.cancel()
        analyticsBackoffTickerJob = null
    }

    /**
     * Ticks `analyticsNowMs` once a second while the screen is open and the
     * kiosk is actually backing off, so "Retrying in 45s" counts down instead
     * of freezing at whatever it read on entry. The presenter call in
     * composition is pure, so this is nearly free — but it is not free enough
     * to run unconditionally: that would re-execute the whole `setContent`
     * scope every second for a countdown nobody is looking at. So this only
     * starts when there is something to count down, and stops itself the
     * moment the backoff elapses.
     */
    private fun startAnalyticsBackoffTickerIfNeeded() {
        val backoffUntilMs = analyticsSnapshot?.status?.effectiveBackoffUntilMs(analyticsNowMs) ?: 0L
        if (!showAnalyticsSettings || backoffUntilMs <= analyticsNowMs) return
        if (analyticsBackoffTickerJob?.isActive == true) return
        analyticsBackoffTickerJob = lifecycleScope.launch {
            while (true) {
                delay(1000L)
                analyticsNowMs = System.currentTimeMillis()
                val stillBackingOff =
                    (analyticsSnapshot?.status?.effectiveBackoffUntilMs(analyticsNowMs) ?: 0L) > analyticsNowMs
                if (!stillBackingOff) break
            }
        }
    }

    /**
     * "Test connection" and activation are the same operator action. activate()
     * does network I/O (see UrlConnectionPoster's KDoc), so it must not run on
     * the main thread — done here via lifecycleScope + Dispatchers.IO, the same
     * mechanism the rest of MainActivity uses for background work.
     */
    fun onAnalyticsTestConnection() {
        analyticsTestState = TestConnectionState.Running
        lifecycleScope.launch {
            try {
                // The flush dispatcher, not Dispatchers.IO: activate() reads the
                // manager's last-outcome fields, and a scheduled flush running
                // concurrently on a shared pool could overwrite them between this
                // call's own flush and its read.
                val result = withContext(telemetryFlushDispatcher) { telemetryManager.activate() }
                val strings = TranslationManager.currentStrings()
                analyticsTestState = when (result) {
                    is ActivationResult.Succeeded -> {
                        // The screen would otherwise keep reporting "not yet
                        // reporting" after a proven-good test.
                        // Stamped once. The field names when this kiosk began reporting, and
                        // overwriting it on every later test press would make that drift
                        // forward forever, so it would never answer the question it exists for.
                        if (settings.analyticsActivatedAtMs == 0L) {
                            onSettingsChange(settings.copy(analyticsActivatedAtMs = System.currentTimeMillis()))
                        }
                        TestConnectionState.Succeeded(strings.analyticsTestSucceeded)
                    }
                    is ActivationResult.Blocked -> TestConnectionState.Blocked(analyticsBlockedMessage(result.reason, strings))
                    // result.error is already redacted by the uploader, but the screen
                    // renders view.error (from status) for that — never the raw string here.
                    is ActivationResult.Failed -> TestConnectionState.Failed(strings.analyticsTestFailed)
                }
                if (result is ActivationResult.Succeeded) {
                    queueKioskName(force = true)
                    // activate() sent only its own row; the queue follows now.
                    flushTelemetry("activation")
                }
                refreshAnalyticsSnapshot()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // activate() can throw from four places in TelemetryManager
                // (statusStore.update, outbox.size/peek/remove — writeAll /
                // Files.move on a full disk), and its own internal flush()
                // repeats two of those unwrapped. Same reasoning as this
                // function's five siblings: lifecycleScope installs no
                // CoroutineExceptionHandler, so an escape reaches the default
                // handler and kills the process. This one is a button the
                // operator just pressed, so it must land on Failed rather than
                // leaving the screen stuck on Running or dying silently.
                Log.e("Telemetry", "analytics test connection failed: ${t::class.java.name}")
                analyticsTestState = TestConnectionState.Failed(TranslationManager.currentStrings().analyticsTestFailed)
            }
        }
    }

    /** Copy for a [FlushBlock] reason that only becomes true at the moment of the
     *  press — [AnalyticsPresenter] already covers NOT_CONFIGURED/DISABLED before
     *  the press via [AnalyticsView.testUnavailable].
     *
     *  FIX (I2): `TelemetryManager.activate()` now evaluates the gate *before*
     *  mutating anything, against inputs that force `activated = true` and a
     *  queue depth that already counts the row about to be appended.
     *  `GateInputs` no longer carries a backoff field at all — the gate stopped
     *  knowing about backoff in phase 3d-i — so there is nothing to force there;
     *  what stands in for it is `activate()`'s reset, which clears every
     *  table's failure state before the internal `flush()` call ever re-reads
     *  them for its exclusion set. That pre-check is the only source of a
     *  `Blocked` result today, and it can only ever produce `DISABLED`,
     *  `NOT_CONFIGURED` or `NO_NETWORK` — the other inputs can't fail. So
     *  `BACKING_OFF`, `NOT_ACTIVATED`, `EMPTY_QUEUE` and `NONE` are all
     *  unreachable out of `activate()`: the internal `flush()` call that
     *  follows a passing pre-check sees the same forced-true inputs and a
     *  freshly-cleared backoff state (`TelemetryManager` is documented as not
     *  meant for concurrent callers, so nothing else can change them in
     *  between) and cannot itself return a non-`NONE` block for this call to
     *  wrap. They still get one honest, destination-agnostic message rather
     *  than being treated as unreachable `when` branches that might one day
     *  silently start firing. */
    private fun analyticsBlockedMessage(reason: FlushBlock, strings: Strings): String = when (reason) {
        FlushBlock.NO_NETWORK -> strings.noInternetConnection
        FlushBlock.NOT_CONFIGURED -> strings.analyticsTestUnavailableNotConfigured
        FlushBlock.DISABLED -> strings.analyticsTestUnavailableDisabled
        FlushBlock.BACKING_OFF, FlushBlock.NOT_ACTIVATED, FlushBlock.EMPTY_QUEUE, FlushBlock.NONE ->
            strings.analyticsBackingOff
    }

    /**
     * Runs the teardown on `telemetryFlushDispatcher` rather than the main
     * thread it used to run on synchronously. A flush that has already
     * peeked a batch holds a decrypted config and up to 100 identified rows
     * across a network call that can run for minutes; without this, the
     * clear could complete and then that in-flight upload would still POST
     * those rows to the destination the operator just withdrew, and its
     * completion would write `lastError`/`lastSuccessMs` back afterward —
     * the exact thing `TelemetryTeardown`'s own comment forbids. Routing
     * through the single-thread dispatcher serialises the teardown behind
     * any in-flight flush by construction, the same mechanism
     * `onAnalyticsTestConnection` already relies on, so the screen refresh
     * below only ever runs after the teardown has actually happened.
     */
    fun onAnalyticsClearCredentials() {
        lifecycleScope.launch {
            try {
                withContext(telemetryFlushDispatcher) {
                    try {
                        TelemetryTeardown.clearEverything(telemetryCredentials, telemetryOutbox, telemetryStatusStore)
                    } finally {
                        // The outbox that held the queued name may already be emptied
                        // when clearEverything throws; drop the in-memory name regardless.
                        KioskNameTelemetry.reporter.forget()
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // credentials.clear() and statusStore.write() both touch
                // SharedPreferences (one Keystore-backed), which can throw.
                // Same reasoning as this function's siblings: lifecycleScope
                // installs no CoroutineExceptionHandler, so an escape reaches
                // the default handler and kills the process.
                Log.e("Telemetry", "clear credentials failed: ${t::class.java.name}")
            } finally {
                // In the finally, not only on the success path. A partial
                // teardown — credentials cleared, then outbox.clear() throws —
                // is precisely when the screen must stop showing a destination,
                // because the credentials behind it are already gone. Leaving
                // the stale snapshot up after a failure told the operator the
                // opposite of what had happened. Both calls only read state and
                // assign, so neither can throw out of the finally and mask the
                // original failure.
                refreshAnalyticsSnapshot()
                // An arm from a destination saved earlier in this same visit must not
                // outlive a clear: DisclosurePresenter.view only needs a non-blank URL
                // and a non-blank privacy policy URL, neither of which the teardown
                // touches, so without this the exit branch would still show a
                // destination this function just tore down. disclosureView needs no
                // clearing — a non-null one wins the switch chain, so this control is
                // unreachable while one is showing.
                disclosurePendingUrl = null
            }
        }
    }

    /**
     * Queues one completed donation for telemetry, off the main thread, and
     * never fails the donation flow.
     *
     * Every decision lives in [DonationEvents.eventFor] — including whether to
     * report at all — because this method cannot be unit-tested and a decision
     * here is a decision nothing checks.
     *
     * `settings` is read on the main thread and captured before the launch:
     * it is Compose state, and reading it from a background dispatcher would be
     * a cross-thread read of a `mutableStateOf`.
     *
     * Deliberately NOT on `telemetryFlushDispatcher`: [TelemetryOutbox] is
     * synchronized per file path so a concurrent append is already safe, and a
     * flush holds that lock only across `peek` and `remove`, never across the
     * upload. Sharing the flush thread would park this row behind an upload
     * that can run for minutes in the per-row fallback, for no benefit. A row
     * appended between a flush's `peek` and `remove` is harmless — `remove`
     * deletes only the ids the uploader named.
     */
    private fun appendDonationTelemetry(amount: BigDecimal, currency: String) {
        // The currency the donation was taken in, which may no longer be the configured one.
        val settingsNow = settings.copy(currency = currency)
        val occurredAtMs = System.currentTimeMillis()
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                when (val result = DonationEvents.eventFor(
                    settingsNow, BuildConfig.VERSION_NAME, amount, occurredAtMs
                )) {
                    // The normal state of most kiosks. Nothing is written to disk.
                    DonationEventResult.NotEnabled -> Unit

                    DonationEventResult.AmountUnrepresentable -> {
                        // The scale, never the value: a log line is not a redacted
                        // sink, and the amount is donor-adjacent data.
                        Log.e("Telemetry", "donation not representable in cents (scale=${amount.scale()})")
                        recordTelemetryLoss()
                    }

                    is DonationEventResult.Report -> try {
                        telemetryOutbox.append(
                            result.event.id,
                            result.event.table,
                            result.event.payloadJson()
                        )
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // TelemetryOutbox.append documents that it throws on a full
                        // disk or a failed mkdirs, that the caller owns that
                        // decision, and that the caller sits on the donation path.
                        // This is that caller, so the only correct decision is to
                        // lose the row quietly and record that it happened.
                        Log.e("Telemetry", "outbox append failed: ${t::class.java.name}")
                        recordTelemetryLoss()
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // Last resort, and not redundant with the inner catch: recording
                // the loss is itself capable of throwing. telemetryStatusStore is
                // `by lazy`, so on a kiosk whose Analytics screen was never opened
                // the first touch constructs PrefsStatusStore, whose initialiser
                // calls getSharedPreferences — which fails on exactly the full disk
                // that sent us into the inner catch. Nothing here has a caller left
                // to handle it: lifecycleScope installs no CoroutineExceptionHandler,
                // so an escape reaches the default handler and kills the process on
                // the thank-you screen. The donation flow is sacred; telemetry dies
                // silently instead.
                Log.e("Telemetry", "donation telemetry failed outright: ${t::class.java.name}")
            }
        }
    }

    /**
     * One event lost locally and unrecoverably. Folded into
     * [TelemetryStatus.droppedCount] rather than a field of its own: for anyone
     * who eventually reads the screen it is the same fact as an eviction, and
     * this kiosk can run unattended for weeks, so nothing here waits on a human
     * to see or clear it.
     *
     * Through `update {}` rather than a read-then-write, because this runs on a
     * background thread and races the flush's own status writes, which straddle
     * a network call that can run for minutes (finding I4, Ruling BA).
     */
    private fun recordTelemetryLoss() {
        telemetryStatusStore.update { it.copy(droppedCount = it.droppedCount + 1) }
    }

    /**
     * Asks the manager to flush, off the main thread and serialised.
     *
     * Decides nothing. [TelemetryGate] owns whether a flush may happen — it
     * refuses a disabled, unconfigured, unactivated, offline, empty-queued or
     * backing-off kiosk — so the call sites only pick moments worth asking at.
     * [reason] exists so the log says which moment.
     */
    private fun flushTelemetry(reason: String) {
        lifecycleScope.launch {
            try {
                val block = withContext(telemetryFlushDispatcher) { telemetryManager.flush() }
                // A FlushBlock, never an error string: lastError may carry a server
                // response body, and it is redacted for the screen, not for logcat.
                Log.d("Telemetry", "flush($reason) -> $block")
                // Keeps an open analytics screen current after a flush the operator
                // did not trigger. Cheap when the screen is closed: refreshAnalyticsSnapshot
                // returns before its Keystore decrypt and outbox parse, not after.
                refreshAnalyticsSnapshot()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // flush() reads the outbox file (IOException) and first-touches the
                // lazily-built telemetry stack, whose stores call getSharedPreferences.
                // Nothing above has a caller left to handle that: an escape reaches
                // the default handler and kills a kiosk that is, at 02:00, unattended.
                // Only the class name — never lastError, never a response body.
                Log.e("Telemetry", "flush($reason) threw: ${t::class.java.name}")
            }
        }
    }

    /**
     * Turns the two update markers into events, once, at startup.
     *
     * Wrapped for the same reason appendDonationTelemetry and flushTelemetry
     * are: lifecycleScope installs no CoroutineExceptionHandler, so an escaping
     * throwable reaches the default handler and kills the process. Here that is
     * worse than a crash — if the death lands inside the 60s watchdog window
     * and ahead of recordHeartbeat's asynchronous apply(), the watchdog reads a
     * stale heartbeat from disk and rolls back a build that was fine.
     */
    private fun drainUpdateDiagnostics() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val prefs = UpdateWatchdogReceiver.prefs(this@MainActivity)

                    // A restart's own diagnostics, ahead of the update markers below:
                    // both drains report against "this startup", but a pending entry
                    // was written by the process this one replaced, so it is the
                    // older fact of the two.
                    val pendingStore = PendingDiagnosticStore(prefs)
                    val pending = pendingStore.read()
                    val drainedIds = mutableSetOf<String>()
                    pending.forEach { entry ->
                        val result = DiagnosticEvents.forKind(
                            CrashContext.settings, BuildConfig.VERSION_NAME, entry.kind,
                            entry.occurredAtMs, entry.detailJson, affiliateKey = null, id = entry.id
                        )
                        (result as? DiagnosticEventResult.Report)?.let {
                            telemetryOutbox.append(it.event.id, it.event.table, it.event.payloadJson())
                        }
                        // Drained whether or not it produced an event: a gate-declined
                        // entry (NotEnabled) left in the store would sit there forever,
                        // pinning it at MAX_ENTRIES and being re-read on every boot.
                        drainedIds += entry.id
                    }
                    // Unreached if the loop above throws — an append that fails
                    // leaves its entry (and every later one) behind, to be retried
                    // next startup, exactly like the update markers below.
                    // Guarded the same way reportRestart guards its own write
                    // (`if (report.toMarker.isNotEmpty())`): skipping an empty
                    // drain avoids a commit() of "[]" on every single boot, which
                    // is the overwhelmingly common case.
                    if (drainedIds.isNotEmpty()) pendingStore.removeDrained(drainedIds)

                    val rollbackAt = prefs.getLong(UpdateWatchdogReceiver.KEY_ROLLBACK_AT, 0L)
                    val rollbackFrom =
                        prefs.getString(UpdateWatchdogReceiver.KEY_ROLLBACK_FROM_VERSION, null)
                    val storedVersion =
                        prefs.getString(UpdateWatchdogReceiver.KEY_REPORTED_VERSION, "") ?: ""
                    val now = System.currentTimeMillis()

                    val events = mutableListOf<TelemetryEvent.Diagnostic>()
                    // Rollback first, so a reader scanning by insertion order
                    // sees cause before effect: a rollback is also a version
                    // change, so both fire at the same startup.
                    val rollback = DiagnosticEvents.updateRollback(
                        CrashContext.settings, BuildConfig.VERSION_NAME, rollbackAt, rollbackFrom
                    )
                    (rollback as? DiagnosticEventResult.Report)?.let { events += it.event }
                    val installed = DiagnosticEvents.updateInstalled(
                        CrashContext.settings, BuildConfig.VERSION_NAME, storedVersion, now
                    )
                    (installed.result as? DiagnosticEventResult.Report)?.let { events += it.event }

                    events.forEach { telemetryOutbox.append(it.id, it.table, it.payloadJson()) }

                    // Cleared only once every append has returned. An append
                    // that throws leaves the markers and the event is reported
                    // next startup instead — duplicating a diagnostic is cheap,
                    // losing the only record that a kiosk reverted is not.
                    prefs.edit()
                        .remove(UpdateWatchdogReceiver.KEY_ROLLBACK_AT)
                        .remove(UpdateWatchdogReceiver.KEY_ROLLBACK_FROM_VERSION)
                        .putString(
                            UpdateWatchdogReceiver.KEY_REPORTED_VERSION, installed.versionToStore
                        )
                        .apply()
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    Log.e("Telemetry", "update diagnostics drain failed: ${t::class.java.name}")
                }
            }
        }
    }

    /**
     * Records a diagnostic and returns. Never throws, whatever happens inside —
     * every caller is a recovery path, and a diagnostic that breaks the recovery
     * it reports is worse than no diagnostic.
     *
     * [detail] is a lambda rather than a value on purpose: an eager argument
     * would be built *before* this guard is entered, and two callers sit inside
     * while(true) loops on lifecycleScope, which installs no
     * CoroutineExceptionHandler — an escape there kills the loop and the process.
     */
    private fun reportDiagnostic(
        kind: DiagnosticKind,
        detail: (() -> String?)? = null,
        occurredAtMs: Long = System.currentTimeMillis(),
        severity: DiagnosticSeverity? = null
    ) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                DiagnosticReporter.record(
                    settings = { CrashContext.settings },
                    appVersion = BuildConfig.VERSION_NAME,
                    kind = kind,
                    occurredAtMs = occurredAtMs,
                    detail = detail,
                    affiliateKey = { CrashContext.affiliateKey },
                    append = { event ->
                        // 3b's eagerly-constructed instance, not the `by lazy`
                        // field: lazy's SYNCHRONIZED mode can block if another
                        // thread is mid-init, and a diagnostic is not worth a
                        // stall on a recovery path.
                        crashOutbox.append(event.id, event.table, event.payloadJson())
                    },
                    onError = { t ->
                        Log.e("Telemetry", "diagnostic ${kind.wire} not recorded: ${t::class.java.name}")
                    },
                    severity = severity
                )
            }
        }
    }

    /**
     * Queues the kiosk name row. Reads [CrashContext.settings], not [settings]:
     * saveSettings can run off the main thread (import, update persistence) and
     * the reporter must see the value just saved. [crashOutbox] rather than the
     * lazy outbox for the reason [reportDiagnostic] gives.
     */
    private suspend fun queueKioskName(force: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!::crashOutbox.isInitialized) return@withContext false
        KioskNameTelemetry.reporter.report(
            settings = CrashContext.settings,
            appVersion = BuildConfig.VERSION_NAME,
            occurredAtMs = System.currentTimeMillis(),
            affiliateKey = CrashContext.affiliateKey,
            force = force,
            append = { crashOutbox.append(it.id, it.table, it.payloadJson()) },
            onError = { Log.e("Telemetry", "kiosk_name not recorded: ${it::class.java.name}") }
        )
    }

    private fun reportKioskName(force: Boolean) {
        lifecycleScope.launch { queueKioskName(force) }
    }

    /**
     * Retries a flush every 30 minutes for as long as the screensaver is up.
     *
     * One always-running loop that reads the flag, rather than a job started and
     * stopped alongside the screensaver: entering the screensaver already
     * produces its own flush, so this loop's only job is the later retry, and a
     * loop with no lifecycle coupling has no start/stop ordering to get wrong.
     */
    private fun startTelemetryFlushTicker() {
        telemetryFlushTickerJob?.cancel()
        telemetryFlushTickerJob = lifecycleScope.launch {
            while (true) {
                delay(TELEMETRY_FLUSH_TICK_MS)
                if (isScreensaverActive) flushTelemetry("idle-tick")
            }
        }
    }

    // ── Update flow entry points (called from UI) ──────────────────────────────

    fun onUpdateBadgeTapped() {
        authenticateWithBiometrics(
            this,
            onSuccess = { updateConfirmTag = updateManager.latestKnown?.tag },
            onError = { error -> Toast.makeText(this, error, Toast.LENGTH_SHORT).show() }
        )
    }

    fun onUpdateConfirmInstall() {
        val confirmed = updateConfirmValid(updateConfirmTag, updateManager.latestKnown?.tag)
        updateConfirmTag = null
        if (!confirmed) return
        // Show the overlay BEFORE startUpdateNow so the user doesn't see the
        // settings screen briefly while preflight + download runs. Preflight
        // failures will flip it back off via onFinishInstall.
        showUpdatingOverlay = true
        // Lock task stays up through preflight + the multi-minute download —
        // this kiosk stands in public. UpdateManager calls prepareForInstall()
        // (wired to prepareForSelfUpdate below) immediately before the commit,
        // the same place the nightly path drops it, so it's down for the
        // shortest window that actually needs it rather than the whole fetch.
        lifecycleScope.launch {
            updateManager.startUpdateNow().join()
        }
    }

    /**
     * Drops anything that would interfere with a clean install + relaunch:
     * - Cancels auto-pin and pairing-unpin coroutines so they can't fire mid-install.
     * - Stops any active lock task (app-pinning) so MY_PACKAGE_REPLACED's startActivity
     *   isn't blocked by a stale pinning state.
     * - Shows system bars so the relaunched app starts in a known UI state.
     */
    fun prepareForSelfUpdate() {
        Log.d("UpdatePrep", "Tearing down pinning/lock-task before self-install")
        autoPinJob?.cancel()
        pairingUnpinJob?.cancel()
        pairingUnpinJob = null
        pinVerifyJob?.cancel()
        // By Android's state, not isPinned: a desynced flag must not leave a
        // live lock task blocking MY_PACKAGE_REPLACED's relaunch.
        stopLockTaskSafely()
        showSystemBars()
    }

    /**
     * Inverse of [prepareForSelfUpdate]: restores the kiosk UI + pin schedule
     * after a failed install. The successful-install path doesn't need this
     * (process dies and the new build re-establishes everything in onCreate).
     */
    fun restoreAfterFailedUpdate() {
        Log.d("UpdatePrep", "Install failed — restoring system bars + auto-pin schedule")
        showUpdatingOverlay = false
        hideSystemBars()
        scheduleAutoPinIfReady()
    }

    fun onUpdateConfirmLater() {
        updateConfirmTag = null
    }

    fun manualCheckForUpdates() {
        updateManager.refreshSettings(settings)
        updateManager.checkForUpdate(silent = false)
    }

    /** Translates [UpdateNotification] into a localised Toast on the main thread. */
    fun showUpdateNotification(n: com.sadaqah.kiosk.update.UpdateNotification) {
        // Ahead of the toast, and outside runOnUiThread: this is a record, not
        // something the operator is waiting on.
        if (n is com.sadaqah.kiosk.update.UpdateNotification.InstallFailed) {
            reportDiagnostic(DiagnosticKind.UPDATE_INSTALL_FAILED, detail = {
                DiagnosticEvents.installFailedDetail(n.reason)
            })
        }
        runOnUiThread {
            val s = TranslationManager.currentStrings()
            val msg = when (n) {
                is com.sadaqah.kiosk.update.UpdateNotification.AlreadyLatest ->
                    s.noUpdatesAvailable
                is com.sadaqah.kiosk.update.UpdateNotification.UpdateAvailable ->
                    "${s.updateAvailable}: v${n.release.version}"
                is com.sadaqah.kiosk.update.UpdateNotification.CheckFailed ->
                    s.updateCheckFailedToast
                is com.sadaqah.kiosk.update.UpdateNotification.BatteryTooLow ->
                    s.updateBatteryTooLow
                is com.sadaqah.kiosk.update.UpdateNotification.NoNetwork ->
                    s.updateNoNetwork
                is com.sadaqah.kiosk.update.UpdateNotification.NotDeviceOwner ->
                    s.autoUpdateRequiresDeviceOwner
                is com.sadaqah.kiosk.update.UpdateNotification.InstallFailed ->
                    s.updateFailedToast
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    fun saveSettings(settings: Settings) {
        val json = Gson().toJson(settings)
        prefs.edit() { putString("settings", json) }
        // Seeded here rather than at each writer: the crash handler is
        // process-global and reads this holder, and a writer that forgot to
        // refresh it would let a kiosk with analytics off still report a crash.
        // Every settings writer already calls this one function.
        CrashContext.settings = settings
        kioskNameDebouncer.poke()
    }

    fun openColorPicker(label: String) {
        resetState = false
        isPickingColor = !isPickingColor
        if (isPickingColor) {
            colorLabel = label
        }
    }

    fun getColorSettingFromLabel(label: String): androidx.compose.ui.graphics.Color {
        return when (label) {
            "backgroundColor" -> androidx.compose.ui.graphics.Color(settings.backgroundColor)
            "patternColor" -> androidx.compose.ui.graphics.Color(settings.patternColor)
            "buttonColor" -> androidx.compose.ui.graphics.Color(settings.buttonColor)
            "buttonBorderColor" -> androidx.compose.ui.graphics.Color(settings.buttonBorderColor)
            else -> androidx.compose.ui.graphics.Color(0xFFFFFFFF)
        }
    }

    fun setColorSettingFromLabel(label: String, newColor: androidx.compose.ui.graphics.Color) {
        when (label) {
            "backgroundColor" -> onSettingsChange(settings.copy(backgroundColor = newColor.toArgb().toLong()))
            "patternColor" -> onSettingsChange(settings.copy(patternColor = newColor.toArgb().toLong()))
            "buttonColor" -> onSettingsChange(settings.copy(buttonColor = newColor.toArgb().toLong()))
            "buttonBorderColor" -> onSettingsChange(settings.copy(buttonBorderColor = newColor.toArgb().toLong()))
        }
    }

    fun setRefresh() {
        mustRefresh = !mustRefresh
    }

    fun showThankYouScreen() {
        showThankYou = true
        lifecycleScope.launch {
            delay(settings.thankYouDurationSec * 1000L)
            showThankYou = false
        }
    }

    /**
     * @notice Saves an affiliate key typed on the settings screen.
     * @dev Refused while logged in (AffiliateKeyRules.canEdit): the screen already
     *  shows the key read-only then, this guards a stale tap. Login stays a separate
     *  step on the login screen, as the owner decided.
     */
    fun saveAffiliateKey(input: String) {
        if (!AffiliateKeyRules.canEdit(isLoggedIn)) return
        val strings = TranslationManager.currentStrings()
        val key = AffiliateKeyRules.normalise(input)
        if (key == null) {
            Toast.makeText(this, strings.affiliateKeyEmpty, Toast.LENGTH_SHORT).show()
            return
        }
        affiliateKey = key
        savedAffiliateKey = key
        prefs.edit { putString("affiliate_key", key) }
        CrashContext.affiliateKey = key
        Toast.makeText(this, strings.affiliateKeySaved, Toast.LENGTH_SHORT).show()
        showAffiliateKeySettings = false
    }

    fun logout() {
        // Clear SumUp's cached email/password but keep the affiliate key —
        // operators almost always log back in under the same merchant, so
        // re-entering the key would be needless friction. The next login
        // attempt will still prompt for SumUp credentials.
        SumUpAPI.logout()
        isLoggedIn = false
        startupLoginWaiting = false
        autoLoginPending = false
        isCardReaderConnected = false
        firstLogIn = true
        isEditingSettings = false
        Log.d("Auth", "User logged out")
    }

    fun resetApp() {
        val strings = TranslationManager.currentStrings()
        if (!resetState) {
            Toast.makeText(this, strings.tapAgainToReset, Toast.LENGTH_SHORT).show()
            resetState = true
        } else {
            resetState = false
            val armedAt = UpdateWatchdogReceiver.installArmedAt(this)
            if (AppReset.refused(showUpdatingOverlay, armedAt, System.currentTimeMillis())) {
                Toast.makeText(this, strings.updateInProgress, Toast.LENGTH_LONG).show()
                return
            }
            lifecycleScope.launch {
                // Behind any flush in progress, so nothing is sent or written back afterwards.
                try {
                    withContext(telemetryFlushDispatcher) {
                        TelemetryTeardown.clearEverything(telemetryCredentials, telemetryOutbox, telemetryStatusStore)
                        KioskNameTelemetry.reporter.forget()
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    Log.e("Reset", "Clearing reporting data failed: ${t::class.java.name}")
                }
                wipeAppData()
                val intent = Intent(applicationContext, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                startActivity(intent)
                finish()
            }
        }
    }

    /** Everything the app stored, apart from the reporting data cleared before this. */
    private fun wipeAppData() {
        AppReset.run(
            listOf(
                // First, so a check in flight cannot write update state back.
                "updater" to { updateManager.dispose() },
                "SumUp session" to { SumUpAPI.logout() },
                "files" to { AppReset.deleteOwnedFiles(filesDir) },
                "update state" to {
                    listOf("update_state", "update_backup").forEach {
                        getSharedPreferences(it, MODE_PRIVATE).edit(commit = true) { clear() }
                    }
                },
                "settings" to { prefs.edit(commit = true) { clear() } },
            )
        ) { step, t -> Log.e("Reset", "$step failed: ${t::class.java.name}: ${t.message}") }
    }
}

@Composable
fun AppUI(
    isLoggedIn: Boolean,
    startupLoginWaiting: Boolean,
    isEditingSettings: Boolean,
    isPickingColor: Boolean,
    onToggleSettings: () -> Unit,
    affiliateKey: String,
    onAffiliateKeyChange: (String) -> Unit,
    onLogin: () -> Unit,
    authenticate: (String) -> Unit,
    connectCardReader: () -> Unit,
    makePayment: (String) -> Unit,
    pendingPaymentAmount: String?,
    settings: Settings,
    onSettingsChange: (Settings) -> Unit,
    openColorPicker: (String) -> Unit,
    onResetApp: () -> Unit,
    getColorSetting: (String) -> androidx.compose.ui.graphics.Color,
    setColorSetting: (String, androidx.compose.ui.graphics.Color) -> Unit,
    colorLabel: String,
    mustRefresh: Boolean,
    onRefresh: () -> Unit,
    showThankYou: Boolean,
    authenticateWithBiometrics: (Context, () -> Unit, (String) -> Unit) -> Unit,
    showCustomAmountScreen: Boolean,
    customAmountInput: String,
    onCustomAmountChange: (String) -> Unit,
    onCustomAmountSubmit: (String) -> Unit,
    onShowCustomAmountScreen: (Boolean) -> Unit,
    reinitSumUp: () -> Unit,
    maintenanceReason: MaintenanceReason?,
    sessionBlocked: Boolean,
    onOfflineSettingsClick: () -> Unit,
    isScreensaverActive: Boolean,
    onResetScreensaver: () -> Unit,
    onExportSettings: (Boolean, String) -> String,
    onImportSettings: (String, String?) -> ImportResult,
    onImportSettingsOnly: (String) -> ImportResult,
    isNetworkAvailable: Boolean,
    isPinned: Boolean,
    isBluetoothEnabled: Boolean,
    isCardReaderConnected: Boolean,
    showSetupStatus: Boolean,
    showDonationHistory: Boolean,
    onShowDonationHistory: (Boolean) -> Unit,
    showAffiliateKeySettings: Boolean,
    onShowAffiliateKeySettings: (Boolean) -> Unit,
    savedAffiliateKey: String,
    onSaveAffiliateKey: (String) -> Unit,
    donationHistory: DonationHistory,
    showAnalyticsSettings: Boolean,
    onShowAnalyticsSettings: (Boolean) -> Unit,
    analyticsView: AnalyticsView,
    analyticsTestState: TestConnectionState,
    onAnalyticsToggleEnabled: (Boolean) -> Unit,
    onAnalyticsSaveDestination: (String, String) -> UrlVerdict,
    onAnalyticsTestConnection: () -> Unit,
    onAnalyticsKioskCodeChange: (String) -> Unit,
    onAnalyticsPolicyUrlsChange: (String, String) -> Unit,
    onShowDisclosure: () -> Unit,
    onAnalyticsClearCredentials: () -> Unit,
    disclosureView: DisclosureView?,
    onDismissDisclosure: () -> Unit,
    onShowSetupStatus: (Boolean) -> Unit,
    setupStatusFromOffline: Boolean,
    onExitSetupStatus: () -> Unit,
    onUnpinApp: () -> Unit,
    onPinApp: () -> Unit,
    onReconnectWifi: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onDisableBluetooth: () -> Unit,
    onActivateScreensaver: () -> Unit,
    onTestModeChange: (Boolean) -> Unit,
    onLogout: () -> Unit,
    updateState: UpdateState,
    showUpdatingOverlay: Boolean,
    showUpdateConfirm: Boolean,
    latestUpdate: ReleaseInfo?,
    hasUpdateAvailable: Boolean,
    currentVersionLabel: SemVer,
    availableReleases: List<ReleaseInfo>,
    scheduledInstallAtMs: Long?,
    onUpdateBadgeTapped: () -> Unit,
    onUpdateConfirmInstall: () -> Unit,
    onUpdateConfirmLater: () -> Unit,
    onManualCheckForUpdates: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    // Update overlays take priority over everything else — once we commit an
    // install, the system will replace the app and kill the process; we want
    // the user to see "updating" rather than the donation grid going dark.
    if (showUpdatingOverlay) {
        UpdatingScreen(settings = settings, state = updateState)
        return
    }
    if (showUpdateConfirm && latestUpdate != null) {
        UpdateAvailableConfirmScreen(
            settings = settings,
            currentVersion = currentVersionLabel,
            currentVersionReleasedAt = "",
            target = latestUpdate,
            onInstallNow = onUpdateConfirmInstall,
            onLater = onUpdateConfirmLater
        )
        return
    }

    if (mustRefresh) {
        RefreshBackground(settings = settings, onRefresh = onRefresh)
    } else if (maintenanceReason == MaintenanceReason.Reinitializing) {
        MaintenanceScreen(settings = settings)
    } else if (isEditingSettings) {
        // Settings outranks the NoInternet overlay so the operator can navigate
        // into Settings from the NoInternetScreen and back out again without
        // dropping through to the login/donation tree. Exiting settings leaves
        // maintenanceReason intact, so the NoInternetScreen reappears
        // automatically until the network is restored.
        when {
            isPickingColor -> ColorPickerScreen(
                initialColor = getColorSetting(colorLabel),
                label = colorLabel,
                onColorSelected = { label, color -> setColorSetting(label, color) },
                onBack = { openColorPicker(colorLabel) },
                settings = settings
            )
            showDonationHistory -> DonationHistoryScreen(
                settings = settings,
                history = donationHistory,
                onSettingsChange = onSettingsChange,
                onClearHistory = { donationHistory.clearAll() },
                onBack = { onShowDonationHistory(false) }
            )
            disclosureView != null -> DisclosureScreen(
                view = disclosureView,
                settings = settings,
                strings = rememberStrings(),
                onDismiss = onDismissDisclosure
            )
            showAffiliateKeySettings -> AffiliateKeyScreen(
                settings = settings,
                savedKey = savedAffiliateKey,
                isLoggedIn = isLoggedIn,
                onSave = onSaveAffiliateKey,
                onBack = { onShowAffiliateKeySettings(false) }
            )
            showAnalyticsSettings -> AnalyticsSettingsScreen(
                view = analyticsView,
                settings = settings,
                strings = rememberStrings(),
                testState = analyticsTestState,
                onBack = { onShowAnalyticsSettings(false) },
                onToggleEnabled = onAnalyticsToggleEnabled,
                onSaveDestination = onAnalyticsSaveDestination,
                onTestConnection = onAnalyticsTestConnection,
                onKioskCodeChange = onAnalyticsKioskCodeChange,
                onPolicyUrlsChange = onAnalyticsPolicyUrlsChange,
                onShowDisclosure = onShowDisclosure,
                onClearCredentials = onAnalyticsClearCredentials
            )
            showSetupStatus -> SetupStatusScreen(
                isNetworkAvailable = isNetworkAvailable,
                isBluetoothEnabled = isBluetoothEnabled,
                isLoggedIn = isLoggedIn,
                isCardReaderConnected = isCardReaderConnected,
                settings = settings,
                onBack = {
                    // When opened from the offline screen, "back" should
                    // exit the settings stack entirely (back to NoInternet
                    // or DonationGrid depending on connectivity), not drop
                    // into the regular SettingsScreen the user never asked for.
                    if (setupStatusFromOffline) onExitSetupStatus()
                    else onShowSetupStatus(false)
                },
                onConfigureWifi = {
                    onShowSetupStatus(false)
                    onReconnectWifi()
                },
                // Both toggles now flip the radio in place on a device-owner
                // install, so the operator stays on the checklist and watches
                // the row update instead of being bounced out of it.
                onEnableBluetooth = onEnableBluetooth,
                onDisableBluetooth = onDisableBluetooth
            )
            else -> SettingsScreen(
                settings = settings,
                onSettingsChange = onSettingsChange,
                openColorPicker = openColorPicker,
                onResetApp = onResetApp,
                onBack = onToggleSettings,
                onRefresh = onRefresh,
                onExportSettings = onExportSettings,
                onImportSettings = onImportSettings,
                onImportSettingsOnly = onImportSettingsOnly,
                connectCardReader = connectCardReader,
                isLoggedIn = isLoggedIn,
                isPinned = isPinned,
                onUnpinApp = onUnpinApp,
                onPinApp = onPinApp,
                onShowSetupStatus = { onShowSetupStatus(true) },
                onShowDonationHistory = { onShowDonationHistory(true) },
                onShowAffiliateKeySettings = { onShowAffiliateKeySettings(true) },
                onShowAnalyticsSettings = { onShowAnalyticsSettings(true) },
                onActivateScreensaver = onActivateScreensaver,
                onTestModeChange = onTestModeChange,
                onLogout = onLogout,
                isNetworkAvailable = isNetworkAvailable,
                isBluetoothEnabled = isBluetoothEnabled,
                isCardReaderConnected = isCardReaderConnected,
                currentVersion = "v$currentVersionLabel",
                latestVersion = latestUpdate?.let { "v${it.version}" } ?: "",
                updateAvailable = hasUpdateAvailable,
                availableReleases = availableReleases,
                scheduledInstallAtMs = scheduledInstallAtMs,
                onCheckForUpdates = onManualCheckForUpdates,
                onUpdateNow = onUpdateBadgeTapped
            )
        }
    } else if (maintenanceReason == MaintenanceReason.NetworkOutage) {
        NoInternetScreen(
            settings = settings,
            onOpenSettings = onOfflineSettingsClick
        )
    } else if (StartupScreenPolicy.showStartingScreen(isLoggedIn, startupLoginWaiting)) {
        StartingScreen(settings = settings)
    } else if (!isLoggedIn) {
        AffiliateLoginScreen(
            affiliateKey = affiliateKey,
            showKeyField = AffiliateKeyRules.showKeyField(savedAffiliateKey),
            onKeyChange = onAffiliateKeyChange,
            onLogin = onLogin,
            authenticate = authenticate,
            connectCardReader = connectCardReader,
            onSettingsClick = {
                authenticateWithBiometrics(
                    context,
                    { onToggleSettings() },
                    { error -> Toast.makeText(context, error, Toast.LENGTH_SHORT).show() }
                )
            },
            settings = settings,
            versionLabel = "v$currentVersionLabel"
        )
    } else if (sessionBlocked && !isScreensaverActive) {
        // Every payment would fail until the owed restart happens.
        MaintenanceScreen(settings = settings)
    } else if (showCustomAmountScreen) {
        CustomAmountNumpadScreen(
            amount = customAmountInput,
            onAmountChange = onCustomAmountChange,
            onConfirm = { onCustomAmountSubmit(customAmountInput) },
            paymentPending = pendingPaymentAmount != null,
            onCancel = {
                onShowCustomAmountScreen(false)
                onCustomAmountChange("")
            },
            settings = settings
        )
    } else if (showThankYou) {
        ThankYouScreen(settings = settings)
    } else if (isScreensaverActive) {
        ScreensaverScreen(
            style = settings.screensaverStyle,
            settings = settings,
            onTouch = onResetScreensaver
        )
    } else if (!isNetworkAvailable || !isBluetoothEnabled) {
        val verifyOperator: (() -> Unit) -> Unit = { onVerified ->
            authenticateWithBiometrics(context, onVerified) { error ->
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
            }
        }
        SetupStatusScreen(
            isNetworkAvailable = isNetworkAvailable,
            isBluetoothEnabled = isBluetoothEnabled,
            isLoggedIn = isLoggedIn,
            isCardReaderConnected = isCardReaderConnected,
            settings = settings,
            showBack = false,
            onBack = {},
            // Shown to whoever stands in front of the kiosk, so these need the operator.
            onConfigureWifi = operatorGated(verifyOperator, onReconnectWifi),
            onEnableBluetooth = operatorGated(verifyOperator, onEnableBluetooth),
            onDisableBluetooth = operatorGated(verifyOperator, onDisableBluetooth)
        )
    } else {
        DonationGridScreen(
            pendingAmount = pendingPaymentAmount,
            onAmountSelected = { amount ->
                onResetScreensaver()
                makePayment(amount)
            },
            onSettingsClick = {
                onResetScreensaver()
                authenticateWithBiometrics(
                    context,
                    { onToggleSettings() },
                    { error -> Toast.makeText(context, error, Toast.LENGTH_SHORT).show() }
                )
            },
            settings = settings,
            onShowCustomAmountScreen = {
                onResetScreensaver()
                onShowCustomAmountScreen(it)
            },
            onReinitSumUp = {
                onResetScreensaver()
                reinitSumUp()
            },
            versionLabel = "v$currentVersionLabel",
            updateAvailable = hasUpdateAvailable,
            onUpdateBadgeTap = {
                onResetScreensaver()
                onUpdateBadgeTapped()
            }
        )
    }
}

@Composable
fun RefreshBackground(
    settings: Settings,
    onRefresh: () -> Unit
) {
    androidx.compose.foundation.layout.Box(
        modifier = androidx.compose.ui.Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color(settings.backgroundColor))
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(id = R.drawable.pattern),
            contentDescription = null,
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                androidx.compose.ui.graphics.Color(settings.patternColor),
                blendMode = androidx.compose.ui.graphics.BlendMode.Modulate
            )
        )
    }
    onRefresh()
}
