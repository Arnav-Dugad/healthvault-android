package io.github.arnavdugad.healthvault.ui.timeline

import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.labs.shown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

enum class Track { RECORDS, VISITS, MEDICINES, SYMPTOMS, VACCINES, READINGS }
val Track.res get() = when (this) { Track.RECORDS -> R.string.records; Track.VISITS -> R.string.visits; Track.MEDICINES -> R.string.medicines; Track.SYMPTOMS -> R.string.symptoms_and_notes; Track.VACCINES -> R.string.vaccinations; Track.READINGS -> R.string.home_readings }
data class Moment(val id: String, val track: Track, val who: String, val day: Long, val icon: Int, val title: String, val kind: Int, val detail: String, val route: Any? = null, val event: HealthEvent? = null, val order: Long = 0)
data class TimelineState(val audience: Audience, val moments: List<Moment>)

@HiltViewModel
class TimelineVm @Inject constructor(private val people: People, documents: Documents, labs: Labs, private val care: Care, messages: Messages) : Vm(messages) {
    private data class A(val a: Audience, val d: List<Document>, val l: List<LabResult>, val m: List<Measurement>)
    private data class B(val m: List<Medication>, val v: List<Appointment>, val x: List<Vaccination>, val e: List<HealthEvent>, val f: List<Fact>)
    val state = combine(combine(people.now, documents.all, labs.confirmed, labs.measurements, ::A), combine(care.medications, care.appointments, care.vaccinations, care.events, people.facts, ::B)) { a, b ->
        val now = System.currentTimeMillis(); val n = a.l.groupingBy { it.documentId }.eachCount(); fun day(ms: Long) = Format.zoned(ms).toLocalDate().toEpochDay()
        val ids = a.a.ids.toSet()
        TimelineState(a.a, buildList {
            a.d.forEach { d -> add(Moment(d.id, Track.RECORDS, d.profileId!!, d.day, d.category.icon, d.title, d.category.res, listOf(d.hospital, d.doctorName, d.notes).filter(String::isNotBlank).joinToString("\n"), if ((n[d.id] ?: 0) > 0) Report(d.id) else Viewer(d.id))) }
            b.v.filter { it.at <= now && it.state != VisitState.CANCELLED }.forEach { v -> add(Moment(v.id, Track.VISITS, v.profileId, day(v.at), R.drawable.ic_calendar, v.title, R.string.appointment, listOf(v.place, v.notes).filter(String::isNotBlank).joinToString("\n"), VisitView(v.id), order = v.at)) }
            b.m.forEach { m -> add(Moment(m.id + "s", Track.MEDICINES, m.profileId, m.plan.startDay, R.drawable.ic_pill, "${m.name} ${m.strength}".trim(), R.string.medicine_started, m.reason, MedicineView(m.id))); (m.endedAt?.let(::day) ?: m.plan.endDay?.takeIf { it < LocalDate.now().toEpochDay() })?.let { add(Moment(m.id + "e", Track.MEDICINES, m.profileId, it, R.drawable.ic_pill, "${m.name} ${m.strength}".trim(), R.string.medicine_finished, "", MedicineView(m.id))) } }
            b.x.filter { it.day != null }.forEach { v -> add(Moment(v.id, Track.VACCINES, v.profileId, v.day!!, R.drawable.ic_vaccine, v.vaccine, R.string.vaccination, v.place, v.documentId?.let { Viewer(it) } ?: Vaccines)) }
            b.e.forEach { e -> add(Moment(e.id, Track.SYMPTOMS, e.profileId, day(e.at), e.kind.icon, e.title, e.kind.res, listOf(e.detail, e.doctorName).filter(String::isNotBlank).joinToString("\n"), e.documentId?.let { Viewer(it) }, e, e.at)) }
            b.f.filter { it.day != null && it.profileId in ids }.forEach { f -> add(Moment(f.id, Track.SYMPTOMS, f.profileId, f.day!!, if (f.kind == FactKind.SURGERY) R.drawable.ic_emergency else R.drawable.ic_stethoscope, f.title, f.kind.res, f.detail, PersonView(f.profileId))) }
            a.m.forEach { m -> add(Moment(m.id, Track.READINGS, m.profileId, day(m.at), m.kind.icon, "${m.shown} ${m.unit}", m.kind.res, listOf(m.name, m.context, m.note).filter(String::isNotBlank).joinToString(" · "), Measures(m.profileId, m.kind.name, m.name), order = m.at)) }
        }.sortedWith(compareByDescending<Moment> { it.day }.thenByDescending { it.order })) }.flowOn(Dispatchers.Default).keep()
    fun choose(p: Profile?) = act { people.select(p?.id) }
    fun save(e: HealthEvent) = act { care.save(e) }
    fun delete(e: HealthEvent) = act { care.delete(e); messages.undo({ it.getString(R.string.deleted) }) { act { care.save(e) } } }
}

