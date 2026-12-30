package io.github.arnavdugad.healthvault.ai

import io.github.arnavdugad.healthvault.R
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.ai.Evidence
import io.github.arnavdugad.healthvault.core.ai.Source
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.AnalyteRegistry
import io.github.arnavdugad.healthvault.core.lab.LabGroup
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.core.lab.Units
import io.github.arnavdugad.healthvault.core.search.Fts
import io.github.arnavdugad.healthvault.core.search.Query
import io.github.arnavdugad.healthvault.core.search.QueryParser
import io.github.arnavdugad.healthvault.core.search.RecordType
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.Format
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** A recorded fact as the model gets it ([line]) and as the screen shows it when an answer rests on it. */
data class Record(val line: String, val title: String, val value: String = "", val detail: String = "", val status: RangeStatus? = null, val before: Set<RangeStatus> = emptySet(), val document: String? = null, val page: Int = 0, val who: String? = null, val series: String? = null, val values: Map<String, RangeStatus> = emptyMap(), /** The whole series, for its curve. */ val history: List<LabResult> = emptyList(), /** The same for what was measured at home. */ val readings: List<Measurement> = emptyList(), /** Sums by month, oldest first, for the columns. */ val months: List<Pair<LocalDate, Long>> = emptyList(), val currency: String = "INR")
class Dossier(val about: String, val facts: List<Record>) { val sources get() = facts.mapIndexed { i, f -> Source(i + 1, f.line, f.title, f.status, f.before, f.values) } }

/**
 * Chooses which records the model gets to see for a question. This is the part that makes a small model answer well: the lines that
 * matter come first, every value carries its status as worked out here, and sums are done here, never by the model.
 * Only confirmed results and only people who may be shown now are ever included.
 */
@Singleton
class Librarian @Inject constructor(@ApplicationContext private val c: Context, private val people: People, private val dump: DumpDao, private val searchDao: SearchDao, private val documents: Documents) {
    private val parser = QueryParser(); private val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private fun date(day: Long): String = LocalDate.ofEpochDay(day).format(fmt)
    private fun word(s: RangeStatus) = when (s) { RangeStatus.WITHIN -> "within range"; RangeStatus.ABOVE -> "ABOVE range"; RangeStatus.BELOW -> "BELOW range"; RangeStatus.DIFFERS -> "DIFFERS from the reference"; RangeStatus.UNKNOWN -> "no range to compare" }
    private fun out(s: RangeStatus) = s == RangeStatus.ABOVE || s == RangeStatus.BELOW || s == RangeStatus.DIFFERS

    /** One test with its newest value and up to [history] earlier ones, so that a change can be described. */
    private fun test(l: List<LabResult>, name: String?, history: Int): Record { val x = l.first(); val old = l.drop(1).distinctBy { it.day }.take(history)
        val mixed = old.any { it.rangeStatus != x.rangeStatus }; fun v(r: LabResult) = "${r.valueText} ${Units.shown(r.unit)}".trim()
        val line = (name?.let { "$it, " }.orEmpty()) + "${x.name}${area(x)}: ${v(x)} on ${date(x.day)} (range ${x.rangeText?.take(60) ?: "none"}; ${word(x.rangeStatus)})" + if (old.isEmpty()) "" else ". Earlier: " + old.joinToString(", ") { "${if (Units.same(it.unit, x.unit)) it.valueText else v(it)} on ${date(it.day)}" + if (mixed) " (${word(it.rangeStatus)})" else "" } + trend(l.take(history + 1).filter { Units.same(it.unit, x.unit) && it.comparator == null }.mapNotNull { r -> r.value?.let { r.day to it } })
        return Record(line, x.name, v(x), listOfNotNull(name, Format.date(x.day), x.lab.ifBlank { null }).joinToString(" · "), x.rangeStatus, old.map { it.rangeStatus }.toSet(), x.documentId, x.page ?: 0, x.profileId, x.seriesKey, (old.reversed() + x).filter { it.value != null }.associate { Evidence.norm(it.valueText.trim()) to it.rangeStatus }, l.filter { it.day <= x.day }) }

    /** Says what a test belongs to. A small model does not always connect "kidney" with creatinine. */
    private fun area(x: LabResult) = when (x.analyte?.group) { null, LabGroup.OTHER, LabGroup.VITAMINS -> ""; LabGroup.BLOOD -> " (blood count)"; LabGroup.HEART -> " (heart, cholesterol)"; LabGroup.INFLAMMATION -> " (inflammation)"; else -> " (${x.analyte!!.group.name.lowercase()})" }

