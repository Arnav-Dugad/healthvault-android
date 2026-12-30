package io.github.arnavdugad.healthvault.ui.story

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ai.Mind
import io.github.arnavdugad.healthvault.ai.Phase
import io.github.arnavdugad.healthvault.ai.Reply
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.core.lab.Shift
import io.github.arnavdugad.healthvault.core.lab.Shifts
import io.github.arnavdugad.healthvault.core.lab.Trends
import io.github.arnavdugad.healthvault.core.lab.Units
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.assistant.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.labs.Tally
import io.github.arnavdugad.healthvault.ui.labs.change
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.abs

/** One test in this report next to the time before. [series] is everything up to this report, newest first. */
data class Moved(val now: LabResult, val before: LabResult, val shift: Shift, val series: List<LabResult>) { val percent = Trends.compare(before.point()!!, now.point()!!, now.code).percent }
data class StoryState(val document: Document, val who: Profile?, val results: List<LabResult>, val moved: List<Moved>, val visit: Appointment?) {
    val better = moved.filter { it.shift.better }.sortedByDescending { it.shift == Shift.ENTERED }; val worse = moved.filter { it.shift.worse }.sortedByDescending { it.shift == Shift.LEFT }
    /** The test that changed most and has a curve to show. */ val mover = moved.filter { it.series.size > 1 && abs(it.percent ?: 0.0) >= 5 }.maxByOrNull { abs(it.percent!!) + if (it.series.size > 2) 15 else 0 }
}
@HiltViewModel
class StoryVm @Inject constructor(documents: Documents, labs: Labs, private val care: Care, private val mind: Mind, private val settings: Settings, people: People, messages: Messages) : Vm(messages) {
    private val id = MutableStateFlow<String?>(null); private var job: Job? = null
    val state = id.filterNotNull().flatMapLatest { i -> combine(documents.watch(i), labs.ofDocument(i), labs.confirmed, care.appointments, people.now) { d, l, all, visits, a ->
        if (d == null || a[d.profileId] == null) return@combine null; val here = l.filter { it.status != Verification.PENDING }; val now = System.currentTimeMillis()
        val moved = here.filter { it.point() != null }.distinctBy { it.seriesKey }.mapNotNull { x -> val old = all.filter { it.profileId == x.profileId && it.seriesKey == x.seriesKey && it.documentId != d.id && it.day < x.day && it.point() != null && Units.same(it.unit, x.unit) }.sortedByDescending { it.day }; old.firstOrNull()?.let { b -> Moved(x, b, Shifts.of(b.point()!!, x.point()!!), listOf(x) + old) } }
        StoryState(d, a[d.profileId], here, moved, visits.filter { it.profileId == d.profileId && it.state == VisitState.PLANNED && it.at > now }.minByOrNull { it.at }) } }.keep()
    val on = mind.on.keep(); val prefs = settings.state; val live = MutableStateFlow<Reply?>(null); /** Null until the model has thought of some. */ val questions = MutableStateFlow<List<String>?>(null); val thinking = MutableStateFlow(false)
    fun load(i: String) { id.value = i; act { settings.update { it.copy(stories = (it.stories + i).toList().takeLast(200).toSet()) } } }
    fun key(s: StoryState) = mind.key(s.results)
    /** The words are written while the first pages are being looked at. Then come the questions. */
    fun write(s: StoryState) { if (job != null) return; job = act { try { if (s.document.insight?.from != key(s)) mind.explain(s.document).collect { live.value = it }; if (s.who != null) { thinking.value = true; questions.value = mind.questions(s.who, s.visit, null, s.document) } } finally { thinking.value = false; if (live.value?.phase != Phase.DONE) live.value = null; if (questions.value == null) questions.value = emptyList() } } }
    fun note(v: Appointment, q: String) = act { care.save(v.copy(questions = v.questions + Check(q))) }
}

