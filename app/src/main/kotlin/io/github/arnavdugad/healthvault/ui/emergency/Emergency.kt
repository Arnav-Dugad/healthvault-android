package io.github.arnavdugad.healthvault.ui.emergency

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.export.Exporter
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.visits.dial
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

data class CardState(val audience: Audience, val who: Profile?, val card: EmergencyCard?, val facts: List<Fact>, val meds: List<Medication>, val contacts: List<EmergencyContact>, val lines: List<Pair<String, String>>)

@HiltViewModel
class EmergencyVm @Inject constructor(private val people: People, care: CareDao, private val exporter: Exporter, private val share: Share, messages: Messages) : Vm(messages) {
    private val who = MutableStateFlow<String?>(null)
    val state = combine(who, people.now) { w, a -> a to (a[w] ?: a.selected ?: a.visible.firstOrNull()) }.flatMapLatest { (a, p) -> if (p == null) flowOf(CardState(a, null, null, emptyList(), emptyList(), emptyList(), emptyList())) else combine(people.emergency(p.id), people.facts, care.medications(listOf(p.id)), people.contacts) { c, f, m, x -> CardState(a, p, c, f.filter { it.profileId == p.id && it.kind != FactKind.SURGERY }, m.filter { it.running }, x.filter { it.profileId == p.id }, if (c == null) emptyList() else exporter.cardLines(p, c)) } }.keep()
    fun choose(id: String?) { if (id != null) who.value = id }
    fun save(c: EmergencyCard) = act { people.save(c) }
    fun qr(l: List<Pair<String, String>>) = exporter.qr(l, 640)
    fun image(c: android.content.Context, l: List<Pair<String, String>>, qr: Boolean) = act { share.send(c, exporter.cardImage(l, qr)) }
    fun pdf(c: android.content.Context, l: List<Pair<String, String>>, qr: Boolean) = act { share.send(c, exporter.cardPdf(l, qr)) }
}

