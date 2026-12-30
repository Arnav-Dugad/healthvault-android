package io.github.arnavdugad.healthvault.security

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.crypto.Kdf
import io.github.arnavdugad.healthvault.core.crypto.VaultCrypto
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One random vault key opens everything. It is stored only in wrapped form, and the wrapping key never leaves the
 * Android Keystore. Database and file keys are derived from it, so neither can be used in place of the other.
 */
@Singleton
class Keys @Inject constructor(@ApplicationContext private val context: Context) {
    private val file get() = File(context.noBackupFilesDir, "vault.key")
    private val store: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private val vault: ByteArray by lazy { synchronized(LOCK) { read() ?: create() } }
    /** In SQLCipher's raw form. The key is random already, so stretching it like a password would only slow every start. */
    fun database(): ByteArray = "x'${Kdf.hkdf(vault, ByteArray(0), "healthvault database").joinToString("") { "%02x".format(it) }}'".toByteArray(Charsets.US_ASCII)
    fun files(): ByteArray = Kdf.hkdf(vault, ByteArray(0), "healthvault files")
    fun pin(): ByteArray = Kdf.hkdf(vault, ByteArray(0), "healthvault pin")

    private fun read(): ByteArray? {
        if (!file.exists()) return null
        val b = file.readBytes()
        val key = store.getKey(ALIAS, null) as? SecretKey ?: throw VaultKeyLostException()
        return try { Cipher.getInstance(MODE).run { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b, 0, 12)); doFinal(b, 12, b.size - 12) } } catch (e: Exception) { throw VaultKeyLostException(e) }
    }

    private fun create(): ByteArray {
        // A database without its key means something is badly wrong. Never paper over it with a new key.
        if (context.getDatabasePath(DB_NAME).exists()) throw VaultKeyLostException()
        val key = VaultCrypto.randomBytes(32)
        val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, wrapper()) }
        val out = c.iv + c.doFinal(key)
        val tmp = File(file.path + ".new"); tmp.outputStream().use { it.write(out); it.fd.sync() }
        check(tmp.renameTo(file))
        return key
    }

    private fun wrapper(): SecretKey {
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        fun make(strong: Boolean) = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).setIsStrongBoxBacked(strong).build()); generateKey()
        }
        return try { make(context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)) } catch (_: StrongBoxUnavailableException) { make(false) }
    }

    /** Crypto-erase: without this key nothing in the vault can ever be read again. */
    fun destroy() { file.delete(); runCatching { store.deleteEntry(ALIAS) } }

    companion object { private const val ALIAS = "healthvault.wrap"; private const val MODE = "AES/GCM/NoPadding"; const val DB_NAME = "health.db"; private val LOCK = Any() }
}

class VaultKeyLostException(cause: Throwable? = null) : IllegalStateException("The vault key cannot be opened on this phone.", cause)
