package io.github.arnavdugad.healthvault.ui.visits

import androidx.compose.animation.animateContentSize
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.arnavdugad.healthvault.ui.assistant.Working
import io.github.arnavdugad.healthvault.ai.Mind
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.records.Line
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class VisitsState(val audience: Audience, val visits: List<Appointment>, val doctors: List<Doctor>, val documents: List<Document>)

@HiltViewModel
class VisitsVm @Inject constructor(private val care: Care, private val people: People, documents: Documents, private val mind: Mind, messages: Messages) : Vm(messages) {
    val state = combine(people.now, care.appointments, care.doctors, documents.all, ::VisitsState).keep()
    fun choose(p: Profile?) = act { people.select(p?.id) }
    val on = mind.on.keep(); val ideas = MutableStateFlow<List<String>?>(null); val busy = MutableStateFlow(false)
    /** Asks the model for questions. They are only offered; the user adds the ones that fit. */
    fun suggest(a: Appointment, p: Profile, d: Doctor?) = act { busy.value = true; try { ideas.value = mind.questions(p, a, d) } finally { busy.value = false } }
    fun save(a: Appointment, then: () -> Unit = {}) = act { care.save(a); then() }
    fun delete(a: Appointment, then: () -> Unit) = act { then(); care.delete(a); messages.undo({ it.getString(R.string.appointment_deleted) }) { act { care.save(a) } } }
    fun save(d: Doctor, then: (Doctor) -> Unit = {}) = act { care.save(d); then(d) }
    fun delete(d: Doctor) = act { care.delete(d); messages.undo({ it.getString(R.string.doctor_deleted) }) { act { care.save(d) } } }
}

@Composable
fun VisitsScreen(vm: VisitsVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val g = gutter; val now = System.currentTimeMillis()
    Screen(stringResource(R.string.appointments), nav::back, actions = { RoundButton(R.drawable.ic_stethoscope, stringResource(R.string.doctors)) { nav.go(Doctors) }; RoundButton(R.drawable.ic_plus, stringResource(R.string.add_an_appointment)) { nav.go(VisitEdit()) } }) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g)) { vm.choose(it) } }
        if (s.visits.isEmpty()) { item { Empty(R.drawable.ic_calendar, stringResource(R.string.no_appointments), stringResource(R.string.add_one_to_get_a_reminder_keep_your_question), action = stringResource(R.string.add_an_appointment)) { nav.go(VisitEdit()) } }; return@Screen }
        val by = s.audience.visible.associateBy { it.id }.takeIf { s.audience.shown.size > 1 }.orEmpty(); val (next, past) = s.visits.partition { it.state == VisitState.PLANNED && it.at > now - 3_600_000 }
        @Composable fun row(v: Appointment) { val z = Format.zoned(v.at); Item(v.title, sub = listOfNotNull(by[v.profileId]?.name, Format.time(c, z.toLocalTime()), s.doctors.firstOrNull { it.id == v.doctorId }?.name, v.place.ifBlank { null }).joinToString(" · ") + if (v.state != VisitState.PLANNED) " · " + text(v.state.res) else "", onClick = { nav.go(VisitView(v.id)) }, leading = { DayTile(z.toLocalDate(), v in next) }) }
        item("nt") { SectionTitle(stringResource(R.string.coming_up)) }
        item("n") { if (next.isEmpty()) Text(stringResource(R.string.nothing_planned), color = cs.onSurfaceVariant) else Group { next.forEachIndexed { i, v -> if (i > 0) Hairline(82.dp); row(v) } } }
        if (past.isNotEmpty()) { item("pt") { SectionTitle(stringResource(R.string.earlier)) }; item("p") { Group { past.sortedByDescending { it.at }.forEachIndexed { i, v -> if (i > 0) Hairline(82.dp); row(v) } } } }
    }
}
@Composable fun DayTile(d: LocalDate, strong: Boolean) { val c = LocalContext.current; Column(Modifier.size(50.dp).background(if (strong) cs.tertiaryContainer else cs.surfaceContainerHigh, RoundedCornerShape(13.dp)), Arrangement.Center, Alignment.CenterHorizontally) { val col = if (strong) cs.onTertiaryContainer else cs.onSurfaceVariant; Text("${d.dayOfMonth}", style = ty.titleLarge.digits, color = col); Text(d.month.getDisplayName(java.time.format.TextStyle.SHORT, Format.locale(c)), style = ty.labelSmall, color = col, maxLines = 1) } }

