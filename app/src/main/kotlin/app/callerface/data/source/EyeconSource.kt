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
 * Eyecon's own name and spam lookup, speaking the app's real protocol.
 *
 * The endpoint and the request shape were reconstructed from the shipped Android
 * app's own network layer:
 *
 *  - `GET https://api.eyecon-app.com/app/getnames.jsp`
 *  - `cli`   the number as E.164 digits, no `+`
 *  - `e-auth`    the account's client id, from the signed-in app
 *  - `e-auth-c`  a checksum of the client id, computed exactly as the app does
 *  - `e-auth-k`  the app's static network helper key
 *
 * The checksum is the app's `NetworkHelper` routine: for each dash separated
 * segment of the client id, take the numeric value of its first character and
 * sum them, where `a`..`f` count as 10..15.
 *
 * The client id belongs to the account holder. The app can therefore look up
 * names for whoever signs in, and nobody else.
 */
@Singleton
class EyeconSource @Inject constructor(
    private val http: HttpGateway,
    private val cidProvider: suspend () -> String?,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.RAPID_EYECON
    override val displayName: String = "Eyecon"
    override val trust: SourceTrust = SourceTrust.DIRECTORY

    override suspend fun isAvailable(): Boolean = !cidProvider().isNullOrBlank()

    override suspend fun lookup(number: String): LookupOutcome {
        val cid = cidProvider()?.trim()
        if (cid.isNullOrBlank()) {
            return LookupOutcome.Failed("No Eyecon client id configured")
        }

        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        val url = buildString {
            append("https://api.eyecon-app.com/app/getnames.jsp")
            append("?cli=").append(digits)
            append("&lang=en")
            append("&is_callerid=true")
            append("&is_ic=false")
            append("&apsversion=").append(APS_VERSION)
            append("&requestApi=okHttp")
            append("&source=callerid-web")
        }

        val headers = mapOf(
            "Accept" to "application/json",
            "e-auth-v" to "e1",
            "e-auth" to cid,
            "e-auth-c" to authChecksum(cid),
            "e-auth-k" to AUTH_KEY,
        )

        return when (val raw = http.get(url, headers = headers)) {
            is HttpGateway.RawResult.Failure -> LookupOutcome.Failed(raw.reason, raw.cause)
            is HttpGateway.RawResult.Success -> parse(raw.body, number)
        }
    }

    /**
     * The app's checksum over the client id.
     *
     * Each dash separated segment contributes the numeric value of its first
     * character. Digits count as themselves, `a` to `f` count as 10 to 15, and
     * anything else contributes nothing.
     */
    fun authChecksum(cid: String): String {
        var total = 0
        for (segment in cid.split('-')) {
            if (segment.isEmpty()) continue
            val ch = segment[0]
            when {
                ch in '0'..'9' -> total += ch - '0'
                ch in 'a'..'f' -> total += 10 + (ch - 'a')
                ch in 'A'..'F' -> total += 10 + (ch - 'A')
            }
        }
        return total.toString()
    }

    internal fun parse(body: String, number: String): LookupOutcome {
        val text = body.trim()
        if (text.isEmpty()) return LookupOutcome.NotFound

        // The service sometimes answers with a bare name instead of JSON.
        val parsed = runCatching { http.json.parseToJsonElement(text) }.getOrNull()
        if (parsed == null) {
            val name = text.take(120)
            if (name.isBlank() || name.equals("spam", ignoreCase = true)) {
                return LookupOutcome.NotFound
            }
            return LookupOutcome.Found(
                CallerIdentity(
                    number = number,
                    displayName = name,
                    nameSource = NameSource.DIRECTORY,
                    source = LookupSourceId.RAPID_EYECON,
                ),
            )
        }

        val array = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> JsonArray(listOf(parsed))
            else -> return LookupOutcome.Failed("Unexpected response shape")
        }

        val names = mutableListOf<String>()
        var spamLevel = 0
        var category: String? = null

        for (element in array) {
            val item = element as? JsonObject ?: continue
            val rawName = item.string("name")?.trim()
            if (!rawName.isNullOrEmpty() &&
                !rawName.equals("spam", ignoreCase = true) &&
                !rawName.equals("maybe spam", ignoreCase = true) &&
                !names.contains(rawName)
            ) {
                names.add(rawName)
            }

            val kind = item.string("type")
                ?: item.string("class")
                ?: item.string("@type")
                ?: item.string("classDiscriminator")
                ?: ""

            if (kind.equals("spam", ignoreCase = true) || kind.contains("maybe", ignoreCase = true)) {
                spamLevel = maxOf(spamLevel, 1)
            }
            if (item["suspicious_spam"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true) {
                spamLevel = maxOf(spamLevel, 2)
            }

            item.string("category")?.takeIf { it.isNotBlank() }?.let { category = it }
        }

        if (names.isEmpty() && spamLevel == 0) return LookupOutcome.NotFound

        val verdict = when (spamLevel) {
            2 -> SpamVerdict.SCAM
            1 -> SpamVerdict.SPAM
            else -> SpamVerdict.UNKNOWN
        }

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                displayName = names.firstOrNull(),
                nameSource = if (names.isEmpty()) NameSource.UNKNOWN else NameSource.DIRECTORY,
                spamVerdict = verdict,
                category = category,
                source = LookupSourceId.RAPID_EYECON,
            ),
        )
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.jsonPrimitive?.content

    private companion object {
        /** The app's static network helper key. */
        const val AUTH_KEY = "PgdtSBeR0MumR7fO"

        /** The app version the request shape was taken from. */
        const val APS_VERSION = "vc_785_vn_4.2026.08.27.2228_a"
    }
}
