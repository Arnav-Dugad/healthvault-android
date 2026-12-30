package io.github.arnavdugad.healthvault.ui.labs

import io.github.arnavdugad.healthvault.ui.assistant.Invite
import io.github.arnavdugad.healthvault.ui.assistant.WorkLine
import io.github.arnavdugad.healthvault.ui.assistant.MindPanel
import kotlinx.coroutines.Job
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.ai.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.*
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.export.Exporter
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.records.Line
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import javax.inject.Inject

data class ResultsState(val document: Document?, val who: Profile?, val results: List<LabResult>, val earlier: Map<String, LabResult>)

@HiltViewModel
class ResultsVm @Inject constructor(private val documents: Documents, private val labs: Labs, private val mind: Mind, settings: Settings, people: People, private val exporter: Exporter, private val share: Share, messages: Messages) : Vm(messages) {
    private val id = MutableStateFlow<String?>(null); val busy = MutableStateFlow(false)
    val state = id.filterNotNull().flatMapLatest { i -> combine(documents.watch(i), labs.ofDocument(i), people.now, labs.confirmed) { d, l, a, all ->
        // The latest earlier value of each test, to show next to the new one.
        val old = if (d == null) emptyMap() else all.filter { it.profileId == d.profileId && it.documentId != d.id && it.day < d.day }.groupBy { it.seriesKey }.mapValues { it.value.maxBy { r -> r.day } }
        ResultsState(d?.takeIf { a[it.profileId] != null }, a[d?.profileId], l, old) } }.keep()
    val work = mind.work; val on = mind.on.keep(); val prefs = settings.state; val live = MutableStateFlow<Reply?>(null); private var writing: Job? = null; private var tried = ""
    fun load(i: String) { id.value = i }
    fun key(l: List<LabResult>) = mind.key(l)
    /** Has the model explain the confirmed results. By itself it tries only once for the same results. */
    fun explain(d: Document, key: String, asked: Boolean) { if (!asked && tried == key) return; tried = key; writing?.cancel(); writing = act { try { mind.explain(d).collect { live.value = it } } finally { if (live.value?.phase != Phase.DONE) live.value = null } } }
    fun again() = act { val d = documents.get(id.value!!) ?: return@act; busy.value = true; try { val n = labs.reread(d.id); mind.resume(d.id); if (n == 0) messages.say { it.getString(R.string.no_more_results_were_found) } } finally { busy.value = false } }
    fun confirm(l: LabResult) = act { labs.confirm(l) }
    fun confirmAll(l: List<LabResult>, then: () -> Unit) = act { labs.confirmAll(l); then() }
    fun save(l: LabResult, learn: Boolean) = act { labs.save(l, learn) }
    fun delete(l: LabResult) = act { labs.delete(l); messages.undo({ it.getString(R.string.result_removed) }) { act { labs.save(l, false) } } }
    suspend fun strip(l: LabResult): android.graphics.Bitmap? = runCatching { val d = documents.get(l.documentId!!)!!; val b = l.box!!; val p = documents.pageList(d.id)[l.page!!]; val img = documents.page(d, p, 1800); val k = img.width / 1000f
        val y = ((b.y0 - 9) * k).toInt().coerceAtLeast(0); val x = ((b.x0 - 14) * k).toInt().coerceIn(0, img.width - 2); android.graphics.Bitmap.createBitmap(img, x, y, ((b.x1 - b.x0 + 28) * k).toInt().coerceIn(1, img.width - x), ((b.y1 - b.y0 + 18) * k).toInt().coerceIn(1, img.height - y)) }.getOrNull()
    fun csv(c: android.content.Context, p: Profile, l: List<LabResult>) = act { share.send(c, exporter.resultsCsv(p, l)) }
}

/** The line of the report itself, so a value can be checked without leaving the list. */
@Composable private fun Strip(l: LabResult, vm: ResultsVm) { if (l.box == null || l.documentId == null) return; val b by produceState<android.graphics.Bitmap?>(null, l.id) { value = vm.strip(l) }
    b?.let { Image(it.asImageBitmap(), stringResource(R.string.the_line_on_the_report), Modifier.fillMaxWidth().heightIn(max = 110.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color.White), contentScale = ContentScale.FillWidth) } }

