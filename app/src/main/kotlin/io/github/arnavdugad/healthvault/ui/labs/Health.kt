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
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.*
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.export.Exporter
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.body.BodyCard
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.records.Line
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

data class HealthState(val audience: Audience, val labs: List<LabResult>, val measures: List<Measurement>, val documents: Map<String, Document>)

@HiltViewModel
class HealthVm @Inject constructor(private val labs: Labs, documents: Documents, private val people: People, private val exporter: Exporter, private val share: Share, mind: io.github.arnavdugad.healthvault.ai.Mind, messages: Messages) : Vm(messages) {
    val on = mind.on.keep()
    val state = combine(people.now, labs.confirmed, labs.measurements, documents.all) { a, l, m, d -> HealthState(a, l, m, d.associateBy { it.id }) }.keep()
    fun choose(p: Profile?) = act { people.select(p?.id) }
    fun save(m: Measurement) = act { labs.save(m) }
    fun delete(m: Measurement) = act { labs.delete(m); messages.undo({ it.getString(R.string.measurement_deleted) }) { act { labs.save(m) } } }
    fun export(c: android.content.Context, p: Profile, l: List<LabResult>) = act { share.send(c, exporter.trendPdf(p, l)) }
}
val Measurement.title @Composable get() = if (kind == MeasureKind.CUSTOM) name else text(kind.res)
val Measurement.shown get() = if (second != null) "${Format.number(value, 0)}/${Format.number(second, 0)}" else Format.number(value, 1)
val Measurement.day get() = Format.zoned(at).toLocalDate().toEpochDay()

