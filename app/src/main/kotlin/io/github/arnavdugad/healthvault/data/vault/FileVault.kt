package io.github.arnavdugad.healthvault.data.vault

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.StatFs
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.crypto.VaultCrypto
import io.github.arnavdugad.healthvault.data.db.newId
import io.github.arnavdugad.healthvault.security.Keys
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

class LowStorageException : IOException("Not enough free storage.")
class TooLargeException : IOException("The file is too large.")
data class Stored(val name: String, val sha256: String, val bytes: Long)

/** Every document, page picture and photo lives here, encrypted. Names are random and say nothing. */
@Singleton
class FileVault @Inject constructor(@ApplicationContext private val context: Context, private val keys: Keys) {
    private val dir = File(context.filesDir, "vault").apply { mkdirs() }
    private val key by lazy { keys.files() }
    /** Plain copies for other apps, and nothing else. Emptied on every start and shortly after sharing. */
    private val shared = File(context.cacheDir, "shared").apply { mkdirs() }

    fun put(limit: Long = Long.MAX_VALUE, write: (OutputStream) -> Unit): Stored {
        if (StatFs(dir.path).availableBytes < 25_000_000L) throw LowStorageException()
        val name = newId(); val tmp = File(dir, "$name.tmp"); val digest = MessageDigest.getInstance("SHA-256"); var n = 0L
        try {
            VaultCrypto.encrypt(key, tmp.outputStream().buffered(1 shl 17)).use { enc ->
                write(object : OutputStream() {
                    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                    override fun write(b: ByteArray, off: Int, len: Int) { n += len; if (n > limit) throw TooLargeException(); digest.update(b, off, len); enc.write(b, off, len) }
                })
            }
            if (!tmp.renameTo(File(dir, name))) throw IOException("Could not save the file.")
        } catch (e: Throwable) { tmp.delete(); throw e }
        return Stored(name, digest.digest().joinToString("") { "%02x".format(it) }, n)
    }
    fun put(input: InputStream, limit: Long = Long.MAX_VALUE) = put(limit) { o -> input.use { it.copyTo(o, 1 shl 16) } }

    fun open(name: String): InputStream = VaultCrypto.decrypt(key, file(name).inputStream().buffered(1 shl 17))
    fun exists(name: String) = file(name).exists()
    fun delete(name: String?) { if (name != null) file(name).delete() }
    fun size() = dir.listFiles()?.sumOf { it.length() } ?: 0L
    fun names(): List<String> = dir.list()?.filterNot { it.endsWith(".tmp") } ?: emptyList()
    fun clear() { dir.deleteRecursively(); dir.mkdirs(); clearShared() }

    private fun file(name: String): File { require(name.matches(Regex("[0-9a-fA-F-]{36}"))) { "Bad file name" }; return File(dir, name) }

    /**
     * A seekable descriptor for the PDF renderer. The plain file is unlinked before it is even used, so it has no name
     * that anything could open, and the system frees it when the descriptor closes.
     */
    fun descriptor(name: String): ParcelFileDescriptor {
        val tmp = File.createTempFile("view", null, context.cacheDir)
        try {
            val fd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_WRITE)
            tmp.delete()
            try { ParcelFileDescriptor.AutoCloseOutputStream(fd.dup()).use { o -> open(name).use { it.copyTo(o, 1 shl 16) } }; android.system.Os.lseek(fd.fileDescriptor, 0, android.system.OsConstants.SEEK_SET) } catch (e: Throwable) { fd.close(); throw e }
            return fd
        } finally { tmp.delete() }
    }

    fun shareFile(displayName: String): File { val safe = displayName.replace(Regex("[^\\p{L}\\p{M}\\p{N} ._-]"), "").trim().take(60).ifEmpty { "HealthVault" }; return File(File(shared, newId()).apply { mkdirs() }, safe) }
    fun uri(file: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    fun clearShared(olderThan: Long = 0) { shared.listFiles()?.filter { olderThan == 0L || it.lastModified() < System.currentTimeMillis() - olderThan }?.forEach { it.deleteRecursively() } }
    fun sweep(used: Set<String>) { dir.listFiles()?.filter { it.name.endsWith(".tmp") || it.name !in used && it.lastModified() < System.currentTimeMillis() - 86_400_000L }?.forEach { it.delete() } }
}
