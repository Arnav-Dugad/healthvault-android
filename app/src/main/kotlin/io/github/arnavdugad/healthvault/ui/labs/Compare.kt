package io.github.arnavdugad.healthvault.ui.labs

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.*
import io.github.arnavdugad.healthvault.data.db.Document
import io.github.arnavdugad.healthvault.data.db.LabResult
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*

/** Two reports of one person side by side. It says what moved and by how much, never whether that is good. */
@Composable
fun CompareScreen(r: Compare, vm: HealthVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; var who by rememberSaveable { mutableStateOf(r.who) }; var older by rememberSaveable { mutableStateOf<String?>(null) }; var newer by rememberSaveable { mutableStateOf<String?>(null) }; var moved by rememberSaveable { mutableStateOf(false) }
    Screen(stringResource(R.string.compare_reports), nav::back) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }
        val counts = s.labs.filter { it.documentId != null }.groupBy { it.documentId!! }; val able = s.audience.shown.filter { p -> s.documents.values.count { it.profileId == p.id && it.id in counts } > 1 }
        val person = who?.takeIf { w -> able.any { it.id == w } } ?: able.firstOrNull()?.id
        if (person == null) { item { Empty(R.drawable.ic_compare, stringResource(R.string.two_reports_are_needed), stringResource(R.string.once_a_person_has_two_lab_reports_with_confi)) }; return@Screen }
        if (able.size > 1) item("who") { PeopleStrip(able, able.first { it.id == person }, Modifier.bleed(20.dp), everyone = false) { who = it?.id; older = null; newer = null } }
        val docs = s.documents.values.filter { it.profileId == person && it.id in counts }.sortedByDescending { it.day }
        // By default the newest report and the one before it that shares the most tests with it.
        val b = docs.firstOrNull { it.id == newer } ?: docs[0]; val keys = counts[b.id]!!.map { it.seriesKey }.toSet(); val a = docs.firstOrNull { it.id == older && it.id != b.id } ?: docs.filter { it.id != b.id }.maxBy { d -> counts[d.id]!!.count { it.seriesKey in keys } * 1000L + (d.day - 20000) / 100 }
        item("pick") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { DocPick(stringResource(R.string.earlier), a, docs, Modifier.weight(1f)) { older = it }; Icon(R.drawable.ic_arrow_right, tint = cs.outline); DocPick(stringResource(R.string.later), b, docs, Modifier.weight(1f)) { newer = it } } }
        val x = counts[a.id]!!.associateBy { it.seriesKey }; val y = counts[b.id]!!.associateBy { it.seriesKey }; val both = y.keys.filter { it in x }.map { x[it]!! to y[it]!! }
        val rows = both.map { (o, n) -> Triple(o, n, o.point()?.let { p -> n.point()?.let { q -> Trends.compare(p, q, n.code) } }) }.sortedWith(compareBy({ when (it.third?.move) { RangeMove.LEFT -> 0; RangeMove.ENTERED -> 1; RangeMove.STAYED_OUTSIDE -> 2; else -> 3 } }, { it.second.name }))
        item("sum") { Panel(Modifier.fillMaxWidth()) { Text(pluralStringResource(R.plurals.tests_are_on_both_reports, both.size, both.size), style = ty.titleMedium); val left = rows.count { it.third?.move == RangeMove.LEFT }; val back = rows.count { it.third?.move == RangeMove.ENTERED }
            Text(listOfNotNull(pluralStringResource(R.plurals.moved_out_of_the_labs_range, left, left).takeIf { left > 0 }, pluralStringResource(R.plurals.moved_into_the_labs_range, back, back).takeIf { back > 0 }).joinToString("\n").ifBlank { stringResource(R.string.no_result_crossed_the_edge_of_its_labs_range) }, Modifier.padding(top = 6.dp), cs.onSurfaceVariant, style = ty.bodyMedium) } }
        if (rows.any { it.third?.labChanged == true }) item("lab") { Note(stringResource(R.string.the_two_reports_come_from_different_laborato)) }
        if (rows.size > 6) item("f") { Row { Choice(stringResource(R.string.only_what_moved_across_the_range), moved) { moved = !moved } } }
        val shown = if (moved) rows.filter { it.third?.move == RangeMove.LEFT || it.third?.move == RangeMove.ENTERED } else rows
        if (shown.isNotEmpty()) item("rows") { Group { shown.forEachIndexed { i, (o, n, k) -> if (i > 0) Hairline(); Pair2(o, n, k) { nav.go(Test(n.profileId, n.seriesKey)) } } } }
        val only = (x.keys - y.keys).map { x[it]!! } + (y.keys - x.keys).map { y[it]!! }
        if (only.isNotEmpty() && !moved) { item("ot") { SectionTitle(stringResource(R.string.only_on_one_report)) }; item("ol") { Group { only.sortedBy { it.name }.forEachIndexed { i, l -> if (i > 0) Hairline(); Item(l.name, sub = Format.long(c, l.day), trailing = { Value(l.valueText, l.unit) }) } } } }
    }
}
@Composable private fun DocPick(label: String, d: Document, all: List<Document>, modifier: Modifier, choose: (String) -> Unit) { val c = LocalContext.current; var open by remember { mutableStateOf(false) }
    Panel(modifier, onClick = { open = true }, padding = PaddingValues(14.dp)) { Text(label, style = ty.labelMedium, color = cs.primary); Text(Format.long(c, d.day), style = ty.titleMedium.digits); Text(d.name(), style = ty.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
    if (open) Sheet(label, { open = false }) { Group { all.forEachIndexed { i, x -> if (i > 0) Hairline(); Option(x.name(), x.id == d.id, listOf(Format.long(c, x.day), x.hospital).filter(String::isNotBlank).joinToString(" · ")) { choose(x.id); open = false } } } } }
@Composable private fun Pair2(o: LabResult, n: LabResult, k: Comparison?, click: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 18.dp, vertical = 13.dp)) {
    Text(n.name, style = ty.titleMedium)
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(o.valueText, style = ty.titleLarge.digits, color = cs.onSurfaceVariant); Icon(R.drawable.ic_arrow_right, tint = cs.outline, size = 18.dp, modifier = Modifier.padding(horizontal = 0.dp)); Spacer(Modifier.width(6.dp)); Value(n.valueText, n.unit, Modifier.weight(1f))
        val v = k?.change; if (v != null) Text(if (k.direction == Direction.SAME) stringResource(R.string.no_change) else k.percent?.let { Format.signed(it, 1) + "%" } ?: Format.signed(v), style = ty.titleSmall.digits) }
    RangeRail(n.value, n.range, n.rangeStatus, Modifier.padding(top = 4.dp), k?.fromInToUnit)
    Text(when (k?.mismatch) { Mismatch.UNIT -> stringResource(R.string.the_units_differ_and_cannot_be_converted_saf, Units.shown(o.unit).ifEmpty { "–" }, Units.shown(n.unit).ifEmpty { "–" }); Mismatch.INEQUALITY -> stringResource(R.string.one_of_the_values_is_only_given_as_less_than); else -> text((k?.move ?: RangeMove.NOT_COMPARABLE).res) }, Modifier.padding(top = 4.dp), cs.onSurfaceVariant, style = ty.bodySmall)
}
