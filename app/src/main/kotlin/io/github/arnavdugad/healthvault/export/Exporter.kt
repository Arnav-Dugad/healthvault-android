package io.github.arnavdugad.healthvault.export

import io.github.arnavdugad.healthvault.core.lab.Units
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.graphics.pdf.PdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.BuildConfig
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.Trends
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.ui.Format
import io.github.arnavdugad.healthvault.ui.res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class Section { PATIENT, ALLERGIES, CONDITIONS, MEDICINES, SURGERIES, RESULTS, CHARTS, VISITS, UPCOMING, VACCINES, SOURCES }
data class SummaryRequest(val profile: Profile, val from: LocalDate?, val to: LocalDate, val sections: Set<Section>, val excluded: Set<String> = emptySet(), val forVisit: Appointment? = null)

/** Everything a summary needs about one person, already limited to the chosen time and records. */
data class SummaryData(val profile: Profile, val facts: List<Fact>, val contacts: List<EmergencyContact>, val medicines: List<Medication>, val results: List<LabResult>, val documents: List<Document>, val visits: List<Appointment>, val vaccines: List<Vaccination>, val doctors: List<Doctor>, val events: List<HealthEvent>)

@Singleton
class Exporter @Inject constructor(@ApplicationContext private val app: Context, private val dump: DumpDao, private val profiles: ProfileDao, private val vault: FileVault, private val documents: Documents) {
    /** Follows the language chosen in the app, also when it differs from the phone's. */
    private val context get() = app

    suspend fun data(profile: Profile, from: LocalDate?, to: LocalDate, excluded: Set<String> = emptySet()): SummaryData = withContext(Dispatchers.IO) {
        val a = from?.toEpochDay() ?: Long.MIN_VALUE; val b = to.toEpochDay(); fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        val id = profile.id
        SummaryData(profile, dump.facts().filter { it.profileId == id && it.id !in excluded }, dump.contacts().filter { it.profileId == id }, dump.medications().filter { it.profileId == id && it.running && it.id !in excluded }.sortedBy { it.name },
            dump.labs().filter { it.profileId == id && it.status != Verification.PENDING && it.day in a..b && it.documentId !in excluded }.sortedByDescending { it.day }, dump.documents().filter { it.profileId == id && it.day in a..b && it.id !in excluded }.sortedByDescending { it.day },
            dump.appointments().filter { it.profileId == id && it.state != VisitState.CANCELLED && (it.at > System.currentTimeMillis() || day(it.at) in a..b) }.sortedBy { it.at }, dump.vaccinations().filter { it.profileId == id && it.day != null }.sortedByDescending { it.day }, dump.doctors(), dump.events().filter { it.profileId == id && day(it.at) in a..b })
    }

