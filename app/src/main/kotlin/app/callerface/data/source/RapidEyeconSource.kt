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
 * Eyecon, through the public RapidAPI listing.
 *
 * This is the commercial, documented version of the Eyecon reverse lookup. It
 * returns a name, the linked Facebook profile and, crucially, the **profile
 * picture** — the "icon" half of the original request.
 *
 * Endpoint: `GET {host}/lookup?phone={e164}`
 * Headers: `X-RapidAPI-Key`, `X-RapidAPI-Host`
 *
 * The key is supplied by the user in settings. Without a key the source reports
 * itself unavailable and is skipped, so the app stays fully functional on the
 * key-less sources.
 */
@Singleton
class RapidEyeconSource @Inject constructor(
    private val http: HttpGateway,
    private val host: String,
    private val apiKeyProvider: suspend () -> String?,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.RAPID_EYECON
    override val displayName: String = "Eyecon"
    override val trust: SourceTrust = SourceTrust.DIRECTORY

    override suspend fun isAvailable(): Boolean = !apiKeyProvider().isNullOrBlank()

    override suspend fun lookup(number: String): LookupOutcome {
        val key = apiKeyProvider()
        if (key.isNullOrBlank()) return LookupOutcome.Failed("No RapidAPI key configured")

        val url = "https://$host/lookup?phone=$number"
        val headers = mapOf(
            "X-RapidAPI-Key" to key,
            "X-RapidAPI-Host" to host,
        )

        return when (val raw = http.get(url, headers = headers)) {
            is HttpGateway.RawResult.Failure -> LookupOutcome.Failed(raw.reason, raw.cause)
            is HttpGateway.RawResult.Success -> parse(raw.body, number)
        }
    }

    internal fun parse(body: String, number: String): LookupOutcome {
        val root = runCatching { http.json.parseToJsonElement(body) }.getOrNull()
            ?: return LookupOutcome.Failed("Malformed JSON")
        val obj = root as? JsonObject ?: return LookupOutcome.Failed("Unexpected shape")

        // RapidAPI wraps errors in an "error" object.
        (obj["error"] as? JsonObject)?.string("message")?.let {
            return LookupOutcome.Failed(it)
        }

        val name = obj.string("name")?.takeIf { it.isNotBlank() }
        val facebook = obj["facebook"] as? JsonObject
        val photo = facebook?.string("profile_picture")?.takeIf { it.isNotBlank() }
        val spam = obj["spam"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false

        if (name == null && photo == null && !spam) {
            return LookupOutcome.NotFound
        }

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                displayName = name,
                nameSource = if (name != null) NameSource.DIRECTORY else NameSource.PHOTO_ONLY,
                photoUrl = photo,
                spamVerdict = if (spam) SpamVerdict.SPAM else SpamVerdict.SAFE,
                spamScore = if (spam) 1 else 0,
                reportCount = if (spam) 1 else 0,
                source = LookupSourceId.RAPID_EYECON,
            ),
        )
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.jsonPrimitive?.content
}
