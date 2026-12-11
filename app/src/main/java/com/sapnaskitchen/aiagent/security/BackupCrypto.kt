package com.sapnaskitchen.aiagent.security

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-based encryption for portable backup files.
 * Format: "SKBK" magic, 1-byte version, 16-byte salt, 12-byte IV, AES-256-GCM ciphertext.
 * Key = PBKDF2-HMAC-SHA256(password, salt, 210 000 iterations).
 * Pure JVM so it is unit-tested directly.
 */
object BackupCrypto {
    private val MAGIC = byteArrayOf('S'.code.toByte(), 'K'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
    private const val VERSION: Byte = 1
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val ITERATIONS = 210_000
    const val MIN_PASSWORD_LENGTH = 8

    class WrongPasswordException : Exception("Wrong password or the backup file is damaged")
    class InvalidBackupException(message: String) : Exception(message)

    fun encrypt(plain: ByteArray, password: CharArray, random: SecureRandom = SecureRandom()): ByteArray {
        require(password.size >= MIN_PASSWORD_LENGTH) { "Password must be at least $MIN_PASSWORD_LENGTH characters" }
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val iv = ByteArray(IV_SIZE).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC + VERSION)
        return MAGIC + VERSION + salt + iv + cipher.doFinal(plain)
    }

    fun decrypt(payload: ByteArray, password: CharArray): ByteArray {
        val headerSize = MAGIC.size + 1 + SALT_SIZE + IV_SIZE
        if (payload.size <= headerSize || !payload.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw InvalidBackupException("This is not a Sapna's Kitchen backup file")
        }
        if (payload[MAGIC.size] != VERSION) throw InvalidBackupException("Unsupported backup version")
        var offset = MAGIC.size + 1
        val salt = payload.copyOfRange(offset, offset + SALT_SIZE).also { offset += SALT_SIZE }
        val iv = payload.copyOfRange(offset, offset + IV_SIZE).also { offset += IV_SIZE }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC + VERSION)
        return try {
            cipher.doFinal(payload, offset, payload.size - offset)
        } catch (e: AEADBadTagException) {
            throw WrongPasswordException()
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
