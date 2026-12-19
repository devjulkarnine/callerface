package app.callerface.data.source

import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSource
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SourceTrust
import app.callerface.core.model.SpamVerdict
import app.callerface.data.remote.HttpGateway
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Me (meapp.co.il): a caller ID service with a documented open source client.
 *
 * This is the source that supplies both halves the user asked for in one call:
 * a resolved **name** and a **profile picture URL**, plus a spam flag and a
 * verification badge.
 *
 * Endpoint: `GET {base}/main/contacts/search/?phone_number={digits}`
 * Auth: `Authorization: <access token>`
 *
 * The token is obtained by activating your own phone number. The flow is:
 *  1. Send "Connectme" to the service's WhatsApp number, or start its Telegram bot.
 *  2. Receive a six digit activation code.
 *  3. `POST {base}/auth/authorization/activate/` with the code and your number.
 *  4. Keep the returned access token.
 *
 * The token is the user's own, for their own number. No third party credentials are
 * involved and nothing is shared with the service beyond the numbers the user
 * explicitly looks up.
 */
@Singleton
class MeSource @Inject constructor(
    private val http: HttpGateway,
    private val baseUrl: String,
    private val tokenProvider: suspend () -> String?,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.ME
    override val displayName: String = "Me"
    override val trust: SourceTrust = SourceTrust.DIRECTORY

    override suspend fun isAvailable(): Boolean = !tokenProvider().isNullOrBlank()

    override suspend fun lookup(number: String): LookupOutcome {
        val token = tokenProvider()
        if (token.isNullOrBlank()) {
            return LookupOutcome.Failed("Not linked to a Me account")
        }
        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        val url = "$baseUrl/main/contacts/search/?phone_number=$digits"
        return when (val raw = http.get(url, headers = mapOf("Authorization" to token))) {
            is HttpGateway.RawResult.Failure -> LookupOutcome.Failed(raw.reason, raw.cause)
            is HttpGateway.RawResult.Success -> parse(raw.body, number)
        }
    }

    internal fun parse(body: String, number: String): LookupOutcome {
        val root = runCatching { http.json.parseToJsonElement(body) }.getOrNull()
            ?: return LookupOutcome.Failed("Malformed JSON")
        val obj = root as? JsonObject ?: return LookupOutcome.Failed("Unexpected shape")

        // A permission or session error is a failure, not an empty result.
        obj.string("detail")?.let { return LookupOutcome.Failed(it) }

        val contact = obj["contact"] as? JsonObject ?: return LookupOutcome.NotFound
        val user = contact["user"] as? JsonObject

        val name = contact.string("name")?.takeIf { it.isNotBlank() }
        val photo = user?.string("profile_picture")?.takeIf { it.isNotBlank() }
        val isVerified = user?.get("is_verified")?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
        val isPremium = user?.get("is_premium")?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
        val suggestedSpam = contact.get("suggested_as_spam")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        val userType = contact.string("user_type").orEmpty()

        if (name == null && photo == null && suggestedSpam == 0) {
            return LookupOutcome.NotFound
        }

        val verdict = when {
            suggestedSpam >= 3 -> SpamVerdict.SCAM
            suggestedSpam >= 1 -> SpamVerdict.SPAM
            userType == "GREEN" -> SpamVerdict.SAFE
            else -> SpamVerdict.UNKNOWN
        }

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                displayName = name,
                nameSource = when {
                    name == null -> NameSource.PHOTO_ONLY
                    isVerified || isPremium -> NameSource.SELF_REGISTERED
                    else -> NameSource.DIRECTORY
                },
                photoUrl = photo,
                spamVerdict = verdict,
                spamScore = suggestedSpam,
                reportCount = suggestedSpam,
                isVerified = isVerified,
                source = LookupSourceId.ME,
            ),
        )
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.jsonPrimitive?.content
}
