package io.github.arnavdugad.healthvault.ai

import io.github.arnavdugad.healthvault.core.lab.Units
import io.github.arnavdugad.healthvault.R
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.assistant.Intent
import io.github.arnavdugad.healthvault.core.assistant.Planner
import io.github.arnavdugad.healthvault.core.lab.AnalyteRegistry
import io.github.arnavdugad.healthvault.core.search.Fts
import io.github.arnavdugad.healthvault.core.search.Query
import io.github.arnavdugad.healthvault.core.search.RecordType
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.Format
import io.github.arnavdugad.healthvault.ui.res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class AnswerKind { RECORDS, EDUCATION, NOTHING, DECLINED, URGENT }
/** One recorded fact. [documentId] and [page] say where it was read, when it came from a document. */
data class FactLine(val title: String, val value: String, val detail: String, val documentId: String? = null, val page: Int? = null)
data class Passage(val documentId: String, val title: String, val page: Int, val text: String)
data class Answer(val kind: AnswerKind, val text: String, val lines: List<FactLine> = emptyList(), val passages: List<Passage> = emptyList(), val careNote: Boolean = false)

/** Answers from the records with plain rules and the search index. It works without any AI model. */
@Singleton
class Assistant @Inject constructor(@ApplicationContext private val c: Context, private val people: People, private val search: Search, private val dump: DumpDao, private val searchDao: SearchDao, private val documents: Documents) {
    private val planner = Planner()
    private fun date(day: Long) = Format.date(LocalDate.ofEpochDay(day))

