package app.guard

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator

/**
 * Біометричний вхід лише класу «strong»: на більшості телефонів це відбиток пальця,
 * а розблокування обличчям (клас «weak») система сюди не пускає.
 */
object FingerprintAuth {
    private const val KEY_ALIAS = "guard_fingerprint_auth_v2"
    private const val OLD_KEY_ALIAS = "guard_fingerprint_auth_v1"

    private fun prefs(context: Context) = context.getSharedPreferences("guard_settings", Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean("biometric", false)

    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean("biometric", on).apply()

    fun status(context: Context): Int {
        val manager = context.getSystemService(BiometricManager::class.java) ?: return BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
    }

    fun isAvailable(context: Context): Boolean {
        val manager = context.getSystemService(BiometricManager::class.java) ?: return false
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticate(
        context: Context,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit,
        onDismiss: () -> Unit = {},
    ): CancellationSignal? {
        if (!isAvailable(context)) {
            onFailure(context.getString(R.string.bio_unavailable))
            return null
        }
        val cipher = try {
            createCipher()
        } catch (e: KeyPermanentlyInvalidatedException) {
            onFailure(context.getString(R.string.bio_changed))
            return null
        } catch (e: Exception) {
            onFailure(context.getString(R.string.bio_failed))
            return null
        }

        val signal = CancellationSignal()
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val dismissed = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                if (dismissed) onDismiss() else onFailure(errString.toString())
            }
        }
        return try {
            BiometricPrompt.Builder(context)
                .setTitle(context.getString(R.string.app_name))
                .setNegativeButton(context.getString(R.string.bio_use_password), context.mainExecutor) { _, _ -> }
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build()
                .authenticate(BiometricPrompt.CryptoObject(cipher), signal, context.mainExecutor, callback)
            signal
        } catch (e: Exception) {
            onFailure(context.getString(R.string.bio_failed))
            null
        }
    }

    /** Вхід за паролем заново дозволяє поточний набір відбитків. */
    fun resetAfterPassword() {
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.apply {
                deleteEntry(KEY_ALIAS)
                deleteEntry(OLD_KEY_ALIAS)
            }
        }
    }

    private fun createCipher(): Cipher {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                .setInvalidatedByBiometricEnrollment(true)
                .build()
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(spec)
                generateKey()
            }
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, keyStore.getKey(KEY_ALIAS, null) as java.security.Key)
        }
    }
}