/** Everything measured about a person: their own readings, then the laboratory's, grouped by what they are about. */
@Composable
fun HealthScreen(vm: HealthVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val g = gutter; var add by remember { mutableStateOf(false) }; var group by rememberSaveable { mutableStateOf<LabGroup?>(null) }; var outside by rememberSaveable { mutableStateOf(false) }
    Screen(stringResource(R.string.health), actions = { RoundButton(R.drawable.ic_history, stringResource(R.string.timeline)) { nav.go(Timeline(s?.audience?.selected?.id)) }; RoundButton(R.drawable.ic_compare, stringResource(R.string.compare_reports)) { nav.go(Compare(s?.audience?.selected?.id)) }; RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_measurement)) { add = true } }) {
        if (s == null) { items(5) { Skeleton(height = 92.dp) }; return@Screen }
        val many = s.audience.shown.size > 1; val by = s.audience.visible.associateBy { it.id }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g)) { vm.choose(it) } }
        item("body") { BodyCard(s.audience.shown, s.labs, s.measures, nav, bleed = g) }
        val own = s.measures.groupBy { Triple(it.profileId, it.kind, it.name) }
        item("mt") { SectionTitle(stringResource(R.string.measured_at_home), action = stringResource(R.string.add)) { add = true } }
        if (own.isEmpty()) item("m0") { Group { Item(stringResource(R.string.weight_blood_pressure_sugar_and_more), sub = stringResource(R.string.type_a_reading_and_watch_it_over_time), icon = R.drawable.ic_blood_pressure, onClick = { add = true }) } }
        else item("ml") { Group { own.entries.sortedBy { it.key.second }.forEachIndexed { i, (k, l) -> if (i > 0) Hairline(58.dp); val m = l.first()
            Row(Modifier.fillMaxWidth().clickable { nav.go(Measures(k.first, k.second.name, k.third)) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(k.second.icon, tint = cs.primary); Beside(Modifier.weight(1f).padding(start = 16.dp), { Spark(l.reversed().takeLast(20).map { Dot(it.at / 60_000, it.value) }, Modifier.size(58.dp, 34.dp).padding(end = 6.dp)); Value(m.shown, m.unit) }) { Column { Text(m.title, style = ty.titleMedium); Text(listOfNotNull(by[k.first]?.name.takeIf { many }, Format.relative(c, Format.zoned(m.at).toLocalDate())).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant) } } } } } }
        val series = s.labs.groupBy { it.profileId to it.seriesKey }.values.toList()
        if (series.isEmpty()) { item("l0") { Empty(R.drawable.ic_flask, stringResource(R.string.no_lab_results_yet), stringResource(R.string.add_a_lab_report_and_confirm_its_values_each), action = stringResource(R.string.add_a_report)) { nav.go(Scan) } }; return@Screen }
        val latest = series.map { it.first() }
        item("sum") { Column(Modifier.padding(top = 6.dp)) { SectionTitle(stringResource(R.string.lab_results), Modifier.padding(bottom = 10.dp)); Panel(Modifier.fillMaxWidth()) { Text(pluralStringResource(R.plurals.latest_values_of_tests, latest.size, latest.size), style = ty.titleMedium); Tally(latest, Modifier.padding(top = 12.dp)) } } }
        val groups = latest.map { it.analyte?.group ?: LabGroup.OTHER }.distinct().sorted()
        item("f") { ChoiceRow(Modifier.bleed(g)) { Spacer(Modifier.width(g - 8.dp)); Choice(stringResource(R.string.outside_the_range), outside, icon = R.drawable.ic_filter) { outside = !outside }; groups.forEach { k -> Choice(text(k.res), group == k, icon = k.icon) { group = if (group == k) null else k } }; Spacer(Modifier.width(g - 8.dp)) } }
        val shown = series.filter { l -> (group == null || (l[0].analyte?.group ?: LabGroup.OTHER) == group) && (!outside || l[0].rangeStatus in setOf(RangeStatus.ABOVE, RangeStatus.BELOW, RangeStatus.DIFFERS)) }
        if (shown.isEmpty()) item("none") { Text(stringResource(R.string.nothing_matches), Modifier.padding(20.dp), cs.onSurfaceVariant) }
        shown.groupBy { it[0].analyte?.group ?: LabGroup.OTHER }.toSortedMap().forEach { (k, l) ->
            item("t$k") { Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(k.icon, tint = cs.primary); Text(text(k.res), style = ty.titleMedium) } }
            item("r$k") { Group { l.sortedBy { it[0].name }.forEachIndexed { i, x -> if (i > 0) Hairline(); SeriesRow(x, by[x[0].profileId].takeIf { many }) { nav.go(Test(x[0].profileId, x[0].seriesKey)) } } } }
        }
    }
    if (add && s != null) MeasureSheet(s.audience.visible, s.audience.selected?.id ?: s.audience.visible.singleOrNull()?.id, null, "", { add = false }, vm::save)
}
@Composable internal fun SeriesRow(l: List<LabResult>, who: Profile?, click: () -> Unit) { val c = LocalContext.current; val x = l[0]; val (dots, _) = remember(l) { l.mapNotNull { it.point() }.dots(x.code) }; val (fg, _) = x.rangeStatus.colors()
    Beside(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 18.dp, vertical = 12.dp), end = {
        Spark(dots, Modifier.size(60.dp, 34.dp)); Spacer(Modifier.width(10.dp)); Column(horizontalAlignment = Alignment.End) { Text(x.valueText, style = ty.titleLarge.digits); if (x.unit != null) Text(Units.shown(x.unit), style = ty.labelSmall, color = cs.onSurfaceVariant) } }) {
        Column { Text(x.name, style = ty.titleMedium); Row(Modifier.padding(top = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(x.rangeStatus.icon, tint = fg, size = 15.dp); Text(listOfNotNull(text(x.rangeStatus.res), who?.name?.substringBefore(' '), Format.long(c, x.day)).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant) } }
    } }

private enum class Span { ALL, Y1, Y3 }
@Composable private fun Spans(v: Span, set: (Span) -> Unit) = Segments(Span.entries, v, { when (it) { Span.ALL -> stringResource(R.string.all); Span.Y1 -> stringResource(R.string.n1_year); Span.Y3 -> stringResource(R.string.n3_years) } }, choose = set)
private fun Span.from() = when (this) { Span.ALL -> Long.MIN_VALUE; Span.Y1 -> LocalDate.now().minusYears(1).toEpochDay(); Span.Y3 -> LocalDate.now().minusYears(3).toEpochDay() }