@Composable
fun VisitScreen(r: VisitView, vm: VisitsVm = hiltViewModel()) {
    val on by vm.on.collectAsStateWithLifecycle(); val ideas by vm.ideas.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle()
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val v = s?.visits?.firstOrNull { it.id == r.id }; var delete by remember { mutableStateOf(false) }; var done by remember { mutableStateOf(false) }; var cal by remember { mutableStateOf(false) }
    Screen(v?.title ?: stringResource(R.string.appointment), nav::back, sub = v?.let { listOfNotNull(Format.dateTime(c, it.at), s.audience[it.profileId]?.name).joinToString(" · ") }, actions = { if (v != null) RoundButton(R.drawable.ic_edit, stringResource(R.string.edit)) { nav.go(VisitEdit(v.id)) } }) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }; if (v == null) { item { Empty(R.drawable.ic_calendar, stringResource(R.string.not_found), stringResource(R.string.this_appointment_was_deleted_or_belongs_to_s)) }; return@Screen }
        val d = s.doctors.firstOrNull { it.id == v.doctorId }; val planned = v.state == VisitState.PLANNED
        item("who") { Group { if (d != null) { Item(d.name, sub = listOf(d.specialty, d.hospital).filter(String::isNotBlank).joinToString(" · "), icon = R.drawable.ic_stethoscope, trailing = if (d.phone.isNotBlank()) ({ RoundButton(R.drawable.ic_phone, stringResource(R.string.call_291a), tint = cs.primary) { dial(c, d.phone) } }) else ({})); Hairline() }; if (v.place.isNotBlank()) { Line(stringResource(R.string.place), v.place); Hairline() }; Line(stringResource(R.string.status), text(v.state.res)); v.followUpDay?.let { Hairline(); Line(stringResource(R.string.follow_up_a931), Format.date(it)) } } }
        if (planned) item("prep") { PrimaryButton(stringResource(R.string.make_a_pdf_for_the_doctor), Modifier.fillMaxWidth(), R.drawable.ic_report) { nav.go(Summary(v.profileId, v.id)) } }
        item("qt") { SectionTitle(stringResource(R.string.questions_to_ask)) }; item("q") { CheckList(v.questions, stringResource(R.string.add_a_question)) { vm.save(v.copy(questions = it)) } }
        val who = s.audience[v.profileId]; if (planned && on == true && who != null) item("ideas") { val open = ideas?.filter { i -> v.questions.none { it.text == i } }
            Column(Modifier.animateContentSize(), Arrangement.spacedBy(10.dp)) { if (busy) Working(stringResource(R.string.looking_for_good_questions_in_the_records))
                else if (open == null) SoftButton(stringResource(R.string.suggest_questions), icon = R.drawable.ic_spark) { vm.suggest(v, who, d) }
                else if (open.isEmpty()) Text(if (ideas!!.isEmpty()) stringResource(R.string.the_records_gave_no_good_question_this_time) else stringResource(R.string.all_suggestions_are_on_your_list), color = cs.onSurfaceVariant, style = ty.bodyMedium)
                else { Text(stringResource(R.string.suggested_from_the_records_tap_to_add), color = cs.onSurfaceVariant, style = ty.bodySmall); Group { open.forEachIndexed { i, q -> if (i > 0) Hairline(58.dp); Item(q, icon = R.drawable.ic_plus, onClick = { vm.save(v.copy(questions = v.questions + Check(q))) }, trailing = {}) } } } } }
        item("ct") { SectionTitle(stringResource(R.string.take_along)) }; item("c") { CheckList(v.checklist, stringResource(R.string.reports_medicines_insurance_card)) { vm.save(v.copy(checklist = it)) } }
        val docs = s.documents.filter { it.id in v.documentIds }; if (docs.isNotEmpty()) { item("dt") { SectionTitle(stringResource(R.string.documents)) }; item("d") { Group { docs.forEachIndexed { i, x -> if (i > 0) Hairline(78.dp); DocRow(x, null) { nav.go(Viewer(x.id)) } } } } }
        if (v.notes.isNotBlank()) item("n") { Note(v.notes, icon = R.drawable.ic_note) }
        item("act") { Group { if (planned) { Item(stringResource(R.string.add_to_the_phones_calendar), icon = R.drawable.ic_calendar_plus, onClick = { cal = true }); Hairline(58.dp); Item(stringResource(R.string.it_has_taken_place), sub = stringResource(R.string.add_notes_and_a_follow_up_date), icon = R.drawable.ic_check, onClick = { done = true }); Hairline(58.dp); Item(stringResource(R.string.cancel_the_appointment), icon = R.drawable.ic_circle_x, onClick = { vm.save(v.copy(state = VisitState.CANCELLED)) }) } else Item(stringResource(R.string.mark_as_planned_again), icon = R.drawable.ic_undo, onClick = { vm.save(v.copy(state = VisitState.PLANNED)) }); Hairline(58.dp); Item(stringResource(R.string.delete), icon = R.drawable.ic_trash, tint = cs.error, onClick = { delete = true }) } }
    }
    if (cal && v != null) Ask(stringResource(R.string.add_to_the_calendar), stringResource(R.string.title_place_and_time_go_to_your_calendar_app), stringResource(R.string.continue_2e02), dismiss = { cal = false }) { runCatching { c.startActivity(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, v.at).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, v.at + v.minutes * 60_000L).putExtra(CalendarContract.Events.TITLE, v.title).putExtra(CalendarContract.Events.EVENT_LOCATION, v.place)) }.onFailure { vm.messages.say { it.getString(R.string.no_calendar_app_was_found) } } }
    if (done && v != null) { var notes by remember { mutableStateOf(v.notes) }; var f by remember { mutableStateOf(v.followUpDay) }; Sheet(stringResource(R.string.after_the_visit), { done = false }) { Field(notes, { notes = it }, stringResource(R.string.what_did_the_doctor_say), lines = 4, max = 4000); DateField(stringResource(R.string.follow_up_on_optional), f, { f = it }); PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth()) { vm.save(v.copy(state = VisitState.DONE, notes = notes.trim(), followUpDay = f)); done = false } } }
    if (delete && v != null) Ask(stringResource(R.string.delete_this_appointment), stringResource(R.string.its_questions_and_notes_are_deleted_too), stringResource(R.string.delete), true, { delete = false }) { vm.delete(v, nav::back) }
}
fun dial(c: Context, phone: String) { runCatching { c.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))) } }

