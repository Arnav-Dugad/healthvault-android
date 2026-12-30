package io.github.arnavdugad.healthvault.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.core.lab.RefRange
import io.github.arnavdugad.healthvault.ui.Format
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * A value on the range its own laboratory printed. The band is the printed range, and the marker is a circle inside it,
 * an upward or a downward triangle outside it, so the meaning does not hang on the colour.
 */
@Composable
fun RangeRail(value: Double?, range: RefRange?, status: RangeStatus, modifier: Modifier = Modifier, before: Double? = null, height: Dp = 26.dp, /** Lets the marker start where the value was before. */ travel: Boolean = false, go: Boolean = true) {
    if (value == null || range == null || !range.hasBounds) return
    val lo = range.low; val hi = range.high
    // The band takes the middle half of the rail. With one bound only, it runs to that side's end.
    val (a, b) = when {
        lo != null && hi != null && hi > lo -> (lo - (hi - lo) * 0.5) to (hi + (hi - lo) * 0.5)
        hi != null -> 0.0 to hi * 1.55
        else -> lo!! * 0.35 to lo * 1.9
    }.let { (a, b) -> if (!travel || before == null) a to b else { val far = (b - a) * 0.06; minOf(a, minOf(value, before) - far) to maxOf(b, maxOf(value, before) + far) } }
    fun at(v: Double) = ((v - a) / (b - a)).toFloat().coerceIn(0.018f, 0.982f)
    val target = at(value); val x = remember { Animatable(if (travel && before != null) at(before) else 0.5f) }; LaunchedEffect(target, go) { if (go) x.animateTo(target, if (travel) tween(1100, 350, androidx.compose.animation.core.FastOutSlowInEasing) else Motion.soft()) }
    val color = status.colors().first; val band = meaning.within.copy(alpha = if (meaning.dark) 0.34f else 0.22f); val rail = cs.surfaceContainerHighest; val edge = meaning.within.copy(alpha = 0.75f); val hole = cs.surfaceContainer; val ghost = cs.outline
    val l = lo?.let(::at) ?: 0f; val h = hi?.let(::at) ?: 1f
    Canvas(modifier.fillMaxWidth().height(height)) {
        val y = size.height / 2; val t = 8.dp.toPx(); val r = CornerRadius(t / 2)
        drawRoundRect(rail, Offset(0f, y - t / 2), Size(size.width, t), r)
        drawRoundRect(band, Offset(size.width * l, y - t / 2), Size(size.width * (h - l), t), r)
        if (lo != null) drawLine(edge, Offset(size.width * l, y - t), Offset(size.width * l, y + t), 1.5.dp.toPx(), StrokeCap.Round)
        if (hi != null) drawLine(edge, Offset(size.width * h, y - t), Offset(size.width * h, y + t), 1.5.dp.toPx(), StrokeCap.Round)
        if (before != null) drawCircle(ghost, 4.dp.toPx(), Offset(size.width * at(before), y), style = Stroke(1.75.dp.toPx()))
        marker(Offset(size.width * x.value, y), status, color, hole, 7.dp.toPx())
    }
}

private fun DrawScope.marker(c: Offset, s: RangeStatus, color: Color, hole: Color, r: Float) = when (s) {
    RangeStatus.ABOVE, RangeStatus.BELOW -> { val d = if (s == RangeStatus.ABOVE) -1 else 1; val p = Path().apply { moveTo(c.x, c.y + d * r * 1.15f); lineTo(c.x + r * 1.1f, c.y - d * r * 0.8f); lineTo(c.x - r * 1.1f, c.y - d * r * 0.8f); close() }; drawPath(p, hole, style = Stroke(r * 0.85f, join = StrokeJoin.Round)); drawPath(p, color); drawPath(p, color, style = Stroke(r * 0.3f, join = StrokeJoin.Round)) }
    else -> { drawCircle(hole, r * 1.4f, c); drawCircle(color, r, c) }
}

data class Dot(val day: Long, val value: Double, val low: Double? = null, val high: Double? = null, val status: RangeStatus = RangeStatus.UNKNOWN, val second: Double? = null)

/** Round numbers for the axis: 1, 2 or 5 times a power of ten. */
fun ticks(lo: Double, hi: Double, n: Int = 4): List<Double> { val raw = (hi - lo) / n; if (raw <= 0 || raw.isNaN()) return listOf(lo); val p = 10.0.pow(floor(log10(raw))); val step = p * (listOf(1.0, 2.0, 5.0, 10.0).first { it * p >= raw }); return generateSequence(floor(lo / step) * step) { it + step }.takeWhile { it <= hi + step * 0.01 }.filter { it >= lo - step * 0.01 }.toList() }

