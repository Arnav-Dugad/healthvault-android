package io.github.arnavdugad.healthvault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.db.Document
import io.github.arnavdugad.healthvault.data.db.OcrState
import io.github.arnavdugad.healthvault.data.db.Profile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File

/** All names and numbers in the tests are invented. */
val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
val parts: Parts get() = Parts.of(app)
fun shell(c: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(c).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString() }

fun fresh(onboarded: Boolean = true) = runBlocking {
    parts.ai.pretend(null, null)
    parts.db.clearAllTables(); parts.vault.clear(); parts.settings.clear(); parts.settings.update { it.copy(onboarded = onboarded, blockScreenshots = false, autoUpdate = false) }; parts.lock.unlock()
    parts.people.now.first { it.everyone.isEmpty() }; parts.reminders.reschedule()
}
fun person(name: String = "Kavita Example", id: String = "kavita", r: Relation = Relation.SELF, position: Int = 0) = Profile(id, name, r, position = position).also { p -> runBlocking { parts.people.save(p); parts.people.now.first { a -> a.everyone.any { it.id == id } } } }

fun lines(c: Canvas, scale: Float, rows: List<List<Pair<Float, String>>>) { val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f * scale; typeface = Typeface.SANS_SERIF }; rows.forEachIndexed { i, r -> r.forEach { (x, t) -> c.drawText(t, x * scale, (60 + i * 24) * scale, p) } } }
val REPORT = listOf(listOf(40f to "Sunrise Diagnostics"), listOf(40f to "Patient Name : Kavita Example", 340f to "Collected : 02/12/2026"), listOf(40f to "Test Name", 230f to "Result", 310f to "Unit", 420f to "Bio. Ref. Interval"),
    listOf(40f to "Haemoglobin", 230f to "11.4", 310f to "g/dL", 420f to "12.0 - 15.0"), listOf(40f to "Creatinine", 230f to "0.82", 310f to "mg/dL", 420f to "0.60 - 1.10"), listOf(40f to "TSH", 230f to "3.10", 310f to "uIU/mL", 420f to "0.35 - 4.94"))

fun picture(name: String = "page.jpg"): Uri { val b = Bitmap.createBitmap(1785, 2526, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(Color.WHITE); lines(c, 3f, REPORT); return Uri.fromFile(File(app.cacheDir, name).also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } }) }
fun pdf(pages: Int = 1, name: String = "report.pdf"): Uri { val d = PdfDocument(); repeat(pages) { i -> val p = d.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create()); lines(p.canvas, 1f, REPORT + listOf(listOf(40f to "Page ${i + 1} of $pages"))); d.finishPage(p) }; return Uri.fromFile(File(app.cacheDir, name).also { f -> f.outputStream().use(d::writeTo); d.close() }) }

suspend fun read(id: String, seconds: Int = 40): Document { repeat(seconds * 10) { val d = parts.documents.get(id)!!; if (d.ocr == OcrState.DONE || d.ocr == OcrState.FAILED) return d; delay(100) }; error("The pages were not read in time") }
