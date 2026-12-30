package io.github.arnavdugad.healthvault.ui.assistant

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.animation.ValueAnimator
import android.graphics.RuntimeShader
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ai.*
import io.github.arnavdugad.healthvault.core.ai.Insight
import io.github.arnavdugad.healthvault.core.ai.Point
import io.github.arnavdugad.healthvault.core.ai.Rx
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.core.lab.Units
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.data.repo.point
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning

private const val ORB = """
uniform float2 size; uniform float t; uniform float e; layout(color) uniform half4 a; layout(color) uniform half4 b; layout(color) uniform half4 c;
half4 main(float2 p) {
    float2 u = (p - size * 0.5) / (min(size.x, size.y) * 0.5); float r = length(u); float w = atan(u.y, u.x);
    float edge = 0.80 + (sin(w * 3.0 + t * 1.1) * 0.020 + sin(w * 5.0 - t * 0.8) * 0.014) * (0.4 + e);
    float body = 1.0 - smoothstep(edge - 0.025, edge + 0.025, r); float z = sqrt(max(0.0, 1.0 - r * r / (edge * edge)));
    float2 q = u * (1.35 - 0.5 * z);
    float n = 0.5 + 0.5 * sin(q.x * 2.6 + sin(q.y * 2.2 + t * 0.9) * 1.4 + t * 0.6);
    float m = 0.5 + 0.5 * sin(q.y * 3.1 + sin(q.x * 1.9 - t * 0.7) * 1.6 - t * 0.4);
    half3 col = mix(a.rgb, b.rgb, half(n)); col = mix(col, c.rgb, half(m * m * 0.62 * (0.55 + 0.45 * n)));
    float light = pow(max(0.0, dot(normalize(float3(u.x, u.y, z + 0.15)), normalize(float3(-0.42, -0.62, 0.66)))), 7.0);
    col = clamp(col + half3(half(light * 0.42)) - half3(half((1.0 - z) * 0.10)), half3(0.0), half3(1.0));
    float glow = exp(-max(0.0, r - edge) * 9.0) * (0.20 + 0.16 * e) * smoothstep(1.0, 0.86, r) * (1.0 - body);
    float al = clamp(body + glow, 0.0, 1.0); half3 rgb = mix(a.rgb, col, half(body));
    return half4(rgb * half(al), half(al));
}"""

/** The sign for everything the model writes: a drop of colour that moves while it works. It rests when animations are switched off. */
@Composable fun Orb(size: Dp, modifier: Modifier = Modifier, moving: Boolean = true, busy: Boolean = false) {
    val shader = remember { RuntimeShader(ORB) }; val brush = remember(shader) { ShaderBrush(shader) }; val live = moving && remember { ValueAnimator.areAnimatorsEnabled() }
    val e = animateFloatAsState(if (busy) 1f else 0f, tween(700), label = "energy"); val time = remember { mutableFloatStateOf(3.2f) }
    LaunchedEffect(live) { if (live) { var last = 0L; while (true) withInfiniteAnimationFrameNanos { n -> if (last != 0L) time.floatValue += (n - last) / 1e9f * (0.55f + 1.35f * e.value); last = n } } }
    val dark = meaning.dark; val a = if (dark) Color(0xFF1C7F70) else Color(0xFF0B6B5F); val b = if (dark) Color(0xFF8FE3D2) else Color(0xFF5CC9B5); val c = if (dark) Color(0xFFF5B58C) else Color(0xFFF2A679)
    Canvas(modifier.size(size)) { shader.setFloatUniform("size", this.size.width, this.size.height); shader.setFloatUniform("t", time.floatValue); shader.setFloatUniform("e", e.value); shader.setColorUniform("a", a.toArgb()); shader.setColorUniform("b", b.toArgb()); shader.setColorUniform("c", c.toArgb()); drawRect(brush) }
}

private val CITE = Regex("\\s*\\[(\\d{1,3})]"); private val HALF = Regex("\\s*\\[[\\d,; ]*$")
/** The records an answer rests on, in the order they are named. */
fun cited(text: String): List<Int> = CITE.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().toList()

