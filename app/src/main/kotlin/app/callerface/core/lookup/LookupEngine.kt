package app.callerface.core.lookup

import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSource
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SourceTrust
import app.callerface.core.model.SpamVerdict
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Merges the answers of several sources into one [CallerIdentity].
 *
 * Rules, in order of application:
 *  1. A name from a higher trust source always wins over a lower trust one.
 *  2. A photo from any source is kept; a higher trust source wins.
 *  3. The strongest spam verdict wins. `UNKNOWN` never overrides a real verdict.
 *  4. Report counts add up, capped, so two sources reporting 3 each give 6.
 *  5. A verified flag from a verified business wins.
 */
@Singleton
class IdentityMerger @Inject constructor() {

    fun merge(identities: List<CallerIdentity>): CallerIdentity? {
        val present = identities.filter { !it.isEmpty }
        if (present.isEmpty()) return null

        val best = present.maxByOrNull { it.trustRank() } ?: return null

        val name = present
            .filter { !it.displayName.isNullOrBlank() }
            .maxByOrNull { it.trustRank() }
            ?.let { it.displayName to it.nameSource }

        val photoUrl = present
            .filter { !it.photoUrl.isNullOrBlank() }
            .maxByOrNull { it.trustRank() }
            ?.photoUrl

        val localPhoto = present
            .filter { !it.localPhotoPath.isNullOrBlank() }
            .maxByOrNull { it.trustRank() }
            ?.localPhotoPath

        val verdict = present
            .map { it.spamVerdict }
            .filter { it != SpamVerdict.UNKNOWN }
            .maxByOrNull { it.severity() }
            ?: SpamVerdict.UNKNOWN

        val reports = present.sumOf { it.reportCount }.coerceAtMost(999)
        val score = present.maxOf { it.spamScore }
        val verified = present.any { it.isVerified }

        val source = present
            .filter { it.source != LookupSourceId.NONE }
            .minByOrNull { it.source.priority() }
            ?.source ?: best.source

        return best.copy(
            displayName = name?.first ?: best.displayName,
            nameSource = name?.second ?: best.nameSource,
            photoUrl = photoUrl ?: best.photoUrl,
            localPhotoPath = localPhoto ?: best.localPhotoPath,
            spamVerdict = verdict,
            reportCount = reports,
            spamScore = score,
            isVerified = verified,
            source = source,
            carrier = present.firstNotNullOfOrNull { it.carrier },
            location = present.firstNotNullOfOrNull { it.location },
            category = present.firstNotNullOfOrNull { it.category },
            businessId = present.firstNotNullOfOrNull { it.businessId },
        )
    }

    internal fun trustRankOf(identity: CallerIdentity): Int = when (identity.nameSource) {
        NameSource.CONTACT -> SourceTrust.CONTACT.rank
        NameSource.SELF_REGISTERED -> SourceTrust.SELF_REGISTERED.rank
        NameSource.VERIFIED_BUSINESS -> SourceTrust.VERIFIED_BUSINESS.rank
        NameSource.DIRECTORY -> SourceTrust.DIRECTORY.rank
        NameSource.COMMUNITY -> SourceTrust.COMMUNITY.rank
        NameSource.PHOTO_ONLY -> 30
        NameSource.UNKNOWN -> SourceTrust.NONE.rank
    } + (if (identity.isVerified) 5 else 0)

    private fun CallerIdentity.trustRank(): Int = trustRankOf(this)

    private fun SpamVerdict.severity(): Int = when (this) {
        SpamVerdict.UNKNOWN -> 0
        SpamVerdict.SAFE -> 1
        SpamVerdict.SUSPICIOUS -> 2
        SpamVerdict.HARASSMENT -> 3
        SpamVerdict.SPAM -> 4
        SpamVerdict.SCAM -> 5
    }

    private fun LookupSourceId.priority(): Int = when (this) {
        LookupSourceId.LOCAL_BLOCKLIST -> 0
        LookupSourceId.LOCAL_SPAM_DB -> 1
        LookupSourceId.ME -> 2
        LookupSourceId.TRUECALLER -> 3
        LookupSourceId.EYECON -> 4
        LookupSourceId.RAPID_EYECON -> 5
        LookupSourceId.TELLOWS -> 6
        LookupSourceId.SKIPCALLS -> 7
        LookupSourceId.ROOT_WHATSAPP -> 8
        LookupSourceId.ROOT_TELEGRAM -> 9
        LookupSourceId.NONE -> 99
    }
}

/**
 * Runs every available [LookupSource] and merges the answers.
 *
 * Sources run in parallel. A source that throws is converted into a
 * [LookupOutcome.Failed] rather than being allowed to kill the whole lookup, and a
 * source that answers "not found" is not allowed to erase a name another source
 * found.
 *
 * The [SourceHealthMonitor] is consulted before each call, so a source that has
 * started failing is skipped entirely instead of adding its timeout to every
 * incoming call.
 */
@Singleton
class LookupEngine @Inject constructor(
    private val sources: List<@JvmSuppressWildcards LookupSource>,
    private val merger: IdentityMerger,
    private val health: SourceHealthMonitor,
) {

    /** All sources, highest trust first. */
    val availableSources: List<LookupSource>
        get() = sources.sortedByDescending { it.trust.rank }

    suspend fun lookup(number: String): LookupOutcome {
        if (number.isBlank()) return LookupOutcome.NotFound

        val now = System.currentTimeMillis()
        val usable = sources.filter {
            runCatching { it.isAvailable() }.getOrDefault(false) &&
                health.shouldQuery(it.id, now)
        }
        if (usable.isEmpty()) {
            return LookupOutcome.Failed("No lookup source is currently reachable")
        }

        val results = coroutineScope {
            usable.map { source ->
                async {
                    // A source that hangs must not hold up the caller card. Each one
                    // gets its own budget; the engine moves on without it.
                    val outcome = withTimeoutOrNull(SOURCE_TIMEOUT_MILLIS) {
                        try {
                            source.lookup(number)
                        } catch (e: Exception) {
                            LookupOutcome.Failed(e.message ?: "Source threw", e)
                        }
                    } ?: LookupOutcome.Failed("Source timed out")

                    when (outcome) {
                        is LookupOutcome.Failed ->
                            health.recordFailure(source.id, System.currentTimeMillis(), outcome.reason)
                        is LookupOutcome.Found ->
                            health.recordSuccess(source.id, System.currentTimeMillis())
                        LookupOutcome.NotFound ->
                            health.recordSuccess(source.id, System.currentTimeMillis())
                    }
                    source to outcome
                }
            }.awaitAll()
        }

        val found = results.mapNotNull { it.second as? LookupOutcome.Found }.map { it.identity }
        val merged = merger.merge(found)

        if (merged != null) {
            return LookupOutcome.Found(merged)
        }

        // Nothing was found. Distinguish "everyone said no" from "everything broke".
        val failures = results.mapNotNull { it.second as? LookupOutcome.Failed }
        return if (failures.size == results.size && failures.isNotEmpty()) {
            LookupOutcome.Failed(failures.joinToString("; ") { it.reason })
        } else {
            LookupOutcome.NotFound
        }
    }

    private companion object {
        /** How long one source may take before the engine gives up on it. */
        const val SOURCE_TIMEOUT_MILLIS = 10_000L
    }
}