    suspend fun summary(r: SummaryRequest): File = withContext(Dispatchers.Default) {
        val c = context; val d = data(r.profile, r.from, r.to, r.excluded); val p = r.profile; val sources = LinkedHashMap<String, Int>()
        fun ref(id: String?): String { val doc = d.documents.firstOrNull { it.id == id } ?: return ""; return "[" + sources.getOrPut(doc.id) { sources.size + 1 } + "]" }
        val pdf = PdfReport(c, c.getString(R.string.made_with_healthvault_on_a_personal_record_n, Format.date(LocalDate.now())))
        pdf.text(if (r.forVisit != null) c.getString(R.string.records_for_your_appointment) else c.getString(R.string.health_records), pdf.small, after = 2f)
        pdf.text(p.name, pdf.title, after = 4f)
        pdf.text(if (r.from == null) c.getString(R.string.all_records_until, Format.date(r.to)) else c.getString(R.string.records_from_to, Format.date(r.from), Format.date(r.to)), pdf.small, after = 2f)
        r.forVisit?.let { v -> pdf.text(listOf(v.title, d.doctors.firstOrNull { it.id == v.doctorId }?.name, Format.dateTime(c, v.at)).filterNot { it.isNullOrBlank() }.joinToString(" · "), pdf.strong, after = 6f) }
        val none = c.getString(R.string.nothing_recorded)
        if (Section.PATIENT in r.sections) {
            pdf.heading(c.getString(R.string.personal_details))
            val rows = listOfNotNull(p.birthDay?.let { c.getString(R.string.date_of_birth) to "${Format.date(LocalDate.ofEpochDay(it))} (${Format.age(c, it)})" }, p.sex?.let { c.getString(R.string.sex) to c.getString(it.res) }, p.bloodGroup?.let { c.getString(R.string.blood_group) to it }, p.heightCm?.let { c.getString(R.string.height) to "${Format.number(it)} cm" }, p.abha?.takeIf { it.isNotBlank() }?.let { c.getString(R.string.abha_number) to it },
                d.contacts.takeIf { it.isNotEmpty() }?.let { l -> c.getString(R.string.emergency_contacts) to l.joinToString("\n") { "${it.name} ${it.phone}" } })
            if (rows.isEmpty()) pdf.text(none, pdf.small) else pdf.table(listOf(1f, 2.4f), listOf(c.getString(R.string.entered_by_the_family), ""), rows.map { listOf(it.first, it.second) })
        }
        fun facts(s: Section, kind: FactKind, title: String) { if (s !in r.sections) return; pdf.heading(title); val l = d.facts.filter { it.kind == kind }
            if (l.isEmpty()) pdf.text(none, pdf.small) else pdf.table(listOf(2f, 2.4f, 1.6f), listOf(c.getString(R.string.entry), c.getString(R.string.details), c.getString(R.string.origin)), l.map { f -> listOf(f.title + if (f.critical) " (${c.getString(R.string.critical)})" else "", listOfNotNull(f.detail.ifBlank { null }, f.day?.let { Format.date(LocalDate.ofEpochDay(it)) }).joinToString(", "), (if (f.byClinician) c.getString(R.string.recorded_by_a_clinician) else c.getString(R.string.entered_by_the_family)) + " " + ref(f.documentId)) }, 0) }
        facts(Section.ALLERGIES, FactKind.ALLERGY, c.getString(R.string.allergies)); facts(Section.CONDITIONS, FactKind.CONDITION, c.getString(R.string.medical_conditions))
        if (Section.MEDICINES in r.sections) {
            pdf.heading(c.getString(R.string.current_medicines))
            if (d.medicines.isEmpty()) pdf.text(none, pdf.small) else pdf.table(listOf(2f, 2.4f, 1.6f), listOf(c.getString(R.string.medicine), c.getString(R.string.as_entered_from_the_prescription), c.getString(R.string.prescribed_by)), d.medicines.map { m -> listOf("${m.name} ${m.strength}".trim(), listOfNotNull(Format.schedule(c, m), io.github.arnavdugad.healthvault.reminders.Reminders.foodText(c, m.food), m.instructions.ifBlank { null }).joinToString(", "), m.doctorName + " " + ref(m.documentId)) }, 0)
        }
        facts(Section.SURGERIES, FactKind.SURGERY, c.getString(R.string.past_surgeries))
        if (Section.RESULTS in r.sections) {
            pdf.heading(c.getString(R.string.laboratory_results)); val latest = d.results.groupBy { it.seriesKey }.values.map { it.first() }.sortedWith(compareBy({ it.analyte?.group?.ordinal ?: 99 }, { it.name }))
            if (latest.isEmpty()) pdf.text(none, pdf.small) else {
                pdf.text(c.getString(R.string.the_latest_confirmed_value_of_each_test_rang), pdf.small, after = 6f)
                pdf.table(listOf(2.1f, 1.3f, 1.7f, 1.3f, 1.6f), listOf(c.getString(R.string.test), c.getString(R.string.result), c.getString(R.string.laboratory_range), c.getString(R.string.date), c.getString(R.string.origin)), latest.map { l -> listOf(l.name, "${l.valueText} ${Units.shown(l.unit)}\n${c.getString(l.rangeStatus.res)}".trim(), l.rangeText ?: c.getString(R.string.not_printed), Format.date(l.date), (if (l.status == Verification.MANUAL) c.getString(R.string.entered_by_the_family) else c.getString(R.string.read_from_a_report_and_confirmed)) + " " + ref(l.documentId)) }, 1)
            }
        }
        if (Section.CHARTS in r.sections) {
            val series = d.results.groupBy { it.seriesKey }.values.mapNotNull { l -> val pts = l.mapNotNull { it.point() }.filter { it.comparator == null }; if (pts.map { it.date }.distinct().size < 2) null else l.first().name to Trends.series(pts, l.first().code) }.sortedByDescending { it.second.points.size }.take(8)
            if (series.isNotEmpty()) { pdf.heading(c.getString(R.string.trends)); pdf.text(c.getString(R.string.the_shaded_band_is_the_range_printed_on_each), pdf.small, after = 6f); series.forEach { pdf.chart(it.first, it.second) } }
        }
        fun visits(l: List<Appointment>) = pdf.table(listOf(1.4f, 2f, 2.6f), listOf(c.getString(R.string.date), c.getString(R.string.visit), c.getString(R.string.notes)), l.map { v -> listOf(Format.dateTime(c, v.at), listOf(v.title, d.doctors.firstOrNull { it.id == v.doctorId }?.name.orEmpty(), v.place).filter(String::isNotBlank).joinToString("\n"), v.notes) }, 1)
        val now = System.currentTimeMillis()
        if (Section.VISITS in r.sections) { pdf.heading(c.getString(R.string.consultations)); d.visits.filter { it.at <= now }.sortedByDescending { it.at }.let { if (it.isEmpty()) pdf.text(none, pdf.small) else visits(it) } }
        if (Section.UPCOMING in r.sections) d.visits.filter { it.at > now }.let { if (it.isNotEmpty()) { pdf.heading(c.getString(R.string.upcoming_appointments_4d28)); visits(it) } }
        r.forVisit?.questions?.takeIf { it.isNotEmpty() }?.let { q -> pdf.heading(c.getString(R.string.questions_to_ask)); q.forEach { pdf.text("•  " + it.text) } }
        if (Section.VACCINES in r.sections && d.vaccines.isNotEmpty()) { pdf.heading(c.getString(R.string.vaccinations)); pdf.table(listOf(2f, 1f, 2f), listOf(c.getString(R.string.vaccine), c.getString(R.string.date), c.getString(R.string.place)), d.vaccines.map { listOf("${it.vaccine} (${it.dose}${it.totalDoses?.let { t -> "/$t" } ?: ""})", Format.date(LocalDate.ofEpochDay(it.day!!)), it.place) }, 0) }
        if (Section.SOURCES in r.sections && sources.isNotEmpty()) { pdf.heading(c.getString(R.string.source_documents)); sources.forEach { (id, n) -> d.documents.first { it.id == id }.let { pdf.text("[$n]  " + listOf(it.title, it.hospital, it.doctorName, Format.date(LocalDate.ofEpochDay(it.day))).filter(String::isNotBlank).joinToString(" · ")) } } }
        val f = vault.shareFile(c.getString(R.string.health_records) + " ${p.name} ${LocalDate.now()}.pdf"); f.outputStream().use(pdf::write); f
    }

