package io.github.arnavdugad.healthvault

import io.github.arnavdugad.healthvault.data.repo.rangeStatus
import android.net.Uri
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.Imported
import io.github.arnavdugad.healthvault.data.repo.UnsupportedFileException
import io.github.arnavdugad.healthvault.export.Section
import io.github.arnavdugad.healthvault.export.SummaryRequest
import io.github.arnavdugad.healthvault.pdf.PdfUnreadable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** From a file to a confirmed result, on the device's own text recognition and PDF reader. */
class PipelineTest {
    @Before fun start() = fresh()
    private suspend fun throws(what: Class<out Throwable>, f: suspend () -> Unit) { try { f() } catch (e: Throwable) { assertTrue("was $e", what.isInstance(e)); return }; fail("nothing was thrown") }

    private suspend fun follow(uri: Uri) {
        val p = person(); val id = (parts.documents.import(uri) as Imported.New).id; val d = read(id); assertEquals(OcrState.DONE, d.ocr); assertNull("nobody was asked yet", d.profileId)
        val s = parts.documents.suggest(id); assertEquals(LocalDate.of(2026, 12, 2), s.date?.value); assertTrue(s.patient?.value.orEmpty().contains("Kavita"))
        val filed = d.copy(profileId = p.id, day = LocalDate.of(2026, 12, 2).toEpochDay(), title = "Blood test", hospital = "Sunrise Diagnostics"); parts.documents.save(filed); assertEquals(3, parts.labs.extract(filed))
        assertTrue("unconfirmed results stay out of charts", parts.labs.confirmed.first().isEmpty())
        val l = parts.labs.ofDocument(id).first().associateBy { it.code }; assertEquals(setOf(11.4, 0.82, 3.10), l.values.map { it.value }.toSet()); val hb = l.values.first { it.value == 11.4 }; assertEquals(12.0, hb.low!!, 0.0); assertEquals(15.0, hb.high!!, 0.0); assertNotNull(hb.box)
        parts.labs.confirmAll(l.values.toList()); val c = parts.labs.confirmed.first(); assertEquals(3, c.size); assertTrue(parts.search.run("haemoglobin").hits.isNotEmpty())
        val r = parts.librarian.forQuestion("What was the last haemoglobin?", 9000).facts.single { it.value == "11.4 g/dL" }; assertEquals(id, r.document); assertEquals(RangeStatus.BELOW, r.status)
    }
    @Test fun pdfToConfirmedResult() = runBlocking { follow(pdf()) }
    @Test fun photoToConfirmedResult() = runBlocking { follow(picture()) }

    @Test fun theSameFileIsNoticed() = runBlocking { val first = parts.documents.import(pdf()); val again = parts.documents.import(pdf(name = "copy.pdf").let { Uri.fromFile(File(app.cacheDir, "report.pdf")) }); assertTrue(again is Imported.Duplicate && again.exact); assertEquals(first.id, again.id) }
    @Test fun damagedAndForeignFilesAreRefused() = runBlocking {
        fun file(n: String, b: ByteArray) = Uri.fromFile(File(app.cacheDir, n).apply { writeBytes(b) })
        val before = parts.vault.names().size
        throws(PdfUnreadable::class.java) { parts.documents.import(file("broken.pdf", "%PDF-1.7\nthis is not a document".toByteArray())) }
        val good = File(pdf().path!!).readBytes(); throws(PdfUnreadable::class.java) { parts.documents.import(file("cut.pdf", good.copyOf(good.size / 3))) }
        throws(UnsupportedFileException::class.java) { parts.documents.import(file("run.pdf", ByteArray(5000) { 7 })) }; throws(UnsupportedFileException::class.java) { parts.documents.import(file("empty.jpg", ByteArray(0))) }
        assertEquals("refused files leave nothing behind", before, parts.vault.names().size)
    }
    @Test fun aLongDocumentIsReadPageByPage() = runBlocking { val id = parts.documents.import(pdf(24, "long.pdf")).id; val d = read(id, 55); assertEquals(24, d.pages); val t = parts.documents.pageList(id); assertEquals(24, t.size); assertTrue(t.last().text.contains("24")) }
    @Test fun summaryCsvAndFhirAreWritten() = runBlocking {
        val p = person(); parts.labs.confirm(LabResult(profileId = p.id, printedName = "Haemoglobin", code = "hb", valueText = "11.4", value = 11.4, unit = "g/dL", rangeText = "12.0 - 15.0", low = 12.0, high = 15.0, day = LocalDate.now().toEpochDay()))
        val f = parts.exporter.summary(SummaryRequest(p, null, LocalDate.now(), Section.entries.toSet())); assertTrue(f.readBytes().decodeToString().startsWith("%PDF")); assertTrue(parts.exporter.fhir(p).readText().contains("\"resourceType\"")); assertTrue(parts.exporter.json(p).readText().contains("Haemoglobin")); val l = parts.labs.confirmed.first(); assertEquals(RangeStatus.BELOW, l.single().rangeStatus); assertTrue(parts.exporter.resultsCsv(p, l).readText().contains("11.4"))
    }
    @Test fun aTestNameFindsPapersThatMentionIt() = runBlocking { val p = person(); val id = parts.documents.import(pdf()).id; read(id, 40); parts.documents.save(parts.documents.get(id)!!.copy(profileId = p.id, title = "Report")); val h = parts.search.run("haemoglobin").hits; assertTrue("$h", h.any { it.refId == id }) }
}
