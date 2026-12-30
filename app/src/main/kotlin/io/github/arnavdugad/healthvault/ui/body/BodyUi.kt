package io.github.arnavdugad.healthvault.ui.body

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.LabGroup
import io.github.arnavdugad.healthvault.core.lab.Place
import io.github.arnavdugad.healthvault.core.lab.PlaceLook
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.core.lab.outside
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.labs.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import kotlinx.coroutines.delay
import java.time.LocalDate

val Place.icon get() = when (this) { Place.BLOOD -> R.drawable.ic_droplet; Place.HEART -> R.drawable.ic_heart; Place.LUNGS -> R.drawable.ic_lungs; Place.LIVER -> R.drawable.ic_liver; Place.KIDNEYS -> R.drawable.ic_kidney; Place.THYROID -> R.drawable.ic_thyroid; Place.PANCREAS -> R.drawable.ic_wheat; Place.GUT -> R.drawable.ic_vitamins; Place.BONES -> R.drawable.ic_bone; Place.DEFENCES -> R.drawable.ic_thermometer; Place.URINE -> R.drawable.ic_test_pipe }
val Place.res get() = when (this) { Place.BLOOD -> R.string.blood; Place.HEART -> R.string.heart; Place.LUNGS -> R.string.lungs; Place.LIVER -> R.string.liver; Place.KIDNEYS -> R.string.kidneys; Place.THYROID -> R.string.thyroid; Place.PANCREAS -> R.string.sugar_and_pancreas; Place.GUT -> R.string.vitamins_and_iron; Place.BONES -> R.string.bones; Place.DEFENCES -> R.string.inflammation; Place.URINE -> R.string.urine }
/** What the part does, in general words. It says nothing about the person. */
private val Place.about get() = when (this) {
    Place.BLOOD -> R.string.carries_oxygen_fights_germs_and_closes_wound
    Place.HEART -> R.string.pumps_blood_through_the_body_cholesterol_and
    Place.LUNGS -> R.string.bring_oxygen_into_the_blood_an_oximeter_on_a
    Place.LIVER -> R.string.cleans_the_blood_and_makes_proteins_its_enzy
    Place.KIDNEYS -> R.string.filter_the_blood_and_keep_water_and_salts_in
    Place.THYROID -> R.string.a_small_gland_in_the_neck_that_sets_the_pace
    Place.PANCREAS -> R.string.makes_insulin_which_controls_blood_sugar_and
    Place.GUT -> R.string.takes_vitamins_and_iron_out_of_food
    Place.BONES -> R.string.store_calcium_and_phosphate_these_minerals_a
    Place.DEFENCES -> R.string.lymph_nodes_and_white_cells_fight_infection
    Place.URINE -> R.string.carries_away_what_the_kidneys_filter_out_and
}
val MeasureKind.place get() = when (this) { MeasureKind.BLOOD_PRESSURE, MeasureKind.HEART_RATE -> Place.HEART; MeasureKind.OXYGEN -> Place.LUNGS; MeasureKind.GLUCOSE -> Place.PANCREAS; MeasureKind.TEMPERATURE -> Place.DEFENCES; MeasureKind.WEIGHT, MeasureKind.CUSTOM -> null }

/** What is known about one person on one day, sorted by part of the body. */
class BodyState(val series: List<List<LabResult>>, val home: List<Measurement>) {
    private val parts = series.groupBy { Place.of(it[0].analyte?.group ?: LabGroup.OTHER) }
    val latest = series.map { it[0] }
    val homeAt = home.groupBy { it.kind.place }
    val looks: Map<Place, PlaceLook> = Place.entries.mapNotNull { p -> val l = parts[p].orEmpty(); if (l.isEmpty() && homeAt[p].isNullOrEmpty()) null else p to PlaceLook.of(l.map { it[0].rangeStatus }) }.toMap()
    val outside = series.filter { it[0].rangeStatus.outside }
    val pulse = home.firstOrNull { it.kind == MeasureKind.HEART_RATE }?.value?.takeIf { it in 40.0..180.0 }
    fun at(p: Place?) = parts[p].orEmpty().sortedWith(compareBy({ !it[0].rangeStatus.outside }, { it[0].name }))
}
fun bodyOf(labs: List<LabResult>, measures: List<Measurement>, who: String, until: Long = Long.MAX_VALUE) = BodyState(labs.filter { it.profileId == who && it.day <= until }.groupBy { it.seriesKey }.values.toList(), measures.filter { it.profileId == who && it.day <= until }.groupBy { it.kind to it.name }.values.map { it.first() })
private fun PlaceLook.said(c: Context, home: Int) = listOfNotNull(if (tests > 0) c.resources.getQuantityString(R.plurals.tests_073a, tests, tests) else null, if (home > 0) c.resources.getQuantityString(R.plurals.readings_from_home, home, home) else null, if (outside > 0) c.resources.getQuantityString(R.plurals.outside_their_range, outside, outside) else null).joinToString(" · ")