/** A life in order. Years group it, a line ties it together, and each entry opens to its source. */
@Composable
fun TimelineScreen(r: Timeline, vm: TimelineVm = hiltViewModel()) {
    val res = LocalResources.current
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val g = gutter; var tracks by rememberSaveable { mutableStateOf(emptyList<Track>()) }; var text by rememberSaveable { mutableStateOf("") }; var find by rememberSaveable { mutableStateOf(false) }; var open by rememberSaveable { mutableStateOf<String?>(null) }; var edit by remember { mutableStateOf<HealthEvent?>(null) }; var folded by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    LaunchedEffect(r.who, s != null) { if (r.who != null && s != null && s.audience.selected?.id != r.who) vm.choose(s.audience[r.who]) }
    fun add() { val who = s?.audience?.selected?.id ?: s?.audience?.visible?.firstOrNull()?.id ?: return; edit = HealthEvent(profileId = who, kind = EventKind.SYMPTOM, title = "", at = System.currentTimeMillis()) }
    Screen(stringResource(R.string.timeline), nav::back, actions = { RoundButton(R.drawable.ic_search, stringResource(R.string.search_the_timeline)) { find = !find; if (!find) text = "" }; RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_symptom_or_note)) { add() } }, spacing = 0.dp) {
        if (s == null) { items(5) { Skeleton(Modifier.padding(bottom = 12.dp)) }; return@Screen }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g).padding(bottom = 12.dp)) { vm.choose(it) } }
        item("find") { AnimatedVisibility(find) { Field(text, { text = it }, stringResource(R.string.search_the_timeline), Modifier.padding(bottom = 12.dp)) } }
        item("tracks") { ChoiceRow(Modifier.bleed(g).padding(bottom = 6.dp)) { Spacer(Modifier.width(g - 8.dp)); Track.entries.filter { t -> s.moments.any { it.track == t } }.forEach { t -> Choice(text(t.res), t in tracks) { tracks = if (t in tracks) tracks - t else tracks + t } }; Spacer(Modifier.width(g - 8.dp)) } }
        val list = s.moments.filter { m -> (if (tracks.isEmpty()) m.track != Track.READINGS || s.moments.size < 40 else m.track in tracks) && (text.isBlank() || (m.title + " " + m.detail + " " + res.getString(m.kind)).contains(text.trim(), true)) }; val by = s.audience.visible.associateBy { it.id }.takeIf { s.audience.shown.size > 1 }.orEmpty()
        if (list.isEmpty()) { item { Empty(R.drawable.ic_history, if (s.moments.isEmpty()) stringResource(R.string.nothing_here_yet) else stringResource(R.string.nothing_matches), if (s.moments.isEmpty()) stringResource(R.string.records_visits_medicines_and_symptoms_line_u) else stringResource(R.string.try_another_filter_or_word), action = stringResource(R.string.add_a_symptom_or_note)) { add() } }; return@Screen }
        list.groupBy { LocalDate.ofEpochDay(it.day).year }.forEach { (y, all) -> val shut = y in folded
            item("y$y") { Row(Modifier.fillMaxWidth().clickable { folded = if (shut) folded - y else folded + y }.padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text("$y", style = ty.headlineMedium.digits, modifier = Modifier.weight(1f)); Text(pluralStringResource(R.plurals.entries, all.size, all.size), style = ty.bodySmall, color = cs.onSurfaceVariant); Icon(if (shut) R.drawable.ic_chevron_down else R.drawable.ic_minus, if (shut) stringResource(R.string.show) else stringResource(R.string.hide), tint = cs.outline, size = 20.dp, modifier = Modifier.padding(start = 0.dp)) } }
            if (!shut) items(all.size, { all[it].id }) { i -> val m = all[i]; Entry(m, by[m.who], i == 0, i == all.lastIndex, open == m.id, Modifier.animateItem(), { open = if (open == m.id) null else m.id }, { m.route?.let(nav::go) }) { edit = m.event } }
        }
    }
    edit?.let { e -> EventSheet(e, s?.audience?.visible.orEmpty(), s?.moments.orEmpty().any { it.id == e.id }, { edit = null }, vm) }
}

