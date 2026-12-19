package app.callerface.data.source

import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.NameSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Me parser.
 *
 * This is the source that supplies a name and a photo in one call, so the shape of
 * the response matters: a registered user has a `user` object with a profile
 * picture, an unknown number has none.
 */
class MeSourceTest {

    private fun source() = MeSource(
        http = app.callerface.data.remote.HttpGateway(),
        baseUrl = "https://app.mobile.me.app",
        tokenProvider = { "token" },
    )

    @Test
    fun `a registered user yields a name and a photo`() {
        val body = """
            {"contact":{
              "name":"Chandler Bing",
              "picture":null,
              "user":{
                "profile_picture":"https://cdn.example.com/photo.jpg",
                "first_name":"Chandler","last_name":"Bing",
                "is_verified":true,"is_premium":false,"uuid":"XXXX"
              },
              "suggested_as_spam":0,
              "user_type":"BLUE",
              "is_my_contact":false
            }}
        """.trimIndent()

        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity

        assertEquals("Chandler Bing", identity.displayName)
        assertEquals("https://cdn.example.com/photo.jpg", identity.photoUrl)
        assertEquals(NameSource.SELF_REGISTERED, identity.nameSource)
        assertTrue(identity.isVerified)
    }

    @Test
    fun `a photo only contact is marked as such`() {
        val body = """
            {"contact":{
              "name":"","picture":null,
              "user":{"profile_picture":"https://cdn.example.com/p.jpg"},
              "suggested_as_spam":0,"user_type":"GREEN"
            }}
        """.trimIndent()

        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals(NameSource.PHOTO_ONLY, identity.nameSource)
        assertEquals("https://cdn.example.com/p.jpg", identity.photoUrl)
    }

    @Test
    fun `spam suggestions become a spam verdict`() {
        val body = """
            {"contact":{"name":"Spammer","user":null,"suggested_as_spam":4,"user_type":"GREEN"}}
        """.trimIndent()

        val identity = (source().parse(body, "+15551234567") as LookupOutcome.Found).identity
        assertEquals(app.callerface.core.model.SpamVerdict.SCAM, identity.spamVerdict)
        assertEquals(4, identity.reportCount)
    }

    @Test
    fun `an empty contact is not found`() {
        val body = """{"contact":{"name":"","user":null,"suggested_as_spam":0,"user_type":"GREEN"}}"""
        val outcome = source().parse(body, "+15551234567")
        assertTrue(outcome is LookupOutcome.NotFound)
    }

    @Test
    fun `a permission error is a failure, not an empty result`() {
        val outcome = source().parse("""{"detail":"You do not have permission to perform this action."}""", "+15551234567")
        assertTrue(outcome is LookupOutcome.Failed)
    }
}