private enum class Leaf { COVER, BETTER, WORSE, STEADY, MOVER, WORDS, ASK }
/** A report told in a few pages. Nothing moves on by itself: everybody reads at their own pace. */
@Composable
fun StoryScreen(r: Story, vm: StoryVm = hiltViewModel()) {
    LaunchedEffect(r.id) { vm.load(r.id) }; val nav = LocalNav.current; val s = vm.state.collectAsStateWithLifecycle().value; val on by vm.on.collectAsStateWithLifecycle(); val prefs by vm.prefs.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope()
    LaunchedEffect(on, s != null) { if (on == true && s != null && s.results.isNotEmpty()) vm.write(s) }
    if (s == null) { Box(Modifier.fillMaxSize().background(cs.background)); return }
    val words = on == true || s.document.insight?.from?.isNotEmpty() == true
    val leaves = remember(s.better.size, s.worse.size, s.mover?.now?.id, words, on, prefs?.aiOffer, s.moved.size) { buildList { add(Leaf.COVER); if (s.better.isNotEmpty()) add(Leaf.BETTER); if (s.worse.isNotEmpty()) add(Leaf.WORSE); if (s.better.isEmpty() && s.worse.isEmpty()) add(Leaf.STEADY); if (s.mover != null) add(Leaf.MOVER); if (words || prefs?.aiOffer == true) add(Leaf.WORDS); if (on == true) add(Leaf.ASK) } }
    val pager = rememberPagerState { leaves.size }; val tones = leaves.map { when (it) { Leaf.COVER, Leaf.WORDS -> cs.primary; Leaf.BETTER, Leaf.STEADY -> meaning.within; Leaf.WORSE -> meaning.above; Leaf.MOVER -> meaning.below; Leaf.ASK -> cs.tertiary } }
    val last = pager.currentPage == leaves.lastIndex; fun out() = nav.swap(Report(r.id))
    Box(Modifier.fillMaxSize().background(cs.background)) {
        Glow(pager, tones)
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) { Steps(pager, leaves.size, tones, Modifier.weight(1f)); Spacer(Modifier.width(10.dp)); RoundButton(R.drawable.ic_x, stringResource(R.string.close), onClick = nav::back) }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1) { i -> val shown = pager.settledPage == i || pager.currentPage == i; val g = gutter
                Column(Modifier.fillMaxSize().graphicsLayer { val o = (pager.currentPage - i) + pager.currentPageOffsetFraction; val k = abs(o).coerceIn(0f, 1f); alpha = 1f - k * 0.6f; scaleX = 1f - k * 0.06f; scaleY = scaleX }.verticalScroll(rememberScrollState()).padding(horizontal = g).padding(top = 18.dp, bottom = 24.dp).widthIn(max = 640.dp)) {
                    when (leaves[i]) { Leaf.COVER -> Cover(s, shown); Leaf.BETTER -> MovedPage(stringResource(R.string.what_improved), pluralStringResource(R.plurals.results_came_closer_to_the_range_this_labora, s.better.size, s.better.size), s.better, R.drawable.ic_trending_up, meaning.within, shown, nav); Leaf.WORSE -> MovedPage(stringResource(R.string.what_slipped), pluralStringResource(R.plurals.results_moved_away_from_the_range_this_labor, s.worse.size, s.worse.size), s.worse, R.drawable.ic_trending_down, meaning.above, shown, nav)
                        Leaf.STEADY -> Steady(s, shown); Leaf.MOVER -> Mover(s.mover!!, shown, nav); Leaf.WORDS -> Words(s, vm, words, shown, nav); Leaf.ASK -> Asking(s, vm, shown, nav) } }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) { if (last) PrimaryButton(stringResource(R.string.see_the_whole_report), Modifier.weight(1f), R.drawable.ic_report, onClick = ::out) else PrimaryButton(stringResource(R.string.next), Modifier.weight(1f)) { scope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = Motion.soft()) } } }
        }
    }
}
/** Soft light in the colour of the page. It wanders slowly and changes over while swiping. */
@Composable private fun Glow(pager: PagerState, tones: List<Color>) { val t = rememberInfiniteTransition(label = "glow"); val a by t.animateFloat(0f, 1f, infiniteRepeatable(tween(11_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a"); val strong = if (meaning.dark) 0.30f else 0.20f
    Box(Modifier.fillMaxSize().drawBehind { val p = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, tones.lastIndex.toFloat()); val i = p.toInt().coerceAtMost(tones.lastIndex); val c = lerp(tones[i], tones[(i + 1).coerceAtMost(tones.lastIndex)], p - i); val w = size.width
        val one = Offset(w * (0.05f + 0.35f * a), size.height * 0.10f); val two = Offset(w * (1.05f - 0.3f * a), size.height * (0.62f + 0.12f * a)); drawRect(Brush.radialGradient(listOf(c.copy(alpha = strong), c.copy(alpha = 0f)), one, w * 1.05f)); drawRect(Brush.radialGradient(listOf(c.copy(alpha = strong * 0.7f), c.copy(alpha = 0f)), two, w * 0.9f)) }) }
@Composable private fun Steps(pager: PagerState, n: Int, tones: List<Color>, m: Modifier) { val rest = cs.onSurface.copy(alpha = 0.16f); val label = stringResource(R.string.page_of, "${pager.currentPage + 1}", "$n")
    Row(m.height(5.dp).semantics { contentDescription = label }, Arrangement.spacedBy(5.dp)) { repeat(n) { i -> Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(rest).drawBehind { val f = (pager.currentPage + pager.currentPageOffsetFraction - i + 1).coerceIn(0f, 1f); drawRect(tones[i], size = size.copy(width = size.width * f)) }) } } }
/** Parts of a page come one after another when it is opened. */
@Composable private fun Reveal(shown: Boolean, order: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) { val v = remember { Animatable(0f) }; LaunchedEffect(shown) { if (shown && v.value == 0f) { delay(70L * order); v.animateTo(1f, Motion.soft()) } }
    Box(modifier.graphicsLayer { alpha = v.value.coerceIn(0f, 1f); translationY = (1 - v.value) * 34.dp.toPx() }) { content() } }
@Composable private fun Title(t: String, sub: String?, shown: Boolean) { Reveal(shown, 0) { Text(t, Modifier.semantics { heading() }, style = ty.displaySmall) }; if (sub != null) Reveal(shown, 1) { Text(sub, Modifier.padding(top = 8.dp), cs.onSurfaceVariant, style = ty.bodyLarge) } }

@Composable private fun Cover(s: StoryState, shown: Boolean) { val c = LocalContext.current; val n = s.results.size
    if (s.who != null) Reveal(shown, 0) { Row(verticalAlignment = Alignment.CenterVertically) { Avatar(s.who, 44.dp); Column(Modifier.padding(start = 12.dp)) { Text(s.who.name, style = ty.titleMedium); Text(listOfNotNull(Format.long(c, s.document.day), s.document.hospital.ifBlank { null }).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant) } } }
    Reveal(shown, 1, Modifier.padding(top = 20.dp)) { Text(pluralStringResource(R.plurals.results_one_story, n, n), Modifier.semantics { heading() }, style = ty.displayMedium) }
    Bloom(s.results.map { if (it.rangeStatus == RangeStatus.DIFFERS) RangeStatus.ABOVE else it.rangeStatus }, Modifier.padding(vertical = 14.dp).fillMaxWidth().height(290.dp).clearAndSetSemantics { })
    Reveal(shown, 4) { Panel { Tally(s.results) } }
}
/** Tests that moved, each on its own range. The marker travels from the old value to the new one. */
@Composable private fun MovedPage(title: String, sub: String, l: List<Moved>, icon: Int, tone: Color, shown: Boolean, nav: Nav) {
    Reveal(shown, 0) { Icon(icon, tint = tone, size = 44.dp) }; Spacer(Modifier.height(12.dp)); Title(title, sub, shown); Spacer(Modifier.height(20.dp)); var all by remember { mutableStateOf(false) }
    Column(Modifier.animateContentSize(Motion.soft()), Arrangement.spacedBy(10.dp)) { l.take(if (all) 60 else 4).forEachIndexed { i, m -> Reveal(shown, 2 + i) { Panel(Modifier.fillMaxWidth(), onClick = { nav.go(Test(m.now.profileId, m.now.seriesKey)) }, padding = PaddingValues(16.dp)) {
        Beside(Modifier.fillMaxWidth(), { Value(m.now.valueText, m.now.unit) }) { Column { Text(m.now.name, style = ty.titleMedium); Text(stringResource(R.string.before, m.before.valueText), style = ty.bodySmall.digits, color = cs.onSurfaceVariant) } }
        RangeRail(m.now.value, m.now.range, m.now.rangeStatus, Modifier.padding(top = 8.dp), m.before.value, travel = true, go = shown); Text(text(m.shift.res), Modifier.padding(top = 4.dp), tone, style = ty.labelLarge) } } }
        if (l.size > 4 && !all) SoftButton(pluralStringResource(R.plurals.show_more, l.size - 4, l.size - 4), Modifier.fillMaxWidth()) { all = true } }
}
private val Shift.res get() = when (this) { Shift.ENTERED -> R.string.now_within_the_range; Shift.CLOSER -> R.string.closer_to_the_range; Shift.LEFT -> R.string.now_outside_the_range; Shift.FURTHER -> R.string.further_from_the_range; Shift.STILL_OUTSIDE -> R.string.still_outside_the_range; Shift.STAYED_WITHIN -> R.string.within_the_range_both_times; Shift.UNKNOWN -> R.string.no_range_to_compare }
@Composable private fun Steady(s: StoryState, shown: Boolean) { val fine = s.moved.count { it.shift == Shift.STAYED_WITHIN }; val out = s.moved.count { it.shift == Shift.STILL_OUTSIDE }
    Reveal(shown, 0) { Icon(R.drawable.ic_shield, tint = meaning.within, size = 44.dp) }; Spacer(Modifier.height(12.dp))
    if (s.moved.isEmpty()) Title(stringResource(R.string.the_first_of_its_kind), stringResource(R.string.none_of_these_tests_was_stored_before_the_ne), shown)
    else { Title(stringResource(R.string.nothing_changed_sides), stringResource(R.string.no_result_came_closer_to_its_range_or_moved), shown); Reveal(shown, 2, Modifier.padding(top = 20.dp)) { Group { if (fine > 0) Item(pluralStringResource(R.plurals.within_the_range_both_times, fine, fine), icon = R.drawable.ic_check, tint = meaning.within); if (fine > 0 && out > 0) Hairline(58.dp); if (out > 0) Item(pluralStringResource(R.plurals.still_outside_the_range, out, out), icon = R.drawable.ic_info, tint = meaning.above) } } }
}
@Composable private fun Mover(m: Moved, shown: Boolean, nav: Nav) { val c = LocalContext.current; val dots = remember(m) { m.series.mapNotNull { it.point() }.dots(m.now.code).first }; var at by remember(m) { mutableIntStateOf(dots.lastIndex) }; val d = dots[at.coerceIn(dots.indices)]
    Title(stringResource(R.string.the_biggest_move), null, shown); Reveal(shown, 1, Modifier.padding(top = 18.dp)) { Column { Text(m.now.name, style = ty.titleLarge, color = cs.onSurfaceVariant); Row(verticalAlignment = Alignment.Bottom) { Text(m.percent?.let { Format.signed(it, 0) + " %" }.orEmpty(), style = ty.displayLarge.digits); Text(stringResource(R.string.since_71df, Format.long(c, m.before.day)), Modifier.padding(start = 12.dp, bottom = 9.dp), cs.onSurfaceVariant, style = ty.bodyMedium) } } }
    if (shown) Reveal(true, 2, Modifier.padding(top = 16.dp)) { Panel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("${Format.number(d.value)} ${Units.shown(m.now.unit)}".trim(), style = ty.headlineSmall.digits); Text(Format.long(c, d.day), style = ty.bodySmall, color = cs.onSurfaceVariant) }; if (d.status != RangeStatus.UNKNOWN) StatusTag(d.status) }
        TrendChart(dots, Units.shown(m.now.unit), Modifier.padding(top = 12.dp), 230.dp, at, "${m.now.name}, " + pluralStringResource(R.plurals.values, dots.size, dots.size)) { at = it } } }
    Reveal(shown, 4, Modifier.padding(top = 14.dp)) { SoftButton(stringResource(R.string.open_this_test), icon = R.drawable.ic_arrow_up_right) { nav.go(Test(m.now.profileId, m.now.seriesKey)) } }
}
@Composable private fun Words(s: StoryState, vm: StoryVm, there: Boolean, shown: Boolean, nav: Nav) { val live by vm.live.collectAsStateWithLifecycle(); val old = s.document.insight?.takeIf { it.from == vm.key(s) }; val busy = live != null && live!!.phase != Phase.DONE; val text = live?.text?.ifBlank { null } ?: if (busy) "" else old?.summary.orEmpty()
    Reveal(shown, 0) { Orb(76.dp, Modifier.offset(x = (-8).dp), busy = busy) }; Title(stringResource(R.string.in_plain_words), null, shown); Spacer(Modifier.height(16.dp))
    if (!there) { Reveal(shown, 1) { Invite(stringResource(R.string.have_this_report_explained), stringResource(R.string.arnav_ai_can_put_these_results_into_plain_wo), nav) }; return }
    if (busy) Working(words(live!!.phase, live!!.facts.size)) else if (text.isBlank()) Text(if (live == null) stringResource(R.string.one_moment) else stringResource(R.string.nothing_could_be_written_that_agrees_with_th), color = cs.onSurfaceVariant, style = ty.bodyLarge)
    if (text.isNotBlank()) { Cited(text, Modifier.padding(top = if (busy) 14.dp else 0.dp).animateContentSize(Motion.quick()), busy, ty.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(500), lineHeight = ty.headlineMedium.lineHeight), spoken = readRange("story${s.document.id}"), open = { n -> live?.facts?.get(n)?.let(nav::open) }); if (!busy) Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) { Written(live?.brain ?: old?.model.orEmpty(), Modifier.weight(1f), live?.seconds ?: 0, live?.left ?: 0); ReadButton("story${s.document.id}", text) } }
}
@Composable private fun Asking(s: StoryState, vm: StoryVm, shown: Boolean, nav: Nav) { val q by vm.questions.collectAsStateWithLifecycle(); val busy by vm.thinking.collectAsStateWithLifecycle(); val c = LocalContext.current; val v = s.visit
    Reveal(shown, 0) { Icon(R.drawable.ic_stethoscope, tint = cs.tertiary, size = 44.dp) }; Spacer(Modifier.height(12.dp))
    Title(stringResource(R.string.what_to_ask), if (v != null) stringResource(R.string.tap_a_question_to_put_it_on_the_list_for, v.title, Format.dateTime(c, v.at)) else stringResource(R.string.questions_for_the_next_visit_thought_of_by_a), shown); Spacer(Modifier.height(20.dp)); val l = q
    if (l == null || busy) Working(stringResource(R.string.looking_for_good_questions_in_this_report)) else if (l.isEmpty()) Text(stringResource(R.string.the_records_gave_no_good_question_this_time), color = cs.onSurfaceVariant, style = ty.bodyLarge)
    else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { l.forEachIndexed { i, t -> val noted = v?.questions?.any { it.text == t } == true
        Reveal(shown, 2 + i) { Panel(Modifier.fillMaxWidth(), onClick = if (v != null && !noted) ({ vm.note(v, t) }) else null, padding = PaddingValues(16.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Text(t, Modifier.weight(1f).padding(end = 12.dp), style = ty.titleMedium); if (v != null) AnimatedContent(noted, label = "noted") { n -> Icon(if (n) R.drawable.ic_circle_check else R.drawable.ic_plus, if (n) stringResource(R.string.on_the_list) else stringResource(R.string.add_to_the_visit), tint = if (n) meaning.within else cs.tertiary) } } } } }
        if (v == null) SoftButton(stringResource(R.string.plan_a_visit), icon = R.drawable.ic_calendar_plus) { nav.go(VisitEdit()) } }
}