/**
 * Results over time. The shaded steps are the range printed on each report, because laboratories differ and ranges change.
 * Sliding a finger along it picks a result, with a tick under the finger for each one.
 */
@Composable
fun TrendChart(dots: List<Dot>, unit: String, modifier: Modifier = Modifier, height: Dp = 232.dp, selected: Int?, describe: String, select: (Int) -> Unit) {
    if (dots.isEmpty()) return
    val context = LocalContext.current; val haptic = LocalHapticFeedback.current; val m = rememberTextMeasurer(24)
    val draw = remember { Animatable(0f) }; LaunchedEffect(dots.firstOrNull(), dots.size) { draw.snapTo(0f); draw.animateTo(1f, tween(760)) }
    val values = dots.flatMap { listOfNotNull(it.value, it.second) }; val min = values.min(); val max = values.max(); val span = (max - min).takeIf { it > 0 } ?: (abs(max) * 0.4).coerceAtLeast(1.0)
    // Ranges are shown, but one far away from every value must not squash the line.
    val edges = dots.flatMap { listOfNotNull(it.low, it.high) }.filter { it > min - span * 2.5 && it < max + span * 2.5 }
    val t = remember(dots) { val a = minOf(min, edges.minOrNull() ?: min) - span * 0.35; val b = maxOf(max, edges.maxOrNull() ?: max) + span * 0.2; (if (min >= 0) a.coerceAtLeast(0.0) else a) to b }
    val lo = t.first; val hi = t.second; val grid = remember(lo, hi) { ticks(lo, hi) }
    val label = ty.labelSmall.digits.copy(color = cs.onSurfaceVariant); val line = cs.primary; val rule = cs.outlineVariant; val band = meaning.within.copy(alpha = if (meaning.dark) 0.20f else 0.12f); val hole = cs.surfaceContainer; val colors = dots.map { it.status.colors().first }; val soft = cs.outline
    val first = dots.first().day; val days = (dots.last().day - first).coerceAtLeast(1)
    val at = selected?.coerceIn(dots.indices); val sx by animateFloatAsState(at?.let { if (dots.size == 1) 0.5f else (dots[it].day - first).toFloat() / days } ?: 0f, Motion.quick(), label = "scrub")
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = describe }.pointerInput(dots) {
        var picked = -1
        val left = 46.dp.toPx(); val right = 14.dp.toPx()
        fun pick(px: Float) { val f = ((px - left) / (size.width - left - right)).coerceIn(0f, 1f); val i = dots.indices.minBy { abs((if (dots.size == 1) 0.5f else (dots[it].day - first).toFloat() / days) - f) }; if (i != picked) { picked = i; haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); select(i) } }
        awaitEachGesture { val d = awaitFirstDown(); picked = -1; pick(d.position.x); awaitHorizontalTouchSlopOrCancellation(d.id) { c, _ -> c.consume(); pick(c.position.x) }?.let { c -> horizontalDrag(c.id) { it.consume(); pick(it.position.x) } } }
    }) {
        val left = 46.dp.toPx(); val right = size.width - 14.dp.toPx(); val top = 10.dp.toPx(); val bottom = size.height - 26.dp.toPx()
        fun x(d: Dot) = if (dots.size == 1) (left + right) / 2 else left + (right - left) * (d.day - first).toFloat() / days
        fun y(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()
        grid.forEach { g -> val gy = y(g); drawLine(rule, Offset(left, gy), Offset(right, gy), 1.dp.toPx()); val tl = m.measure(Format.number(g), label); drawText(tl, topLeft = Offset(left - tl.size.width - 8.dp.toPx(), gy - tl.size.height / 2)) }
        // Each printed range reaches half way to its neighbours.
        clipRect(left, top, right, bottom) { dots.forEachIndexed { i, d -> if (d.low != null || d.high != null) {
            val a = if (i == 0) left else (x(dots[i - 1]) + x(d)) / 2; val b = if (i == dots.lastIndex) right else (x(d) + x(dots[i + 1])) / 2; val yt = d.high?.let(::y) ?: top; val yb = d.low?.let(::y) ?: bottom
            drawRect(band, Offset(a, yt), Size(b - a, yb - yt)); val e = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())); listOf(d.high, d.low).forEach { v -> if (v != null) drawLine(band.copy(alpha = 0.7f), Offset(a, y(v)), Offset(b, y(v)), 1.dp.toPx(), pathEffect = e) }
        } } }
        dates(first, dots.last().day, left, right, bottom + 7.dp.toPx(), m, label) { Format.long(context, LocalDate.ofEpochDay(it)) }
        fun trace(pick: (Dot) -> Double?, c: Color) { val pts = dots.mapNotNull { d -> pick(d)?.let { Offset(x(d), y(it)) } }; if (pts.size > 1) { val p = curve(pts); val part = Path(); PathMeasure().apply { setPath(p, false); getSegment(0f, length * draw.value, part, true) }; drawPath(part, c, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
        trace({ it.value }, line); trace({ it.second }, line.copy(alpha = 0.55f))
        if (at != null) { val px = if (dots.size == 1) (left + right) / 2 else left + (right - left) * sx; drawLine(soft, Offset(px, top), Offset(px, bottom), 1.25.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))) }
        val crowded = dots.size > 24
        dots.forEachIndexed { i, d -> val shown = ((draw.value * (dots.size + 2)) - i).coerceIn(0f, 1f); if (shown > 0 && (!crowded || i == at || d.status == RangeStatus.ABOVE || d.status == RangeStatus.BELOW)) { val c = if (d.status == RangeStatus.UNKNOWN) line else colors[i]; val r = (if (i == at) 7.5f else 5f).dp.toPx() * shown; marker(Offset(x(d), y(d.value)), d.status, c, hole, r); d.second?.let { marker(Offset(x(d), y(it)), RangeStatus.UNKNOWN, c, hole, r * 0.85f) } } }
    }
}

