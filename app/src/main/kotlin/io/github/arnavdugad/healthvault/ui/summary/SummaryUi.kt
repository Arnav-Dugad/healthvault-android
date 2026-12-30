package io.github.arnavdugad.healthvault.ui.summary

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.export.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import java.io.File
import java.time.LocalDate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import javax.inject.Inject

enum class Span(val label: Int, val months: Long?) { HALF(R.string.n6_months, 6), YEAR(R.string.n1_year, 12), THREE(R.string.n3_years, 36), ALL(R.string.everything, null) }
data class Pick(val who: String? = null, val visit: String? = null, val span: Span = Span.YEAR, val sections: Set<Section> = Section.entries.toSet(), val excluded: Set<String> = emptySet())
data class SummaryState(val audience: Audience, val who: Profile?, val visit: Appointment?, val pick: Pick, val data: SummaryData?)

@HiltViewModel
class SummaryVm @Inject constructor(private val people: People, private val care: CareDao, private val exporter: Exporter, private val share: Share, messages: Messages) : Vm(messages) {
    val pick = MutableStateFlow(Pick()); val made = MutableStateFlow<File?>(null); val busy = MutableStateFlow(false); private var started = false
    val state = combine(pick, people.now, ::Pair).mapLatest { (k, a) -> val v = k.visit?.let { care.appointment(it) }; val p = a[v?.profileId ?: k.who] ?: a.selected ?: a.visible.firstOrNull(); SummaryState(a, p, v, k, p?.let { exporter.data(it, from(k), LocalDate.now()) }) }.keep()
    private fun from(k: Pick) = k.span.months?.let { LocalDate.now().minusMonths(it) }
    fun start(r: Summary) { if (!started) { started = true; pick.value = Pick(r.who, r.visit) } }
    fun change(f: (Pick) -> Pick) { pick.value = f(pick.value); made.value = null }
    private fun run(f: suspend () -> Unit) = act { if (busy.value) return@act; busy.value = true; try { f() } finally { busy.value = false } }
    fun make(p: Profile, v: Appointment?) = run { val k = pick.value; made.value = exporter.summary(SummaryRequest(p, from(k), LocalDate.now(), k.sections, k.excluded, v)) }
    fun send(c: android.content.Context, f: File) = act { share.send(c, f) }
    fun json(c: android.content.Context, p: Profile) = run { share.send(c, exporter.json(p)) }
    fun fhir(c: android.content.Context, p: Profile) = run { share.send(c, exporter.fhir(p)) }
}