/** Text of the model. Every [3] becomes a small number that opens the record behind it; new words fade in while it writes. */
@Composable fun Cited(text: String, modifier: Modifier = Modifier, writing: Boolean = false, style: TextStyle = ty.bodyLarge, facts: Map<Int, Record> = emptyMap(), spoken: IntRange? = null, nav: Nav? = null, open: (Int) -> Unit) {
    val order = remember(text) { cited(text) }; val ink = cs.onSurface; val fg = cs.onPrimaryContainer; val bg = cs.primaryContainer; val lines = remember(text, writing) { (if (writing) HALF.replace(text, "") else text).lines().filter { it.isNotBlank() } }
    val marks = order.withIndex().associate { (i, n) -> "$n" to InlineTextContent(Placeholder((if (i > 8) 1.75 else 1.4).em, 1.2.em, PlaceholderVerticalAlign.TextCenter)) {
        val label = stringResource(R.string.record, "${i + 1}"); Box(Modifier.fillMaxSize().padding(horizontal = 1.5.dp).clip(CircleShape).background(bg).clickable(role = Role.Button) { open(n) }.semantics { contentDescription = label }, Alignment.Center) { Text("${i + 1}", style = ty.labelSmall.digits.copy(fontSize = style.fontSize * 0.68f, lineHeight = style.fontSize), color = fg, maxLines = 1) } } }
    val graphs = remember(text, writing, facts) { graphs(lines, writing, facts) }; val shade = cs.primaryContainer
    var place = 0; val starts = lines.map { l -> text.indexOf(l, place).also { place = maxOf(it, place) } }
    Column(modifier, Arrangement.spacedBy(10.dp)) { lines.forEachIndexed { i, raw -> key(i) { val bullet = raw.trimStart().firstOrNull() in setOf('•', '-', '*'); val line = if (bullet) raw.trimStart().drop(1).trimStart() else raw
        val last = writing && i == lines.lastIndex; val lead = raw.length - line.length; val lit = spoken?.let { s -> (maxOf(s.first - starts[i] - lead, 0)..minOf(s.last - starts[i] - lead, line.lastIndex)).takeIf { r -> starts[i] >= 0 && !r.isEmpty() } }; val t = remember(line, last, ink, lit) { line(line, if (last) 16 else 0, ink, lit, shade) }
        if (bullet) Row { Box(Modifier.padding(top = 9.dp, end = 11.dp).size(6.dp).background(cs.primary, CircleShape)); Text(t, Modifier.weight(1f), style = style, inlineContent = marks) } else Text(t, style = style, inlineContent = marks) }
        if (nav != null) graphs[i].orEmpty().forEach { n -> key("graph$n") { Graph(facts.getValue(n), nav) } } } }
}
/** [fade] says how many of the last characters are still appearing. */
private fun line(s: String, fade: Int, ink: Color, lit: IntRange? = null, shade: Color = Color.Transparent): AnnotatedString = buildAnnotatedString {
    var at = 0; val end = s.length; fun plain(from: Int, to: Int) { for (k in from until to) { val left = end - k; if (lit != null && k in lit) withStyle(SpanStyle(background = shade)) { append(s[k]) } else if (left > fade) append(s[k]) else withStyle(SpanStyle(ink.copy(alpha = (left / (fade + 1f)).coerceIn(0.08f, 1f)))) { append(s[k]) } } }
    CITE.findAll(s).forEach { m -> plain(at, m.range.first); append('\u2009'); appendInlineContent(m.groupValues[1], "[${m.groupValues[1]}]"); at = m.range.last + 1 }; plain(at, end)
}

private const val GRAPHS = 2
/** Which records get their curve, and under which line: the first two that have one, as soon as the sentence naming them is finished. */
private fun graphs(lines: List<String>, writing: Boolean, facts: Map<Int, Record>): Map<Int, List<Int>> { val used = ArrayList<Record>(); val out = HashMap<Int, List<Int>>()
    lines.forEachIndexed { i, l -> CITE.findAll(l).forEach { m -> val n = m.groupValues[1].toInt(); val r = facts[n] ?: return@forEach; if (used.size >= GRAPHS || !r.drawn || used.any { it.title == r.title && it.who == r.who }) return@forEach
        if (writing && i == lines.lastIndex && !Regex("[.!?](?:\\s|$)").containsMatchIn(l.substring(m.range.last + 1))) return@forEach; used += r; out[i] = out[i].orEmpty() + n } }
    return out }
