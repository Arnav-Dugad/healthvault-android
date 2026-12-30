package io.github.arnavdugad.healthvault.ui.records

import io.github.arnavdugad.healthvault.ui.assistant.Written
import io.github.arnavdugad.healthvault.ui.assistant.InsightView
import io.github.arnavdugad.healthvault.ui.assistant.WorkLine
import io.github.arnavdugad.healthvault.ui.assistant.Orb
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.ai.Mind
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.Box as Spot
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.export.Exporter
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ViewerState(val document: Document?, val pages: List<Page>, val results: List<LabResult>, val who: Profile?)

@HiltViewModel
class ViewerVm @Inject constructor(private val documents: Documents, labs: Labs, private val mind: Mind, settings: Settings, people: People, private val exporter: Exporter, private val share: Share, messages: Messages) : Vm(messages) {
    private val id = MutableStateFlow<String?>(null)
    val state = id.filterNotNull().flatMapLatest { i -> combine(documents.watch(i), documents.pages(i), labs.ofDocument(i), people.now) { d, p, l, a -> ViewerState(d?.takeIf { it.profileId == null || a[it.profileId] != null }, p, l, a[d?.profileId]) } }.keep()
    val work = mind.work; val on = mind.on.keep(); val prefs = settings.state
    fun load(i: String) { id.value = i }
    fun again(d: Document) = act { mind.again(d.id) }
    fun key(l: List<LabResult>) = mind.key(l)
    suspend fun page(d: Document, p: Page, width: Int, original: Boolean): Bitmap? = runCatching { documents.page(d, p, width, original) }.getOrNull()
    fun star(d: Document) = act { documents.star(d.id, !d.starred) }
    fun saveText(p: Page, t: String) = act { documents.saveText(p, t) }
    fun delete(d: Document, then: () -> Unit) = act { documents.delete(d.id); then(); messages.say { it.getString(R.string.document_deleted) } }
    fun share(c: android.content.Context, d: Document) = act { share.send(c, exporter.document(d)) }
}

