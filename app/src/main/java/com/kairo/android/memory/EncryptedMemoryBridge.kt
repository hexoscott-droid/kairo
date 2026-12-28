package com.kairo.android.memory

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Armazenamento cifrado da memória do KAIRO (AES-256-GCM).
 * A chave vive no Android Keystore e nao sai do dispositivo.
 * Formato do ficheiro: IV (12 bytes) + texto cifrado + tag GCM.
 * Ficheiros antigos em texto simples (kairo_memory.json) sao migrados na primeira leitura.
 *
 * Usado pelo cerebro Python como `store` (metodos load() e save(texto)).
 */
class EncryptedMemoryBridge(context: Context) {

    private val dir: File = context.filesDir
    private val encFile = File(dir, FILE_ENC)
    private val legacyFile = File(dir, FILE_LEGACY)

    @Synchronized
    fun load(): String {
        if (encFile.exists()) {
            return try {
                decrypt(encFile.readBytes())
            } catch (e: Exception) {
                // ficheiro ilegivel (ex.: chave perdida): nao apagar, devolver vazio
                "{\"facts\": []}"
            }
        }
        if (legacyFile.exists()) {
            val text = legacyFile.readText(Charsets.UTF_8)
            save(text)
            if (encFile.exists()) legacyFile.delete()
            return text
        }
        return "{\"facts\": []}"
    }

    @Synchronized
    fun save(text: String) {
        val tmp = File(dir, "$FILE_ENC.tmp")
        tmp.writeBytes(encrypt(text.toByteArray(Charsets.UTF_8)))
        if (!tmp.renameTo(encFile)) {
            encFile.delete()
            if (!tmp.renameTo(encFile)) throw IllegalStateException("nao foi possivel gravar a memoria")
        }
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun decrypt(data: ByteArray): String {
        val iv = data.copyOfRange(0, IV_BYTES)
        val body = data.copyOfRange(IV_BYTES, data.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    companion object {
        const val ALIAS = "kairo_memory_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val FILE_ENC = "kairo_memory.enc"
        const val FILE_LEGACY = "kairo_memory.json"
    }
}
