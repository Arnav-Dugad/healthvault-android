package io.github.arnavdugad.healthvault.ui.family

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Job
import io.github.arnavdugad.healthvault.ui.assistant.MindPanel
import io.github.arnavdugad.healthvault.ai.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.core.lab.Sex
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.labs.shown
import io.github.arnavdugad.healthvault.ui.labs.title
import io.github.arnavdugad.healthvault.ui.lock.NewPin
import io.github.arnavdugad.healthvault.ui.lock.PIN_LENGTH
import io.github.arnavdugad.healthvault.ui.lock.PinScreen
import io.github.arnavdugad.healthvault.ui.records.Line
import io.github.arnavdugad.healthvault.ui.theme.meaning
import io.github.arnavdugad.healthvault.ui.visits.dial
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import javax.inject.Inject

data class FamilyState(val audience: Audience, val labs: List<LabResult>, val documents: List<Document>, val meds: List<Medication>, val visits: List<Appointment>, val facts: List<Fact>, val contacts: List<EmergencyContact>, val doctors: List<Doctor>, val measures: List<Measurement>)

@HiltViewModel
class FamilyVm @Inject constructor(@ApplicationContext private val context: android.content.Context, private val people: People, private val labs: LabDao, private val docs: DocumentDao, private val careDao: CareDao, private val eraser: PersonEraser, private val mind: Mind, private val lock: AppLock, messages: Messages) : Vm(messages) {
    private data class A(val a: Audience, val l: List<LabResult>, val d: List<Document>, val m: List<Medication>, val v: List<Appointment>)
    /** Everybody who is visible, whoever is selected at the moment. */
    val state = combine(people.now.flatMapLatest { a -> combine(labs.confirmed(a.visibleIds), docs.all(a.visibleIds), careDao.medications(a.visibleIds), careDao.appointments(a.visibleIds), labs.measurements(a.visibleIds)) { l, d, m, v, x -> A(a, l, d, m, v) to x } }, people.facts, people.contacts, careDao.doctors()) { (x, ms), f, c, dr -> FamilyState(x.a, x.l, x.d, x.m, x.v, f, c, dr, ms) }.keep()
    val on = mind.on.keep(); val live = MutableStateFlow<Pair<String, Reply>?>(null); private var writing: Job? = null
    /** Changes whenever something changes that an overview would mention. */
    fun key(s: FamilyState, id: String) = mind.key(s.labs.filter { it.profileId == id }) + "-" + listOf(s.meds.filter { it.profileId == id && it.running }.map { it.name + it.strength + it.plan }, s.facts.filter { it.profileId == id }.map { it.title + it.detail }, s.visits.filter { it.profileId == id && it.state == VisitState.PLANNED }.map { it.title + it.at }).hashCode().toString(16)
    fun overview(p: Profile, key: String) { writing?.cancel(); writing = act { try { mind.overview(p, key).collect { live.value = p.id to it } } finally { if (live.value?.second?.phase != Phase.DONE) live.value = null } } }
    fun select(p: Profile) = act { people.select(p.id) }
    suspend fun open(p: Profile, pin: String) = people.open(p, pin)
    fun hide(p: Profile) = people.close(p.id)
    fun save(p: Profile, photo: Uri?, then: () -> Unit) = act { val img = photo?.let { shrink(it) }; people.save(if (img != null) p.copy(photo = people.savePhoto(img)) else p); then() }
    fun setPin(p: Profile, pin: String?) = act { people.setPin(p, pin) }
    fun save(f: Fact) = act { people.save(f) }
    fun delete(f: Fact) = act { people.delete(f); messages.undo({ it.getString(R.string.deleted) }) { act { people.save(f) } } }
    fun save(c: EmergencyContact) = act { people.save(c) }
    fun delete(c: EmergencyContact) = act { people.delete(c); messages.undo({ it.getString(R.string.deleted) }) { act { people.save(c) } } }
    fun delete(p: Profile, then: () -> Unit) = act { then(); eraser.erase(p.id); messages.say { it.getString(R.string.and_all_records_were_deleted, p.name) } }
    fun leaving() { lock.expectReturn = true }
    private suspend fun shrink(u: Uri): ByteArray = withContext(Dispatchers.IO) { val b = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, u)) { d, i, _ -> d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE; val k = 512f / minOf(i.size.width, i.size.height); if (k < 1) d.setTargetSize((i.size.width * k).toInt(), (i.size.height * k).toInt()) }; val s = minOf(b.width, b.height); val sq = Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s); ByteArrayOutputStream().also { sq.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray() }
}

