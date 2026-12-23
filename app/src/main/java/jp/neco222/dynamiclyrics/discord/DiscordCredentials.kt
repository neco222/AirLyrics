package jp.neco222.dynamiclyrics.discord

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.WorkerThread
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The recovery token never goes in preferences, a Bundle, logs or a URL. */
internal class DiscordCredentials(
    context: Context,
    private val keyProvider: () -> SecretKey = ::discordKey,
) {
    private val file = File(context.applicationContext.noBackupFilesDir, "discord-session")

    @WorkerThread @Synchronized
    fun read(): String? {
        if (!file.exists()) return null
        require(file.length() in 30..4125L)
        val data = file.readBytes()
        require(data.size in 30..4125 && data[0] == VERSION)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(128, data, 1, IV_BYTES))
        return cipher.doFinal(data, 1 + IV_BYTES, data.size - 1 - IV_BYTES)
            .toString(Charsets.US_ASCII).also { require(isRecoveryToken(it)) }
    }

    @WorkerThread @Synchronized
    fun save(token: String) {
        require(isRecoveryToken(token))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        check(cipher.iv.size == IV_BYTES)
        val bytes = byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(token.toByteArray(Charsets.US_ASCII))
        // Write only ciphertext. Replace the previous credential atomically on the same volume.
        val pending = File.createTempFile("discord-", ".tmp", file.parentFile)
        try {
            FileOutputStream(pending).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
        check(read() == token)
    }

    @WorkerThread @Synchronized
    fun erase() {
        Files.deleteIfExists(file.toPath())
        check(!file.exists())
    }

    companion object {
        private const val VERSION: Byte = 1
        private const val IV_BYTES = 12
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        fun isRecoveryToken(value: String) = value.length in 1..4096 && value.all { it.code in 33..126 }
    }
}

private fun discordKey(): SecretKey {
    val alias = "jp.neco222.dynamiclyrics.discord"
    val provider = "AndroidKeyStore"
    val store = KeyStore.getInstance(provider).apply { load(null) }
    (store.getKey(alias, null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, provider)
    generator.init(
        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
    )
    return generator.generateKey()
}
