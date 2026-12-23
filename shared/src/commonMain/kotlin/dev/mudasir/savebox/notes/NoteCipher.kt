package dev.mudasir.savebox.notes

/** Whether this device can hold protected notes at all. */
enum class VaultAvailability {
    READY,

    /** The Keystore key requires a screen lock (PIN, pattern, password or biometrics). */
    NO_SCREEN_LOCK,
}

/** Why an encrypt/decrypt didn't happen. */
sealed class VaultException(message: String) : Exception(message) {
    /** The key is usable only shortly after you unlock with fingerprint/face/PIN. */
    class AuthRequired : VaultException("authentication required")

    /** The key was destroyed (e.g. the screen lock was removed); existing protected notes can't be read. */
    class KeyLost : VaultException("key permanently invalidated")

    /** Data isn't a protected-note blob we wrote (corrupt or from another key). */
    class Corrupt : VaultException("cannot decrypt")
}

/**
 * Encrypts protected notes. Android implements it with an AES-256-GCM key inside the Keystore that
 * can only be used for a short time after the user authenticates, so the key never touches app
 * memory or disk and is never backed up.
 */
interface NoteCipher {
    fun availability(): VaultAvailability

    /** Shows the system fingerprint/face/PIN prompt. True when the user passed it. */
    suspend fun authenticate(): Boolean

    /** @throws VaultException */
    fun encrypt(plain: ByteArray): ByteArray

    /** @throws VaultException */
    fun decrypt(blob: ByteArray): ByteArray
}