@Composable
fun FamilyScreen(vm: FamilyVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; var unlock by remember { mutableStateOf<Profile?>(null) }; val now = System.currentTimeMillis()
    Screen(stringResource(R.string.family), actions = { RoundButton(R.drawable.ic_user_plus, stringResource(R.string.add_a_person)) { nav.go(PersonEdit()) } }) {
        if (s == null) { items(3) { Skeleton(height = 150.dp) }; return@Screen }
        items(s.audience.everyone.size, { s.audience.everyone[it].id }) { i -> val p = s.audience.everyone[i]
            if (s.audience[p.id] == null) Panel(Modifier.fillMaxWidth(), onClick = { unlock = p }) { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(60.dp).clip(CircleShape).background(cs.surfaceContainerHighest), Alignment.Center) { Icon(R.drawable.ic_lock, tint = cs.onSurfaceVariant) }; Column(Modifier.weight(1f).padding(start = 16.dp)) { Text(p.name, style = ty.titleLarge); Text(stringResource(R.string.has_a_pin_of_their_own_tap_to_open), style = ty.bodySmall, color = cs.onSurfaceVariant) } } }
            else Panel(Modifier.fillMaxWidth(), onClick = { nav.go(PersonView(p.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) { Avatar(p, 60.dp); Column(Modifier.weight(1f).padding(start = 16.dp)) { Text(p.name, style = ty.titleLarge); Text(listOfNotNull(text(p.relation.res), p.birthDay?.let { Format.age(c, it) }, p.bloodGroup).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant) }; if (p.locked) RoundButton(R.drawable.ic_lock_open, stringResource(R.string.hide_again)) { vm.hide(p) } }
                val docs = s.documents.count { it.profileId == p.id }; val meds = s.meds.count { it.profileId == p.id && it.running }; val latest = s.labs.filter { it.profileId == p.id }.groupBy { it.seriesKey }.map { it.value.first() }; val next = s.visits.firstOrNull { it.profileId == p.id && it.state == VisitState.PLANNED && it.at > now }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp)) { Count(docs, pluralStringResource(R.plurals.records, docs, docs), Modifier.weight(1f)); Count(latest.size, pluralStringResource(R.plurals.tests, latest.size, latest.size), Modifier.weight(1f)); Count(meds, pluralStringResource(R.plurals.medicines, meds, meds), Modifier.weight(1f)) }
                val alert = s.facts.filter { it.profileId == p.id && it.kind == FactKind.ALLERGY }; if (alert.isNotEmpty()) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { Icon(R.drawable.ic_alert, tint = cs.tertiary, size = 18.dp); Text(stringResource(R.string.allergies_81f0, alert.joinToString { it.title }), style = ty.bodySmall, color = cs.tertiary) }
                if (next != null) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { Icon(R.drawable.ic_calendar, tint = cs.onSurfaceVariant, size = 18.dp); Text("${next.title}, ${Format.dateTime(c, next.at)}", style = ty.bodySmall, color = cs.onSurfaceVariant) }
            } }
        item("add") { SoftButton(stringResource(R.string.add_a_person), Modifier.fillMaxWidth(), R.drawable.ic_user_plus) { nav.go(PersonEdit()) } }
    }
    unlock?.let { p -> ProfilePin(p, vm, { unlock = null }) }
}
@Composable private fun Count(n: Int, label: String, modifier: Modifier) = Column(modifier) { Text("$n", style = ty.headlineSmall.digits); Text(label, style = ty.labelMedium, color = cs.onSurfaceVariant) }