    suspend fun ask(text: String): Answer = withContext(Dispatchers.Default) {
        val a = people.current(); val plan = planner.plan(text, people.persons(), LocalDate.now()); val q = plan.query
        // Without a name the question is about whoever is on show.
        val who = q.people.map { it.id }.ifEmpty { a.ids }.filter { it in a.visibleIds }.toSet(); val names = a.visible.associate { it.id to it.name }
        fun inRange(day: Long) = (q.from == null || day >= q.from!!.toEpochDay()) && (q.to == null || day <= q.to!!.toEpochDay())
        suspend fun labs() = dump.labs().filter { it.profileId in who && it.status != Verification.PENDING && it.code in q.analytes && inRange(it.day) }.sortedByDescending { it.day }
        fun line(l: LabResult) = FactLine(l.name, "${l.valueText} ${Units.shown(l.unit)}".trim(), listOfNotNull(names[l.profileId].takeIf { who.size > 1 }, date(l.day), c.getString(l.rangeStatus.res), l.rangeText?.let { c.getString(R.string.range_on_the_report, it) }).joinToString(" · "), l.documentId, l.page)
        fun docs(l: List<Document>) = l.map { d -> FactLine(d.title, "", listOfNotNull(names[d.profileId].takeIf { who.size > 1 }, date(d.day), d.hospital.ifBlank { null }).joinToString(" · "), d.id, 0) }
        fun nothing(t: String) = Answer(AnswerKind.NOTHING, t)
        val tests = q.analytes.mapNotNull { AnalyteRegistry.default[it]?.shortName }.joinToString(", ")
        when (plan.intent) {
            Intent.URGENT -> Answer(AnswerKind.URGENT, c.getString(R.string.this_may_need_urgent_help_in_india_call_112))
            Intent.TREATMENT -> Answer(AnswerKind.DECLINED, c.getString(R.string.i_cant_advise_on_starting_stopping_or_changi), careNote = true)
            Intent.DIAGNOSIS -> Answer(AnswerKind.DECLINED, c.getString(R.string.i_cant_say_what_a_result_or_symptom_means_fo), lines = if (q.analytes.isNotEmpty()) labs().take(5).map(::line) else emptyList(), careNote = true)
            Intent.EXPLAIN -> Answer(AnswerKind.EDUCATION, "${plan.term}: ${Planner.glossary[plan.term]}")
            Intent.LATEST_RESULT -> labs().let { l -> val latest = l.groupBy { it.profileId + it.code }.map { it.value.first() }; if (latest.isEmpty()) nothing(c.getString(R.string.no_confirmed_result_for_was_found, tests)) else Answer(AnswerKind.RECORDS, c.getString(R.string.the_latest_confirmed_result_for, tests), latest.map(::line)) }
            Intent.PREVIOUS_RESULT -> labs().let { l -> val prev = l.groupBy { it.profileId + it.code }.mapNotNull { (_, v) -> v.firstOrNull { it.day < v.first().day } }; if (prev.isEmpty()) nothing(if (l.isEmpty()) c.getString(R.string.no_confirmed_result_for_was_found, tests) else c.getString(R.string.there_is_only_one_recorded_date_for_so_there, tests)) else Answer(AnswerKind.RECORDS, c.getString(R.string.the_result_before_the_latest_one), prev.map(::line)) }
            Intent.LAST_TESTED -> labs().let { l -> if (l.isEmpty()) nothing(c.getString(R.string.no_confirmed_result_for_was_found, tests)) else Answer(AnswerKind.RECORDS, c.getString(R.string.last_tested_on, date(l.first().day)), l.filter { it.day == l.first().day }.map(::line)) }
            Intent.REPORTS_WITH -> { val ids = labs().mapNotNull { it.documentId }.toSet(); val l = dump.documents().filter { it.id in ids }.sortedByDescending { it.day }; if (l.isEmpty()) nothing(c.getString(R.string.no_report_with_a_confirmed_result_for_was_fo, tests)) else Answer(AnswerKind.RECORDS, c.resources.getQuantityString(R.plurals.reports_contain_it, l.size, l.size), docs(l)) }
            Intent.LIST -> { val tested = if (q.analytes.isEmpty()) null else labs().mapNotNull { it.documentId }.toSet(); val l = dump.documents().filter { d -> d.profileId in who && (q.categories.isEmpty() || d.category in q.categories) && inRange(d.day) && q.terms.all { t -> listOf(d.title, d.hospital, d.doctorName).any { it.contains(t, true) } } && (tested == null || d.id in tested) }.sortedByDescending { it.day }.let { if (q.limit != null) it.take(q.limit!!) else it.take(30) }; if (l.isEmpty()) nothing(c.getString(R.string.no_matching_documents_were_found)) else Answer(AnswerKind.RECORDS, c.resources.getQuantityString(R.plurals.documents_newest_first, l.size, l.size), docs(l)) }
            Intent.MEDICATIONS -> { val l = dump.medications().filter { it.profileId in who && it.running }; if (l.isEmpty()) nothing(c.getString(R.string.no_current_medicines_are_recorded)) else Answer(AnswerKind.RECORDS, c.getString(R.string.current_medicines_as_entered), l.map { FactLine("${it.name} ${it.strength}".trim(), Format.schedule(c, it), listOfNotNull(names[it.profileId].takeIf { who.size > 1 }, it.doctorName.ifBlank { null }).joinToString(" · "), it.documentId, 0) }) }
            Intent.APPOINTMENTS -> { val now = System.currentTimeMillis(); val past = Regex("last|previous|past").containsMatchIn(text.lowercase()); val l = dump.appointments().filter { it.profileId in who && it.state != VisitState.CANCELLED && if (past) it.at <= now else it.at > now }.sortedBy { if (past) -it.at else it.at }.take(q.limit ?: 5); if (l.isEmpty()) nothing(if (past) c.getString(R.string.no_past_visits_are_recorded) else c.getString(R.string.no_upcoming_appointments_are_recorded)) else Answer(AnswerKind.RECORDS, if (past) c.getString(R.string.past_visits) else c.getString(R.string.upcoming_appointments), l.map { FactLine(it.title, Format.dateTime(c, it.at), listOfNotNull(names[it.profileId].takeIf { who.size > 1 }, it.place.ifBlank { null }).joinToString(" · ")) }) }
            Intent.SPENDING -> { val l = dump.expenses().filter { e -> e.profileId in who && inRange(e.day) && (q.minAmount == null || e.amount > q.minAmount!!) && (q.maxAmount == null || e.amount < q.maxAmount!!) }.sortedByDescending { it.day }; if (l.isEmpty()) nothing(c.getString(R.string.no_matching_expenses_are_recorded)) else Answer(AnswerKind.RECORDS, c.getString(R.string.total, l.groupBy { it.currency }.map { (k, v) -> Money.format(v.sumOf { it.amount }, k) }.joinToString(" + ")), l.take(12).map { FactLine(it.vendor.ifBlank { c.getString(it.kind.res) }, Money.format(it.amount, it.currency), date(it.day), it.documentId, 0) }) }
            Intent.SUMMARY -> summary(who, names)
            Intent.SEARCH -> { val r = search.run(text, limit = 12); val p = passages(q, who); if (r.hits.isEmpty() && p.isEmpty()) nothing(c.getString(R.string.nothing_about_this_was_found_in_the_records)) else Answer(AnswerKind.RECORDS, c.getString(R.string.this_is_what_the_records_contain), r.hits.filter { it.type != RecordType.DOCUMENT || p.none { x -> x.documentId == it.refId } }.map { FactLine(it.title, "", listOfNotNull(names[it.profileId].takeIf { who.size > 1 }, it.day?.let(::date)).joinToString(" · "), if (it.type == RecordType.DOCUMENT) it.refId else null, 0) }, p) }
        }
    }