    // ---- tables and structured data --------------------------------------------------------------------------------

    /** Quotes every cell, and defuses cells that a spreadsheet would run as a formula. */
    private fun csv(rows: List<List<String>>) = "\uFEFF" + rows.joinToString("\r\n") { r -> r.joinToString(",") { v -> "\"" + (if (v.isNotEmpty() && v[0] in "=+-@\t" && v.toDoubleOrNull() == null) "'$v" else v).replace("\"", "\"\"") + "\"" } }

    suspend fun resultsCsv(p: Profile, results: List<LabResult>): File = withContext(Dispatchers.IO) {
        vault.shareFile("${p.name} results ${LocalDate.now()}.csv").apply { writeText(csv(listOf(listOf("Date", "Test", "Name on report", "Result", "Unit", "Laboratory range", "Compared with range", "Laboratory", "Origin")) + results.map { l -> listOf(l.date.toString(), l.name, l.printedName, l.valueText, l.unit.orEmpty(), l.rangeText.orEmpty(), l.rangeStatus.name.lowercase(), l.lab, if (l.status == Verification.MANUAL) "entered by hand" else "read from report, confirmed") })) }
    }
    /** One test over time: chart, table and origin of every value. */
    suspend fun trendPdf(p: Profile, l: List<LabResult>): File = withContext(Dispatchers.Default) {
        val c = context; val pdf = PdfReport(c, c.getString(R.string.made_with_healthvault_on_a_personal_record_n, Format.date(LocalDate.now()))); val names = documents.titles(l.mapNotNull { it.documentId })
        pdf.text(l.first().name, pdf.title, after = 2f); pdf.text(p.name, pdf.small, after = 8f); val s = Trends.series(l.mapNotNull { it.point() }.filter { it.comparator == null }, l.first().code)
        if (s.points.size > 1) { pdf.chart(l.first().name, s); pdf.text(c.getString(R.string.the_shaded_band_is_the_range_printed_on_each), pdf.small, after = 8f) }
        pdf.table(listOf(1.1f, 1.3f, 1.6f, 2.4f), listOf(c.getString(R.string.date), c.getString(R.string.result), c.getString(R.string.laboratory_range), c.getString(R.string.origin)), l.map { listOf(Format.date(it.date), "${it.valueText} ${Units.shown(it.unit)}\n${c.getString(it.rangeStatus.res)}".trim(), it.rangeText ?: c.getString(R.string.not_printed), listOf(names[it.documentId] ?: c.getString(R.string.entered_by_the_family), it.lab).filter(String::isNotBlank).joinToString("\n")) }, 1)
        vault.shareFile("${l.first().name} ${LocalDate.now()}.pdf").apply { outputStream().use(pdf::write) }
    }
    suspend fun expensesCsv(list: List<Expense>, who: Map<String, String>): File = withContext(Dispatchers.IO) { vault.shareFile("Medical expenses ${LocalDate.now()}.csv").apply { writeText(csv(listOf(listOf("Date", "Person", "Category", "Paid to", "Amount", "Reimbursed", "Currency", "Note")) + list.map { e -> listOf(LocalDate.ofEpochDay(e.day).toString(), who[e.profileId].orEmpty(), e.kind.name.lowercase(), e.vendor, Money.plain(e.amount, e.currency), Money.plain(e.reimbursed, e.currency), e.currency, e.note) })) } }

