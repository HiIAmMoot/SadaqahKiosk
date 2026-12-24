package com.sadaqah.kiosk.telemetry

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sadaqah.kiosk.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SumUpDiagnosticsTest {

    private val context = SumUpContext(
        sdkLoggedIn = true,
        readerConnected = false,
        btOn = true,
        netValidated = true,
        appPhase = "maintenance:Reinitializing",
        sinceLoginS = 90,
        sincePrepareS = 30,
        sinceBtCycleS = 20,
        sinceScreensaverS = 10,
        uptimeS = 500,
        restartCount = 2,
        resultExtras = listOf("sumup:message", "sumup:result-code")
    )

    private fun parse(json: String): JsonObject = JsonParser.parseString(json).asJsonObject

    @Test
    fun theContextIsAFixedSetOfFields() {
        val fields = DiagnosticEvents.sumUpContext(context, "Card reader not found")
        assertEquals(
            setOf(
                "sdk_logged_in", "reader_connected", "bt_on", "net_validated", "app_phase",
                "since_login_s", "since_prepare_s", "since_bt_cycle_s", "since_screensaver_s",
                "uptime_s", "restart_count", "result_extras", "msg_phrase", "msg_len", "msg_script"
            ),
            fields.keySet()
        )
        assertEquals("reader_not_found", fields["msg_phrase"].asString)
        assertEquals(21, fields["msg_len"].asInt)
        assertEquals("latin", fields["msg_script"].asString)
        assertEquals(2, fields["result_extras"].asJsonArray.size())
    }

    @Test
    fun theContextNeverCarriesTheMessageItself() {
        val fields = DiagnosticEvents.sumUpContext(context, "declined TXN-48213 zzz")
        assertFalse(fields.toString().contains("TXN-48213"))
        assertFalse(fields.toString().contains("zzz"))
    }

    @Test
    fun whatCouldNotBeReadIsLeftOut() {
        val fields = DiagnosticEvents.sumUpContext(SumUpContext(), message = null)
        assertEquals(emptySet<String>(), fields.keySet())
    }

    @Test
    fun theScriptOfAMessageIsNamedFromItsLetters() {
        fun script(text: String) = DiagnosticEvents.sumUpContext(SumUpContext(), text)["msg_script"].asString
        assertEquals("arabic", script("فشلت المعاملة 12"))
        assertEquals("cyrillic", script("Ошибка транзакции"))
        assertEquals("other", script("123 !"))
        assertEquals("other", script("交易失败"))
    }

    @Test
    fun anUnknownWordingIsOther() {
        val fields = DiagnosticEvents.sumUpContext(SumUpContext(), "Something new happened")
        assertEquals("other", fields["msg_phrase"].asString)
    }

    @Test
    fun sumUpsTextIsAddedCleanedAndCapped() {
        val message = "first\tline\nsecond " + "é ".repeat(300)
        val detail = parse(DiagnosticEvents.withSumUp("""{"code":3}""", context, message, affiliateKey = null))

        val text = detail["sumup_message"].asString
        assertTrue(text.startsWith("first line second é"))
        assertTrue(text.codePointCount(0, text.length) <= 300)
        assertTrue(text.none { it.isISOControl() })
        assertEquals(3, detail["code"].asInt)
        assertEquals("maintenance:Reinitializing", detail["app_phase"].asString)
    }

    @Test
    fun theAffiliateKeyIsBlankedBeforeTheTextIsKept() {
        val detail = parse(
            DiagnosticEvents.withSumUp("{}", SumUpContext(), "bad key sup_afk_abc123", "sup_afk_abc123")
        )
        assertEquals("bad key [redacted]", detail["sumup_message"].asString)
    }

    @Test
    fun noMessageMeansNoTextField() {
        val detail = parse(DiagnosticEvents.withSumUp("{}", SumUpContext(), "  ", affiliateKey = null))
        assertNull(detail["sumup_message"])
    }

    @Test
    fun theAppPhaseNamesWhatIsOnTheScreen() {
        assertEquals("checkout", DiagnosticEvents.appPhase(true, "NetworkOutage", true, true))
        assertEquals("maintenance:NetworkOutage", DiagnosticEvents.appPhase(false, "NetworkOutage", true, true))
        assertEquals("settings", DiagnosticEvents.appPhase(false, null, true, true))
        assertEquals("screensaver", DiagnosticEvents.appPhase(false, null, false, true))
        assertEquals("grid", DiagnosticEvents.appPhase(false, null, false, false))
    }

    @Test
    fun aLoginResultSaysHowItWasAskedFor() {
        val detail = parse(
            DiagnosticEvents.loginDetail(
                sdkCode = 11, silent = true, trigger = LoginTrigger.NIGHTLY_RESTART,
                sinceFreshLoginS = 3600, durationMs = 250, closedBy = null
            )
        )
        assertEquals(11, detail["sdk_code"].asInt)
        assertTrue(detail["silent"].asBoolean)
        assertEquals("nightly_restart", detail["trigger"].asString)
        assertEquals(3600, detail["since_last_fresh_login_s"].asInt)
        assertEquals(250, detail["duration_ms"].asInt)
        assertNull(detail["closed_by"])
    }

    @Test
    fun loginResultsAreReportedOncePerTriggerPerTenMinutes() {
        val limiter = LoginReportLimiter()
        assertTrue(limiter.allow(LoginTrigger.BACKOFF, nowMs = 0))
        assertFalse(limiter.allow(LoginTrigger.BACKOFF, nowMs = 599_999))
        assertTrue(limiter.allow(LoginTrigger.MANUAL, nowMs = 599_999))
        assertTrue(limiter.allow(LoginTrigger.BACKOFF, nowMs = 600_000))
    }

    @Test
    fun aSessionRestartSaysWhyAndHowOldTheSessionWas() {
        val detail = parse(DiagnosticEvents.sessionRestartDetail("session_lost", context))
        assertEquals("session_lost", detail["reason"].asString)
        assertEquals(90, detail["session_age_s"].asInt)
        assertEquals("maintenance:Reinitializing", detail["app_phase"].asString)
    }

    @Test
    fun theSecondsSinceATimeAreUnknownWhenItNeverHappened() {
        assertNull(DiagnosticEvents.secondsSince(0L, nowMs = 5_000))
        assertEquals(4L, DiagnosticEvents.secondsSince(1_000L, nowMs = 5_000))
    }

    @Test
    fun aDonorCancellingIsInfoAndEveryOtherFailedCheckoutIsAWarning() {
        fun severity(code: Int, message: String?) =
            DiagnosticEvents.checkoutSeverity(code, DiagnosticEvents.classifySumUpResult(code, message))
        assertEquals(DiagnosticSeverity.INFO, severity(2, "Transaction cancelled"))
        assertEquals(DiagnosticSeverity.WARN, severity(2, "Transaction failed"))
        assertEquals(DiagnosticSeverity.WARN, severity(6, "Transaction cancelled"))
    }

    @Test
    fun theGivenSeverityIsTheOneSent() {
        val result = DiagnosticEvents.forKind(
            settings = Settings(analyticsEnabled = true),
            appVersion = "2.1.0",
            kind = DiagnosticKind.CHECKOUT_FAILED,
            occurredAtMs = 0L,
            severity = DiagnosticSeverity.INFO
        ) as DiagnosticEventResult.Report
        val row = parse(result.event.payloadJson())
        assertEquals("checkout_failed", row["kind"].asString)
        assertEquals("info", row["severity"].asString)
    }

    @Test
    fun atMostTwentyFailedCheckoutsAreReportedAnHour() {
        val limiter = CheckoutReportLimiter()
        repeat(20) { assertTrue(limiter.allow(it * 1_000L)) }
        assertFalse(limiter.allow(20_000L))
        assertFalse(limiter.allow(60 * 60_000L - 1))
        // The first one has left the hour.
        assertTrue(limiter.allow(60 * 60_000L))
        assertFalse(limiter.allow(60 * 60_000L + 1))
    }

    @Test
    fun anExpiredSessionIsReportedOncePerThirtyMinutes() {
        val limiter = SessionExpiredReportLimiter()
        assertTrue(limiter.allow(nowMs = 0))
        assertFalse(limiter.allow(nowMs = 30 * 60_000L - 1))
        assertTrue(limiter.allow(nowMs = 30 * 60_000L))
        assertFalse(limiter.allow(nowMs = 30 * 60_000L + 1))
    }
}
