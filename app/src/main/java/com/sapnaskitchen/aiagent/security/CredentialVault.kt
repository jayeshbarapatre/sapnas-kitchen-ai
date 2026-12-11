package com.sapnaskitchen.aiagent.security

import android.util.Base64
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Stores credentials as Keystore-encrypted ciphertext in a dedicated DataStore file.
 * Plaintext values are only held in memory for the duration of a call and are never logged.
 * The vault file is excluded from Android backup (allowBackup=false) and from app backups.
 */
@Singleton
class CredentialVault @Inject constructor(
    @Named(VAULT_STORE) private val store: DataStore<Preferences>,
    private val cipher: SecretCipher,
) : CredentialRepository {

    override val configuredKeys: Flow<Set<CredentialKey>> = store.data
        .map { prefs -> CredentialKey.entries.filter { prefs[prefKey(it)] != null }.toSet() }
        .distinctUntilChanged()

    override suspend fun get(key: CredentialKey): String? = withContext(Dispatchers.IO) {
        val encoded = store.data.first()[prefKey(key)] ?: return@withContext null
        try {
            String(cipher.decrypt(Base64.decode(encoded, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            // Key invalidated (e.g. device restore) – the ciphertext is unusable, drop it.
            Log.w(TAG, "Credential ${key.name} could not be decrypted and was removed")
            remove(key)
            null
        }
    }

    override suspend fun save(key: CredentialKey, value: String) = withContext(Dispatchers.IO) {
        require(value.isNotBlank()) { "Credential must not be blank" }
        val encrypted = Base64.encodeToString(cipher.encrypt(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        store.edit { it[prefKey(key)] = encrypted }
        Unit
    }

    override suspend fun remove(key: CredentialKey) {
        store.edit { it.remove(prefKey(key)) }
    }

    private fun prefKey(key: CredentialKey) = stringPreferencesKey("cred_${key.name.lowercase()}")

    companion object {
        const val VAULT_STORE = "credential_vault"
        private const val TAG = "CredentialVault"
    }
}