    /** How the values moved, newest first, worked out here so that the model only has to say it. */
    private fun trend(l: List<Pair<Long, Double>>): String { val v = l.distinctBy { it.first }; if (v.size < 2) return ""; val (d1, b) = v.first(); val (d0, a) = v.last(); val steps = v.map { it.second }.zipWithNext { n, o -> n - o }; val pct = if (a != 0.0) (b - a) / a * 100 else 0.0; if (d1 == d0) return ""
        val how = if (kotlin.math.abs(pct) < 2) "stayed about the same" else (if (b > a) "rose" else "fell") + if (steps.size > 1) (if (steps.all { it <= 0 } || steps.all { it >= 0 }) " steadily" else ", with ups and downs,") else ""
        return ". TREND: it $how from ${Format.number(a)} to ${Format.number(b)}" + (if (kotlin.math.abs(pct) < 2) "" else ", a change of ${Format.number(kotlin.math.abs(b - a))} or ${Format.number(kotlin.math.abs(pct), 0)} %,") + " since ${date(d0)}" }

    private fun person(p: Profile, many: Boolean) = Record(listOfNotNull(p.name + if (p.relation == Relation.SELF) " (the user)" else if (p.relation != Relation.OTHER) " (the user's ${p.relation.name.lowercase()})" else "", p.birthDay?.let { Format.age(c, it) + " old" }, p.sex?.name?.lowercase(), p.bloodGroup?.let { "blood group $it" }, p.heightCm?.let { "height ${Format.number(it, 0)} cm" }).joinToString(", "), p.name, p.bloodGroup.orEmpty(), if (many) "" else p.birthDay?.let { Format.age(c, it) }.orEmpty(), who = p.id)
    private fun kind(k: FactKind) = when (k) { FactKind.ALLERGY -> "Allergy"; FactKind.CONDITION -> "Condition"; FactKind.SURGERY -> "Past surgery" }