@Composable
fun VisitEditScreen(r: VisitEdit, vm: VisitsVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val old = s?.visits?.firstOrNull { it.id == r.id }; var ready by rememberSaveable { mutableStateOf(r.id == null) }; var newDoctor by remember { mutableStateOf(false) }
    var who by rememberSaveable { mutableStateOf<String?>(null) }; var title by rememberSaveable { mutableStateOf("") }; var doctor by rememberSaveable { mutableStateOf(r.doctor) }; var place by rememberSaveable { mutableStateOf("") }; var day by rememberSaveable { mutableStateOf<Long?>(null) }; var min by rememberSaveable { mutableIntStateOf(10 * 60) }; var before by rememberSaveable { mutableIntStateOf(120) }; var notes by rememberSaveable { mutableStateOf("") }; var docs by rememberSaveable { mutableStateOf(emptyList<String>()) }; var pick by remember { mutableStateOf(false) }
    LaunchedEffect(s?.audience) { if (who == null) who = s?.audience?.selected?.id ?: s?.audience?.visible?.singleOrNull()?.id }
    LaunchedEffect(old?.id) { if (!ready && old != null) { val z = Format.zoned(old.at); who = old.profileId; title = old.title; doctor = old.doctorId; place = old.place; day = z.toLocalDate().toEpochDay(); min = z.hour * 60 + z.minute; before = old.remindBefore; notes = old.notes; docs = old.documentIds; ready = true } }
    val d = s?.doctors?.firstOrNull { it.id == doctor }; val auto = d?.let { listOf(it.name, it.specialty).filter(String::isNotBlank).joinToString(", ") }.orEmpty(); val name = title.ifBlank { auto }
    fun save() { val at = LocalDate.ofEpochDay(day!!).atTime(min / 60, min % 60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); vm.save((old ?: Appointment(profileId = who!!, title = "", at = at)).copy(profileId = who!!, title = name.trim(), doctorId = doctor, place = place.trim(), at = at, remindBefore = before, notes = notes.trim(), documentIds = docs)) { nav.back() } }
    Screen(if (r.id == null) stringResource(R.string.add_an_appointment) else stringResource(R.string.edit_appointment), nav::back, spacing = 14.dp, bottom = { PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), R.drawable.ic_check, enabled = who != null && name.isNotBlank() && day != null) { save() } }) {
        if (s == null || !ready) { items(4) { Skeleton(height = 60.dp) }; return@Screen }
        item("who") { WhoPicker(s.audience.visible, who, label = stringResource(R.string.who_is_it_for)) { who = it } }
        item("dr") { Picker(stringResource(R.string.doctor), s.doctors + Doctor(id = "new", name = ""), d, { if (it.id == "new") stringResource(R.string.add_a_new_doctor) else listOf(it.name, it.specialty).filter(String::isNotBlank).joinToString(", ") }, none = stringResource(R.string.none)) { if (it?.id == "new") newDoctor = true else { doctor = it?.id; if (place.isBlank()) place = it?.hospital.orEmpty() } } }
        item("t") { Field(title, { title = it }, stringResource(R.string.what_is_it_about), hint = auto.ifBlank { stringResource(R.string.check_up_blood_test_dentist) }, max = 100) }
        item("d") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { DateField(stringResource(R.string.date), day, { day = it }, Modifier.weight(1.25f), optional = false); TimeField(stringResource(R.string.time), min, Modifier.weight(1f)) { min = it } } }
        item("p") { Field(place, { place = it }, stringResource(R.string.place), max = 120) }
        item("r") { Column { Label(stringResource(R.string.remind_me)); ChoiceFlow { listOf(30 to stringResource(R.string.n30_min_before), 120 to stringResource(R.string.n2_hours_before), 1440 to stringResource(R.string.n1_day_before), 2880 to stringResource(R.string.n2_days_before)).forEach { (m, l) -> Choice(l, before == m) { before = m } } } } }
        if (s.documents.any { it.profileId == who }) item("doc") { Tappable(stringResource(R.string.documents_to_take_along), if (docs.isEmpty()) stringResource(R.string.none) else pluralStringResource(R.plurals.documents, docs.size, docs.size), R.drawable.ic_link) { pick = true } }
        item("n") { Field(notes, { notes = it }, stringResource(R.string.notes), lines = 3, max = 4000) }
    }
    if (pick && s != null) Sheet(stringResource(R.string.documents_to_take_along), { pick = false }) { Group { s.documents.filter { it.profileId == who }.take(60).forEachIndexed { i, x -> if (i > 0) Hairline(78.dp); DocRow(x, null, selected = x.id in docs) { docs = if (x.id in docs) docs - x.id else docs + x.id } } }; PrimaryButton(stringResource(R.string.done), Modifier.fillMaxWidth()) { pick = false } }
    if (newDoctor) DoctorSheet(null, { newDoctor = false }) { vm.save(it); doctor = it.id; if (place.isBlank()) place = it.hospital }
}

