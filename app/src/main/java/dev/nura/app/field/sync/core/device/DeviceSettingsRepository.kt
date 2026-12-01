package dev.nura.app.field.sync.core.device

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.nura.app.field.sync.domain.model.DeviceProfile
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Who this phone is. There are no logins: on first start the person enters their name and picks
 * a role, and the phone gets a random device ID plus a short, human-readable device code derived
 * from it. Neither can be edited; resetting the phone generates new ones.
 *
 * The device ID identifies this phone in sync metadata but is not proof of identity: only the
 * pairing secret is (see `SessionAuthenticator`).
 */
@Singleton
class DeviceSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {

    private val preferences: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    /** Null until setup is finished. */
    val profile: Flow<DeviceProfile?> = preferences.map { prefs ->
        val id = prefs[KEY_DEVICE_ID]
        val name = prefs[KEY_USER_NAME]
        val role = prefs[KEY_ROLE]?.let { value -> Role.entries.firstOrNull { it.name == value } }
        if (id == null || name == null || role == null) null else DeviceProfile(id, deviceCodeFor(id), name, role)
    }

    /** The device code shown on the setup screen before the profile is saved. */
    val deviceCode: Flow<String?> = preferences.map { prefs -> prefs[KEY_DEVICE_ID]?.let(::deviceCodeFor) }

    /** How many tables the waiter's floor plan shows. */
    val tableCount: Flow<Int> = preferences.map { it[KEY_TABLE_COUNT] ?: DEFAULT_TABLE_COUNT }

    suspend fun getOrCreateDeviceId(): String {
        val prefs = dataStore.edit {
            if (it[KEY_DEVICE_ID] == null) it[KEY_DEVICE_ID] = UUID.randomUUID().toString()
        }
        return checkNotNull(prefs[KEY_DEVICE_ID])
    }

    suspend fun requireProfile(): DeviceProfile =
        profile.first() ?: throw IllegalStateException("Finish setting up this phone first.")

    suspend fun saveProfile(userName: String, role: Role) {
        val name = userName.trim()
        require(name.length in 2..MAX_NAME_LENGTH) { "Enter a name between 2 and $MAX_NAME_LENGTH characters." }
        getOrCreateDeviceId()
        dataStore.edit {
            it[KEY_USER_NAME] = name
            it[KEY_ROLE] = role.name
        }
    }

    suspend fun setTableCount(count: Int) {
        dataStore.edit { it[KEY_TABLE_COUNT] = count.coerceIn(MIN_TABLES, MAX_TABLES) }
    }

    /** Forgets everything, including the device ID: other phones will see a brand-new device. */
    suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    companion object {
        const val MAX_NAME_LENGTH = 30
        const val DEFAULT_TABLE_COUNT = 12
        const val MIN_TABLES = 1
        const val MAX_TABLES = 60

        private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
        private val KEY_USER_NAME = stringPreferencesKey("user_name")
        private val KEY_ROLE = stringPreferencesKey("role")
        private val KEY_TABLE_COUNT = intPreferencesKey("table_count")

        /** "TS-7F3A9C": short enough to read aloud when pairing, unique enough for one restaurant. */
        fun deviceCodeFor(deviceId: String): String =
            "TS-" + deviceId.replace("-", "").take(6).uppercase()
    }
}
