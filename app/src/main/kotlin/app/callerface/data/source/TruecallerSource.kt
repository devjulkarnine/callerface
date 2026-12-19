package app.callerface.data.source

import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSource
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SourceTrust
import app.callerface.core.model.SpamVerdict
import app.callerface.data.remote.HttpGateway
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Truecaller's own name and spam lookup, speaking the app's real protocol.
 *
 * The request was reconstructed from the shipped Android app's search client:
 *
 *  - `GET https://search5.truecaller.com/v2/search`
 *  - `q`           the number **with** a leading `+`
 *  - `countryCode` ISO 3166-1 alpha-2
 *  - `type`        `2` for caller ID, `4` for a wider search
 *  - `encoding=json`  added by the app's auth interceptor
 *  - `Authorization: Bearer <installationId>`
 *
 * The bearer value is the account's `installationId`: a server issued identifier
 * that lives for about 72 hours. It cannot be derived from anything on the
 * device, so it has to come from the signed-in app. That is what makes this
 * different from every leaked key: it is the user's own credential.
 */
@Singleton
class TruecallerSource @Inject constructor(
    private val http: HttpGateway,
    private val tokenProvider: suspend () -> String?,
    private val regionProvider: suspend () -> String,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.TRUECALLER
    override val displayName: String = "Truecaller"
    override val trust: SourceTrust = SourceTrust.DIRECTORY

    override suspend fun isAvailable(): Boolean = !tokenProvider().isNullOrBlank()

    override suspend fun lookup(number: String): LookupOutcome {
        val token = tokenProvider()?.trim()
        if (token.isNullOrBlank()) {
            return LookupOutcome.Failed("No Truecaller token configured")
        }

        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        val region = regionProvider().uppercase()
        val host = hostFor(region)

        val url = buildString {
            append("https://").append(host).append("/v2/search")
            append("?q=%2B").append(digits)
            append("&countryCode=").append(region)
            append("&type=2")
            append("&encoding=json")
        }

        val headers = mapOf(
            "Accept" to "application/json",
            "Authorization" to "Bearer $token",
        )

        return when (val raw = http.get(url, headers = headers)) {
            is HttpGateway.RawResult.Failure -> LookupOutcome.Failed(raw.reason, raw.cause)
            is HttpGateway.RawResult.Success -> parse(raw.body, number)
        }
    }

    /**
     * The app picks the regional host by where the device is.
     *
     * `search5` is the default, `search5-eu` for the EU region set, and
     * `search5-noneu` everywhere else.
     */
    private fun hostFor(region: String): String = when (region) {
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR",
        "HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL", "PL", "PT", "RO", "SK",
        "SI", "ES", "SE",
        -> "search5-eu"
        else -> "search5-noneu"
    }

    internal fun parse(body: String, number: String): LookupOutcome {
        val text = body.trim()
        if (text.isEmpty()) return LookupOutcome.NotFound

        val root = runCatching { http.json.parseToJsonElement(text) }.getOrNull()
            ?: return LookupOutcome.Failed("Malformed response")

        // The service answers a rejected token with a status envelope.
        (root as? JsonObject)?.let { obj ->
            obj["status"]?.jsonPrimitive?.content?.toIntOrNull()?.let { status ->
                if (status >= 400) {
                    return LookupOutcome.Failed(obj["message"]?.jsonPrimitive?.content ?: "HTTP $status")
                }
            }
        }

        val contacts = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                val data = root["data"]
                if (data is JsonArray) data else JsonArray(listOf(root))
            }
            else -> return LookupOutcome.Failed("Unexpected response shape")
        }

        if (contacts.isEmpty()) return LookupOutcome.NotFound

        var name: String? = null
        var carrier: String? = null
        var category: String? = null
        var spamScore = 0
        var spamType: String? = null
        var isFraud = false
        val tags = mutableListOf<String>()

        for (element in contacts) {
            val contact = element as? JsonObject ?: continue

            name = name ?: contact.string("name")
                ?: contact.string("transliteratedName")
                ?: contact.string("altName")

            val spamInfo = contact["spamInfo"] as? JsonObject
            val feedback = contact["feedback"] as? JsonObject
            val phone = (contact["phones"] as? JsonArray)?.firstOrNull() as? JsonObject

            spamScore = maxOf(
                spamScore,
                spamInfo?.int("spamScore") ?: phone?.int("spamScore") ?: 0,
            )

            val rawType = spamInfo?.string("spamType")
                ?: phone?.string("spamType")
                ?: feedback?.string("feedbackType")
                ?: contact.string("category")
            if (!rawType.isNullOrBlank() && !rawType.equals("none", ignoreCase = true)) {
                spamType = rawType
            }

            isFraud = isFraud ||
                contact["isFraud"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true ||
                contact["isSuspectedFraud"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true ||
                (spamType?.contains("fraud", ignoreCase = true) == true)

            carrier = carrier ?: phone?.string("carrier")

            (contact["electedTags"] as? JsonArray)?.forEach { tagElement ->
                val tag = tagElement as? JsonObject
                val tagName = tag?.string("name") ?: tagElement.jsonPrimitive.content
                if (tagName.isNotBlank()) tags.add(tagName)
            }
        }

        if (name == null && spamScore == 0 && spamType == null && !isFraud) {
            return LookupOutcome.NotFound
        }

        val verdict = when {
            isFraud -> SpamVerdict.SCAM
            spamScore >= 3 -> SpamVerdict.SCAM
            spamScore >= 1 -> SpamVerdict.SPAM
            spamType != null -> SpamVerdict.SPAM
            else -> SpamVerdict.UNKNOWN
        }

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                displayName = name?.takeIf { it.isNotBlank() },
                nameSource = when {
                    name.isNullOrBlank() -> NameSource.UNKNOWN
                    tags.isNotEmpty() -> NameSource.COMMUNITY
                    else -> NameSource.DIRECTORY
                },
                spamVerdict = verdict,
                spamScore = spamScore,
                reportCount = spamScore,
                carrier = carrier,
                category = spamType ?: tags.firstOrNull(),
                source = LookupSourceId.TRUECALLER,
            ),
        )
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.jsonPrimitive?.content

    private fun JsonObject.int(key: String): Int? =
        get(key)?.jsonPrimitive?.content?.toIntOrNull()
}
