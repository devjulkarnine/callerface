package app.callerface.data.source

import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.SpamVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The SkipCalls parser.
 *
 * The `is_spam` marker is what tells a real answer apart from a parking page or a
 * login wall served with HTTP 200. Reading "no match" as "clean" is how a dead
 * source starts telling users every caller is safe, so that case is tested hard.
 */
class SkipCallsSourceTest {

    private fun source() = SkipCallsSource(
        http = app.callerface.data.remote.HttpGateway(),
        baseUrl = "https://spam.skipcalls.app",
    )

    @Test
    fun `a scam verdict is parsed`() {
        val outcome = source().parse(
            """{"number":"8005551234","is_spam":true,"response_time_ms":0,"status_code":110,"status_description":"scam"}""",
            "+18005551234",
        )
        val identity = (outcome as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SCAM, identity.spamVerdict)
        assertEquals("scam", identity.category)
        assertEquals(110, identity.spamScore)
    }

    @Test
    fun `an advertising verdict is parsed`() {
        val outcome = source().parse(
            """{"number":"5551234567","is_spam":true,"status_code":120,"status_description":"adv"}""",
            "+15551234567",
        )
        val identity = (outcome as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SPAM, identity.spamVerdict)
    }

    @Test
    fun `a clean number is safe`() {
        val outcome = source().parse(
            """{"number":"447700900000","is_spam":false,"response_time_ms":0}""",
            "+447700900000",
        )
        val identity = (outcome as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SAFE, identity.spamVerdict)
    }

    @Test
    fun `a body without the spam marker is a failure, never clean`() {
        val outcome = source().parse("<html><body>Login required</body></html>", "+14155552671")
        assertTrue(outcome is LookupOutcome.Failed)
    }

    @Test
    fun `malformed json is a failure`() {
        val outcome = source().parse("not json at all", "+14155552671")
        assertTrue(outcome is LookupOutcome.Failed)
    }
}
