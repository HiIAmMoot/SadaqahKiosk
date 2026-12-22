package com.sadaqah.kiosk.recovery

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class DailyMaintenanceScheduleTest {

    /** Fixed and offset-free, so the plain arithmetic below cannot be perturbed
     *  by the machine running the suite. DST is exercised separately. */
    private val utc = ZoneId.of("UTC")
    private val amsterdam = ZoneId.of("Europe/Amsterdam")

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0, sec: Int = 0, zone: ZoneId = utc): Long =
        LocalDateTime.of(y, m, d, h, min, sec).atZone(zone).toInstant().toEpochMilli()

    private fun hours(n: Long) = n * 60 * 60 * 1000

    @Test
    fun beforeTheWindowItWaitsUntilTheSameMorning() {
        assertEquals(90 * 60 * 1000L, DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 0, 30), utc))
    }

    @Test
    fun afterTheWindowItWaitsUntilTheNextMorning() {
        assertEquals(hours(23), DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 3), utc))
    }

    /**
     * The boundary the loop depends on. A zero here would let a pass that
     * finished inside the same millisecond run the whole night twice.
     */
    @Test
    fun exactlyAtTheWindowItWaitsAFullDayRatherThanZero() {
        assertEquals(hours(24), DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 2), utc))
    }

    @Test
    fun oneSecondBeforeTheWindowItWaitsOneSecond() {
        assertEquals(1000L, DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 1, 59, 59), utc))
    }

    @Test
    fun oneSecondAfterTheWindowItWaitsAlmostAFullDay() {
        assertEquals(hours(24) - 1000L, DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 2, 0, 1), utc))
    }

    @Test
    fun theWaitIsAlwaysPositiveAndNeverMoreThanADayWithoutADstShift() {
        var t = at(2026, 9, 7, 0)
        val end = at(2026, 9, 8, 0)
        while (t < end) {
            val wait = DailyMaintenanceSchedule.millisUntilNext(t, utc)
            assertTrue("wait must be > 0 at $t, was $wait", wait > 0)
            assertTrue("wait must be <= 24h at $t, was $wait", wait <= hours(24))
            t += 7 * 60 * 1000 // every 7 minutes
        }
    }

    // ── Daylight saving ──────────────────────────────────────────────────────

    /**
     * The regression this class exists to prevent, and the one an earlier
     * version of it shipped.
     *
     * `delay()` counts real elapsed time. On the autumn fall-back night the
     * *nominal* gap between 02:00 and 02:00 is 24h but the real gap is 25h, so
     * a nominal answer wakes the caller at 01:00, runs a full maintenance pass
     * — two SumUp logins and two Bluetooth power-cycles — and then runs a
     * second one an hour later at 02:00.
     *
     * 2026-10-25 is the fall-back date in Europe/Amsterdam: 03:00 CEST becomes
     * 02:00 CET. 02:00 local that morning is ambiguous, and `atZone` resolves
     * it to the earlier offset (CEST), which is the instant the loop would
     * actually have woken at.
     */
    @Test
    fun aFallBackNightWaitsTheRealTwentyFiveHoursNotANominalTwentyFour() {
        val wait = DailyMaintenanceSchedule.millisUntilNext(at(2026, 10, 25, 2, 0, 0, amsterdam), amsterdam)
        assertEquals(hours(25), wait)
    }

    /**
     * The mirror case, which is deliberately **not** symmetric with fall-back,
     * and the assertion below is the one to read carefully rather than assume.
     *
     * A spring-forward day is an hour shorter, so the instinct is 23h. But
     * 02:00 never happens that morning, and `java.time` maps the window onto
     * 03:00 — the next real moment it can open — which hands the hour straight
     * back. 2026-03-28 02:00 CET is 01:00 UTC; 2026-03-29 03:00 CEST is also
     * 01:00 UTC. Exactly 24h.
     *
     * The property that matters is not the number but that the window still
     * opens once, at the first real moment on or after 02:00, and never twice.
     */
    @Test
    fun aSpringForwardNightOpensTheWindowOnceAtTheNextRealMoment() {
        val wait = DailyMaintenanceSchedule.millisUntilNext(at(2026, 3, 28, 2, 0, 0, amsterdam), amsterdam)
        assertEquals(hours(24), wait)
    }

    /**
     * Whatever the offsets do, the wait must stay bounded and positive: a loop
     * that got 0 would spin, and one that got a negative would not delay at
     * all. 25h is the widest a single shift can make it.
     */
    @Test
    fun acrossBothDstTransitionsTheWaitStaysPositiveAndBounded() {
        for ((month, day) in listOf(3 to 28, 3 to 29, 10 to 24, 10 to 25)) {
            var t = at(2026, month, day, 0, 0, 0, amsterdam)
            val end = t + hours(24)
            while (t < end) {
                val wait = DailyMaintenanceSchedule.millisUntilNext(t, amsterdam)
                assertTrue("wait must be > 0 on $month/$day at $t, was $wait", wait > 0)
                assertTrue("wait must be <= 25h on $month/$day at $t, was $wait", wait <= hours(25))
                t += 11 * 60 * 1000 // every 11 minutes
            }
        }
    }

    // ── Per-kiosk offset ─────────────────────────────────────────────────────

    @Test
    fun theSameSeedAlwaysGivesTheSameMinute() {
        assertEquals(
            DailyMaintenanceSchedule.offsetMinutesFor("nl-fl-dronten-elhak-01"),
            DailyMaintenanceSchedule.offsetMinutesFor("nl-fl-dronten-elhak-01")
        )
    }

    @Test
    fun theMinuteIsAlwaysInsideTheSpreadWindow() {
        val seeds = (1..99).map { "nl-xx-city-name-%02d".format(it) } +
            (1..500).map { java.util.UUID.randomUUID().toString() }
        for (seed in seeds) {
            val m = DailyMaintenanceSchedule.offsetMinutesFor(seed)
            assertTrue("minute for $seed was $m", m in 0 until DailyMaintenanceSchedule.SPREAD_MINUTES)
        }
    }

    @Test
    fun kioskCodesSpreadOverMoreThanOneMinute() {
        val minutes = (1..99).map { DailyMaintenanceSchedule.offsetMinutesFor("nl-xx-city-name-%02d".format(it)) }.toSet()
        assertTrue("expected a spread, got $minutes", minutes.size > 10)
    }

    @Test
    fun aBlankSeedGivesMinuteZero() {
        assertEquals(0, DailyMaintenanceSchedule.offsetMinutesFor(""))
        assertEquals(0, DailyMaintenanceSchedule.offsetMinutesFor("   "))
    }

    @Test
    fun theKioskCodeWinsAndTheInstallIdIsTheFallback() {
        assertEquals(
            DailyMaintenanceSchedule.offsetMinutesFor("code-1"),
            DailyMaintenanceSchedule.offsetMinutesFor("code-1", "some-uuid")
        )
        assertEquals(
            DailyMaintenanceSchedule.offsetMinutesFor("some-uuid"),
            DailyMaintenanceSchedule.offsetMinutesFor("", "some-uuid")
        )
        assertEquals(0, DailyMaintenanceSchedule.offsetMinutesFor("", ""))
    }

    @Test
    fun withAnOffsetTheWindowOpensThatManyMinutesAfterTwo() {
        assertEquals(5 * 60 * 1000L, DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 2, 10), utc, 15))
    }

    @Test
    fun exactlyAtTheOffsetWindowItWaitsAFullDay() {
        assertEquals(hours(24), DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 2, 15), utc, 15))
    }

    @Test
    fun afterTheOffsetWindowTheNextOneIsTomorrowAtTheSameMinute() {
        assertEquals(
            hours(24) - 5 * 60 * 1000L,
            DailyMaintenanceSchedule.millisUntilNext(at(2026, 9, 7, 2, 20), utc, 15)
        )
    }

    /**
     * 02:15 does not exist on the spring-forward morning; java.time maps the
     * gap forward by its length, so the window opens at 03:15 CEST, which is
     * 01:15 UTC. From 02:15 CET (01:15 UTC) the day before that is 24h.
     */
    @Test
    fun anOffsetWindowInTheSpringForwardGapLandsAtQuarterPastThree() {
        val wait = DailyMaintenanceSchedule.millisUntilNext(at(2026, 3, 28, 2, 15, 0, amsterdam), amsterdam, 15)
        assertEquals(hours(24), wait)
        assertEquals(
            at(2026, 3, 29, 3, 15, 0, amsterdam),
            at(2026, 3, 28, 2, 15, 0, amsterdam) + wait
        )
    }
}
