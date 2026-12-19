package app.callerface.core.model

/**
 * The result of asking one lookup source about one number.
 *
 * The three cases are kept apart on purpose:
 *  - [Found] the source answered with data.
 *  - [NotFound] the source answered and legitimately knows nothing about this number.
 *  - [Failed] the source could not answer (dead, rate limited, malformed, offline).
 *
 * Collapsing [Failed] into [NotFound] is how caller ID apps end up telling users
 * that every unknown number is clean.
 */
sealed interface LookupOutcome {
    data class Found(val identity: CallerIdentity) : LookupOutcome

    data object NotFound : LookupOutcome

    data class Failed(
        val reason: String,
        val cause: Throwable? = null,
    ) : LookupOutcome
}

/** Convenience helpers for reading an outcome. */
val LookupOutcome.identityOrNull: CallerIdentity?
    get() = (this as? LookupOutcome.Found)?.identity

val LookupOutcome.isFailure: Boolean
    get() = this is LookupOutcome.Failed
