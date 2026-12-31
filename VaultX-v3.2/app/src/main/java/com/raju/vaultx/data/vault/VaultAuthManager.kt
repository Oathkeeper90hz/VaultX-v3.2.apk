package com.raju.vaultx.data.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

enum class VaultLockType(val label: String) {
    PIN("Numeric PIN (4–8 digits)"),
    PASSWORD("Alphanumeric Password"),
    PATTERN("3×3 Pattern Lock")
}

class VaultAuthManager(private val context: Context) {

    private val prefs by lazy {
        context.applicationContext.getSharedPreferences("vaultx_auth_keystore_prefs", Context.MODE_PRIVATE)
    }

    private fun getOrCreateAuthKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(AUTH_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(
                AUTH_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    private fun encryptBlob(plain: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAuthKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptBlob(encoded: String): ByteArray? = runCatching {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size <= 12) return null
        val iv = combined.copyOfRange(0, 12)
        val ct = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateAuthKey(), GCMParameterSpec(128, iv))
        cipher.doFinal(ct)
    }.getOrNull()

    fun isVaultConfigured(): Boolean =
        prefs.getString(KEY_HASH, null) != null && prefs.getString(KEY_SALT, null) != null

    fun getLockType(): VaultLockType {
        val raw = prefs.getString(KEY_LOCK_TYPE, VaultLockType.PIN.name) ?: VaultLockType.PIN.name
        return runCatching { VaultLockType.valueOf(raw) }.getOrDefault(VaultLockType.PIN)
    }

    fun isBiometricEnabled(): Boolean = prefs.getBoolean(KEY_BIO_ENABLED, true)

    fun canUseBiometrics(): Boolean {
        val bm = BiometricManager.from(context)
        val res = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        return res == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun saveCredential(lockType: VaultLockType, secret: String, enableBiometric: Boolean) {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val hash = pbkdf2Hash(secret, salt)
        prefs.edit()
            .putString(KEY_LOCK_TYPE, lockType.name)
            .putString(KEY_SALT, encryptBlob(salt))
            .putString(KEY_HASH, encryptBlob(hash))
            .putBoolean(KEY_BIO_ENABLED, enableBiometric)
            .apply()
    }

    fun verifyCredential(secret: String): Boolean {
        val saltEnc = prefs.getString(KEY_SALT, null) ?: return false
        val hashEnc = prefs.getString(KEY_HASH, null) ?: return false
        val salt = decryptBlob(saltEnc) ?: return false
        val expected = decryptBlob(hashEnc) ?: return false
        val actual = pbkdf2Hash(secret, salt)
        return MessageDigest.isEqual(expected, actual)
    }

    fun showBiometricPrompt(
        activity: FragmentActivity,
        fallbackLabel: String,
        onSuccess: () -> Unit,
        onUseFallback: () -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_CANCELED,
                    BiometricPrompt.ERROR_NO_BIOMETRICS,
                    BiometricPrompt.ERROR_HW_NOT_PRESENT,
                    BiometricPrompt.ERROR_HW_UNAVAILABLE -> onUseFallback()
                    else -> onError(errString.toString())
                }
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock VaultX Private Vault")
            .setSubtitle("One unlock stays active until you close VaultX")
            .setNegativeButtonText("Use $fallbackLabel")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()
        prompt.authenticate(promptInfo)
    }

    private fun pbkdf2Hash(secret: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, 65_536, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val AUTH_KEY_ALIAS = "VaultX_VaultAuth_AES256"
        private const val KEY_LOCK_TYPE = "lock_type"
        private const val KEY_SALT = "cred_salt_enc"
        private const val KEY_HASH = "cred_hash_enc"
        private const val KEY_BIO_ENABLED = "bio_enabled"
    }
}
