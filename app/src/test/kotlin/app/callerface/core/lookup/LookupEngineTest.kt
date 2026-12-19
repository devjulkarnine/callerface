package app.callerface.core.lookup

import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSource
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SourceTrust
import app.callerface.core.model.SpamVerdict
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The merge rules.
 *
 * These are the rules that decide what the user sees on the caller card, so they
 * are tested against the cases that actually go wrong in the field.
 */
class IdentityMergerTest {

    private val merger = IdentityMerger()

    @Test
    fun `a contact name beats a directory name`() {
        val merged = merger.merge(
            listOf(
                identity(name = "Directory Name", source = NameSource.DIRECTORY),
                identity(name = "Real Name", source = NameSource.CONTACT),
            ),
        )!!
        assertEquals("Real Name", merged.displayName)
        assertEquals(NameSource.CONTACT, merged.nameSource)
    }

    @Test
    fun `a directory name beats a community label`() {
        val merged = merger.merge(
            listOf(
                identity(name = "Delivery Co", source = NameSource.COMMUNITY),
                identity(name = "Pizza Express", source = NameSource.DIRECTORY),
            ),
        )!!
        assertEquals("Pizza Express", merged.displayName)
    }

    @Test
    fun `the strongest verdict wins`() {
        val merged = merger.merge(
            listOf(
                identity(verdict = SpamVerdict.SAFE),
                identity(verdict = SpamVerdict.SCAM),
                identity(verdict = SpamVerdict.SUSPICIOUS),
            ),
        )!!
        assertEquals(SpamVerdict.SCAM, merged.spamVerdict)
    }

    @Test
    fun `an unknown verdict never overrides a real one`() {
        val merged = merger.merge(
            listOf(
                identity(verdict = SpamVerdict.UNKNOWN),
                identity(verdict = SpamVerdict.SPAM),
            ),
        )!!
        assertEquals(SpamVerdict.SPAM, merged.spamVerdict)
    }

    @Test
    fun `report counts add up`() {
        val merged = merger.merge(
            listOf(
                reportOnly(3),
                reportOnly(4),
            ),
        )!!
        assertEquals(7, merged.reportCount)
    }

    @Test
    fun `a source that only reports spam is not thrown away`() {
        val merged = merger.merge(listOf(reportOnly(3)))!!
        assertEquals(3, merged.reportCount)
    }
    @Test
    fun `a photo from any source is kept`() {
        val merged = merger.merge(
            listOf(
                identity(name = "No Photo", source = NameSource.DIRECTORY),
                identity(photo = "https://cdn/photo.jpg", source = NameSource.PHOTO_ONLY),
            ),
        )!!
        assertEquals("https://cdn/photo.jpg", merged.photoUrl)
    }

    @Test
    fun `an empty list merges to null`() {
        assertNull(merger.merge(emptyList()))
    }

    @Test
    fun `identities with no information at all are ignored`() {
        val merged = merger.merge(
            listOf(
                CallerIdentity(number = "+15551234567"),
                identity(name = "Something", source = NameSource.DIRECTORY),
            ),
        )!!
        assertEquals("Something", merged.displayName)
    }

    private fun identity(
        name: String? = null,
        source: NameSource = NameSource.UNKNOWN,
        verdict: SpamVerdict = SpamVerdict.UNKNOWN,
        reports: Int = 0,
        photo: String? = null,
    ) = CallerIdentity(
        number = "+15551234567",
        displayName = name,
        nameSource = source,
        spamVerdict = verdict,
        reportCount = reports,
        photoUrl = photo,
    )

    /** A source that only reports spam counts as knowledge in its own right. */
    private fun reportOnly(reports: Int) = CallerIdentity(
        number = "+15551234567",
        reportCount = reports,
    )
}

/**
 * The engine.
 *
 * The critical property is that a source failure never turns into "this number is
 * clean", and that one source answering "not found" never erases another source's
 * name.
 */
class LookupEngineTest {

    private class FakeSource(
        override val id: LookupSourceId,
        override val trust: SourceTrust = SourceTrust.DIRECTORY,
        private val outcome: LookupOutcome,
        private val available: Boolean = true,
    ) : LookupSource {
        override val displayName: String = id.name
        var callCount = 0

        override suspend fun isAvailable(): Boolean = available

        override suspend fun lookup(number: String): LookupOutcome {
            callCount++
            return outcome
        }
    }

    @Test
    fun `a source that throws is reported as a failure, not a crash`() = runTest {
        val engine = LookupEngine(
            sources = listOf(
                object : LookupSource {
                    override val id = LookupSourceId.SKIPCALLS
                    override val displayName = "Boom"
                    override val trust = SourceTrust.DIRECTORY
                    override suspend fun lookup(number: String): LookupOutcome =
                        throw IllegalStateException("boom")
                },
            ),
            merger = IdentityMerger(),
            health = SourceHealthMonitor(),
        )

        val outcome = engine.lookup("+15551234567")
        assertTrue(outcome is LookupOutcome.Failed)
    }

    @Test
    fun `a name from one source survives another source saying not found`() = runTest {
        val engine = LookupEngine(
            sources = listOf(
                FakeSource(
                    LookupSourceId.TELLOWS,
                    outcome = LookupOutcome.Found(
                        CallerIdentity(
                            number = "+15551234567",
                            displayName = "Pizza Express",
                            nameSource = NameSource.DIRECTORY,
                        ),
                    ),
                ),
                FakeSource(
                    LookupSourceId.SKIPCALLS,
                    outcome = LookupOutcome.NotFound,
                ),
            ),
            merger = IdentityMerger(),
            health = SourceHealthMonitor(),
        )

        val outcome = engine.lookup("+15551234567")
        assertTrue(outcome is LookupOutcome.Found)
        assertEquals("Pizza Express", (outcome as LookupOutcome.Found).identity.displayName)
    }

    @Test
    fun `an unavailable source is never called`() = runTest {
        val unavailable = FakeSource(
            LookupSourceId.ME,
            outcome = LookupOutcome.Found(
                CallerIdentity(number = "+15551234567", displayName = "Nope"),
            ),
            available = false,
        )

        val engine = LookupEngine(
            sources = listOf(unavailable),
            merger = IdentityMerger(),
            health = SourceHealthMonitor(),
        )

        engine.lookup("+15551234567")
        assertEquals(0, unavailable.callCount)
    }

    @Test
    fun `when every source fails the outcome is a failure, not not found`() = runTest {
        val engine = LookupEngine(
            sources = listOf(
                FakeSource(LookupSourceId.SKIPCALLS, outcome = LookupOutcome.Failed("dead")),
                FakeSource(LookupSourceId.TELLOWS, outcome = LookupOutcome.Failed("banned")),
            ),
            merger = IdentityMerger(),
            health = SourceHealthMonitor(),
        )

        val outcome = engine.lookup("+15551234567")
        assertTrue(outcome is LookupOutcome.Failed)
    }

    @Test
    fun `when every source says not found the outcome is not found`() = runTest {
        val engine = LookupEngine(
            sources = listOf(
                FakeSource(LookupSourceId.SKIPCALLS, outcome = LookupOutcome.NotFound),
                FakeSource(LookupSourceId.TELLOWS, outcome = LookupOutcome.NotFound),
            ),
            merger = IdentityMerger(),
            health = SourceHealthMonitor(),
        )

        val outcome = engine.lookup("+15551234567")
        assertTrue(outcome is LookupOutcome.NotFound)
    }

    @Test
    fun `an empty number short circuits`() = runTest {
        val engine = LookupEngine(
            sources = emptyList(),
            merger = IdentityMerger(),
            health = SourceHealthMonitor(),
        )
        assertTrue(engine.lookup("") is LookupOutcome.NotFound)
    }
}

/**
 * The circuit breaker.
 *
 * A free service that starts failing must be skipped, not retried on every call.
 */
class SourceHealthMonitorTest {

    @Test
    fun `a healthy source is always queried`() = runTest {
        val monitor = SourceHealthMonitor()
        assertTrue(monitor.shouldQuery(LookupSourceId.SKIPCALLS, 1000L))
    }

    @Test
    fun `a source trips after the failure threshold`() = runTest {
        val monitor = SourceHealthMonitor()
        monitor.failureThreshold = 3
        val now = 1_000_000L

        monitor.recordFailure(LookupSourceId.SKIPCALLS, now, "dead")
        monitor.recordFailure(LookupSourceId.SKIPCALLS, now, "dead")
        assertTrue(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now))

        monitor.recordFailure(LookupSourceId.SKIPCALLS, now, "dead")
        assertFalse("the circuit must be open", monitor.shouldQuery(LookupSourceId.SKIPCALLS, now))
    }

    @Test
    fun `a success closes the circuit`() = runTest {
        val monitor = SourceHealthMonitor()
        monitor.failureThreshold = 1
        val now = 1_000_000L

        monitor.recordFailure(LookupSourceId.SKIPCALLS, now, "dead")
        assertFalse(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now))

        monitor.recordSuccess(LookupSourceId.SKIPCALLS, now)
        assertTrue(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now))
    }

    @Test
    fun `a probe is allowed after the cooldown`() = runTest {
        val monitor = SourceHealthMonitor()
        monitor.failureThreshold = 1
        monitor.cooldownMillis = 10_000L
        val now = 1_000_000L

        monitor.recordFailure(LookupSourceId.SKIPCALLS, now, "dead")
        assertFalse(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now))
        assertFalse(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now + 5_000L))

        // After the cooldown exactly one probe is allowed.
        assertTrue(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now + 11_000L))
        assertFalse(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now + 11_000L))
    }

    @Test
    fun `a reset clears the trip`() = runTest {
        val monitor = SourceHealthMonitor()
        monitor.failureThreshold = 1
        val now = 1_000_000L

        monitor.recordFailure(LookupSourceId.SKIPCALLS, now, "dead")
        assertFalse(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now))

        monitor.reset(LookupSourceId.SKIPCALLS)
        assertTrue(monitor.shouldQuery(LookupSourceId.SKIPCALLS, now))
    }
}
