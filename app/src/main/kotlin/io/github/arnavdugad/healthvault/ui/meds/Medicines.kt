package io.github.arnavdugad.healthvault.ui.meds

import io.github.arnavdugad.healthvault.core.meds.RxPlan
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.meds.DosePlan
import io.github.arnavdugad.healthvault.core.meds.DoseTime
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.reminders.Reminders
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.home.DoseRow
import io.github.arnavdugad.healthvault.ui.records.Line
import io.github.arnavdugad.healthvault.ui.theme.meaning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.roundToInt

data class MedsState(val audience: Audience, val all: List<Medication>, val doses: List<DueDose>, val day: LocalDate, val week: List<Triple<LocalDate, Int, Int>>)

@HiltViewModel
class MedsVm @Inject constructor(private val care: Care, private val people: People, documents: Documents, private val reminders: Reminders, messages: Messages) : Vm(messages) {
    val day = MutableStateFlow(LocalDate.now()); val doctors = care.doctors.keep(); val documents = documents.all.keep()
    val state = day.flatMapLatest { d -> val today = LocalDate.now(); val from = minOf(d, today.minusDays(6)); combine(people.now, care.medications, care.doses(from, maxOf(d, today))) { a, m, log ->
        MedsState(a, m, dosesOn(d, m, log), d, (6 downTo 0).map { today.minusDays(it.toLong()) }.map { x -> dosesOn(x, m, log).let { l -> Triple(x, l.count { it.state == DoseState.TAKEN }, l.size) } }) } }.keep()
    fun choose(p: Profile?) = act { people.select(p?.id) }
    fun log(d: DueDose, s: DoseState?) = act { care.log(d, s) }
    /** For medicines without fixed times: this moment is the dose. */
    fun takeNow(m: Medication) = act { val t = LocalTime.now(); val min = t.hour * 60 + t.minute; val day = LocalDate.now(); care.log(m, day, min, 1.0, DoseState.TAKEN); messages.undo({ it.getString(R.string.noted_at, Format.time(it, min)) }) { act { care.log(m, day, min, 1.0, null) } } }
    fun dosesOf(id: String) = care.dosesOf(id)
    fun save(m: Medication, then: () -> Unit = {}) = act { care.save(m); then() }
    fun delete(m: Medication, then: () -> Unit) = act { then(); care.delete(m); messages.say { it.getString(R.string.medicine_deleted) } }
    fun notifications() = reminders.notificationsAllowed(); fun exact() = reminders.exactAllowed()
}
val Medication.label get() = listOf(name, strength).filter(String::isNotBlank).joinToString(" ")