@Composable private fun ProfilePin(p: Profile, vm: FamilyVm, close: () -> Unit) { var pin by remember { mutableStateOf("") }; var wrong by remember { mutableIntStateOf(0) }; val no = stringResource(R.string.that_pin_is_not_right)
    LaunchedEffect(pin) { if (pin.length == PIN_LENGTH) { if (vm.open(p, pin)) close() else { wrong++; pin = ""; if (wrong % 5 == 0) kotlinx.coroutines.delay(20_000) } } }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { Box(Modifier.fillMaxSize().background(cs.background)) { PinScreen(stringResource(R.string.pin_of, p.name), if (wrong > 0) no else null, pin, wrong, mark = false) { pin = it }; RoundButton(R.drawable.ic_x, stringResource(R.string.close), Modifier.safeDrawingPadding().padding(8.dp), onClick = close) } } }

/** One person: what matters first, then the way into everything that belongs to them. */
@Composable
fun PersonScreen(r: PersonView, vm: FamilyVm = hiltViewModel()) {
    val on by vm.on.collectAsStateWithLifecycle(); val live by vm.live.collectAsStateWithLifecycle()
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val p = s?.audience?.get(r.id); var fact by remember { mutableStateOf<Fact?>(null) }; var contact by remember { mutableStateOf<EmergencyContact?>(null) }
    Screen(p?.name ?: stringResource(R.string.person), nav::back, actions = { if (p != null) RoundButton(R.drawable.ic_edit, stringResource(R.string.edit)) { nav.go(PersonEdit(p.id)) } }, big = false) {
        if (s == null) { items(3) { Skeleton(height = 120.dp) }; return@Screen }; if (p == null) { item { Empty(R.drawable.ic_lock, stringResource(R.string.hidden), stringResource(R.string.open_this_person_from_the_family_screen_firs)) }; return@Screen }
        val bmi = s.measures.firstOrNull { it.profileId == p.id && it.kind == MeasureKind.WEIGHT }; val doctor = s.doctors.firstOrNull { it.id == p.primaryDoctorId }
        item("head") { Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { Avatar(p, 104.dp); Text(p.name, Modifier.padding(top = 14.dp), style = ty.headlineLarge); Text(listOfNotNull(text(p.relation.res), p.birthDay?.let { Format.age(c, it) }, p.sex?.let { text(it.res) }).joinToString(" · "), color = cs.onSurfaceVariant, style = ty.bodyMedium) } }
        item("go") { Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(10.dp)) { @Composable fun quick(i: Int, t: String, f: () -> Unit) = Panel(Modifier.weight(1f), onClick = f, padding = PaddingValues(vertical = 14.dp, horizontal = 6.dp)) { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Icon(i, tint = cs.primary); Text(t, Modifier.padding(top = 6.dp), style = ty.labelMedium, maxLines = 1) } }
            quick(R.drawable.ic_history, stringResource(R.string.timeline)) { nav.go(Timeline(p.id)) }; quick(R.drawable.ic_report, stringResource(R.string.pdf)) { nav.go(Summary(p.id)) }; quick(R.drawable.ic_compare, stringResource(R.string.compare)) { nav.go(Compare(p.id)) }; quick(R.drawable.ic_emergency, stringResource(R.string.card)) { nav.go(Emergency(p.id)) } } }
        val key = vm.key(s, p.id); val brief = p.brief; val reply = live?.takeIf { it.first == p.id }?.second
        if (on == true && (s.labs.any { it.profileId == p.id } || s.meds.any { it.profileId == p.id } || s.facts.any { it.profileId == p.id }) || brief != null) item("ai") { MindPanel(stringResource(R.string.overview), brief?.text.orEmpty(), reply, brief?.model.orEmpty(), nav, stale = brief?.key != key, again = if (on == true) ({ vm.overview(p, key) }) else null) }
        val latest = s.labs.filter { it.profileId == p.id }.groupBy { it.seriesKey }.map { it.value.first() }; val out = latest.filter { it.rangeStatus == RangeStatus.ABOVE || it.rangeStatus == RangeStatus.BELOW }
        if (latest.isNotEmpty()) { item("lt") { SectionTitle(stringResource(R.string.latest_results), action = stringResource(R.string.see_all)) { vm.select(p); nav.tab(Health) } }; item("l") { Group { Item(if (out.isEmpty()) stringResource(R.string.every_latest_result_is_within_its_labs_range) else pluralStringResource(R.plurals.latest_results_are_outside_their_labs_range, out.size, out.size), sub = pluralStringResource(R.plurals.tests_on_record, latest.size, latest.size), icon = R.drawable.ic_flask, onClick = { vm.select(p); nav.tab(Health) }); out.sortedByDescending { it.day }.take(4).forEach { l -> Hairline(); ResultRow(l, sub = Format.long(c, l.day), onClick = { nav.go(Test(p.id, l.seriesKey)) }) } } } }
        val ms = s.measures.filter { it.profileId == p.id }.groupBy { it.kind to it.name }.values.map { it.first() }; if (ms.isNotEmpty()) { item("mt") { SectionTitle(stringResource(R.string.measured_at_home)) }; item("m") { Group { ms.forEachIndexed { i, m -> if (i > 0) Hairline(58.dp); Item(m.title, sub = Format.dateTime(c, m.at), icon = m.kind.icon, onClick = { nav.go(Measures(p.id, m.kind.name, m.name)) }, trailing = { Value(m.shown, m.unit) }) } } } }
        FactKind.entries.forEach { k -> val l = s.facts.filter { it.profileId == p.id && it.kind == k }; item("f$k") { Column { SectionTitle(text(k.res), Modifier.padding(bottom = 8.dp), stringResource(R.string.add)) { fact = Fact(profileId = p.id, kind = k, title = "") }; if (l.isEmpty()) Text(stringResource(R.string.none_entered), color = cs.onSurfaceVariant, style = ty.bodyMedium) else Group { l.forEachIndexed { i, f -> if (i > 0) Hairline(); Item(f.title, sub = listOfNotNull(f.detail.ifBlank { null }, f.day?.let { Format.date(it) }, if (f.byClinician) stringResource(R.string.noted_by_a_doctor) else null).joinToString(" · "), onClick = { fact = f }, trailing = { if (f.critical) Tag(stringResource(R.string.important), icon = R.drawable.ic_alert, fg = cs.onTertiaryContainer, bg = cs.tertiaryContainer) }) } } } } }
        val meds = s.meds.filter { it.profileId == p.id && it.running }; item("medt") { SectionTitle(stringResource(R.string.current_medicines), action = stringResource(R.string.add)) { vm.select(p); nav.go(MedicineEdit()) } }; item("med") { if (meds.isEmpty()) Text(stringResource(R.string.none_at_the_moment), color = cs.onSurfaceVariant, style = ty.bodyMedium) else Group { meds.forEachIndexed { i, m -> if (i > 0) Hairline(58.dp); Item("${m.name} ${m.strength}".trim(), sub = Format.schedule(c, m), icon = R.drawable.ic_pill, onClick = { nav.go(MedicineView(m.id)) }) } } }
        val ct = s.contacts.filter { it.profileId == p.id }; item("ct") { Column { SectionTitle(stringResource(R.string.emergency_contacts), Modifier.padding(bottom = 8.dp), stringResource(R.string.add)) { contact = EmergencyContact(profileId = p.id, name = "", phone = "") }; if (ct.isEmpty()) Text(stringResource(R.string.none_entered), color = cs.onSurfaceVariant, style = ty.bodyMedium) else Group { ct.forEachIndexed { i, x -> if (i > 0) Hairline(58.dp); Item(x.name, sub = listOf(x.relation, x.phone).filter(String::isNotBlank).joinToString(" · "), icon = R.drawable.ic_user, onClick = { contact = x }, trailing = { RoundButton(R.drawable.ic_phone, stringResource(R.string.call, x.name), tint = cs.primary) { dial(c, x.phone) } }) } } } }
        item("dt") { Column { SectionTitle(stringResource(R.string.details), Modifier.padding(bottom = 8.dp)); Group { val rows = listOfNotNull(p.birthDay?.let { stringResource(R.string.date_of_birth) to Format.date(it) }, p.bloodGroup?.let { stringResource(R.string.blood_group) to it }, p.heightCm?.let { stringResource(R.string.height) to "${Format.number(it, 0)} cm" }, bmi?.let { stringResource(R.string.weight) to "${it.shown} ${it.unit}" }, p.abha?.let { stringResource(R.string.abha_number) to it }, doctor?.let { stringResource(R.string.family_doctor) to it.name }, stringResource(R.string.consent) to text(p.consent.res)); rows.forEachIndexed { i, (a, b) -> if (i > 0) Hairline(); Line(a, b) } } } }
        if (p.notes.isNotBlank()) item("n") { Note(p.notes, icon = R.drawable.ic_note) }
    }
    fact?.let { f -> FactSheet(f, s?.facts.orEmpty().any { it.id == f.id }, { fact = null }, vm) }; contact?.let { x -> ContactSheet(x, s?.contacts.orEmpty().any { it.id == x.id }, { contact = null }, vm) }
}
@Composable private fun FactSheet(o: Fact, exists: Boolean, close: () -> Unit, vm: FamilyVm) { var t by remember { mutableStateOf(o.title) }; var d by remember { mutableStateOf(o.detail) }; var day by remember { mutableStateOf(o.day) }; var crit by remember { mutableStateOf(o.critical) }; var clin by remember { mutableStateOf(o.byClinician) }
    Sheet(text(o.kind.res), close) { Field(t, { t = it }, when (o.kind) { FactKind.ALLERGY -> stringResource(R.string.allergic_to); FactKind.CONDITION -> stringResource(R.string.condition); FactKind.SURGERY -> stringResource(R.string.surgery) }, max = 100); Field(d, { d = it }, if (o.kind == FactKind.ALLERGY) stringResource(R.string.what_happens) else stringResource(R.string.details), lines = 2, max = 500); DateField(if (o.kind == FactKind.SURGERY) stringResource(R.string.date) else stringResource(R.string.since_optional), day, { day = it }, future = false); Group { SwitchItem(stringResource(R.string.noted_by_a_doctor_69ae), on = clin) { clin = it }; Hairline(); SwitchItem(stringResource(R.string.important_in_an_emergency), stringResource(R.string.listed_first_it_is_not_put_on_the_card_by_it), on = crit) { crit = it } }
        PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = t.isNotBlank()) { vm.save(o.copy(title = t.trim(), detail = d.trim(), day = day, critical = crit, byClinician = clin)); close() }; if (exists) SoftButton(stringResource(R.string.delete), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { vm.delete(o); close() } } }
