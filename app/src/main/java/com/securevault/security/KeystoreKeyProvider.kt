package com.securevault.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Provisions two hardware-backed keys inside the Android Keystore:
 *
 *  1. AES_ALIAS  - AES/GCM key used to encrypt/decrypt the payload at rest.
 *  2. HMAC_ALIAS - HMAC-SHA256 key used purely for integrity/tamper verification.
 *
 * Both keys are generated with setIsStrongBoxBacked(true) where the device
 * supports a dedicated secure element, falling back to the TEE-backed
 * Keystore otherwise. Neither key's raw material is ever exposed to the
 * app process - all crypto operations happen via Keystore-backed
 * Cipher/Mac instances, so even a rooted-device attacker reading app
 * storage cannot recover the keys, only the (still encrypted) payload.
 */
object KeystoreKeyProvider {

    private const val PROVIDER = "AndroidKeyStore"
    const val AES_ALIAS = "securevault_payload_aes"
    const val HMAC_ALIAS = "securevault_tamper_hmac"

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(PROVIDER).apply { load(null) }

    fun getOrCreateAesKey(): SecretKey {
        val ks = keyStore()
        (ks.getKey(AES_ALIAS, null) as? SecretKey)?.let { return it }

        return generateWithStrongBoxFallback { strongBox ->
            val builder = KeyGenParameterSpec.Builder(
                AES_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false) // demo: no biometric gate
            if (strongBox) builder.setIsStrongBoxBacked(true)

            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
            kg.init(builder.build())
            kg.generateKey()
        }
    }

    fun getOrCreateHmacKey(): SecretKey {
        val ks = keyStore()
        (ks.getKey(HMAC_ALIAS, null) as? SecretKey)?.let { return it }

        return generateWithStrongBoxFallback { strongBox ->
            val builder = KeyGenParameterSpec.Builder(
                HMAC_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setDigests(KeyProperties.DIGEST_SHA256) // required for HMAC keys
            if (strongBox) builder.setIsStrongBoxBacked(true)

            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, PROVIDER)
            kg.init(builder.build())
            kg.generateKey()
        }
    }

    /**
     * Tries StrongBox first (dedicated secure element - stronger guarantee),
     * and transparently retries against the standard TEE-backed Keystore if
     * the device has no StrongBox chip. Most physical SecureVault-target
     * devices and every emulator hit this fallback path, so it has to be a
     * real retry, not just a builder flag wrapped in try/catch - the
     * failure only surfaces once key generation actually runs.
     */
    private fun generateWithStrongBoxFallback(generate: (strongBox: Boolean) -> SecretKey): SecretKey {
        val wantStrongBox = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P
        if (wantStrongBox) {
            try {
                return generate(true)
            } catch (_: StrongBoxUnavailableException) {
                // No secure element on this device/emulator - fall through.
            }
        }
        return generate(false)
    }
}
