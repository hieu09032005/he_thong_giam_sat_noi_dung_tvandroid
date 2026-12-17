package com.tvmonitoring.agent.data.backend

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class BackendCredential(
    val backendUrl: String,
    val agentId: String,
    val deviceId: Long,
    val deviceToken: String,
    val generation: Long,
) {
    override fun toString() = "BackendCredential[redacted]"
}

internal class BackendCredentialCorrupt : Exception()
internal class BackendCredentialUnavailable : Exception()

/** AES-256-GCM credential vault in noBackupFilesDir; credentials are never backup/transfer eligible. */
internal class BackendCredentialStore(context: Context, name: String = "backend_pairing") {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, name))

    @Synchronized
    fun read(): BackendCredential? {
        val bytes = try { file.openRead().use { it.readBytes() } } catch (_: FileNotFoundException) { return null }
        if (bytes.size < 14 || bytes[0] != FORMAT) throw BackendCredentialCorrupt()
        val metadata = try {
            DataInputStream(ByteArrayInputStream(bytes, 13, bytes.size - 13)).use { input ->
                val parsedUrl = input.readUTF()
                parsedUrl to (bytes.size - 13 - input.available())
            }
        } catch (_: Exception) { throw BackendCredentialCorrupt() }
        val url = metadata.first
        val cipherOffset = 13 + metadata.second
        val aad = url.toByteArray(Charsets.UTF_8)
        val cipher = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 1, 12))
                updateAAD(aad)
            }
        } catch (_: Exception) { throw BackendCredentialUnavailable() }
        val payload = try { cipher.doFinal(bytes, cipherOffset, bytes.size - cipherOffset) }
        catch (_: AEADBadTagException) { throw BackendCredentialCorrupt() }
        try {
            DataInputStream(ByteArrayInputStream(payload)).use { input ->
                if (input.readInt() != 1) throw BackendCredentialCorrupt()
                val agent = input.readUTF()
                val device = input.readLong()
                val token = input.readUTF()
                val generation = input.readLong()
                if (agent.isBlank() || device <= 0 || !token.startsWith("dev_") || generation <= 0) {
                    throw BackendCredentialCorrupt()
                }
                return BackendCredential(url, agent, device, token, generation)
            }
        } finally { payload.fill(0) }
    }

    @Synchronized
    fun write(value: BackendCredential) {
        require(value.backendUrl.isNotBlank() && value.agentId.isNotBlank() && value.deviceId > 0 &&
            value.deviceToken.startsWith("dev_") && value.generation > 0)
        val payloadBuffer = ByteArrayOutputStream()
        DataOutputStream(payloadBuffer).use {
            it.writeInt(1); it.writeUTF(value.agentId); it.writeLong(value.deviceId)
            it.writeUTF(value.deviceToken); it.writeLong(value.generation)
        }
        val payload = payloadBuffer.toByteArray()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key(true)); updateAAD(value.backendUrl.toByteArray(Charsets.UTF_8))
            }
            val urlBytes = ByteArrayOutputStream().also { out ->
                DataOutputStream(out).use { it.writeUTF(value.backendUrl) }
            }.toByteArray()
            check(cipher.iv.size == 12)
            val encrypted = cipher.doFinal(payload)
            val stream = file.startWrite()
            try {
                stream.write(byteArrayOf(FORMAT))
                stream.write(cipher.iv)
                stream.write(urlBytes)
                stream.write(encrypted)
                stream.fd.sync()
                file.finishWrite(stream)
            } catch (failure: Exception) { file.failWrite(stream); throw failure }
        } catch (failure: Exception) {
            if (failure is BackendCredentialUnavailable) throw failure
            throw BackendCredentialUnavailable()
        } finally { payload.fill(0) }
    }

    @Synchronized
    fun clear(authorized: () -> Boolean): Boolean {
        if (!authorized()) return false
        file.delete()
        return true
    }

    private fun key(create: Boolean): SecretKey = try {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey) ?: if (create) {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            }.generateKey()
        } else throw BackendCredentialUnavailable()
    } catch (_: Exception) { throw BackendCredentialUnavailable() }

    private companion object { const val FORMAT: Byte = 1; const val ALIAS = "tvmonitoring.backend.v1" }
}