private val Record.drawn get() = months.count { it.second > 0 } > 1 || dots().size > 1
private fun Record.dots(): List<Dot> = if (readings.isNotEmpty()) readings.sortedBy { it.at }.map { Dot(Format.zoned(it.at).toLocalDate().toEpochDay(), it.value, second = it.second) } else history.mapNotNull { it.point() }.dots(history.firstOrNull()?.code).first
/** The curve behind a sentence, inside the answer. It draws itself, and a finger on it reads every value. */
@Composable fun Graph(r: Record, nav: Nav, modifier: Modifier = Modifier) { val c = LocalContext.current; val on = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(on, modifier, enter = expandVertically(Motion.soft()) + fadeIn(tween(320))) { Panel(Modifier.fillMaxWidth().padding(vertical = 4.dp), padding = PaddingValues(16.dp)) {
        @Composable fun head(title: String, value: String, under: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(title, style = ty.titleSmall, color = cs.onSurfaceVariant); Text(value, Modifier.padding(vertical = 2.dp), style = ty.headlineSmall.digits); under() }
            if (r.series != null || r.readings.isNotEmpty() || r.months.isNotEmpty()) RoundButton(R.drawable.ic_arrow_up_right, stringResource(R.string.open_200e, r.title), tint = cs.primary) { nav.open(r) } }
        if (r.months.isNotEmpty()) { val bars = remember(r) { r.months.map { (d, v) -> Bar(d.month.getDisplayName(java.time.format.TextStyle.SHORT, Format.locale(c)), v / 100.0, Money.format(v, r.currency)) } }; var at by remember(r) { mutableIntStateOf(bars.lastIndex) }; val i = at.coerceIn(bars.indices)
            head(r.title, bars[i].shown) { Text(Format.month(c, r.months[i].first), style = ty.bodySmall, color = cs.onSurfaceVariant) }; Columns(bars, i, Modifier.padding(top = 14.dp), 132.dp) { at = it } }
        else { val dots = remember(r) { r.dots() }; var at by remember(r) { mutableIntStateOf(dots.lastIndex) }; val d = dots[at.coerceIn(dots.indices)]; val unit = if (r.readings.isNotEmpty()) r.readings[0].unit else Units.shown(r.history.firstOrNull()?.unit)
            head(r.title, "${Format.number(d.value)}${d.second?.let { "/" + Format.number(it) }.orEmpty()} $unit".trim()) { Row(verticalAlignment = Alignment.CenterVertically) { if (d.status != RangeStatus.UNKNOWN) { Icon(d.status.icon, text(d.status.res), tint = d.status.colors().first, size = 16.dp); Spacer(Modifier.width(6.dp)) }; Text(Format.long(c, d.day), style = ty.bodySmall, color = cs.onSurfaceVariant) } }
            TrendChart(dots, unit, Modifier.padding(top = 12.dp), 176.dp, at, "${r.title}, " + pluralStringResource(R.plurals.values, dots.size, dots.size)) { at = it } } } }
}
/** What the model is doing, in words that change softly. */
@Composable fun Working(words: String, modifier: Modifier = Modifier, seconds: Int = 0) = Row(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Orb(30.dp, busy = true)
    AnimatedContent(words, Modifier.weight(1f), transitionSpec = { (fadeIn(tween(220, 80)) + slideInVertically(tween(260)) { it / 2 }) togetherWith (fadeOut(tween(120)) + slideOutVertically(tween(200)) { -it / 2 }) }, label = "working") { Text(it, style = ty.titleSmall, color = cs.onSurfaceVariant) }
    if (seconds > 4) Text(stringResource(R.string.s, "$seconds"), style = ty.labelMedium.digits, color = cs.outline)
}
@Composable fun words(p: Phase, records: Int): String = when (p) { Phase.LOOKING -> stringResource(R.string.looking_through_the_records); Phase.THINKING -> if (records == 0) stringResource(R.string.thinking) else pluralStringResource(R.plurals.reading_records, records, records); Phase.WRITING -> stringResource(R.string.writing_2dab); Phase.CHECKING -> stringResource(R.string.correcting_a_sentence_against_the_records); Phase.DONE -> stringResource(R.string.done) }

/** Where a record can be looked at: its trend, or the page it was printed on. */
fun Nav.open(r: Record) { if (r.series != null && r.who != null) go(Test(r.who, r.series)) else if (r.readings.isNotEmpty() && r.who != null) go(Measures(r.who, r.readings[0].kind.name, r.readings[0].name)) else if (r.months.isNotEmpty()) go(Expenses) else if (r.document != null) go(Viewer(r.document, r.page)) else if (r.who != null) go(PersonView(r.who)) }