@Composable
fun ViewerScreen(r: Viewer, vm: ViewerVm = hiltViewModel()) {
    LaunchedEffect(r.id) { vm.load(r.id) }; val nav = LocalNav.current; val c = LocalContext.current; val s = vm.state.collectAsStateWithLifecycle().value; val d = s?.document
    var chrome by remember { mutableStateOf(true) }; var info by remember { mutableStateOf(false) }; var ai by remember { mutableStateOf(false) }; val work by vm.work.collectAsStateWithLifecycle(); val on by vm.on.collectAsStateWithLifecycle(); val prefs by vm.prefs.collectAsStateWithLifecycle(); var texts by remember { mutableStateOf(false) }; var share by remember { mutableStateOf(false) }; var delete by remember { mutableStateOf(false) }; var original by remember { mutableStateOf(false) }
    val pager = rememberPagerState(r.page) { (s?.pages?.size ?: d?.pages ?: (r.page + 1)).coerceAtLeast(1) }; val spot = s?.results?.firstOrNull { it.id == r.result }; var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(s?.pages?.size) { if (s != null && r.page in 0 until s.pages.size && pager.currentPage != r.page && r.page > 0) pager.scrollToPage(r.page) }
    Box(Modifier.fillMaxSize().background(if (chrome) cs.background else Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, beyondViewportPageCount = 1, pageSpacing = 12.dp) { i ->
            val p = s?.pages?.getOrNull(i)
            ZoomPage(if (i == 0) "page-${r.id}" else null, d, p, { w -> if (d != null && p != null) vm.page(d, p, w, original) else null }, original, spot?.box?.takeIf { spot.page == i }, { chrome = !chrome }) { if (i == pager.currentPage) zoomed = it }
        }
        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().background(cs.background.copy(alpha = 0.94f)).statusBarsPadding().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = nav::back); Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Text(d?.name().orEmpty(), style = ty.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); if (d != null) Text(listOfNotNull(s.who?.name, Format.long(c, d.day)).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant, maxLines = 1) }
                if (d != null) { RoundButton(if (d.starred) R.drawable.ic_star_f else R.drawable.ic_star, if (d.starred) stringResource(R.string.remove_star) else stringResource(R.string.star), tint = if (d.starred) cs.tertiary else Color.Unspecified) { vm.star(d) }; RoundButton(R.drawable.ic_info, stringResource(R.string.details)) { info = true } }
            }
        }
        AnimatedVisibility(chrome && d != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(cs.background.copy(alpha = 0.94f)).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                if (pager.pageCount > 1) Text(stringResource(R.string.page_of, "${pager.currentPage + 1}", "${pager.pageCount}"), style = ty.labelMedium.digits, color = cs.onSurfaceVariant)
                val job = d?.let { work[it.id] }; val seen = d?.insight?.takeIf { it.says && (it.from.isEmpty() || it.from == vm.key(s.results)) }
                if (job != null) WorkLine(job, Modifier.widthIn(max = 560.dp).padding(horizontal = 6.dp))
                else if (seen != null) Panel(Modifier.widthIn(max = 560.dp).fillMaxWidth(), onClick = { ai = true }, padding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Orb(26.dp, moving = false); Text(seen.summary.ifBlank { stringResource(R.string.what_the_ai_read_here) }, Modifier.weight(1f).padding(horizontal = 12.dp), style = ty.bodyMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Icon(R.drawable.ic_chevron_right, tint = cs.outline, size = 20.dp) } }
                if (d != null) Row(Modifier.widthIn(max = 560.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    val wait = s.results.count { it.status == Verification.PENDING }
                    if (d.profileId == null) PrimaryButton(stringResource(R.string.file_it), Modifier.weight(1f)) { nav.go(Filing(d.id, true)) }
                    else if (wait > 0) PrimaryButton(pluralStringResource(R.plurals.check_results, wait, wait), Modifier.weight(1f), R.drawable.ic_flask) { nav.go(Results(d.id)) }
                    else if (s.results.isNotEmpty()) PrimaryButton(pluralStringResource(R.plurals.results, s.results.size, s.results.size), Modifier.weight(1f), R.drawable.ic_flask) { nav.go(Report(d.id)) }
                    SoftButton(stringResource(R.string.text), Modifier.then(if (d.profileId != null && s.results.isEmpty()) Modifier.weight(1f) else Modifier), R.drawable.ic_note) { texts = true }; RoundButton(R.drawable.ic_share, stringResource(R.string.share), filled = true) { share = true }
                }
            }
        }
    }
    if (d == null) return
    if (ai) d.insight?.let { i -> Sheet(stringResource(R.string.in_short), { ai = false }) {
        val filed = d.profileId != null; InsightView(i, if (filed) ({ m -> ai = false; nav.go(MedicineEdit(null, d.id, m.name, m.strength, m.pattern, m.duration, m.food)) }) else null, if (filed) ({ ai = false; nav.go(Receipt(d.id)) }) else null, prefs?.currency ?: "INR")
        Written(i.model); if (on == true) SoftButton(stringResource(R.string.read_it_again), Modifier.fillMaxWidth(), R.drawable.ic_refresh) { ai = false; vm.again(d) } } }
    if (info) Sheet(stringResource(R.string.details), { info = false }) {
        Group { Line(stringResource(R.string.kind), text(d.category.res)); Hairline(); Line(stringResource(R.string.date), Format.date(d.day)); if (d.hospital.isNotBlank()) { Hairline(); Line(stringResource(R.string.place), d.hospital) }; if (d.doctorName.isNotBlank()) { Hairline(); Line(stringResource(R.string.doctor), d.doctorName) }; Hairline(); Line(stringResource(R.string.pages), "${d.pages}"); Hairline(); Line(stringResource(R.string.stored_encrypted), Format.size(d.bytes)) }
        if (d.notes.isNotBlank()) Note(d.notes, icon = R.drawable.ic_note)
        if (s.pages.any { it.original != null && it.image != null }) Group { SwitchItem(stringResource(R.string.show_the_untouched_photo), stringResource(R.string.the_original_is_always_kept_next_to_the_clea), R.drawable.ic_photo, original) { original = it } }
        Group { Item(stringResource(R.string.edit_details), icon = R.drawable.ic_edit, onClick = { info = false; nav.go(Filing(d.id)) }); if (d.category == DocCategory.LAB && d.profileId != null) { Hairline(58.dp); Item(stringResource(R.string.read_results_again), sub = stringResource(R.string.results_you_confirmed_stay_as_they_are), icon = R.drawable.ic_refresh, onClick = { info = false; nav.go(Results(d.id)) }) }; if (on == true && work[d.id] == null) { Hairline(58.dp); Item(stringResource(R.string.let_the_ai_read_it_again), icon = R.drawable.ic_spark, onClick = { info = false; vm.again(d) }) }
            if (d.category == DocCategory.PRESCRIPTION && d.profileId != null) { Hairline(58.dp); Item(stringResource(R.string.add_a_medicine_from_this), icon = R.drawable.ic_pill, onClick = { info = false; nav.go(MedicineEdit(document = d.id)) }) }; Hairline(58.dp); Item(stringResource(R.string.delete_document), icon = R.drawable.ic_trash, tint = cs.error, onClick = { info = false; delete = true }) }
    }
    if (texts) { val p = s.pages.getOrNull(pager.currentPage); var edit by remember(p?.id) { mutableStateOf(false) }; var t by remember(p?.id, p?.text) { mutableStateOf(p?.text.orEmpty()) }
        Sheet(stringResource(R.string.text_on_this_page), { texts = false }) { Text(if (p?.edited == true) stringResource(R.string.corrected_by_hand) else stringResource(R.string.read_on_this_phone_it_can_contain_mistakes), style = ty.bodySmall, color = cs.onSurfaceVariant)
            if (edit) { Field(t, { t = it }, stringResource(R.string.text), lines = 8, max = 50_000); PrimaryButton(stringResource(R.string.save), Modifier.fillMaxWidth()) { if (p != null) vm.saveText(p, t); edit = false } } else { Panel { SelectionContainer { Text(t.ifBlank { stringResource(R.string.no_text_on_this_page) }, style = ty.bodyMedium) } }; if (p != null) SoftButton(stringResource(R.string.correct_the_text), icon = R.drawable.ic_edit) { edit = true } } } }
    if (share) ShareWarning(d.name(), { share = false }) { vm.share(c, d) }
    if (delete) Ask(stringResource(R.string.delete_this_document), stringResource(R.string.the_files_and_the_results_read_from_them_are), stringResource(R.string.delete), true, { delete = false }) { vm.delete(d) { nav.back() } }
}
@Composable fun Line(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp), Arrangement.spacedBy(16.dp)) { Text(label, style = ty.bodyMedium, color = cs.onSurfaceVariant); Text(value, Modifier.weight(1f), style = ty.titleSmall.digits, textAlign = androidx.compose.ui.text.style.TextAlign.End) }

