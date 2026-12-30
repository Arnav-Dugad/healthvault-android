package io.github.arnavdugad.healthvault.ui.vaccines

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import io.github.arnavdugad.healthvault.ui.meds.Stepper
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import javax.inject.Inject

data class VaccinesState(val audience: Audience, val list: List<Vaccination>, val documents: List<Document>)

@HiltViewModel
class VaccinesVm @Inject constructor(private val care: Care, private val people: People, documents: Documents, messages: Messages) : Vm(messages) {
    val state = combine(people.now, care.vaccinations, documents.all, ::VaccinesState).keep()
    fun choose(p: Profile?) = act { people.select(p?.id) }
    fun save(v: List<Vaccination>) = act { v.forEach { care.save(it) } }
    fun delete(v: Vaccination) = act { care.delete(v); messages.undo({ it.getString(R.string.vaccination_deleted) }) { act { care.save(v) } } }
}

@Composable
fun VaccinesScreen(vm: VaccinesVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val g = gutter; var add by remember { mutableStateOf(false) }; var edit by remember { mutableStateOf<Vaccination?>(null) }; var series by remember { mutableStateOf(false) }; val today = LocalDate.now().toEpochDay()
    Screen(stringResource(R.string.vaccinations), nav::back, actions = { RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_vaccination)) { add = true } }) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g)) { vm.choose(it) } }
        if (s.list.isEmpty()) item("e") { Empty(R.drawable.ic_vaccine, stringResource(R.string.no_vaccinations_yet), stringResource(R.string.write_down_doses_that_were_given_and_dates_a), action = stringResource(R.string.add_a_vaccination)) { add = true } }
        val by = s.audience.visible.associateBy { it.id }.takeIf { s.audience.shown.size > 1 }.orEmpty(); val due = s.list.filter { it.day == null }.sortedBy { it.dueDay ?: Long.MAX_VALUE }; val given = s.list.filter { it.day != null }
        @Composable fun dose(v: Vaccination) = if (v.totalDoses != null) stringResource(R.string.dose_of, "${v.dose}", "${v.totalDoses}") else stringResource(R.string.dose, "${v.dose}")
        if (due.isNotEmpty()) { item("dt") { SectionTitle(stringResource(R.string.planned)) }; item("d") { Group { due.forEachIndexed { i, v -> if (i > 0) Hairline(58.dp); val late = v.dueDay != null && v.dueDay < today
            Item(v.vaccine, sub = listOfNotNull(by[v.profileId]?.name, dose(v), v.dueDay?.let { (if (late) stringResource(R.string.was_due, Format.inDays(c, LocalDate.ofEpochDay(it))) else stringResource(R.string.due, Format.inDays(c, LocalDate.ofEpochDay(it)))) }, v.scheduledBy.ifBlank { null }?.let { stringResource(R.string.set_by, it) }).joinToString(" · "), icon = R.drawable.ic_calendar_due, tint = if (late) cs.tertiary else cs.primary, onClick = { edit = v }, trailing = { SoftButton(stringResource(R.string.given)) { edit = v.copy(day = today) } }) } } } }
        if (given.isNotEmpty()) { item("gt") { SectionTitle(stringResource(R.string.given)) }; given.groupBy { it.vaccine.trim().lowercase() }.values.forEach { l -> item(l[0].id) { Group { l.sortedByDescending { it.day }.forEachIndexed { i, v -> if (i > 0) Hairline(58.dp); Item(v.vaccine, sub = listOfNotNull(by[v.profileId]?.name, dose(v), Format.date(v.day!!), v.place.ifBlank { null }, v.batch.ifBlank { null }?.let { stringResource(R.string.batch, it) }, if (v.travel) stringResource(R.string.travel) else null).joinToString(" · "), icon = R.drawable.ic_vaccine, onClick = { edit = v }) } } } } }
        item("plan") { Group { Item(stringResource(R.string.enter_a_schedule_from_a_doctor), sub = stringResource(R.string.several_doses_of_one_vaccine_at_once), icon = R.drawable.ic_checklist, onClick = { series = true }) } }
        item("note") { Note(stringResource(R.string.healthvault_does_not_suggest_vaccines_or_dat)) }
    }
    val people = s?.audience?.visible.orEmpty(); val me = s?.audience?.selected?.id ?: people.singleOrNull()?.id
    if (add) VaccineSheet(null, people, me, s?.documents.orEmpty(), { add = false }, { vm.save(listOf(it)) }, {}); edit?.let { v -> VaccineSheet(v, people, v.profileId, s?.documents.orEmpty(), { edit = null }, { vm.save(listOf(it)) }, { vm.delete(v) }) }
    if (series) SeriesSheet(people, me, { series = false }, vm::save)
}

