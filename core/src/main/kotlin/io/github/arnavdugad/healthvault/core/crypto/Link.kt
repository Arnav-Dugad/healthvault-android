package io.github.arnavdugad.healthvault.core.crypto

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The other side does not hold the secret from the QR code. */
class StrangerException : IOException("The other phone could not prove that it has seen the code.")

/** What the QR code of one phone tells the other: where it listens, and a secret that is made for this one meeting. */
class Invitation(val hosts: List<String>, val port: Int, val secret: ByteArray) {
    fun text() = "$PREFIX${hosts.joinToString(",")}:$port:${Base64.getUrlEncoder().withoutPadding().encodeToString(secret)}"
    companion object {
        private const val PREFIX = "HVSYNC1:"; const val SECRET = 32
        private val IP = Regex("(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?!$)|$)){4}")
        /** Only addresses inside a home network are accepted, so that a foreign code cannot send anybody's records out into the internet. */
        fun home(ip: String): Boolean { if (!IP.matches(ip)) return false; val (a, b) = ip.split('.').map { it.toInt() }; return a == 10 || a == 192 && b == 168 || a == 172 && b in 16..31 || a == 169 && b == 254 }
        fun parse(s: String): Invitation? { if (!s.startsWith(PREFIX) || s.length > 300) return null; val p = s.removePrefix(PREFIX).split(':'); if (p.size != 3) return null
            val hosts = p[0].split(','); val port = p[1].toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null; val key = runCatching { Base64.getUrlDecoder().decode(p[2]) }.getOrNull()?.takeIf { it.size == SECRET } ?: return null
            return if (hosts.isEmpty() || hosts.size > 6 || !hosts.all(::home)) null else Invitation(hosts, port, key) }
    }
}

/**
 * How two phones start to talk. Both mix the secret of the QR code with a key they agree on for this connection alone, so that
 * neither somebody on the same network nor somebody who learns the code later can read what was sent. Each side proves that it
 * knows the secret before the other sends anything of its own.
 */
object Link {
    private val MAGIC = "HVL1".toByteArray(); private const val NONCE = 32; private const val PUBLIC = 44
    fun meet(input: InputStream, output: OutputStream, secret: ByteArray, host: Boolean): Channel {
        val i = DataInputStream(input); val pair = KeyPairGenerator.getInstance("XDH").generateKeyPair(); val pub = pair.public.encoded; check(pub.size == PUBLIC)
        val mine = MAGIC + VaultCrypto.randomBytes(NONCE) + pub; val theirs = ByteArray(mine.size)
        fun hear() { try { i.readFully(theirs) } catch (_: EOFException) { throw StrangerException() }; if (!theirs.copyOf(MAGIC.size).contentEquals(MAGIC)) throw StrangerException() }
        fun say(b: ByteArray) { output.write(b); output.flush() }
        if (host) { hear(); say(mine) } else { say(mine); hear() }
        val shared = KeyAgreement.getInstance("XDH").run { init(pair.private); doPhase(KeyFactory.getInstance("XDH").generatePublic(X509EncodedKeySpec(theirs.copyOfRange(MAGIC.size + NONCE, theirs.size))), true); generateSecret() }
        val told = MessageDigest.getInstance("SHA-256").digest(if (host) theirs + mine else mine + theirs); val root = secret + shared
        fun key(what: String) = Kdf.hkdf(root, told, "healthvault link $what")
        val guest = key("guest proof"); val owner = key("host proof")
        fun prove(k: ByteArray) = say(Kdf.hmac(k, told))
        fun test(k: ByteArray) { val p = ByteArray(32); try { i.readFully(p) } catch (_: EOFException) { throw StrangerException() }; if (!MessageDigest.isEqual(p, Kdf.hmac(k, told))) throw StrangerException() }
        if (host) { test(guest); prove(owner) } else { prove(guest); test(owner) }
        val up = key("guest to host"); val down = key("host to guest"); shared.fill(0); root.fill(0)
        return Channel(i, output, if (host) down else up, if (host) up else down)
    }
}

/** Messages of any length in both directions, cut into pieces that are encrypted, numbered and marked where a message ends. */
class Channel(private val input: DataInputStream, private val output: OutputStream, send: ByteArray, receive: ByteArray) {
    private val out = SecretKeySpec(send, "AES"); private val inn = SecretKeySpec(receive, "AES"); private var sent = 0L; private var got = 0L
    private fun crypt(mode: Int, key: SecretKeySpec, n: Long, head: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putLong(4, n).array())); updateAAD(head) }
    private fun head(size: Int, last: Boolean) = ByteBuffer.allocate(4).putInt(if (last) size or LAST else size).array()

    /** One message. It is complete once the stream has been closed; the connection stays open. */
    fun send(): OutputStream = object : OutputStream() {
        private val buffer = ByteArray(CHUNK); private var used = 0; private var closed = false
        private fun piece(last: Boolean) { val h = head(used + TAG, last); val c = crypt(Cipher.ENCRYPT_MODE, out, sent++, h).doFinal(buffer, 0, used); output.write(h); output.write(c); used = 0 }
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) { var o = off; var left = len; while (left > 0) { if (used == CHUNK) piece(false); val n = minOf(left, CHUNK - used); b.copyInto(buffer, used, o, o + n); used += n; o += n; left -= n } }
        override fun close() { if (closed) return; closed = true; piece(true); output.flush(); buffer.fill(0) }
    }
    /** The next message. A connection that ends in the middle of it is an error, never a short message. */
    fun receive(): InputStream = object : InputStream() {
        private var plain = ByteArray(0); private var at = 0; private var last = false
        private fun next(): Boolean { if (last) return false; val h = ByteArray(4); input.readFully(h); val v = ByteBuffer.wrap(h).int; last = v and LAST != 0; val size = v and LAST.inv(); if (size !in TAG..CHUNK + TAG) throw IOException("Not a HealthVault message.")
            val c = ByteArray(size); input.readFully(c); plain = try { crypt(Cipher.DECRYPT_MODE, inn, got++, h).doFinal(c) } catch (_: AEADBadTagException) { throw WrongKeyException() }; at = 0; return true }
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int { if (len == 0) return 0; while (at == plain.size) if (!next()) return -1; val n = minOf(len, plain.size - at); plain.copyInto(b, off, at, at + n); at += n; return n }
        /** Reads what is left, so that the message after this one can begin. */
        override fun close() { val b = ByteArray(8192); while (read(b, 0, b.size) >= 0) Unit; plain.fill(0) }
    }
    fun send(b: ByteArray) = send().use { it.write(b) }
    fun receive(limit: Int): ByteArray = receive().let { s -> val b = s.readNBytes(limit + 1); if (b.size > limit) throw IOException("The message is too long."); b }
    private companion object { const val CHUNK = 64 * 1024; const val TAG = 16; const val LAST = 1 shl 30 }
}
