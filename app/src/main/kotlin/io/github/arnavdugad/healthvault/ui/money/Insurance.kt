package io.github.arnavdugad.healthvault.ui.money

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.meds.Stepper
import io.github.arnavdugad.healthvault.ui.records.Line
import io.github.arnavdugad.healthvault.ui.visits.dial
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import javax.inject.Inject

data class InsuranceState(val audience: Audience, val policies: List<Policy>, val claims: List<Claim>, val documents: List<Document>, val currency: String)

@HiltViewModel
class InsuranceVm @Inject constructor(private val finance: Finance, people: People, documents: Documents, settings: Settings, messages: Messages) : Vm(messages) {
    val state = combine(people.now, finance.policies, finance.claims, documents.all, settings.flow) { a, p, c, d, s -> InsuranceState(a, p, c, d, s.currency) }.keep()
    fun save(p: Policy) = act { finance.save(p) }
    fun delete(p: Policy, then: () -> Unit) = act { then(); finance.delete(p); messages.say { it.getString(R.string.policy_deleted) } }
    fun save(c: Claim) = act { finance.save(c) }
    fun delete(c: Claim) = act { finance.delete(c); messages.undo({ it.getString(R.string.claim_deleted) }) { act { finance.save(c) } } }
}

@Composable
fun InsuranceScreen(vm: InsuranceVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; var add by remember { mutableStateOf(false) }; val today = LocalDate.now().toEpochDay()
    Screen(stringResource(R.string.insurance), nav::back, actions = { RoundButton(R.drawable.ic_plus, stringResource(R.string.add_a_policy)) { add = true } }) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }
        if (s.policies.isEmpty()) { item { Empty(R.drawable.ic_umbrella, stringResource(R.string.no_policies_yet), stringResource(R.string.keep_the_policy_number_the_helpline_and_the), action = stringResource(R.string.add_a_policy)) { add = true } }; return@Screen }
        items(s.policies.size, { s.policies[it].id }) { i -> val p = s.policies[i]; val left = p.endDay?.minus(today)
            Panel(Modifier.fillMaxWidth().animateItem(), onClick = { nav.go(PolicyView(p.id)) }) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(p.insurer, style = ty.titleLarge); if (p.plan.isNotBlank()) Text(p.plan, style = ty.bodyMedium, color = cs.onSurfaceVariant) }; if (left != null) Tag(if (left < 0) stringResource(R.string.ended) else if (left <= p.remindDays) pluralStringResource(R.plurals.days_left, left.toInt(), left.toInt()) else stringResource(R.string.until_e94d, Format.long(c, p.endDay)), fg = if (left < 0) cs.onErrorContainer else if (left <= p.remindDays) cs.onTertiaryContainer else cs.onSecondaryContainer, bg = if (left < 0) cs.errorContainer else if (left <= p.remindDays) cs.tertiaryContainer else cs.secondaryContainer) }
                if (p.insured > 0) Text(stringResource(R.string.covers, Money.format(p.insured, p.currency)), Modifier.padding(top = 10.dp), style = ty.titleMedium.digits); val who = p.profileIds.mapNotNull { s.audience[it] }; if (who.isNotEmpty()) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp)) { who.take(6).forEach { Avatar(it, 34.dp) } }; val open = s.claims.count { it.policyId == p.id && it.state !in setOf(ClaimState.SETTLED, ClaimState.REJECTED) }; if (open > 0) Text(pluralStringResource(R.plurals.open_claims, open, open), Modifier.padding(top = 10.dp), cs.primary, style = ty.titleSmall) } }
    }
    if (add && s != null) PolicySheet(null, s, { add = false }) { vm.save(it) }
}

@Composable
fun PolicyScreen(r: PolicyView, vm: InsuranceVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val p = s?.policies?.firstOrNull { it.id == r.id }; var edit by remember { mutableStateOf(false) }; var claim by remember { mutableStateOf<Claim?>(null) }; var delete by remember { mutableStateOf(false) }
    val papers = listOf(stringResource(R.string.claim_form), stringResource(R.string.discharge_summary), stringResource(R.string.bills_and_receipts), stringResource(R.string.prescriptions), stringResource(R.string.test_reports), stringResource(R.string.identity_proof), stringResource(R.string.bank_details))
    Screen(p?.insurer ?: stringResource(R.string.policy), nav::back, sub = p?.plan?.ifBlank { null }, actions = { if (p != null) RoundButton(R.drawable.ic_edit, stringResource(R.string.edit)) { edit = true } }) {
        if (s == null) { items(3) { Skeleton() }; return@Screen }; if (p == null) { item { Empty(R.drawable.ic_umbrella, stringResource(R.string.not_found), stringResource(R.string.this_policy_was_deleted)) }; return@Screen }
        item("i") { Group { if (p.number.isNotBlank()) { Item(p.number, sub = stringResource(R.string.policy_number), icon = R.drawable.ic_id, trailing = { RoundButton(R.drawable.ic_copy, stringResource(R.string.copy)) { copySecret(c, p.number); vm.messages.say { it.getString(R.string.copied) } } }); Hairline(58.dp) }; if (p.phone.isNotBlank()) { Item(p.phone, sub = stringResource(R.string.helpline), icon = R.drawable.ic_phone, onClick = { dial(c, p.phone) }); Hairline() }; Line(stringResource(R.string.insured), Money.format(p.insured, p.currency)); Hairline(); Line(stringResource(R.string.premium), Money.format(p.premium, p.currency)); p.startDay?.let { Hairline(); Line(stringResource(R.string.from), Format.date(it)) }; p.endDay?.let { Hairline(); Line(stringResource(R.string.until), Format.date(it)) }; val who = p.profileIds.mapNotNull { s.audience[it]?.name }; if (who.isNotEmpty()) { Hairline(); Line(stringResource(R.string.covers_a6c4), who.joinToString(", ")) } } }
        if (p.documentId != null) item("d") { Group { Item(stringResource(R.string.open_the_policy_document), icon = R.drawable.ic_file, onClick = { nav.go(Viewer(p.documentId)) }) } }
        if (p.notes.isNotBlank()) item("n") { Note(p.notes, icon = R.drawable.ic_note) }
        val first = p.profileIds.firstOrNull { s.audience[it] != null } ?: s.audience.visible.firstOrNull()?.id
        item("ct") { SectionTitle(stringResource(R.string.claims), action = stringResource(R.string.new_claim)) { if (first != null) claim = Claim(policyId = p.id, profileId = first, day = LocalDate.now().toEpochDay(), checklist = papers.map { Check(it) }) } }
        val claims = s.claims.filter { it.policyId == p.id }; if (claims.isEmpty()) item("c0") { Text(stringResource(R.string.no_claims), color = cs.onSurfaceVariant, style = ty.bodyMedium) }
        items(claims.size, { claims[it].id }) { i -> val x = claims[i]; Panel(Modifier.fillMaxWidth().animateItem(), onClick = { claim = x }) { Beside(Modifier.fillMaxWidth(), { Text(Money.format(if (x.state == ClaimState.SETTLED || x.state == ClaimState.APPROVED) x.approved else x.claimed, p.currency), style = ty.titleMedium.digits) }) { Column { Text(x.reason.ifBlank { stringResource(R.string.claim) }, style = ty.titleMedium); Text(listOfNotNull(s.audience[x.profileId]?.name, Format.long(c, x.day), x.number.ifBlank { null }).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant) } }; ClaimPath(x.state, Modifier.padding(top = 14.dp)); if (x.checklist.any { !it.done } && x.state == ClaimState.DRAFT) Text(stringResource(R.string.of_papers_ready, "${x.checklist.count { it.done }}", "${x.checklist.size}"), Modifier.padding(top = 8.dp), cs.onSurfaceVariant, style = ty.bodySmall.digits) } }
        item("del") { SoftButton(stringResource(R.string.delete_policy), icon = R.drawable.ic_trash, danger = true) { delete = true } }
    }
    if (edit && s != null && p != null) PolicySheet(p, s, { edit = false }) { vm.save(it) }; claim?.let { x -> ClaimSheet(x, s!!, p!!, { claim = null }, vm) }
    if (delete && p != null) Ask(stringResource(R.string.delete_this_policy), stringResource(R.string.its_claims_are_deleted_too), stringResource(R.string.delete), true, { delete = false }) { vm.delete(p, nav::back) }
}
/** From papers to payment. The word below says the same as the bar. */
@Composable private fun ClaimPath(st: ClaimState, modifier: Modifier) { val n = when (st) { ClaimState.DRAFT -> 1; ClaimState.SUBMITTED, ClaimState.QUERY -> 2; ClaimState.APPROVED -> 3; else -> 4 }; val col = if (st == ClaimState.REJECTED) cs.error else if (st == ClaimState.QUERY) cs.tertiary else cs.primary
    Column(modifier) { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) { repeat(4) { i -> Box(Modifier.weight(1f).height(6.dp).background(if (i < n) col else cs.surfaceContainerHighest, androidx.compose.foundation.shape.RoundedCornerShape(3.dp))) } }; Text(text(st.res), Modifier.padding(top = 6.dp), col, style = ty.titleSmall) } }