    suspend fun expensesPdf(list: List<Expense>, who: Map<String, String>, title: String): File = withContext(Dispatchers.Default) {
        val c = context; val pdf = PdfReport(c, c.getString(R.string.made_with_healthvault_on_a_personal_record_n, Format.date(LocalDate.now())))
        pdf.text(c.getString(R.string.medical_expenses), pdf.title, after = 2f); pdf.text(title, pdf.small, after = 8f)
        list.groupBy { it.currency }.forEach { (cur, l) ->
            pdf.heading(c.getString(R.string.total_b259) + " " + Money.format(l.sumOf { it.amount }, cur)); pdf.table(listOf(2f, 1f), listOf(c.getString(R.string.category), c.getString(R.string.amount)), l.groupBy { it.kind }.map { (k, v) -> listOf(c.getString(k.res), Money.format(v.sumOf { it.amount }, cur)) }, 0)
            pdf.table(listOf(1.1f, 1.3f, 1.4f, 2f, 1.2f), listOf(c.getString(R.string.date), c.getString(R.string.person), c.getString(R.string.category), c.getString(R.string.paid_to), c.getString(R.string.amount)), l.map { e -> listOf(Format.date(LocalDate.ofEpochDay(e.day)), who[e.profileId].orEmpty(), c.getString(e.kind.res), e.vendor, Money.format(e.amount, cur)) }, 4)
        }
        vault.shareFile("Medical expenses ${LocalDate.now()}.pdf").apply { outputStream().use(pdf::write) }
    }