/** Every value next to its line on the report. Only confirmed ones enter charts, comparisons and summaries. */
@Composable
fun ResultsScreen(r: Results, vm: ResultsVm = hiltViewModel()) {
    LaunchedEffect(r.id) { vm.load(r.id) }; val work by vm.work.collectAsStateWithLifecycle(); val nav = LocalNav.current; val s = vm.state.collectAsStateWithLifecycle().value; val busy by vm.busy.collectAsStateWithLifecycle(); var edit by remember { mutableStateOf<LabResult?>(null) }; var all by remember { mutableStateOf(false) }
    val open = s?.results.orEmpty().filter { it.status == Verification.PENDING }; val doubt = open.filter { it.warningSet.any { w -> w != LabWarning.NO_RANGE } }; val sure = open - doubt.toSet(); val done = s?.results.orEmpty() - open.toSet()
    fun finish() { nav.swap(if (s?.results.orEmpty().size > 2) Story(r.id) else Report(r.id)) }
    Screen(stringResource(R.string.check_the_results), nav::back, sub = if (open.isEmpty()) null else stringResource(R.string.compare_each_value_with_the_line_from_the_re), spacing = 10.dp, actions = { RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_result_by_hand)) { s?.document?.let { d -> edit = LabResult(profileId = d.profileId!!, documentId = d.id, printedName = "", valueText = "", day = d.day, lab = d.hospital, status = Verification.MANUAL) } } },
        bottom = if (s?.document == null) null else ({ if (open.isEmpty()) PrimaryButton(stringResource(R.string.see_the_report), Modifier.fillMaxWidth(), enabled = done.isNotEmpty()) { finish() } else PrimaryButton(pluralStringResource(R.plurals.confirm_results, open.size, open.size), Modifier.fillMaxWidth(), R.drawable.ic_check) { if (doubt.isNotEmpty()) all = true else vm.confirmAll(open) { finish() } } })) {
        if (s == null) { items(4) { Skeleton(height = 150.dp) }; return@Screen }
        val job = work[r.id]; if (job != null) item("ai") { Panel(Modifier.fillMaxWidth().animateItem(), padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) { WorkLine(job); Text(stringResource(R.string.it_compares_every_line_with_what_was_read_be), Modifier.padding(top = 8.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
        if (s.results.isEmpty() && job != null) return@Screen
        if (s.results.isEmpty()) { item { Empty(R.drawable.ic_flask, stringResource(R.string.no_results_were_found), stringResource(R.string.tables_are_read_best_from_clear_straight_pag), action = if (busy) null else stringResource(R.string.read_again)) { vm.again() } }; return@Screen }
        if (doubt.isNotEmpty()) { item("d") { SectionTitle(pluralStringResource(R.plurals.need_a_closer_look, doubt.size, doubt.size)) }; items(doubt.size, { doubt[it].id }) { i -> Card(doubt[i], s.earlier[doubt[i].seriesKey], vm, Modifier.animateItem()) { edit = doubt[i] } } }
        if (sure.isNotEmpty()) { item("s") { SectionTitle(if (doubt.isEmpty()) pluralStringResource(R.plurals.results, sure.size, sure.size) else stringResource(R.string.read_clearly)) }; items(sure.size, { sure[it].id }) { i -> Card(sure[i], s.earlier[sure[i].seriesKey], vm, Modifier.animateItem()) { edit = sure[i] } } }
        if (done.isNotEmpty()) { item("c") { SectionTitle(pluralStringResource(R.plurals.confirmed, done.size, done.size)) }; item("cl") { Group { done.forEachIndexed { i, l -> if (i > 0) Hairline(); ResultRow(l, onClick = { edit = l }) } } } }
        item("again") { SoftButton(stringResource(R.string.read_the_pages_again), icon = R.drawable.ic_refresh, enabled = !busy) { vm.again() } }
    }
    edit?.let { l -> EditResult(l, vm, { edit = null }) }
    if (all) Ask(stringResource(R.string.confirm_all_of_them), pluralStringResource(R.plurals.results_are_marked_for_a_closer_look_have_yo, doubt.size, doubt.size), stringResource(R.string.yes_confirm_all), dismiss = { all = false }) { vm.confirmAll(open) { finish() } }
}

@Composable private fun Card(l: LabResult, before: LabResult?, vm: ResultsVm, modifier: Modifier, edit: () -> Unit) = Panel(modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
    Strip(l, vm)
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(l.name, style = ty.titleMedium); if (l.name != l.printedName) Text(stringResource(R.string.printed_as, l.printedName), style = ty.bodySmall, color = cs.onSurfaceVariant) }; Value(l.valueText, l.unit) }
    RangeRail(l.value, l.range, l.rangeStatus, Modifier.padding(top = 6.dp), before?.value?.takeIf { Units.same(before.unit, l.unit) })
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { StatusTag(l.rangeStatus); if (l.rangeText != null) Text(stringResource(R.string.lab_range, l.rangeText), Modifier.weight(1f), cs.onSurfaceVariant, style = ty.bodySmall.digits) }
    l.warningSet.filter { it != LabWarning.NO_RANGE || l.rangeText == null }.forEach { w -> Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { Icon(R.drawable.ic_alert, tint = cs.tertiary, size = 18.dp); Text(text(w.res), style = ty.bodySmall, color = cs.tertiary) } }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { SoftButton(stringResource(R.string.correct), Modifier.weight(1f), R.drawable.ic_edit, onClick = edit); PrimaryButton(stringResource(R.string.matches), Modifier.weight(1f).heightIn(max = 48.dp), R.drawable.ic_check) { vm.confirm(l) } }
}

/** Correcting a value keeps what the report printed. Matching a name by hand teaches the reader for next time. */
@Composable private fun EditResult(l: LabResult, vm: ResultsVm, close: () -> Unit) {
    var name by remember { mutableStateOf(l.printedName) }; var code by remember { mutableStateOf(l.code) }; var value by remember { mutableStateOf(l.valueText) }; var unit by remember { mutableStateOf(l.unit.orEmpty()) }; var range by remember { mutableStateOf(l.rangeText.orEmpty()) }; var day by remember { mutableStateOf<Long?>(l.day) }; var pick by remember { mutableStateOf(false) }; var search by remember { mutableStateOf("") }
    val fresh = l.printedName.isBlank(); val a = AnalyteRegistry.default[code]
    Sheet(if (fresh) stringResource(R.string.add_a_result) else stringResource(R.string.correct_this_result), close) {
        Strip(l, vm); if (fresh) Field(name, { name = it }, stringResource(R.string.test_name_on_the_report), max = 80)
        Tappable(stringResource(R.string.which_test_is_it), a?.name ?: stringResource(R.string.not_matched)) { pick = !pick }
        AnimatedVisibility(pick) { Column(Modifier.animateContentSize(), Arrangement.spacedBy(8.dp)) { Field(search, { search = it }, stringResource(R.string.find_a_test)); val hits = remember(search, name) { val q = AnalyteRegistry.normalise(search.ifBlank { name }); AnalyteRegistry.default.analytes.filter { x -> q.isNotBlank() && (x.aliases + x.name).any { AnalyteRegistry.normalise(it).contains(q) } }.take(6) }
            Group { Option(stringResource(R.string.keep_it_as_printed), code == null) { code = null; pick = false }; hits.forEach { h -> Hairline(); Option(h.name, code == h.code, text(h.group.res)) { code = h.code; if (unit.isBlank()) unit = h.unit; pick = false } } } } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { Field(value, { value = it }, stringResource(R.string.value), Modifier.weight(1f), max = 40, type = if (a?.numeric != false) KeyboardType.Decimal else KeyboardType.Text); Field(unit, { unit = it }, stringResource(R.string.unit), Modifier.weight(1f), max = 24, options = androidx.compose.foundation.text.KeyboardOptions.Default) }
        Field(range, { range = it }, stringResource(R.string.reference_range_as_printed), hint = "13.0 - 17.0", max = 200); DateField(stringResource(R.string.date), day, { day = it }, optional = false, future = false)
        PrimaryButton(if (l.status == Verification.PENDING) stringResource(R.string.save_and_confirm) else stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = value.isNotBlank() && name.isNotBlank() && day != null) {
            val m = Regex("^([<>≤≥]=?)?\\s*([\\d,]*\\.?\\d+)$").find(value.trim()); val rr = RefRange.parse(range); val u = unit.trim().ifBlank { null }?.let { Units.canonical(it) ?: it }
            vm.save(l.copy(printedName = name.trim(), code = code, valueText = value.trim(), value = m?.groupValues?.get(2)?.replace(",", "")?.toDoubleOrNull(), comparator = m?.groupValues?.get(1)?.ifBlank { null }, unit = u, rangeText = rr?.text, low = rr?.low, high = rr?.high, lowOpen = rr?.lowOpen == true, highOpen = rr?.highOpen == true, day = day!!, warnings = "", confidence = 1.0, status = if (fresh) Verification.MANUAL else Verification.VERIFIED), code != l.code); close() }
        if (!fresh) SoftButton(stringResource(R.string.remove_this_result), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { vm.delete(l); close() }
    }
}

/** A finished report: what is outside its range first, then every group of tests. */
@Composable
fun ReportScreen(r: Report, vm: ResultsVm = hiltViewModel()) {
    LaunchedEffect(r.id) { vm.load(r.id) }; val on by vm.on.collectAsStateWithLifecycle(); val live by vm.live.collectAsStateWithLifecycle(); val prefs by vm.prefs.collectAsStateWithLifecycle(); val nav = LocalNav.current; val c = LocalContext.current; val s = vm.state.collectAsStateWithLifecycle().value; val d = s?.document; var share by remember { mutableStateOf(false) }; val list = s?.results.orEmpty().filter { it.status != Verification.PENDING }; val wait = s?.results.orEmpty().size - list.size
    Screen(d?.name() ?: stringResource(R.string.lab_report), nav::back, sub = d?.let { listOfNotNull(s.who?.name, Format.date(it.day), it.hospital.ifBlank { null }).joinToString(" · ") }, actions = { if (d != null) { RoundButton(R.drawable.ic_file, stringResource(R.string.open_the_document)) { nav.go(Viewer(d.id)) }; RoundButton(R.drawable.ic_csv, stringResource(R.string.export_as_a_table)) { share = true } } }) {
        if (s == null) { items(4) { Skeleton(height = 100.dp) }; return@Screen }
        val out = list.filter { it.rangeStatus in setOf(RangeStatus.ABOVE, RangeStatus.BELOW, RangeStatus.DIFFERS) }
        item("sum") { Panel(Modifier.fillMaxWidth()) { Text(if (list.isEmpty()) stringResource(R.string.no_confirmed_results_yet) else if (out.isEmpty()) stringResource(R.string.nothing_outside_the_labs_ranges) else pluralStringResource(R.plurals.results_outside_the_labs_ranges, out.size, out.size), style = ty.headlineSmall); Tally(list, Modifier.padding(top = 14.dp)); Text(stringResource(R.string.ranges_are_the_ones_this_laboratory_printed), Modifier.padding(top = 12.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
        if (list.size > 2) item("story") { StoryCard(d?.id !in prefs?.stories.orEmpty(), Modifier.animateItem()) { nav.go(Story(r.id)) } }
        if (list.isNotEmpty()) { val key = vm.key(list); val old = d?.insight?.takeIf { it.from.isNotEmpty() }; val stale = old?.from != key
            if (on == true || old != null) item("ai") { LaunchedEffect(key, on, wait) { if (on == true && stale && wait == 0 && d != null) vm.explain(d, key, false) }
                MindPanel(stringResource(R.string.in_plain_words), old?.summary.orEmpty(), live, old?.model.orEmpty(), nav, Modifier.animateItem(), stale, if (on == true && d != null) ({ vm.explain(d, key, true) }) else null) }
            else if (prefs?.aiOffer == true) item("ai") { Invite(stringResource(R.string.have_this_report_explained), stringResource(R.string.an_ai_on_this_phone_can_put_these_results_in), nav) } }
        if (wait > 0) item("wait") { Group { Item(pluralStringResource(R.plurals.results_to_check, wait, wait), sub = stringResource(R.string.they_are_not_in_the_charts_yet), icon = R.drawable.ic_flask, onClick = { nav.go(Results(r.id)) }) } }
        @Composable fun row(l: LabResult) { val b = s.earlier[l.seriesKey]; ResultRow(l, before = b?.value?.takeIf { Units.same(b.unit, l.unit) }, sub = b?.let { change(l, it) }, onClick = { nav.go(Test(l.profileId, l.seriesKey)) }) }
        if (out.isNotEmpty()) { item("o") { SectionTitle(stringResource(R.string.outside_the_range)) }; item("ol") { Group { out.forEachIndexed { i, l -> if (i > 0) Hairline(); row(l) } } } }
        (list - out.toSet()).groupBy { it.analyte?.group ?: LabGroup.OTHER }.toSortedMap().forEach { (g, l) -> item("g$g") { SectionTitle(text(g.res)) }; item("gl$g") { Group { l.forEachIndexed { i, x -> if (i > 0) Hairline(); row(x) } } } }
        if (list.isNotEmpty() && s.earlier.isNotEmpty()) item("cmp") { SoftButton(stringResource(R.string.compare_with_another_report), Modifier.fillMaxWidth(), R.drawable.ic_compare) { nav.go(Compare(d?.profileId)) } }
    }
    if (share && s?.who != null) ShareWarning(stringResource(R.string.this_table_of_results), { share = false }) { vm.csv(c, s.who, list) }
}
@Composable fun change(l: LabResult, b: LabResult): String? { val a = b.point() ?: return null; val x = Trends.compare(a, l.point() ?: return null, l.code); val c = LocalContext.current; val v = x.change ?: return null; val since = Format.long(c, b.day)
    return if (x.direction == Direction.SAME) stringResource(R.string.same_as_on, since) else x.percent?.let { stringResource(R.string.since, Format.signed(v), Format.signed(it, 0) + "%", since) } ?: stringResource(R.string.since_f70f, Format.signed(v), since) }

/** The way into the story of a report. */
@Composable fun StoryCard(fresh: Boolean, modifier: Modifier = Modifier, title: String = stringResource(R.string.health_story), sub: String = stringResource(R.string.what_improved_what_slipped_and_what_to_ask), open: () -> Unit) = Panel(modifier.fillMaxWidth(), onClick = open, color = if (fresh) cs.primaryContainer else cs.surfaceContainer) { val ink = if (fresh) cs.onPrimaryContainer else cs.onSurface
    Row(verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_slides, tint = if (fresh) ink else cs.primary, size = 30.dp); Column(Modifier.weight(1f).padding(horizontal = 16.dp)) { Text(title, color = ink, style = ty.titleMedium); Text(sub, color = if (fresh) ink else cs.onSurfaceVariant, style = ty.bodySmall) }; Icon(R.drawable.ic_chevron_right, tint = if (fresh) ink else cs.outline, size = 20.dp) } }
/** How many results sit where, as one bar with words below it. */
@Composable fun Tally(l: List<LabResult>, modifier: Modifier = Modifier) { val n = l.groupingBy { if (it.rangeStatus == RangeStatus.DIFFERS) RangeStatus.ABOVE else it.rangeStatus }.eachCount(); if (l.isEmpty()) return
    Column(modifier, Arrangement.spacedBy(12.dp)) { Row(Modifier.fillMaxWidth().height(12.dp), Arrangement.spacedBy(3.dp)) { listOf(RangeStatus.BELOW, RangeStatus.WITHIN, RangeStatus.ABOVE, RangeStatus.UNKNOWN).forEach { s -> n[s]?.let { Box(Modifier.weight(it.toFloat()).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(if (s == RangeStatus.UNKNOWN) cs.outlineVariant else s.colors().first)) } } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { @Composable fun k(s: RangeStatus, t: String) { if (n[s] != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { Icon(s.icon, tint = s.colors().first, size = 16.dp); Text(t, style = ty.labelMedium.digits) } }; k(RangeStatus.WITHIN, stringResource(R.string.within, "${n[RangeStatus.WITHIN]}")); k(RangeStatus.ABOVE, stringResource(R.string.above, "${n[RangeStatus.ABOVE]}")); k(RangeStatus.BELOW, stringResource(R.string.below, "${n[RangeStatus.BELOW]}")); k(RangeStatus.UNKNOWN, stringResource(R.string.without_a_range, "${n[RangeStatus.UNKNOWN]}")) } } }
