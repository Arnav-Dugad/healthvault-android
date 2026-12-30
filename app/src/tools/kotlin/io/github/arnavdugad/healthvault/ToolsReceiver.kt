package io.github.arnavdugad.healthvault

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.ThemeMode
import io.github.arnavdugad.healthvault.demo.SampleFamily
import io.github.arnavdugad.healthvault.security.AppLock
import androidx.room.withTransaction
import io.github.arnavdugad.healthvault.data.db.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** adb shell am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p <package> --es do sample|ocr|fill|search|layouts|light|dark|shots|bridge|noai|ask --es q "one|two" */
@AndroidEntryPoint
class ToolsReceiver : BroadcastReceiver() {
    @Inject lateinit var sample: SampleFamily; @Inject lateinit var settings: Settings; @Inject lateinit var scope: CoroutineScope; @Inject lateinit var lock: AppLock; @Inject lateinit var ai: io.github.arnavdugad.healthvault.ai.LocalAi; @Inject lateinit var ocr: io.github.arnavdugad.healthvault.ocr.Ocr
    override fun onReceive(context: Context, intent: Intent) { val what = intent.getStringExtra("do"); scope.launch { try { when (what) {
        "shots" -> settings.update { it.copy(blockScreenshots = false) }
        "sample" -> { settings.update { it.copy(blockScreenshots = false) }; val t = System.currentTimeMillis(); sample.load(); settings.update { it.copy(onboarded = true) }; lock.unlock(); say("sample ready in ${System.currentTimeMillis() - t} ms") }
        "ocr" -> { val b = android.graphics.Bitmap.createBitmap(900, 300, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).run { drawColor(android.graphics.Color.WHITE); drawText("Haemoglobin 12.4 g/dL", 60f, 170f, android.graphics.Paint().apply { textSize = 64f }) }; val t = System.currentTimeMillis(); say("read “${ocr.read(b, false).text()}” in ${System.currentTimeMillis() - t} ms") }
        "layouts" -> layouts(context, intent.getStringExtra("only"), intent.getStringExtra("kinds") ?: "text,ocr,photo"); "fill" -> fill(context); "search" -> search(context)
        "bridge" -> { ai.roomy = true; ai.pretend(io.github.arnavdugad.healthvault.ai.Brain.QUICK, Bridge::open); say("the model answers from the computer") }; "noai" -> { ai.roomy = true; ai.pretend(null, null); settings.update { it.copy(aiOffer = true) } }
        "ask" -> { val p = Parts.of(context); p.mind.trace = { say("   " + it) }; intent.getStringExtra("q").orEmpty().split('|').forEach { q -> if (intent.hasExtra("records")) p.librarian.forQuestion(q, p.ai.room).sources.forEach { say("   [${it.n}] ${it.text}") }; val r = p.mind.ask(q, emptyList()).last(); say("### $q  (${r.seconds} s, ${r.left} left out)"); r.text.lines().forEach { say(it) }; say("next ${r.next}") }; say("asked") }
        "hear" -> Parts.of(context).voice.ears = FakeEars(intent.getStringExtra("q").orEmpty().split('|').filter { it.isNotBlank() })
        "light" -> settings.update { it.copy(theme = ThemeMode.LIGHT) }; "dark" -> settings.update { it.copy(theme = ThemeMode.DARK) }
    } } catch (e: Throwable) { say("failed: $e"); e.stackTraceToString().lines().take(40).forEach { say(it) } } } }

