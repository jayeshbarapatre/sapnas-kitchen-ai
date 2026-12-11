package com.sapnaskitchen.aiagent.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.core.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

internal val settingsJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

/**
 * Owner settings are stored as one JSON document per concern. New fields added in later
 * phases fall back to their defaults, so upgrades never lose or corrupt existing values.
 */
@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @Named(SETTINGS_STORE) private val store: DataStore<Preferences>,
) : SettingsRepository {

    private val data = store.data.catch { if (it is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw it }

    override val settings: Flow<OwnerSettings> = data
        .map { prefs -> prefs[OWNER_KEY]?.let { decode<OwnerSettings>(it) } ?: OwnerSettings() }
        .distinctUntilChanged()

    override val integrationConfig: Flow<IntegrationConfig> = data
        .map { prefs -> prefs[CONFIG_KEY]?.let { decode<IntegrationConfig>(it) } ?: IntegrationConfig() }
        .distinctUntilChanged()

    override suspend fun update(transform: (OwnerSettings) -> OwnerSettings) {
        store.edit { prefs ->
            val current = prefs[OWNER_KEY]?.let { decode<OwnerSettings>(it) } ?: OwnerSettings()
            prefs[OWNER_KEY] = settingsJson.encodeToString(OwnerSettings.serializer(), transform(current))
        }
    }

    override suspend fun updateIntegrationConfig(transform: (IntegrationConfig) -> IntegrationConfig) {
        store.edit { prefs ->
            val current = prefs[CONFIG_KEY]?.let { decode<IntegrationConfig>(it) } ?: IntegrationConfig()
            prefs[CONFIG_KEY] = settingsJson.encodeToString(IntegrationConfig.serializer(), transform(current))
        }
    }

    override suspend fun replaceAll(settings: OwnerSettings, config: IntegrationConfig) {
        store.edit { prefs ->
            prefs[OWNER_KEY] = settingsJson.encodeToString(OwnerSettings.serializer(), settings)
            prefs[CONFIG_KEY] = settingsJson.encodeToString(IntegrationConfig.serializer(), config)
        }
    }

    private inline fun <reified T> decode(raw: String): T? =
        runCatching { settingsJson.decodeFromString<T>(raw) }.getOrNull()

    companion object {
        const val SETTINGS_STORE = "owner_settings"
        private val OWNER_KEY = stringPreferencesKey("owner_settings_json")
        private val CONFIG_KEY = stringPreferencesKey("integration_config_json")
    }
}

@Serializable
private data class StoredResultDto(val success: Boolean, val message: String, val checkedAt: Long, val networkError: Boolean = false)

@Singleton
class IntegrationStatusRepositoryImpl @Inject constructor(
    @Named(STATUS_STORE) private val store: DataStore<Preferences>,
    private val clock: Clock,
) : IntegrationStatusRepository {

    override val results: Flow<Map<IntegrationType, StoredTestResult>> = store.data
        .map { prefs ->
            IntegrationType.entries.mapNotNull { type ->
                prefs[key(type)]
                    ?.let { runCatching { settingsJson.decodeFromString(StoredResultDto.serializer(), it) }.getOrNull() }
                    ?.let { type to StoredTestResult(it.success, it.message, it.checkedAt, it.networkError) }
            }.toMap()
        }
        .distinctUntilChanged()

    override suspend fun record(type: IntegrationType, result: ConnectionTestResult) {
        val dto = StoredResultDto(result.success, result.message, clock.now(), result.networkError)
        store.edit { it[key(type)] = settingsJson.encodeToString(StoredResultDto.serializer(), dto) }
    }

    override suspend fun clear(type: IntegrationType) {
        store.edit { it.remove(key(type)) }
    }

    override suspend fun clearAll() {
        store.edit { it.clear() }
    }

    private fun key(type: IntegrationType) = stringPreferencesKey("status_${type.name.lowercase()}")

    companion object {
        const val STATUS_STORE = "integration_status"
    }
}
