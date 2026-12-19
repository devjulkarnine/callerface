package app.callerface.ui.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.callerface.data.db.ContactEntity
import app.callerface.data.prefs.SettingsStore
import app.callerface.data.repo.ContactRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ContactsViewModel @Inject constructor(
    private val repository: ContactRepository,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    val contacts: StateFlow<List<ContactEntity>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun toggleFavorite(number: String, favorite: Boolean) {
        viewModelScope.launch { repository.setFavorite(number, favorite) }
    }

    /** Mirrors the system contacts into the local store. */
    fun sync() {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            try {
                val region = settingsStore.snapshot().region
                val result = repository.syncFromSystem(region)
                _message.value = when {
                    result.permissionDenied ->
                        "Contacts permission denied. Grant it to tell contacts apart from strangers."
                    result.failed ->
                        "The contacts provider could not be read."
                    result.count > 0 ->
                        "Synced ${result.count} contacts"
                    else ->
                        "No contacts found on this device"
                }
            } finally {
                _syncing.value = false
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}
