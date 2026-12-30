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
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** adb shell am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p <package> --es do sample|ocr|fill|search|light|dark|shots */
@AndroidEntryPoint
class ToolsReceiver : BroadcastReceiver() {
    @Inject lateinit var sample: SampleFamily; @Inject lateinit var settings: Settings; @Inject lateinit var scope: CoroutineScope; @Inject lateinit var lock: AppLock; @Inject lateinit var ocr: io.github.arnavdugad.healthvault.ocr.Ocr
    override fun onReceive(context: Context, intent: Intent) { val what = intent.getStringExtra("do"); scope.launch { try { when (what) {
        "shots" -> settings.update { it.copy(blockScreenshots = false) }
        "sample" -> { settings.update { it.copy(blockScreenshots = false) }; val t = System.currentTimeMillis(); sample.load(); settings.update { it.copy(onboarded = true) }; lock.unlock(); say("sample ready in ${System.currentTimeMillis() - t} ms") }
        "ocr" -> { val b = android.graphics.Bitmap.createBitmap(900, 300, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).run { drawColor(android.graphics.Color.WHITE); drawText("Haemoglobin 12.4 g/dL", 60f, 170f, android.graphics.Paint().apply { textSize = 64f }) }; val t = System.currentTimeMillis(); say("read “${ocr.read(b, false).text()}” in ${System.currentTimeMillis() - t} ms") }
        "fill" -> fill(context); "search" -> search(context)
        "light" -> settings.update { it.copy(theme = ThemeMode.LIGHT) }; "dark" -> settings.update { it.copy(theme = ThemeMode.DARK) }
    } } catch (e: Exception) { say("failed: $e"); e.stackTraceToString().lines().take(40).forEach { say(it) } } } }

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
    /** The release rules remove log calls, so this one goes another way. */
    private fun say(s: String) = println("HealthVaultTools: $s")
}
