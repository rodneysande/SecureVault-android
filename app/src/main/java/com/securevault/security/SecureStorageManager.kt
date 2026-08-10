package com.securevault.security

import android.content.Context
import java.io.File
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec

sealed class VerificationResult {
    data class Valid(val payload: ByteArray) : VerificationResult()
    object TamperDetected : VerificationResult()
    object NotProvisioned : VerificationResult()
    data class DecryptionFailed(val reason: String) : VerificationResult()
}

/**
 * Handles at-rest encryption and independent tamper (integrity) verification
 * for a single local payload (stand-in for a licensed book file / access token).
 *
 * Storage layout (app-private files dir, not backed up - see manifest
 * android:allowBackup="false"):
 *   payload.enc  -> GCM_IV (12 bytes) || AES-GCM ciphertext
 *   payload.hmac -> HMAC-SHA256(payload.enc contents), computed with a
 *                   Keystore key that never leaves secure hardware.
 *
 * Tamper detection is deliberately a *separate, explicit* step performed
 * before decryption is ever attempted. This mirrors SecureVault's model:
 * even though AES-GCM alone would reject a corrupted ciphertext via its
 * built-in auth tag, we don't rely on that failure implicitly - we verify
 * integrity first, log + lock on mismatch, and only decrypt on success.
 * This also lets us distinguish "tampered" from "corrupted/other error"
 * for logging purposes.
 */
class SecureStorageManager(context: Context) {

    private val dir: File = context.filesDir
    private val payloadFile = File(dir, "payload.enc")
    private val hmacFile = File(dir, "payload.hmac")

    private val GCM_IV_LENGTH = 12
    private val GCM_TAG_LENGTH_BITS = 128

    fun isProvisioned(): Boolean = payloadFile.exists() && hmacFile.exists()

    /** Encrypts [plaintext] and writes payload + integrity tag to disk. */
    fun store(plaintext: ByteArray) {
        val aesKey = KeystoreKeyProvider.getOrCreateAesKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey)
        val iv = cipher.iv // 12 bytes, Keystore-generated
        val ciphertext = cipher.doFinal(plaintext)

        val blob = iv + ciphertext
        payloadFile.writeBytes(blob)

        val hmacKey = KeystoreKeyProvider.getOrCreateHmacKey()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey)
        val tag = mac.doFinal(blob)
        hmacFile.writeBytes(tag)
    }

    /**
     * Verifies integrity, then decrypts if - and only if - verification
     * passes. Returns a sealed result rather than throwing, so callers
     * (UI + event logger) can react to each case distinctly.
     */
    fun verifyAndDecrypt(): VerificationResult {
        if (!isProvisioned()) return VerificationResult.NotProvisioned

        val blob = payloadFile.readBytes()
        val storedTag = hmacFile.readBytes()

        val hmacKey = KeystoreKeyProvider.getOrCreateHmacKey()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey)
        val recomputedTag = mac.doFinal(blob)

        if (!constantTimeEquals(storedTag, recomputedTag)) {
            return VerificationResult.TamperDetected
        }

        return try {
            val iv = blob.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = blob.copyOfRange(GCM_IV_LENGTH, blob.size)
            val aesKey = KeystoreKeyProvider.getOrCreateAesKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            VerificationResult.Valid(cipher.doFinal(ciphertext))
        } catch (e: Exception) {
            // Should be unreachable given the HMAC gate above, but AES-GCM's
            // own auth tag is a defense-in-depth backstop.
            VerificationResult.DecryptionFailed(e.javaClass.simpleName)
        }
    }

    /**
     * Demo-only helper: simulates an external attacker/corruption flipping
     * a byte in the on-disk ciphertext without touching the integrity tag
     * - exactly what "modified or corrupted externally" looks like.
     */
    fun simulateExternalTamper() {
        if (!payloadFile.exists()) return
        val bytes = payloadFile.readBytes()
        if (bytes.isEmpty()) return
        val idx = bytes.size / 2
        bytes[idx] = (bytes[idx].toInt() xor 0xFF).toByte()
        payloadFile.writeBytes(bytes)
    }

    fun wipe() {
        payloadFile.delete()
        hmacFile.delete()
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean =
        MessageDigest.isEqual(a, b)
}