@Composable private fun Entry(m: Moment, who: Profile?, first: Boolean, last: Boolean, open: Boolean, modifier: Modifier, toggle: () -> Unit, go: () -> Unit, change: () -> Unit) {
    val c = LocalContext.current; val line = cs.outlineVariant; val d = LocalDate.ofEpochDay(m.day)
    Row(modifier.fillMaxWidth().drawBehind { val x = 21.dp.toPx(); drawLine(line, Offset(x, if (first) 26.dp.toPx() else 0f), Offset(x, if (last) 26.dp.toPx() else size.height), 2.dp.toPx()) }.clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).clickable(onClick = toggle).padding(vertical = 8.dp)) {
        Box(Modifier.size(42.dp).background(cs.background, CircleShape).padding(3.dp).background(if (m.track == Track.VISITS) cs.tertiaryContainer else cs.primaryContainer, CircleShape), Alignment.Center) { Icon(m.icon, tint = if (m.track == Track.VISITS) cs.onTertiaryContainer else cs.onPrimaryContainer, size = 20.dp) }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp)) { Text(listOfNotNull(Format.short(c, d), who?.name).joinToString(" · "), style = ty.labelMedium.digits, color = cs.onSurfaceVariant); Text(m.title.ifBlank { text(m.kind) }, style = ty.titleMedium); if (m.title.isNotBlank()) Text(text(m.kind), style = ty.bodySmall, color = cs.onSurfaceVariant)
            AnimatedVisibility(open) { Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) { if (m.detail.isNotBlank()) Text(m.detail, style = ty.bodyMedium); if (m.event?.severity ?: 0 > 0) Text(stringResource(R.string.strength_of_5, "${m.event!!.severity}"), style = ty.bodySmall, color = cs.onSurfaceVariant); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (m.route != null) SoftButton(stringResource(R.string.open), icon = R.drawable.ic_arrow_up_right, onClick = go); if (m.event != null) SoftButton(stringResource(R.string.edit), icon = R.drawable.ic_edit, onClick = change) } } } }
    }
}

@Composable private fun EventSheet(o: HealthEvent, people: List<Profile>, exists: Boolean, close: () -> Unit, vm: TimelineVm) { val z = Format.zoned(o.at); var who by remember { mutableStateOf<String?>(o.profileId) }; var kind by remember { mutableStateOf(o.kind) }; var t by remember { mutableStateOf(o.title) }; var d by remember { mutableStateOf(o.detail) }; var sev by remember { mutableIntStateOf(o.severity) }; var day by remember { mutableStateOf<Long?>(z.toLocalDate().toEpochDay()) }; var min by remember { mutableIntStateOf(z.hour * 60 + z.minute) }; var dr by remember { mutableStateOf(o.doctorName) }
    Sheet(if (exists) stringResource(R.string.edit) else stringResource(R.string.add_a_symptom_or_note), close) { WhoPicker(people, who) { who = it }; ChoiceFlow { EventKind.entries.forEach { k -> Choice(text(k.res), kind == k, icon = k.icon) { kind = k } } }; Field(t, { t = it }, when (kind) { EventKind.SYMPTOM -> stringResource(R.string.what_is_noticed); EventKind.HOSPITALIZATION -> stringResource(R.string.hospital_and_reason); EventKind.DIAGNOSIS -> stringResource(R.string.diagnosis_in_the_doctors_words); EventKind.NOTE -> stringResource(R.string.title) }, max = 120)
        if (kind == EventKind.SYMPTOM) { Label(stringResource(R.string.how_strong_from_1_to_5)); ChoiceFlow { (1..5).forEach { i -> Choice("$i", sev == i) { sev = if (sev == i) 0 else i } } } }; if (kind == EventKind.DIAGNOSIS || kind == EventKind.HOSPITALIZATION) Field(dr, { dr = it }, stringResource(R.string.doctor), max = 80); Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { DateField(stringResource(R.string.date), day, { day = it }, Modifier.weight(1.25f), optional = false, future = false); TimeField(stringResource(R.string.time), min, Modifier.weight(1f)) { min = it } }; Field(d, { d = it }, stringResource(R.string.details), lines = 3, max = 4000)
        if (kind == EventKind.SYMPTOM) Note(stringResource(R.string.writing_a_symptom_down_does_not_get_help_if), icon = R.drawable.ic_ambulance, warm = true)
        PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = who != null && t.isNotBlank() && day != null) { vm.save(o.copy(profileId = who!!, kind = kind, title = t.trim(), detail = d.trim(), severity = if (kind == EventKind.SYMPTOM) sev else 0, doctorName = dr.trim(), at = LocalDate.ofEpochDay(day!!).atTime(LocalTime.of(min / 60, min % 60)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())); close() }; if (exists) SoftButton(stringResource(R.string.delete), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { vm.delete(o); close() } } }
