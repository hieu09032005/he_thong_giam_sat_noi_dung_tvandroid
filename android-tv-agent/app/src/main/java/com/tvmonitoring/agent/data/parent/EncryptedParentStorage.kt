package com.tvmonitoring.agent.data.parent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class EncryptedParentStorage(private val context: Context) : ParentStorage {
    private val file by lazy { File(context.noBackupFilesDir, "parent_credential") }

    override fun read(): PinRecord? {
        if (!file.exists()) {
            if (hasKey()) throw BadCredential()
            return null
        }
        if (file.length() != 101L) throw BadCredential()
        val bytes = file.readBytes()
        if (bytes.size != 101 || bytes[0] != FORMAT) throw BadCredential()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, bytes, 1, 12))
        cipher.updateAAD(byteArrayOf(FORMAT))
        val payload = try { cipher.doFinal(bytes, 13, bytes.size - 13) }
        catch (_: AEADBadTagException) { throw BadCredential() }
        try {
            DataInputStream(ByteArrayInputStream(payload)).use { input ->
                if (input.readInt() != 1) throw BadCredential()
                val iterations = input.readInt()
                val failures = input.readInt()
                val until = input.readLong()
                val boot = input.readInt()
                if (iterations !in 100_000..2_000_000 || failures !in 0..5 || until < 0 ||
                    (failures == 5) != (until > 0)) throw BadCredential()
                val salt = ByteArray(16).also(input::readFully)
                val verifier = ByteArray(32).also(input::readFully)
                return PinRecord(salt, verifier, iterations, failures, until, boot)
            }
        } finally { payload.fill(0) }
    }

    override fun write(record: PinRecord) {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use {
            it.writeInt(1)
            it.writeInt(record.iterations)
            it.writeInt(record.failures)
            it.writeLong(record.until)
            it.writeInt(record.boot)
            it.write(record.salt)
            it.write(record.verifier)
        }
        val payload = buffer.toByteArray()
        val creating = !file.exists()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create = creating))
            cipher.updateAAD(byteArrayOf(FORMAT))
            val encrypted = byteArrayOf(FORMAT) + cipher.iv + cipher.doFinal(payload)
            val staged = File(file.parentFile, "${file.name}.pending")
            try {
                FileOutputStream(staged).use { stream ->
                    stream.write(encrypted)
                    stream.fd.sync()
                }
                Files.move(
                    staged.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (error: Exception) {
                staged.delete()
                throw error
            }
        } catch (error: Exception) {
            if (creating && !file.exists()) {
                // A reported first-write failure can be retried. A missing record
                // after an already-completed setup is still rejected by read().
                runCatching { keyStore().deleteEntry(ALIAS) }
            }
            throw error
        } finally { payload.fill(0) }
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun hasKey(): Boolean = try {
        keyStore().containsAlias(ALIAS)
    } catch (_: Exception) {
        throw UnavailableParentKey()
    }

    private fun key(create: Boolean): SecretKey = try {
        val store = keyStore()
        val existing = store.getKey(ALIAS, null) as? SecretKey
        existing ?: if (!create) throw UnavailableParentKey() else
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
                generateKey()
            }
    } catch (_: GeneralSecurityException) {
        throw UnavailableParentKey()
    } catch (_: java.io.IOException) {
        throw UnavailableParentKey()
    } catch (_: RuntimeException) {
        throw UnavailableParentKey()
    }

    private companion object {
        const val FORMAT: Byte = 1
        const val ALIAS = "tvmonitoring.parent.v1"
    }
}
