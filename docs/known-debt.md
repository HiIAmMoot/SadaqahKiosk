# Known debt

Work that is real, understood, and deliberately not done yet — with the reason it was deferred and what it would cost to leave. Each entry names where the reasoning was established so it does not have to be re-derived.

This file exists because deferred items were previously recorded only in phase specs, which get superseded, and in scratch workspaces, which get deleted.

---

## The 02:00 telemetry flush never runs

**What.** `scheduleDailyLoginReset` now loops every night (it no longer fires
once), but `flushTelemetry("nightly")` sits after the `while (isActive)` loop, so
it runs only when the loop is cancelled. The nightly floor the comment describes
does not exist: a kiosk that never idles long enough for the screensaver flush
does not report.

**Why deferred.** Telemetry is off on every field kiosk, so nothing is lost
today. The fix (move the flush inside the loop, after update maintenance, in its
own try) touches the nightly card-payment recovery loop, so it ships in a patch
with its own bench check rather than at the last moment before 1.4.0.

**Established in.** 1.4.0 release review, 2026-11-02.

---

## `SettingsBootstrap`'s call site is untested

**What.** `SettingsBootstrap.apply` is unit-tested, but the `MainActivity.onCreate` call site that invokes it is not. Re-gating it would leave the suite green. It mints `installId`, so a regression there means rows that identify nothing.

**Why deferred.** It needs **instrumented** coverage — `app/src/androidTest` currently contains only the generated `ExampleInstrumentedTest.kt`, so this means standing up instrumented testing and running it on hardware. Hardware verification is deliberately held until the telemetry phases are complete.

**What it costs to leave.** A silent regression in identity minting would be invisible to the suite and visible only as rows carrying an empty `install_id`.

**What fixing it needs.** A real instrumented harness, a device or emulator in the loop, and a test that asserts a fresh install mints an id exactly once.

**Established in.** Phase 3a spec, "Required of 3b"; restated in 3b and 3c-ii.

---

---

## ~~The truncation suffix's byte budget is guarded only by a grep~~ — RESOLVED 2026-09-16

**Closed in phase 6.** `DiagnosticEventsTest` gained
`aTruncatedMessageEndsWithTheSuffixItsBudgetWasComputedFrom`, which pins the
value actually appended to the one the budget was computed from without
hardcoding either, and `theAssembledDetailFitsTheCapForEveryAdversarialShape`,
which runs the cap against eight escape and UTF-8 shapes rather than the single
one the reserve was sized against.

Verified by mutation: appending a different suffix literal than the one measured
now fails exactly one test, which is the drift the grep was standing in for.
Setting the wrapper reserve to zero fails two. The original text follows.

---

**What.** `DiagnosticEvents.truncateWrappedMessage` reserves budget for the
truncation suffix by measuring `TelemetryRedactor.TRUNCATION_SUFFIX`'s
JSON-escaped length. Phase 3d-i gave that literal a single definition so the two
could not drift. But a reviewer simulated a drifted copy — a suffix longer than
the one the budget was computed against — and **no test failed**: the 512-byte
reserve absorbs the difference.

**Why deferred.** Nothing is wrong today, and the single definition means the two
values cannot actually diverge without someone deliberately reintroducing a
second copy. The finding is that the *test suite* would not notice if they did.
Widening 3d-i to cover it would have meant designing a budget test on a path the
phase otherwise did not touch.