@Composable private fun ContactSheet(o: EmergencyContact, exists: Boolean, close: () -> Unit, vm: FamilyVm) { var n by remember { mutableStateOf(o.name) }; var r by remember { mutableStateOf(o.relation) }; var ph by remember { mutableStateOf(o.phone) }
    Sheet(stringResource(R.string.emergency_contact), close) { Field(n, { n = it }, stringResource(R.string.name), max = 60); Field(r, { r = it }, stringResource(R.string.relation), max = 40); Field(ph, { ph = it }, stringResource(R.string.phone), type = KeyboardType.Phone, max = 20); PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = n.isNotBlank() && ph.count(Char::isDigit) >= 3) { vm.save(o.copy(name = n.trim(), relation = r.trim(), phone = ph.trim(), updatedAt = System.currentTimeMillis())); close() }; if (exists) SoftButton(stringResource(R.string.delete), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { vm.delete(o); close() } } }

private val bloodGroups = listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-")

@Composable
fun PersonEditScreen(r: PersonEdit, vm: FamilyVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val old = s?.audience?.get(r.id); var ready by rememberSaveable { mutableStateOf(r.id == null) }
    var name by rememberSaveable { mutableStateOf("") }; var rel by rememberSaveable { mutableStateOf<Relation?>(null) }; var birth by rememberSaveable { mutableStateOf<Long?>(null) }; var sex by rememberSaveable { mutableStateOf<Sex?>(null) }; var height by rememberSaveable { mutableStateOf<Double?>(null) }; var blood by rememberSaveable { mutableStateOf<String?>(null) }; var abha by rememberSaveable { mutableStateOf("") }; var notes by rememberSaveable { mutableStateOf("") }; var hue by rememberSaveable { mutableIntStateOf(-1) }; var consent by rememberSaveable { mutableStateOf<Consent?>(null) }; var doctor by rememberSaveable { mutableStateOf<String?>(null) }; var photo by rememberSaveable { mutableStateOf<Uri?>(null) }; var gone by rememberSaveable { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf(false) }; var pin by remember { mutableStateOf(false) }; val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) { photo = it; gone = false } }
    LaunchedEffect(old?.id) { if (!ready && old != null) { name = old.name; rel = old.relation; birth = old.birthDay; sex = old.sex; height = old.heightCm; blood = old.bloodGroup; abha = old.abha.orEmpty(); notes = old.notes; hue = old.hue; consent = old.consent; doctor = old.primaryDoctorId; ready = true } }
    LaunchedEffect(s != null) { if (r.id == null && hue < 0 && s != null) { val used = s.audience.everyone.map { it.hue }; hue = (0..7).minBy { h -> used.count { it == h } } } }
    val digits = abha.filter(Char::isDigit); val badAbha = digits.isNotEmpty() && digits.length != 14; val ok = name.isNotBlank() && !badAbha
    fun save() { val base = old ?: Profile(name = "", position = s?.audience?.everyone?.size ?: 0); val cons = consent ?: if (rel == Relation.SELF) Consent.SELF else Consent.NOT_RECORDED
        vm.save(base.copy(name = name.trim(), relation = rel ?: Relation.OTHER, birthDay = birth, sex = sex, heightCm = height, bloodGroup = blood, abha = digits.ifBlank { null }?.dashed(), notes = notes.trim(), hue = hue.coerceAtLeast(0), consent = cons, consentAt = if (cons != base.consent) System.currentTimeMillis() else base.consentAt, primaryDoctorId = doctor, photo = if (gone) null else base.photo), photo) { nav.back() } }
    if (pin && old != null) { NewPin(stringResource(R.string.a_pin_for, old.name), { pin = false }) { vm.setPin(old, it); pin = false }; return }
    Screen(if (r.id == null) stringResource(R.string.add_a_person) else stringResource(R.string.edit), nav::back, spacing = 14.dp, bottom = { PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), R.drawable.ic_check, enabled = ok && ready) { save() } }) {
        if (s == null || !ready) { items(4) { Skeleton(height = 60.dp) }; return@Screen }
        item("ph") { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { val fake = (old ?: Profile(name = name)).copy(name = name, hue = hue.coerceAtLeast(0), photo = if (gone || photo != null) null else old?.photo); Box(Modifier.clip(CircleShape).clickable { vm.leaving(); pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { if (photo != null) UriPhoto(photo!!, Modifier.size(104.dp)) else Avatar(fake, 104.dp) }; Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { SoftButton(if (photo != null || old?.photo != null && !gone) stringResource(R.string.change_photo) else stringResource(R.string.add_a_photo), icon = R.drawable.ic_photo) { vm.leaving(); pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }; if (photo != null || old?.photo != null && !gone) SoftButton(stringResource(R.string.remove)) { photo = null; gone = true } }
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(4.dp)) { meaning.people.forEachIndexed { i, (_, fg) -> val said = stringResource(R.string.colour, "${i + 1}"); Box(Modifier.size(40.dp).clip(CircleShape).clickable { hue = i }.semantics { contentDescription = said }, Alignment.Center) { Box(Modifier.size(if (hue == i) 32.dp else 24.dp).clip(CircleShape).background(fg), Alignment.Center) { if (hue == i) Icon(R.drawable.ic_check, tint = cs.surface, size = 18.dp) } } } } } }
        item("n") { Field(name, { name = it }, stringResource(R.string.name), max = 60, options = KeyboardOptions(capitalization = KeyboardCapitalization.Words)) }
        item("r") { Picker(stringResource(R.string.relation_to_me), Relation.entries, rel, { text(it.res) }) { rel = it } }; item("b") { DateField(stringResource(R.string.date_of_birth), birth, { birth = it }, future = false) }
        item("s") { Column { Label(stringResource(R.string.sex_used_only_to_pick_the_right_column_of_a)); ChoiceFlow { Sex.entries.forEach { x -> Choice(text(x.res), sex == x) { sex = if (sex == x) null else x } } } } }
        item("bg") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { Picker(stringResource(R.string.blood_group), bloodGroups, blood, { it }, Modifier.weight(1f), none = stringResource(R.string.unknown)) { blood = it }; NumberField(stringResource(R.string.height), height, Modifier.weight(1f), "cm") { height = it } } }
        item("ab") { Field(abha, { abha = it }, stringResource(R.string.abha_number_optional), hint = "00-0000-0000-0000", type = KeyboardType.Number, max = 20, error = if (badAbha && digits.length > 14) stringResource(R.string.an_abha_number_has_14_digits) else null) }
        if (s.doctors.isNotEmpty()) item("d") { Picker(stringResource(R.string.family_doctor), s.doctors, s.doctors.firstOrNull { it.id == doctor }, { it.name }, none = stringResource(R.string.none)) { doctor = it?.id } }
        item("no") { Field(notes, { notes = it }, stringResource(R.string.notes), lines = 3, max = 2000) }
        if (rel != Relation.SELF) item("co") { Column { Label(stringResource(R.string.are_you_allowed_to_keep_these_records)); ChoiceFlow { listOf(Consent.GUARDIAN, Consent.GIVEN, Consent.NOT_RECORDED).forEach { x -> Choice(text(x.res), consent == x || consent == null && x == Consent.NOT_RECORDED) { consent = x } } }; Text(stringResource(R.string.adults_decide_about_their_own_health_records), Modifier.padding(top = 8.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
        if (old != null) item("x") { Group { SwitchItem(stringResource(R.string.a_pin_of_their_own), stringResource(R.string.hides_this_person_everywhere_until_the_pin_i), R.drawable.ic_lock, old.locked) { if (it) pin = true else vm.setPin(old, null) }; if (s.audience.everyone.size > 1) { Hairline(58.dp); Item(stringResource(R.string.delete_8d6f, old.name), sub = stringResource(R.string.with_all_records_results_and_files), icon = R.drawable.ic_trash, tint = cs.error, onClick = { delete = true }) } } }
    }
    if (delete && old != null) Ask(stringResource(R.string.delete_2b61, old.name), stringResource(R.string.every_document_result_medicine_appointment_a), stringResource(R.string.continue_2e02), true, { delete = false }) { sure = true }
    if (sure && old != null) Ask(stringResource(R.string.are_you_sure), stringResource(R.string.this_is_the_last_step_all_records_of_will_be, old.name), stringResource(R.string.delete_for_good), true, { sure = false }) { vm.delete(old) { nav.home(); nav.tab(Family) } }
}
private fun String.dashed() = "${take(2)}-${substring(2, 6)}-${substring(6, 10)}-${substring(10)}"
@Composable private fun UriPhoto(u: Uri, modifier: Modifier) { val c = LocalContext.current; val b by produceState<Bitmap?>(null, u) { value = withContext(Dispatchers.IO) { runCatching { android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(c.contentResolver, u)) { d, i, _ -> val k = 400f / minOf(i.size.width, i.size.height); if (k < 1) d.setTargetSize((i.size.width * k).toInt(), (i.size.height * k).toInt()) } }.getOrNull() } }; Box(modifier.clip(CircleShape).background(cs.surfaceContainerHigh)) { b?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } } }
