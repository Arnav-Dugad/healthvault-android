package io.github.arnavdugad.healthvault.ui.money

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.export.Exporter
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.meaning
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import javax.inject.Inject

data class MoneyState(val audience: Audience, val list: List<Expense>, val bills: List<Document>, val currency: String)

@HiltViewModel
class MoneyVm @Inject constructor(private val finance: Finance, private val people: People, private val documents: Documents, settings: Settings, private val exporter: Exporter, private val share: Share, messages: Messages) : Vm(messages) {
    val state = combine(people.now, finance.expenses, documents.all, settings.flow) { a, e, d, p -> MoneyState(a, e, d.filter { it.category == DocCategory.BILL }, p.currency) }.keep()
    fun choose(p: Profile?) = act { people.select(p?.id) }
    fun save(e: Expense) = act { finance.save(e) }
    fun delete(e: Expense) = act { finance.delete(e); messages.undo({ it.getString(R.string.expense_deleted) }) { act { finance.save(e) } } }
    fun csv(c: android.content.Context, l: List<Expense>, who: Map<String, String>) = act { share.send(c, exporter.expensesCsv(l, who)) }
    fun pdf(c: android.content.Context, l: List<Expense>, who: Map<String, String>, title: String) = act { share.send(c, exporter.expensesPdf(l, who, title)) }
    /** The largest amount next to a word like "total". A suggestion, shown as one. */
    suspend fun total(d: Document): Long? { d.insight?.total?.let { return it }; val line = Regex("(grand total|net (amount|payable)|amount (paid|payable|due)|total)[^0-9₹]{0,24}[₹]?\\s*(?:rs\\.?|inr)?\\s*([\\d,]+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE); return documents.pageList(d.id).flatMap { p -> line.findAll(p.text).mapNotNull { Money.parse(it.groupValues[4]) }.toList() }.maxOrNull() }
}

@Composable
fun ExpensesScreen(receipt: String? = null, vm: MoneyVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val g = gutter; var yearly by rememberSaveable { mutableStateOf(false) }; var pick by rememberSaveable(yearly) { mutableStateOf<Int?>(null) }; var add by rememberSaveable { mutableStateOf(receipt != null) }; var edit by remember { mutableStateOf<Expense?>(null) }; var out by remember { mutableStateOf(false) }; var warn by remember { mutableStateOf<Boolean?>(null) }; val now = YearMonth.now()
    val names = s?.audience?.visible.orEmpty().associate { it.id to it.name }; val periods: List<YearMonth> = if (yearly) (4 downTo 0).map { YearMonth.of(now.year - it, 1) } else (5 downTo 0).map { now.minusMonths(it.toLong()) }; val at = pick ?: periods.lastIndex; val p = periods[at]
    fun inside(e: Expense, m: YearMonth) = LocalDate.ofEpochDay(e.day).let { if (yearly) it.year == m.year else YearMonth.from(it) == m }
    val currency = s?.let { x -> x.list.groupingBy { it.currency }.eachCount().maxByOrNull { it.value }?.key ?: x.currency } ?: "INR"; val list = s?.list.orEmpty().filter { inside(it, p) }; val same = list.filter { it.currency == currency }; val title = if (yearly) "${p.year}" else Format.month(c, p.atDay(1))
    Screen(stringResource(R.string.expenses), nav::back, actions = { if (list.isNotEmpty()) RoundButton(R.drawable.ic_share, stringResource(R.string.export)) { out = true }; RoundButton(R.drawable.ic_plus, stringResource(R.string.add_an_expense)) { add = true } }) {
        if (s == null) { items(3) { Skeleton(height = 120.dp) }; return@Screen }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g)) { vm.choose(it) } }
        if (s.list.isEmpty()) { item { Empty(R.drawable.ic_wallet, stringResource(R.string.no_expenses_yet), stringResource(R.string.note_what_you_pay_for_doctors_tests_and_medi), action = stringResource(R.string.add_an_expense)) { add = true } }; return@Screen }
        item("seg") { Segments(listOf(false, true), yearly, { if (it) stringResource(R.string.years) else stringResource(R.string.months) }) { yearly = it } }
        item("chart") { Panel(Modifier.fillMaxWidth()) { Text(title, style = ty.bodyMedium, color = cs.onSurfaceVariant); Text(Money.format(same.sumOf { it.amount }, currency), style = ty.displaySmall.digits); val back = same.sumOf { it.reimbursed }; if (back > 0) Text(stringResource(R.string.of_it_paid_back, Money.format(back, currency)), style = ty.bodySmall.digits, color = cs.onSurfaceVariant)
            Columns(periods.map { m -> val v = s.list.filter { it.currency == currency && inside(it, m) }.sumOf { it.amount }; Bar(if (yearly) "${m.year}" else m.month.getDisplayName(TextStyle.SHORT, Format.locale(c)), v.toDouble(), Money.format(v, currency)) }, at, Modifier.padding(top = 14.dp)) { pick = it }; if (list.size > same.size) Text(pluralStringResource(R.plurals.expenses_in_other_currencies_are_not_in_the, list.size - same.size, list.size - same.size), Modifier.padding(top = 10.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
        if (same.isNotEmpty()) { item("kt") { SectionTitle(stringResource(R.string.what_for)) }; item("k") { Panel(Modifier.fillMaxWidth()) { Shares(ExpenseKind.entries.mapNotNull { k -> val v = same.filter { it.kind == k }.sumOf { it.amount }; if (v == 0L) null else Triple(text(k.res), v.toDouble(), Money.format(v, currency)) }.sortedByDescending { it.second }, listOf(cs.primary)) } } }
        if (s.audience.shown.size > 1 && same.map { it.profileId }.distinct().size > 1) { item("wt") { SectionTitle(stringResource(R.string.for_whom)) }; item("w") { val sorted = s.audience.visible.map { x -> x to same.filter { it.profileId == x.id }.sumOf { it.amount } }.filter { it.second > 0 }.sortedByDescending { it.second }; Panel(Modifier.fillMaxWidth()) { Shares(sorted.map { Triple(it.first.name, it.second.toDouble(), Money.format(it.second, currency)) }, sorted.map { meaning.people[Math.floorMod(it.first.hue, 8)].second }) } } }
        item("lt") { SectionTitle(title) }
        item("l") { if (list.isEmpty()) Text(stringResource(R.string.nothing_in_this_period), color = cs.onSurfaceVariant) else Group { list.forEachIndexed { i, e -> if (i > 0) Hairline(58.dp); Item(e.vendor.ifBlank { text(e.kind.res) }, sub = listOfNotNull(names[e.profileId].takeIf { names.size > 1 }, Format.long(c, e.day), if (e.vendor.isNotBlank()) text(e.kind.res) else null).joinToString(" · "), icon = e.kind.icon, onClick = { edit = e }, trailing = { Text(Money.format(e.amount, e.currency), style = ty.titleMedium.digits) }) } } }
    }
    if (s != null && (add || edit != null)) ExpenseSheet(edit, receipt, s, vm, { add = false; edit = null }, nav)
    if (out) Sheet(stringResource(R.string.export), { out = false }) { Text(title, color = cs.onSurfaceVariant); Group { Item(stringResource(R.string.pdf_for_printing), icon = R.drawable.ic_file_pdf, onClick = { out = false; warn = true }); Hairline(58.dp); Item(stringResource(R.string.table_csv), icon = R.drawable.ic_csv, onClick = { out = false; warn = false }) } }
    warn?.let { pdf -> ShareWarning(stringResource(R.string.this_list_of_expenses), { warn = null }) { if (pdf) vm.pdf(c, list, names, title) else vm.csv(c, list, names) } }
}

@Composable private fun ExpenseSheet(old: Expense?, receipt: String?, s: MoneyState, vm: MoneyVm, close: () -> Unit, nav: Nav) {
    var who by remember { mutableStateOf(old?.profileId ?: s.audience.selected?.id ?: s.audience.visible.singleOrNull()?.id) }; var kind by remember { mutableStateOf(old?.kind ?: ExpenseKind.PHARMACY) }; var amount by remember { mutableLongStateOf(old?.amount ?: 0L) }; var back by remember { mutableLongStateOf(old?.reimbursed ?: 0L) }; var vendor by remember { mutableStateOf(old?.vendor.orEmpty()) }; var day by remember { mutableStateOf<Long?>(old?.day ?: LocalDate.now().toEpochDay()) }; var note by remember { mutableStateOf(old?.note.orEmpty()) }; var doc by remember { mutableStateOf(if (old == null) receipt else old.documentId) }; var guess by remember { mutableStateOf(false) }; val currency = old?.currency ?: s.currency
    LaunchedEffect(doc) { val d = s.bills.firstOrNull { it.id == doc } ?: return@LaunchedEffect; if (old != null) return@LaunchedEffect; if (amount == 0L) vm.total(d)?.let { amount = it; guess = true }; if (vendor.isBlank()) vendor = d.hospital; day = d.day; who = who ?: d.profileId }
    Sheet(if (old == null) stringResource(R.string.add_an_expense) else stringResource(R.string.expense), close) { WhoPicker(s.audience.visible, who, label = stringResource(R.string.for_whom_a12a)) { who = it }
        MoneyField(stringResource(R.string.amount), amount, currency, suggested = guess) { amount = it; guess = false }; if (guess) Text(stringResource(R.string.read_from_the_receipt_please_check_it), style = ty.bodySmall, color = cs.primary)
        ChoiceFlow { ExpenseKind.entries.forEach { k -> Choice(text(k.res), k == kind, icon = k.icon) { kind = k } } }; Field(vendor, { vendor = it }, stringResource(R.string.paid_to), max = 80); DateField(stringResource(R.string.date), day, { day = it }, optional = false, future = false)
        if (s.bills.isNotEmpty()) DocumentPicker(stringResource(R.string.receipt), s.bills, doc) { doc = it } else SoftButton(stringResource(R.string.scan_a_receipt), icon = R.drawable.ic_scan) { close(); nav.go(Scan) }
        MoneyField(stringResource(R.string.paid_back_by_insurance), back, currency) { back = it }; if (back > amount) Text(stringResource(R.string.more_than_was_paid), color = cs.error, style = ty.bodySmall); Field(note, { note = it }, stringResource(R.string.note), max = 300)
        PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = who != null && amount > 0 && day != null && back <= amount) { vm.save((old ?: Expense(profileId = who!!, kind = kind, amount = 0, currency = currency, day = day!!)).copy(profileId = who!!, kind = kind, amount = amount, reimbursed = back, vendor = vendor.trim(), day = day!!, note = note.trim(), documentId = doc)); close() }
        if (old != null) SoftButton(stringResource(R.string.delete), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { vm.delete(old); close() } }
}