@Composable private fun VaccineSheet(old: Vaccination?, people: List<Profile>, me: String?, docs: List<Document>, close: () -> Unit, save: (Vaccination) -> Unit, delete: () -> Unit) {
    val o = old ?: Vaccination(profileId = me.orEmpty(), vaccine = ""); var who by remember { mutableStateOf(me) }; var name by remember { mutableStateOf(o.vaccine) }; var n by remember { mutableIntStateOf(o.dose) }; var given by remember { mutableStateOf(old == null || o.day != null) }; var day by remember { mutableStateOf(o.day) }; var due by remember { mutableStateOf(o.dueDay) }; var place by remember { mutableStateOf(o.place) }; var batch by remember { mutableStateOf(o.batch) }; var by by remember { mutableStateOf(o.scheduledBy) }; var travel by remember { mutableStateOf(o.travel) }; var doc by remember { mutableStateOf(o.documentId) }; var total by remember { mutableStateOf(o.totalDoses) }
    Sheet(if (old == null) stringResource(R.string.add_a_vaccination) else stringResource(R.string.vaccination), close) { WhoPicker(people, who) { who = it }; Field(name, { name = it }, stringResource(R.string.vaccine), max = 80); Segments(listOf(true, false), given, { if (it) stringResource(R.string.was_given) else stringResource(R.string.is_planned) }) { given = it }
        if (given) DateField(stringResource(R.string.given_on), day, { day = it }, optional = false, future = false) else { DateField(stringResource(R.string.due_on), due, { due = it }, optional = false); Field(by, { by = it }, stringResource(R.string.set_by_doctor_or_clinic), max = 80) }
        Stepper(stringResource(R.string.dose_da7f), n, 1..12, { "$it" }) { n = it }; Stepper(stringResource(R.string.doses_in_total), total ?: 0, 0..12, { if (it == 0) stringResource(R.string.not_set) else "$it" }) { total = it.takeIf { x -> x > 0 } }
        if (given) { Field(place, { place = it }, stringResource(R.string.where), max = 120); Field(batch, { batch = it }, stringResource(R.string.batch_number), max = 40) }; Group { SwitchItem(stringResource(R.string.for_travel), on = travel) { travel = it } }; if (docs.any { it.profileId == who }) DocumentPicker(stringResource(R.string.certificate), docs.filter { it.profileId == who }, doc) { doc = it }
        PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = who != null && name.isNotBlank() && (if (given) day != null else due != null)) { save(o.copy(profileId = who!!, vaccine = name.trim(), dose = n, totalDoses = total, day = if (given) day else null, dueDay = due, place = place.trim(), batch = batch.trim(), scheduledBy = by.trim(), travel = travel, documentId = doc)); close() }
        if (old != null) SoftButton(stringResource(R.string.delete), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { delete(); close() } }
}
@Composable private fun SeriesSheet(people: List<Profile>, me: String?, close: () -> Unit, save: (List<Vaccination>) -> Unit) { var who by remember { mutableStateOf(me) }; var name by remember { mutableStateOf("") }; var by by remember { mutableStateOf("") }; var days by remember { mutableStateOf(listOf<Long?>(null, null)) }
    Sheet(stringResource(R.string.enter_a_schedule_from_a_doctor), close) { WhoPicker(people, who) { who = it }; Field(name, { name = it }, stringResource(R.string.vaccine), max = 80); Field(by, { by = it }, stringResource(R.string.set_by_doctor_or_clinic), max = 80); days.forEachIndexed { i, d -> DateField(stringResource(R.string.dose, "${i + 1}"), d, { v -> days = days.toMutableList().also { it[i] = v } }) }
        if (days.size < 8) SoftButton(stringResource(R.string.one_more_dose), icon = R.drawable.ic_plus) { days = days + null }; val set = days.filterNotNull(); PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = who != null && name.isNotBlank() && by.isNotBlank() && set.isNotEmpty()) { save(set.mapIndexed { i, d -> Vaccination(profileId = who!!, vaccine = name.trim(), dose = i + 1, totalDoses = set.size, dueDay = d, scheduledBy = by.trim()) }); close() } } }
