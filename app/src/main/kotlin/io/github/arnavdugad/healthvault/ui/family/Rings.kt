package io.github.arnavdugad.healthvault.ui.family

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import kotlinx.coroutines.delay
import java.time.LocalDate

/** How much of something is done. An empty one has nothing to do. */
data class Loop(val done: Int, val of: Int) { val share get() = if (of == 0) 0f else done.toFloat() / of; val open get() = of - done; val closed get() = of > 0 && done == of }
/** Something to be done on a day: a vaccine, a follow-up or a visit. */
data class Due(val icon: Int, val title: String, val day: Long, val route: Any, val follow: Boolean = false)
/** What is open for one person today. Results count while they wait to be compared with their report. */
data class PersonDay(val doses: List<DueDose>, val due: List<Due>, val checks: Loop, val results: Loop, val waiting: List<Pair<Document, Int>>, /** Doses of the last seven days, today last. */ val week: List<Loop>) {
    val taken = Loop(doses.count { it.state == DoseState.TAKEN }, doses.size); val open get() = doses.count { it.state == null || it.state == DoseState.MISSED } + due.count { it.day <= LocalDate.now().toEpochDay() + 7 } + waiting.size
    val next get() = doses.firstOrNull { it.state == null }
}
private const val AHEAD = 30
fun personDay(who: String, today: LocalDate, meds: List<Medication>, log: List<Dose>, vaccines: List<Vaccination>, visits: List<Appointment>, labs: List<LabResult>, documents: List<Document>, waiting: List<Waiting>): PersonDay {
    val t = today.toEpochDay(); val mine = meds.filter { it.profileId == who }; val my = visits.filter { it.profileId == who }; fun day(a: Appointment) = Format.zoned(a.at).toLocalDate().toEpochDay()
    val shots = vaccines.filter { it.profileId == who }
    val due = (shots.filter { it.day == null && it.dueDay != null && it.dueDay <= t + AHEAD }.map { Due(R.drawable.ic_vaccine, it.vaccine, it.dueDay!!, Vaccines) } + my.filter { a -> a.state == VisitState.PLANNED && day(a) in t..t + AHEAD }.map { Due(R.drawable.ic_calendar, it.title, day(it), VisitView(it.id)) } +
        my.filter { a -> a.state == VisitState.DONE && a.followUpDay != null && a.followUpDay in t - 14..t + AHEAD && my.none { it.id != a.id && it.at > a.at && it.state != VisitState.CANCELLED } }.map { Due(R.drawable.ic_calendar_due, it.title, it.followUpDay!!, VisitView(it.id), true) }).sortedBy { it.day }
    val done = shots.count { it.day != null && it.day in t - AHEAD..t } + my.count { it.state == VisitState.DONE && day(it) in t - AHEAD..t }
    val docs = documents.filter { it.profileId == who }.associateBy { it.id }; val wait = waiting.mapNotNull { w -> docs[w.documentId]?.let { it to w.n } }; val checked = labs.count { it.profileId == who && it.day >= t - 90 }
    val ids = mine.map { it.id }.toSet(); val mylog = log.filter { it.medicationId in ids }.groupBy { it.day }
    fun doses(d: LocalDate) = dosesOn(d, mine, mylog[d.toEpochDay()].orEmpty())
    return PersonDay(doses(today), due, Loop(done, done + due.size), Loop(checked, checked + wait.sumOf { it.second }), wait, (6L downTo 0L).map { b -> doses(today.minusDays(b)).let { l -> Loop(l.count { it.state == DoseState.TAKEN }, l.size) } })
}

