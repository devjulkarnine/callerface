package app.callerface.core.model

/**
 * Priority ordering for merge decisions when two sources disagree about a name.
 *
 * Higher wins. The ordering reflects how trustworthy each source is:
 * a user's own contact beats a verified business claim, which beats a scraped
 * directory entry, which beats a community guess.
 */
enum class SourceTrust(val rank: Int) {
    CONTACT(100),
    SELF_REGISTERED(90),
    VERIFIED_BUSINESS(80),
    DIRECTORY(60),
    COMMUNITY(40),
    NONE(0),
}

/**
 * One lookup backend.
 *
 * Implementations must be safe to call concurrently and must never throw: every
 * failure has to come back as [LookupOutcome.Failed] so the engine can circuit-break
 * the source instead of crashing the call flow.
 */
interface LookupSource {
    /** Stable identifier used in logs, cache rows and settings. */
    val id: LookupSourceId

    /** Human readable name shown in the source health screen. */
    val displayName: String

    /**
     * Relative priority. Higher runs first and wins merge conflicts.
     * Sources that only add a photo should sit low.
     */
    val trust: SourceTrust

    /** True when the source is configured and usable right now. */
    suspend fun isAvailable(): Boolean = true

    /**
     * Looks one number up.
     *
     * @param number the number in E.164 form, digits and a leading `+`.
     */
    suspend fun lookup(number: String): LookupOutcome
}
