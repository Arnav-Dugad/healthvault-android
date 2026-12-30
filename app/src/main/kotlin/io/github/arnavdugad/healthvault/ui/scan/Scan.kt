package io.github.arnavdugad.healthvault.ui.scan

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.scan.Pt
import io.github.arnavdugad.healthvault.core.scan.Quad
import io.github.arnavdugad.healthvault.core.scan.ScanFilter
import io.github.arnavdugad.healthvault.data.repo.Documents
import io.github.arnavdugad.healthvault.scan.PageCamera
import io.github.arnavdugad.healthvault.scan.PageMaker
import io.github.arnavdugad.healthvault.scan.Shot
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

@HiltViewModel
class ScanVm @Inject constructor(private val maker: PageMaker, private val documents: Documents, private val lock: AppLock, private val scope: CoroutineScope, messages: Messages) : Vm(messages) {
    val shots = MutableStateFlow<List<Shot>>(emptyList()); val saving = MutableStateFlow(false); private var saved = false; private val one = Mutex()
    fun add(jpeg: ByteArray, seen: Quad?) = act { val s = maker.keep(jpeg).let { if (it.quad === Quad.FULL && seen != null) it.copy(quad = seen) else it }; shots.value += s; draw(s.id) }
    fun change(id: String, f: (Shot) -> Shot) { shots.value = shots.value.map { if (it.id == id) f(it) else it }; act { draw(id) } }
    /** Previews are made one after another, so many pages do not fill the memory. */
    private suspend fun draw(id: String) = one.withLock { val s = shots.value.firstOrNull { it.id == id } ?: return@withLock; val b = maker.render(s, 1100); shots.value = shots.value.map { if (it.id == id && it.copy(preview = null) == s.copy(preview = null)) it.copy(preview = b) else it } }
    fun remove(id: String) { shots.value.firstOrNull { it.id == id }?.let(maker::drop); shots.value = shots.value.filterNot { it.id == id } }
    fun move(id: String, by: Int) { val l = shots.value.toMutableList(); val i = l.indexOfFirst { it.id == id }; val j = i + by; if (i >= 0 && j in l.indices) { val x = l.removeAt(i); l.add(j, x); shots.value = l } }
    suspend fun photo(s: Shot) = maker.photo(s, 1400)
    fun save(then: (String) -> Unit) = act { if (saving.value || shots.value.isEmpty()) return@act; saving.value = true; try { val id = documents.addScan(shots.value.map { maker.finish(it) }); saved = true; shots.value = emptyList(); then(id) } finally { saving.value = false } }
    fun leaving() { lock.expectReturn = true }
    override fun onCleared() { if (!saved) { val left = shots.value; scope.launch { left.forEach(maker::drop) } } }
}

private enum class Stage { CAMERA, REVIEW }
private val Night = Color(0xFF0B1312); private val Mint = Color(0xFF82D6C6)

@Composable
fun ScanScreen(vm: ScanVm = hiltViewModel(), app: AppVm = hiltViewModel()) = io.github.arnavdugad.healthvault.ui.theme.HealthVaultTheme(io.github.arnavdugad.healthvault.data.ThemeMode.DARK, false) {
    // The scanner is always dark, so that the page is the brightest thing on the screen.
    val window = androidx.activity.compose.LocalActivity.current?.window
    DisposableEffect(window) { val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }; val before = bars?.isAppearanceLightStatusBars ?: false; bars?.isAppearanceLightStatusBars = false; bars?.isAppearanceLightNavigationBars = false; onDispose { bars?.isAppearanceLightStatusBars = before; bars?.isAppearanceLightNavigationBars = before } }
    Scanner(vm, app)
}

