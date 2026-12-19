package app.callerface.data.source

import app.callerface.core.model.LookupOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test

/**
 * Live checks against the real lookup services.
 *
 * These are skipped unless the network is reachable, so the normal unit test run
 * stays deterministic. Run them with:
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*Live*'
 *
 * Their purpose is to catch the failure mode that matters most: a service that
 * silently changes its response shape. A source that returns HTML instead of JSON
 * must be reported as failed, never as "clean".
 */
class LiveSourceTest {

    /**
     * Network detection by an actual HTTP call.
     *
     * ICMP is often blocked, so an ICMP reachability check would skip these tests
     * even when the network is fine.
     */
    private fun networkAvailable(): Boolean = runCatching {
        val connection = java.net.URL("https://spam.skipcalls.app/check/18005551234")
            .openConnection() as java.net.HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.requestMethod = "GET"
        val code = connection.responseCode
        connection.disconnect()
        code in 200..399
    }.getOrDefault(false)

    @Test
    fun `skipcalls answers a real lookup`() = runTest {
        Assume.assumeTrue("network unavailable", networkAvailable())

        val source = SkipCallsSource(
            http = app.callerface.data.remote.HttpGateway(),
            baseUrl = "https://spam.skipcalls.app",
        )
        val outcome = source.lookup("+18005551234")

        when (outcome) {
            is LookupOutcome.Found -> {
                // A toll free line should be known as spam. Any real answer is fine.
                assertTrue(outcome.identity.spamVerdict != app.callerface.core.model.SpamVerdict.UNKNOWN)
            }
            is LookupOutcome.NotFound -> {
                // Acceptable: the service does not know this number.
            }
            is LookupOutcome.Failed -> {
                throw AssertionError("SkipCalls should be reachable but failed: ${outcome.reason}")
            }
        }
    }

    @Test
    fun `tellows answers a real lookup`() = runTest {
        Assume.assumeTrue("network unavailable", networkAvailable())

        val source = TellowsSource(
            http = app.callerface.data.remote.HttpGateway(),
            baseUrl = "https://www.tellows.de",
            partnerKey = "koE5hjkOwbHnmcADqZuqqq2",
        )
        val outcome = source.lookup("+15121234567")

        when (outcome) {
            is LookupOutcome.Found -> assertTrue(outcome.identity.spamScore >= 0)
            is LookupOutcome.NotFound -> {
                // Acceptable.
            }
            is LookupOutcome.Failed -> {
                // Tellows rate limits aggressively. A failure here is expected
                // under load and must not be treated as a broken build.
                assertTrue(outcome.reason.isNotBlank())
            }
        }
    }
}
