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
 * SkipCalls: a free, key-less spam verdict source.
 *
 * Returns only a verdict, never a name. It is the most reliable source in the set
 * and the one that stays up, so it anchors the spam side of the merge.
 *
 * Endpoint: `GET {base}/check/{digits}`
 * Response: `{"number":"…","is_spam":true,"status_code":110,"status_description":"scam"}`
 *
 * `status_code` meanings observed in the wild:
 *  110 = scam, 120 = advertising, 180 = other spam.
 */
@Singleton
class SkipCallsSource @Inject constructor(
    private val http: HttpGateway,
    private val baseUrl: String,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.SKIPCALLS
    override val displayName: String = "SkipCalls"
    override val trust: SourceTrust = SourceTrust.DIRECTORY

    override suspend fun lookup(number: String): LookupOutcome {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        val url = "$baseUrl/check/$digits"
        return when (val raw = http.get(url, headers = mapOf("User-Agent" to "CallerFace/1.0"))) {
            is HttpGateway.RawResult.Failure -> LookupOutcome.Failed(raw.reason, raw.cause)
            is HttpGateway.RawResult.Success -> parse(raw.body, number)
        }
    }

    internal fun parse(body: String, number: String): LookupOutcome {
        val element = runCatching { http.json.parseToJsonElement(body) }.getOrNull()
            ?: return LookupOutcome.Failed("Malformed JSON")
        val obj = element as? JsonObject ?: return LookupOutcome.Failed("Unexpected shape")

        val isSpam = obj["is_spam"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: return LookupOutcome.Failed("Missing is_spam marker")

        val statusCode = obj["status_code"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        val description = obj["status_description"]?.jsonPrimitive?.content?.trim().orEmpty()

        if (!isSpam) {
            return LookupOutcome.Found(
                CallerIdentity(
                    number = number,
                    spamVerdict = SpamVerdict.SAFE,
                    source = LookupSourceId.SKIPCALLS,
                ),
            )
        }

        val verdict = when (statusCode) {
            110 -> SpamVerdict.SCAM
            120 -> SpamVerdict.SPAM
            180 -> SpamVerdict.SUSPICIOUS
            else -> SpamVerdict.SPAM
        }

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                spamVerdict = verdict,
                spamScore = statusCode,
                category = description.ifBlank { null },
                nameSource = NameSource.COMMUNITY,
                source = LookupSourceId.SKIPCALLS,
            ),
        )
    }
}