    private suspend fun summary(who: Set<String>, names: Map<String, String>): Answer {
        val lines = ArrayList<FactLine>()
        for (id in who) {
            val name = if (who.size > 1) names[id].orEmpty() + " · " else ""
            dump.facts().filter { it.profileId == id }.groupBy { it.kind }.forEach { (k, v) -> lines += FactLine(name + c.getString(k.res), v.joinToString(", ") { it.title }, c.getString(R.string.entered_by_the_family)) }
            dump.medications().filter { it.profileId == id && it.running }.takeIf { it.isNotEmpty() }?.let { l -> lines += FactLine(name + c.getString(R.string.current_medicines), l.joinToString(", ") { "${it.name} ${it.strength}".trim() }, c.getString(R.string.entered_by_the_family)) }
            val labs = dump.labs().filter { it.profileId == id && it.status != Verification.PENDING }.sortedByDescending { it.day }.groupBy { it.seriesKey }.map { it.value.first() }
            labs.filter { it.rangeStatus == io.github.arnavdugad.healthvault.core.lab.RangeStatus.ABOVE || it.rangeStatus == io.github.arnavdugad.healthvault.core.lab.RangeStatus.BELOW }.take(12).forEach { l -> lines += FactLine(name + l.name, "${l.valueText} ${Units.shown(l.unit)}".trim(), listOf(date(l.day), c.getString(l.rangeStatus.res), l.rangeText.orEmpty()).joinToString(" · "), l.documentId, l.page) }
            dump.documents().filter { it.profileId == id }.maxByOrNull { it.day }?.let { lines += FactLine(name + c.getString(R.string.latest_document), it.title, date(it.day), it.id, 0) }
        }
        return if (lines.isEmpty()) Answer(AnswerKind.NOTHING, c.getString(R.string.there_are_no_records_to_summarise_yet)) else Answer(AnswerKind.RECORDS, c.getString(R.string.recorded_facts_with_values_outside_the_labor), lines, careNote = true)
    }

    /** The lines around each match, cut from the page they stand on. */
    private suspend fun passages(q: Query, who: Set<String>): List<Passage> {
        val match = Fts.match(q.terms) ?: return emptyList(); val out = ArrayList<Passage>()
        for (h in searchDao.match(match, who.toList(), 40).filter { it.type == RecordType.DOCUMENT }.take(5)) for (p in documents.pageList(h.refId)) {
            val lines = p.text.lines(); val hit = lines.indices.filter { i -> q.terms.any { t -> lines[i].contains(t, true) } }; if (hit.isEmpty()) continue
            out += Passage(h.refId, h.title, p.number, lines.subList((hit.first() - 1).coerceAtLeast(0), (hit.first() + 3).coerceAtMost(lines.size)).joinToString("\n").take(420)); if (out.size >= 6) return out
        }
        return out
    }
}
