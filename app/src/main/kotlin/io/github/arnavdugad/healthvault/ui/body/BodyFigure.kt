package io.github.arnavdugad.healthvault.ui.body

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import io.github.arnavdugad.healthvault.core.lab.Place
import io.github.arnavdugad.healthvault.core.lab.PlaceLook
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.ui.components.colors
import io.github.arnavdugad.healthvault.ui.components.cs
import io.github.arnavdugad.healthvault.ui.components.icon
import io.github.arnavdugad.healthvault.ui.theme.Motion
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** The drawing, in a space of 220 by 320 units. Every line is drawn by hand for this app. */
private object Art {
    const val W = 220f; const val H = 320f
    private fun p(d: String) = PathParser().parsePathString(d).toPath()
    val body = p("M110 5 C125 5 134 17 133 33 C133 46 128 56 121 62 C121 69 122 73 127 76 C141 82 160 83 168 95 C174 105 175 121 178 137 C182 155 187 172 190 190 C193 205 197 219 198 234 C200 246 197 256 192 255 C187 254 187 243 184 234 C178 214 171 196 166 176 C162 160 160 146 157 131 C156 150 152 164 151 180 C150 197 158 212 161 232 C164 254 162 284 158 318 L117 318 C116 298 115 280 110 264 C105 280 104 298 103 318 L62 318 C58 284 56 254 59 232 C62 212 70 197 69 180 C68 164 64 150 63 131 C60 146 58 160 54 176 C49 196 42 214 36 234 C33 243 33 254 28 255 C23 256 20 246 22 234 C23 219 27 205 30 190 C33 172 38 155 42 137 C45 121 46 105 52 95 C60 83 79 82 93 76 C98 73 99 69 99 62 C92 56 87 46 87 33 C86 17 95 5 110 5 Z")
    val veins = listOf("M116 128 C110 140 110 160 110 184 L110 226 C110 236 104 246 98 256 C92 270 90 292 89 318", "M110 226 C110 236 116 246 122 256 C128 270 130 292 131 318", "M116 116 C114 100 113 88 113 74 C113 62 116 50 116 38", "M113 88 C130 88 152 92 160 104 C167 118 170 140 175 160 C180 180 186 205 190 232", "M107 88 C90 88 68 92 60 104 C53 118 50 140 45 160 C40 180 34 205 30 232", "M112 116 C107 100 107 86 107 74 C107 62 104 50 104 38").map(::p)
    val lungs = listOf("M105 96 C100 92 93 95 88 104 C82 115 79 130 80 141 C81 147 86 146 92 143 C98 140 104 139 105 133 C106 122 107 105 105 96 Z", "M116 96 C121 92 128 95 133 104 C139 115 142 130 141 141 C140 147 135 146 130 143 C127 141 126 138 127 133 C128 127 124 123 119 122 C115 121 115 105 116 96 Z").map(::p)
    val heart = p("M111 121 C114 115 121 114 125 118 C130 123 129 133 124 139 C120 143 116 145 113 146 C107 141 103 135 104 128 C105 123 108 120 111 121 Z"); val stems = p("M112 121 C111 116 112 112 116 110 M117 117 C118 113 120 111 123 111")
    val thyroid = p("M108 70 C105 65 101 64 100 68 C99 73 101 79 105 79 C108 79 108 76 110 76 C112 76 112 79 115 79 C119 79 121 73 120 68 C119 64 115 65 112 70 C111 72 109 72 108 70 Z")
    val liver = p("M76 158 C80 150 92 148 104 150 C113 151 121 153 126 155 C122 160 114 163 107 167 C100 172 92 178 83 178 C76 178 73 168 76 158 Z")
    val pancreas = p("M100 177 C104 172 112 173 119 171 C126 169 133 164 137 167 C140 170 134 175 128 178 C119 182 110 181 105 185 C100 187 97 182 100 177 Z")
    val kidneys = listOf("M90 184 C84 183 80 189 81 196 C82 203 87 207 91 204 C94 202 91 199 91 196 C91 192 95 187 90 184 Z", "M130 184 C136 183 140 189 139 196 C138 203 133 207 129 204 C126 202 129 199 129 196 C129 192 125 187 130 184 Z").map(::p)
    val gut = p("M98 194 C102 189 118 189 122 194 C126 199 121 203 114 202 C107 201 99 202 98 207 C97 213 104 213 111 212 C118 211 124 213 122 219 C120 225 106 225 100 221")
    val bladder = p("M101 237 C101 230 119 230 119 237 C119 245 115 250 110 251 C105 250 101 245 101 237 Z")
    val bone = p("M139 262 C136 257 142 253 145 257 C149 254 153 259 149 262 C146 265 146 272 146 280 L146 318 L141 318 L141 280 C141 272 142 265 139 262 Z")
    val nodes = listOf(66f to 116f, 154f to 116f, 89f to 81f, 131f to 81f, 91f to 246f, 129f to 246f).map { (x, y) -> Offset(x, y) }
    /** How the drawing comes together, from the back to the front. */
    val order = listOf(Place.BLOOD, Place.BONES, Place.LUNGS, Place.THYROID, Place.KIDNEYS, Place.GUT, Place.PANCREAS, Place.LIVER, Place.HEART, Place.URINE, Place.DEFENCES)
}
/** Where to look at a part from, where its mark sits, and the circles that count as touching it. */
private class Spot(val x: Float, val y: Float, val zoom: Float, val mark: Offset, vararg val touch: Triple<Float, Float, Float>)
private fun t(x: Int, y: Int, r: Int) = Triple(x.toFloat(), y.toFloat(), r.toFloat())
private val spots = mapOf(
    Place.BLOOD to Spot(110f, 160f, 1.0f, Offset(41f, 180f), t(45, 160, 3), t(38, 190, 3), t(32, 225, 3), t(56, 120, 2), t(175, 160, 3), t(182, 190, 3), t(188, 225, 3), t(164, 120, 2), t(110, 38, 12), t(93, 285, 4)),
    Place.HEART to Spot(115f, 127f, 2.3f, Offset(127f, 116f), t(116, 130, 13)), Place.LUNGS to Spot(110f, 119f, 1.9f, Offset(84f, 109f), t(92, 122, 12), t(131, 112, 9), t(136, 134, 6)),
    Place.LIVER to Spot(100f, 163f, 2.1f, Offset(77f, 157f), t(88, 164, 13), t(106, 158, 8)), Place.KIDNEYS to Spot(110f, 195f, 2.0f, Offset(139f, 187f), t(86, 194, 8), t(134, 194, 8)),
    Place.THYROID to Spot(110f, 73f, 2.6f, Offset(121f, 67f), t(110, 72, 10)), Place.PANCREAS to Spot(118f, 176f, 2.3f, Offset(138f, 167f), t(108, 179, 6), t(122, 174, 6), t(134, 169, 5)),
    Place.GUT to Spot(110f, 207f, 2.1f, Offset(97f, 219f), t(110, 200, 10), t(110, 216, 10)), Place.BONES to Spot(143f, 280f, 1.8f, Offset(150f, 256f), t(144, 262, 8), t(143, 285, 8), t(143, 305, 8)),
    Place.DEFENCES to Spot(110f, 118f, 1.25f, Offset(154f, 116f), t(66, 116, 4), t(154, 116, 4), t(89, 81, 4), t(131, 81, 4), t(91, 246, 4), t(129, 246, 4)), Place.URINE to Spot(110f, 241f, 2.4f, Offset(119f, 236f), t(110, 241, 9)))

