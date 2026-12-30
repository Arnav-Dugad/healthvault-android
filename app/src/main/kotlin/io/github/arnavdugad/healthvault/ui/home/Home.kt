package io.github.arnavdugad.healthvault.ui.home

import io.github.arnavdugad.healthvault.ui.assistant.Invite
import io.github.arnavdugad.healthvault.ui.assistant.Orb
import io.github.arnavdugad.healthvault.ai.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.ui.labs.StoryCard
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.reminders.Reminders
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/** Something that needs a decision. [route] is where it is dealt with. */
data class Todo(val icon: Int, val title: String, val sub: String, val route: Any)
data class HomeState(
    val audience: Audience, val doses: List<DueDose>, val today: List<Appointment>, val upcoming: List<Appointment>, val inbox: List<Document>, val waiting: List<Waiting>, val refills: List<Pair<Medication, LocalDate>>, val vaccines: List<Vaccination>, val policies: List<Policy>, val followUps: List<Appointment>,
    val notable: List<LabResult>, val tests: Int, val outside: Int, val recent: List<Document>, val spent: Long, val spentBefore: Long, val currency: String, val events: List<HealthEvent>, val blank: Boolean, val backupDue: Boolean, val medicines: Int, /** The newest report whose story nobody has seen. */ val story: Document?,
)

@HiltViewModel
class HomeVm @Inject constructor(private val people: People, documents: Documents, labs: Labs, private val care: Care, finance: Finance, private val settings: Settings, private val reminders: Reminders, private val ai: LocalAi, private val voice: io.github.arnavdugad.healthvault.voice.Voice, mind: Mind, messages: Messages) : Vm(messages) {
    val model = ai.state; val prefs = settings.state; val work = mind.work
    fun fits() = ai.fit(Brain.QUICK) == Fit.OK
    fun hears() = voice.ears.there
    fun decline() = act { settings.update { it.copy(aiOffer = false) } }
    /** Turns over at midnight and keeps "missed" honest while the app stays open. */
    private val today = flow { while (true) { emit(LocalDate.now()); delay(30_000) } }.distinctUntilChanged()
    private val tick = flow { while (true) { emit(Unit); delay(60_000) } }
    private data class A(val docs: List<Document>, val inbox: List<Document>, val labs: List<LabResult>, val waiting: List<Waiting>, val money: List<Expense>)
    private data class B(val meds: List<Medication>, val doses: List<Dose>, val visits: List<Appointment>, val vaccines: List<Vaccination>, val policies: List<Policy>)
    private val a = combine(documents.all, documents.inbox, labs.confirmed, labs.waiting, finance.expenses, ::A)
    private val b = today.flatMapLatest { d -> combine(care.medications, care.doses(d, d), care.appointments, care.vaccinations, finance.policies, ::B) }
    val state = combine(a, b, people.now, care.events, combine(settings.flow, today, tick) { p, d, _ -> p to d }) { a, b, who, events, (prefs, day) ->
        val latest = a.labs.groupBy { it.profileId + it.seriesKey }.map { it.value.first() }; val outside = latest.filter { it.rangeStatus == RangeStatus.ABOVE || it.rangeStatus == RangeStatus.BELOW }
        val visits = b.visits.filter { it.state == VisitState.PLANNED }; val now = System.currentTimeMillis(); val epoch = day.toEpochDay(); val month = YearMonth.from(day)
        fun spent(m: YearMonth) = a.money.filter { it.currency == prefs.currency && YearMonth.from(LocalDate.ofEpochDay(it.day)) == m }.sumOf { it.amount - it.reimbursed }
        HomeState(who, dosesOn(day, b.meds, b.doses), visits.filter { Format.zoned(it.at).toLocalDate() == day }, visits.filter { it.at > now }.take(3), a.inbox, a.waiting,
            b.meds.filter { it.running && it.stock != null }.mapNotNull { m -> m.plan.lastsUntil(m.stock!!, day)?.takeIf { it <= day.plusDays(m.refillDays.toLong()) }?.let { m to it } },
            b.vaccines.filter { it.day == null && it.dueDay != null && it.dueDay <= epoch + 30 }.sortedBy { it.dueDay }, b.policies.filter { p -> p.endDay != null && p.endDay - epoch in 0..p.remindDays.toLong() }, b.visits.filter { it.state == VisitState.DONE && it.followUpDay != null && it.followUpDay - epoch in -14..21 },
            outside.sortedByDescending { it.day }.take(3), latest.size, outside.size, a.docs.take(8), spent(month), spent(month.minusMonths(1)), prefs.currency, events.take(2),
            a.docs.isEmpty() && a.inbox.isEmpty() && b.meds.isEmpty() && b.visits.isEmpty(), prefs.backupReminder && (a.docs.size > 2 || b.meds.size > 2) && now - maxOf(prefs.lastBackup, who.everyone.minOfOrNull { it.createdAt } ?: now) > 30L * 86_400_000, b.meds.count { it.running },
            a.docs.filter { d -> d.category == DocCategory.LAB && d.id !in prefs.stories && epoch - d.day < 90 && now - d.createdAt < 30L * 86_400_000 && a.waiting.none { it.documentId == d.id } && a.labs.count { it.documentId == d.id } > 2 }.maxByOrNull { it.day })
    }.flowOn(Dispatchers.Default).keep()