/** One test over time. Sliding along the chart changes the value above it. */
@Composable
fun TestScreen(r: Test, vm: HealthVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; var span by rememberSaveable { mutableStateOf(Span.ALL) }; var share by remember { mutableStateOf(false) }; var pick by remember(span) { mutableStateOf<Int?>(null) }
    val all = s?.labs.orEmpty().filter { it.profileId == r.who && it.seriesKey == r.key }; val x = all.firstOrNull(); val who = s?.audience?.get(r.who)
    Screen(x?.name ?: stringResource(R.string.test), nav::back, sub = who?.name, actions = { if (all.isNotEmpty()) RoundButton(R.drawable.ic_share, stringResource(R.string.share_this_trend)) { share = true } }) {
        if (s == null) { item { Skeleton(height = 320.dp) }; return@Screen }
        if (x == null) { item { Empty(R.drawable.ic_flask, stringResource(R.string.no_results), stringResource(R.string.switch_to_the_person_this_test_belongs_to)) }; return@Screen }
        val list = all.filter { it.day >= span.from() }; val numeric = list.mapNotNull { l -> l.point() }
        val (dots, series) = numeric.dots(x.code); val at = pick?.takeIf { it in dots.indices } ?: dots.lastIndex; val point = series.points.getOrNull(at); val row = list.firstOrNull { it.id == point?.point?.id } ?: x
        item("head") { Panel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Bottom) { Value(row.valueText, row.unit, Modifier.weight(1f), true); Text(Format.long(c, row.day), style = ty.titleSmall.digits, color = cs.onSurfaceVariant) }
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { StatusTag(row.rangeStatus); if (row.rangeText != null) Text(stringResource(R.string.lab_range, row.rangeText), style = ty.bodySmall.digits, color = cs.onSurfaceVariant) }
            if (dots.size > 1) { TrendChart(dots, Units.shown(series.unit), Modifier.padding(top = 16.dp), selected = at, describe = stringResource(R.string.chart_of_results_from_to_the_latest_is, "${dots.size}", Format.long(c, dots.first().day), Format.long(c, dots.last().day), "${x.valueText} ${Units.shown(x.unit)}")) { pick = it } } else RangeRail(row.value, row.range, row.rangeStatus, Modifier.padding(top = 12.dp), height = 34.dp)
            if (dots.size > 1) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(R.drawable.ic_info, tint = cs.outline, size = 16.dp); Text(stringResource(R.string.the_shaded_band_is_the_range_each_laboratory), style = ty.bodySmall, color = cs.onSurfaceVariant) }
        } }
        if (all.map { it.day }.distinct().size > 2) item("span") { Spans(span) { span = it } }
        if (dots.size > 1) item("chg") { val first = series.points.first().point; val prev = series.points.getOrNull(at - 1)?.point; val cur = series.points[at].point; Group {
            if (prev != null) { ChangeLine(stringResource(R.string.since_the_result_before), Trends.compare(prev, cur, x.code)); if (at > 1) Hairline() }; if (at > 1) ChangeLine(stringResource(R.string.since_the_first_result), Trends.compare(first, cur, x.code)); if (at == 0) Line(stringResource(R.string.first_result), Format.date(first.date)) } }
        if (series.leftOut.isNotEmpty()) item("left") { Note(pluralStringResource(R.plurals.results_use_another_unit_that_cannot_be_conv, series.leftOut.size, series.leftOut.size)) }
        series.points.firstNotNullOfOrNull { it.conversion }?.let { k -> item("conv") { Note(stringResource(R.string.some_results_were_converted_to, Units.shown(series.unit), k.explanation)) } }
        if (numeric.map { it.lab }.distinct().size > 1) item("labs") { Note(stringResource(R.string.these_results_come_from_different_laboratori)) }
        item("ht") { SectionTitle(stringResource(R.string.all_results)) }
        item("h") { Group { list.forEachIndexed { i, l -> if (i > 0) Hairline(); Item("${l.valueText} ${Units.shown(l.unit)}".trim(), sub = listOfNotNull(Format.date(l.day), l.lab.ifBlank { null }).joinToString(" · "), leading = { Icon(l.rangeStatus.icon, text(l.rangeStatus.res), tint = l.rangeStatus.colors().first) }, onClick = l.documentId?.let { d -> { nav.go(Viewer(d, l.page ?: 0, l.id)) } }) } } }
        item("src") { Text(stringResource(R.string.tap_a_result_to_see_its_line_on_the_report), style = ty.bodySmall, color = cs.onSurfaceVariant) }
    }
    if (share && who != null) ShareWarning(stringResource(R.string.this_trend), { share = false }) { vm.export(c, who, all) }
}
@Composable private fun ChangeLine(label: String, x: Comparison) { val v = x.change; Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(label, style = ty.titleSmall); Text(text(x.move.res), style = ty.bodySmall, color = cs.onSurfaceVariant) }
    Column(horizontalAlignment = Alignment.End) { Text(if (v == null) stringResource(R.string.not_comparable) else if (x.direction == Direction.SAME) stringResource(R.string.no_change) else "${Format.signed(v)} ${Units.shown(x.to.unit)}", style = ty.titleMedium.digits); x.percent?.let { if (x.direction != Direction.SAME) Text(Format.signed(it, 1) + "%", style = ty.bodySmall.digits, color = cs.onSurfaceVariant) } } } }