/** The records behind an answer, side by side and numbered like the marks in the text. */
@Composable fun Sources(text: String, facts: Map<Int, Record>, nav: Nav, modifier: Modifier = Modifier) { val list = cited(text).mapNotNull { n -> facts[n] }; if (list.isEmpty()) return
    Column(modifier) { Text(stringResource(R.string.from_these_records), style = ty.titleSmall, color = cs.onSurfaceVariant); val g = gutter
        Row(Modifier.padding(top = 8.dp).bleed(g).horizontalScroll(rememberScrollState()).padding(horizontal = g).height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { list.forEachIndexed { i, r ->
            Panel(Modifier.width(218.dp).fillMaxHeight(), onClick = { nav.open(r) }, padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text("${i + 1}", Modifier.widthIn(min = 22.dp).background(cs.primaryContainer, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp), cs.onPrimaryContainer, style = ty.labelSmall.digits, textAlign = androidx.compose.ui.text.style.TextAlign.Center); Text(r.title, Modifier.weight(1f).padding(start = 8.dp), style = ty.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (r.value.isNotBlank()) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (r.status != null) Icon(r.status.icon, text(r.status.res), tint = r.status.colors().first, size = 18.dp); Text(r.value, style = ty.titleMedium.digits, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                val dots = remember(r) { r.history.mapNotNull { it.point() }.dots(r.history.firstOrNull()?.code).first }; if (dots.size > 2) Spark(dots, Modifier.padding(top = 8.dp, bottom = 2.dp).fillMaxWidth().height(44.dp))
                if (r.detail.isNotBlank()) Text(r.detail, Modifier.padding(top = 4.dp), cs.onSurfaceVariant, style = ty.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) } } } }
}

/** Says who wrote a text, and that it can be wrong. Stands under everything the model writes. */
@Composable fun Written(brain: String, modifier: Modifier = Modifier, seconds: Int = 0, left: Int = 0) = Column(modifier, Arrangement.spacedBy(6.dp)) {
    if (left > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(R.drawable.ic_shield_half, tint = cs.tertiary, size = 18.dp); Text(pluralStringResource(R.plurals.sentences_did_not_agree_with_the_records_and, left, left), style = ty.bodySmall, color = cs.tertiary) }
    Text(if (seconds > 0) stringResource(R.string.written_on_this_phone_by_in_s_it_can_be_wron, stringResource(R.string.the_ai), "$seconds") else stringResource(R.string.written_on_this_phone_by_it_can_be_wrong_and, stringResource(R.string.the_ai)), style = ty.bodySmall, color = cs.onSurfaceVariant)
}

/** A text the model wrote about something, with a way to have it written anew. [live] is there while it writes. */
@Composable fun MindPanel(title: String, text: String, live: Reply?, brain: String, nav: Nav, modifier: Modifier = Modifier, stale: Boolean = false, again: (() -> Unit)? = null) = Panel(modifier.fillMaxWidth().animateContentSize(Motion.soft())) {
    val busy = live != null && live.phase != Phase.DONE; val shown = live?.text?.ifBlank { null } ?: if (busy) "" else text
    Row(verticalAlignment = Alignment.CenterVertically) { if (busy) Working(words(live.phase, live.facts.size)) else { Orb(26.dp, moving = false); Text(title, Modifier.weight(1f).padding(start = 12.dp), style = ty.titleMedium); if (shown.isNotBlank()) ReadButton("panel$title", shown, Modifier.offset(x = if (again != null && !stale) 14.dp else 10.dp)); if (again != null && !stale) RoundButton(R.drawable.ic_refresh, stringResource(R.string.write_it_again), Modifier.offset(x = 10.dp), tint = cs.onSurfaceVariant, onClick = again) } }
    if (shown.isNotBlank()) Cited(shown, Modifier.padding(top = 12.dp), busy, spoken = readRange("panel$title"), open = { n -> live?.facts?.get(n)?.let(nav::open) })
    if (!busy && shown.isNotBlank()) { if (live != null) Sources(live.text, live.facts, nav, Modifier.padding(top = 16.dp)); Written(live?.brain ?: brain, Modifier.padding(top = 14.dp), live?.seconds ?: 0, live?.left ?: 0) }
    if (!busy && stale && again != null) { Text(if (shown.isBlank()) stringResource(R.string.written_from_confirmed_records_only_with_the) else stringResource(R.string.the_records_have_changed_since_this_was_writ), Modifier.padding(top = 10.dp), cs.onSurfaceVariant, style = ty.bodyMedium); SoftButton(if (shown.isBlank()) stringResource(R.string.write_it) else stringResource(R.string.write_it_again), Modifier.padding(top = 12.dp), R.drawable.ic_spark, onClick = again) }
}

/** Everything the model understood of one document. What only the picture shows is marked, because no text confirms it. */
@Composable fun InsightView(i: Insight, medicine: ((Rx) -> Unit)? = null, expense: ((Long) -> Unit)? = null, currency: String = "INR") = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    if (i.summary.isNotBlank()) Text(i.summary, style = ty.bodyLarge)
    @Composable fun points(title: String, l: List<Point>, icon: Int) { if (l.isNotEmpty()) Column { Label(title); Group { l.forEachIndexed { k, p -> if (k > 0) Hairline(58.dp); Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp), Arrangement.spacedBy(16.dp)) { Icon(icon, tint = cs.primary); Column(Modifier.weight(1f)) { Text(p.text, style = ty.bodyMedium); if (!p.sure) Unsure() } } } } } }
    points(stringResource(R.string.what_it_found), i.findings, R.drawable.ic_search); points(stringResource(R.string.what_it_asks_you_to_do), i.next, R.drawable.ic_checklist)
    if (i.medicines.isNotEmpty()) Column { Label(stringResource(R.string.medicines_on_it)); Group { i.medicines.forEachIndexed { k, m -> if (k > 0) Hairline(58.dp); Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_pill, tint = cs.primary); Column(Modifier.weight(1f).padding(start = 16.dp)) { Text("${m.name} ${m.strength}".trim(), style = ty.titleMedium); listOf(m.pattern, m.food, m.duration).filter(String::isNotBlank).joinToString(" · ").takeIf(String::isNotEmpty)?.let { Text(it, style = ty.bodySmall, color = cs.onSurfaceVariant) }; if (!m.sure) Unsure() }
        if (medicine != null) RoundButton(R.drawable.ic_plus, stringResource(R.string.add_to_the_medicines, m.name), tint = cs.primary) { medicine(m) } } } } }
    if (i.total != null) Group { Item(Money.format(i.total!!, currency), sub = stringResource(R.string.amount_paid), icon = R.drawable.ic_receipt, onClick = expense?.let { f -> { f(i.total!!) } }, trailing = if (expense == null) null else ({ Text(stringResource(R.string.add_to_expenses), style = ty.labelLarge, color = cs.primary) })) }
}
@Composable private fun Unsure() = Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(R.drawable.ic_eye, tint = cs.tertiary, size = 16.dp); Text(stringResource(R.string.read_from_the_picture_compare_it_with_the_pa), style = ty.bodySmall, color = cs.tertiary) }