    fun choose(p: Profile?) = act { people.select(p?.id) }
    fun log(d: DueDose, s: DoseState?) = act { val before = d.state.takeIf { it != DoseState.MISSED }; care.log(d, s); if (s == DoseState.SKIPPED) messages.undo({ it.getString(R.string.dose_skipped) }) { act { care.log(d, before) } } }
    fun notificationsOff() = !reminders.notificationsAllowed()
}

@Composable
fun HomeScreen(vm: HomeVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val today = LocalDate.now()
    val title = Format.weekday(c, today); val sub = Format.long(c, today); val g = gutter
    Screen(title, sub = sub, actions = { RoundButton(R.drawable.ic_spark, stringResource(R.string.ask_about_the_records)) { nav.go(AskAi()) }; RoundButton(R.drawable.ic_search, stringResource(R.string.search_records)) { nav.go(SearchAll) } }) {
        if (s == null) { items(4) { Skeleton(height = if (it == 0) 210.dp else 84.dp) }; return@Screen }
        val by = s.audience.visible.associateBy { it.id }; val many = s.audience.shown.size > 1; val who = if (many) by else emptyMap()
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g)) { vm.choose(it) } }
        item("day") { DayRibbon(s.doses, s.today, who, vm::log, { nav.go(VisitView(it.id)) }) { nav.go(if (s.medicines == 0) MedicineEdit() else Medicines) } }
        if (s.blank) { item("start") { Start(s.audience.everyone.size) }; return@Screen }
        item("todo") {
            val list = buildList {
                if (s.inbox.isNotEmpty()) add(Todo(R.drawable.ic_file, pluralStringResource(R.plurals.documents_to_file, s.inbox.size, s.inbox.size), stringResource(R.string.say_whose_it_is_and_what_it_is), if (s.inbox.size == 1) Filing(s.inbox[0].id) else Records))
                s.waiting.forEach { w -> val d = s.recent.firstOrNull { it.id == w.documentId }; add(Todo(R.drawable.ic_flask, pluralStringResource(R.plurals.results_to_check, w.n, w.n), d?.name() ?: stringResource(R.string.compare_them_with_the_report), Results(w.documentId))) }
                s.refills.forEach { (m, d) -> add(Todo(R.drawable.ic_pill, stringResource(R.string.is_running_out, m.name), if (d <= today) stringResource(R.string.not_enough_left_for_today) else stringResource(R.string.lasts_until, Format.long(c, d)), MedicineView(m.id))) }
                s.vaccines.forEach { v -> add(Todo(R.drawable.ic_vaccine, v.vaccine, listOfNotNull(who[v.profileId]?.name, stringResource(R.string.due, Format.inDays(c, LocalDate.ofEpochDay(v.dueDay!!)))).joinToString(" · "), Vaccines)) }
                s.policies.forEach { p -> add(Todo(R.drawable.ic_umbrella, stringResource(R.string.ends_soon, p.insurer), stringResource(R.string.renew_by, Format.long(c, p.endDay!!)), PolicyView(p.id))) }
                s.followUps.forEach { v -> add(Todo(R.drawable.ic_calendar_due, stringResource(R.string.follow_up, v.title), Format.inDays(c, LocalDate.ofEpochDay(v.followUpDay!!)), VisitView(v.id))) }
                if (s.backupDue) add(Todo(R.drawable.ic_database, stringResource(R.string.time_for_a_backup), stringResource(R.string.records_exist_only_on_this_phone), BackupRestore))
            }
            if (list.isNotEmpty()) Column(Modifier.animateContentSize()) { var all by remember { mutableStateOf(false) }; SectionTitle(stringResource(R.string.needs_you), Modifier.padding(bottom = 10.dp), if (list.size > 3 && !all) pluralStringResource(R.plurals.show_all, list.size, list.size) else null) { all = true }
                Group { list.take(if (all) 50 else 3).forEachIndexed { i, t -> if (i > 0) Hairline(58.dp); Item(t.title, sub = t.sub, icon = t.icon, onClick = { if (t.route == Records) nav.tab(Records) else nav.go(t.route) }) } } }
        }
        s.story?.let { d -> item("story") { StoryCard(true, title = stringResource(R.string.health_story_of, s.audience[d.profileId]?.name?.substringBefore(' ').orEmpty()), sub = listOf(d.name(), Format.long(c, d.day)).joinToString(" · ")) { nav.go(Story(d.id)) } } }
        item("ai") { AiHere(vm, nav) }
        if (s.tests > 0) item("labs") { Column {
            SectionTitle(stringResource(R.string.latest_results), Modifier.padding(bottom = 10.dp), stringResource(R.string.see_all)) { nav.tab(Health) }
            Group { Item(if (s.outside == 0) stringResource(R.string.every_latest_result_is_within_its_labs_range) else pluralStringResource(R.plurals.latest_results_are_outside_their_labs_range, s.outside, s.outside), sub = pluralStringResource(R.plurals.tests_on_record, s.tests, s.tests), icon = R.drawable.ic_flask, onClick = { nav.tab(Health) })
                s.notable.forEach { l -> Hairline(); ResultRow(l, sub = listOfNotNull(who[l.profileId]?.name, Format.long(c, l.day)).joinToString(" · "), onClick = { nav.go(Test(l.profileId, l.seriesKey)) }) } }
        } }
        if (s.upcoming.isNotEmpty()) item("visits") { Column { SectionTitle(stringResource(R.string.coming_up), Modifier.padding(bottom = 10.dp), stringResource(R.string.all_visits)) { nav.go(Visits) }; Group { s.upcoming.forEachIndexed { i, v -> if (i > 0) Hairline(58.dp); Item(v.title, sub = listOfNotNull(Format.dateTime(c, v.at), who[v.profileId]?.name).joinToString(" · "), icon = R.drawable.ic_calendar, tint = cs.tertiary, onClick = { nav.go(VisitView(v.id)) }) } } } }
        if (s.recent.isNotEmpty()) item("docs") { Column { SectionTitle(stringResource(R.string.recently_filed), Modifier.padding(bottom = 10.dp), stringResource(R.string.all_records)) { nav.tab(Records) }
            Row(Modifier.bleed(g).horizontalScroll(rememberScrollState()).padding(horizontal = g), Arrangement.spacedBy(14.dp)) { s.recent.forEach { d -> Column(Modifier.width(118.dp).pressable { nav.go(Viewer(d.id)) }) { Thumb(d, Modifier.size(118.dp, 152.dp), radius = 14.dp); Text(d.name(), Modifier.padding(top = 8.dp), style = ty.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(listOfNotNull(who[d.profileId]?.name, Format.long(c, d.day)).joinToString(" · "), style = ty.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
        } }
        if (s.events.isNotEmpty()) item("events") { Column { SectionTitle(stringResource(R.string.recent_symptoms_and_notes), Modifier.padding(bottom = 10.dp), stringResource(R.string.timeline)) { nav.go(Timeline()) }; Group { s.events.forEachIndexed { i, e -> if (i > 0) Hairline(58.dp); Item(e.title, sub = listOfNotNull(who[e.profileId]?.name, Format.dateTime(c, e.at)).joinToString(" · "), icon = e.kind.icon, onClick = { nav.go(Timeline(e.profileId)) }) } } } }
        if (s.spent > 0 || s.spentBefore > 0) item("money") { Panel(onClick = { nav.go(Expenses) }) { Beside(Modifier.fillMaxWidth(), { Text(stringResource(R.string.last_month, Money.format(s.spentBefore, s.currency)), style = ty.bodySmall.digits, color = cs.onSurfaceVariant) }) { Column { Text(stringResource(R.string.spent_this_month), style = ty.bodyMedium, color = cs.onSurfaceVariant); Text(Money.format(s.spent, s.currency), style = ty.headlineMedium.digits) } } } }
    }
}

/** The way to ask, what the model is reading just now, or the offer to set it up. */
@Composable private fun AiHere(vm: HomeVm, nav: Nav) { val m by vm.model.collectAsStateWithLifecycle(); val p by vm.prefs.collectAsStateWithLifecycle(); val work by vm.work.collectAsStateWithLifecycle(); val fits = remember { vm.fits() }
    when (val x = m) {
        is ModelState.Ready -> if (p?.aiEnabled == true) Panel(Modifier.fillMaxWidth(), onClick = { nav.go(AskAi()) }, padding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Orb(38.dp, busy = work.isNotEmpty()); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(stringResource(R.string.ask_about_your_records), style = ty.titleMedium); if (work.isNotEmpty()) Text(pluralStringResource(R.plurals.reading_documents, work.size, work.size), style = ty.bodySmall, color = cs.onSurfaceVariant) }; if (remember { vm.hears() }) RoundButton(R.drawable.ic_mic, stringResource(R.string.talk_with_arnav_ai), tint = cs.primary) { nav.go(AskAi(talk = true)) } else Icon(R.drawable.ic_message, tint = cs.primary) } }
        is ModelState.Loading -> Panel(Modifier.fillMaxWidth(), onClick = { nav.go(AiSetup) }, padding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Orb(38.dp, busy = true); Column(Modifier.weight(1f).padding(start = 14.dp)) { Text(stringResource(R.string.the_ai_is_on_its_way), style = ty.titleMedium); androidx.compose.material3.LinearProgressIndicator({ x.bytes.toFloat() / x.brain.bytes }, Modifier.fillMaxWidth().padding(top = 9.dp)) } } }
        ModelState.Absent -> if (p?.aiOffer == true && fits) Invite(stringResource(R.string.let_an_ai_read_and_explain_your_records), stringResource(R.string.it_runs_on_this_phone_so_nothing_is_sent_any), nav) { vm.decline() }
        else -> {}
    } }

@Composable private fun Start(people: Int) { val nav = LocalNav.current; Column(Modifier.padding(top = 8.dp)) { SectionTitle(stringResource(R.string.start_here), Modifier.padding(bottom = 10.dp)); Group {
    Item(stringResource(R.string.add_a_report), sub = stringResource(R.string.scan_it_or_pick_a_pdf_or_a_photo), icon = R.drawable.ic_scan, onClick = { nav.go(Scan) }); Hairline(58.dp); Item(stringResource(R.string.add_a_medicine), sub = stringResource(R.string.get_a_reminder_when_a_dose_is_due), icon = R.drawable.ic_pill, onClick = { nav.go(MedicineEdit()) }); Hairline(58.dp)
    Item(stringResource(R.string.add_an_appointment), sub = stringResource(R.string.note_your_questions_before_you_go), icon = R.drawable.ic_calendar_plus, onClick = { nav.go(VisitEdit()) }); Hairline(58.dp); Item(if (people < 2) stringResource(R.string.add_your_family) else stringResource(R.string.add_someone_else), sub = stringResource(R.string.everyone_gets_records_of_their_own), icon = R.drawable.ic_user_plus, onClick = { nav.go(PersonEdit()) }) } } }