/** The body of one person. Touching a part goes closer and lists its tests; the slider goes back through the years. */
@Composable
fun BodyScreen(r: Body, vm: HealthVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val on by vm.on.collectAsStateWithLifecycle(); val nav = LocalNav.current; val c = LocalContext.current; val who = s?.audience?.get(r.who); val h = LocalHapticFeedback.current
    var place by rememberSaveable { mutableStateOf(r.place?.let(Place::valueOf)) }; var at by rememberSaveable { mutableIntStateOf(-1) }; var play by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(place != null) { place = null }
    val days = remember(s, r.who) { s?.labs.orEmpty().filter { it.profileId == r.who }.map { it.day }.distinct().sorted() }; val i = if (at in days.indices) at else days.lastIndex; val past = i < days.lastIndex
    val body = remember(s, r.who, i, past) { bodyOf(s?.labs.orEmpty(), s?.measures.orEmpty(), r.who, if (past) days[i] else Long.MAX_VALUE) }
    // The row keeps its order while time runs, with what is outside today in front.
    val order = remember(s, r.who) { val now = bodyOf(s?.labs.orEmpty(), s?.measures.orEmpty(), r.who).looks; Place.entries.sortedBy { (now[it]?.outside ?: 0) == 0 } }
    LaunchedEffect(play) { if (play) { var k = if (past) i else 0; while (k <= days.lastIndex) { at = k; h.performHapticFeedback(HapticFeedbackType.SegmentTick); delay(1100); k++ }; at = -1; play = false } }
    val wide = windowSize.width >= 720.dp || windowSize.width > windowSize.height; val tall = windowSize.height
    fun choose(p: Place?) { h.performHapticFeedback(HapticFeedbackType.SegmentTick); place = if (p == place) null else p }
    val figure = @Composable { m: Modifier -> Box(m) {
        BodyFigure(body.looks, stringResource(R.string.a_drawing_of_the_body_the_parts_are_listed_b), Modifier.fillMaxSize().padding(vertical = 4.dp), place, pulse = body.pulse ?: 66.0) { choose(it) }
        androidx.compose.animation.AnimatedVisibility(place != null, Modifier.align(Alignment.TopEnd).padding(end = 12.dp), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) { RoundButton(R.drawable.ic_body, stringResource(R.string.show_the_whole_body), filled = true) { place = null } }
        if (days.size > 1) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp)) { Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton(if (play) R.drawable.ic_pause_f else R.drawable.ic_play_f, if (play) stringResource(R.string.pause) else stringResource(R.string.play_the_changes_over_time), filled = true) { play = !play }
            val label = if (past) stringResource(R.string.as_on, Format.long(c, days[i])) else stringResource(R.string.now); val said = stringResource(R.string.date_of_the_results)
            Slider(i.toFloat(), { v -> play = false; val n = Math.round(v); if (n != i) { h.performHapticFeedback(HapticFeedbackType.SegmentTick); at = if (n == days.lastIndex) -1 else n } }, Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = said; stateDescription = label }, valueRange = 0f..days.lastIndex.toFloat(), steps = (days.size - 2).coerceAtLeast(0))
            Text(label, Modifier.clip(RoundedCornerShape(10.dp)).background(cs.surfaceContainer).padding(horizontal = 10.dp, vertical = 5.dp), style = ty.labelMedium.digits)
        } }
    } }
    val sheet = @Composable { m: Modifier -> Column(m.clip(RoundedCornerShape(topStart = 26.dp, topEnd = if (wide) 0.dp else 26.dp, bottomStart = if (wide) 26.dp else 0.dp)).background(cs.surfaceContainer).then(if (wide) Modifier.fillMaxHeight() else Modifier).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) { order.filter { it in body.looks }.forEach { p -> key(p) { Part(p, body.looks.getValue(p), p == place) { choose(p) } } } }
        AnimatedContent(place, Modifier.weight(1f, wide), transitionSpec = { (fadeIn(tween(220, 80)) + slideInVertically(Motion.soft()) { it / 12 }) togetherWith fadeOut(tween(90)) }, label = "part") { p ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 18.dp)) {
                if (p == null) Overview(body, r.who, nav) else { val look = body.looks[p] ?: PlaceLook(0, 0, RangeStatus.UNKNOWN); val home = body.homeAt[p].orEmpty(); val name = text(p.res)
                    Column(Modifier.padding(horizontal = 18.dp)) { Text(name, Modifier.semantics { heading() }, style = ty.headlineSmall); look.said(c, home.size).let { if (it.isNotEmpty()) Text(it, style = ty.titleSmall, color = cs.onSurfaceVariant) }; Text(text(p.about) + if (p == Place.HEART && body.pulse != null) " " + stringResource(R.string.on_this_drawing_it_beats_times_a_minute_as_i, Format.number(body.pulse, 0)) else "", Modifier.padding(top = 6.dp, bottom = 6.dp), cs.onSurfaceVariant, style = ty.bodySmall) }
                    if (body.at(p).isEmpty() && home.isEmpty()) Text(stringResource(R.string.nothing_was_known_here_yet_on_this_day), Modifier.padding(18.dp), style = ty.bodyMedium)
                    body.at(p).forEach { l -> Hairline(); SeriesRow(l, null) { nav.go(Test(r.who, l[0].seriesKey)) } }; home.forEach { x -> Hairline(); HomeRow(x) { nav.go(Measures(r.who, x.kind.name, x.name)) } }
                    if (on == true && !past && who != null) { val question = stringResource(R.string.how_are_the_latest_results_of, name.lowercase(), who.name); SoftButton(stringResource(R.string.ask_arnav_ai_about_this), Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 12.dp), R.drawable.ic_spark) { nav.go(AskAi(question)) } }
                }
            }
        }
    } }
    Column(Modifier.fillMaxSize().background(cs.background)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = nav::back); Column(Modifier.weight(1f).padding(start = 4.dp)) { Text(stringResource(R.string.body_map), Modifier.semantics { heading() }, style = ty.titleLarge, maxLines = 1); if (who != null) Text(who.name, style = ty.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        if (s == null) return@Column
        if (who == null) { Empty(R.drawable.ic_lock, stringResource(R.string.hidden), stringResource(R.string.open_this_person_from_the_family_screen_firs)); return@Column }
        if (body.looks.isEmpty() && !past) { Empty(R.drawable.ic_body, stringResource(R.string.nothing_to_show_yet), stringResource(R.string.confirmed_laboratory_results_and_readings_fr), action = stringResource(R.string.add_a_report)) { nav.go(Scan) }; return@Column }
        if (wide) Row(Modifier.fillMaxSize()) { figure(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding()); sheet(Modifier.weight(1f)) }
        else { figure(Modifier.weight(1f).fillMaxWidth().padding(bottom = 6.dp)); sheet(Modifier.fillMaxWidth().heightIn(max = tall * 0.44f)) }
    }
}
@Composable private fun Part(p: Place, look: PlaceLook, on: Boolean, click: () -> Unit) { val (fg, soft) = look.status.colors(); val bg by animateColorAsState(if (on) cs.onSurface else if (look.outside > 0) soft else cs.surfaceContainerHigh, label = "part"); val ink = if (on) cs.surface else cs.onSurface; val said = text(look.status.res); val view = remember { BringIntoViewRequester() }; LaunchedEffect(on) { if (on) view.bringIntoView() }
    Row(Modifier.bringIntoViewRequester(view).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(bg).selectable(on, role = Role.Tab, onClick = click).semantics { stateDescription = said }.padding(horizontal = 13.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(p.icon, tint = if (on) cs.surface else fg, size = 20.dp); Text(text(p.res), style = ty.titleSmall, color = ink); if (look.outside > 0) Icon(look.status.icon, tint = if (on) cs.surface else fg, size = 16.dp) } }
@Composable private fun Overview(b: BodyState, who: String, nav: Nav) { val other = b.at(null)
    Column(Modifier.padding(horizontal = 18.dp)) { if (b.latest.isNotEmpty()) { Text(if (b.outside.isEmpty()) stringResource(R.string.nothing_is_outside_its_laboratorys_range) else pluralStringResource(R.plurals.latest_results_are_outside_their_laboratorys, b.outside.size, b.outside.size), Modifier.semantics { heading() }, style = ty.titleMedium); Tally(b.latest, Modifier.padding(top = 10.dp)) }
        Text(stringResource(R.string.touch_a_part_to_see_its_tests_parts_without), Modifier.padding(top = 10.dp, bottom = 8.dp), cs.onSurfaceVariant, style = ty.bodySmall) }
    b.outside.sortedByDescending { it[0].day }.forEach { l -> Hairline(); SeriesRow(l, null) { nav.go(Test(who, l[0].seriesKey)) } }
    val rest = other.filter { it !in b.outside }; val home = b.homeAt[null].orEmpty(); if (rest.isNotEmpty() || home.isNotEmpty()) { Text(stringResource(R.string.not_on_the_drawing), Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }, style = ty.titleMedium); rest.forEach { l -> Hairline(); SeriesRow(l, null) { nav.go(Test(who, l[0].seriesKey)) } }; home.forEach { x -> Hairline(); HomeRow(x) { nav.go(Measures(who, x.kind.name, x.name)) } } } }