@Composable
fun MedicinesScreen(vm: MedsVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val g = gutter; var ended by rememberSaveable { mutableStateOf(false) }
    Screen(stringResource(R.string.medicines), nav::back, actions = { RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_medicine)) { nav.go(MedicineEdit()) } }) {
        if (s == null) { items(4) { Skeleton() }; return@Screen }
        val by = s.audience.visible.associateBy { it.id }; val many = s.audience.shown.size > 1; val run = s.all.filter { it.running }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g)) { vm.choose(it) } }
        if (s.all.isEmpty()) { item { Empty(R.drawable.ic_pill, stringResource(R.string.no_medicines_yet), stringResource(R.string.add_one_with_its_times_healthvault_then_remi), action = stringResource(R.string.add_a_medicine)) { nav.go(MedicineEdit()) } }; return@Screen }
        item("perm") { PermissionCards(vm, run.any { it.reminders && !it.asNeeded }) }
        item("week") { Panel(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 16.dp, horizontal = 10.dp)) { Row { s.week.forEach { (d, t, n) -> DayDot(d, t, n, d == s.day, Modifier.weight(1f)) { vm.day.value = d } } } } }
        item("day") { SectionTitle(Format.relative(c, s.day)) }
        if (s.doses.isEmpty()) item("d0") { Text(stringResource(R.string.no_doses_on_this_day), Modifier.padding(vertical = 8.dp), cs.onSurfaceVariant, style = ty.bodyMedium) }
        s.doses.groupBy { it.minute }.forEach { (m, l) -> item("s$m") { Column { Text(Format.time(c, m), Modifier.padding(bottom = 8.dp), cs.onSurfaceVariant, style = ty.titleSmall.digits); Group { l.forEachIndexed { i, d -> if (i > 0) Hairline(); DoseRow(d, by[d.medication.profileId].takeIf { many }, false, vm::log) { nav.go(MedicineView(d.medication.id)) } } } } } }
        val need = run.filter { it.asNeeded }
        if (need.isNotEmpty()) { item("nt") { SectionTitle(stringResource(R.string.when_needed)) }; item("nl") { Group { need.forEachIndexed { i, m -> if (i > 0) Hairline(58.dp); Item(m.label, sub = listOfNotNull(by[m.profileId]?.name.takeIf { many }, m.reason.ifBlank { null }).joinToString(" · "), icon = R.drawable.ic_pill, onClick = { nav.go(MedicineView(m.id)) }, trailing = { SoftButton(stringResource(R.string.taken_now)) { vm.takeNow(m) } }) } } } }
        item("at") { SectionTitle(stringResource(R.string.current_medicines)) }
        item("al") { if (run.isEmpty()) Text(stringResource(R.string.none_at_the_moment), color = cs.onSurfaceVariant) else Group { run.forEachIndexed { i, m -> if (i > 0) Hairline(58.dp); MedRow(m, by[m.profileId].takeIf { many }) { nav.go(MedicineView(m.id)) } } } }
        val off = s.all - run.toSet()
        if (off.isNotEmpty()) { item("ot") { SectionTitle(pluralStringResource(R.plurals.paused_or_finished, off.size, off.size), action = if (ended) stringResource(R.string.hide) else stringResource(R.string.show)) { ended = !ended } }; if (ended) item("ol") { Group { off.forEachIndexed { i, m -> if (i > 0) Hairline(58.dp); MedRow(m, by[m.profileId].takeIf { many }) { nav.go(MedicineView(m.id)) } } } } }
        item("aid") { Note(stringResource(R.string.reminders_help_you_to_stay_organised_they_ca)) }
    }
}
@Composable private fun MedRow(m: Medication, who: Profile?, click: () -> Unit) { val c = LocalContext.current; val until = if (m.running) m.stock?.let { m.plan.lastsUntil(it, LocalDate.now()) } else null; val low = until != null && until <= LocalDate.now().plusDays(m.refillDays.toLong())
    Item(m.label, sub = listOfNotNull(who?.name, if (m.pausedAt != null) stringResource(R.string.paused) else if (!m.running) stringResource(R.string.finished) else Format.schedule(c, m)).joinToString(" · ") + if (low) "\n" + stringResource(R.string.stock_lasts_until, Format.long(c, until!!)) else "", icon = R.drawable.ic_pill, tint = if (m.running) cs.primary else cs.outline, onClick = click) }

@Composable private fun DayDot(d: LocalDate, taken: Int, n: Int, on: Boolean, modifier: Modifier, click: () -> Unit) { val c = LocalContext.current; val said = "${Format.long(c, d)}: " + stringResource(R.string.of_doses_taken, "$taken", "$n"); val p = cs.primary; val r = cs.surfaceContainerHighest
    Column(modifier.clip(RoundedCornerShape(14.dp)).then(if (on) Modifier.background(cs.surfaceContainerHigh) else Modifier).clickable(onClick = click).padding(vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = said }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Format.locale(c)), style = ty.labelMedium, color = cs.onSurfaceVariant)
        Box(Modifier.padding(top = 6.dp).size(34.dp), Alignment.Center) { androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { val w = 3.5.dp.toPx(); val st = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round); drawCircle(r, size.minDimension / 2 - w / 2, style = st); if (n > 0 && taken > 0) drawArc(p, -90f, 360f * taken / n, false, androidx.compose.ui.geometry.Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = st) }; Text("${d.dayOfMonth}", style = ty.labelMedium.digits, color = if (on) cs.onSurface else cs.onSurfaceVariant) } } }