@Composable
private fun Scanner(vm: ScanVm, app: AppVm) {
    val nav = LocalNav.current; val c = LocalContext.current; val shots by vm.shots.collectAsStateWithLifecycle(); val saving by vm.saving.collectAsStateWithLifecycle(); var stage by remember { mutableStateOf(Stage.CAMERA) }; var leave by remember { mutableStateOf(false) }; var crop by remember { mutableStateOf<Shot?>(null) }
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }; var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; refused = !it }; LifecycleResumeEffect(Unit) { allowed = ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED; onPauseOrDispose { } }
    fun taken(l: List<Uri>) { if (l.isNotEmpty()) app.importAll(l, { nav.swap(Filing(it, true)) }) { nav.back(); nav.tab(Records) } }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { taken(it) }; val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { taken(it) }
    fun pickPhotos() { vm.leaving(); photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }; fun pickFiles() { vm.leaving(); files.launch(arrayOf("application/pdf", "image/*")) }
    fun out() { if (shots.isEmpty()) nav.back() else leave = true }
    BackHandler { if (crop != null) crop = null else if (stage == Stage.REVIEW) stage = Stage.CAMERA else out() }
    LaunchedEffect(shots.isEmpty()) { if (shots.isEmpty()) stage = Stage.CAMERA }
    Box(Modifier.fillMaxSize().background(Night)) {
        AnimatedContent(if (crop != null) 2 else stage.ordinal, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, label = "stage") { v -> when (v) {
            2 -> crop?.let { CropEditor(it, vm, { crop = null }) { q -> vm.change(it.id) { s -> s.copy(quad = q) }; crop = null } }
            1 -> Review(shots, saving, vm, { stage = Stage.CAMERA }, { crop = it }) { vm.save { nav.swap(Filing(it, true)) } }
            else -> if (allowed) Live(shots, vm, ::out, ::pickPhotos, ::pickFiles) { stage = Stage.REVIEW } else NoCamera(refused, ::out, { if (refused) c.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) else ask.launch(Manifest.permission.CAMERA) }, ::pickPhotos, ::pickFiles)
        } }
    }
    if (leave) Ask(stringResource(R.string.throw_these_pages_away), pluralStringResource(R.plurals.pages_have_not_been_saved, shots.size, shots.size), stringResource(R.string.throw_away), true, { leave = false }) { nav.back() }
}

@Composable private fun NoCamera(refused: Boolean, back: () -> Unit, ask: () -> Unit, photos: () -> Unit, files: () -> Unit) = Column(Modifier.fillMaxSize().background(cs.background).safeDrawingPadding().padding(20.dp)) { RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = back)
    Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) { Empty(R.drawable.ic_scan, stringResource(R.string.scan_with_the_camera), stringResource(R.string.healthvault_finds_the_page_straightens_it_an)); PrimaryButton(if (refused) stringResource(R.string.open_settings) else stringResource(R.string.allow_the_camera), Modifier.fillMaxWidth(), R.drawable.ic_camera, onClick = ask) }
    Group(Modifier.padding(top = 16.dp)) { Item(stringResource(R.string.choose_photos), icon = R.drawable.ic_photo, onClick = photos); Hairline(58.dp); Item(stringResource(R.string.choose_files), sub = stringResource(R.string.pdf_reports_from_email_or_downloads), icon = R.drawable.ic_file_pdf, onClick = files) } }

