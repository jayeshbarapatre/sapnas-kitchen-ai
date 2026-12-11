package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.security.BackupCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BackupCryptoTest {
    private val plain = """{"orders":[{"id":1,"customer":"Asha"}]}""".toByteArray()

    @Test fun `round trip with correct password`() {
        val enc = BackupCrypto.encrypt(plain, "correct horse".toCharArray())
        assertArrayEquals(plain, BackupCrypto.decrypt(enc, "correct horse".toCharArray()))
    }

    @Test fun `ciphertext does not contain plaintext`() {
        val enc = BackupCrypto.encrypt(plain, "correct horse".toCharArray())
        assertFalse(String(enc, Charsets.ISO_8859_1).contains("Asha"))
    }

    @Test(expected = BackupCrypto.WrongPasswordException::class)
    fun `wrong password is detected`() {
        val enc = BackupCrypto.encrypt(plain, "correct horse".toCharArray())
        BackupCrypto.decrypt(enc, "wrong password".toCharArray())
    }

    @Test(expected = BackupCrypto.WrongPasswordException::class)
    fun `tampering is detected`() {
        val enc = BackupCrypto.encrypt(plain, "correct horse".toCharArray())
        enc[enc.size - 3] = (enc[enc.size - 3].toInt() xor 0x01).toByte()
        BackupCrypto.decrypt(enc, "correct horse".toCharArray())
    }

    @Test(expected = BackupCrypto.InvalidBackupException::class)
    fun `random file is rejected`() {
        BackupCrypto.decrypt(ByteArray(100) { it.toByte() }, "correct horse".toCharArray())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `short password is refused`() {
        BackupCrypto.encrypt(plain, "short".toCharArray())
    }
}
