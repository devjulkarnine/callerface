package app.callerface.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "callerface_settings")

/** Everything the user can configure. */
data class CallerFaceSettings(
    val meAccessToken: String? = null,
    val mePhoneNumber: String? = null,
    val eyeconClientId: String? = null,
    val truecallerToken: String? = null,
    val rapidApiKey: String? = null,
    val region: String = "US",
    val protectionEnabled: Boolean = true,
    val blockUnknown: Boolean = false,
    val blockHidden: Boolean = true,
    val blockForeign: Boolean = false,
    val showCallerCard: Boolean = true,
    val showPhotoInCard: Boolean = true,
    val cacheTtlMillis: Long = 7L * 24 * 60 * 60 * 1000,
    val lastCachePruneAt: Long = 0L,
)

/**
 * Persisted settings.
 *
 * Secrets (the Me token, the RapidAPI key) live here in the app's private
 * DataStore, which is excluded from backups by default. They are never written to
 * logs.
 */
@Singleton
class SettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private object Keys {
        val meToken = stringPreferencesKey("me_access_token")
        val mePhone = stringPreferencesKey("me_phone_number")
        val eyeconCid = stringPreferencesKey("eyecon_client_id")
        val truecallerToken = stringPreferencesKey("truecaller_installation_id")
        val rapidKey = stringPreferencesKey("rapidapi_key")
        val region = stringPreferencesKey("region")
        val protection = booleanPreferencesKey("protection_enabled")
        val blockUnknown = booleanPreferencesKey("block_unknown")
        val blockHidden = booleanPreferencesKey("block_hidden")
        val blockForeign = booleanPreferencesKey("block_foreign")
        val showCard = booleanPreferencesKey("show_caller_card")
        val showPhoto = booleanPreferencesKey("show_photo_in_card")
        val cacheTtl = longPreferencesKey("cache_ttl_millis")
        val lastPrune = longPreferencesKey("last_cache_prune_at")
    }

    /**
     * The settings, mirrored into memory.
     *
     * The screening service and the lookup sources need to read settings from
     * non suspending code, so the current value is kept hot instead of being
     * fetched from disk on every read.
     */
    private val _current = MutableStateFlow(
        CallerFaceSettings(region = defaultRegion()),
    )
    val current: StateFlow<CallerFaceSettings> = _current.asStateFlow()

    val settings: Flow<CallerFaceSettings> = context.dataStore.data.map { prefs ->
        CallerFaceSettings(
            meAccessToken = prefs[Keys.meToken],
            mePhoneNumber = prefs[Keys.mePhone],
            eyeconClientId = prefs[Keys.eyeconCid],
            truecallerToken = prefs[Keys.truecallerToken],
            rapidApiKey = prefs[Keys.rapidKey],
            region = prefs[Keys.region] ?: defaultRegion(),
            protectionEnabled = prefs[Keys.protection] ?: true,
            blockUnknown = prefs[Keys.blockUnknown] ?: false,
            blockHidden = prefs[Keys.blockHidden] ?: true,
            blockForeign = prefs[Keys.blockForeign] ?: false,
            showCallerCard = prefs[Keys.showCard] ?: true,
            showPhotoInCard = prefs[Keys.showPhoto] ?: true,
            cacheTtlMillis = prefs[Keys.cacheTtl] ?: (7L * 24 * 60 * 60 * 1000),
            lastCachePruneAt = prefs[Keys.lastPrune] ?: 0L,
        )
    }

    /**
     * Starts mirroring the persisted settings into [current].
     *
     * Called once from the application object.
     */
    fun start() {
        scope.launch {
            settings.collect { _current.value = it }
        }
    }

    /** A snapshot of the settings as they are right now. */
    fun snapshot(): CallerFaceSettings = _current.value

    suspend fun setMeToken(token: String?) = context.dataStore.edit { prefs ->
        if (token.isNullOrBlank()) prefs.remove(Keys.meToken) else prefs[Keys.meToken] = token
    }

    suspend fun setMePhoneNumber(number: String?) = context.dataStore.edit { prefs ->
        if (number.isNullOrBlank()) prefs.remove(Keys.mePhone) else prefs[Keys.mePhone] = number
    }

    suspend fun setRapidApiKey(key: String?) = context.dataStore.edit { prefs ->
        if (key.isNullOrBlank()) prefs.remove(Keys.rapidKey) else prefs[Keys.rapidKey] = key
    }

    /**
     * Stores the Eyecon client id.
     *
     * This is the account's client id, taken from the signed-in Eyecon app. It
     * identifies the account, so it is stored like a password and never logged.
     */
    suspend fun setEyeconClientId(cid: String?) = context.dataStore.edit { prefs ->
        if (cid.isNullOrBlank()) prefs.remove(Keys.eyeconCid) else prefs[Keys.eyeconCid] = cid.trim()
    }

    /**
     * Stores the Truecaller installation id.
     *
     * Server issued, valid for about 72 hours, and tied to the account that
     * signed in. The user pastes a fresh one when it expires.
     */
    suspend fun setTruecallerToken(token: String?) = context.dataStore.edit { prefs ->
        if (token.isNullOrBlank()) {
            prefs.remove(Keys.truecallerToken)
        } else {
            prefs[Keys.truecallerToken] = token.trim()
        }
    }

    suspend fun setRegion(region: String) = context.dataStore.edit { prefs ->
        prefs[Keys.region] = region.uppercase()
    }

    suspend fun setProtectionEnabled(enabled: Boolean) = context.dataStore.edit { prefs ->
        prefs[Keys.protection] = enabled
    }

    suspend fun setBlockUnknown(enabled: Boolean) = context.dataStore.edit { prefs ->
        prefs[Keys.blockUnknown] = enabled
    }

    suspend fun setBlockHidden(enabled: Boolean) = context.dataStore.edit { prefs ->
        prefs[Keys.blockHidden] = enabled
    }

    suspend fun setBlockForeign(enabled: Boolean) = context.dataStore.edit { prefs ->
        prefs[Keys.blockForeign] = enabled
    }

    suspend fun setShowCallerCard(enabled: Boolean) = context.dataStore.edit { prefs ->
        prefs[Keys.showCard] = enabled
    }

    suspend fun setShowPhotoInCard(enabled: Boolean) = context.dataStore.edit { prefs ->
        prefs[Keys.showPhoto] = enabled
    }

    suspend fun setLastPrune(at: Long) = context.dataStore.edit { prefs ->
        prefs[Keys.lastPrune] = at
    }

    private fun defaultRegion(): String = runCatching {
        java.util.Locale.getDefault().country.ifBlank { "US" }
    }.getOrDefault("US")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
