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
 * Tellows: a free directory that resolves a number to a name, a business category,
 * a carrier and a community spam score.
 *
 * Endpoint: `GET {base}/basic/num/{number}?xml=1&partner=androidapp&apikey=…`
 * The partner key is the one Tellows' own public Android app uses, published in
 * several open source clients. It is a partner key, not a user credential.
 *
 * Response is XML. The fields that matter:
 *  `<score>`          community score, 1 (safe) to 9 (very dangerous)
 *  `<location>`       carrier name
 *  `<country>`        country
 *  `<numberDetails>`  present when the number belongs to a named business:
 *      `<name>`, `<category>`, `<street>`, `<zipcode>`, `<city>`, `<isCompany>`
 *
 * The service bans scrapers that hammer it. This source therefore uses a strict
 * minimum interval between calls, backs off on the ban banner, and the engine
 * caches every answer.
 */
@Singleton
class TellowsSource @Inject constructor(
    private val http: HttpGateway,
    private val baseUrl: String,
    private val partnerKey: String,
    private val clock: () -> Long = System::currentTimeMillis,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.TELLOWS
    override val displayName: String = "Tellows"
    override val trust: SourceTrust = SourceTrust.DIRECTORY

    /** Minimum gap between two requests to this source. */
    private val minIntervalMillis = 1_200L
    private var lastRequestAt = 0L

    /** Set when the service answered with the anti-scraping banner. */
    @Volatile
    var banned: Boolean = false
        private set

    override suspend fun isAvailable(): Boolean = !banned

    override suspend fun lookup(number: String): LookupOutcome {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        throttle()

        val url = buildString {
            append(baseUrl)
            append("/basic/num/")
            append(digits)
            append("?xml=1&partner=androidapp&apikey=")
            append(partnerKey)
            append("&overridecountryfilter=1&country=")
            append(countryOf(digits))
            append("&showcomments=50")
        }

        return when (val raw = http.get(url, headers = mapOf("User-Agent" to TELLOWS_UA))) {
            is HttpGateway.RawResult.Failure -> LookupOutcome.Failed(raw.reason, raw.cause)
            is HttpGateway.RawResult.Success -> parse(raw.body, number)
        }
    }

    /** Blocks until the minimum interval since the previous request has passed. */
    private suspend fun throttle() {
        val now = clock()
        val elapsed = now - lastRequestAt
        if (lastRequestAt != 0L && elapsed < minIntervalMillis) {
            kotlinx.coroutines.delay(minIntervalMillis - elapsed)
        }
        lastRequestAt = clock()
    }

    internal fun parse(body: String, number: String): LookupOutcome {
        if (body.contains(BAN_MARKER, ignoreCase = true)) {
            banned = true
            return LookupOutcome.Failed("Source is rate limiting this client")
        }

        val score = body.tagInt("score") ?: return LookupOutcome.NotFound
        val name = body.tagText("name")
        val category = body.tagText("category")
        val location = body.tagText("location")
        val country = body.tagText("country")
        val company = body.tagText("isCompany") == "1"

        if (name == null && category == null && score <= 1) {
            return LookupOutcome.NotFound
        }

        val verdict = when {
            score >= 8 -> SpamVerdict.SCAM
            score >= 6 -> SpamVerdict.SPAM
            score >= 4 -> SpamVerdict.SUSPICIOUS
            score >= 2 -> SpamVerdict.SAFE
            else -> SpamVerdict.SAFE
        }

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                displayName = name,
                nameSource = if (name != null) NameSource.DIRECTORY else NameSource.UNKNOWN,
                spamVerdict = verdict,
                spamScore = score,
                carrier = location,
                location = listOfNotNull(country, location).joinToString(", ").ifBlank { null },
                category = category,
                isVerified = company && name != null,
                source = LookupSourceId.TELLOWS,
            ),
        )
    }

    /** Country code guess from the number's prefix, used for the `country` parameter. */
    private fun countryOf(digits: String): String = when {
        digits.startsWith("49") -> "DE"
        digits.startsWith("44") -> "GB"
        digits.startsWith("33") -> "FR"
        digits.startsWith("39") -> "IT"
        digits.startsWith("34") -> "ES"
        digits.startsWith("1") -> "US"
        digits.startsWith("91") -> "IN"
        digits.startsWith("61") -> "AU"
        digits.startsWith("55") -> "BR"
        digits.startsWith("7") -> "RU"
        else -> "US"
    }

    /** Extracts the text of the first `<tag>` in an XML string. */
    private fun String.tagText(tag: String): String? {
        val open = "<$tag>"
        val close = "</$tag>"
        val start = indexOf(open)
        if (start < 0) return null
        val end = indexOf(close, start)
        if (end < 0) return null
        return substring(start + open.length, end).trim().takeIf { it.isNotEmpty() }
    }

    /** Extracts the integer value of the first `<tag>` in an XML string. */
    private fun String.tagInt(tag: String): Int? = tagText(tag)?.toIntOrNull()

    private companion object {
        const val TELLOWS_UA =
            "Dalvik/2.1.0 (Linux; U; Android 6.0; I14 Pro Max Build/MRA58K)"
        const val BAN_MARKER = "banned from crawling"
    }
}
