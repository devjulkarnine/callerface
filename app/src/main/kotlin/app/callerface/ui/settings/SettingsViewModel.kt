package app.callerface.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.callerface.core.lookup.HealthSnapshot
import app.callerface.core.lookup.SourceHealthMonitor
import app.callerface.core.model.LookupSourceId
import app.callerface.core.root.RootShell
import app.callerface.data.photo.PhotoStore
import app.callerface.data.prefs.CallerFaceSettings
import app.callerface.data.prefs.SettingsStore
import app.callerface.data.repo.LookupRepository
import app.callerface.data.source.MeAuthenticator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the device side of the app can see. */
data class DeviceStatus(
    val rootAvailable: Boolean = false,
    val rootChecked: Boolean = false,
    val photoCacheBytes: Long = 0,
    val cachedPhotos: Int = 0,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsStore: SettingsStore,
    private val lookupRepository: LookupRepository,
    private val healthMonitor: SourceHealthMonitor,
    private val rootShell: RootShell,
    private val photoStore: PhotoStore,
    private val meAuthenticator: MeAuthenticator,
) : ViewModel() {

    val settings: StateFlow<CallerFaceSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CallerFaceSettings())

    val health: StateFlow<Map<LookupSourceId, HealthSnapshot>> = lookupRepository.sourceHealth()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _meActivation = MutableStateFlow<MeActivationState?>(null)
    val meActivation: StateFlow<MeActivationState?> = _meActivation.asStateFlow()

    private val _device = MutableStateFlow(DeviceStatus())
    val device: StateFlow<DeviceStatus> = _device.asStateFlow()

    init {
        refreshDeviceStatus()
    }

    /** Re-reads the root state and the photo cache size. */
    fun refreshDeviceStatus() = launch {
        val rooted = rootShell.isRooted()
        val bytes = photoStore.sizeBytes()
        _device.value = DeviceStatus(
            rootAvailable = rooted,
            rootChecked = true,
            photoCacheBytes = bytes,
        )
    }

    /** Clears the cached caller photos. */
    fun clearPhotoCache() = launch {
        photoStore.clear()
        refreshDeviceStatus()
        _message.value = "Photo cache cleared"
    }

    fun setRegion(region: String) = launch { settingsStore.setRegion(region) }
    fun setProtection(enabled: Boolean) = launch { settingsStore.setProtectionEnabled(enabled) }
    fun setBlockUnknown(enabled: Boolean) = launch { settingsStore.setBlockUnknown(enabled) }
    fun setBlockHidden(enabled: Boolean) = launch { settingsStore.setBlockHidden(enabled) }
    fun setBlockForeign(enabled: Boolean) = launch { settingsStore.setBlockForeign(enabled) }
    fun setShowCard(enabled: Boolean) = launch { settingsStore.setShowCallerCard(enabled) }
    fun setShowPhoto(enabled: Boolean) = launch { settingsStore.setShowPhotoInCard(enabled) }

    fun setMeToken(token: String) = launch {
        settingsStore.setMeToken(token.trim().ifBlank { null })
        _message.value = if (token.isBlank()) "Me disconnected" else "Me linked"
    }

    fun setRapidApiKey(key: String) = launch {
        settingsStore.setRapidApiKey(key.trim().ifBlank { null })
        _message.value = if (key.isBlank()) "Eyecon key cleared" else "Eyecon key saved"
    }

    /**
     * Stores the Eyecon client id.
     *
     * The id comes from the signed-in Eyecon app, where it identifies the
     * account. The app computes the matching checksum itself.
     */
    fun setEyeconClientId(cid: String) = launch {
        settingsStore.setEyeconClientId(cid)
        _message.value = if (cid.isBlank()) "Eyecon disconnected" else "Eyecon linked"
    }

    /** Stores the Truecaller installation id. */
    fun setTruecallerToken(token: String) = launch {
        settingsStore.setTruecallerToken(token)
        _message.value = if (token.isBlank()) {
            "Truecaller disconnected"
        } else {
            "Truecaller linked. It expires after about 72 hours, then paste a fresh one."
        }
    }

    /** Starts the Me activation handshake. */
    fun startMeActivation(phoneNumber: String) = launch {
        val digits = phoneNumber.filter { it.isDigit() }
        if (digits.length < 9) {
            _meActivation.value = MeActivationState.Failed(
                "Enter your own number in international format",
            )
            return@launch
        }
        settingsStore.setMePhoneNumber(digits)
        _meActivation.value = MeActivationState.AwaitingCode(
            phoneNumber = digits,
            instructions = meAuthenticator.instructions(digits),
        )
    }

    /** Exchanges the six digit code for an access token. */
    fun submitMeActivationCode(code: String) = launch {
        val state = _meActivation.value as? MeActivationState.AwaitingCode ?: return@launch
        _meActivation.value = MeActivationState.Verifying
        when (val result = meAuthenticator.activate(state.phoneNumber, code.trim())) {
            is MeAuthenticator.ActivationResult.Success -> {
                settingsStore.setMeToken(result.accessToken)
                _meActivation.value = MeActivationState.Linked
                _message.value = "Me linked. Name and photo lookups are now active."
            }
            is MeAuthenticator.ActivationResult.Failure -> {
                _meActivation.value = MeActivationState.Failed(result.reason)
            }
        }
    }

    fun dismissMeActivation() {
        _meActivation.value = null
    }

    fun resetSource(id: LookupSourceId) = launch {
        healthMonitor.reset(id)
        _message.value = "Circuit reset"
    }

    fun pruneCache() = launch {
        val removed = lookupRepository.pruneCache()
        _message.value = "Removed $removed stale cache entries"
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

/** The state of the Me activation handshake. */
sealed interface MeActivationState {
    data class AwaitingCode(
        val phoneNumber: String,
        val instructions: String,
    ) : MeActivationState

    data object Verifying : MeActivationState
    data object Linked : MeActivationState
    data class Failed(val reason: String) : MeActivationState
}