/** The camera. When a page lies still, the ring fills and the picture is taken by itself. */
@Composable
private fun Live(shots: List<Shot>, vm: ScanVm, back: () -> Unit, photos: () -> Unit, files: () -> Unit, done: () -> Unit) {
    val c = LocalContext.current; val owner = LocalLifecycleOwner.current; val view = LocalView.current; val h = LocalHapticFeedback.current; val scope = rememberCoroutineScope(); val cam = remember { PageCamera() }; val wide = windowSize.let { it.width > it.height }
    val request by cam.surface.collectAsStateWithLifecycle(); val seen by cam.page.collectAsStateWithLifecycle(); val torchable by cam.hasTorch.collectAsStateWithLifecycle(); var torch by remember { mutableStateOf(false) }; var auto by remember { mutableStateOf(true) }; var busy by remember { mutableStateOf(false) }; var broken by remember { mutableStateOf(false) }
    val ring = remember { Animatable(0f) }; val flash = remember { Animatable(0f) }; val fly = remember { Animatable(1f) }; var flying by remember { mutableStateOf<ImageBitmap?>(null) }; var last by remember { mutableStateOf<Quad?>(null) }
    LaunchedEffect(owner, wide) { try { cam.run(c, owner, view.display?.rotation ?: 0) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { broken = true } }
    val corners = remember { List(4) { Animatable(Offset(0.5f, 0.5f), Offset.VectorConverter) } }; val show = remember { Animatable(0f) }
    LaunchedEffect(seen) { val q = seen; if (q != null) { q.points.forEachIndexed { i, p -> launch { if (show.value < 0.05f) corners[i].snapTo(Offset(0.5f + (p.x - 0.5f) * 1.12f, 0.5f + (p.y - 0.5f) * 1.12f)); corners[i].animateTo(Offset(p.x, p.y), androidx.compose.animation.core.spring(0.8f, 380f)) } }; show.animateTo(1f, tween(160)) } else { kotlinx.coroutines.delay(260); show.animateTo(0f, tween(220)) } }
    fun shoot() { if (busy) return; busy = true; val q = seen; scope.launch { try { h.performHapticFeedback(HapticFeedbackType.Confirm); launch { flash.snapTo(0.75f); flash.animateTo(0f, tween(320)) }; val jpeg = cam.shoot(c); last = q; vm.add(jpeg, q) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { vm.messages.say { problem(it, e) } } finally { busy = false; ring.snapTo(0f) } } }
    // Still for most of a second, and not the page that was just taken.
    var steady by remember { mutableStateOf<Quad?>(null) }
    LaunchedEffect(seen == null) { if (seen == null) { steady = null; ring.snapTo(0f); kotlinx.coroutines.delay(500); last = null } }
    LaunchedEffect(seen) { val q = seen ?: return@LaunchedEffect; val l = last; if (l != null && q.distance(l) > 0.16f) last = null; val s = steady; if (s == null || s.distance(q) > 0.035f) steady = q }
    LaunchedEffect(steady, auto, busy, last) { ring.snapTo(0f); if (auto && !busy && last == null && (steady?.area() ?: 0f) >= 0.16f) { kotlinx.coroutines.delay(280); ring.animateTo(1f, tween(850, easing = LinearEasing)); shoot() } }
    val far = (seen?.area() ?: 1f) < 0.16f
    var count by remember { mutableIntStateOf(shots.size) }; LaunchedEffect(shots.lastOrNull()?.preview) { val p = shots.lastOrNull()?.preview; if (p != null && shots.size > count) { count = shots.size; flying = p.asImageBitmap(); fly.snapTo(0f); fly.animateTo(1f, Motion.soft()); flying = null } else if (shots.size < count) count = shots.size }
    val hint = when { broken -> stringResource(R.string.the_camera_is_not_available); busy -> stringResource(R.string.hold_still); seen == null -> stringResource(R.string.lay_the_page_flat_on_a_darker_surface); last != null -> stringResource(R.string.turn_to_the_next_page); far -> stringResource(R.string.move_closer); auto -> stringResource(R.string.hold_still_the_picture_is_taken_by_itself); else -> stringResource(R.string.ready) }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        val finder: @Composable (Modifier) -> Unit = { m -> Box(m.aspectRatio(if (wide) 4f / 3 else 3f / 4).clip(RoundedCornerShape(22.dp)).background(Color.Black)) {
            request?.let { CameraXViewfinder(it, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Canvas(Modifier.fillMaxSize()) { if (show.value > 0.01f) { val p = corners.map { Offset(it.value.x * size.width, it.value.y * size.height) }; val path = Path().apply { moveTo(p[0].x, p[0].y); for (i in 1..3) lineTo(p[i].x, p[i].y); close() }; drawPath(path, Mint.copy(alpha = 0.16f * show.value)); drawPath(path, Mint.copy(alpha = 0.7f * show.value), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)); brackets(p, Mint.copy(alpha = show.value)) }; if (flash.value > 0) drawRect(Color.White.copy(alpha = flash.value)) }
            flying?.let { b -> Image(b, null, Modifier.fillMaxSize().padding(26.dp).graphicsLayer { val t = fly.value; val s = 1f - 0.86f * t; scaleX = s; scaleY = s; translationX = -size.width * 0.42f * t; translationY = size.height * 0.72f * t; alpha = if (t > 0.96f) 0f else 1f }) }
        } }
        val bar: @Composable () -> Unit = { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Dark(R.drawable.ic_x, stringResource(R.string.close), onClick = back); Spacer(Modifier.weight(1f)); Row(Modifier.clip(CircleShape).background(Color.White.copy(alpha = if (auto) 0.2f else 0.08f)).clickable(role = Role.Switch) { auto = !auto; h.performHapticFeedback(HapticFeedbackType.ToggleOn) }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(if (auto) R.drawable.ic_wand else R.drawable.ic_hand, tint = Color.White, size = 18.dp); Text(if (auto) stringResource(R.string.automatic) else stringResource(R.string.by_hand), color = Color.White, style = ty.labelLarge) }; Spacer(Modifier.weight(1f)); if (torchable) Dark(R.drawable.ic_bolt, if (torch) stringResource(R.string.light_off) else stringResource(R.string.light_on), torch) { torch = !torch; cam.torch(torch) } else Spacer(Modifier.size(48.dp)) } }
        val say: @Composable () -> Unit = { Text(hint, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Color.White.copy(alpha = 0.92f), style = ty.titleSmall, textAlign = TextAlign.Center) }
        val controls: @Composable () -> Unit = { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(Modifier.size(84.dp), Alignment.Center) { if (shots.isEmpty()) Row { Dark(R.drawable.ic_photo, stringResource(R.string.choose_photos), onClick = photos) } else Tray(shots, done) }
            Shutter(ring.value, busy, !broken) { shoot() }
            Box(Modifier.size(84.dp), Alignment.Center) { if (shots.isEmpty()) Dark(R.drawable.ic_file_pdf, stringResource(R.string.choose_files), onClick = files) else Column(horizontalAlignment = Alignment.CenterHorizontally) { val src = remember { MutableInteractionSource() }; Box(Modifier.size(58.dp).press(src, 0.9f).clip(CircleShape).background(Mint).clickable(src, null, role = Role.Button, onClick = done), Alignment.Center) { Icon(R.drawable.ic_check, stringResource(R.string.done), tint = Night, size = 28.dp) } } }
        } }
        if (wide) Row(Modifier.fillMaxSize().padding(16.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) { finder(Modifier.fillMaxHeight()); Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.SpaceBetween) { bar(); say(); controls() } }
        else Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) { bar(); finder(Modifier.weight(1f, false).padding(vertical = 10.dp)); say(); Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) { controls() } }
    }
}
private fun DrawScope.brackets(p: List<Offset>, c: Color) { for (i in 0..3) { val a = p[i]; for (b in listOf(p[(i + 1) % 4], p[(i + 3) % 4])) { val d = b - a; val l = d.getDistance(); if (l > 1) drawLine(c, a, a + d * (minOf(30.dp.toPx(), l * 0.3f) / l), 4.5.dp.toPx(), StrokeCap.Round) } } }
@Composable private fun Dark(icon: Int, label: String, on: Boolean = false, onClick: () -> Unit) = Box(Modifier.size(52.dp).clip(CircleShape).background(if (on) Mint else Color.White.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onClick), Alignment.Center) { Icon(icon, label, tint = if (on) Night else Color.White) }
@Composable private fun Shutter(p: Float, busy: Boolean, enabled: Boolean, onClick: () -> Unit) { val src = remember { MutableInteractionSource() }; val said = stringResource(R.string.take_the_picture)
    Box(Modifier.size(84.dp).press(src, 0.92f).clip(CircleShape).clickable(src, null, enabled && !busy, role = Role.Button, onClick = onClick).semantics { contentDescription = said }, Alignment.Center) { Canvas(Modifier.fillMaxSize()) { val w = 5.dp.toPx(); drawCircle(Color.White.copy(alpha = 0.3f), size.minDimension / 2 - w / 2, style = Stroke(w)); drawArc(Mint, -90f, 360 * p, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round)); drawCircle(Color.White, size.minDimension / 2 - 11.dp.toPx()) }; if (busy) CircularProgressIndicator(Modifier.size(30.dp), Night, 3.dp) } }
