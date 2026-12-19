package app.callerface.ui.lookup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.callerface.core.block.BlockEngine
import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.util.PhoneNumbers
import app.callerface.data.prefs.SettingsStore
import app.callerface.data.repo.LookupRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the lookup screen is showing right now. */
sealed interface LookupUiState {
    data object Idle : LookupUiState
    data class Loading(val number: String) : LookupUiState
    data class Result(
        val number: String,
        val identity: CallerIdentity,
        val isFromCache: Boolean,
        val error: String? = null,
    ) : LookupUiState
    data class Failed(val number: String, val reason: String) : LookupUiState
    data object Empty : LookupUiState
}

/**
 * The number search screen's state holder.
 *
 * A search runs the lookup twice on purpose: once against the cache, which returns
 * immediately, and once against the network. The card updates in place, so the
 * user never stares at a spinner when the answer is already known.
 */
@HiltViewModel
class LookupViewModel @Inject constructor(
    private val repository: LookupRepository,
    private val blockEngine: BlockEngine,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow<LookupUiState>(LookupUiState.Idle)
    val state: StateFlow<LookupUiState> = _state.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun onQueryChange(value: String) {
        _query.value = value
    }

    /** Runs a search for the current query, or for [number] when given. */
    fun search(number: String? = null) {
        val raw = (number ?: _query.value).trim()
        if (raw.isEmpty()) {
            _state.value = LookupUiState.Empty
            return
        }

        val region = settingsStore.snapshot().region
        val e164 = PhoneNumbers.toE164(raw, region)
        if (e164.isEmpty()) {
            _state.value = LookupUiState.Failed(raw, "That does not look like a phone number")
            return
        }

        _state.value = LookupUiState.Loading(e164)

        viewModelScope.launch {
            val cached = repository.cached(e164)
            if (cached != null) {
                _state.value = LookupUiState.Result(e164, cached, isFromCache = true)
            }

            when (val outcome = repository.lookup(e164, forceRefresh = true)) {
                is LookupOutcome.Found -> {
                    _state.value = LookupUiState.Result(e164, outcome.identity, isFromCache = false)
                }
                LookupOutcome.NotFound -> {
                    if (cached == null) {
                        _state.value = LookupUiState.Failed(e164, "Nothing is known about this number")
                    }
                }
                is LookupOutcome.Failed -> {
                    if (cached == null) {
                        _state.value = LookupUiState.Failed(e164, outcome.reason)
                    } else {
                        _state.value = LookupUiState.Result(
                            e164,
                            cached,
                            isFromCache = true,
                            error = outcome.reason,
                        )
                    }
                }
            }
        }
    }

    fun clear() {
        _query.value = ""
        _state.value = LookupUiState.Idle
    }

    /** Blocks the number currently shown, using its name as the rule label. */
    fun blockCurrent() {
        val current = _state.value as? LookupUiState.Result ?: return
        viewModelScope.launch {
            val label = current.identity.displayName
            blockEngine.block(current.number, label)
            _message.value = "Blocked $label"
        }
    }

    /** Removes a block rule. */
    fun unblock(number: String) {
        viewModelScope.launch {
            blockEngine.unblock(number)
            _message.value = "Unblocked"
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}
