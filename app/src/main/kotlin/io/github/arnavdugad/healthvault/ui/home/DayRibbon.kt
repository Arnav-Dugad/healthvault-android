package io.github.arnavdugad.healthvault.ui.home

import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.db.Appointment
import io.github.arnavdugad.healthvault.data.db.DoseState
import io.github.arnavdugad.healthvault.data.db.Food
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.data.repo.DueDose
import io.github.arnavdugad.healthvault.ui.Format
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.res
import io.github.arnavdugad.healthvault.ui.text
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import kotlinx.coroutines.delay
import java.time.LocalTime

/** The minute of the day, kept up to date while the screen is open. */
@Composable fun rememberMinute(): Int { var m by remember { mutableIntStateOf(LocalTime.now().let { it.hour * 60 + it.minute }) }; LaunchedEffect(Unit) { while (true) { delay(10_000); m = LocalTime.now().let { it.hour * 60 + it.minute } } }; return m }

/** Doses that would overlap on the line share one stop. */
private fun stopsOf(doses: List<DueDose>): Map<Int, List<DueDose>> { val m = LinkedHashMap<Int, MutableList<DueDose>>(); var start = -1000; doses.sortedBy { it.minute }.forEach { d -> if (d.minute - start > 85) start = d.minute; m.getOrPut(start) { mutableListOf() } += d }; return m }

/**
 * Today as one line from morning to midnight. Doses and appointments sit at their time of day and the marker shows now.
 * Below it is the slot that needs attention, or whichever one was tapped.
 */