    /** Everything that helps with [question], the most useful lines first, until [room] characters are used up. */
    suspend fun forQuestion(question: String, room: Int): Dossier {
        val a = people.current(); val today = LocalDate.now(); val q = parser.parse(question, people.persons(), today); val t = question.lowercase()
        // "My" without anybody else means the person who holds the phone.
        val mine = if (q.people.isEmpty() && Regex("\\b(?:my|me|i|mine)\\b").containsMatchIn(t) && !Regex("\\b(?:our|we|us|family|everyone|everybody|all of)\\b").containsMatchIn(t)) a.visible.firstOrNull { it.relation == Relation.SELF }?.id else null
        val who = q.people.map { it.id }.ifEmpty { mine?.let(::listOf) ?: a.ids }.filter { it in a.visibleIds }; val many = who.size > 1; fun n(id: String?) = if (many) a[id]?.name?.substringBefore(' ') else null
        fun span(day: Long?) = day != null && (q.from == null || day >= q.from!!.toEpochDay()) && (q.to == null || day <= q.to!!.toEpochDay())
        val timed = q.from != null || q.to != null
        val must = ArrayList<Record>(); val good = ArrayList<Record>(); val rest = ArrayList<Record>()
        who.mapNotNull { a[it] }.forEach { must += person(it, many) }
        dump.facts().filter { it.profileId in who }.forEach { f -> (if (q.analytes.isEmpty()) must else good) += Record(listOfNotNull(n(f.profileId), "${kind(f.kind)}: ${f.title}${if (f.detail.isBlank()) "" else ", ${f.detail}"}${f.day?.let { " (${date(it)})" }.orEmpty()}").joinToString(", "), f.title, kind(f.kind), n(f.profileId).orEmpty(), document = f.documentId, who = f.profileId) }
        val meds = dump.medications().filter { it.profileId in who }.sortedByDescending { it.running }; val asksMeds = RecordType.MEDICATION in q.types || Regex("medic|tablet|pill|drug|dose|taking").containsMatchIn(t)
        fun left(m: Medication) = if (m.running) m.stock?.let { m.plan.lastsUntil(it, today) } else null
        meds.forEach { m -> if (m.running || asksMeds) (if (asksMeds || q.analytes.isEmpty()) must else good) += Record(listOfNotNull(n(m.profileId), (if (m.running) "Current medicine: " else "Finished medicine: ") + "${m.name} ${m.strength}".trim() + ", " + Format.schedule(c, m) + (if (m.reason.isBlank()) "" else ", for ${m.reason}") + (if (m.doctorName.isBlank()) "" else ", from ${m.doctorName}") + ", since ${date(m.plan.startDay)}" + (m.plan.endDay?.let { " until ${date(it)}" }.orEmpty()) + (left(m)?.let { ", stock lasts until ${date(it.toEpochDay())}" }.orEmpty())).joinToString(", "), "${m.name} ${m.strength}".trim(), Format.schedule(c, m), n(m.profileId).orEmpty(), document = m.documentId, who = m.profileId) }

        val every = dump.labs().filter { it.profileId in who }; val unsure = every.filter { it.status == Verification.PENDING }.mapNotNull { it.documentId }.toSet()
        if (TODO.containsMatchIn(t)) { unsure.forEach { id -> documents.get(id)?.let { d -> must += Record(listOfNotNull(n(d.profileId), "To do: ${every.count { it.documentId == id && it.status == Verification.PENDING }} results of \"${d.title}\" of ${date(d.day)} are waiting to be checked by the user").joinToString(", "), d.title, Format.date(d.day), n(d.profileId).orEmpty(), document = id) } }
            meds.forEach { m -> left(m)?.takeIf { it <= today.plusDays(m.refillDays.toLong()) }?.let { must += Record(listOfNotNull(n(m.profileId), "To do: ${m.name} is running out, enough until ${date(it.toEpochDay())}").joinToString(", "), m.name, Format.date(it.toEpochDay()), n(m.profileId).orEmpty(), who = m.profileId) } }
            dump.policies().filter { p -> (p.profileIds.isEmpty() || p.profileIds.any { it in who }) && p.endDay != null && p.endDay <= today.toEpochDay() + p.remindDays }.forEach { p -> must += Record("To do: insurance ${p.insurer} ends on ${date(p.endDay!!)}", p.insurer, Format.date(p.endDay)) } }
        val labs = every.filter { it.status != Verification.PENDING && (!timed || span(it.day)) }.sortedByDescending { it.day }.groupBy { it.profileId to it.seriesKey }.values.toList()
        val asked = labs.filter { it[0].code in q.analytes }; val newest = asked.isEmpty() && NEWEST.containsMatchIn(t)
        val told = if (newest) newest(who, ::n, must) else emptySet()
        val groups = (asked.mapNotNull { it[0].analyte?.group } + GROUPS.filter { (r, _) -> r.containsMatchIn(t) }.flatMap { it.second }).toSet()
        val words = q.terms.filter { it.length > 2 }; val named = labs.filter { l -> l !in asked && words.any { w -> l[0].printedName.contains(w, true) || l[0].name.contains(w, true) } }
        val near = labs.filter { it !in asked && it !in named && it[0].analyte?.group in groups }; val broad = Regex("report|result|test|health|summar|overview|abnormal|outside|high|low|worse|better|chang|improv|normal|worr|import").containsMatchIn(t); val money = RecordType.EXPENSE in q.types || RecordType.INSURANCE in q.types
        if (COMPARE.containsMatchIn(t)) who.forEach { id -> compared(id, labs.flatten().filter { it.profileId == id && it.documentId != null }, asked.map { it[0].seriesKey }.toSet(), groups, n(id))?.let { r -> must += r; waiting(every.filter { it.profileId == id }, documents.get(r.document!!)?.day ?: 0, ::n, must) } }
        (asked + named).forEach { must += test(it, n(it[0].profileId), 8) }; near.sortedByDescending { out(it[0].rangeStatus) }.forEach { (if (asked.isEmpty()) must else good) += test(it, n(it[0].profileId), 4) }
        if (!money || broad) { val left = (labs - (asked + named + near).toSet()).filter { it[0].profileId + it[0].seriesKey !in told }; val (off, fine) = left.partition { out(it[0].rangeStatus) }; off.forEach { (if (broad && asked.isEmpty() && !newest) must else rest) += test(it, n(it[0].profileId), 3) }; if (broad) fine.forEach { rest += test(it, n(it[0].profileId), 1) } }
        if (q.analytes.isNotEmpty() && asked.isEmpty() && !("blood group" in t && who.any { a[it]?.bloodGroup != null })) must += Record("No confirmed result is stored for: " + q.analytes.mapNotNull { AnalyteRegistry.default[it]?.name }.distinct().take(6).joinToString(", "), c.getString(R.string.no_results))

        val measured = Regex("weight|pressure|\\bbp\\b|pulse|heart rate|oxygen|spo2|sugar|glucose|temperature|fever|measur|reading").containsMatchIn(t)
        dump.measurements().filter { it.profileId in who && (!timed || span(Format.zoned(it.at).toLocalDate().toEpochDay())) }.groupBy { Triple(it.profileId, it.kind, it.name) }.values.forEach { l -> val s = l.sortedByDescending { it.at }; val m = s[0]; fun v(x: Measurement) = (if (x.second != null) "${Format.number(x.value, 0)}/${Format.number(x.second, 0)}" else Format.number(x.value, 1)) + " " + x.unit
            val label = m.name.ifBlank { m.kind.name.lowercase().replace('_', ' ') }
            (if (measured) must else rest) += Record(listOfNotNull(n(m.profileId), "Measured at home, $label: ${v(m)} on ${date(Format.zoned(m.at).toLocalDate().toEpochDay())}" + if (s.size > 1) ". Average of ${s.size} readings: ${Format.number(s.map { it.value }.average(), 1)}${s.mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.let { "/" + Format.number(it.average(), 1) }.orEmpty()} ${m.unit}. Earlier: " + s.drop(1).take(5).joinToString(", ") { "${v(it)} on ${date(Format.zoned(it.at).toLocalDate().toEpochDay())}" } + trend(s.take(6).map { Format.zoned(it.at).toLocalDate().toEpochDay() to it.value }) else "").joinToString(", "), label.replaceFirstChar(Char::uppercase), v(m), listOfNotNull(n(m.profileId), Format.dateTime(c, m.at)).joinToString(" · "), who = m.profileId, readings = s) }

        val doctors = dump.doctors().associateBy { it.id }; val asksVisits = RecordType.APPOINTMENT in q.types || RecordType.DOCTOR in q.types || Regex("visit|appointment|doctor|next|coming|follow|see ").containsMatchIn(t); val now = System.currentTimeMillis()
        dump.appointments().filter { it.profileId in who && it.state != VisitState.CANCELLED }.sortedBy { if (it.at > now) it.at - now else (now - it.at) + 1_000_000_000_000 }.take(if (asksVisits) 10 else 3).forEach { v -> (if (asksVisits) must else rest) += Record(listOfNotNull(n(v.profileId), (if (v.at > now) "Planned visit: " else "Past visit: ") + v.title + (doctors[v.doctorId]?.let { " with ${it.name}${if (it.specialty.isBlank()) "" else " (${it.specialty})"}" }.orEmpty()) + (if (v.place.isBlank()) "" else " at ${v.place}") + " on ${date(Format.zoned(v.at).toLocalDate().toEpochDay())}, ${Format.time(c, Format.zoned(v.at).toLocalTime())}" + (if (v.notes.isBlank()) "" else ". Notes: ${v.notes.take(200)}")).joinToString(", "), v.title, Format.dateTime(c, v.at), listOfNotNull(n(v.profileId), v.place.ifBlank { null }).joinToString(" · "), who = v.profileId) }
        if (RecordType.DOCTOR in q.types || Regex("doctor|specialist|phone|number").containsMatchIn(t)) doctors.values.take(12).forEach { d -> good += Record("Doctor: ${listOf(d.name, d.specialty, d.hospital, d.phone).filter(String::isNotBlank).joinToString(", ")}", d.name, d.specialty, d.hospital) }
        val shots = RecordType.VACCINATION in q.types || t.contains("vaccin") || t.contains("booster")
        dump.vaccinations().filter { it.profileId in who && (shots || it.day == null && it.dueDay != null) }.forEach { v -> (if (shots) must else rest) += Record(listOfNotNull(n(v.profileId), "Vaccine ${v.vaccine}, dose ${v.dose}: " + (v.day?.let { "given ${date(it)}" } ?: v.dueDay?.let { "due ${date(it)}" } ?: "no date")).joinToString(", "), v.vaccine, v.day?.let(Format::date) ?: v.dueDay?.let(Format::date).orEmpty(), n(v.profileId).orEmpty(), document = v.documentId, who = v.profileId) }
        val asksEvents = Regex("symptom|pain|happen|hospital|admit|diagnos|note|when did").containsMatchIn(t); dump.events().filter { it.profileId in who }.sortedByDescending { it.at }.take(if (asksEvents) 12 else 4).forEach { e -> (if (asksEvents) must else rest) += Record(listOfNotNull(n(e.profileId), "${e.kind.name.lowercase().replaceFirstChar(Char::uppercase)}: ${e.title}${if (e.detail.isBlank()) "" else ", ${e.detail.take(160)}"} on ${date(Format.zoned(e.at).toLocalDate().toEpochDay())}").joinToString(", "), e.title, "", Format.dateTime(c, e.at), document = e.documentId, who = e.profileId) }
        if (money || Regex("spen[dt]|cost|paid|bill|expens|money|₹|rupee").containsMatchIn(t)) expenses(q, t, who.toSet(), ::span, timed, ::n, must)
        if (RecordType.INSURANCE in q.types || Regex("insur|policy|cover|claim|premium|cashless").containsMatchIn(t)) { dump.policies().filter { p -> p.profileIds.isEmpty() || p.profileIds.any { it in who } }.forEach { p -> must += Record("Insurance: ${listOf(p.insurer, p.plan, if (p.number.isBlank()) "" else "policy ${p.number}").filter(String::isNotBlank).joinToString(", ")}, covers ${Money.format(p.insured, p.currency)}, premium ${Money.format(p.premium, p.currency)}${p.endDay?.let { ", valid until ${date(it)}" }.orEmpty()}", p.insurer, Money.format(p.insured, p.currency), p.endDay?.let(Format::date).orEmpty(), document = p.documentId) }
            dump.claims().filter { it.profileId in who }.forEach { k -> must += Record("Claim ${k.number}: ${k.reason}, claimed ${Money.format(k.claimed)}, approved ${Money.format(k.approved)}, ${k.state.name.lowercase()}, ${date(k.day)}", k.reason.ifBlank { k.number }, Money.format(k.claimed), Format.date(k.day), who = k.profileId) } }

        documentFacts(q, who, ::span, timed, ::n, t, unsure, (asked + named + near).isNotEmpty(), must, good)
        var used = 0; val all = (must + good + rest).distinctBy { it.line }.takeWhile { used += it.line.length + 8; used < room }
        return Dossier("Today is ${date(today.toEpochDay())}. " + if (many) "The question is about the family." else a[who.firstOrNull()]?.let { "The question is about ${it.name}${if (it.relation == Relation.SELF) ", who is asking" else ", the user's ${it.relation.name.lowercase()}"}." }.orEmpty(), all)
    }

    /** "The latest report" is one certain report. It comes first, with its own results, and a newer one that nobody has checked is named. */
    private suspend fun newest(who: List<String>, n: (String?) -> String?, out: MutableList<Record>): Set<String> { val all = dump.labs().filter { it.profileId in who }; val done = all.filter { it.status != Verification.PENDING }.sortedByDescending { it.day }; val id = done.firstOrNull { it.documentId != null }?.documentId ?: return emptySet(); val d = documents.get(id) ?: return emptySet()
        val here = done.filter { it.documentId == id }; val off = here.filter { out(it.rangeStatus) }; val p = n(d.profileId)
        out += Record("THE NEWEST CONFIRMED LAB REPORT is \"${d.title}\" of ${date(d.day)}${if (d.hospital.isBlank()) "" else " from ${d.hospital}"}${p?.let { ", for $it" }.orEmpty()}. It has ${here.size} results, ${off.size} of them outside their range. They follow here:", d.title, Format.date(d.day), listOfNotNull(p, d.hospital.ifBlank { null }).joinToString(" · "), document = id)
        (off + (here - off.toSet())).forEach { x -> out += test(done.filter { it.profileId == x.profileId && it.seriesKey == x.seriesKey && it.day <= x.day }.let { l -> listOf(x) + l.filter { it.id != x.id } }, p, 4) }
        waiting(all, d.day, n, out); return here.map { it.profileId + it.seriesKey }.toSet() }
    /** Names reports after [day] that nobody has checked, so that an answer does not pass for the newest state. */
    private suspend fun waiting(all: List<LabResult>, day: Long, n: (String?) -> String?, out: MutableList<Record>) {
        all.filter { it.status == Verification.PENDING && it.day > day && it.documentId != null }.groupBy { it.documentId!! }.forEach { (k, l) -> documents.get(k)?.let { w -> out += Record("Not included here: a later report, \"${w.title}\" of ${date(w.day)}${n(w.profileId)?.let { ", for $it" }.orEmpty()}, has ${l.size} results waiting to be checked by the user. Its values are unknown until then.", w.title, Format.date(w.day), n(w.profileId).orEmpty(), document = k) } } }

    /** What changed between the two newest reports that share tests, worked out line by line. */
    private suspend fun compared(id: String, l: List<LabResult>, wanted: Set<String>, groups: Set<LabGroup>, name: String?): Record? {
        val fit = l.filter { (groups.isEmpty() && wanted.isEmpty()) || it.seriesKey in wanted || it.analyte?.group in groups }; val ids = fit.sortedByDescending { it.day }.map { it.documentId!! }.distinct(); if (ids.size < 2) return null
        val new = l.filter { it.documentId == ids[0] }.associateBy { it.seriesKey }; val old = ids.drop(1).firstOrNull { o -> l.any { it.documentId == o && it.seriesKey in new } }?.let { o -> l.filter { it.documentId == o }.associateBy { it.seriesKey } } ?: return null; val a = documents.get(ids[0]) ?: return null
        val lines = new.filter { it.key in old }.toList().sortedByDescending { (_, x) -> out(x.rangeStatus) }.take(16).map { (k, x) -> val o = old.getValue(k); val u = { r: LabResult -> Units.shown(r.unit) }; "${x.name} ${o.valueText}${if (Units.same(o.unit, x.unit)) "" else " " + u(o)} -> ${x.valueText} ${u(x)}".trim() + " (${if (o.rangeStatus == x.rangeStatus) "both ${word(x.rangeStatus)}" else "was ${word(o.rangeStatus)}, now ${word(x.rangeStatus)}"})" }
        val day = old.values.first().day
        return Record(listOfNotNull(name, "COMPARISON of the two newest checked reports, the one of ${date(day)} (old) and the one of ${date(a.day)} (new), \"${a.title}\": " + lines.joinToString("; ")).joinToString(", "), a.title, "", "${Format.date(day)} – ${Format.date(a.day)}", document = a.id, who = id)
    }

    private suspend fun expenses(q: Query, question: String, who: Set<String>, span: (Long?) -> Boolean, timed: Boolean, n: (String?) -> String?, out: MutableList<Record>) {
        val l = dump.expenses().filter { e -> e.profileId in who && (!timed || span(e.day)) && (q.minAmount == null || e.amount > q.minAmount!!) && (q.maxAmount == null || e.amount < q.maxAmount!!) }.sortedByDescending { it.day }; if (l.isEmpty()) { out += Record("No matching expenses are recorded.", c.getString(R.string.expenses)); return }
        fun sum(x: List<Expense>) = x.groupBy { it.currency }.map { (k, v) -> Money.format(v.sumOf { it.amount }, k) }.joinToString(" + ")
        val from = date(l.last().day); val to = date(l.first().day)
        fun kind(k: ExpenseKind) = k.name.lowercase()
        // Months without a payment count as well, or the columns would hide them.
        fun months(x: List<Expense>): List<Pair<LocalDate, Long>> { val m = x.filter { it.currency == x[0].currency }.groupBy { LocalDate.ofEpochDay(it.day).withDayOfMonth(1) }; val end = m.keys.max(); return generateSequence(maxOf(m.keys.min(), end.minusMonths(11))) { it.plusMonths(1) }.takeWhile { it <= end }.map { k -> k to m[k].orEmpty().sumOf { it.amount } }.toList() }
        val kinds = l.groupBy { it.kind }
        val each = if (kinds.size < 2) emptyList() else kinds.toList().sortedByDescending { (k, _) -> question.contains(kind(k).take(6)) }.map { (k, v) -> question.contains(kind(k).take(6)) to Record("Spent only on ${kind(k)}, from $from to $to: ${sum(v)} in ${v.size} ${if (v.size == 1) "payment" else "payments"}", kind(k).replaceFirstChar(Char::uppercase), sum(v), "$from – $to", months = months(v), currency = v[0].currency) }
        out += each.filter { it.first }.map { it.second }
        out += Record("Spent on everything together, ${l.size} expenses from $from to $to: ${sum(l)}, of which reimbursed ${Money.format(l.sumOf { it.reimbursed }, l[0].currency)}", c.getString(R.string.expenses), sum(l), "$from – $to", months = months(l), currency = l[0].currency)
        out += each.filterNot { it.first }.map { it.second }
        if (l.map { it.profileId }.distinct().size > 1) l.groupBy { it.profileId }.forEach { (k, v) -> out += Record("Of these for ${n(k)}: ${sum(v)}", n(k).orEmpty(), sum(v)) }
        l.take(12).forEach { out += Record("${date(it.day)} ${it.vendor.ifBlank { it.kind.name.lowercase() }}: ${Money.format(it.amount, it.currency)}${n(it.profileId)?.let { x -> " for $x" }.orEmpty()}${if (it.note.isBlank()) "" else ", ${it.note.take(80)}"}", it.vendor.ifBlank { it.kind.name.lowercase() }, Money.format(it.amount, it.currency), Format.date(it.day), document = it.documentId, who = it.profileId) }
    }

    private suspend fun documentFacts(q: Query, who: List<String>, span: (Long?) -> Boolean, timed: Boolean, n: (String?) -> String?, t: String, unsure: Set<String>, tested: Boolean, must: MutableList<Record>, good: MutableList<Record>) {
        val docs = dump.documents().filter { it.profileId in who && (!timed || span(it.day)) }.sortedByDescending { it.day }; val asks = q.categories.isNotEmpty() || RecordType.DOCUMENT in q.types || Regex("document|report|scan|x-?ray|ultrasound|echo|ecg|prescri|discharge|paper|file").containsMatchIn(t)
        fun fact(d: Document) = Record(listOfNotNull(n(d.profileId), "Document of ${date(d.day)}: ${d.title.ifBlank { d.category.name.lowercase() }}${if (d.hospital.isBlank()) "" else ", ${d.hospital}"}${if (d.doctorName.isBlank()) "" else ", ${d.doctorName}"}" + (d.insight?.takeIf { it.from.isEmpty() && d.category != DocCategory.LAB }?.let { i -> (if (i.summary.isBlank()) "." else ". ${i.summary.take(320)}") + (i.findings.filter { it.sure }.takeIf { it.isNotEmpty() }?.joinToString("; ", " Findings: ") { it.text.take(120) }.orEmpty()) + (i.next.filter { it.sure }.takeIf { it.isNotEmpty() }?.joinToString("; ", " It advises: ") { it.text.take(120) }.orEmpty()) }.orEmpty())).joinToString(", "), d.title.ifBlank { d.category.name.lowercase().replaceFirstChar(Char::uppercase) }, "", listOfNotNull(n(d.profileId), Format.date(d.day), d.hospital.ifBlank { null }).joinToString(" · "), document = d.id, who = d.profileId)
        val match = docs.filter { q.categories.isEmpty() || it.category in q.categories }.take(q.limit ?: 14); match.forEachIndexed { i, d -> (if (asks && i < 8) must else good) += fact(d) }
        // The lines around each word of the question, cut from the page they stand on.
        val terms = (q.terms + q.named).filter { it.length > 2 }.distinct(); Fts.match(terms)?.let { m -> var k = 0
            for (h in searchDao.match(m, who, 40).filter { it.type == RecordType.DOCUMENT }.take(6)) {
                // Values of a laboratory report count once somebody has confirmed them. The raw print would lead around that.
                if (h.refId in unsure || tested && docs.any { it.id == h.refId && it.category == DocCategory.LAB }) continue
                for (p in documents.pageList(h.refId)) { val lines = p.text.lines(); val hit = lines.indices.firstOrNull { i -> terms.any { lines[i].contains(it, true) } } ?: continue; if (k++ >= 6) return
                val text = lines.subList((hit - 1).coerceAtLeast(0), (hit + 5).coerceAtMost(lines.size)).joinToString(" / ").take(420); (if (q.analytes.isEmpty()) must else good) += Record(listOfNotNull(n(h.profileId), "Printed on page ${p.number + 1} of ${h.title}${h.day?.let { ", ${date(it)}" }.orEmpty()}: \"${text.replace('"', '\'')}\"").joinToString(", "), h.title, "", listOfNotNull(n(h.profileId), c.getString(R.string.page_a265, "${p.number + 1}")).joinToString(" · "), document = h.refId, page = p.number, who = h.profileId) } } }
    }

