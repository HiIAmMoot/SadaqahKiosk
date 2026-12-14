package com.sadaqah.kiosk.telemetry

import com.google.gson.JsonParser
import com.sadaqah.kiosk.model.Settings
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class KioskNameReporterTest {

    private val enabled = Settings(
        analyticsEnabled = true,
        kioskCode = "nl-gld-arnhem-nour_al_houda-01",
        installId = "11111111-2222-3333-4444-555555555555",
        kioskName = "Ingang"
    )
    private val sink = mutableListOf<TelemetryEvent.Diagnostic>()
    private lateinit var reporter: KioskNameReporter

    @Before fun setUp() {
        sink.clear()
        reporter = KioskNameReporter()
    }

    private fun KioskNameReporter.r(s: Settings?, force: Boolean = false) =
        report(s, "2.0.1", 1_700_000_000_000L, null, force, { sink += it })

    private fun nameOf(e: TelemetryEvent.Diagnostic) =
        JsonParser.parseString(e.payloadJson()).asJsonObject["detail"].asJsonObject["name"].asString

    @Test fun analyticsOffNeverAppendsEvenWhenForced() {
        val off = enabled.copy(analyticsEnabled = false)
        assertFalse(reporter.r(off)); assertFalse(reporter.r(off, force = true)); assertFalse(reporter.r(null, force = true))
        assertTrue(sink.isEmpty())
    }

    @Test fun theFirstReportOfAProcessIsQueued() { assertTrue(reporter.r(enabled)); assertEquals(1, sink.size) }

    @Test fun anUnchangedNameIsQueuedOncePerProcess() {
        repeat(10) { reporter.r(enabled) }
        assertEquals(1, sink.size)
    }

    @Test fun aChangedNameIsQueuedAgain() {
        reporter.r(enabled); reporter.r(enabled.copy(kioskName = "Hoofdzaal", kioskNameFromImport = true))
        assertEquals(listOf("Ingang", "Hoofdzaal"), sink.map { nameOf(it) })
    }

    @Test fun whitespaceOnlyChangesAreNotANewName() {
        reporter.r(enabled); reporter.r(enabled.copy(kioskName = " Ingang  "))
        assertEquals(1, sink.size)
    }

    @Test fun aChangedKioskCodeResendsTheSameName() {
        reporter.r(enabled); reporter.r(enabled.copy(kioskCode = "nl-gld-arnhem-nour_al_houda-02"))
        assertEquals(2, sink.size)
    }

    @Test fun aChangedInstallIdResendsTheSameName() {
        reporter.r(enabled)
        assertTrue(reporter.r(enabled.copy(installId = "99999999-8888-7777-6666-555555555555")))
        assertEquals(2, sink.size)
    }

    @Test fun forceResendsAnUnchangedName() {
        reporter.r(enabled); assertTrue(reporter.r(enabled, force = true)); assertEquals(2, sink.size)
    }

    @Test fun forgetMakesTheNextReportQueueAgain() {
        reporter.r(enabled); reporter.forget(); reporter.r(enabled); assertEquals(2, sink.size)
    }

    @Test fun aNameSavedWhileOffIsQueuedOnceAnalyticsIsOn() {
        reporter.r(enabled.copy(analyticsEnabled = false))
        assertTrue(reporter.r(enabled)); assertEquals(1, sink.size)
    }

    @Test fun aFailedAppendIsNotRememberedAndDoesNotThrow() {
        var errors = 0
        assertFalse(reporter.report(enabled, "2.0.1", 1L, null, false, { error("disk full") }, { errors++ }))
        assertEquals(1, errors)
        assertTrue(reporter.r(enabled)); assertEquals(1, sink.size)
    }

    @Test fun cancellationIsRethrown() {
        assertThrows(CancellationException::class.java) {
            reporter.report(enabled, "2.0.1", 1L, null, false, { throw CancellationException("x") })
        }
    }
}