private val violet @Composable get() = meaning.people[7].second
/** Three rings, from the outside: doses of today, checks that are due, results that are confirmed. They close when there is nothing left to do. */
@Composable fun Rings(d: PersonDay, size: Dp, modifier: Modifier = Modifier, order: Int = 0, inside: @Composable () -> Unit) {
    val loops = listOf(d.taken to cs.primary, d.checks to cs.tertiary, d.results to violet); val at = remember { List(3) { Animatable(0f) } }; val dark = meaning.dark
    loops.forEachIndexed { i, (l, _) -> LaunchedEffect(l.share) { if (at[i].value == 0f) delay(90L * i + 70L * order); at[i].animateTo(l.share, Motion.calm()) } }
    Box(modifier.size(size), Alignment.Center) { Canvas(Modifier.fillMaxSize()) { val w = this.size.minDimension * 0.072f; val gap = w * 0.36f
        loops.forEachIndexed { i, (l, c) -> val o = w / 2 + i * (w + gap); val box = Size(this.size.width - 2 * o, this.size.height - 2 * o); val v = at[i].value
            drawArc(c.copy(alpha = if (l.of == 0) 0.10f else if (dark) 0.24f else 0.17f), 0f, 360f, false, Offset(o, o), box, style = Stroke(if (l.of == 0) w * 0.4f else w))
            if (v > 0.004f) drawArc(c, -90f, 360f * v, false, Offset(o, o), box, style = Stroke(w, cap = StrokeCap.Round)) } }; inside() }
}
@Composable private fun Legend(icon: Int, tint: Color, text: String, done: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) { Icon(if (done) R.drawable.ic_check else icon, tint = tint, size = 18.dp); Text(text, Modifier.padding(start = 9.dp), style = ty.bodyMedium) }
@Composable fun doseWords(l: Loop) = if (l.of == 0) stringResource(R.string.no_doses_today) else if (l.closed) pluralStringResource(R.plurals.all_doses_taken, l.of, l.of) else stringResource(R.string.of_doses_taken, "${l.done}", "${l.of}")
@Composable fun checkWords(d: PersonDay): String { val n = d.due.size; val late = d.due.count { it.day < LocalDate.now().toEpochDay() }; return if (n == 0) stringResource(R.string.nothing_due_soon) else if (late > 0) pluralStringResource(R.plurals.checks_are_overdue, late, late) else pluralStringResource(R.plurals.checks_in_the_next_30_days, n, n) }
@Composable fun resultWords(d: PersonDay): String { val n = d.waiting.sumOf { it.second }; return if (n == 0) (if (d.results.of == 0) stringResource(R.string.no_new_results) else stringResource(R.string.all_results_confirmed)) else pluralStringResource(R.plurals.results_to_confirm, n, n) }

/** The whole family in one line: what is open today. */
@Composable fun FamilyToday(days: List<PersonDay>) { val open = days.sumOf { it.open }; val doses = Loop(days.sumOf { it.taken.done }, days.sumOf { it.taken.of }); val due = days.sumOf { it.due.size }; val wait = days.sumOf { d -> d.waiting.sumOf { it.second } }
    Panel(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(if (open == 0) R.drawable.ic_circle_check else R.drawable.ic_checklist, tint = cs.primary); Text(if (open == 0) stringResource(R.string.everybody_is_up_to_date) else pluralStringResource(R.plurals.things_are_open_this_week, open, open), Modifier.padding(start = 12.dp).semantics { heading() }, style = ty.titleLarge) }
        FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(20.dp), Arrangement.spacedBy(10.dp)) { @Composable fun one(n: String, label: String, c: Color) = Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(5.dp, 34.dp).background(c, CircleShape)); Column(Modifier.padding(start = 10.dp)) { Text(n, style = ty.titleLarge.digits); Text(label, style = ty.labelMedium, color = cs.onSurfaceVariant) } }
            one(if (doses.of == 0) "0" else "${doses.done}/${doses.of}", stringResource(R.string.doses_today), cs.primary); one("$due", stringResource(R.string.checks_due), cs.tertiary); one("$wait", stringResource(R.string.results_to_confirm), violet) } }
}

/** One person: the rings with what they mean in words, and the next dose to tick off. */
@Composable fun PersonCard(p: Profile, s: FamilyState, d: PersonDay, order: Int, open: () -> Unit, day: () -> Unit, log: (DueDose, DoseState?) -> Unit, hide: () -> Unit) { val c = LocalContext.current; val h = LocalHapticFeedback.current; val now = System.currentTimeMillis()
    Panel(Modifier.fillMaxWidth().animateContentSize(Motion.quick()), onClick = open, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { val said = stringResource(R.string.the_day_of, p.name)
            Box(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = day).semantics { contentDescription = said }) { Rings(d, 122.dp, order = order) { Avatar(p, 62.dp) } }
            Column(Modifier.weight(1f).padding(start = 16.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(p.name, style = ty.titleLarge); Text(listOfNotNull(text(p.relation.res), p.birthDay?.let { Format.age(c, it) }, p.bloodGroup).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant) }; if (p.locked) RoundButton(R.drawable.ic_lock_open, stringResource(R.string.hide_again), onClick = hide) }
                Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(5.dp)) { Legend(R.drawable.ic_pill, cs.primary, doseWords(d.taken), d.taken.closed); Legend(R.drawable.ic_calendar, cs.tertiary, checkWords(d), d.due.isEmpty() && d.checks.closed); Legend(R.drawable.ic_flask, violet, resultWords(d), d.results.closed) } } }
        d.next?.let { x -> Row(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh).padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("${x.medication.name} ${x.medication.strength}".trim(), style = ty.titleSmall); Text(Format.time(c, x.minute), style = ty.bodySmall.digits, color = cs.onSurfaceVariant) }
            RoundButton(R.drawable.ic_circle_check, stringResource(R.string.is_taken, x.medication.name), tint = cs.primary) { h.performHapticFeedback(HapticFeedbackType.Confirm); log(x, DoseState.TAKEN) } } }
        val alert = s.facts.filter { it.profileId == p.id && it.kind == FactKind.ALLERGY }; if (alert.isNotEmpty()) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { Icon(R.drawable.ic_alert, tint = cs.tertiary, size = 18.dp); Text(stringResource(R.string.allergies_81f0, alert.joinToString { it.title }), style = ty.bodySmall, color = cs.tertiary) }
        s.visits.filter { it.profileId == p.id && it.state == VisitState.PLANNED && it.at > now }.minByOrNull { it.at }?.let { v -> Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { Icon(R.drawable.ic_calendar, tint = cs.onSurfaceVariant, size = 18.dp); Text("${v.title}, ${Format.dateTime(c, v.at)}", style = ty.bodySmall, color = cs.onSurfaceVariant) } }
    }
}