    /** The confirmed results of one report, each with its earlier values. */
    suspend fun forReport(d: Document, room: Int): Dossier { val p = people.current()[d.profileId]; val all = dump.labs().filter { it.profileId == d.profileId && it.status != Verification.PENDING }.sortedByDescending { it.day }; val here = all.filter { it.documentId == d.id }
        val facts = here.sortedBy { !out(it.rangeStatus) }.map { x -> test(listOf(x) + all.filter { it.seriesKey == x.seriesKey && it.documentId != d.id && it.day < x.day }, null, 1) }; var used = 0
        return Dossier("Lab report of ${date(d.day)}" + p?.let { " of ${it.name}${it.birthDay?.let { b -> ", ${Format.age(c, b)} old" }.orEmpty()}${it.sex?.let { s -> ", ${s.name.lowercase()}" }.orEmpty()}. " + (if (it.relation == Relation.SELF) "The reader is this person: write \"you\"." else "The reader is a relative: write about ${it.name.substringBefore(' ')} by name and never write \"you\".") }.orEmpty() + " Of ${here.size} results, ${here.count { out(it.rangeStatus) }} are outside their range.", facts.takeWhile { used += it.line.length + 8; used < room }) }
    fun key(l: List<LabResult>) = l.filter { it.status != Verification.PENDING }.sortedBy { it.id }.joinToString("|") { it.id + it.valueText + it.unit + it.rangeText }.hashCode().toString(16) + "-" + l.count { it.status != Verification.PENDING }

