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
 * Handles the Me account activation handshake.
 *
 * The flow, in the service's own terms:
 *  1. The user messages the service's WhatsApp number, or starts its Telegram bot.
 *  2. The service replies with a six digit activation code.
 *  3. The code is exchanged for an access token.
 *
 * Only the user's own number is activated, and the token belongs to the user. This
 * object exists so the settings screen can drive the handshake without the user
 * having to use a script.
 */
@Singleton
class MeAuthenticator @Inject constructor(
    private val http: HttpGateway,
    private val baseUrl: String,
) {

    /** The outcome of trying to activate a number. */
    sealed interface ActivationResult {
        data class Success(val accessToken: String, val uuid: String?) : ActivationResult
        data class Failure(val reason: String) : ActivationResult
    }

    /**
     * Activates a number with the code the service sent.
     *
     * @param phoneNumber the user's own number in international form, digits only.
     * @param activationCode the six digit code.
     */
    suspend fun activate(phoneNumber: String, activationCode: String): ActivationResult {
        val digits = phoneNumber.filter { it.isDigit() }
        if (digits.length < 9) {
            return ActivationResult.Failure("That does not look like a phone number")
        }
        if (!activationCode.matches(Regex("^\\d{6}$"))) {
            return ActivationResult.Failure("The activation code has six digits")
        }

        val body = kotlinx.serialization.json.buildJsonObject {
            put("activation_code", kotlinx.serialization.json.JsonPrimitive(activationCode))
            put("activation_type", kotlinx.serialization.json.JsonPrimitive("sms"))
            put("phone_number", kotlinx.serialization.json.JsonPrimitive(digits.toLong()))
        }

        val url = "$baseUrl/auth/authorization/activate/"
        return when (val raw = http.postJson(url, body, headers = ME_HEADERS)) {
            is HttpGateway.RawResult.Failure -> ActivationResult.Failure(raw.reason)
            is HttpGateway.RawResult.Success -> parseActivation(raw.body)
        }
    }

    internal fun parseActivation(body: String): ActivationResult {
        val root = runCatching { http.json.parseToJsonElement(body) }.getOrNull()
            ?: return ActivationResult.Failure("Malformed response")
        val obj = root as? JsonObject ?: return ActivationResult.Failure("Unexpected response")

        val access = obj["access"]?.jsonPrimitive?.content
        if (access.isNullOrBlank()) {
            val message = obj["client_error_message"]?.jsonPrimitive?.content
                ?: obj["detail"]?.jsonPrimitive?.content
                ?: "The service did not return a token"
            return ActivationResult.Failure(message)
        }

        return ActivationResult.Success(
            accessToken = access,
            uuid = obj["uuid"]?.jsonPrimitive?.content,
        )
    }

    /**
     * The instructions the user needs in order to get an activation code.
     *
     * @param phoneNumber the user's own number in international form, digits only.
     */
    fun instructions(phoneNumber: String): String {
        val digits = phoneNumber.filter { it.isDigit() }
        return "Send \"Connectme\" to the WhatsApp number $WA_NUMBER, " +
            "or start the Telegram bot @Meofficialbot with start=__iw__$digits. " +
            "The service replies with a six digit code."
    }

    companion object {
        /** The service's WhatsApp number, used to request an activation code. */
        const val WA_NUMBER = "+972 543 229 534"

        private val ME_HEADERS = mapOf(
            "accept-encoding" to "gzip",
            "user-agent" to "okhttp/4.9.1",
            "content-type" to "application/json; charset=UTF-8",
        )
    }
}