/** Everything behind the rings of one person, where each thing can be done at once. */
@Composable fun DaySheet(p: Profile, d: PersonDay, nav: Nav, close: () -> Unit, log: (DueDose, DoseState?) -> Unit) { val c = LocalContext.current; val h = LocalHapticFeedback.current; fun go(r: Any) { close(); nav.go(r) }
    Sheet(stringResource(R.string.the_day_of, p.name.substringBefore(' ')), close) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) { Rings(d, 190.dp) { Avatar(p, 92.dp) } }
        SectionTitle(doseWords(d.taken))
        if (d.doses.isNotEmpty()) Group { d.doses.forEachIndexed { i, x -> if (i > 0) Hairline(); val on = x.state == DoseState.TAKEN; val name = "${x.medication.name} ${x.medication.strength}".trim(); Item(name, sub = listOf(Format.time(c, x.minute), text(x.state.res)).joinToString(" · "), icon = R.drawable.ic_pill, trailing = { RoundButton(if (on) R.drawable.ic_circle_check else R.drawable.ic_circle_dashed, if (on) stringResource(R.string.is_not_taken, name) else stringResource(R.string.is_taken, name), tint = if (on) cs.primary else cs.outline) { h.performHapticFeedback(HapticFeedbackType.Confirm); log(x, if (on) null else DoseState.TAKEN) } }) } }
        if (d.week.any { it.of > 0 }) Week(d.week)
        SectionTitle(checkWords(d)); if (d.due.isNotEmpty()) Group { d.due.forEachIndexed { i, x -> if (i > 0) Hairline(58.dp); Item(if (x.follow) stringResource(R.string.follow_up, x.title) else x.title, sub = Format.inDays(c, LocalDate.ofEpochDay(x.day)), icon = x.icon, tint = cs.tertiary, onClick = { go(x.route) }) } }
        SectionTitle(resultWords(d)); if (d.waiting.isNotEmpty()) Group { d.waiting.forEachIndexed { i, (x, n) -> if (i > 0) Hairline(58.dp); Item(x.name(), sub = pluralStringResource(R.plurals.results_to_confirm, n, n), icon = R.drawable.ic_flask, tint = violet, onClick = { go(Results(x.id)) }) } }
        SoftButton(stringResource(R.string.open_the_page_of, p.name.substringBefore(' ')), Modifier.fillMaxWidth()) { go(PersonView(p.id)) }
    }
}
/** Doses taken on each of the last seven days. */
@Composable private fun Week(w: List<Loop>) { val c = LocalContext.current; val today = LocalDate.now(); val said = stringResource(R.string.doses_taken_in_the_last_seven_days, w.joinToString { if (it.of == 0) "–" else "${it.done}/${it.of}" }); val go = remember { Animatable(0f) }; LaunchedEffect(Unit) { go.animateTo(1f, Motion.calm()) }
    Panel(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = said }) { Text(stringResource(R.string.last_seven_days), style = ty.titleSmall, color = cs.onSurfaceVariant); Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { w.forEachIndexed { i, l -> val d = today.minusDays(6L - i); val fill = cs.primary; val back = cs.surfaceContainerHighest
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Canvas(Modifier.width(16.dp).height(64.dp)) { val r = androidx.compose.ui.geometry.CornerRadius(size.width / 2); drawRoundRect(back, cornerRadius = r); val v = l.share * go.value; if (v > 0f) { val y = (size.height * v).coerceAtLeast(size.width); drawRoundRect(fill, Offset(0f, size.height - y), Size(size.width, y), r) } }
            Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Format.locale(c)), Modifier.padding(top = 6.dp), if (i == 6) cs.primary else cs.onSurfaceVariant, style = ty.labelMedium, textAlign = TextAlign.Center); Text(if (l.of == 0) "–" else "${l.done}/${l.of}", style = ty.labelSmall.digits, color = cs.onSurfaceVariant, maxLines = 1) } } } } }