    /** One person's records as a whole, for an overview or to prepare a visit. */
    suspend fun forPerson(p: Profile, room: Int): Dossier { val today = LocalDate.now().toEpochDay(); val now = System.currentTimeMillis(); val f = ArrayList<Record>(); f += person(p, false)
        dump.facts().filter { it.profileId == p.id }.forEach { f += Record("${kind(it.kind)}: ${it.title}${if (it.detail.isBlank()) "" else ", ${it.detail}"}", it.title, kind(it.kind)) }; dump.medications().filter { it.profileId == p.id && it.running }.forEach { m -> f += Record("Current medicine: ${m.name} ${m.strength}".trim() + ", ${Format.schedule(c, m)}" + (if (m.reason.isBlank()) "" else ", for ${m.reason}") + ", since ${date(m.plan.startDay)}", "${m.name} ${m.strength}".trim(), Format.schedule(c, m), document = m.documentId) }
        val labs = dump.labs().filter { it.profileId == p.id && it.status != Verification.PENDING }.sortedByDescending { it.day }.groupBy { it.seriesKey }.values; val (off, fine) = labs.partition { out(it[0].rangeStatus) }
        off.sortedByDescending { it[0].day }.take(26).forEach { f += test(it, null, 3) }; if (fine.isNotEmpty()) f += Record("${fine.size} other tests were within their range or have none at the latest measurement, for example " + fine.filter { it[0].rangeStatus == RangeStatus.WITHIN }.take(8).joinToString(", ") { it[0].name }, c.getString(R.string.lab_results))
        off.filter { today - it[0].day > 270 }.take(4).forEach { f += Record("Not repeated for ${(today - it[0].day) / 30} months: ${it[0].name}, last ${date(it[0].day)}", it[0].name, "", Format.date(it[0].day), series = it[0].seriesKey, who = p.id) }
        dump.appointments().filter { it.profileId == p.id && it.state == VisitState.PLANNED && it.at > now }.sortedBy { it.at }.take(4).forEach { f += Record("Planned visit: ${it.title}${if (it.place.isBlank()) "" else " at ${it.place}"} on ${date(Format.zoned(it.at).toLocalDate().toEpochDay())}", it.title, Format.dateTime(c, it.at)) }; dump.vaccinations().filter { it.profileId == p.id && it.day == null && it.dueDay != null }.take(4).forEach { f += Record("Vaccine due: ${it.vaccine}, dose ${it.dose}, ${date(it.dueDay!!)}", it.vaccine, Format.date(it.dueDay)) }
        dump.documents().filter { it.profileId == p.id && it.category != DocCategory.LAB && it.insight?.from == "" && (it.insight.summary.isNotBlank() || it.insight.next.isNotEmpty()) }.sortedByDescending { it.day }.take(5).forEach { d -> val i = d.insight!!; f += Record("Document of ${date(d.day)}: ${d.title}. ${i.summary.take(260)}" + i.next.filter { it.sure }.takeIf { it.isNotEmpty() }?.joinToString("; ", " It advises: ") { it.text.take(120) }.orEmpty(), d.title, "", Format.date(d.day), document = d.id) }
        var used = 0; return Dossier("Today is ${date(today)}. The overview is about ${p.name}.", f.takeWhile { used += it.line.length + 8; used < room }) }