/** A soft curve that never swings past the values it joins. */
private fun curve(p: List<Offset>): Path = Path().apply {
    moveTo(p[0].x, p[0].y); val s = FloatArray(p.size - 1) { (p[it + 1].y - p[it].y) / (p[it + 1].x - p[it].x).coerceAtLeast(0.01f) }
    val g = FloatArray(p.size) { i -> if (i == 0) s[0] else if (i == p.lastIndex) s.last() else if (s[i - 1] * s[i] <= 0) 0f else 2 / (1 / s[i - 1] + 1 / s[i]) }
    for (i in 0 until p.lastIndex) { val d = (p[i + 1].x - p[i].x) / 3; cubicTo(p[i].x + d, p[i].y + g[i] * d, p[i + 1].x - d, p[i + 1].y - g[i + 1] * d, p[i + 1].x, p[i + 1].y) }
}
private fun DrawScope.dates(a: Long, b: Long, left: Float, right: Float, y: Float, m: TextMeasurer, st: TextStyle, name: (Long) -> String) {
    if (a == b) { val t = m.measure(name(a), st); drawText(t, topLeft = Offset((left + right - t.size.width) / 2, y)); return }
    val one = m.measure(name(a), st); val two = m.measure(name(b), st); drawText(one, topLeft = Offset(left, y)); drawText(two, topLeft = Offset(right - two.size.width, y))
    val mid = m.measure(name((a + b) / 2), st); val x = (left + right - mid.size.width) / 2; if (x > left + one.size.width + 14 && x + mid.size.width < right - two.size.width - 14) drawText(mid, topLeft = Offset(x, y))
}

/** The shape of a series in a list row. The last value carries the marker. */
@Composable fun Spark(dots: List<Dot>, modifier: Modifier = Modifier) {
    if (dots.size < 2) return
    val c = cs.primary; val last = dots.last(); val lc = if (last.status == RangeStatus.UNKNOWN) c else last.status.colors().first; val hole = cs.surfaceContainer; val band = meaning.within.copy(alpha = 0.13f)
    Canvas(modifier) {
        val v = dots.map { it.value }; val lo = v.min(); val hi = v.max(); val span = (hi - lo).takeIf { it > 0 } ?: 1.0; val pad = 7.dp.toPx(); val d0 = dots.first().day; val days = (last.day - d0).coerceAtLeast(1)
        fun y(a: Double) = (size.height - pad - (size.height - 2 * pad) * ((a - lo) / span)).toFloat()
        val yt = last.high?.let(::y)?.coerceIn(0f, size.height) ?: 0f; val yb = last.low?.let(::y)?.coerceIn(0f, size.height) ?: size.height
        if ((last.low != null || last.high != null) && yb > yt) drawRoundRect(band, Offset(0f, yt), Size(size.width, yb - yt), CornerRadius(4.dp.toPx()))
        val pts = dots.map { Offset(pad + (size.width - 2 * pad) * (it.day - d0) / days, y(it.value)) }
        drawPath(curve(pts), c.copy(alpha = 0.85f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)); marker(pts.last(), last.status, lc, hole, 4.5.dp.toPx())
    }
}

