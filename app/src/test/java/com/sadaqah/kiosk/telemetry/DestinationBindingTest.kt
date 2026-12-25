package com.sadaqah.kiosk.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DestinationBindingTest {

    @get:Rule val temp = TemporaryFolder()

    private val credentials = TelemetryCredentials(InMemorySecretStore())
    private val statusStore = InMemoryStatusStore()
    private var bound: String? = null
    private var activated = false

    private val outbox by lazy { TelemetryOutbox(temp.newFile()) }
    private val binding by lazy {
        DestinationBinding(
            credentials, outbox, statusStore,
            readBound = { bound },
            writeBound = { bound = it },
            clearActivation = { activated = false }
        )
    }

    /** A kiosk that reports to project a, with one row waiting. */
    private fun activatedKiosk() {
        binding.save("https://a.supabase.co", "key-a")
        activated = true
        outbox.append("d1", TelemetryTables.DONATIONS, """{"id":"d1"}""")
        statusStore.write(TelemetryStatus(lastSuccessMs = 5L))
    }

    @Test
    fun savingTheSameDestinationKeepsActivationAndQueue() {
        activatedKiosk()
        binding.save("https://a.supabase.co/", "key-a")
        assertTrue(activated)
        assertEquals(1, outbox.size())
        assertEquals(5L, statusStore.read().lastSuccessMs)
    }

    @Test
    fun aDifferentProjectClearsActivationAndTheOldQueue() {
        activatedKiosk()
        binding.save("https://b.supabase.co", "key-b")
        assertEquals(false, activated)
        assertEquals(0, outbox.size())
        assertEquals(0L, statusStore.read().lastSuccessMs)
        assertEquals(DestinationBinding.identity(TelemetryConfig("https://b.supabase.co", "key-b")), bound)
    }

    @Test
    fun aNewKeyOnTheSameProjectNeedsATestButKeepsTheQueue() {
        activatedKiosk()
        binding.save("https://a.supabase.co", "key-a2")
        assertEquals(false, activated)
        assertEquals(1, outbox.size())
    }

    @Test
    fun aNewKeyKeepsTheLossCountAndForgetsOnlyTheFailures() {
        activatedKiosk()
        statusStore.write(
            TelemetryStatus(
                lastSuccessMs = 5L,
                droppedCount = 4,
                lastError = "HTTP 401",
                consecutiveFailuresByTable = mapOf(TelemetryTables.DONATIONS to 3),
                backoffUntilMsByTable = mapOf(TelemetryTables.DONATIONS to 99L)
            )
        )

        binding.save("https://a.supabase.co", "key-a2")

        assertEquals(TelemetryStatus(lastSuccessMs = 5L, droppedCount = 4), statusStore.read())
    }

    @Test
    fun anUpgradedKioskKeepsItsActivationWhenItsDestinationIsSavedAgain() {
        credentials.save("https://a.supabase.co", "key-a")
        activated = true

        binding.adopt()
        binding.save("https://a.supabase.co", "key-a")

        assertTrue(activated)
    }

    @Test
    fun aRejectedSaveChangesNothing() {
        activatedKiosk()
        val before = bound
        binding.save("http://b.supabase.co", "key-b")
        assertTrue(activated)
        assertEquals(before, bound)
        assertEquals(1, outbox.size())
    }

    @Test
    fun activationWithNoKnownDestinationDoesNotCarryOverToANewOne() {
        activated = true
        binding.save("https://b.supabase.co", "key-b")
        assertEquals(false, activated)
    }

    @Test
    fun nothingIsBoundWithoutADestination() {
        binding.adopt()
        assertNull(bound)
    }

    @Test
    fun aSuccessfulTestBindsTheCredentialsNowLoaded() {
        activatedKiosk()
        // A save that stored the new credentials and then failed.
        credentials.save("https://b.supabase.co", "key-b")

        binding.confirm(TelemetryConfig("https://b.supabase.co", "key-b"))

        assertEquals(DestinationBinding.identity(TelemetryConfig("https://b.supabase.co", "key-b")), bound)
        assertEquals("the other project's rows must not follow", 0, outbox.size())
    }

    @Test
    fun aTestOfCredentialsSinceReplacedBindsNothing() {
        activatedKiosk()
        val before = bound
        binding.confirm(TelemetryConfig("https://b.supabase.co", "key-b"))
        assertEquals(before, bound)
        assertEquals(1, outbox.size())
    }

    @Test
    fun aSaveThatFailsHalfWayDropsTheActivation() {
        activatedKiosk()
        val failing = object : TelemetryStatusStore {
            override fun read() = TelemetryStatus()
            override fun write(status: TelemetryStatus) = throw IllegalStateException("disk full")
        }
        val halfway = DestinationBinding(
            credentials, outbox, failing,
            readBound = { bound }, writeBound = { bound = it }, clearActivation = { activated = false }
        )

        assertThrows(IllegalStateException::class.java) { halfway.save("https://b.supabase.co", "key-b") }

        assertEquals(false, activated)
    }

    @Test
    fun theIdentityHoldsNeitherUrlNorKey() {
        val id = DestinationBinding.identity(TelemetryConfig("https://a.supabase.co", "key-a"))
        assertTrue(id.matches(Regex("[0-9a-f]{64}:[0-9a-f]{64}")))
    }
}