    suspend fun json(p: Profile): File = withContext(Dispatchers.IO) {
        val d = data(p, null, LocalDate.now().plusYears(5)); val o = buildJsonObject {
            put("app", "HealthVault"); put("version", BuildConfig.VERSION_NAME); put("exported", Instant.now().toString()); put("person", AppJson.encodeToJsonElement(Profile.serializer(), p.copy(photo = null, pin = null)))
            put("facts", list(Fact.serializer(), d.facts)); put("medicines", list(Medication.serializer(), d.medicines)); put("results", list(LabResult.serializer(), d.results)); put("documents", list(Document.serializer(), d.documents.map { it.copy(file = null, thumb = null) })); put("appointments", list(Appointment.serializer(), d.visits)); put("vaccinations", list(Vaccination.serializer(), d.vaccines)); put("events", list(HealthEvent.serializer(), d.events))
        }
        vault.shareFile("${p.name} records ${LocalDate.now()}.json").apply { writeText(o.toString()) }
    }
    private fun <T> list(s: kotlinx.serialization.KSerializer<T>, l: List<T>) = JsonArray(l.map { AppJson.encodeToJsonElement(s, it) })

    /** Shaped after FHIR R4, using plain text for tests. It has not been validated or certified, and says so in the file. */
    suspend fun fhir(p: Profile): File = withContext(Dispatchers.IO) {
        val d = data(p, null, LocalDate.now()); val subject = buildJsonObject { put("reference", "urn:uuid:${p.id}") }; fun text(s: String) = buildJsonObject { put("text", s) }
        fun date(day: Long) = LocalDate.ofEpochDay(day).toString()
        val entries = buildList {
            add(p.id to buildJsonObject { put("resourceType", "Patient"); put("id", p.id); putJsonArray("name") { add(text(p.name)) }; p.birthDay?.let { put("birthDate", date(it)) }; p.sex?.let { put("gender", it.name.lowercase()) } })
            d.results.forEach { l -> add(l.id to buildJsonObject {
                put("resourceType", "Observation"); put("id", l.id); put("status", "final"); putJsonArray("category") { add(text("laboratory")) }; put("code", text(l.name)); put("subject", subject); put("effectiveDateTime", date(l.day))
                if (l.value != null && l.comparator == null) putJsonObject("valueQuantity") { put("value", l.value); l.unit?.let { put("unit", it) } } else if (l.value != null) putJsonObject("valueQuantity") { put("value", l.value); put("comparator", l.comparator); l.unit?.let { put("unit", it) } } else put("valueString", l.valueText)
                l.rangeText?.let { t -> putJsonArray("referenceRange") { add(buildJsonObject { l.low?.let { putJsonObject("low") { put("value", it) } }; l.high?.let { putJsonObject("high") { put("value", it) } }; put("text", t) }) } }
            }) }
            d.medicines.forEach { m -> add(m.id to buildJsonObject { put("resourceType", "MedicationStatement"); put("id", m.id); put("status", "active"); put("medicationCodeableConcept", text("${m.name} ${m.strength}".trim())); put("subject", subject); putJsonArray("dosage") { add(text(Format.schedule(context, m))) } }) }
            d.facts.filter { it.kind == FactKind.ALLERGY }.forEach { f -> add(f.id to buildJsonObject { put("resourceType", "AllergyIntolerance"); put("id", f.id); put("code", text(f.title)); put("patient", subject) }) }
            d.facts.filter { it.kind == FactKind.CONDITION }.forEach { f -> add(f.id to buildJsonObject { put("resourceType", "Condition"); put("id", f.id); put("code", text(f.title)); put("subject", subject) }) }
            d.vaccines.forEach { v -> add(v.id to buildJsonObject { put("resourceType", "Immunization"); put("id", v.id); put("status", "completed"); put("vaccineCode", text(v.vaccine)); put("patient", subject); put("occurrenceDateTime", date(v.day!!)) }) }
        }
        val bundle = buildJsonObject { put("resourceType", "Bundle"); put("type", "collection"); put("timestamp", Instant.now().toString()); putJsonObject("meta") { putJsonArray("tag") { add(buildJsonObject { put("display", "Shaped after FHIR R4 by HealthVault. Not validated or certified.") }) } }; putJsonArray("entry") { entries.forEach { (id, r: JsonObject) -> add(buildJsonObject { put("fullUrl", "urn:uuid:$id"); put("resource", r) }) } } }
        vault.shareFile("${p.name} FHIR ${LocalDate.now()}.json").apply { writeText(bundle.toString()) }
    }