/** Invites to set the model up. Shown only where it would fit and nobody has declined yet. */
@Composable fun Invite(title: String, sub: String, nav: Nav, modifier: Modifier = Modifier, dismiss: (() -> Unit)? = null) = Panel(modifier.fillMaxWidth(), onClick = { nav.go(AiSetup) }) {
    Row { Orb(46.dp); Column(Modifier.weight(1f).padding(start = 16.dp)) { Text(title, style = ty.titleMedium); Text(sub, Modifier.padding(top = 3.dp), cs.onSurfaceVariant, style = ty.bodySmall) }; if (dismiss != null) RoundButton(R.drawable.ic_x, stringResource(R.string.not_now), Modifier.offset(12.dp, (-12).dp), tint = cs.outline, onClick = dismiss) else Icon(R.drawable.ic_chevron_right, tint = cs.outline, size = 20.dp) }
}

/** What the model is doing with a document at this moment. */
@Composable fun WorkLine(w: Work, modifier: Modifier = Modifier) = Working(when (w.step) { Step.WAITING -> stringResource(R.string.waiting_for_the_ai); Step.UNDERSTANDING -> stringResource(R.string.the_ai_is_reading_this_document); Step.RESULTS -> if (w.of > 1) stringResource(R.string.the_ai_is_reading_the_results_page_of, "${w.done + 1}", "${w.of}") else stringResource(R.string.the_ai_is_reading_the_results) }, modifier)