/** Asked for at the moment it matters, with the reason, and only while something is missing. */
@Composable fun PermissionCards(vm: MedsVm, needed: Boolean) {
    val c = LocalContext.current; var notes by remember { mutableStateOf(vm.notifications()) }; var exact by remember { mutableStateOf(vm.exact()) }; val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> notes = ok; if (!ok) c.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, c.packageName)) }
    LifecycleResumeEffect(Unit) { notes = vm.notifications(); exact = vm.exact(); onPauseOrDispose { } }
    if (needed && (!notes || !exact)) Group { if (!notes) Item(stringResource(R.string.allow_notifications), sub = stringResource(R.string.without_them_no_reminder_can_appear), icon = R.drawable.ic_bell, onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }); if (!notes && !exact) Hairline(58.dp); if (!exact) Item(stringResource(R.string.allow_exact_times), sub = stringResource(R.string.otherwise_android_may_show_a_reminder_late), icon = R.drawable.ic_clock, onClick = { c.startActivity(Intent(ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${c.packageName}"))) }) }
}

/** One medicine: plan, stock, and how regularly it was taken. */
@Composable
fun MedicineScreen(r: MedicineView, vm: MedsVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val log by remember(r.id) { vm.dosesOf(r.id) }.collectAsStateWithLifecycle(emptyList()); val m = s?.all?.firstOrNull { it.id == r.id }; var refill by remember { mutableStateOf(false) }; var end by remember { mutableStateOf(false) }; var delete by remember { mutableStateOf(false) }; val now = System.currentTimeMillis()
    Screen(m?.label ?: stringResource(R.string.medicine), nav::back, sub = m?.let { x -> listOfNotNull(s.audience[x.profileId]?.name, x.reason.ifBlank { null }).joinToString(" · ") }, actions = { if (m != null) RoundButton(R.drawable.ic_edit, stringResource(R.string.edit)) { nav.go(MedicineEdit(m.id)) } }) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }; if (m == null) { item { Empty(R.drawable.ic_pill, stringResource(R.string.not_found), stringResource(R.string.this_medicine_was_deleted_or_belongs_to_some)) }; return@Screen }
        item("plan") { Group { Line(stringResource(R.string.schedule), Format.schedule(c, m)); if (m.food != Food.ANY) { Hairline(); Line(stringResource(R.string.food), text(m.food.res)) }; if (m.instructions.isNotBlank()) { Hairline(); Line(stringResource(R.string.instructions), m.instructions) }; Hairline(); Line(stringResource(R.string.since_22a4), Format.date(m.plan.startDay)); m.plan.endDay?.let { Hairline(); Line(stringResource(R.string.until), Format.date(it)) }; if (m.doctorName.isNotBlank()) { Hairline(); Line(stringResource(R.string.prescribed_by), m.doctorName) } } }
        if (m.asNeeded && m.running) item("now") { PrimaryButton(stringResource(R.string.taken_now), Modifier.fillMaxWidth(), R.drawable.ic_check) { vm.takeNow(m) } }
        if (m.stock != null) item("stock") { val until = if (m.running) m.plan.lastsUntil(m.stock, LocalDate.now()) else null; Panel(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(stringResource(R.string.in_stock), style = ty.bodyMedium, color = cs.onSurfaceVariant); Text(Format.number(m.stock), style = ty.headlineMedium.digits); if (until != null) Text(if (until <= LocalDate.now()) stringResource(R.string.not_enough_left_for_today) else stringResource(R.string.lasts_until, Format.long(c, until)), style = ty.bodySmall, color = if (until <= LocalDate.now().plusDays(m.refillDays.toLong())) meaning.above else cs.onSurfaceVariant) }; SoftButton(stringResource(R.string.refilled), icon = R.drawable.ic_plus) { refill = true } } } }
        if (!m.asNeeded) item("adh") { val today = LocalDate.now(); val days = (29 downTo 0).map { today.minusDays(it.toLong()) }.map { d -> d to dosesOn(d, listOf(m), log).filter { it.state != null } }; val total = days.sumOf { it.second.size }; val taken = days.sumOf { x -> x.second.count { it.state == DoseState.TAKEN } }
            Panel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.last_30_days), style = ty.titleMedium); Text(if (total == 0) stringResource(R.string.no_doses_noted_yet) else stringResource(R.string.of_doses_taken_0589, "$taken", "$total", "${(taken * 100f / total).roundToInt()}%"), Modifier.padding(top = 4.dp), cs.onSurfaceVariant, style = ty.bodyMedium.digits)
                Row(Modifier.fillMaxWidth().padding(top = 14.dp).height(44.dp), Arrangement.spacedBy(3.dp), Alignment.Bottom) { days.forEach { (_, l) -> val t = l.count { it.state == DoseState.TAKEN }; Box(Modifier.weight(1f).fillMaxHeight(if (l.isEmpty()) 0.12f else (0.24f + 0.76f * t / l.size)).clip(RoundedCornerShape(3.dp)).background(if (l.isEmpty()) cs.surfaceContainerHighest else if (t == l.size) cs.primary else if (t == 0) meaning.above else cs.primary.copy(alpha = 0.5f))) } }
                Row(Modifier.padding(top = 6.dp)) { Text(Format.long(c, days[0].first), Modifier.weight(1f), cs.onSurfaceVariant, style = ty.labelSmall); Text(stringResource(R.string.today), color = cs.onSurfaceVariant, style = ty.labelSmall) } } }
        if (m.documentId != null) item("doc") { Group { Item(stringResource(R.string.open_the_prescription), icon = R.drawable.ic_file, onClick = { nav.go(Viewer(m.documentId)) }) } }
        if (log.isNotEmpty()) { item("ht") { SectionTitle(stringResource(R.string.history)) }; item("hl") { Group { log.take(40).forEachIndexed { i, d -> if (i > 0) Hairline(); val color = when (d.state) { DoseState.TAKEN -> cs.primary; else -> cs.outline }; Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp)) { Icon(if (d.state == DoseState.TAKEN) R.drawable.ic_circle_check else R.drawable.ic_minus, tint = color, size = 20.dp); Text("${Format.long(c, d.day)}, ${Format.time(c, d.minute)}", Modifier.weight(1f), style = ty.bodyMedium.digits); Text(text(d.state.res), style = ty.bodySmall, color = cs.onSurfaceVariant) } } } } }
        item("act") { Group { if (m.endedAt == null) { Item(if (m.pausedAt == null) stringResource(R.string.pause) else stringResource(R.string.resume), sub = if (m.pausedAt == null) stringResource(R.string.no_reminders_until_you_resume_it) else null, icon = R.drawable.ic_clock, onClick = { vm.save(m.copy(pausedAt = if (m.pausedAt == null) now else null)) }); Hairline(58.dp); Item(stringResource(R.string.finish), sub = stringResource(R.string.keeps_the_history), icon = R.drawable.ic_check, onClick = { end = true }) } else Item(stringResource(R.string.start_again), icon = R.drawable.ic_refresh, onClick = { vm.save(m.copy(endedAt = null, pausedAt = null, plan = m.plan.copy(endDay = null))) }); Hairline(58.dp); Item(stringResource(R.string.delete), sub = stringResource(R.string.removes_the_history_too), icon = R.drawable.ic_trash, tint = cs.error, onClick = { delete = true }) } }
    }
    if (refill && m != null) { var n by remember { mutableStateOf<Double?>(null) }; Sheet(stringResource(R.string.refilled), { refill = false }) { NumberField(stringResource(R.string.how_many_were_added), n) { n = it }; PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = (n ?: 0.0) > 0) { vm.save(m.copy(stock = (m.stock ?: 0.0) + n!!)); refill = false } } }
    if (end && m != null) Ask(stringResource(R.string.finish_this_medicine), stringResource(R.string.reminders_stop_only_do_this_when_the_course), stringResource(R.string.finish), dismiss = { end = false }) { vm.save(m.copy(endedAt = now)) }
    if (delete && m != null) Ask(stringResource(R.string.delete_this_medicine), stringResource(R.string.its_history_is_deleted_too_to_keep_the_histo), stringResource(R.string.delete), true, { delete = false }) { vm.delete(m, nav::back) }
}