@Composable
fun DayRibbon(doses: List<DueDose>, visits: List<Appointment>, people: Map<String, Profile>, log: (DueDose, DoseState?) -> Unit, openVisit: (Appointment) -> Unit, openAll: () -> Unit) {
    val now = rememberMinute(); val context = LocalContext.current; val haptic = LocalHapticFeedback.current; val slots = remember(doses) { stopsOf(doses) }
    val visitAt = visits.associateBy { v -> Format.zoned(v.at).let { it.hour * 60 + it.minute } }; val stops = (slots.keys + visitAt.keys).sorted()
    val next = slots.entries.firstOrNull { (_, l) -> l.any { it.state == null } }?.key ?: visitAt.keys.filter { it >= now }.minOrNull(); var chosen by remember { mutableStateOf<Int?>(null) }; val shown = chosen?.takeIf { it in stops } ?: next ?: stops.lastOrNull()
    val from = minOf(6 * 60, stops.firstOrNull()?.minus(30) ?: 360, now).coerceAtLeast(0); val to = 24 * 60
    val m = rememberTextMeasurer(); val label = ty.labelSmall.digits.copy(color = cs.onSurfaceVariant); val rail = cs.surfaceContainerHighest; val past = cs.primary; val paper = cs.surfaceContainer; val ink = cs.onSurface; val visit = cs.tertiary; val warn = meaning.above; val quiet = cs.outline
    val at by animateFloatAsState(now.toFloat(), tween(600), label = "now"); val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0f, 1f, infiniteRepeatable(tween(2200), RepeatMode.Restart), label = "p"); val pick by animateFloatAsState((shown ?: now).toFloat(), Motion.soft(), label = "pick"); val done = remember { Animatable(0f) }; LaunchedEffect(Unit) { done.animateTo(1f, tween(700)) }
    val res = LocalResources.current; val said = doses.sortedBy { it.minute }.map { Format.time(context, it.minute) + ": " + it.medication.name + ", " + res.getString(it.state.res) } + visits.map { Format.time(context, Format.zoned(it.at).toLocalTime()) + ": " + it.title }
    Panel(padding = PaddingValues(top = 18.dp, bottom = 6.dp)) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val left = doses.count { it.state == null }; val taken = doses.count { it.state == DoseState.TAKEN }
            Text(when { doses.isEmpty() -> stringResource(R.string.today); left == 0 -> stringResource(R.string.all_doses_dealt_with); else -> stringResource(R.string.of_doses_taken, "$taken", "${doses.size}") }, Modifier.weight(1f), style = ty.titleMedium); Text(Format.time(context, now), style = ty.titleSmall.digits, color = cs.primary)
        }
        Canvas(Modifier.fillMaxWidth().height(86.dp).semantics { contentDescription = said.joinToString(". ") }.pointerInput(stops) { detectTapGestures { p -> val l = 26.dp.toPx(); val w = size.width - 2 * l; stops.minByOrNull { kotlin.math.abs(l + w * (it - from) / (to - from) - p.x) }?.let { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); chosen = it } } }) {
            val l = 26.dp.toPx(); val w = size.width - 2 * l; val y = size.height * 0.44f; fun x(t: Float) = l + w * (t - from) / (to - from)
            val t = 7.dp.toPx()
            drawLine(rail, Offset(l, y), Offset(l + w, y), t, StrokeCap.Round); drawLine(past.copy(alpha = 0.30f), Offset(l, y), Offset(l + (x(at) - l) * done.value, y), t, StrokeCap.Round)
            var free = 0f // where the next label may begin
            for (h in listOf(6, 9, 12, 15, 18, 21)) if (h * 60 >= from) { val tl = m.measure(Format.time(context, h * 60).replace(":00", ""), label); val left = (x(h * 60f) - tl.size.width / 2).coerceAtLeast(0f); if (left >= free) { drawText(tl, topLeft = Offset(left, size.height - tl.size.height - 2.dp.toPx())); free = left + tl.size.width + 6.dp.toPx() } }
            if (shown != null) drawCircle(past.copy(alpha = 0.16f), 19.dp.toPx(), Offset(x(pick), y))
            // Now: a slim line with a slow ripple.
            drawCircle(ink.copy(alpha = 0.16f * (1 - pulse)), (4 + 12 * pulse).dp.toPx(), Offset(x(at), y)); drawLine(ink, Offset(x(at), y - 13.dp.toPx()), Offset(x(at), y + 13.dp.toPx()), 2.25.dp.toPx(), StrokeCap.Round)
            slots.forEach { (minute, list) ->
                val c = Offset(x(minute.toFloat()), y); val r = 11.dp.toPx() * done.value; val open = list.any { it.state == null }; val missed = list.any { it.state == DoseState.MISSED }; val skipped = !open && !missed && list.all { it.state == DoseState.SKIPPED }
                val col = if (missed) warn else if (skipped) quiet else past
                drawCircle(paper, r * 1.28f, c)
                if (open) { drawCircle(paper, r, c); drawCircle(col, r, c, style = Stroke(2.5.dp.toPx())); val n = m.measure("${list.count { it.state == null }}", label.copy(color = col, fontWeight = androidx.compose.ui.text.font.FontWeight.W700)); drawText(n, topLeft = Offset(c.x - n.size.width / 2, c.y - n.size.height / 2)) }
                else { drawCircle(col, r, c); val s = Stroke(2.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round); drawPath(Path().apply { if (missed || skipped) { moveTo(c.x - r * .34f, c.y); lineTo(c.x + r * .34f, c.y) } else { moveTo(c.x - r * .42f, c.y + r * .02f); lineTo(c.x - r * .1f, c.y + r * .34f); lineTo(c.x + r * .45f, c.y - r * .3f) } }, paper, style = s) }
            }
            visitAt.keys.forEach { v -> val c = Offset(x(v.toFloat()), y); val s = 9.5.dp.toPx() * done.value; val p = Path().apply { moveTo(c.x, c.y - s * 1.25f); lineTo(c.x + s * 1.25f, c.y); lineTo(c.x, c.y + s * 1.25f); lineTo(c.x - s * 1.25f, c.y); close() }; drawPath(p, paper, style = Stroke(5.dp.toPx(), join = StrokeJoin.Round)); drawPath(p, visit); drawPath(p, visit, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round)) }
        }
        if (shown != null) AnimatedContent(shown, transitionSpec = { val d = if (targetState > initialState) 1 else -1; (slideInHorizontally(Motion.soft()) { d * it / 6 } + fadeIn(tween(180))) togetherWith (slideOutHorizontally(Motion.soft()) { -d * it / 6 } + fadeOut(tween(90))) }, label = "slot") { s ->
            Column { visitAt[s]?.let { v -> Item(v.title, sub = listOf(Format.time(context, s), people[v.profileId]?.name.orEmpty().takeIf { people.size > 1 }.orEmpty(), v.place).filter(String::isNotBlank).joinToString(" · "), icon = R.drawable.ic_calendar, tint = cs.tertiary, onClick = { openVisit(v) }) }
                slots[s]?.forEach { d -> DoseRow(d, people[d.medication.profileId].takeIf { people.size > 1 }, true, log) } }
        } else Item(stringResource(R.string.nothing_planned_for_today), sub = stringResource(R.string.doses_and_appointments_appear_on_this_line), icon = R.drawable.ic_pill, onClick = openAll)
    }
}