data class Bar(val label: String, val value: Double, val shown: String, val part: Double = 0.0)

/** Columns for months or years. The chosen one is solid and says its amount. */
@Composable fun Columns(bars: List<Bar>, selected: Int, modifier: Modifier = Modifier, height: Dp = 168.dp, select: (Int) -> Unit) {
    val top = bars.maxOfOrNull { it.value }?.takeIf { it > 0 } ?: 1.0; val haptic = LocalHapticFeedback.current; var on by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { on = true }
    Row(modifier.fillMaxWidth().height(height), Arrangement.spacedBy(6.dp), Alignment.Bottom) {
        bars.forEachIndexed { i, b -> val h by animateFloatAsState(if (on) (b.value / top).toFloat() else 0f, Motion.soft(), label = "bar"); val c = if (i == selected) cs.primary else cs.primaryContainer
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).selectableBar(i == selected, "${b.label}: ${b.shown}") { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); select(i) }, Arrangement.Bottom, Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) { Box(Modifier.fillMaxWidth(0.86f).fillMaxHeight(h.coerceIn(0.022f, 1f)).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 3.dp, bottomEnd = 3.dp)).background(if (b.value > 0) c else cs.surfaceContainerHighest)) }
                Text(b.label, Modifier.padding(top = 6.dp), if (i == selected) cs.onSurface else cs.onSurfaceVariant, style = ty.labelSmall, maxLines = 1)
            }
        }
    }
}
private fun Modifier.selectableBar(on: Boolean, text: String, click: () -> Unit) = selectable(on, onClick = click).semantics { contentDescription = text }

/**
 * Every result of a report as one mark in a round field: those within their range in the middle, the others around them. It unfolds
 * once and then breathes. Shape and colour say the same.
 */
@Composable fun Bloom(all: List<RangeStatus>, modifier: Modifier = Modifier) {
    if (all.isEmpty()) return
    val l = remember(all) { all.sortedBy { when (it) { RangeStatus.WITHIN -> 0; RangeStatus.UNKNOWN -> 1; else -> 2 } } }; val open = remember { Animatable(0f) }; LaunchedEffect(l) { open.animateTo(1f, tween(1500, 150, androidx.compose.animation.core.FastOutSlowInEasing)) }
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "bloom"); val turn by t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(90_000, easing = androidx.compose.animation.core.LinearEasing)), label = "turn"); val breath by t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(3800), androidx.compose.animation.core.RepeatMode.Reverse), label = "breath")
    val colors = l.map { it.colors().first }; val hole = cs.surfaceContainer.copy(alpha = 0f); val ring = cs.outlineVariant
    Canvas(modifier) { val n = l.size; val big = size.minDimension / 2; val step = big * 0.86f / kotlin.math.sqrt(n + 0.5f); val r = (step * 0.42f).coerceIn(3.dp.toPx(), 13.dp.toPx())
        val inner = l.count { it == RangeStatus.WITHIN || it == RangeStatus.UNKNOWN }; if (inner in 1 until n) drawCircle(ring, step * kotlin.math.sqrt(inner.toFloat()) + r * 0.2f, style = Stroke(1.25.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 6.dp.toPx()))), alpha = open.value)
        l.forEachIndexed { i, s -> val k = ((open.value * (n + 8) - i) / 8f).coerceIn(0f, 1f); if (k > 0) { val a = i * 2.39996f + turn * 6.28318f; val d = step * kotlin.math.sqrt(i + 0.5f) * (0.35f + 0.65f * k) * (0.985f + 0.03f * breath); marker(center + Offset(kotlin.math.cos(a) * d, kotlin.math.sin(a) * d), s, colors[i], hole, r * k) } } }
}
/** Shares of a whole, longest first. */
@Composable fun Shares(rows: List<Triple<String, Double, String>>, colors: List<Color>, modifier: Modifier = Modifier) {
    val sum = rows.sumOf { it.second }.takeIf { it > 0 } ?: return; var on by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { on = true }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) { rows.forEachIndexed { i, (n, v, t) -> val w by animateFloatAsState(if (on) (v / rows.maxOf { it.second }).toFloat() else 0f, Motion.soft(), label = "share")
        Column(Modifier.semantics(mergeDescendants = true) { stateDescription = "${(v / sum * 100).toInt()}%" }) { Row { Text(n, Modifier.weight(1f), style = ty.bodyMedium); Text(t, style = ty.titleSmall.digits) }; Box(Modifier.padding(top = 6.dp).fillMaxWidth(w.coerceAtLeast(0.01f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors[i % colors.size])) } } }
}
