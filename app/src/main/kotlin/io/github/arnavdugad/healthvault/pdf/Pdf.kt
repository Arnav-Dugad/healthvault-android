package io.github.arnavdugad.healthvault.pdf

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.IBinder
import android.os.ParcelFileDescriptor
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.data.vault.FileVault
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * PDFs come from anywhere, and PDF parsers are a classic way in. This service runs in an isolated process: it has no
 * permissions, no network, no access to the app's files, and only ever sees the one descriptor it is handed.
 */
class PdfService : Service() {
    private val binder = object : IPdf.Stub() {
        override fun pages(pdf: ParcelFileDescriptor): Int = try { PdfRenderer(pdf).use { it.pageCount } } catch (_: SecurityException) { -2 } catch (_: Exception) { -1 }
        override fun render(pdf: ParcelFileDescriptor, page: Int, width: Int): Bitmap? = try {
            PdfRenderer(pdf).use { r ->
                if (page !in 0 until r.pageCount) return null
                r.openPage(page).use { p ->
                    val w = width.coerceIn(32, 3000); val h = (w.toLong() * p.height / p.width.coerceAtLeast(1)).toInt().coerceIn(32, 4800)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE); p.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                }
            }
        } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
        override fun text(pdf: ParcelFileDescriptor, page: Int): String? = try { PdfText.read(pdf, page) } catch (_: Exception) { null } catch (_: LinkageError) { null }
    }
    override fun onBind(intent: Intent?): IBinder = binder
}

class PdfUnreadable(val needsPassword: Boolean) : IOException(if (needsPassword) "This PDF is protected with a password." else "This PDF cannot be read.")

@Singleton
class PdfPages @Inject constructor(@ApplicationContext private val context: Context, private val vault: FileVault) {
    private val lock = Mutex()
    private var service: IPdf? = null
    private var link: ServiceConnection? = null
    /** The document that was looked at last stays open, so that turning pages does not decrypt the file again. */
    private var open: Pair<String, ParcelFileDescriptor>? = null

    private suspend fun connect(): IPdf {
        service?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        link?.let { runCatching { context.unbindService(it) } }
        val ready = CompletableDeferred<IPdf>()
        val c = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) { ready.complete(IPdf.Stub.asInterface(b)) }
            override fun onServiceDisconnected(n: ComponentName) { service = null }
            override fun onNullBinding(n: ComponentName) { ready.completeExceptionally(IOException("No PDF service")) }
        }
        link = c
        if (!context.bindService(Intent(context, PdfService::class.java), c, Context.BIND_AUTO_CREATE)) throw IOException("No PDF service")
        return withTimeout(8000) { ready.await() }.also { service = it }
    }
    private fun descriptor(file: String): ParcelFileDescriptor { open?.let { if (it.first == file) return it.second; it.second.close() }; open = null; return vault.descriptor(file).also { open = file to it } }

    suspend fun count(file: String): Int = withContext(Dispatchers.IO) { lock.withLock { val n = guard { it.pages(descriptor(file)) }; if (n < 0) throw PdfUnreadable(n == -2); n } }
    suspend fun render(file: String, page: Int, width: Int): Bitmap = withContext(Dispatchers.IO) { lock.withLock { guard { it.render(descriptor(file), page, width) } ?: throw PdfUnreadable(false) } }
    /** The page's own characters, exactly as the laboratory's program wrote them. Null for scans, and where the phone cannot read them. */
    suspend fun text(file: String, page: Int): PageLayout? = withContext(Dispatchers.IO) { lock.withLock { runCatching { guard { it.text(descriptor(file), page) } }.getOrNull()?.let(PdfText::parse) } }
    suspend fun close() = lock.withLock { open?.second?.close(); open = null; link?.let { runCatching { context.unbindService(it) } }; link = null; service = null }

    private suspend fun <T> guard(block: (IPdf) -> T): T = try { block(connect()) } catch (e: android.os.RemoteException) { service = null; throw PdfUnreadable(false) }
}
