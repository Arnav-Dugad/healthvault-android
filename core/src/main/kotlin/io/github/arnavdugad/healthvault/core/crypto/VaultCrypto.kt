package io.github.arnavdugad.healthvault.core.crypto

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongKeyException : IOException("The key does not open this file, or the file was changed.")

object Kdf {
    fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    /** HKDF-SHA256 (RFC 5869). */
    fun hkdf(secret: ByteArray, salt: ByteArray, info: String, length: Int = 32): ByteArray {
        val prk = hmac(if (salt.isEmpty()) ByteArray(32) else salt, secret)
        val out = ByteArray(length); var block = ByteArray(0); var at = 0; var i = 1
        while (at < length) {
            block = hmac(prk, block + info.toByteArray() + i.toByte())
            val n = minOf(block.size, length - at)
            block.copyInto(out, at, 0, n); at += n; i++
        }
        return out
    }

    fun password(password: CharArray, salt: ByteArray, iterations: Int, length: Int = 32): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, length * 8)
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
}

/**
 * Files of any size with AES-256-GCM, without ever holding the whole file. The file is cut into 64 KB chunks. Each has
 * its own tag, and its nonce holds the chunk number and a "last chunk" mark, so chunks cannot be reordered, dropped or
 * cut off without the reader noticing. Every file has its own key, derived from the vault key and a random salt.
 */
object VaultCrypto {
    const val CHUNK = 64 * 1024
    private const val TAG = 16
    private const val SALT = 16
    private val MAGIC = "HVF1".toByteArray()
    private val random = SecureRandom()

    fun randomBytes(n: Int) = ByteArray(n).also(random::nextBytes)

    fun encrypt(key: ByteArray, out: OutputStream): OutputStream = Writer(key, out)
    fun decrypt(key: ByteArray, input: InputStream): InputStream = Reader(key, input)

    private fun nonce(index: Long, last: Boolean) = ByteBuffer.allocate(12).putInt(0, 0).putLong(3, index).put(11, if (last) 1 else 0).array()
    private fun cipher(mode: Int, key: SecretKeySpec, index: Long, last: Boolean) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG * 8, nonce(index, last))); updateAAD(MAGIC) }

    private class Writer(master: ByteArray, private val out: OutputStream) : OutputStream() {
        private val buffer = ByteArray(CHUNK); private var used = 0; private var index = 0L; private var closed = false
        private val key: SecretKeySpec
        init { val salt = randomBytes(SALT); key = SecretKeySpec(Kdf.hkdf(master, salt, "healthvault file"), "AES"); out.write(MAGIC); out.write(salt) }
        override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off; var left = len
            while (left > 0) {
                // A full buffer is only sent once more data arrives, because the last chunk is marked as such.
                if (used == CHUNK) flushChunk(false)
                val n = minOf(left, CHUNK - used); System.arraycopy(b, o, buffer, used, n); used += n; o += n; left -= n
            }
        }
        private fun flushChunk(last: Boolean) { out.write(cipher(Cipher.ENCRYPT_MODE, key, index++, last).doFinal(buffer, 0, used)); used = 0 }
        override fun flush() = out.flush()
        override fun close() { if (closed) return; closed = true; flushChunk(true); buffer.fill(0); out.close() }
    }

    private class Reader(master: ByteArray, private val input: InputStream) : InputStream() {
        private var ahead = ByteArray(CHUNK + TAG); private var aheadLen = 0
        private var plain = ByteArray(0); private var pos = 0; private var index = 0L; private var done = false
        private val key: SecretKeySpec
        init {
            val head = ByteArray(MAGIC.size + SALT)
            if (fill(head) != head.size || !head.copyOf(MAGIC.size).contentEquals(MAGIC)) throw IOException("Not a HealthVault file.")
            key = SecretKeySpec(Kdf.hkdf(master, head.copyOfRange(MAGIC.size, head.size), "healthvault file"), "AES")
            aheadLen = fill(ahead)
        }
        private fun fill(b: ByteArray): Int { var n = 0; while (n < b.size) { val r = input.read(b, n, b.size - n); if (r < 0) break; n += r }; return n }
        private fun next(): Boolean {
            if (done) return false
            if (aheadLen < TAG) throw EOFException("The file is cut off.")
            val now = ahead; val len = aheadLen
            ahead = ByteArray(CHUNK + TAG); aheadLen = if (len == now.size) fill(ahead) else 0
            val last = aheadLen == 0
            plain = try { cipher(Cipher.DECRYPT_MODE, key, index++, last).doFinal(now, 0, len) } catch (_: AEADBadTagException) { throw WrongKeyException() }
            pos = 0; done = last
            return true
        }
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos == plain.size) if (!next()) return -1
            val n = minOf(len, plain.size - pos); System.arraycopy(plain, pos, b, off, n); pos += n; return n
        }
        override fun available() = plain.size - pos
        override fun close() { plain.fill(0); input.close() }
    }
}

/** The outer shell of a backup: the password becomes a key, and that key opens a [VaultCrypto] stream. */
object BackupCrypto {
    const val ITERATIONS = 600_000
    private val MAGIC = "HVBK1".toByteArray()

    fun seal(password: CharArray, out: OutputStream, iterations: Int = ITERATIONS): OutputStream {
        val salt = VaultCrypto.randomBytes(16)
        out.write(MAGIC); out.write(ByteBuffer.allocate(4).putInt(iterations).array()); out.write(salt)
        return VaultCrypto.encrypt(Kdf.password(password, salt, iterations), out)
    }

    fun open(password: CharArray, input: InputStream): InputStream {
        val head = ByteArray(MAGIC.size + 4 + 16); var n = 0
        while (n < head.size) { val r = input.read(head, n, head.size - n); if (r < 0) throw IOException("Not a HealthVault backup."); n += r }
        if (!head.copyOf(MAGIC.size).contentEquals(MAGIC)) throw IOException("Not a HealthVault backup.")
        val iterations = ByteBuffer.wrap(head, MAGIC.size, 4).int
        // A hostile file must not be able to keep the phone busy for hours.
        if (iterations !in 10_000..5_000_000) throw IOException("Not a HealthVault backup.")
        return VaultCrypto.decrypt(Kdf.password(password, head.copyOfRange(MAGIC.size + 4, head.size), iterations), input)
    }
}