/** The part under a finger, or the nearest one within [slop] units. */
private fun hit(x: Float, y: Float, slop: Float): Place? = spots.mapValues { (_, s) -> s.touch.minOf { (a, b, r) -> hypot(x - a, y - b) - r } }.minBy { it.value }.takeIf { it.value < slop }?.key

/**
 * A body whose parts take the colour of their latest results. The heart beats at [pulse], the lungs breathe and the blood flows.
 * Parts that have something outside a range carry a mark with an arrow, so the meaning does not hang on the colour.
 */
@Composable
fun BodyFigure(looks: Map<Place, PlaceLook>, describe: String, modifier: Modifier = Modifier, selected: Place? = null, live: Boolean = true, pulse: Double = 66.0, marks: Float = 1f, tap: ((Place?) -> Unit)? = null) {
    val skin = lerp(cs.surfaceContainer, cs.primary, 0.13f); val edge = lerp(cs.surfaceContainer, cs.primary, 0.32f); val idle = lerp(cs.surfaceContainer, cs.onSurfaceVariant, 0.42f); val plate = cs.surfaceContainer
    val paint = Place.entries.associateWith { k -> val s = looks[k]; val (fg, soft) = (s?.status ?: RangeStatus.UNKNOWN).colors(); val f = animateColorAsState(if (s == null) skin else soft, tween(420), label = "fill"); val l = animateColorAsState(if (s == null) idle else fg, tween(420), label = "line"); f to l }
    val dim = Place.entries.associateWith { k -> animateFloatAsState(if (selected == null || selected == k) 1f else 0.26f, tween(320), label = "dim") }
    val icons = mapOf(RangeStatus.ABOVE to painterResource(RangeStatus.ABOVE.icon), RangeStatus.BELOW to painterResource(RangeStatus.BELOW.icon), RangeStatus.DIFFERS to painterResource(RangeStatus.DIFFERS.icon))
    val spot = spots[selected]; val x by animateFloatAsState(spot?.x ?: 110f, Motion.calm(), label = "x"); val y by animateFloatAsState(spot?.y ?: 160f, Motion.calm(), label = "y"); val zoom by animateFloatAsState(spot?.zoom ?: 1f, Motion.calm(), label = "zoom")
    val born = remember { Animatable(if (live) 0f else 1f) }; LaunchedEffect(Unit) { born.animateTo(1f, tween(1500, 120, LinearEasing)) }
    val time = rememberInfiniteTransition(label = "life"); val still = remember { mutableFloatStateOf(0f) }
    val beat by if (live) time.animateFloat(0f, 1f, infiniteRepeatable(tween((60_000 / pulse.coerceIn(40.0, 180.0)).toInt(), easing = LinearEasing)), label = "beat") else still
    val breath by if (live) time.animateFloat(0f, 1f, infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath") else still
    val flow by if (live) time.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "flow") else still
    val measure = remember { PathMeasure().apply { setPath(Art.body, true) } }; val part = remember { Path() }
    val pick by rememberUpdatedState(tap)
    fun Size.unit() = minOf(width / Art.W, height / Art.H)
    Canvas(modifier.clipToBounds().clearAndSetSemantics { contentDescription = describe }.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).then(if (tap == null) Modifier else Modifier.pointerInput(Unit) {
        detectTapGestures { p -> val k = Size(size.width.toFloat(), size.height.toFloat()).unit() * zoom; pick?.invoke(hit((p.x - size.width / 2f) / k + x, (p.y - size.height / 2f) / k + y, 16f / zoom)) }
    })) {
        val k = size.unit() * zoom; val b = born.value
        withTransform({ translate(size.width / 2f, size.height / 2f); scale(k, k, Offset.Zero); translate(-x, -y) }) {
            drawPath(Art.body, skin, (b * 2.2f - 0.7f).coerceIn(0f, 1f)); part.rewind(); measure.getSegment(0f, measure.length * (b * 1.7f).coerceAtMost(1f), part, true); drawPath(if (b >= 0.6f) Art.body else part, edge, style = Stroke(1.2f, cap = StrokeCap.Round))
            Art.order.forEachIndexed { i, place ->
                val come = ((b - 0.3f - i * 0.035f) / 0.28f).coerceIn(0f, 1f); if (come <= 0f) return@forEachIndexed
                val s = spots.getValue(place); val (f, l) = paint.getValue(place); val a = dim.getValue(place).value * come; val fill = f.value; val line = l.value; val known = looks[place] != null
                if (place == selected) { val r = 34f / zoom.pow(0.35f) * (1f + 0.06f * sin(breath * 3.14f)); if (place != Place.BLOOD && place != Place.DEFENCES) drawCircle(Brush.radialGradient(listOf(line.copy(alpha = 0.34f), Color.Transparent), Offset(s.x, s.y), r), r, Offset(s.x, s.y)) }
                val pop = 0.7f + 0.3f * FastOutSlowInEasing.transform(come)
                fun organ(p: Path, fillAlpha: Float = 1f) { drawPath(p, fill, a * fillAlpha); drawPath(p, line, a, Stroke(1.45f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                when (place) {
                    Place.BLOOD -> { val on = place == selected; Art.veins.forEach { v -> drawPath(v, line, a * if (known) (if (on) 0.6f else 0.34f) else 0.45f, Stroke(if (on) 2.6f else 1.7f, cap = StrokeCap.Round))
                        if (known && live) drawPath(v, line, a * if (on) 1f else 0.75f, Stroke(if (on) 2.6f else 1.7f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f, 15.5f), -18f * flow))) } }
                    Place.LUNGS -> scale(pop * (0.985f + 0.035f * breath), pop * (0.985f + 0.035f * breath), Offset(110f, 100f)) { Art.lungs.forEach { organ(it, 0.72f) } }
                    // Two beats close together, then a rest, as a heart does.
                    Place.HEART -> { val v = beat; val z = 1f + 0.075f * bump(v, 0.10f, 0.075f) + 0.045f * bump(v, 0.32f, 0.08f); scale(pop * z, pop * z, Offset(115f, 130f)) { drawPath(Art.stems, line, a, Stroke(1.45f, cap = StrokeCap.Round)); organ(Art.heart) } }
                    Place.LIVER -> scale(pop, pop, Offset(s.x, s.y)) { organ(Art.liver) }
                    Place.THYROID -> scale(pop, pop, Offset(s.x, s.y)) { organ(Art.thyroid) }
                    Place.PANCREAS -> scale(pop, pop, Offset(s.x, s.y)) { organ(Art.pancreas) }
                    Place.KIDNEYS -> scale(pop, pop, Offset(s.x, s.y)) { Art.kidneys.forEach { organ(it) } }
                    Place.GUT -> scale(pop, pop, Offset(s.x, s.y)) { drawPath(Art.gut, line, a, Stroke(7.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)); drawPath(Art.gut, plate, a, Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round)); drawPath(Art.gut, fill, a, Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                    Place.URINE -> scale(pop, pop, Offset(s.x, s.y)) { organ(Art.bladder) }
                    Place.BONES -> organ(Art.bone)
                    Place.DEFENCES -> Art.nodes.forEach { n -> val r = (if (place == selected) 3.6f + 0.5f * breath else 2.7f) * pop; drawCircle(fill, r, n, a); drawCircle(line, r, n, a, Stroke(1.25f)) }
                }
            }
            // The legs fade out, because the drawing ends there.
            drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = 276f, endY = 317f), Offset(-400f, 276f), Size(1020f, 400f), blendMode = BlendMode.DstIn)
            Art.order.forEach { place -> val look = looks[place] ?: return@forEach; val icon = icons[look.status] ?: return@forEach; val come = ((b - 0.72f) / 0.28f).coerceIn(0f, 1f); val a = dim.getValue(place).value * come; val m = spots.getValue(place).mark; val r = 5.2f * marks / zoom.pow(0.75f) * (0.4f + 0.6f * FastOutSlowInEasing.transform(come)); val c = paint.getValue(place).second.value
                drawCircle(plate, r * 1.24f, m, a); drawCircle(c, r, m, a); val d = r * 1.36f; translate(m.x - d / 2, m.y - d / 2) { with(icon) { draw(Size(d, d), a, ColorFilter.tint(plate)) } } }
        }
    }
}
/** A smooth rise and fall around [at]. */
private fun bump(v: Float, at: Float, width: Float): Float { val d = (v - at) / width; return kotlin.math.exp(-d * d) }
