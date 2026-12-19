package app.callerface.core.model

/**
 * Where a caller name came from. Ordered by trust: the UI shows the source next to
 * the name so a user can tell a verified business from a scraped directory entry.
 */
enum class NameSource {
    /** The number is in the user's own contacts. */
    CONTACT,

    /** The number is in the user's own contact list. */
    SELF_REGISTERED,

    /** A business claimed and verified this number. */
    VERIFIED_BUSINESS,

    /** A directory service returned a name for the number. */
    DIRECTORY,

    /** A community label, e.g. "call centre", "delivery". */
    COMMUNITY,

    /** Only a photo was found, no name. */
    PHOTO_ONLY,

    /** No name is known. */
    UNKNOWN,
}

/**
 * How trustworthy the spam signal is for a number.
 *
 * [UNKNOWN] is deliberately distinct from [SAFE]: a lookup that failed must never
 * render as "safe", otherwise a dead source silently marks every caller as clean.
 */
enum class SpamVerdict {
    UNKNOWN,
    SAFE,
    SUSPICIOUS,
    SPAM,
    SCAM,
    HARASSMENT,
}

/** Identifies which lookup backend produced a piece of information. */
enum class LookupSourceId {
    NONE,
    SKIPCALLS,
    TELLOWS,
    ME,
    EYECON,
    TRUECALLER,
    RAPID_EYECON,
    ROOT_WHATSAPP,
    ROOT_TELEGRAM,
    LOCAL_BLOCKLIST,
    LOCAL_SPAM_DB,
}

/**
 * Everything known about one phone number, merged across every source that answered.
 *
 * This is a plain data class with no Android dependencies so it can be unit tested
 * on the JVM.
 */
data class CallerIdentity(
    val number: String,
    val displayName: String? = null,
    val nameSource: NameSource = NameSource.UNKNOWN,
    val photoUrl: String? = null,
    val localPhotoPath: String? = null,
    val spamVerdict: SpamVerdict = SpamVerdict.UNKNOWN,
    val spamScore: Int = 0,
    val reportCount: Int = 0,
    val carrier: String? = null,
    val location: String? = null,
    val category: String? = null,
    val isVerified: Boolean = false,
    val businessId: String? = null,
    val source: LookupSourceId = LookupSourceId.NONE,
    val fetchedAt: Long = 0L,
) {
    /** True when the user should be warned before answering. */
    val isRisky: Boolean
        get() = spamVerdict == SpamVerdict.SCAM ||
            spamVerdict == SpamVerdict.SPAM ||
            spamVerdict == SpamVerdict.HARASSMENT ||
            spamVerdict == SpamVerdict.SUSPICIOUS

    /**
     * True when nothing at all is known: no name, no photo, no verdict, no reports.
     *
     * A report count on its own is meaningful, so it counts as knowledge. Without
     * this a source that only reports spam would be dropped by the merger and its
     * evidence would vanish.
     */
    val isEmpty: Boolean
        get() = displayName == null && photoUrl == null && localPhotoPath == null &&
            spamVerdict == SpamVerdict.UNKNOWN && category == null &&
            reportCount == 0 && spamScore == 0

    /** The name to show, falling back to the formatted number. */
    fun titleOrNumber(): String = displayName ?: number
}