    private companion object { val TODO = Regex("attention|to-?do|to do|urgent|pending|overdue|remind|missing|missed|forg[eo]t|next steps?|coming up|this week|this month|important"); val COMPARE = Regex("compar|differen|versus|\\bvs\\b|previous (?:report|test)|(?:last|latest|newest|two) (?:two |few )?(?:\\w+ )?reports|since the last")
        val NEWEST = Regex("\\b(?:newest|latest|last|recent|new)\\b.{0,24}\\b(?:reports?|tests|results|labs?|blood ?work|check-?up)\\b"); val GROUPS = listOf(Regex("liver|hepat|bilirubin|jaundice") to listOf(LabGroup.LIVER), Regex("kidney|renal") to listOf(LabGroup.KIDNEY), Regex("heart|lipid|cholest|cardiac") to listOf(LabGroup.HEART), Regex("sugar|diabet|glucose") to listOf(LabGroup.SUGAR), Regex("thyroid") to listOf(LabGroup.THYROID), Regex("vitamin|deficien") to listOf(LabGroup.VITAMINS), Regex("bone|calcium") to listOf(LabGroup.BONE), Regex("inflamm|infection") to listOf(LabGroup.INFLAMMATION), Regex("blood count|cbc|h[a]?emoglobin|an[a]?emia|iron|platelet") to listOf(LabGroup.BLOOD), Regex("urine") to listOf(LabGroup.URINE), Regex("pancrea") to listOf(LabGroup.PANCREAS)) }
}