@Composable private fun Tray(shots: List<Shot>, open: () -> Unit) { val said = pluralStringResource(R.plurals.pages_open_them, shots.size, shots.size); Box(Modifier.size(64.dp, 76.dp).pressable(open).semantics { contentDescription = said }) { shots.takeLast(3).forEachIndexed { i, s -> val k = minOf(shots.size, 3) - 1 - i; Box(Modifier.fillMaxSize().padding(6.dp).graphicsLayer { rotationZ = k * -7f; translationX = k * -5f }.clip(RoundedCornerShape(7.dp)).background(Color.White)) { s.preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } } }; Box(Modifier.align(Alignment.TopEnd).size(24.dp).background(Mint, CircleShape), Alignment.Center) { Text("${shots.size}", color = Night, style = ty.labelMedium.digits) } } }

@Composable private fun Review(shots: List<Shot>, saving: Boolean, vm: ScanVm, more: () -> Unit, crop: (Shot) -> Unit, save: () -> Unit) {
    val pager = rememberPagerState { shots.size }; val s = shots.getOrNull(pager.currentPage) ?: shots.lastOrNull(); val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Dark(R.drawable.ic_arrow_left, stringResource(R.string.back_to_the_camera), onClick = more); Text(stringResource(R.string.page_of, "${pager.currentPage + 1}", "${shots.size}"), Modifier.weight(1f), Color.White, style = ty.titleMedium.digits, textAlign = TextAlign.Center); Dark(R.drawable.ic_trash, stringResource(R.string.delete_this_page)) { s?.let { vm.remove(it.id) } } }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 34.dp), pageSpacing = 14.dp, key = { shots.getOrNull(it)?.id ?: it }) { i -> val x = shots.getOrNull(i); Box(Modifier.fillMaxSize().padding(vertical = 8.dp), Alignment.Center) { AnimatedContent(x?.preview, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) }, label = "page") { b -> if (b == null) CircularProgressIndicator(color = Mint) else Image(b.asImageBitmap(), stringResource(R.string.page_a265, "${i + 1}"), Modifier.aspectRatio(b.width.toFloat() / b.height).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit) } } }
        if (s != null) { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) { ScanFilter.entries.sortedBy { listOf(ScanFilter.CLEAN, ScanFilter.ORIGINAL, ScanFilter.GRAY, ScanFilter.INK).indexOf(it) }.forEach { f -> val on = s.filter == f; Text(text(f.res), Modifier.weight(1f, false).clip(RoundedCornerShape(12.dp)).background(if (on) Mint else Color.White.copy(alpha = 0.10f)).clickable(role = Role.RadioButton) { vm.change(s.id) { it.copy(filter = f) } }.padding(horizontal = 13.dp, vertical = 12.dp), if (on) Night else Color.White, style = ty.labelLarge, textAlign = TextAlign.Center) } }
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.SpaceEvenly) { Tool(R.drawable.ic_crop, stringResource(R.string.crop)) { crop(s) }; Tool(R.drawable.ic_rotate, stringResource(R.string.rotate)) { vm.change(s.id) { it.copy(turn = (it.turn + 90) % 360) } }; Tool(R.drawable.ic_chevron_left, stringResource(R.string.earlier), pager.currentPage > 0) { vm.move(s.id, -1); scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } }; Tool(R.drawable.ic_chevron_right, stringResource(R.string.later), pager.currentPage < shots.lastIndex) { vm.move(s.id, 1); scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }; Tool(R.drawable.ic_plus, stringResource(R.string.add_page), onClick = more) } }
        PrimaryButton(if (saving) stringResource(R.string.saving) else pluralStringResource(R.plurals.save_pages, shots.size, shots.size), Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp), R.drawable.ic_check, busy = saving, onClick = save)
    }
}
@Composable private fun Tool(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) = Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { val c = Color.White.copy(alpha = if (enabled) 1f else 0.35f); Icon(icon, tint = c); Text(label, Modifier.padding(top = 4.dp), c, style = ty.labelMedium) }

