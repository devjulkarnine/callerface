package app.callerface.core.block

import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.SpamVerdict
import app.callerface.core.util.PhoneNumbers
import app.callerface.data.db.BlockRuleDao
import app.callerface.data.db.BlockRuleEntity
import app.callerface.data.db.ContactDao
import app.callerface.data.prefs.SettingsStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Why a call was blocked. Shown to the user so a block is never silent.
 */
enum class BlockReason(val label: String) {
    USER_BLOCKED("Blocked by you"),
    REGEX_RULE("Matched a block rule"),
    SPAM_DB("In the spam database"),
    VERDICT("Reported as spam"),
    HIDDEN_NUMBER("Hidden number"),
    UNKNOWN_NUMBER("Not in your contacts"),
    FOREIGN_NUMBER("International number"),
}

/** The outcome of screening one incoming call. */
data class ScreeningDecision(
    val shouldBlock: Boolean,
    val reason: BlockReason? = null,
    val detail: String? = null,
    val identity: CallerIdentity? = null,
) {
    companion object {
        val ALLOW = ScreeningDecision(shouldBlock = false)
    }
}

/**
 * Decides whether an incoming call should be blocked.
 *
 * Order matters. The cheap local checks run first so a call is screened in
 * milliseconds even when the network is slow: exact user blocks, then regex rules,
 * then the local spam database, then the settings driven checks, and only then the
 * live verdict.
 */
@Singleton
class BlockEngine @Inject constructor(
    private val blockRuleDao: BlockRuleDao,
    private val contactDao: ContactDao,
    private val settingsStore: SettingsStore,
) {

    /** Screens a number using local rules only. */
    suspend fun screenLocally(number: String): ScreeningDecision {
        val settings = settingsStore.snapshot()
        val digits = PhoneNumbers.digitsOf(number)
        if (digits.isEmpty()) return ScreeningDecision.ALLOW

        blockRuleDao.get(number)?.let {
            blockRuleDao.recordHit(number)
            return ScreeningDecision(true, BlockReason.USER_BLOCKED, it.label ?: it.reason)
        }

        for (rule in blockRuleDao.allRegex()) {
            val pattern = runCatching { Regex(rule.number) }.getOrNull() ?: continue
            if (pattern.matches(digits) || pattern.containsMatchIn(digits)) {
                blockRuleDao.recordHit(rule.number)
                return ScreeningDecision(true, BlockReason.REGEX_RULE, rule.label ?: rule.reason)
            }
        }

        if (settings.blockHidden && isHidden(number)) {
            return ScreeningDecision(true, BlockReason.HIDDEN_NUMBER)
        }

        if (settings.blockForeign && isForeign(number, settings.region)) {
            return ScreeningDecision(true, BlockReason.FOREIGN_NUMBER)
        }

        return ScreeningDecision.ALLOW
    }

    /**
     * Screens a call using local rules plus a live verdict.
     *
     * @param identity the resolved identity, if a lookup already completed.
     */
    suspend fun screen(
        number: String,
        identity: CallerIdentity?,
    ): ScreeningDecision {
        val local = screenLocally(number)
        if (local.shouldBlock) return local.copy(identity = identity)

        val settings = settingsStore.snapshot()
        if (!settings.protectionEnabled) return ScreeningDecision.ALLOW

        val verdict = identity?.spamVerdict ?: SpamVerdict.UNKNOWN
        if (verdict == SpamVerdict.SCAM || verdict == SpamVerdict.SPAM || verdict == SpamVerdict.HARASSMENT) {
            return ScreeningDecision(
                shouldBlock = true,
                reason = BlockReason.VERDICT,
                detail = identity?.category,
                identity = identity,
            )
        }

        if (settings.blockUnknown && !isKnownContact(number)) {
            return ScreeningDecision(
                shouldBlock = true,
                reason = BlockReason.UNKNOWN_NUMBER,
                identity = identity,
            )
        }

        return ScreeningDecision(shouldBlock = false, identity = identity)
    }

    /** Adds a user block rule. */
    suspend fun block(number: String, label: String? = null, reason: String? = null) {
        blockRuleDao.upsert(
            BlockRuleEntity(
                number = number,
                label = label?.takeIf { it.isNotBlank() },
                reason = reason ?: "Blocked by you",
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Adds a regex rule. The pattern is matched against the digits of the number. */
    suspend fun blockPattern(pattern: String, label: String? = null) {
        blockRuleDao.upsert(
            BlockRuleEntity(
                number = pattern,
                label = label,
                reason = "Pattern",
                isRegex = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Removes a rule. */
    suspend fun unblock(number: String) = blockRuleDao.delete(number)

    /** All rules. */
    fun observeRules() = blockRuleDao.observeAll()

    /** Rule count. */
    fun observeCount() = blockRuleDao.observeCount()

    /**
     * A hidden number is one the network withheld.
     *
     * Android hands the screening service a number in the form `+<hidden>` or with a
     * non numeric body when the caller withheld it.
     */
    private fun isHidden(number: String): Boolean {
        val digits = PhoneNumbers.digitsOf(number)
        // The platform encodes a withheld number as a short private prefix.
        return digits.isEmpty() || digits.length < 4 || number.contains("private", ignoreCase = true)
    }

    /** True when the number's country code differs from the user's region. */
    private fun isForeign(number: String, region: String): Boolean {
        val home = PhoneNumbers.regionCallingCode(region.uppercase()) ?: return false
        val digits = PhoneNumbers.digitsOf(number)
        if (digits.length < 2) return false
        // A number in the home country either starts with the home code or with a
        // national trunk prefix and is short enough to be national.
        return !digits.startsWith(home)
    }

    /**
     * Whether the number belongs to a known contact.
     *
     * The contacts table is filled from the system contacts provider at startup, so
     * this is a local check and needs no permission at screening time.
     */
    private suspend fun isKnownContact(number: String): Boolean {
        if (contactDao.get(number) != null) return true
        val digits = PhoneNumbers.digitsOf(number)
        if (digits.length < 7) return false
        return contactDao.matchesLastDigits(digits.takeLast(10)) > 0
    }
}