    /** A thousand invented documents and five thousand results on top of the sample family, to measure with. */
    private suspend fun fill(c: Context) { val p = Parts.of(c); val who = p.people.audience.filterNotNull().first().everyone; val r = java.util.Random(7); val today = LocalDate.now().toEpochDay(); val t = System.currentTimeMillis()
        val words = "haemoglobin platelet creatinine cholesterol glucose thyroid vitamin urea sodium potassium bilirubin albumin sample report collected reference interval method serum plasma fasting clinic remarks normal repeat advised".split(' ')
        val tests = listOf(Triple("Haemoglobin", "HGB", "g/dL"), Triple("Creatinine", "CREA", "mg/dL"), Triple("Total Cholesterol", "CHOL", "mg/dL"), Triple("TSH", "TSH", "uIU/mL"), Triple("Vitamin B12", "B12", "pg/mL"))
        p.db.withTransaction { for (i in 0 until 1000) { val person = who[i % who.size]; val day = today - r.nextInt(3600)
            val d = Document(id = "sample-fill-$i", profileId = person.id, title = "Invented report $i", hospital = "Sunrise Diagnostics", day = day, source = DocSource.entries.first(), mime = "application/pdf", sha256 = "fill$i", ocr = OcrState.DONE)
            p.db.documents().save(d); p.db.documents().savePages(listOf(Page(id = "sample-fill-$i-1", documentId = d.id, number = 1, text = List(150) { words[r.nextInt(words.size)] }.joinToString(" ") + if (i == 611) " leptospirosis" else ""))); p.documents.save(d)
            for ((n, code, unit) in tests) { val v = 5 + r.nextInt(100) / 10.0; p.labs.confirm(LabResult(profileId = person.id, documentId = d.id, printedName = n, code = code, valueText = "$v", value = v, unit = unit, day = day)) } } }
        say("filled in ${System.currentTimeMillis() - t} ms") }
    private suspend fun search(c: Context) { val p = Parts.of(c); val asked = listOf("leptospirosis", "hba1c", "creatinine", "thyroid 2024", "sunrise", "vit", "cholesterol last year", "invented report 77", "urea", "haemoglobn"); p.search.run("warm up")
        val all = asked.map { q -> val t = LongArray(9) { val a = System.nanoTime(); p.search.run(q); (System.nanoTime() - a) / 1000 }.sorted(); say("search “$q”: ${p.search.run(q).hits.size} hits, median ${t[4] / 1000.0} ms, slowest ${t.last() / 1000.0} ms"); t[4] }
        say("search done, median ${all.sorted()[all.size / 2] / 1000.0} ms, slowest question ${all.max() / 1000.0} ms") }
    /**
     * Writes what is read from the PDFs in files/eval, next to them: .text from the file itself, .ocr from a clean picture, .photo from a poor one.
     * The first is exact, so the other two can be measured against it. The files stay on the device.
     */
    private suspend fun layouts(c: Context, only: String?, kinds: String) { val dir = java.io.File(c.filesDir, "eval"); val t = System.currentTimeMillis(); var n = 0
        dir.listFiles { f -> f.name.endsWith(".pdf", true) && (only == null || Regex(only).containsMatchIn(f.name)) }.orEmpty().sorted().forEach { f -> android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            val out = kinds.split(',').associateWith { java.io.File(dir, "${f.nameWithoutExtension.take(8)}.$it").printWriter() }
            fun put(k: String, l: io.github.arnavdugad.healthvault.core.lab.PageLayout?) { out.getValue(k).run { println("PAGE\t${l?.width ?: 1000f}\t${l?.height ?: 1414f}"); l?.words?.forEach { println("${it.x0}\t${it.y0}\t${it.x1}\t${it.y1}\t${it.text}\t${it.conf}") } } }
            val pages = android.graphics.pdf.PdfRenderer(fd.dup()).use { it.pageCount }
            for (i in 0 until pages) {
                val exact = io.github.arnavdugad.healthvault.pdf.PdfText.read(fd.dup(), i)?.let(io.github.arnavdugad.healthvault.pdf.PdfText::parse); if ("text" in out) put("text", exact)
                n++; if ("ocr" !in out && "photo" !in out) continue
                // Pages without results cost time and measure nothing.
                if (exact != null && exact.words.count { io.github.arnavdugad.healthvault.core.lab.Units.canonical(it.text) != null } < 3) { out.keys.filter { it != "text" }.forEach { put(it, null) }; continue }
                val b = android.graphics.pdf.PdfRenderer(fd.dup()).use { r -> r.openPage(i).use { p -> android.graphics.Bitmap.createBitmap(2200, 2200 * p.height / p.width, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(-1); p.render(this, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } }
                if ("ocr" in out) put("ocr", ocr.read(b, false)); if ("photo" in out) poor(b, i).let { q -> put("photo", ocr.read(q, false)); q.recycle() }; b.recycle()
            }
            out.values.forEach { it.close() } } }
        say("layouts of $n pages in ${System.currentTimeMillis() - t} ms") }
    /** Half the size, slightly turned, grey light, noise and strong compression: a hurried photo. */
    private fun poor(b: android.graphics.Bitmap, seed: Int): android.graphics.Bitmap { val w = 1500; val h = w * b.height / b.width; val o = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); val r = java.util.Random(seed.toLong())
        android.graphics.Canvas(o).run { drawColor(0xFFD8D4CC.toInt()); rotate(if (seed % 2 == 0) 1.1f else -0.8f, w / 2f, h / 2f); drawBitmap(b, null, android.graphics.RectF(20f, 20f, w - 20f, h - 20f), android.graphics.Paint(3).apply { alpha = 225 }) }
        val px = IntArray(w * h); o.getPixels(px, 0, w, 0, 0, w, h); for (i in px.indices) { val d = (r.nextGaussian() * 9).toInt() - (i % w) * 40 / w; val p = px[i]; val f = { s: Int -> ((p shr s and 255) + d).coerceIn(0, 255) }; px[i] = -0x1000000 or (f(16) shl 16) or (f(8) shl 8) or f(0) }; o.setPixels(px, 0, w, 0, 0, w, h)
        val s = java.io.ByteArrayOutputStream(); o.compress(android.graphics.Bitmap.CompressFormat.JPEG, 55, s); o.recycle(); return android.graphics.BitmapFactory.decodeByteArray(s.toByteArray(), 0, s.size()) }
    /** The release rules remove log calls, so this one goes another way. */
    private fun say(s: String) = println("HealthVaultTools: $s")
}