/** Four corners to drag. A round lens above the finger shows what lies under it. */
@Composable private fun CropEditor(s: Shot, vm: ScanVm, back: () -> Unit, done: (Quad) -> Unit) {
    val photo by produceState<ImageBitmap?>(null, s.id) { value = runCatching { vm.photo(s).asImageBitmap() }.getOrNull() }; var q by remember { mutableStateOf(s.quad) }; var held by remember { mutableIntStateOf(-1) }; val h = LocalHapticFeedback.current; val said = stringResource(R.string.four_corners_of_the_page_drag_them_to_the_ed)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Dark(R.drawable.ic_x, stringResource(R.string.cancel), onClick = back); Text(stringResource(R.string.drag_the_corners), Modifier.weight(1f), Color.White, style = ty.titleMedium, textAlign = TextAlign.Center); Dark(R.drawable.ic_layout_grid, stringResource(R.string.whole_picture)) { q = Quad.FULL } }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { val b = photo; if (b == null) CircularProgressIndicator(color = Mint) else Canvas(Modifier.fillMaxSize().padding(26.dp).semantics { contentDescription = said }.pointerInput(b) {
            fun frame(): Rect { val k = minOf(size.width.toFloat() / b.width, size.height.toFloat() / b.height); val w = b.width * k; val hh = b.height * k; return Rect(Offset((size.width - w) / 2, (size.height - hh) / 2), Size(w, hh)) }
            detectDragGestures({ p -> val f = frame(); held = q.points.indices.minBy { i -> (Offset(f.left + q.points[i].x * f.width, f.top + q.points[i].y * f.height) - p).getDistance() }; h.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }, { held = -1; h.performHapticFeedback(HapticFeedbackType.GestureEnd) }, { held = -1 }) { ch, d -> ch.consume(); val f = frame(); val l = q.points.toMutableList(); if (held in 0..3) { l[held] = Pt((l[held].x + d.x / f.width).coerceIn(0f, 1f), (l[held].y + d.y / f.height).coerceIn(0f, 1f)); val n = Quad(l[0], l[1], l[2], l[3]); if (n.isConvex() && n.area() > 0.02f) q = n } }
        }) {
            val k = minOf(size.width / b.width, size.height / b.height); val f = Rect(Offset((size.width - b.width * k) / 2, (size.height - b.height * k) / 2), Size(b.width * k, b.height * k)); drawImage(b, dstOffset = IntOffset(f.left.toInt(), f.top.toInt()), dstSize = IntSize(f.width.toInt(), f.height.toInt()))
            val p = q.points.map { Offset(f.left + it.x * f.width, f.top + it.y * f.height) }; val inner = Path().apply { moveTo(p[0].x, p[0].y); for (i in 1..3) lineTo(p[i].x, p[i].y); close() }; clipPath(inner, androidx.compose.ui.graphics.ClipOp.Difference) { drawRect(Night.copy(alpha = 0.62f), f.topLeft, f.size) }; drawPath(inner, Mint, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round)); p.forEachIndexed { i, o -> drawCircle(Night, 13.dp.toPx(), o); drawCircle(Mint, (if (i == held) 11 else 9).dp.toPx(), o); drawCircle(Color.White, 3.5.dp.toPx(), o) }
            if (held in 0..3) { val r = 58.dp.toPx(); val at = p[held]; val ctr = Offset(if (at.x < size.width / 2) size.width - r else r, r); val zoom = 2.6f; val lens = Path().apply { addOval(Rect(ctr, r)) }; clipPath(lens) { drawRect(Night, ctr - Offset(r, r), Size(2 * r, 2 * r)); drawImage(b, dstOffset = IntOffset((ctr.x - (at.x - f.left) * zoom).toInt(), (ctr.y - (at.y - f.top) * zoom).toInt()), dstSize = IntSize((f.width * zoom).toInt(), (f.height * zoom).toInt())); val z = p.map { ctr + (it - at) * zoom }; drawPath(Path().apply { moveTo(z[0].x, z[0].y); for (i in 1..3) lineTo(z[i].x, z[i].y); close() }, Mint, style = Stroke(2.dp.toPx())) }; drawCircle(Color.White, r, ctr, style = Stroke(3.dp.toPx())) }
        } }
        PrimaryButton(stringResource(R.string.use_this_crop), Modifier.fillMaxWidth().padding(16.dp), R.drawable.ic_check) { done(q) }
    }
}
