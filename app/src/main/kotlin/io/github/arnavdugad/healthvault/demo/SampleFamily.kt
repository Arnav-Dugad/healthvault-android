package io.github.arnavdugad.healthvault.demo

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.Sex
import io.github.arnavdugad.healthvault.core.meds.DosePlan
import io.github.arnavdugad.healthvault.core.meds.DoseTime
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * An invented family for looking around and for testing. Every name, number and place here is made up. The reports are
 * real PDF files that go through the same import, reading and extraction as anybody's own.
 */
class SampleFamily @Inject constructor(@ApplicationContext private val context: Context, private val people: People, private val care: Care, private val finance: Finance, private val labs: Labs, private val documents: Documents, private val eraser: PersonEraser) {
    private val today: LocalDate = LocalDate.now(); private val day = today.toEpochDay()
    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(LocalTime.of(h, m)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun ago(days: Long) = day - days

    suspend fun remove() { people.current().everyone.filter { it.id.startsWith(PREFIX) }.forEach { eraser.erase(it.id) }; care.doctors.first().filter { it.id.startsWith(PREFIX) }.forEach { care.delete(it) }; finance.policies.first().filter { it.id.startsWith(PREFIX) }.forEach { finance.delete(it) } }

    suspend fun load(progress: (Float) -> Unit = {}) = withContext(Dispatchers.Default) {
        val me = Profile(PREFIX + "kavita", "Kavita Example", Relation.SELF, birthDay = LocalDate.of(1983, 3, 14).toEpochDay(), sex = Sex.FEMALE, heightCm = 161.0, bloodGroup = "B+", hue = 0, consent = Consent.SELF, consentAt = System.currentTimeMillis(), position = 0)
        val rohan = Profile(PREFIX + "rohan", "Rohan Example", Relation.SPOUSE, birthDay = LocalDate.of(1980, 11, 2).toEpochDay(), sex = Sex.MALE, heightCm = 174.0, bloodGroup = "O+", hue = 3, consent = Consent.GIVEN, consentAt = System.currentTimeMillis(), position = 1)
        val dev = Profile(PREFIX + "dev", "Dev Example", Relation.FATHER, birthDay = LocalDate.of(1951, 6, 21).toEpochDay(), sex = Sex.MALE, heightCm = 168.0, bloodGroup = "A+", hue = 5, consent = Consent.GIVEN, consentAt = System.currentTimeMillis(), position = 2)
        val anaya = Profile(PREFIX + "anaya", "Anaya Example", Relation.DAUGHTER, birthDay = LocalDate.of(2015, 9, 9).toEpochDay(), sex = Sex.FEMALE, heightCm = 138.0, bloodGroup = "B+", hue = 2, consent = Consent.GUARDIAN, consentAt = System.currentTimeMillis(), position = 3)
        listOf(me, rohan, dev, anaya).forEach { people.save(it) }
        listOf(Fact(profileId = me.id, kind = FactKind.ALLERGY, title = "Penicillin", detail = "Rash", critical = true, byClinician = true), Fact(profileId = dev.id, kind = FactKind.CONDITION, title = "Type 2 diabetes", day = LocalDate.of(2014, 5, 1).toEpochDay(), byClinician = true), Fact(profileId = dev.id, kind = FactKind.CONDITION, title = "High blood pressure", byClinician = true),
            Fact(profileId = dev.id, kind = FactKind.SURGERY, title = "Cataract surgery, right eye", day = LocalDate.of(2021, 1, 18).toEpochDay()), Fact(profileId = anaya.id, kind = FactKind.ALLERGY, title = "Peanuts", detail = "Swelling of the lips", critical = true)).forEach { people.save(it) }
        people.save(EmergencyContact(profileId = dev.id, name = "Kavita Example", relation = "Daughter", phone = "+91 00000 00001"))

        val mehta = Doctor(PREFIX + "d1", "Dr. Nisha Sample", "Diabetologist", "Sunrise Clinic", "+91 00000 00002", address = "12 Example Road"); val rao = Doctor(PREFIX + "d2", "Dr. Arun Sample", "General physician", "Shanti Nagar Hospital", "+91 00000 00003"); val iyer = Doctor(PREFIX + "d3", "Dr. Leela Sample", "Paediatrician", "Little Steps Clinic", "+91 00000 00004")
        listOf(mehta, rao, iyer).forEach { care.save(it) }
        val metformin = Medication(profileId = dev.id, name = "Metformin", strength = "500 mg", form = "Tablet", food = Food.AFTER, plan = DosePlan(ago(400), times = listOf(DoseTime(8 * 60 + 30), DoseTime(20 * 60 + 30))), doctorId = mehta.id, reason = "Diabetes", longTerm = true, stock = 9.0)
        val telmisartan = Medication(profileId = dev.id, name = "Telmisartan", strength = "40 mg", form = "Tablet", plan = DosePlan(ago(400), times = listOf(DoseTime(8 * 60 + 30))), doctorId = rao.id, reason = "Blood pressure", longTerm = true, stock = 41.0)
        val vitamin = Medication(profileId = me.id, name = "Vitamin D3", strength = "60,000 IU", form = "Capsule", food = Food.WITH, plan = DosePlan(ago(35), day + 28, listOf(DoseTime(9 * 60)), weekdays = 1 shl (today.dayOfWeek.value - 1)), doctorId = rao.id, stock = 4.0)
        listOf(metformin, telmisartan, vitamin).forEach { care.save(it) }
        for (i in 1L..27) { val d = today.minusDays(i); care.log(metformin, d, 8 * 60 + 30, 1.0, DoseState.TAKEN); care.log(metformin, d, 20 * 60 + 30, 1.0, if (i % 9 == 4L) DoseState.MISSED else DoseState.TAKEN); care.log(telmisartan, d, 8 * 60 + 30, 1.0, if (i == 12L) DoseState.SKIPPED else DoseState.TAKEN) }
        care.save(metformin); care.save(telmisartan)
        care.save(Appointment(profileId = dev.id, doctorId = mehta.id, title = "Diabetes review", place = "Sunrise Clinic", at = at(today.plusDays(2), 11), questions = listOf(Check("Is the evening dose still needed?"), Check("Which foot checks should we do at home?")), checklist = listOf(Check("Take the last three reports"), Check("Fasting since 10 pm", true))))
        care.save(Appointment(profileId = anaya.id, doctorId = iyer.id, title = "Growth check", place = "Little Steps Clinic", at = at(today.plusDays(9), 17, 30)))
        care.save(Appointment(profileId = me.id, doctorId = rao.id, title = "Annual check", place = "Shanti Nagar Hospital", at = at(today.minusDays(40), 10), state = VisitState.DONE, notes = "Repeat vitamin D after eight weeks.", followUpDay = day + 16))
        care.save(Vaccination(profileId = anaya.id, vaccine = "Tdap", dose = 1, dueDay = day + 24, scheduledBy = "Dr. Leela Sample")); care.save(Vaccination(profileId = anaya.id, vaccine = "Influenza", day = ago(210), dueDay = null, place = "Little Steps Clinic", batch = "SAMPLE-01")); care.save(Vaccination(profileId = dev.id, vaccine = "Pneumococcal", day = ago(700), place = "Shanti Nagar Hospital"))
        care.save(HealthEvent(profileId = me.id, kind = EventKind.SYMPTOM, title = "Tiredness", detail = "Most afternoons", severity = 2, at = at(today.minusDays(3), 15))); care.save(HealthEvent(profileId = dev.id, kind = EventKind.HOSPITALIZATION, title = "Observation after dizziness", detail = "One night", at = at(today.minusDays(260), 21), endDay = ago(259)))
        val bp = listOf(148 to 92, 146 to 90, 141 to 88, 143 to 89, 138 to 86, 136 to 84, 137 to 85, 133 to 82, 131 to 80, 132 to 81); bp.forEachIndexed { i, (s, d) -> labs.save(Measurement(profileId = dev.id, kind = MeasureKind.BLOOD_PRESSURE, value = s.toDouble(), second = d.toDouble(), unit = "mmHg", at = at(today.minusDays((bp.size - 1 - i) * 9L + 1), 7, 40))) }
        listOf(64.8, 64.2, 63.9, 63.1, 62.8, 62.3).forEachIndexed { i, w -> labs.save(Measurement(profileId = me.id, kind = MeasureKind.WEIGHT, value = w, unit = "kg", at = at(today.minusDays((5 - i) * 21L + 2), 7))) }
        listOf(148.0, 139.0, 142.0, 131.0, 127.0, 124.0).forEachIndexed { i, g -> labs.save(Measurement(profileId = dev.id, kind = MeasureKind.GLUCOSE, value = g, unit = "mg/dL", context = "Fasting", at = at(today.minusDays((5 - i) * 6L + 1), 7, 15))) }
        val policy = Policy(PREFIX + "p1", "Example Health Insurance", "SAMPLE/0001", "Family floater", listOf(me.id, rohan.id, dev.id, anaya.id), 1_000_000_00, 28_400_00, startDay = ago(341), endDay = day + 24, phone = "+91 00000 00005"); finance.save(policy)
        finance.save(Claim(policyId = policy.id, profileId = dev.id, number = "CLM-SAMPLE-7", reason = "Observation after dizziness", claimed = 21_350_00, approved = 18_900_00, state = ClaimState.SETTLED, day = ago(240)))
        listOf(Expense(profileId = dev.id, kind = ExpenseKind.HOSPITAL, amount = 21_350_00, reimbursed = 18_900_00, vendor = "Shanti Nagar Hospital", day = ago(258)), Expense(profileId = dev.id, kind = ExpenseKind.CONSULTATION, amount = 900_00, vendor = "Sunrise Clinic", day = ago(92)), Expense(profileId = dev.id, kind = ExpenseKind.PHARMACY, amount = 1_240_00, vendor = "Corner Pharmacy", day = ago(6)), Expense(profileId = dev.id, kind = ExpenseKind.PHARMACY, amount = 1_180_00, vendor = "Corner Pharmacy", day = ago(37)), Expense(profileId = dev.id, kind = ExpenseKind.TESTS, amount = 2_150_00, vendor = "Sunrise Diagnostics", day = ago(12)),
            Expense(profileId = me.id, kind = ExpenseKind.TESTS, amount = 3_400_00, vendor = "Sunrise Diagnostics", day = ago(44)), Expense(profileId = me.id, kind = ExpenseKind.CONSULTATION, amount = 800_00, vendor = "Shanti Nagar Hospital", day = ago(40)), Expense(profileId = anaya.id, kind = ExpenseKind.CONSULTATION, amount = 700_00, vendor = "Little Steps Clinic", day = ago(70)), Expense(profileId = rohan.id, kind = ExpenseKind.DENTAL, amount = 4_500_00, vendor = "Bright Dental", day = ago(118)), Expense(profileId = me.id, kind = ExpenseKind.PREMIUM, amount = 28_400_00, vendor = "Example Health Insurance", day = ago(341))).forEach { finance.save(it) }

        // Dev has the longest history. The newest report is left for the reader to confirm.
        val series = listOf(470L to listOf(8.4, 172.0, 148.0, 1.18, 12.9), 340L to listOf(7.9, 156.0, 131.0, 1.15, 13.1), 215L to listOf(7.6, 149.0, 118.0, 1.21, 13.0), 92L to listOf(7.1, 134.0, 104.0, 1.16, 13.4), 12L to listOf(6.8, 126.0, 96.0, 1.12, 13.6))
        val jobs = ArrayList<suspend () -> Unit>()
        series.forEachIndexed { i, (d, v) -> jobs += { report(dev, d, "Sunrise Diagnostics", "Diabetes panel", "Dr. Nisha Sample", listOf(Row("GLYCATED HAEMOGLOBIN"), Row("HbA1c", v[0], 1, "%", "4.0 - 5.6"), Row("BIOCHEMISTRY"), Row("Glucose - Fasting", v[1], 0, "mg/dL", "70 - 99"), Row("Creatinine", v[3], 2, "mg/dL", "0.70 - 1.30"), Row("LIPID PROFILE"), Row("Cholesterol - LDL", v[2], 0, "mg/dL", "< 100"), Row("Cholesterol - HDL", 38.0 + i, 0, "mg/dL", "> 40"), Row("Triglycerides", 196.0 - 12 * i, 0, "mg/dL", "< 150"), Row("HAEMATOLOGY"), Row("Haemoglobin", v[4], 1, "g/dL", "13.0 - 17.0")), i < series.lastIndex) } }
        listOf(410L to listOf(14.2, 11.4, 5.1), 228L to listOf(19.8, 11.9, 4.6), 44L to listOf(26.5, 12.3, 3.9)).forEach { (d, v) -> jobs += { report(me, d, "Sunrise Diagnostics", "Annual health check", "Dr. Arun Sample", listOf(Row("VITAMINS"), Row("Vitamin D (25-OH)", v[0], 1, "ng/mL", "30.0 - 100.0"), Row("Vitamin B12", 268.0, 0, "pg/mL", "211 - 911"), Row("HAEMATOLOGY"), Row("Haemoglobin", v[1], 1, "g/dL", "12.0 - 15.0"), Row("Platelet Count", 265.0, 0, "10^3/uL", "150 - 410"), Row("THYROID PROFILE"), Row("TSH", v[2], 2, "uIU/mL", "0.35 - 4.94")), true) } }
        jobs += { paper(rohan, 118, DocCategory.DENTAL, "Dental treatment note", "Bright Dental", listOf("Bright Dental", "Dental treatment note", "Patient: Rohan Example", "Two fillings, upper left. Next cleaning in six months.")) }
        jobs += { paper(dev, 91, DocCategory.PRESCRIPTION, "Prescription", "Sunrise Clinic", listOf("Sunrise Clinic", "Prescription", "Patient: Dev Example", "Tab. Metformin 500 mg   1-0-1 after food", "Tab. Telmisartan 40 mg   1-0-0", "Review in three months with HbA1c")) }
        jobs += { paper(dev, 259, DocCategory.DISCHARGE, "Discharge summary", "Shanti Nagar Hospital", listOf("Shanti Nagar Hospital", "Discharge summary", "Patient: Dev Example", "Admitted for observation after dizziness. Stable at discharge.", "Drink enough water. See the physician within one week.")) }
        jobs.forEachIndexed { i, j -> j(); progress((i + 1f) / jobs.size) }
    }

    private class Row(val name: String, val value: Double? = null, val places: Int = 0, val unit: String = "", val range: String = "")

    private suspend fun report(p: Profile, ago: Long, lab: String, title: String, doctor: String, rows: List<Row>, confirm: Boolean) {
        val date = today.minusDays(ago); val f = File(context.cacheDir, "sample-$ago-${p.hue}.pdf"); val doc = PdfDocument(); val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create()); val c = page.canvas; val d = date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        fun ink(size: Float, bold: Boolean = false, color: Int = Color.rgb(28, 34, 38)) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL) }
        c.drawRect(0f, 0f, 595f, 8f, ink(1f, color = Color.rgb(36, 88, 140))); c.drawText(lab, 40f, 52f, ink(20f, true, Color.rgb(36, 88, 140))); c.drawText("Invented sample report. Not a real patient.", 40f, 68f, ink(9f)); c.drawLine(40f, 80f, 555f, 80f, ink(1f))
        val age = date.year - LocalDate.ofEpochDay(p.birthDay!!).year; c.drawText("Patient Name : ${p.name}", 40f, 100f, ink(10f)); c.drawText("Age/Gender : $age Y / ${p.sex}", 40f, 116f, ink(10f)); c.drawText("Referred By : $doctor", 40f, 132f, ink(10f)); c.drawText("Collected : $d", 350f, 100f, ink(10f)); c.drawText("Reported : $d", 350f, 116f, ink(10f))
        c.drawLine(40f, 144f, 555f, 144f, ink(1f)); listOf(40f to "Test Name", 260f to "Result", 340f to "Unit", 430f to "Bio. Ref. Interval").forEach { (x, t) -> c.drawText(t, x, 160f, ink(10f, true)) }; var y = 184f
        for (r in rows) { if (r.value == null) { y += 6f; c.drawText(r.name, 40f, y, ink(10f, true, Color.rgb(36, 88, 140))); y += 18f } else { c.drawText(r.name, 48f, y, ink(10f)); c.drawText("%.${r.places}f".format(java.util.Locale.ROOT, r.value), 260f, y, ink(10f, true)); c.drawText(r.unit, 340f, y, ink(10f)); c.drawText(r.range, 430f, y, ink(10f)); y += 19f } }
        c.drawText("End of report", 270f, y + 24f, ink(9f)); doc.finishPage(page); f.outputStream().use(doc::writeTo); doc.close()
        val saved = file(f, p, date, DocCategory.LAB, title, lab, doctor) ?: return
        labs.extract(saved); if (confirm) labs.confirmAll(labs.ofDocument(saved.id).first())
    }
    private suspend fun paper(p: Profile, ago: Long, kind: DocCategory, title: String, place: String, lines: List<String>) {
        val f = File(context.cacheDir, "sample-$ago-${kind.name}.pdf"); val doc = PdfDocument(); val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create()); val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 34, 38) }
        lines.forEachIndexed { i, t -> ink.textSize = if (i == 0) 20f else 12f; ink.typeface = Typeface.create(Typeface.SANS_SERIF, if (i < 2) Typeface.BOLD else Typeface.NORMAL); page.canvas.drawText(t, 40f, 60f + i * 30f, ink) }; ink.textSize = 9f; page.canvas.drawText("Invented sample document. Not a real patient.", 40f, 800f, ink)
        doc.finishPage(page); f.outputStream().use(doc::writeTo); doc.close(); file(f, p, today.minusDays(ago), kind, title, place, "")
    }
    private suspend fun file(f: File, p: Profile, date: LocalDate, kind: DocCategory, title: String, place: String, doctor: String): Document? {
        val id = documents.import(Uri.fromFile(f)).id; f.delete(); var d = documents.get(id); var n = 0
        while (d != null && (d.ocr == OcrState.PENDING || d.ocr == OcrState.RUNNING) && n++ < 300) { delay(100); d = documents.get(id) }
        return d?.copy(profileId = p.id, category = kind, title = title, hospital = place, doctorName = doctor, day = date.toEpochDay())?.also { documents.save(it) }
    }
    companion object { const val PREFIX = "sample-" }
}