/** Builds the paper a clinician gets to read: what, from when, and what stays out. */
@Composable
fun SummaryScreen(r: Summary, vm: SummaryVm = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.start(r) }; val s = vm.state.collectAsStateWithLifecycle().value; val file by vm.made.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle(); val nav = LocalNav.current; val c = LocalContext.current; var warn by remember { mutableStateOf<String?>(null) }; var docs by rememberSaveable { mutableStateOf(false) }
    val p = s?.who
    Screen(if (r.visit != null) stringResource(R.string.visit_preparation) else stringResource(R.string.pdf_for_a_doctor), nav::back, sub = stringResource(R.string.a_pdf_with_facts_from_the_records_and_where), bottom = if (p == null) null else ({ val f = file; if (f == null) PrimaryButton(stringResource(R.string.create_the_pdf), Modifier.fillMaxWidth(), R.drawable.ic_file_pdf, s.pick.sections.isNotEmpty(), busy) { vm.make(p, s.visit) } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { PrimaryButton(stringResource(R.string.share), Modifier.weight(1f), R.drawable.ic_share) { warn = "pdf" } } })) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }; if (p == null) { item { Empty(R.drawable.ic_file_pdf, stringResource(R.string.no_person_to_show), stringResource(R.string.add_a_person_or_open_a_hidden_one_first)) }; return@Screen }
        file?.let { f -> item("preview") { PdfPreview(f, Modifier.animateItem()) } }
        s.visit?.let { v -> item("visit") { Note(stringResource(R.string.for_the_visit_on_your_questions_are_included, Format.dateTime(c, v.at)), icon = R.drawable.ic_calendar) } }
        if (r.visit == null && s.audience.visible.size > 1) item("who") { PeopleStrip(s.audience.visible, p, Modifier.bleed(20.dp), everyone = false) { x -> vm.change { it.copy(who = x?.id, excluded = emptySet()) } } }
        item("span") { Column { Label(stringResource(R.string.from_the_last)); Segments(Span.entries, s.pick.span, { text(it.label) }) { x -> vm.change { it.copy(span = x) } } } }
        s.data?.let { d -> item("count") { Text(listOf(pluralStringResource(R.plurals.results, d.results.size, d.results.size), pluralStringResource(R.plurals.documents, d.documents.size, d.documents.size), pluralStringResource(R.plurals.visits, d.visits.size, d.visits.size)).joinToString(" · "), style = ty.bodyMedium.digits, color = cs.onSurfaceVariant) } }
        item("sections") { Column { Label(stringResource(R.string.what_it_contains)); Group { Section.entries.forEachIndexed { i, x -> if (i > 0) Hairline(); SwitchItem(text(x.res), on = x in s.pick.sections) { on -> vm.change { it.copy(sections = if (on) it.sections + x else it.sections - x) } } } } } }
        val list = s.data?.documents.orEmpty(); if (list.isNotEmpty()) { item("docs") { Group { Item(stringResource(R.string.leave_out_documents), sub = if (s.pick.excluded.isEmpty()) stringResource(R.string.all_are_included) else pluralStringResource(R.plurals.left_out, s.pick.excluded.size, s.pick.excluded.size), icon = R.drawable.ic_filter, onClick = { docs = !docs }, trailing = { Icon(if (docs) R.drawable.ic_chevron_down else R.drawable.ic_chevron_right, tint = cs.onSurfaceVariant) }) } }
            if (docs) items(list.size, { list[it].id }) { i -> val d = list[i]; val out = d.id in s.pick.excluded; Group(Modifier.animateItem()) { SwitchItem(d.name(), Format.date(d.day), on = !out) { on -> vm.change { it.copy(excluded = if (on) it.excluded - d.id else it.excluded + d.id) } } } } }
        if (r.visit == null) item("data") { Column { SectionTitle(stringResource(R.string.other_formats), Modifier.padding(bottom = 10.dp)); Group { Item(stringResource(R.string.structured_data_json), sub = stringResource(R.string.everything_about_this_person_to_keep_or_move), icon = R.drawable.ic_json, onClick = { warn = "json" }); Hairline(58.dp); Item(stringResource(R.string.fhir_bundle), sub = stringResource(R.string.for_hospital_software_test_it_with_the_recei), icon = R.drawable.ic_json, onClick = { warn = "fhir" }) } } }
        item("note") { Note(stringResource(R.string.the_pdf_lists_what_is_stored_nothing_in_it_i)) }
    }
    warn?.let { w -> ShareWarning(stringResource(R.string.the_records_of, p?.name.orEmpty()), { warn = null }) { if (p != null) when (w) { "json" -> vm.json(c, p); "fhir" -> vm.fhir(c, p); else -> file?.let { vm.send(c, it) } } } }
}

/** The finished pages, as they will be printed. This PDF was made here, so it can be drawn here. */
@Composable private fun PdfPreview(f: File, m: Modifier) { val pages by produceState<List<androidx.compose.ui.graphics.ImageBitmap>>(emptyList(), f) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { io.github.arnavdugad.healthvault.export.preview(f, 8, 620) } }
    Column(m) { if (pages.isEmpty()) Skeleton(height = 300.dp) else androidx.compose.foundation.lazy.LazyRow(Modifier.bleed(20.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(pages.size) { i -> androidx.compose.foundation.Image(pages[i], stringResource(R.string.page_a265, "${i + 1}"), Modifier.height(330.dp).aspectRatio(pages[i].width.toFloat() / pages[i].height).border(1.dp, cs.outlineVariant, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))) } } } }
