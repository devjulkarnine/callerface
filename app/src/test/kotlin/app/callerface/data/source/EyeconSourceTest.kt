package app.callerface.data.source

import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.NameSource
import app.callerface.core.model.SpamVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Eyecon protocol.
 *
 * The checksum is the app's own `NetworkHelper` routine: for each dash separated
 * segment of the client id, add the numeric value of its first character, where
 * `a` to `f` count as 10 to 15.
 */
class EyeconSourceTest {

    private fun source() = EyeconSource(
        http = app.callerface.data.remote.HttpGateway(),
        cidProvider = { "12345678-90ab-cdef" },
    )

    @Test
    fun `the checksum sums the first character of each segment`() {
        // 1 + 9 + 12 = 22
        assertEquals("22", source().authChecksum("12345678-90ab-cdef"))
    }

    @Test
    fun `the checksum treats letters as their hex value`() {
        // a = 10
        assertEquals("10", source().authChecksum("a"))
        // f = 15
        assertEquals("15", source().authChecksum("f"))
        // A = 10 as well, the app accepts either case.
        assertEquals("10", source().authChecksum("A"))
    }

    @Test
    fun `the checksum skips empty segments`() {
        assertEquals("5", source().authChecksum("--5--"))
    }

    @Test
    fun `the checksum of an empty client id is zero`() {
        assertEquals("0", source().authChecksum(""))
    }

    @Test
    fun `a name is parsed from the json array`() {
        val body = """[{"name":"Chandler Bing","type":"","suspicious_spam":false}]"""
        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity

        assertEquals("Chandler Bing", identity.displayName)
        assertEquals(NameSource.DIRECTORY, identity.nameSource)
    }

    @Test
    fun `a bare text response is treated as a name`() {
        val identity = (source().parse("Just Some Company", "+15551234567") as LookupOutcome.Found).identity
        assertEquals("Just Some Company", identity.displayName)
    }

    @Test
    fun `spam entries are filtered out of the name list`() {
        val body = """[{"name":"spam"},{"name":"Real Name"}]"""
        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals("Real Name", identity.displayName)
    }

    @Test
    fun `a spam type raises the verdict`() {
        val body = """[{"name":"Some Seller","type":"spam"}]"""
        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SPAM, identity.spamVerdict)
    }

    @Test
    fun `suspicious spam is the stronger verdict`() {
        val body = """[{"name":"Some Seller","type":"spam","suspicious_spam":true}]"""
        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SCAM, identity.spamVerdict)
    }

    @Test
    fun `an empty body is not found`() {
        assertTrue(source().parse("", "+15551234567") is LookupOutcome.NotFound)
    }

    @Test
    fun `a list of spam only entries is not found`() {
        val body = """[{"name":"spam"}]"""
        assertTrue(source().parse(body, "+15551234567") is LookupOutcome.NotFound)
    }
}