/** Pinch, drag and double tap. A sharper rendering is loaded once the page is enlarged. [spot] is framed and pulses once. */
@Composable
fun ZoomPage(key: String?, d: Document?, p: Page?, load: suspend (Int) -> Bitmap?, original: Boolean, spot: Spot?, tap: () -> Unit, zoomed: (Boolean) -> Unit) {
    var img by remember(p?.id, original) { mutableStateOf<Bitmap?>(null) }; var failed by remember(p?.id) { mutableStateOf(false) }; val scale = remember { Animatable(1f) }; var off by remember { mutableStateOf(Offset.Zero) }; var box by remember { mutableStateOf(IntSize.Zero) }; val scope = rememberCoroutineScope()
    val sharp = scale.targetValue > 1.6f
    LaunchedEffect(p?.id, d?.id, sharp, original) { if (p != null && d != null) load(if (sharp) 2600 else 1240)?.let { img = it } ?: run { if (img == null) failed = true } }
    LaunchedEffect(scale.targetValue > 1.02f) { zoomed(scale.targetValue > 1.02f) }
    fun limit(o: Offset, s: Float): Offset { val b = img ?: return Offset.Zero; val fit = minOf(box.width.toFloat() / b.width, box.height.toFloat() / b.height); val mx = ((b.width * fit * s - box.width) / 2).coerceAtLeast(0f); val my = ((b.height * fit * s - box.height) / 2).coerceAtLeast(0f); return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my)) }
    val glow = remember { Animatable(0f) }; LaunchedEffect(spot, img != null) { if (spot != null && img != null) { glow.animateTo(1f, tween(500)); repeat(2) { glow.animateTo(0.55f, tween(420)); glow.animateTo(1f, tween(420)) } } }; val mark = cs.primary
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { box = it }.pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(false); do { val e = awaitPointerEvent(); val z = e.calculateZoom(); val pan = e.calculatePan()
            if (e.changes.count { it.pressed } > 1 || scale.value > 1.02f) { val c = e.calculateCentroid(false) - Offset(size.width / 2f, size.height / 2f); val n = (scale.value * z).coerceIn(1f, 6f); val f = n / scale.value; if (c.x.isFinite()) off = limit((off - c) * f + c + pan, n); scope.launch { scale.snapTo(n) }; e.changes.forEach { if (it.positionChanged()) it.consume() } } } while (e.changes.any { it.pressed }) }
    }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { t -> scope.launch { if (scale.value > 1.1f) { val from = off; val s0 = scale.value; scale.animateTo(1f, Motion.soft()) { off = from * ((value - 1) / (s0 - 1)).coerceIn(0f, 1f) } } else { val c = t - Offset(size.width / 2f, size.height / 2f); scale.animateTo(2.6f, Motion.soft()) { off = limit(c * (1 - value), value) } } } }, onTap = { tap() }) }, Alignment.Center) {
        val b = img
        if (b != null) Image(b.asImageBitmap(), stringResource(R.string.page_a265, "${(p?.number ?: 0) + 1}"), Modifier.padding(vertical = 0.dp).fillMaxSize().graphicsLayer { scaleX = scale.value; scaleY = scale.value; translationX = off.x; translationY = off.y }.wrapContentSize().aspectRatio(b.width.toFloat() / b.height).then(if (key != null) Modifier.shared(key) else Modifier).drawWithContent { drawContent(); if (spot != null) { val k = size.width / 1000f; val o = Offset(spot.x0 * k - 6.dp.toPx(), spot.y0 * k - 5.dp.toPx()); val z = Size((spot.x1 - spot.x0) * k + 12.dp.toPx(), (spot.y1 - spot.y0) * k + 10.dp.toPx()); drawRoundRect(mark.copy(alpha = 0.16f * glow.value), o, z, CornerRadius(6.dp.toPx())); drawRoundRect(mark.copy(alpha = glow.value), o, z, CornerRadius(6.dp.toPx()), style = Stroke(2.dp.toPx())) } }, contentScale = ContentScale.Fit)
        else if (failed) Empty(R.drawable.ic_alert, stringResource(R.string.this_page_cannot_be_shown), stringResource(R.string.the_file_may_be_damaged))
        else if (d != null && key != null) Thumb(d, Modifier.fillMaxWidth(0.94f).aspectRatio(0.72f), 480) else CircularProgressIndicator()
    }
}