**What it costs to leave.** The grep in phase 3d-i's Task 5 (`grep -rn '… truncated'
app/src/main` must return exactly one line) is the only thing standing between a
reintroduced second copy and a silently wrong budget. Greps are not run by CI.

**What fixing it needs.** A test that pins the relationship rather than the
literal: assert that a message truncated at the budget boundary, plus the suffix,
still fits inside `MAX_TEXT_BYTES` — which fails for any suffix the budget did
not account for, without hardcoding either value.

**Established in.** Phase 3d-i, Task 5 review — found by mutation, not by reading.

---

## Reporting is not gated on a published privacy policy existing

**What.** A kiosk can have a telemetry destination saved and analytics switched
on with no privacy policy URL set. Nothing stops it collecting and sending rows
in that state. Before phase 4 there was no disclosure screen either way; after
phase 4, `DisclosurePresenter.view` returns null with no policy URL, so this
kiosk also never sees the disclosure screen — it reports with no published
disclosure anywhere and no on-device signpost pointing at one.

**Why deferred.** Gating the flush on a policy URL being present was offered to
the founder and declined: an already-deployed kiosk in this state would
silently stop reporting the moment this shipped, which is a worse outcome than
the gap itself for a fleet that is already live.

**What it costs to leave.** An operator can configure a working, reporting
kiosk while skipping the field that is supposed to make that reporting legible
to donors. Nothing in the app currently tells them this is missing outside the
settings screen's existing `analyticsPolicyUrlsMissing` warning.

**What fixing it needs.** A product decision on whether to gate the flush (with
a migration path for kiosks already in this state) or add a more insistent
warning short of gating it — not a code change alone.

**Established in.** Phase 4 spec ("Global Constraints" / known gap), 2026-09-15.

---

## ~~The disclosure's "transaction identifiers never sent" claim is not provable from this repo~~ — RESOLVED 2026-11-02

**Reversed in 2.1.0** (founder decision 2026-12-24): SumUp's text is sent again, as
`sumup_message`, behind `DiagnosticEvents.INCLUDE_SUMUP_TEXT`, and the disclosure no
longer promises that SumUp transaction identifiers are never sent. The 2026-11-02
resolution below is history.

**Closed.** The three call sites send only the result `code` and a cause
from the closed `SumUpFailureCause` set (`DiagnosticEvents.classifySumUpResult`),
so a transaction code in SumUp's wording has nowhere to go. SumUp's raw message
is written to logcat only, and bench check G9 confirms it stays there. The
original text follows.

**What.** The disclosure screen states SumUp transaction identifiers are never
sent. The app's own fields never carry one — nothing here reads a transaction
code. But three call sites forward SumUp's own error `MESSAGE` string into
diagnostics verbatim (after redaction): `MainActivity.kt:781` and `:825`
(`DiagnosticEvents.sumUpFailureDetail`), and `:876` (`checkoutNoReaderDetail`,
on a payment failure). `TelemetryRedactor.scrub` only removes the affiliate
key and runs of 32+ token characters (`TOKEN_SHAPED`); a SumUp transaction
code is roughly ten characters, well under that floor. If the SDK ever embeds
one in an error string, the "never" is false.

**Why deferred.** The SumUp SDK is a closed binary, pinned deliberately (a
newer version is known to crash on reinit). Nothing in this repository can
show what strings it does or does not put in
`SumUpAPI.Response.MESSAGE` on failure, so the exposure is **inferred from
the redactor's threshold, not demonstrated against a real SDK message**.
Softening the disclosure copy to hedge this was explicitly rejected — an
absolute claim this screen makes is the one thing it must not hedge on
speculation — and widening the redactor is a telemetry behaviour change out
of scope for this phase.

**What it costs to leave.** If a future SumUp SDK version ever emits a
transaction code inside its error message text, that code would reach
diagnostics unredacted, while the disclosure screen tells the operator it
never does.

**What fixing it needs.** Capturing real SumUp failure messages from a
physical device across representative failure modes (login failure, no
reader, no-connectivity payment failure) and checking whether any of them
carries a transaction code. That would either close this out as unfounded or
turn it into a redactor change with a concrete pattern to match.

**Established in.** Phase 4 whole-branch review, 2026-09-16.

## Arabic ships with a left-to-right layout

**What.** Every screen, including the disclosure, arranges itself
left-to-right in Arabic. Text is right-aligned correctly and nothing is
clipped, but the layout mirrors the English arrangement: on
`DisclosureScreen` the QR codes sit to the right of their labels rather than
the left, which is not the convention for the script.

**Why deferred.** Founder-ruled twice, most recently on 2026-09-16 after
reviewing a screenshot of the Arabic disclosure on a device: implementing RTL
is not worth it at this stage. It is a whole-app change rather than a
per-screen one, and the app is legible in Arabic as it stands.

**What it costs to leave.** An Arabic-reading operator gets a layout that
reads as foreign, on every screen. Nothing is unreadable and no information is
lost.

**What fixing it needs.** Its own phase. Compose supports it through
`LocalLayoutDirection`, but every screen would need reviewing for hardcoded
start/end assumptions, and it wants a native reader on the result rather than
a screenshot diff.

**Established in.** Phase 4 spec, "Limitations"; re-affirmed after the phase 6
device check D5, 2026-09-16.

---

## Fitted headings can overlap when they wrap

**What.** `MaintenanceScreen` title and `pleaseWait`, and `CustomAmountScreen`
`enterAmount`, inherit `bodyLarge`'s 24sp line height while fitting font sizes
from 40–80sp. They fit on one line at 800dp today, but at system font scale
above 1 or with a longer translation, `FitWordsText` wraps between words and
the lines can overlap.

**Why it is left.** The current branch addresses the translated headings' width
fit without changing their line-height behavior; that separate layout change
needs its own review.

**Fix.** Set an explicit line height around 1.1 times the font size for those
three styles, then run a screenshot pass at font scale 1.3.

---

## The translations are machine-produced

**What.** All eight languages were produced without a native reader. A second
machine review was applied on 2026-11-30 (DE, FR, ES, IT, TR, AR), but this is
still not a native read. Phase 4's
review caught the Dutch using "gezondheidsgegevens", the GDPR term for
*medical* data, in a sentence about kiosk health, and the Arabic saying "the
next kiosk's startup" instead of "its next startup". Both were fixed; neither
was found by a test.

**Why deferred.** Accepted as adequate on 2026-09-16. This is UI copy rather
than binding text, and the document behind the privacy URL is what actually
discharges the disclosure obligation.

**What it costs to leave.** A plausible-but-wrong translation reads as
confident and correct. The two already found were both on the privacy screen,
which is where being wrong matters most.

**What fixing it needs.** A native read of the Dutch and Arabic disclosure
copy. Cheap, and worth doing before any vendor deployment into those markets.

**Established in.** Phase 4 spec, "Limitations"; re-affirmed 2026-09-16.

---

## `HttpPosterTest`'s redirect check is intermittently flaky

**What.** `aRedirectIsNotFollowedSoTheKeyNeverReachesAnotherHost` failed once
during phase 6 with `expected:<302> but was:<-1>`, then passed in isolation and
across two further full runs. A `-1` response code is what
`HttpURLConnection` reports when it never got a status line at all, so the
local server the test stands up almost certainly lost a port or a socket race
rather than the production code misbehaving.

**Why deferred.** Seen once in a long session and not reproducible on demand.
Chasing it without a reproduction means guessing at a fix and calling the
absence of a rare failure proof.

**What it costs to leave.** This is the test that proves the publishable key
is never replayed onto a redirect target — the guard
`UrlConnectionPoster` sets `instanceFollowRedirects = false` for. A test that
fails at random on that path trains whoever sees it to re-run rather than
investigate, which is exactly how a real regression there would be waved
through.

**What fixing it needs.** Running it in a loop to get a reproduction, then
either pinning the port allocation or making the assertion tolerate a
connection that never completed by failing with a clearer message. Cheap once
reproduced.

**Established in.** Phase 6, observed 2026-09-16 during the credentials-export
work.

---

## ~~The update watchdog alarm does not survive a reboot~~ — RESOLVED 2026-09-23

**Closed.** `BootReceiver` now calls `UpdateWatchdogReceiver.rearmAfterBoot`,
which re-schedules the watchdog when the install marker is still on disk. It
re-arms rather than checking at once, because the new build has not drawn its
first frame yet at boot. The delay is 120s, longer than the post-install 60s,
since a cold boot is slower and a false rollback downgrades a healthy kiosk.
If the clock at boot is behind the marker (reset by the power loss), the check
restarts from the reset clock's "now" and the stale heartbeat is dropped. The
alarm runs on elapsed time, so network time correcting the clock cannot fire
it early. The decision is `UpdateWatchdogDecision.bootRearm`, tested for the
no-marker, sane-clock and reset-clock cases; the receiver wiring itself is
not unit-testable. See "The watchdog's health check still compares wall-clock
times" for what remains. Original entry below.

**What.** `UpdateWatchdogReceiver.arm()` schedules a one-shot `AlarmManager`
alarm ~60s after an install attempt. `BootReceiver` only starts `MainActivity`
on `ACTION_BOOT_COMPLETED`; nothing re-arms the watchdog alarm. A power cut
during that 60s window — the single likeliest failure on an unattended kiosk
mid-install — loses the alarm along with the reboot, so a build that never
reaches a healthy start is never rolled back. `KEY_INSTALL_ATTEMPTED_AT` also
stays on disk in that case, since it is only cleared inside the watchdog's own
`onReceive`, so the marker survives with nothing left scheduled to read it.

**Why deferred.** Out of scope for fix-wave-1, which was limited to the
rollback heartbeat's own accuracy (CR-3). Fixing this needs `BootReceiver` to
inspect the marker and either re-arm the watchdog with the remaining delay or
run its rollback check immediately, which is a second, independent change to
a different receiver.

**What it costs to leave.** A power cut mid-install on a kiosk nobody is
watching can strand it on a build that never rolled back, with the only
recovery being an operator visiting in person.

**What fixing it needs.** `BootReceiver` reading `KEY_INSTALL_ATTEMPTED_AT`
and re-arming (or immediately invoking) the watchdog check on boot, tested
for the case where the marker is absent (ordinary boot, must not fire).

**Established in.** Fix-wave-1 (preview whole-branch review), CR-3, 2026-09-20.

---

## `BackupStore.saveCurrentApk` failures are invisible until a rollback is needed

**What.** `saveCurrentApk` wraps its entire body in `catch (e: Exception)` and
only logs. Nothing upstream checks that `backupApkFile()` actually exists (or
matches the size just recorded) before the update flow commits to installing
a new APK. If the copy silently fails — full disk, permission error, anything
`copyTo` can throw — the kiosk proceeds as if a rollback target exists.
`UpdateWatchdogReceiver.onReceive` does check `BackupStore.isBackupUsable()`,
but only at the moment a rollback is actually needed, which is the worst
possible time to discover there is nothing to roll back to. Since the copy
became atomic, a failed copy leaves the previous (older) backup in place.

**Why deferred.** Out of scope for fix-wave-1, which was limited to the
rollback heartbeat's own accuracy (CR-3). Surfacing this failure earlier is an
update-flow change (likely: refuse to proceed with an install, or at least
warn, when the pre-install backup did not verifiably succeed), not a
heartbeat-timing fix.

**What it costs to leave.** A kiosk can be one bad update away from a bricked
build with no backup to fall back on, and nothing before that point tells
anyone.

**What fixing it needs.** Have `saveCurrentApk` return (or the caller check)
whether the backup file exists and its size matches the source afterward, and
refuse or warn on the install path when it does not.

**Established in.** Fix-wave-1 (preview whole-branch review), CR-3, 2026-09-20.

---

## ~~The watchdog's health check still compares wall-clock times~~ — RESOLVED 2026-09-23

**Closed.** The install marker and the heartbeat each draw the next value
from one counter in `update_state` prefs, and a build is healthy when the
heartbeat's value is higher than the marker's. Write order replaces the
clock. `Settings.Global.BOOT_COUNT` was not used: when it is incremented
relative to `BOOT_COMPLETED` is unverified, and a late increment would fail a
healthy build after a power cut. Each value is stored bound to the wall-clock
value written with it (`UpdateWatchdogDecision.seqTag`/`seqFor`). A tag that
does not match is ignored, and the decision falls back to the wall-clock
comparison. This happens for a marker armed by a build that predates the
counter (so the first update *into* this build is still decided by the
clock), and for tags left behind after a rollback to such a build.
`RestartCheckAt` re-binds the marker's tag to its moved wall-clock value. It
keeps the old heartbeat only when both it and the marker have a valid tag,
because then the old heartbeat already sorts before the marker
(`UpdateWatchdogDecision.keepsHeartbeatOnRestart`).
The pure decision is tested; the prefs wiring is not unit-testable.

What remains: a heartbeat from the *old* process written after `arm()` (for
example, the activity is recreated during `prepareForInstall`) counts as
healthy. That was true with the wall clock too. Closing it needs the
heartbeat to name the build that wrote it. Original entry below.

**What.** `UpdateWatchdogDecision.decide` calls a build healthy when the
heartbeat's `currentTimeMillis` is at or after the install marker's. A clock
that jumps backwards between the two (a reset corrected mid-window, or a
manual change) can fail a healthy build, and one that jumps forwards can pass
a stale heartbeat. The boot re-arm handles the likeliest case, a clock reset
by the same power loss, but not a jump inside a single boot.

**What fixing it needs.** Health that does not depend on the wall clock: e.g.
record `Settings.Global.BOOT_COUNT` with the marker and the heartbeat, and
compare elapsed time within one boot.

**Established in.** Independent review of the boot re-arm, 2026-09-23.

---

## A kiosk launched with the screen off records no heartbeat

**What.** Since 1.4.0 the watchdog heartbeat and the startup SumUp login both
wait for `MainActivity`'s first drawn frame (1.3.6 wrote the heartbeat in
`onCreate`). If `BootReceiver` or `PackageReplacedReceiver` launches the app
while the screen is off (`FLAG_KEEP_SCREEN_ON` only holds while the window is
visible), no frame is drawn: a healthy update is rolled back, and the login
waits until the screen comes on.

**Why deferred.** The failure is safe: the kiosk stays on the build it had and
keeps taking donations, and the update is tried again the next night. Writing
the heartbeat before a frame would wave through a build that crashes on its
first frame, which needs a visit. `provision.ps1` sets the screen to never time
out; kiosks set up by hand before that script are assumed, not known, to do
the same.

**Established in.** 1.4.0 release review, 2026-11-02.

---

## A payment whose status SumUp can't confirm reads as a plain failure

**What.** When SumUp returns result code 15 (`transaction_status_unknown`), the
donor sees the generic "Payment failed" toast. Money may have moved, so a donor
can tap again and pay twice. Since 2.1.0 a `checkout_status_unknown` diagnostic
carries the checkout id, amount and currency, so the payment can be looked up in
SumUp's dashboard; nothing tells the donor. Same family: an activity result of OK with no data is treated as a
failure (`no_result`).

**Why it matters.** It is the one SumUp outcome where the kiosk can't say
whether money was taken. The cause is now classified correctly; it just goes
nowhere.

**Fix.** Its own donor message ("check your bank app before trying again",
eight languages). It changes behaviour, so it waits for a decision.

## A login the SDK never opens leaves the pre-login retry blocked

**What.** `loginInFlight` is set after `openLoginActivity` returns and cleared only by
the login's activity result. If the SDK ever returned without launching its login
(`authenticate()` already calls that case unknowable), the flag stays set for the life
of the activity: the startup-login retry after an outage never runs again, and the next
outage before login marks that phantom login as closed for the outage, so the next real
login result is suppressed once and the operator has to log in again.

**Why it is left.** It needs the SDK to silently not launch, which has never been seen.
Clearing the outage label when a new login starts would trade this for a late result of
the closed window going down the normal path.

**Fix, if it is ever seen.** A launch watchdog for interactive logins like the silent
one, or clear both flags when the activity regains focus with no login on top.

---

## Resolved

Items here have been closed; kept briefly so their history is findable.

- *(none yet)*

## The `onCreate` migration block is not unit-testable

`MainActivity.onCreate` carries four settings migrations inline (`:538`, `:556-576`). Three
separate defects have now been found in that block — two value-gated conditions that re-fired
on every boot and silently overwrote deliberate configuration, and a docstring elsewhere that
described its behaviour wrongly.

None of them could be caught by a test, because the logic is inline in `onCreate` and no unit
test on this project can reach it. The same argument already drove two extractions that paid
off: `SettingsBootstrap` (whose KDoc says the inline version "ran inside a 'did we have
stored settings?' branch, so on a genuinely fresh install neither bootstrap fired at all —
invisible to every test because none could reach the code") and `UpdateWatchdogDecision`.

The migration block should be extracted to a pure function over `(storedJson, Settings) ->
Settings` and tested directly, including that a deliberate `autoUpdateGraceDays = 0` and a
provisioned `longDowntimeThresholdSec` below the old floor both survive a second boot.

Not done in the review fix wave because the fix itself was small and the extraction is not.

## A dropped-rows counter is lost on the crash that drops the rows

`KioskCrashHandler` appends the crash event to the telemetry outbox while the process is
dying. If that append trips the outbox cap, the `onDropped` callback increments a dropped
counter through `PrefsStatusStore`, which writes with `apply()`. The handler's `finally`
then hands off to the previous handler, whose RuntimeInit implementation kills the process
with `Process.killProcess` — a SIGKILL, with no `QueuedWork` drain.

So `droppedCount` is lost on precisely the crash that caused the drop. Found by an
independent review of the process-death sweep, which correctly disagreed with this session's
conclusion that no further instances of the class existed.

Left unfixed deliberately: it is a diagnostic counter, not a donation or a security flag,
and the two writes that mattered — the restart counter and the APK signature-check bypass —
are now durable. Fixing it means either a synchronous commit on the dying path (which is
what the crash handler's own comment argues against, since every extra call there is one
more thing that can fail before the chain runs) or moving the counter off SharedPreferences.
Neither is worth doing for a counter; both are worth doing if anything load-bearing ever
moves onto that path.

## ~~`BackupStore.backup_apk_size` is written and never read~~ — RESOLVED 2026-09-23

**Closed.** The watchdog now asks `BackupStore.isBackupUsable()`: the backup must
be non-empty and, when a size was recorded, match it. The backup is copied
through a temp file and renamed into place, so a power cut mid-copy leaves the
old backup, not a truncated one. The recorded size is cleared before the move
and written after it, so a crash in between reads as "no size" (non-empty is
enough) rather than a stale size that rejects a good backup. Original entry below.

`BackupStore` persists `backup_apk_size` on every APK backup. Nothing in the repository
reads it. Either it should inform the "is the backup usable" check that
`UpdateWatchdogDecision` currently answers with `File.exists()` alone — a zero-length or
truncated backup passes that check today — or it should be deleted.