@Composable private fun HomeRow(m: Measurement, click: () -> Unit) { val c = LocalContext.current; Item(m.title, sub = stringResource(R.string.at_home, Format.relative(c, LocalDate.ofEpochDay(m.day))), icon = m.kind.icon, onClick = click, trailing = { Value(m.shown, m.unit) }) }

/** The way in from the Health tab: one living figure for one person, a small one each for several. */
@Composable
fun BodyCard(people: List<Profile>, labs: List<LabResult>, measures: List<Measurement>, nav: Nav, modifier: Modifier = Modifier, bleed: androidx.compose.ui.unit.Dp = 0.dp) {
    val c = LocalContext.current; val bodies = remember(people, labs, measures) { people.map { it to bodyOf(labs, measures, it.id) }.filter { it.second.looks.isNotEmpty() } }; if (bodies.isEmpty()) return
    if (people.size == 1) { val (p, b) = bodies[0]; Panel(modifier.fillMaxWidth(), onClick = { nav.go(Body(p.id)) }, padding = PaddingValues(start = 8.dp, end = 18.dp, top = 12.dp, bottom = 0.dp)) { Row(verticalAlignment = Alignment.CenterVertically) {
        BodyFigure(b.looks, stringResource(R.string.body_map), Modifier.size(150.dp, 206.dp), marks = 1.35f, pulse = b.pulse ?: 66.0)
        Column(Modifier.weight(1f).padding(start = 12.dp, bottom = 12.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.body_map), Modifier.weight(1f), style = ty.titleLarge); Icon(R.drawable.ic_chevron_right, tint = cs.outline, size = 20.dp) }
            val out = b.looks.filter { it.value.outside > 0 }.keys.toList(); Text(if (out.isEmpty()) stringResource(R.string.every_part_with_a_result_is_within_its_range) else stringResource(R.string.these_parts_have_results_outside_their_range), Modifier.padding(top = 4.dp), cs.onSurfaceVariant, style = ty.bodySmall)
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) { out.take(3).forEach { k -> val look = b.looks.getValue(k); val (fg, bg) = look.status.colors(); Tag(text(k.res), icon = look.status.icon, fg = fg, bg = bg) }; if (out.size > 3) Text(pluralStringResource(R.plurals.and_more, out.size - 3, out.size - 3), style = ty.labelMedium, color = cs.onSurfaceVariant) } }
    } } } else Row(modifier.bleed(bleed).horizontalScroll(rememberScrollState()).padding(horizontal = bleed), Arrangement.spacedBy(10.dp)) { bodies.forEach { (p, b) -> val n = b.outside.size; val said = if (n == 0) stringResource(R.string.all_within_range) else pluralStringResource(R.plurals.outside, n, n)
        Panel(Modifier.width(132.dp), onClick = { nav.go(Body(p.id)) }, padding = PaddingValues(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 12.dp)) { BodyFigure(b.looks, stringResource(R.string.body_map), Modifier.fillMaxWidth().height(150.dp), live = false, marks = 1.6f); Text(p.name.substringBefore(' '), Modifier.padding(top = 4.dp).align(Alignment.CenterHorizontally), style = ty.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(said, Modifier.align(Alignment.CenterHorizontally), style = ty.bodySmall, color = cs.onSurfaceVariant, maxLines = 1) } } }
}
