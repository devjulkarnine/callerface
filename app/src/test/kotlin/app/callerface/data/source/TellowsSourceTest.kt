package app.callerface.data.source

import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.SpamVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Tellows parser.
 *
 * The important cases are the business lookup, which returns a name, a category and
 * an address, and the anti-scraping banner, which must trip the ban flag rather
 * than be parsed as an empty answer.
 */
class TellowsSourceTest {

    private fun source() = TellowsSource(
        http = app.callerface.data.remote.HttpGateway(),
        baseUrl = "https://www.tellows.de",
        partnerKey = "test-key",
    )

    @Test
    fun `a business number yields a name and a category`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <tellows>
              <number>+4915121234567</number>
              <score>2</score>
              <searches>1</searches>
              <comments>0</comments>
              <location>T-Mobile</location>
              <country>Deutschland</country>
              <numberDetails>
                <name>orderbird's dinner</name>
                <category>Restaurant</category>
                <street>Ritterstraße 12</street>
                <zipcode>13597</zipcode>
                <city>Berlin</city>
                <isCompany>1</isCompany>
              </numberDetails>
              <commentList/>
            </tellows>
        """.trimIndent()

        val outcome = source().parse(xml, "+4915121234567")
        val identity = (outcome as LookupOutcome.Found).identity

        assertEquals("orderbird's dinner", identity.displayName)
        assertEquals("Restaurant", identity.category)
        assertEquals("T-Mobile", identity.carrier)
        assertEquals(SpamVerdict.SAFE, identity.spamVerdict)
        assertTrue(identity.isVerified)
    }

    @Test
    fun `a high score becomes a scam verdict`() {
        val xml = "<tellows><score>9</score><location>Spam Inc</location></tellows>"
        val identity = (source().parse(xml, "+15551234567") as LookupOutcome.Found).identity
        assertEquals(SpamVerdict.SCAM, identity.spamVerdict)
    }

    @Test
    fun `the anti scraping banner trips the ban flag`() {
        val banner = "This site has been banned from crawling tellows projects " +
            "and violating copyright laws. Please visit www.tellows.de"
        val source = source()
        val outcome = source.parse(banner, "+15551234567")

        assertTrue(outcome is LookupOutcome.Failed)
        assertTrue("the source must report itself as banned", source.banned)
    }

    @Test
    fun `a body without a score is not found`() {
        val outcome = source().parse("<tellows></tellows>", "+15551234567")
        assertTrue(outcome is LookupOutcome.NotFound)
    }

    @Test
    fun `the location line is built from country and carrier`() {
        val xml = "<tellows><score>3</score><location>Airtel</location><country>India</country></tellows>"
        val identity = (source().parse(xml, "+919876543210") as LookupOutcome.Found).identity
        assertNotNull(identity.location)
        assertTrue(identity.location!!.contains("India"))
    }
}