@Composable
fun DoctorsScreen(vm: VisitsVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; var edit by remember { mutableStateOf<Doctor?>(null) }; var add by remember { mutableStateOf(false) }; var open by remember { mutableStateOf<Doctor?>(null) }
    Screen(stringResource(R.string.doctors), nav::back, actions = { RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_doctor)) { add = true } }) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }
        if (s.doctors.isEmpty()) { item { Empty(R.drawable.ic_stethoscope, stringResource(R.string.no_doctors_yet), stringResource(R.string.keep_names_clinics_and_phone_numbers_in_one), action = stringResource(R.string.add_a_doctor)) { add = true } }; return@Screen }
        item { Group { s.doctors.forEachIndexed { i, d -> if (i > 0) Hairline(58.dp); Item(d.name, sub = listOf(d.specialty, d.hospital).filter(String::isNotBlank).joinToString(" · "), icon = R.drawable.ic_stethoscope, onClick = { open = d }, trailing = if (d.phone.isBlank()) null else ({ RoundButton(R.drawable.ic_phone, stringResource(R.string.call, d.name), tint = cs.primary) { dial(c, d.phone) } })) } } }
    }
    if (add) DoctorSheet(null, { add = false }) { vm.save(it) }; edit?.let { d -> DoctorSheet(d, { edit = null }) { vm.save(it) } }
    open?.let { d -> Sheet(d.name, { open = null }) { Group { listOf(stringResource(R.string.speciality) to d.specialty, stringResource(R.string.clinic_or_hospital) to d.hospital, stringResource(R.string.phone) to d.phone, stringResource(R.string.email) to d.email, stringResource(R.string.address) to d.address).filter { it.second.isNotBlank() }.forEachIndexed { i, (k, v) -> if (i > 0) Hairline(); Line(k, v) } }; if (d.notes.isNotBlank()) Note(d.notes, icon = R.drawable.ic_note)
        val visits = s?.visits.orEmpty().filter { it.doctorId == d.id }.sortedByDescending { it.at }; if (visits.isNotEmpty()) { SectionTitle(stringResource(R.string.appointments)); Group { visits.take(6).forEachIndexed { i, v -> if (i > 0) Hairline(); Item(v.title, sub = Format.dateTime(c, v.at), onClick = { open = null; nav.go(VisitView(v.id)) }) } } }
        Group { Item(stringResource(R.string.add_an_appointment), icon = R.drawable.ic_calendar_plus, onClick = { open = null; nav.go(VisitEdit(doctor = d.id)) }); Hairline(58.dp); Item(stringResource(R.string.edit), icon = R.drawable.ic_edit, onClick = { open = null; edit = d }); Hairline(58.dp); Item(stringResource(R.string.delete), icon = R.drawable.ic_trash, tint = cs.error, onClick = { open = null; vm.delete(d) }) } } }
}
@Composable fun DoctorSheet(old: Doctor?, close: () -> Unit, save: (Doctor) -> Unit) { val o = old ?: Doctor(name = ""); var n by remember { mutableStateOf(o.name) }; var sp by remember { mutableStateOf(o.specialty) }; var h by remember { mutableStateOf(o.hospital) }; var p by remember { mutableStateOf(o.phone) }; var e by remember { mutableStateOf(o.email) }; var a by remember { mutableStateOf(o.address) }; var x by remember { mutableStateOf(o.notes) }
    Sheet(if (old == null) stringResource(R.string.add_a_doctor) else stringResource(R.string.edit), close) { Field(n, { n = it }, stringResource(R.string.name), max = 80); Field(sp, { sp = it }, stringResource(R.string.speciality), max = 60); Field(h, { h = it }, stringResource(R.string.clinic_or_hospital), max = 120); Field(p, { p = it }, stringResource(R.string.phone), type = KeyboardType.Phone, max = 20); Field(e, { e = it }, stringResource(R.string.email), type = KeyboardType.Email, max = 80); Field(a, { a = it }, stringResource(R.string.address), lines = 2, max = 200); Field(x, { x = it }, stringResource(R.string.notes), lines = 2, max = 1000)
        PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = n.isNotBlank()) { save(o.copy(name = n.trim(), specialty = sp.trim(), hospital = h.trim(), phone = p.trim(), email = e.trim(), address = a.trim(), notes = x.trim())); close() } } }
