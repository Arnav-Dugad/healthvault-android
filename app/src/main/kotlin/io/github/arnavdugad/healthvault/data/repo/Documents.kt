package io.github.arnavdugad.healthvault.data.repo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.doc.DocReader
import io.github.arnavdugad.healthvault.core.doc.DocSuggestion
import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.core.lab.Reading
import io.github.arnavdugad.healthvault.core.scan.Enhance
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.data.vault.Stored
import io.github.arnavdugad.healthvault.ocr.Ocr
import io.github.arnavdugad.healthvault.pdf.PdfPages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

sealed interface Imported { val id: String; data class New(override val id: String) : Imported; data class Duplicate(override val id: String, val exact: Boolean) : Imported }
class UnsupportedFileException : IOException("This kind of file is not supported.")

/** One photographed page: the untouched picture and the straightened, cleaned copy. */
data class ScannedPage(val original: Stored, val image: Stored)

@Singleton
class Documents @Inject constructor(
    @ApplicationContext private val context: Context, private val dao: DocumentDao, private val vault: FileVault, private val pdf: PdfPages, private val ocr: Ocr,
    private val settings: Settings, private val people: People, private val index: Indexer,
) {
    val all: Flow<List<Document>> = people.now.flatMapLatest { dao.all(it.ids) }
    val inbox: Flow<List<Document>> = dao.inbox()
    fun watch(id: String) = dao.watch(id)
    fun pages(id: String) = dao.pages(id)
    suspend fun get(id: String) = dao.get(id)
    suspend fun titles(ids: List<String>): Map<String, String> = ids.distinct().mapNotNull { dao.get(it) }.associate { it.id to it.title }
    suspend fun pageList(id: String) = dao.pageList(id)
    suspend fun star(id: String, on: Boolean) = dao.star(id, on)

    // ---- bringing documents in ------------------------------------------------------------------------------------

    /** The name and type another app claims are not trusted. The first bytes decide what a file is. */
    suspend fun import(uri: Uri): Imported = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        val head = ByteArray(16); cr.openInputStream(uri)?.use { it.read(head) } ?: throw IOException("The file cannot be opened.")
        val isPdf = String(head, Charsets.ISO_8859_1).contains("%PDF")
        val mime = when {
            isPdf -> "application/pdf"
            head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> "image/jpeg"
            String(head, 1, 3, Charsets.ISO_8859_1) == "PNG" -> "image/png"
            String(head, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> "image/heif"
            else -> throw UnsupportedFileException()
        }
        val stored = vault.put(cr.openInputStream(uri)!!, if (isPdf) MAX_PDF else MAX_IMAGE)
        dao.byHash(stored.sha256)?.let { vault.delete(stored.name); return@withContext Imported.Duplicate(it.id, true) }
        val today = Indexer.today()
        try {
            if (isPdf) {
                val n = pdf.count(stored.name).coerceAtMost(MAX_PAGES)
                val d = Document(day = today, source = DocSource.PDF, mime = mime, file = stored.name, pages = n, bytes = stored.bytes, sha256 = stored.sha256)
                dao.save(d); dao.savePages((0 until n).map { Page(documentId = d.id, number = it) }); start(d.id); Imported.New(d.id)
            } else {
                val small = decode(stored.name, 480) ?: throw UnsupportedFileException()
                val hash = hash(small)
                val twin = dao.hashed().firstOrNull { it.pages == 1 && Enhance.hamming(it.imageHash!!, hash) <= 4 }
                val d = Document(day = today, source = DocSource.IMAGE, mime = mime, pages = 1, bytes = stored.bytes, sha256 = stored.sha256, imageHash = hash)
                dao.save(d); dao.savePages(listOf(Page(documentId = d.id, number = 0, original = stored.name))); start(d.id)
                if (twin != null) Imported.Duplicate(d.id, false) else Imported.New(d.id)
            }
        } catch (e: Throwable) { if (dao.byHash(stored.sha256) == null) vault.delete(stored.name); throw e }
    }

    suspend fun addScan(pages: List<ScannedPage>): String = withContext(Dispatchers.IO) {
        val sha = MessageDigest.getInstance("SHA-256").apply { pages.forEach { update(it.original.sha256.toByteArray()) } }.digest().joinToString("") { "%02x".format(it) }
        val d = Document(day = Indexer.today(), source = DocSource.SCAN, mime = "image/jpeg", pages = pages.size, bytes = pages.sumOf { it.original.bytes + it.image.bytes }, sha256 = sha, imageHash = decode(pages[0].image.name, 480)?.let(::hash))
        dao.save(d); dao.savePages(pages.mapIndexed { i, p -> Page(documentId = d.id, number = i, original = p.original.name, image = p.image.name) }); start(d.id); d.id
    }

    private fun hash(b: Bitmap): Long { val s = Bitmap.createScaledBitmap(b, 9, 8, true); val px = IntArray(72); s.getPixels(px, 0, 9, 0, 0, 9, 8); return Enhance.dHash(IntArray(72) { val p = px[it]; ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8 }) }

    fun start(id: String, fresh: Boolean = false) { WorkManager.getInstance(context).enqueueUniqueWork("read-$id", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReadWorker>().setInputData(workDataOf("id" to id, "fresh" to fresh)).setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()) }
    /** After the reader has learned something new, documents that came as PDF are gone over once more. Confirmed results stay as they are. */
    suspend fun renew() { if (settings.now().reader >= READER) return; dao.ids().mapNotNull { dao.get(it) }.filter { it.file != null }.forEach { start(it.id, fresh = true) }; settings.update { it.copy(reader = READER) } }
    /** Picks up documents whose reading was cut short, for example because the phone was switched off. */
    suspend fun resume() = dao.unread().forEach { start(it.id) }

    /**
     * Takes the text a PDF carries first: it is exact and there within moments. Pictures are only read where that leaves a doubt.
     * Every page is saved as soon as it is done, so a long document survives being interrupted. With [fresh], finished pages are read anew.
     */
    suspend fun read(id: String, fresh: Boolean = false) {
        val d = dao.get(id) ?: return
        dao.ocr(id, OcrState.RUNNING)
        val hindi = settings.now().readHindi; var failed = 0; val left = dao.pageList(id).filter { fresh || it.layout == null }
        suspend fun keep(p: Page, l: PageLayout) = dao.savePages(listOf(p.copy(text = if (p.edited) p.text else l.text(), layout = AppJson.encodeToString(l), seen = null)))
        val own = if (d.file == null) emptyMap() else left.associate { it.number to pdf.text(d.file, it.number) }
        left.forEach { p -> own[p.number]?.takeIf { !Reading.doubtful(it, p.number) }?.let { keep(p, it) } }
        for (p in left.filter { Reading.doubtful(own[it.number], it.number) }) {
            try {
                val image = page(d, p, 2200, cached = false)
                if (p.number == 0 && d.thumb == null) thumb(d, image)
                keep(p, Reading.combine(own[p.number], ocr.read(image, hindi)))
            } catch (e: CancellationException) { throw e } catch (_: Exception) { own[p.number]?.let { keep(p, it) } ?: failed++ }
        }
        dao.ocr(id, if (failed == d.pages) OcrState.FAILED else OcrState.DONE)
        dao.get(id)?.let { index.document(it, dao.pageList(id)) }
    }

    private suspend fun thumb(d: Document, b: Bitmap) { val s = Bitmap.createScaledBitmap(b, 360, (360f * b.height / b.width).toInt().coerceIn(120, 900), true); dao.thumb(d.id, vault.put { s.compress(Bitmap.CompressFormat.JPEG, 82, it) }.name) }

    // ---- looking at documents -------------------------------------------------------------------------------------

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 6).toInt()) { override fun sizeOf(k: String, b: Bitmap) = b.allocationByteCount / 1024 }

    private fun decode(name: String, width: Int): Bitmap? = runCatching {
        val bytes = vault.open(name).use { it.readBytes() }
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { dec, info, _ -> dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val w = info.size.width; if (w > width) dec.setTargetSize(width, (info.size.height.toLong() * width / w).toInt().coerceAtLeast(1)) }
    }.getOrNull()

    suspend fun image(name: String, width: Int): Bitmap? = cache["$name@$width"] ?: withContext(Dispatchers.IO) { decode(name, width)?.also { cache.put("$name@$width", it) } }

    suspend fun page(d: Document, p: Page, width: Int, original: Boolean = false, cached: Boolean = true): Bitmap {
        val key = "${p.id}@$width$original"
        cache[key]?.let { return it }
        val b = if (d.file != null) pdf.render(d.file, p.number, width) else withContext(Dispatchers.IO) { decode((if (original) p.original else null) ?: p.image ?: p.original ?: throw IOException("No picture"), width) } ?: throw IOException("The page cannot be shown.")
        if (cached) cache.put(key, b)
        return b
    }
    fun forget() = cache.evictAll()

    // ---- filing ----------------------------------------------------------------------------------------------------

    suspend fun layouts(id: String): List<PageLayout> = withContext(Dispatchers.Default) { dao.pageList(id).map { p -> p.layout?.let { runCatching { AppJson.decodeFromString<PageLayout>(it) }.getOrNull() } ?: PageLayout(1000f, 1414f, emptyList()) } }
    suspend fun suggest(id: String): DocSuggestion = layouts(id).let { l -> withContext(Dispatchers.Default) { DocReader.read(l) } }

    suspend fun save(d: Document) { dao.save(d.copy(updatedAt = System.currentTimeMillis())); index.document(d, dao.pageList(d.id)) }
    suspend fun saveText(p: Page, text: String) { dao.savePages(listOf(p.copy(text = text, edited = true))); dao.get(p.documentId)?.let { index.document(it, dao.pageList(it.id)) } }

    suspend fun delete(id: String) {
        val d = dao.get(id) ?: return; val pages = dao.pageList(id)
        dao.delete(id); index.remove(id)
        withContext(Dispatchers.IO) { pages.forEach { vault.delete(it.original); vault.delete(it.image) }; vault.delete(d.file); vault.delete(d.thumb) }
        index.rebuild()
    }
    suspend fun sweep() = withContext(Dispatchers.IO) { vault.sweep(dao.usedFiles().toSet()) }

    companion object { const val MAX_PDF = 200L * 1024 * 1024; const val MAX_IMAGE = 60L * 1024 * 1024; const val MAX_PAGES = 400; private const val READER = 2 }
}

@HiltWorker
class ReadWorker @AssistedInject constructor(@Assisted c: Context, @Assisted p: WorkerParameters, private val documents: Documents, private val labs: Labs) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result { val id = inputData.getString("id") ?: return Result.failure(); if (inputData.getBoolean("fresh", false)) labs.reread(id) else documents.read(id); return Result.success() }
}