/** One kind of home reading over time. */
@Composable
fun MeasuresScreen(r: Measures, vm: HealthVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val kind = MeasureKind.valueOf(r.kind); var add by remember { mutableStateOf(false) }; var pick by remember { mutableStateOf<Int?>(null) }; var span by rememberSaveable { mutableStateOf(Span.ALL) }
    val all = s?.measures.orEmpty().filter { it.profileId == r.who && it.kind == kind && it.name == r.name }; val who = s?.audience?.get(r.who)
    Screen(if (kind == MeasureKind.CUSTOM) r.name else text(kind.res), nav::back, sub = who?.name, actions = { RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_measurement)) { add = true } }) {
        if (s == null) { item { Skeleton(height = 300.dp) }; return@Screen }
        if (all.isEmpty()) { item { Empty(kind.icon, stringResource(R.string.nothing_measured_yet), stringResource(R.string.add_a_first_reading), action = stringResource(R.string.add)) { add = true } }; return@Screen }
        val unit = all[0].unit; val list = all.filter { it.day >= span.from() }.filter { it.unit == unit }.reversed(); val dots = list.map { Dot(it.day, it.value, second = it.second) }; val at = pick?.takeIf { it in list.indices } ?: list.lastIndex; val m = list.getOrNull(at) ?: all[0]
        item("head") { Panel(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.Bottom) { Value(m.shown, m.unit, Modifier.weight(1f), true); Text(Format.dateTime(c, m.at), style = ty.titleSmall.digits, color = cs.onSurfaceVariant) }; val note = listOf(m.context, m.note).filter(String::isNotBlank).joinToString(" · "); if (note.isNotBlank()) Text(note, Modifier.padding(top = 6.dp), cs.onSurfaceVariant, style = ty.bodySmall)
            if (kind == MeasureKind.WEIGHT && who?.heightCm != null) { val kg = if (m.unit == "lb") m.value * 0.45359237 else m.value; val h = who.heightCm / 100; Text(stringResource(R.string.body_mass_index_from_a_height_of_cm, Format.number(kg / (h * h), 1), Format.number(who.heightCm, 0)), Modifier.padding(top = 6.dp), cs.onSurfaceVariant, style = ty.bodySmall.digits) }
            if (dots.size > 1) TrendChart(dots, unit, Modifier.padding(top = 16.dp), selected = at, describe = stringResource(R.string.chart_of_readings, "${dots.size}")) { pick = it } } }
        if (all.size > 3) item("span") { Spans(span) { span = it } }
        if (list.size > 1) item("st") { val v = list.map { it.value }; Group { Line(stringResource(R.string.average), Format.number(v.average(), 1) + (list.mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.let { "/" + Format.number(it.average(), 1) }.orEmpty()) + " $unit"); Hairline(); Line(stringResource(R.string.lowest_and_highest), "${Format.number(v.min(), 1)} – ${Format.number(v.max(), 1)} $unit"); Hairline(); Line(stringResource(R.string.change_over_this_time), "${Format.signed(v.last() - v.first(), 1)} $unit") } }
        item("note") { Note(stringResource(R.string.home_readings_are_shown_as_you_typed_them_wi)) }
        item("h") { Group { all.forEachIndexed { i, x -> if (i > 0) Hairline(); Item("${x.shown} ${x.unit}", sub = listOf(Format.dateTime(c, x.at), x.context, x.note).filter(String::isNotBlank).joinToString(" · "), trailing = { RoundButton(R.drawable.ic_trash, stringResource(R.string.delete), tint = cs.outline) { vm.delete(x) } }) } } }
    }
    if (add && s != null) MeasureSheet(s.audience.visible, r.who, kind, r.name, { add = false }, vm::save)
}

