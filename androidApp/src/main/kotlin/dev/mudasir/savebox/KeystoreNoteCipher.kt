package dev.mudasir.savebox

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.mudasir.savebox.notes.NoteCipher
import dev.mudasir.savebox.notes.VaultAvailability
import dev.mudasir.savebox.notes.VaultException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/**
 * Protected notes: AES-256-GCM with a key generated inside the Android Keystore (hardware-backed
 * where the phone has it). The key can't be exported, isn't included in backups, and only works for
 * [AUTH_VALIDITY_SECONDS] after you unlock with fingerprint, face or your screen-lock PIN.
 *
 * Blob layout: [VERSION][12-byte IV][ciphertext + 16-byte tag].
 */
class KeystoreNoteCipher(
    private val context: Context,
    /** The visible activity, for the system prompt. */
    private val activity: () -> FragmentActivity?,
) : NoteCipher {

    override fun availability(): VaultAvailability {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return if (keyguard?.isDeviceSecure == true) VaultAvailability.READY else VaultAvailability.NO_SCREEN_LOCK
    }

    override suspend fun authenticate(): Boolean = withContext(Dispatchers.Main) {
        val host = activity() ?: return@withContext false
        suspendCancellableCoroutine { cont ->
            val prompt = BiometricPrompt(
                host,
                ContextCompat.getMainExecutor(host),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (cont.isActive) cont.resume(false)
                    }
                    // onAuthenticationFailed = one bad finger; the prompt stays up, so keep waiting.
                },
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock protected notes")
                .setSubtitle("Use your fingerprint, face or screen lock")
                .setAllowedAuthenticators(allowedAuthenticators())
                .build()
            prompt.authenticate(info)
            cont.invokeOnCancellation { prompt.cancelAuthentication() }
        }
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        guard { cipher.init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = guard { cipher.doFinal(plain) }
        return byteArrayOf(VERSION) + cipher.iv + sealed
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        if (blob.size <= 1 + IV_BYTES || blob[0] != VERSION) throw VaultException.Corrupt()
        val iv = blob.copyOfRange(1, 1 + IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        guard { cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv)) }
        return guard { cipher.doFinal(blob, 1 + IV_BYTES, blob.size - 1 - IV_BYTES) }
    }

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (_: UserNotAuthenticatedException) {
        throw VaultException.AuthRequired()
    } catch (_: KeyPermanentlyInvalidatedException) {
        throw VaultException.KeyLost()
    } catch (_: AEADBadTagException) {
        throw VaultException.Corrupt()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            // Adding a new fingerprint shouldn't destroy your notes; removing the screen lock still does.
            .setInvalidatedByBiometricEnrollment(false)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(
                        AUTH_VALIDITY_SECONDS,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(AUTH_VALIDITY_SECONDS)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    /** Android 11+ allows "strong biometric or PIN" in one prompt; 9–10 only allow it with weak biometrics. */
    private fun allowedAuthenticators(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "savebox.protected-notes.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val AUTH_VALIDITY_SECONDS = 60
    }
}
