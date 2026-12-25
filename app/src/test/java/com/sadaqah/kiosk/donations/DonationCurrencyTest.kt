package com.sadaqah.kiosk.donations

import com.sadaqah.kiosk.donations.DonationStats.Timeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.math.BigDecimal

class DonationCurrencyTest {

    @get:Rule val temp = TemporaryFolder()

    private val now = 1_700_000_000_000L

    private fun entry(amount: String, currency: String?, ago: Long = 1000L) =
        DonationHistory.Entry(now - ago, BigDecimal(amount), currency)

    @Test
    fun aDonationKeepsTheCurrencyItWasMadeIn() {
        val history = DonationHistory(temp.newFolder())
        history.append(BigDecimal("5.00"), "GBP", now)
        assertEquals(listOf(DonationHistory.Entry(now, BigDecimal("5.00"), "GBP")), history.readAll())
    }

    @Test
    fun linesWrittenBeforeCurrencyWasStoredStillLoad() {
        val dir = temp.newFolder()
        File(dir, "donations").mkdirs()
        File(dir, "donations/donations.2023.jsonl")
            .writeText("""{"t":$now,"a":"5.00"}""" + "\n")
        val history = DonationHistory(dir)

        history.append(BigDecimal("2.00"), "EUR", now + 1)
        val entries = history.readAll()

        assertEquals(2, entries.size)
        assertNull(entries[0].currency)
        assertEquals("EUR", entries[1].currency)
    }

    @Test
    fun anExplicitNullCurrencyReadsLikeAMissingOne() {
        val dir = temp.newFolder()
        File(dir, "donations").mkdirs()
        File(dir, "donations/donations.2023.jsonl")
            .writeText("""{"t":$now,"a":"5.00","c":null}""" + "\n")

        val entries = DonationHistory(dir, legacyCurrency = { "GBP" }).readAll()

        assertEquals(listOf("GBP"), entries.map { it.currency })
    }

    /** No kiosk has changed currency before this, so old lines are in the one configured
     *  when the app was upgraded, whatever is configured now. */
    @Test
    fun linesWithoutACurrencyReadAsTheOneStampedAtTheUpgrade() {
        val dir = temp.newFolder()
        File(dir, "donations").mkdirs()
        File(dir, "donations/donations.2023.jsonl")
            .writeText("""{"t":$now,"a":"5.00"}""" + "\n")
        var stamp: String? = "GBP"
        val history = DonationHistory(dir, legacyCurrency = { stamp })

        history.append(BigDecimal("2.00"), "EUR", now + 1)
        assertEquals(listOf("GBP", "EUR"), history.readAll().map { it.currency })
        assertEquals(listOf("GBP", "EUR"), history.readSince(now).map { it.currency })
        val rows = DonationCsvExporter.csv(history.readAll()).trim().lines()
        assertEquals("GBP", rows[1].split(",")[2])

        stamp = null
        assertNull(history.readAll().first().currency)
    }

    @Test
    fun totalsAreKeptApartPerCurrencyWithTheCurrentOneFirstAndUnknownLast() {
        val entries = listOf(entry("1", null), entry("2", "GBP"), entry("3", "EUR"), entry("4", "EUR"))
        val totals = DonationStats.summariseByCurrency(entries, Timeframe.ALL_TIME, "EUR", 0L, now)
        assertEquals(listOf("EUR", "GBP", null), totals.map { it.currency })
        assertEquals(listOf("7", "2", "1"), totals.map { it.summary.total.toPlainString() })
    }

    @Test
    fun anEmptyWindowShowsZeroInTheCurrentCurrency() {
        val totals = DonationStats.summariseByCurrency(emptyList(), Timeframe.TODAY, "GBP", 0L, now)
        assertEquals(listOf("GBP"), totals.map { it.currency })
        assertEquals(0, totals.single().summary.count)
    }

    @Test
    fun theSameAmountInTwoCurrenciesIsTwoRows() {
        val rows = DonationStats.frequencyTable(
            listOf(entry("5", "EUR"), entry("5", "GBP")), Timeframe.ALL_TIME, 0L, now
        )
        assertEquals(setOf("EUR", "GBP"), rows.map { it.currency }.toSet())
        assertEquals(listOf(1, 1), rows.map { it.count })
    }

    @Test
    fun theChartLeavesOutOtherCurrencies() {
        val entries = listOf(entry("1", null), entry("2", "GBP"), entry("3", "EUR"))
        assertEquals(listOf(null, "EUR"), DonationStats.chartEntries(entries, "EUR").map { it.currency })
    }

    @Test
    fun theCsvNamesEachRowsOwnCurrency() {
        val rows = DonationCsvExporter.csv(listOf(entry("1", null), entry("2", "GBP")))
            .trim().lines()
        assertEquals("timestamp,amount,currency", rows[0])
        assertEquals(listOf("1", "unknown"), rows[1].split(",").drop(1))
        assertEquals(listOf("2", "GBP"), rows[2].split(",").drop(1))
    }
}