@Composable fun MeasureSheet(people: List<Profile>, preset: String?, fixed: MeasureKind?, name0: String, close: () -> Unit, save: (Measurement) -> Unit) {
    var who by remember { mutableStateOf(preset) }; var kind by remember { mutableStateOf(fixed ?: MeasureKind.WEIGHT) }; var a by remember(kind) { mutableStateOf<Double?>(null) }; var b by remember(kind) { mutableStateOf<Double?>(null) }; var unit by remember(kind) { mutableStateOf(kind.units.firstOrNull().orEmpty()) }; var name by remember { mutableStateOf(name0) }; var ctx by remember(kind) { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var day by remember { mutableStateOf<Long?>(LocalDate.now().toEpochDay()) }; var min by remember { mutableIntStateOf(LocalTime.now().let { it.hour * 60 + it.minute }) }
    // Only values no person can have are refused. Everything else is taken as typed.
    val limits = when (kind) { MeasureKind.WEIGHT -> 0.4..700.0; MeasureKind.BLOOD_PRESSURE -> 40.0..320.0; MeasureKind.HEART_RATE -> 15.0..350.0; MeasureKind.OXYGEN -> 30.0..100.0; MeasureKind.GLUCOSE -> 0.5..1500.0; MeasureKind.TEMPERATURE -> 20.0..115.0; MeasureKind.CUSTOM -> 0.0..1e9 }
    val bad = a != null && a!! !in limits; val upside = b != null && a != null && b!! >= a!!; val ok = who != null && a != null && !bad && day != null && (kind != MeasureKind.BLOOD_PRESSURE || b != null && !upside) && (kind != MeasureKind.CUSTOM || name.isNotBlank())
    Sheet(stringResource(R.string.add_a_measurement), close) {
        WhoPicker(people, who) { who = it }
        if (fixed == null) ChoiceFlow { MeasureKind.entries.forEach { k -> Choice(text(k.res), k == kind, icon = k.icon) { kind = k } } }
        if (kind == MeasureKind.CUSTOM) { if (name0.isBlank()) Field(name, { name = it }, stringResource(R.string.what_is_measured), max = 40); Field(unit, { unit = it }, stringResource(R.string.unit), max = 12) }
        val err = if (bad) stringResource(R.string.check_this_number) else null
        if (kind == MeasureKind.BLOOD_PRESSURE) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { NumberField(stringResource(R.string.upper), a, Modifier.weight(1f), error = err) { a = it }; NumberField(stringResource(R.string.lower), b, Modifier.weight(1f), error = if (upside) stringResource(R.string.lower_than_the_upper_value) else null) { b = it } }
        else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { NumberField(if (kind == MeasureKind.CUSTOM) stringResource(R.string.value) else text(kind.res), a, Modifier.weight(1f), if (kind.units.size > 1) "" else unit, err) { a = it }; if (kind.units.size > 1) Segments(kind.units, unit, { it }, Modifier.weight(1f).padding(top = 8.dp)) { unit = it } }
        if (kind == MeasureKind.GLUCOSE) ChoiceFlow { listOf(stringResource(R.string.fasting), stringResource(R.string.before_a_meal), stringResource(R.string.after_a_meal), stringResource(R.string.random)).forEach { t -> Choice(t, ctx == t) { ctx = if (ctx == t) "" else t } } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { DateField(stringResource(R.string.date), day, { day = it }, Modifier.weight(1.25f), optional = false, future = false); TimeField(stringResource(R.string.time), min, Modifier.weight(1f)) { min = it } }
        Field(note, { note = it }, stringResource(R.string.note), max = 200)
        PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = ok) { save(Measurement(profileId = who!!, kind = kind, value = a!!, second = b.takeIf { kind == MeasureKind.BLOOD_PRESSURE }, unit = unit.trim(), name = if (kind == MeasureKind.CUSTOM) name.trim() else "", context = ctx, note = note.trim(), at = LocalDate.ofEpochDay(day!!).atTime(min / 60, min % 60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())); close() }
    }
}