/** What a stranger may read in an emergency. Nothing is on it that was not ticked here. */
@Composable
fun EmergencyScreen(r: Emergency, vm: EmergencyVm = hiltViewModel()) {
    LaunchedEffect(r.who) { vm.choose(r.who) }; val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; var edit by rememberSaveable { mutableStateOf(false) }; var out by remember { mutableStateOf<String?>(null) }; val p = s?.who; val card = s?.card
    Screen(stringResource(R.string.emergency_card), { if (edit) edit = false else nav.back() }, actions = { if (card != null && !edit) RoundButton(R.drawable.ic_edit, stringResource(R.string.edit)) { edit = true } }, bottom = if (edit) ({ PrimaryButton(stringResource(R.string.done), Modifier.fillMaxWidth()) { edit = false } }) else null) {
        if (s == null) { item { Skeleton(height = 260.dp) }; return@Screen }; if (p == null) { item { Empty(R.drawable.ic_emergency, stringResource(R.string.no_person_to_show), stringResource(R.string.add_a_person_or_open_a_hidden_one_first)) }; return@Screen }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, p, Modifier.bleed(20.dp), everyone = false) { edit = false; vm.choose(it?.id) } }
        if (card == null) { item("intro") { Panel(Modifier.fillMaxWidth()) { Icon(R.drawable.ic_shield_half, tint = cs.primary, size = 34.dp); Text(stringResource(R.string.before_you_make_a_card), Modifier.padding(top = 12.dp), style = ty.headlineSmall)
            listOf(stringResource(R.string.it_is_made_to_be_read_by_strangers_helpers_a), stringResource(R.string.the_qr_code_holds_the_text_itself_anyone_who), stringResource(R.string.once_printed_or_shared_a_card_cannot_be_take), stringResource(R.string.nothing_is_chosen_in_advance_you_tick_every)).forEach { t -> Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { Icon(R.drawable.ic_info, tint = cs.outline, size = 18.dp); Text(t, style = ty.bodyMedium) } }
            PrimaryButton(stringResource(R.string.make_a_card_for, p.name), Modifier.fillMaxWidth().padding(top = 18.dp)) { vm.save(EmergencyCard(p.id)); edit = true } } }; return@Screen }
        item("card") { Face(s.lines, card.instructions.isNotBlank()) }
        if (edit) {
            @Composable fun tick(t: String, sub: String?, on: Boolean, f: (Boolean) -> Unit) = SwitchItem(t, sub, on = on, change = f)
            item("b") { Group { tick(stringResource(R.string.name), p.name, card.showName) { vm.save(card.copy(showName = it)) }; if (p.birthDay != null) { Hairline(); tick(stringResource(R.string.date_of_birth), Format.date(p.birthDay), card.showBirth) { vm.save(card.copy(showBirth = it)) } }; if (p.bloodGroup != null) { Hairline(); tick(stringResource(R.string.blood_group), p.bloodGroup, card.showBlood) { vm.save(card.copy(showBlood = it)) } } } }
            fun List<String>.flip(id: String) = if (id in this) this - id else this + id
            if (s.facts.isNotEmpty()) { item("ft") { SectionTitle(stringResource(R.string.allergies_and_conditions)) }; item("f") { Group { s.facts.forEachIndexed { i, f -> if (i > 0) Hairline(); tick(f.title, text(f.kind.res), f.id in card.factIds) { vm.save(card.copy(factIds = card.factIds.flip(f.id))) } } } } }
            if (s.meds.isNotEmpty()) { item("mt") { SectionTitle(stringResource(R.string.medicines)) }; item("m") { Group { s.meds.forEachIndexed { i, m -> if (i > 0) Hairline(); tick("${m.name} ${m.strength}".trim(), null, m.id in card.medicationIds) { vm.save(card.copy(medicationIds = card.medicationIds.flip(m.id))) } } } } }
            if (s.contacts.isNotEmpty()) { item("ct") { SectionTitle(stringResource(R.string.contacts)) }; item("c") { Group { s.contacts.forEachIndexed { i, x -> if (i > 0) Hairline(); tick(x.name, listOf(x.relation, x.phone).filter(String::isNotBlank).joinToString(" · "), x.id in card.contactIds) { vm.save(card.copy(contactIds = card.contactIds.flip(x.id))) } } } } }
            item("add") { Group { Item(stringResource(R.string.add_allergies_conditions_or_contacts), sub = stringResource(R.string.they_are_kept_with_the_person), icon = R.drawable.ic_plus, onClick = { nav.go(PersonView(p.id)) }) } }
            item("in") { var t by remember(p.id) { mutableStateOf(card.instructions) }; var b by remember(p.id) { mutableStateOf(card.instructionsBy) }; Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { SectionTitle(stringResource(R.string.instructions_from_a_doctor)); Field(t, { t = it; vm.save(card.copy(instructions = it)) }, stringResource(R.string.exactly_as_the_doctor_wrote_them), lines = 3, max = 400); if (t.isNotBlank()) Field(b, { b = it; vm.save(card.copy(instructionsBy = it)) }, stringResource(R.string.name_of_the_doctor), max = 80) } }
        } else {
            item("share") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { PrimaryButton(stringResource(R.string.picture), Modifier.weight(1f), R.drawable.ic_photo, enabled = s.lines.isNotEmpty()) { out = "png" }; PrimaryButton(stringResource(R.string.pdf), Modifier.weight(1f), R.drawable.ic_file_pdf, enabled = s.lines.isNotEmpty()) { out = "pdf" } } }
            val calls = s.contacts.filter { it.id in card.contactIds }; if (calls.isNotEmpty()) item("call") { Group { calls.forEachIndexed { i, x -> if (i > 0) Hairline(58.dp); Item(stringResource(R.string.call, x.name), sub = x.phone, icon = R.drawable.ic_phone, onClick = { dial(c, x.phone) }) } } }
            item("tip") { Note(stringResource(R.string.tip_save_the_picture_as_the_phones_lock_scre)) }
        }
    }
    out?.let { k -> ShareWarning(stringResource(R.string.the_emergency_card), { out = null }) { if (k == "png") vm.image(c, s!!.lines, true) else vm.pdf(c, s!!.lines, true) } }
}

@Composable private fun Face(lines: List<Pair<String, String>>, doctor: Boolean) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFFFFFFFF))) {
    Row(Modifier.fillMaxWidth().background(Color(0xFFB3261E)).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_emergency, tint = Color.White); Text(stringResource(R.string.in_case_of_emergency), Modifier.padding(start = 12.dp), Color.White, style = ty.titleLarge) }
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
        if (lines.isEmpty()) Text(stringResource(R.string.nothing_is_on_the_card_yet), color = Color(0xFF50615D)); lines.forEach { (k, v) -> Column { Text(k, style = ty.labelMedium, color = Color(0xFF50615D)); Text(v, style = ty.titleMedium.digits, color = Color(0xFF13201E)) } }
        val qr = rememberQr(lines); if (qr != null) { Image(qr.asImageBitmap(), stringResource(R.string.qr_code_with_the_text_of_this_card), Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).size(190.dp), filterQuality = FilterQuality.None); Text(stringResource(R.string.scan_to_read_this_card), Modifier.align(Alignment.CenterHorizontally), Color(0xFF50615D), style = ty.labelMedium) } else if (lines.isNotEmpty()) Text(stringResource(R.string.too_much_text_for_a_qr_code), color = Color(0xFF50615D), style = ty.bodySmall)
    }
}
@Composable private fun rememberQr(lines: List<Pair<String, String>>, vm: EmergencyVm = hiltViewModel()) = remember(lines) { if (lines.isEmpty()) null else vm.qr(lines) }