private enum class Rhythm { DAILY, WEEKDAYS, INTERVAL, NEEDED }

@Composable
fun MedicineEditScreen(r: MedicineEdit, vm: MedsVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val docs by vm.documents.collectAsStateWithLifecycle(); val doctors by vm.doctors.collectAsStateWithLifecycle(); val today = LocalDate.now().toEpochDay(); val old = s?.all?.firstOrNull { it.id == r.id }
    var ready by rememberSaveable { mutableStateOf(r.id == null) }; var who by rememberSaveable { mutableStateOf<String?>(null) }; var name by rememberSaveable { mutableStateOf(r.name) }; var strength by rememberSaveable { mutableStateOf(r.strength) }; var reason by rememberSaveable { mutableStateOf("") }; var instructions by rememberSaveable { mutableStateOf("") }; var food by rememberSaveable { mutableStateOf(r.food.lowercase().let { f -> when { "before" in f || "empty" in f || f == "ac" -> Food.BEFORE; "after" in f || f == "pc" -> Food.AFTER; "with" in f -> Food.WITH; else -> Food.ANY } }) }
    var rhythm by rememberSaveable { mutableStateOf(if (RxPlan.needed(r.pattern)) Rhythm.NEEDED else Rhythm.DAILY) }; var times by remember { mutableStateOf(RxPlan.times(r.pattern).ifEmpty { listOf(DoseTime(8 * 60)) }) }; var days by rememberSaveable { mutableIntStateOf(0) }; var every by rememberSaveable { mutableIntStateOf(2) }; var start by rememberSaveable { mutableStateOf<Long?>(today) }; var end by rememberSaveable { mutableStateOf<Long?>(RxPlan.days(r.duration)?.let { today + it - 1 }) }; var doctor by rememberSaveable { mutableStateOf("") }; var doc by rememberSaveable { mutableStateOf(r.document) }; var remind by rememberSaveable { mutableStateOf(true) }; var stock by rememberSaveable { mutableStateOf<Double?>(null) }; var refill by rememberSaveable { mutableStateOf<Double?>(5.0) }
    LaunchedEffect(s?.audience) { if (who == null) who = docs?.firstOrNull { it.id == r.document }?.profileId ?: s?.audience?.selected?.id ?: s?.audience?.visible?.singleOrNull()?.id }
    LaunchedEffect(old?.id) { if (!ready && old != null) { who = old.profileId; name = old.name; strength = old.strength; reason = old.reason; instructions = old.instructions; food = old.food; times = old.plan.times.ifEmpty { listOf(DoseTime(480)) }; days = old.plan.weekdays; every = old.plan.everyDays.coerceAtLeast(2); rhythm = if (old.asNeeded) Rhythm.NEEDED else if (days != 0) Rhythm.WEEKDAYS else if (old.plan.everyDays > 1) Rhythm.INTERVAL else Rhythm.DAILY; start = old.plan.startDay; end = old.plan.endDay; doctor = old.doctorName; doc = old.documentId; remind = old.reminders; stock = old.stock; refill = old.refillDays.toDouble(); ready = true } }
    val order = end != null && start != null && end!! < start!!; val ok = who != null && name.isNotBlank() && start != null && !order && (rhythm == Rhythm.NEEDED || times.isNotEmpty()) && (rhythm != Rhythm.WEEKDAYS || days != 0)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { nav.back() }
    fun save() { val plan = DosePlan(start!!, end, if (rhythm == Rhythm.NEEDED) emptyList() else times.distinctBy { it.minute }.sortedBy { it.minute }, if (rhythm == Rhythm.INTERVAL) every else 1, if (rhythm == Rhythm.WEEKDAYS) days else 0)
        val m = (old ?: Medication(profileId = who!!, name = "", plan = plan)).copy(profileId = who!!, name = name.trim(), strength = strength.trim(), reason = reason.trim(), instructions = instructions.trim(), food = food, plan = plan, asNeeded = rhythm == Rhythm.NEEDED, longTerm = end == null, doctorName = doctor.trim(), doctorId = doctors.orEmpty().firstOrNull { it.name.equals(doctor.trim(), true) }?.id, documentId = doc, reminders = remind, stock = stock, refillDays = (refill ?: 5.0).toInt())
        vm.save(m) { if (remind && rhythm != Rhythm.NEEDED && !vm.notifications()) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else nav.back() } }
    Screen(if (r.id == null) stringResource(R.string.add_a_medicine) else stringResource(R.string.edit_medicine), nav::back, sub = stringResource(R.string.copy_it_from_the_prescription_exactly_as_wri), spacing = 14.dp, bottom = { PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), R.drawable.ic_check, enabled = ok) { save() } }) {
        if (s == null || !ready) { items(4) { Skeleton(height = 60.dp) }; return@Screen }
        if (r.name.isNotBlank()) item("rx") { Note(listOf(r.name, r.strength, r.pattern, r.food, r.duration).filter(String::isNotBlank).joinToString(" · ") + "\n" + stringResource(R.string.the_ai_read_this_from_the_prescription_compa), icon = R.drawable.ic_spark, warm = true) }
        item("who") { WhoPicker(s.audience.visible, who, label = stringResource(R.string.who_takes_it)) { who = it } }
        item("n") { Field(name, { name = it }, stringResource(R.string.name), max = 80) }; item("s") { Field(strength, { strength = it }, stringResource(R.string.strength), hint = stringResource(R.string.n500_mg_5_ml_1_drop), max = 40) }
        item("r") { Column { Label(stringResource(R.string.how_often)); ChoiceFlow { Rhythm.entries.forEach { k -> Choice(when (k) { Rhythm.DAILY -> stringResource(R.string.every_day); Rhythm.WEEKDAYS -> stringResource(R.string.certain_weekdays); Rhythm.INTERVAL -> stringResource(R.string.every_few_days); Rhythm.NEEDED -> stringResource(R.string.only_when_needed) }, rhythm == k) { rhythm = k } } } } }
        if (rhythm == Rhythm.WEEKDAYS) item("wd") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { (0..6).forEach { i -> val on = days and (1 shl i) != 0; val full = java.time.DayOfWeek.of(i + 1).getDisplayName(java.time.format.TextStyle.FULL, Format.locale(c)); Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) cs.primary else cs.surfaceContainer).clickable { days = days xor (1 shl i) }.semantics { contentDescription = full }, Alignment.Center) { Text(java.time.DayOfWeek.of(i + 1).getDisplayName(java.time.format.TextStyle.NARROW, Format.locale(c)), color = if (on) cs.onPrimary else cs.onSurface, style = ty.titleSmall) } } } }
        if (rhythm == Rhythm.INTERVAL) item("ev") { Stepper(stringResource(R.string.every), every, 2..60, { pluralStringResource(R.plurals.days, it, it) }) { every = it } }
        if (rhythm != Rhythm.NEEDED) item("t") { Column { Label(stringResource(R.string.at_what_times)); Times(times) { times = it } } }
        item("f") { Column { Label(stringResource(R.string.food)); ChoiceFlow { Food.entries.forEach { k -> Choice(text(k.res), food == k) { food = k } } } } }
        item("d") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { DateField(stringResource(R.string.from), start, { start = it }, Modifier.weight(1f), optional = false); DateField(stringResource(R.string.until_optional), end, { end = it }, Modifier.weight(1f)) } }
        if (order) item("do") { Text(stringResource(R.string.the_end_is_before_the_start), color = cs.error, style = ty.bodySmall) }
        item("st") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { NumberField(stringResource(R.string.in_stock_optional), stock, Modifier.weight(1f)) { stock = it }; if (stock != null) NumberField(stringResource(R.string.warn_days_before), refill, Modifier.weight(1f)) { refill = it } } }
        if (rhythm != Rhythm.NEEDED) item("rem") { Group { SwitchItem(stringResource(R.string.remind_me), stringResource(R.string.at_each_of_these_times), R.drawable.ic_bell, remind) { remind = it } } }
        item("w") { Field(reason, { reason = it }, stringResource(R.string.what_is_it_for_optional), max = 120) }; item("in") { Field(instructions, { instructions = it }, stringResource(R.string.instructions_optional), lines = 2, max = 500) }
        item("dr") { Field(doctor, { doctor = it }, stringResource(R.string.prescribed_by_optional), max = 80) }; if (!docs.isNullOrEmpty()) item("doc") { DocumentPicker(stringResource(R.string.prescription), docs!!.filter { it.profileId == who }, doc) { doc = it } }
    }
}
/** Preset times of day, and any other time from the clock. */
@Composable private fun Times(times: List<DoseTime>, set: (List<DoseTime>) -> Unit) { val c = LocalContext.current; var pick by remember { mutableStateOf<DoseTime?>(null) }; var add by remember { mutableStateOf(false) }
    Group { times.sortedBy { it.minute }.forEachIndexed { i, t -> if (i > 0) Hairline(); Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable { pick = t }.padding(horizontal = 12.dp), Alignment.Center) { Text(Format.time(c, t.minute), style = ty.titleLarge.digits, color = cs.primary) }; Spacer(Modifier.weight(1f))
        RoundButton(R.drawable.ic_minus, stringResource(R.string.less), enabled = t.amount > 0.5) { set(times - t + t.copy(amount = t.amount - 0.5)) }; Text(Format.number(t.amount), Modifier.widthIn(min = 30.dp), style = ty.titleMedium.digits, textAlign = androidx.compose.ui.text.style.TextAlign.Center); RoundButton(R.drawable.ic_plus, stringResource(R.string.more), enabled = t.amount < 20) { set(times - t + t.copy(amount = t.amount + 0.5)) }
        RoundButton(R.drawable.ic_x, stringResource(R.string.remove_this_time), tint = cs.outline, enabled = times.size > 1) { set(times - t) } } }; Hairline(); Item(stringResource(R.string.add_another_time), icon = R.drawable.ic_plus, onClick = { add = true }, trailing = {}) }
    pick?.let { t -> TimeDialog(t.minute, { pick = null }) { m -> set((times - t).filter { it.minute != m } + t.copy(minute = m)) } }; if (add) TimeDialog(((times.maxOfOrNull { it.minute } ?: 480) + 720) % 1440, { add = false }) { m -> if (times.none { it.minute == m }) set(times + DoseTime(m)) } }
@Composable fun Stepper(label: String, value: Int, range: IntRange, name: @Composable (Int) -> String, set: (Int) -> Unit) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainer).padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f), style = ty.bodyLarge); RoundButton(R.drawable.ic_minus, stringResource(R.string.less), enabled = value > range.first) { set(value - 1) }; Text(name(value), style = ty.titleMedium.digits); RoundButton(R.drawable.ic_plus, stringResource(R.string.more), enabled = value < range.last) { set(value + 1) } }
