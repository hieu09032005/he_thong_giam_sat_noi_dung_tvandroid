package com.tvmonitoring.agent.data.parent

import android.os.SystemClock
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class ParentResult {
    Setup, Locked, Success, Invalid, Mismatch, Incorrect, RateLimited, Corrupt, KeyUnavailable, StorageFailure
}

internal data class PinRecord(
    val salt: ByteArray, val verifier: ByteArray, val iterations: Int,
    val failures: Int = 0, val until: Long = 0, val boot: Int = 0,
)

internal interface ParentStorage {
    fun read(): PinRecord?
    fun write(record: PinRecord)
}

internal class BadCredential : IOException()
internal class UnavailableParentKey : GeneralSecurityException()

internal class ParentAuthentication(
    private val storage: ParentStorage,
    private val boot: () -> Int,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    private val mutex = Mutex()
    private val fallbackBoot = SecureRandom().nextInt().let { it or Int.MIN_VALUE }
    private val random = SecureRandom()

    suspend fun status(): ParentResult = operate {
        if (storage.read() == null) ParentResult.Setup else ParentResult.Locked
    }

    suspend fun setup(pin: CharArray, repeat: CharArray): ParentResult = operate {
        if (storage.read() != null) return@operate ParentResult.Locked
        validate(pin, repeat)?.let { return@operate it }
        storage.write(create(pin))
        ParentResult.Success
    }

    suspend fun verify(pin: CharArray): ParentResult = operate { verifyLocked(pin, null) }

    suspend fun change(current: CharArray, pin: CharArray, repeat: CharArray): ParentResult = operate {
        validate(pin, repeat)?.let { return@operate it }
        verifyLocked(current, pin)
    }

    private fun verifyLocked(pin: CharArray, replacement: CharArray?): ParentResult {
        val original = storage.read() ?: return ParentResult.Setup
        if (!validPin(pin)) return ParentResult.Invalid
        val now = elapsed()
        val bootId = boot().takeIf { it >= 0 } ?: fallbackBoot
        var record = original
        if (record.until != 0L) {
            if (record.boot != bootId || record.until - now > LOCK_MILLIS) {
                storage.write(record.copy(until = now + LOCK_MILLIS, boot = bootId))
                return ParentResult.RateLimited
            }
            if (now < record.until) return ParentResult.RateLimited
            record = record.copy(failures = 0, until = 0)
        }
        val candidate = derive(pin, record.salt, record.iterations)
        val correct = try { MessageDigest.isEqual(candidate, record.verifier) }
        finally { candidate.fill(0) }
        if (correct) {
            val updated = when {
                replacement != null -> create(replacement)
                record.iterations < ITERATIONS -> create(pin)
                else -> record.copy(failures = 0, until = 0, boot = bootId)
            }
            storage.write(updated)
            return ParentResult.Success
        }
        val failures = record.failures + 1
        storage.write(record.copy(
            failures = failures, boot = bootId,
            until = if (failures >= MAX_FAILURES) now + LOCK_MILLIS else 0,
        ))
        return if (failures >= MAX_FAILURES) ParentResult.RateLimited else ParentResult.Incorrect
    }

    private fun create(pin: CharArray): PinRecord {
        val salt = ByteArray(16).also(random::nextBytes)
        return PinRecord(salt, derive(pin, salt, ITERATIONS), ITERATIONS)
    }

    private fun validate(pin: CharArray, repeat: CharArray): ParentResult? = when {
        !validPin(pin) || !validPin(repeat) -> ParentResult.Invalid
        !pin.contentEquals(repeat) -> ParentResult.Mismatch
        else -> null
    }

    private suspend fun operate(block: () -> ParentResult): ParentResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: BadCredential) {
                ParentResult.Corrupt
            } catch (_: GeneralSecurityException) {
                ParentResult.KeyUnavailable
            } catch (_: IOException) {
                ParentResult.StorageFailure
            } catch (_: RuntimeException) {
                ParentResult.StorageFailure
            }
        }
    }

    private fun derive(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    companion object {
        const val ITERATIONS = 600_000
        const val MAX_FAILURES = 5
        const val LOCK_MILLIS = 60_000L
        fun validPin(pin: CharArray) = pin.size == 6 && pin.all { it in '0'..'9' }
    }
}
