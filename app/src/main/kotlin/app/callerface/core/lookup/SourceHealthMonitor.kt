package app.callerface.core.lookup

import app.callerface.core.model.LookupSourceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks whether a lookup source is healthy.
 *
 * Free lookup services die without warning. When one starts returning errors the
 * app must stop hammering it and fall through to the next source, and the UI must
 * be able to say "this source is down" rather than silently showing "unknown".
 *
 * The state machine is a standard circuit breaker:
 *  - CLOSED: source is healthy, calls go through.
 *  - OPEN: source failed repeatedly, calls are skipped entirely.
 *  - HALF_OPEN: the cooldown expired, one probe call is allowed through. If it
 *    succeeds the source closes again, if it fails the cooldown restarts.
 */
@Singleton
class SourceHealthMonitor @Inject constructor() {

    private data class State(
        val consecutiveFailures: Int = 0,
        val openedAt: Long = 0L,
        val lastSuccessAt: Long = 0L,
        val lastFailureAt: Long = 0L,
        val lastError: String? = null,
        val probeInFlight: Boolean = false,
    )

    private val mutex = Mutex()
    private val states = mutableMapOf<LookupSourceId, State>()

    private val _snapshots = MutableStateFlow<Map<LookupSourceId, HealthSnapshot>>(emptyMap())
    val snapshots: Flow<Map<LookupSourceId, HealthSnapshot>> = _snapshots.asStateFlow()

    /** Failures needed before a source is tripped. */
    var failureThreshold: Int = 3

    /** How long a source stays open before a probe is allowed. */
    var cooldownMillis: Long = 5 * 60 * 1000L

    /**
     * True when the source should be queried right now.
     *
     * Returns false for an open circuit whose cooldown has not expired. When the
     * cooldown has expired it returns true exactly once, so only one probe runs.
     */
    suspend fun shouldQuery(id: LookupSourceId, now: Long): Boolean = mutex.withLock {
        val state = states[id] ?: return@withLock true
        if (state.openedAt == 0L) return@withLock true

        val elapsed = now - state.openedAt
        if (elapsed < cooldownMillis) return@withLock false

        // Cooldown elapsed. Allow exactly one probe.
        if (state.probeInFlight) return@withLock false
        states[id] = state.copy(probeInFlight = true)
        true
    }

    /** Records a successful call and closes the circuit. */
    suspend fun recordSuccess(id: LookupSourceId, now: Long) = mutex.withLock {
        val state = states[id] ?: State()
        states[id] = State(
            consecutiveFailures = 0,
            openedAt = 0L,
            lastSuccessAt = now,
            lastFailureAt = state.lastFailureAt,
            lastError = null,
            probeInFlight = false,
        )
        publish()
    }

    /** Records a failed call and opens the circuit once the threshold is reached. */
    suspend fun recordFailure(id: LookupSourceId, now: Long, error: String?) = mutex.withLock {
        val state = states[id] ?: State()
        val failures = state.consecutiveFailures + 1
        states[id] = state.copy(
            consecutiveFailures = failures,
            openedAt = if (failures >= failureThreshold) {
                if (state.openedAt == 0L) now else state.openedAt
            } else {
                0L
            },
            lastFailureAt = now,
            lastError = error,
            probeInFlight = false,
        )
        publish()
    }

    /** A snapshot of every source's health, for the diagnostics screen. */
    suspend fun snapshot(): Map<LookupSourceId, HealthSnapshot> = mutex.withLock {
        states.mapValues { (_, state) -> state.toSnapshot() }
    }

    /** Clears a tripped circuit so the next call probes the source again. */
    suspend fun reset(id: LookupSourceId) = mutex.withLock {
        states.remove(id)
        publish()
    }

    /** Pushes the current state to the observable flow. Must be called under [mutex]. */
    private fun publish() {
        _snapshots.value = states.mapValues { (_, state) -> state.toSnapshot() }
    }

    private fun State.toSnapshot() = HealthSnapshot(
        consecutiveFailures = consecutiveFailures,
        isOpen = openedAt != 0L,
        lastSuccessAt = lastSuccessAt,
        lastFailureAt = lastFailureAt,
        lastError = lastError,
    )
}

/** A point-in-time view of one source's health. */
data class HealthSnapshot(
    val consecutiveFailures: Int = 0,
    val isOpen: Boolean = false,
    val lastSuccessAt: Long = 0L,
    val lastFailureAt: Long = 0L,
    val lastError: String? = null,
)
