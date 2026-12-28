package com.sapnaskitchen.aiagent.data.business

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** PIN hashing. The PIN itself is never stored: only a salted PBKDF2 hash, on this phone only (never in backups). */
object PinHasher {
    private const val ITERATIONS = 120_000

    fun newSalt(random: SecureRandom = SecureRandom()): String = Base64.getEncoder().encodeToString(ByteArray(16).also(random::nextBytes))

    fun hash(pin: String, salt: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), Base64.getDecoder().decode(salt), ITERATIONS, 256)
        return try {
            Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
        } finally {
            spec.clearPassword()
        }
    }

    fun matches(pin: String, salt: String, expected: String): Boolean =
        MessageDigest.isEqual(hash(pin, salt).toByteArray(), expected.toByteArray())

    fun isValidPin(pin: String): Boolean = pin.length in 4..6 && pin.all { it.isDigit() }
}

data class LockConfig(val enabled: Boolean = false, val biometric: Boolean = false)

/** Optional PIN / biometric app lock. Locked at start and after the app has been in the background for a while. */
@Singleton
class AppLock @Inject constructor(private val repo: BusinessRepository) {
    private val _locked = MutableStateFlow<Boolean?>(null)
    /** null until the setting has been read. */
    val locked = _locked.asStateFlow()
    private var backgroundedAt = 0L

    suspend fun config(): LockConfig = LockConfig(
        enabled = repo.getSetting(SettingKeys.LOCK_ENABLED) == "1" && repo.getSetting(SettingKeys.LOCK_PIN_HASH) != null,
        biometric = repo.getSetting(SettingKeys.LOCK_BIOMETRIC) == "1",
    )

    suspend fun initialise() {
        if (_locked.value == null) _locked.value = config().enabled
    }

    suspend fun setPin(pin: String) {
        require(PinHasher.isValidPin(pin)) { "PIN must be 4 to 6 digits" }
        val salt = PinHasher.newSalt()
        repo.putSetting(SettingKeys.LOCK_PIN_SALT, salt)
        repo.putSetting(SettingKeys.LOCK_PIN_HASH, PinHasher.hash(pin, salt))
        repo.putSetting(SettingKeys.LOCK_ENABLED, "1")
    }

    suspend fun disable() {
        repo.putSetting(SettingKeys.LOCK_ENABLED, "0")
        repo.putSetting(SettingKeys.LOCK_BIOMETRIC, "0")
        _locked.value = false
    }

    suspend fun setBiometric(on: Boolean) = repo.putSetting(SettingKeys.LOCK_BIOMETRIC, if (on) "1" else "0")

    suspend fun verify(pin: String): Boolean {
        val salt = repo.getSetting(SettingKeys.LOCK_PIN_SALT) ?: return false
        val hash = repo.getSetting(SettingKeys.LOCK_PIN_HASH) ?: return false
        val ok = PinHasher.matches(pin, salt, hash)
        if (ok) _locked.value = false
        return ok
    }

    fun unlockedByBiometric() { _locked.value = false }

    fun onBackground(now: Long) { backgroundedAt = now }

    /** Re-locks after 60 seconds in the background. */
    suspend fun onForeground(now: Long) {
        if (backgroundedAt > 0 && now - backgroundedAt > 60_000 && config().enabled) _locked.value = true
        backgroundedAt = 0
    }
}