/** One dose with a large ring to tap. The tick draws itself, and tapping again takes it back. */
@Composable
fun DoseRow(d: DueDose, who: Profile?, showTime: Boolean, log: (DueDose, DoseState?) -> Unit, open: (() -> Unit)? = null) {
    val h = LocalHapticFeedback.current; val taken = d.state == DoseState.TAKEN; val context = LocalContext.current
    Row(Modifier.fillMaxWidth().then(if (open != null) Modifier.clickable(onClick = open) else Modifier).padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (who != null) { Avatar(who, 40.dp); Spacer(Modifier.width(12.dp)) }
        Beside(Modifier.weight(1f), end = {
        if (d.state == null || d.state == DoseState.MISSED) Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { log(d, DoseState.SKIPPED) }.padding(horizontal = 12.dp), Alignment.Center) { Text(stringResource(R.string.skip), style = ty.labelLarge, color = cs.onSurfaceVariant) }
        TakeRing(taken, d.medication.name) { h.performHapticFeedback(if (taken) HapticFeedbackType.ToggleOff else HapticFeedbackType.Confirm); log(d, if (taken) null else DoseState.TAKEN) }
        }) { Column {
            Text(listOf(d.medication.name, d.medication.strength).filter(String::isNotBlank).joinToString(" "), style = ty.titleMedium)
            val food = d.medication.food.takeIf { it != Food.ANY }?.let { text(it.res) }
            Text(listOfNotNull(if (showTime) Format.time(context, d.minute) else null, if (d.amount != 1.0) "× ${Format.number(d.amount)}" else null, food).joinToString(" · "), style = ty.bodySmall.digits, color = cs.onSurfaceVariant)
            if (d.state == DoseState.MISSED || d.state == DoseState.SKIPPED) Text(text(d.state.res), style = ty.labelMedium, color = if (d.state == DoseState.MISSED) meaning.above else cs.onSurfaceVariant)
        } }
    }
}
@Composable fun TakeRing(on: Boolean, name: String, click: () -> Unit) {
    val t by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 340 else 140), label = "tick"); val s by animateFloatAsState(if (on) 1f else 0.94f, Motion.lively(), label = "size"); val bg by animateColorAsState(if (on) cs.primary else cs.primaryContainer, label = "bg"); val fg = if (on) cs.onPrimary else cs.onPrimaryContainer
    val said = if (on) stringResource(R.string.is_taken_tap_to_undo, name) else stringResource(R.string.mark_as_taken, name); val src = remember { MutableInteractionSource() }
    Box(Modifier.size(58.dp).clickable(src, null, role = Role.Checkbox, onClick = click).clearAndSetSemantics { contentDescription = said; role = Role.Checkbox; onClick(null) { click(); true } }, Alignment.Center) {
        Box(Modifier.size(48.dp).press(src, 0.88f).graphicsLayer { scaleX = s; scaleY = s }.background(bg, CircleShape), Alignment.Center) {
            Canvas(Modifier.size(24.dp)) { val w = size.width; val p = Path().apply { moveTo(w * .14f, w * .54f); lineTo(w * .40f, w * .78f); lineTo(w * .88f, w * .24f) }; val st = Stroke(w * .115f, cap = StrokeCap.Round, join = StrokeJoin.Round); drawPath(p, fg.copy(alpha = 0.32f * (1 - t)), style = st); val part = Path(); PathMeasure().apply { setPath(p, false); getSegment(0f, length * t, part, true) }; if (t > 0) drawPath(part, fg, style = st) }
        }
    }
}
