package app.callerface.data.source

import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.SpamVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Truecaller protocol.
 *
 * The request shape was reconstructed from the shipped app's search client:
 * `q` carries the number with a leading `+`, `type=2` is caller ID, and
 * `encoding=json` is added by the app's auth interceptor. The response is a
 * `ContactDto` list under `data`.
 */
class TruecallerSourceTest {

    private fun source() = TruecallerSource(
        http = app.callerface.data.remote.HttpGateway(),
        tokenProvider = { "installation-id" },
        regionProvider = { "US" },
    )

    @Test
    fun `a name and carrier are parsed from the contact dto`() {
        val body = """
            {"data":[{
              "name":"Tasif",
              "phones":[{"e164Format":"+8801632027018","carrier":"Grameenphone","spamScore":0}],
              "electedTags":[{"name":"business"}]
            }]}
        """.trimIndent()

        val identity = (source().parse(body, "+8801632027018") as LookupOutcome.Found).identity

        assertEquals("Tasif", identity.displayName)
        assertEquals("Grameenphone", identity.carrier)
        assertEquals("business", identity.category)
    }

    @Test
    fun `a spam score produces a spam verdict`() {
        val body = """
            {"data":[{"name":"Spammy","phones":[{"spamScore":5,"spamType":"ads"}]}]}
        """.trimIndent()

        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SCAM, identity.spamVerdict)
        assertEquals(5, identity.spamScore)
        assertEquals("ads", identity.category)
    }

    @Test
    fun `the fraud flag is the strongest signal`() {
        val body = """{"data":[{"name":"Risky","isFraud":true,"phones":[]}]}"""
        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SCAM, identity.spamVerdict)
    }

    @Test
    fun `a rejected token is a failure, not an empty result`() {
        val body = """{"status":40101,"message":"Invalid credentials"}"""
        val outcome = source().parse(body, "+15551234567")
        assertTrue(outcome is LookupOutcome.Failed)
    }

    @Test
    fun `an empty data array is not found`() {
        assertTrue(source().parse("""{"data":[]}""", "+15551234567") is LookupOutcome.NotFound)
    }

    @Test
    fun `a contact with nothing known is not found`() {
        val body = """{"data":[{"phones":[]}]}"""
        assertTrue(source().parse(body, "+15551234567") is LookupOutcome.NotFound)
    }

    @Test
    fun `a bare array response is accepted`() {
        val body = """[{"name":"Direct","phones":[]}]"""
        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals("Direct", identity.displayName)
    }
}