@Composable private fun PolicySheet(old: Policy?, s: InsuranceState, close: () -> Unit, save: (Policy) -> Unit) { val o = old ?: Policy(insurer = "", currency = s.currency); var ins by remember { mutableStateOf(o.insurer) }; var plan by remember { mutableStateOf(o.plan) }; var num by remember { mutableStateOf(o.number) }; var who by remember { mutableStateOf(o.profileIds) }; var sum by remember { mutableLongStateOf(o.insured) }; var prem by remember { mutableLongStateOf(o.premium) }; var a by remember { mutableStateOf(o.startDay) }; var b by remember { mutableStateOf(o.endDay) }; var rem by remember { mutableIntStateOf(o.remindDays) }; var phone by remember { mutableStateOf(o.phone) }; var doc by remember { mutableStateOf(o.documentId) }; var notes by remember { mutableStateOf(o.notes) }
    Sheet(if (old == null) stringResource(R.string.add_a_policy) else stringResource(R.string.edit), close) { Field(ins, { ins = it }, stringResource(R.string.insurance_company), max = 80); Field(plan, { plan = it }, stringResource(R.string.plan), max = 80); Field(num, { num = it }, stringResource(R.string.policy_number), max = 40, options = androidx.compose.foundation.text.KeyboardOptions.Default); Label(stringResource(R.string.who_is_covered)); ChoiceFlow { s.audience.visible.forEach { p -> Choice(p.name, p.id in who) { who = if (p.id in who) who - p.id else who + p.id } } }
        MoneyField(stringResource(R.string.sum_insured), sum, o.currency) { sum = it }; MoneyField(stringResource(R.string.premium), prem, o.currency) { prem = it }; Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { DateField(stringResource(R.string.from), a, { a = it }, Modifier.weight(1f)); DateField(stringResource(R.string.until), b, { b = it }, Modifier.weight(1f)) }; val order = a != null && b != null && b!! < a!!; if (order) Text(stringResource(R.string.the_end_is_before_the_start), color = cs.error, style = ty.bodySmall); Stepper(stringResource(R.string.remind_before_renewal), rem / 15, 1..6, { pluralStringResource(R.plurals.days, it * 15, it * 15) }) { rem = it * 15 }
        Field(phone, { phone = it }, stringResource(R.string.helpline), type = KeyboardType.Phone, max = 20); if (s.documents.isNotEmpty()) DocumentPicker(stringResource(R.string.policy_document), s.documents, doc) { doc = it }; Field(notes, { notes = it }, stringResource(R.string.notes), lines = 2, max = 1000); PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = ins.isNotBlank() && !order) { save(o.copy(insurer = ins.trim(), plan = plan.trim(), number = num.trim(), profileIds = who, insured = sum, premium = prem, startDay = a, endDay = b, remindDays = rem, phone = phone.trim(), documentId = doc, notes = notes.trim())); close() } } }
@Composable private fun ClaimSheet(o: Claim, s: InsuranceState, p: Policy, close: () -> Unit, vm: InsuranceVm) { var who by remember { mutableStateOf<String?>(o.profileId) }; var reason by remember { mutableStateOf(o.reason) }; var num by remember { mutableStateOf(o.number) }; var claimed by remember { mutableLongStateOf(o.claimed) }; var ok by remember { mutableLongStateOf(o.approved) }; var st by remember { mutableStateOf(o.state) }; var day by remember { mutableStateOf<Long?>(o.day) }; var list by remember { mutableStateOf(o.checklist) }; var notes by remember { mutableStateOf(o.notes) }
    Sheet(stringResource(R.string.claim), close) { WhoPicker(s.audience.visible.filter { p.profileIds.isEmpty() || it.id in p.profileIds }, who) { who = it }; Field(reason, { reason = it }, stringResource(R.string.what_is_it_for), max = 100); ChoiceFlow { ClaimState.entries.forEach { x -> Choice(text(x.res), st == x) { st = x } } }; Field(num, { num = it }, stringResource(R.string.claim_number), max = 40); MoneyField(stringResource(R.string.claimed), claimed, p.currency) { claimed = it }; if (st == ClaimState.APPROVED || st == ClaimState.SETTLED) MoneyField(stringResource(R.string.approved), ok, p.currency) { ok = it }; DateField(stringResource(R.string.date), day, { day = it }, optional = false)
        Label(stringResource(R.string.papers)); CheckList(list, stringResource(R.string.add_a_paper)) { list = it }; Field(notes, { notes = it }, stringResource(R.string.notes), lines = 2, max = 1000); PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = who != null && day != null) { vm.save(o.copy(profileId = who!!, reason = reason.trim(), number = num.trim(), claimed = claimed, approved = ok, state = st, day = day!!, checklist = list, notes = notes.trim())); close() }; if (s.claims.any { it.id == o.id }) SoftButton(stringResource(R.string.delete), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { vm.delete(o); close() } } }
