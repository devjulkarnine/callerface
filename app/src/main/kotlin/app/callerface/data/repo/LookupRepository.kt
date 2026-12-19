package app.callerface.data.repo

import app.callerface.core.lookup.LookupEngine
import app.callerface.core.lookup.SourceHealthMonitor
import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SpamVerdict
import app.callerface.core.util.PhoneNumbers
import app.callerface.data.db.CallerCacheDao
import app.callerface.data.db.ContactDao
import app.callerface.data.db.toCacheEntity
import app.callerface.data.db.toIdentity
import app.callerface.data.prefs.SettingsStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single entry point the rest of the app uses to resolve a number.
 *
 * Responsibilities:
 *  - serve a cached answer immediately when one is fresh,
 *  - run the live lookup otherwise,
 *  - never let a live failure erase a cached answer,
 *  - keep the cache fresh and bounded.
 */
@Singleton
class LookupRepository @Inject constructor(
    private val engine: LookupEngine,
    private val cacheDao: CallerCacheDao,
    private val contactDao: ContactDao,
    private val settingsStore: SettingsStore,
    private val health: SourceHealthMonitor,
) {

    /** A cached answer that is still within the TTL, if any. */
    suspend fun cached(number: String): CallerIdentity? {
        val row = cacheDao.get(number) ?: return null
        val ttl = settingsStore.snapshot().cacheTtlMillis
        if (System.currentTimeMillis() - row.fetchedAt > ttl) return null
        return row.toIdentity()
    }

    /**
     * Resolves a number.
     *
     * When a fresh cached answer exists and [forceRefresh] is false, it is
     * returned without touching the network. The caller card relies on this: the
     * notification must appear in milliseconds, not after a round trip.
     *
     * @param forceRefresh when true the cache is ignored and the network is used.
     */
    suspend fun lookup(number: String, forceRefresh: Boolean = false): LookupOutcome {
        val e164 = normalise(number)
        if (e164.isEmpty()) return LookupOutcome.NotFound

        val cached = cached(e164)
        if (cached != null && !forceRefresh) {
            return LookupOutcome.Found(cached)
        }

        // A local contact is authoritative and needs no network.
        val local = contactDao.get(e164)
        if (local != null && !forceRefresh) {
            val identity = CallerIdentity(
                number = e164,
                displayName = local.displayName,
                nameSource = NameSource.CONTACT,
                photoUrl = local.photoUri,
                localPhotoPath = local.photoPath,
                source = LookupSourceId.NONE,
                fetchedAt = System.currentTimeMillis(),
            )
            cacheDao.upsert(identity.toCacheEntity())
            return LookupOutcome.Found(identity)
        }

        return when (val outcome = engine.lookup(e164)) {
            is LookupOutcome.Found -> {
                val merged = mergeWithContact(e164, outcome.identity)
                cacheDao.upsert(merged.toCacheEntity())
                LookupOutcome.Found(merged)
            }
            // A live failure must never turn a known number into "unknown".
            is LookupOutcome.Failed -> cached?.let { LookupOutcome.Found(it) }
                ?: LookupOutcome.Failed(outcome.reason, outcome.cause)
            LookupOutcome.NotFound -> LookupOutcome.NotFound
        }
    }

    /**
     * Resolves a number, returning the cached answer immediately and then the live
     * one when it arrives.
     *
     * This is what the incoming call screen uses: the card appears at once from
     * cache, then updates when the network answers.
     */
    suspend fun lookupStreaming(
        number: String,
        onCached: (CallerIdentity) -> Unit,
        onLive: (LookupOutcome) -> Unit,
    ) {
        val e164 = normalise(number)
        if (e164.isEmpty()) {
            onLive(LookupOutcome.NotFound)
            return
        }

        val cached = cached(e164)
        if (cached != null) {
            onCached(cached)
            onLive(LookupOutcome.Found(cached))
            return
        }

        when (val outcome = lookup(e164, forceRefresh = true)) {
            is LookupOutcome.Found -> onLive(outcome)
            else -> onLive(outcome)
        }
    }

    /** Adds the local contact name on top of a lookup result. */
    private suspend fun mergeWithContact(number: String, identity: CallerIdentity): CallerIdentity {
        val contact = contactDao.get(number) ?: return identity
        if (identity.nameSource == NameSource.CONTACT) return identity
        return identity.copy(
            displayName = contact.displayName ?: identity.displayName,
            nameSource = if (contact.displayName != null) NameSource.CONTACT else identity.nameSource,
            photoUrl = contact.photoUri ?: identity.photoUrl,
            localPhotoPath = contact.photoPath ?: identity.localPhotoPath,
        )
    }

    /** Removes cache rows older than the TTL. */
    suspend fun pruneCache(): Int {
        val ttl = settingsStore.snapshot().cacheTtlMillis
        val before = System.currentTimeMillis() - ttl
        val removed = cacheDao.prune(before)
        settingsStore.setLastPrune(System.currentTimeMillis())
        return removed
    }

    /** Number of entries in the cache. */
    suspend fun cacheSize(): Int = cacheDao.count()

    /** Health of every source, for the diagnostics screen. */
    fun sourceHealth(): Flow<Map<LookupSourceId, app.callerface.core.lookup.HealthSnapshot>> =
        health.snapshots

    private fun normalise(raw: String): String {
        val region = settingsStore.snapshot().region
        return PhoneNumbers.toE164(raw, region)
    }
}