    /** A document as one PDF: the untouched file for imported PDFs, otherwise its pages. */
    suspend fun document(d: Document): File = withContext(Dispatchers.IO) {
        val f = vault.shareFile(d.title.ifBlank { "Document" } + ".pdf")
        if (d.file != null) { f.outputStream().use { o -> vault.open(d.file).use { it.copyTo(o) } }; return@withContext f }
        val pdf = PdfDocument()
        try {
            documents.pageList(d.id).forEachIndexed { i, p ->
                val b = documents.page(d, p, 1654, cached = false); val w = 595; val h = (595f * b.height / b.width).toInt()
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create()); page.canvas.drawBitmap(b, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG)); pdf.finishPage(page); b.recycle()
            }
            f.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
        f
    }

    // ---- emergency card ---------------------------------------------------------------------------------------------

    /** The lines of the card, and the only place that decides what is on it. */
    suspend fun cardLines(p: Profile, card: EmergencyCard): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val c = context; val facts = dump.facts().filter { it.profileId == p.id && it.id in card.factIds }; val meds = dump.medications().filter { it.profileId == p.id && it.id in card.medicationIds }; val contacts = dump.contacts().filter { it.profileId == p.id && it.id in card.contactIds }
        buildList {
            if (card.showName) add(c.getString(R.string.name) to p.name)
            if (card.showBirth) p.birthDay?.let { add(c.getString(R.string.date_of_birth) to Format.date(LocalDate.ofEpochDay(it))) }
            if (card.showBlood) p.bloodGroup?.let { add(c.getString(R.string.blood_group) to it) }
            facts.filter { it.kind == FactKind.ALLERGY }.takeIf { it.isNotEmpty() }?.let { l -> add(c.getString(R.string.allergies) to l.joinToString(", ") { it.title }) }
            facts.filter { it.kind == FactKind.CONDITION }.takeIf { it.isNotEmpty() }?.let { l -> add(c.getString(R.string.conditions) to l.joinToString(", ") { it.title }) }
            if (meds.isNotEmpty()) add(c.getString(R.string.medicines) to meds.joinToString(", ") { "${it.name} ${it.strength}".trim() })
            contacts.forEach { add((it.relation.ifBlank { c.getString(R.string.emergency_contact) }) to "${it.name}, ${it.phone}") }
            if (card.instructions.isNotBlank()) add(c.getString(R.string.instructions) + (if (card.instructionsBy.isNotBlank()) " (${card.instructionsBy})" else "") to card.instructions)
        }
    }

    /** Plain text, readable by any phone without a network. It holds the lines of the card and nothing else. */
    fun qr(lines: List<Pair<String, String>>, size: Int, dark: Int = 0xFF14211F.toInt(), light: Int = 0xFFFFFFFF.toInt()): Bitmap? = runCatching {
        code("EMERGENCY\n" + lines.joinToString("\n") { "${it.first}: ${it.second}" }, size, dark, light)
    }.getOrNull()
    fun code(text: String, size: Int, dark: Int = 0xFF14211F.toInt(), light: Int = 0xFFFFFFFF.toInt()): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1))
        val k = (size / m.width).coerceAtLeast(1); val px = IntArray(m.width * k * m.height * k) { i -> val x = i % (m.width * k) / k; val y = i / (m.width * k) / k; if (m[x, y]) dark else light }
        return Bitmap.createBitmap(px, m.width * k, m.height * k, Bitmap.Config.ARGB_8888)
    }

    private fun drawCard(canvas: Canvas, w: Float, h: Float, lines: List<Pair<String, String>>, withQr: Boolean) {
        val font = context.resources.getFont(R.font.anek_latin); val u = w / 1000f
        fun tp(size: Float, weight: Int, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * u; typeface = font; fontVariationSettings = "'wght' $weight"; this.color = color }
        canvas.drawRoundRect(RectF(0f, 0f, w, h), 40 * u, 40 * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
        canvas.save(); canvas.clipRect(0f, 0f, w, 116 * u); canvas.drawRoundRect(RectF(0f, 0f, w, 200 * u), 40 * u, 40 * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB3261E.toInt() }); canvas.restore()
        canvas.drawText(context.getString(R.string.emergency_medical_card), 48 * u, 76 * u, tp(44f, 650, 0xFFFFFFFF.toInt()))
        val qr = if (withQr) qr(lines, (230 * u).toInt()) else null; val textW = (if (qr != null) 640 else 904) * u; var y = 146 * u
        var scale = 1f; val room = h - 170 * u
        fun layouts() = lines.map { (k, v) -> android.text.StaticLayout.Builder.obtain(k, 0, k.length, tp(22f * scale, 480, 0xFF5B6B68.toInt()), textW.toInt()).build() to android.text.StaticLayout.Builder.obtain(v, 0, v.length, tp(33f * scale, 580, 0xFF14211F.toInt()), textW.toInt()).build() }
        var l = layouts(); while (l.sumOf { it.first.height + it.second.height + (14 * u * scale).toInt() } > room && scale > 0.42f) { scale -= 0.05f; l = layouts() }
        for ((a, b) in l) { canvas.save(); canvas.translate(48 * u, y); a.draw(canvas); canvas.translate(0f, a.height.toFloat()); b.draw(canvas); canvas.restore(); y += a.height + b.height + 14 * u * scale }
        qr?.let { canvas.drawBitmap(it, null, RectF(720 * u, 150 * u, 952 * u, 382 * u), null) }
    }
    suspend fun cardImage(lines: List<Pair<String, String>>, withQr: Boolean): File = withContext(Dispatchers.Default) { val b = Bitmap.createBitmap(1600, 1010, Bitmap.Config.ARGB_8888); drawCard(Canvas(b), 1600f, 1010f, lines, withQr); vault.shareFile("Emergency card.png").apply { outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    /** Bank card size (85.6 × 54 mm) doubled, centred on A4, ready to cut and fold. */
    suspend fun cardPdf(lines: List<Pair<String, String>>, withQr: Boolean): File = withContext(Dispatchers.Default) {
        val pdf = PdfDocument(); val p = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create()); p.canvas.translate(55f, 80f); drawCard(p.canvas, 485f, 306f, lines, withQr)
        p.canvas.drawRoundRect(RectF(0f, 0f, 485f, 306f), 19f, 19f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = PdfReport.RULE }); pdf.finishPage(p); vault.shareFile("Emergency card.pdf").apply { outputStream().use(pdf::writeTo) }.also { pdf.close() }
    }
}
