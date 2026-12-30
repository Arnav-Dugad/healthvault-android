package io.github.arnavdugad.healthvault.ui.sync

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.crypto.Invitation
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.data.repo.People
import io.github.arnavdugad.healthvault.data.sync.*
import io.github.arnavdugad.healthvault.export.Exporter
import io.github.arnavdugad.healthvault.reminders.Reminders
import io.github.arnavdugad.healthvault.scan.CodeCamera
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.Closeable
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

sealed interface Talk {
    data object Idle : Talk
    data class Code(val picture: Bitmap) : Talk
    data object Scan : Talk
    data object Reaching : Talk
    /** The phone that scanned the code decides what is proposed, the other one agrees. */
    data class Choose(val other: Hello, val pairs: List<Pairing>, val clock: Boolean) : Talk
    data class Waiting(val device: String, val choosing: Boolean) : Talk
    data class Agree(val other: Hello, val lines: List<Pairing>, val clock: Boolean) : Talk
    data class Running(val device: String, val progress: Progress) : Talk
    data class Done(val device: String, val report: SyncReport) : Talk
    data class Failed(val cause: Exception) : Talk
}

@HiltViewModel
class SyncVm @Inject constructor(private val sync: Sync, private val exporter: Exporter, private val people: People, private val settings: Settings, private val reminders: Reminders, private val lock: AppLock, messages: Messages) : Vm(messages) {
    val talk = MutableStateFlow<Talk>(Talk.Idle); val prefs = settings.state; val audience = people.audience
    private var open: Closeable? = null; private var job: Job? = null; private var answer = CompletableDeferred<Proposal?>()
    fun leaving() { lock.expectReturn = true }
    fun scan() { talk.value = Talk.Scan }
    fun stop() { job?.cancel(); runCatching { open?.close() }; open = null; talk.value = Talk.Idle }
    override fun onCleared() { runCatching { open?.close() } }
    /** Whatever ends the talk also closes the line, so the other phone does not wait. */
    private fun start(f: suspend () -> Unit) { job?.cancel(); runCatching { open?.close() }; answer = CompletableDeferred(); job = viewModelScope.launch { try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { if (isActive) talk.value = Talk.Failed(e) } finally { runCatching { open?.close() } } } }

    fun show(who: Set<String>) = start {
        val post = withContext(Dispatchers.IO) { sync.open() }; open = post; talk.value = Talk.Code(withContext(Dispatchers.Default) { exporter.code(post.invitation.text(), 900) })
        val line = withContext(Dispatchers.IO) { post.use { it.accept() } }; open = line; talk.value = Talk.Reaching
        val mine = sync.hello(who); val other = sync.greet(line, mine); talk.value = Talk.Waiting(other.device, true)
        val p = withContext(Dispatchers.IO) { sync.proposal(line) }; val far = other.people.associateBy { it.id }; val near = mine.people.associateBy { it.id }
        val back = p.same.entries.associate { it.value to it.key }; val lines = p.people.mapNotNull { id -> if (id in p.same.keys) Pairing(near[p.same[id]], far[id], false) else if (near[id] ?: far[id] != null) Pairing(near[id], far[id], false) else null }.filter { it.id !in back || it.there != null }
        talk.value = Talk.Agree(other, lines, skewed(mine, other)); val yes = answer.await() != null
        withContext(Dispatchers.IO) { sync.answer(line, yes) }; if (!yes) { talk.value = Talk.Idle; return@start }
        work(line, p, mine, other)
    }
    fun found(text: String, who: Set<String>): Boolean { if (talk.value != Talk.Scan) return true; val i = Invitation.parse(text) ?: return false; talk.value = Talk.Reaching
        start {
            val line = withContext(Dispatchers.IO) { sync.connect(i) }; open = line; val mine = sync.hello(who); val other = sync.greet(line, mine)
            talk.value = Talk.Choose(other, sync.pairs(mine, other), skewed(mine, other)); val p = answer.await() ?: run { talk.value = Talk.Idle; return@start }
            talk.value = Talk.Waiting(other.device, false); withContext(Dispatchers.IO) { sync.propose(line, p) }; work(line, p, mine, other)
        }; return true }
    fun decide(p: Proposal?) { answer.complete(p) }
    private suspend fun work(line: Line, p: Proposal, mine: Hello, other: Hello) { talk.value = Talk.Running(other.device, Progress(0, 0)); val r = sync.run(line, p, mine, other) { talk.value = Talk.Running(other.device, it) }; talk.value = Talk.Done(other.device, r) }
    private fun skewed(a: Hello, b: Hello) = abs(a.at - b.at) > 120_000
    fun relation(p: Profile, r: Relation) = act { people.save(p.copy(relation = r)) }
    fun remind(id: String, on: Boolean) = act { settings.update { it.copy(quiet = if (on) it.quiet - id else it.quiet + id) }; reminders.reschedule() }
}

/** Two phones compare notes, face to face. [close] is given where there is no navigation yet: on a new phone, before anybody is entered. */
@Composable
fun SyncScreen(close: () -> Unit = LocalNav.current::back, vm: SyncVm = hiltViewModel()) {
    val t by vm.talk.collectAsStateWithLifecycle(); val a = vm.audience.collectAsStateWithLifecycle().value; val prefs = vm.prefs.collectAsStateWithLifecycle().value
    var out by remember { mutableStateOf(emptySet<String>()) }; val who = a?.visibleIds.orEmpty().toSet() - out; var leave by remember { mutableStateOf(false) }
    val awake = t !is Talk.Idle && t !is Talk.Done && t !is Talk.Failed; val view = LocalView.current; DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    fun back() { when (t) { Talk.Idle, is Talk.Done -> close(); is Talk.Running -> leave = true; else -> vm.stop() } }
    BackHandler(t != Talk.Idle, ::back)
    if (t == Talk.Scan) { CodeScanner({ vm.stop() }) { vm.found(it, who) }; return }
    val go = nearby(); var blind by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { blind = !it; if (it) vm.scan() }; val c = LocalContext.current
    fun scan() = go { if (ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) vm.scan() else camera.launch(Manifest.permission.CAMERA) }
    AnimatedContent(t, transitionSpec = { (fadeIn(tween(240, 60)) + scaleIn(tween(280, 60), 0.98f)) togetherWith fadeOut(tween(120)) }, contentKey = { it::class }, label = "talk") { s -> when (s) {
        is Talk.Idle, Talk.Scan -> Screen(stringResource(R.string.sync_with_another_phone), ::back, sub = stringResource(R.string.both_phones_end_up_with_the_same_records_the)) {
            item("art") { Panel(padding = PaddingValues(vertical = 26.dp)) { LinkArt(Modifier.fillMaxWidth().height(132.dp), 0.5f, false) } }
            if (a != null && a.visible.isNotEmpty()) item("who") { Column { Label(stringResource(R.string.who_takes_part)); ChoiceFlow { a.visible.forEach { p -> Choice(p.name, p.id in who) { out = if (p.id in out) out - p.id else out + p.id } } }
                if (a.hidden.isNotEmpty()) Text(pluralStringResource(R.plurals.people_with_a_pin_of_their_own_are_left_out, a.hidden.size, a.hidden.size), Modifier.padding(top = 8.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
            item("go") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { PrimaryButton(stringResource(R.string.show_a_code), Modifier.fillMaxWidth(), R.drawable.ic_qrcode) { go { vm.show(who) } }; SoftButton(stringResource(R.string.scan_the_code_of_the_other_phone), Modifier.fillMaxWidth(), R.drawable.ic_scan) { scan() } } }
            if (blind) item("blind") { Note(stringResource(R.string.without_the_camera_this_phone_can_show_a_cod), icon = R.drawable.ic_camera, warm = true) }
            item("how") { Group { Item(stringResource(R.string.the_same_wi_fi), sub = stringResource(R.string.or_connect_one_phone_to_the_hotspot_of_the_o), icon = R.drawable.ic_wifi); Hairline(58.dp); Item(stringResource(R.string.encrypted_from_phone_to_phone), sub = stringResource(R.string.every_sync_has_a_new_key_it_is_in_the_code_a), icon = R.drawable.ic_shield_lock); Hairline(58.dp); Item(stringResource(R.string.the_newer_version_counts), sub = stringResource(R.string.nothing_is_deleted_on_the_other_phone_and_wh), icon = R.drawable.ic_history) } }
            if (prefs != null && prefs.lastSync > 0) item("last") { Text(stringResource(R.string.last_synced, Format.dateTime(c, prefs.lastSync)), style = ty.bodySmall, color = cs.onSurfaceVariant) }
        }
        is Talk.Code -> Stage(stringResource(R.string.scan_this_code), stringResource(R.string.on_the_other_phone_open_more_sync_with_anoth), ::back) { Shine(); CodeCard(s.picture); Text(stringResource(R.string.waiting_for_the_other_phone), Modifier.padding(top = 22.dp), cs.onSurfaceVariant, style = ty.titleSmall) }
        Talk.Reaching -> Stage(stringResource(R.string.saying_hello), stringResource(R.string.the_phones_are_agreeing_on_a_key), ::back) { LinkArt(Modifier.fillMaxWidth().height(170.dp), 0f, true) }
        is Talk.Waiting -> Stage(if (s.choosing) stringResource(R.string.go_on_at, s.device) else stringResource(R.string.say_yes_on, s.device), if (s.choosing) stringResource(R.string.choose_there_who_takes_part_you_are_asked_he) else stringResource(R.string.nothing_is_sent_before_both_phones_agree), ::back) { LinkArt(Modifier.fillMaxWidth().height(170.dp), 0f, true) }
        is Talk.Choose -> ChooseScreen(s, vm, ::back)
        is Talk.Agree -> Screen(stringResource(R.string.wants_to_sync, s.other.device), ::back, sub = stringResource(R.string.check_that_this_is_the_phone_in_front_of_you), bottom = { Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) { SoftButton(stringResource(R.string.do_not_allow), Modifier.weight(1f).fillMaxHeight()) { vm.decide(null) }; PrimaryButton(stringResource(R.string.allow), Modifier.weight(1f), R.drawable.ic_check) { vm.decide(Proposal(emptyList())) } } }) {
            if (s.clock) item("clock") { ClockNote() }
            item("l") { Group { s.lines.forEachIndexed { i, p -> if (i > 0) Hairline(76.dp); PairRow(p, s.other.device) } } }
        }
        is Talk.Running -> Stage(stringResource(R.string.syncing), stringResource(R.string.with_keep_both_phones_open, s.device), ::back) { val p = s.progress; val at by animateFloatAsState(if (p.total == 0) 0f else p.done.toFloat() / p.total, Motion.calm(), label = "progress"); LinkArt(Modifier.fillMaxWidth().height(170.dp), at, true)
            if (p.total > 0) { LinearProgressIndicator({ at }, Modifier.padding(top = 26.dp).widthIn(max = 320.dp).fillMaxWidth()); Text(stringResource(R.string.of_files, "${p.done}", "${p.total}"), Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, cs.onSurfaceVariant, style = ty.bodyMedium.digits) } else Text(stringResource(R.string.comparing_records), Modifier.padding(top = 26.dp), cs.onSurfaceVariant, style = ty.bodyMedium) }
        is Talk.Done -> DoneScreen(s, vm, a?.visible.orEmpty(), prefs?.quiet.orEmpty()) { vm.stop(); close() }
        is Talk.Failed -> Stage(stringResource(R.string.that_did_not_work), problem(c, s.cause), { vm.stop() }) { Box(Modifier.size(104.dp).clip(CircleShape).background(cs.tertiaryContainer), Alignment.Center) { Icon(R.drawable.ic_unlink, tint = cs.onTertiaryContainer, size = 44.dp) }
            PrimaryButton(stringResource(R.string.try_again), Modifier.padding(top = 30.dp).fillMaxWidth(), R.drawable.ic_refresh) { vm.stop() }
            if (s.cause is NotReachedException) SoftButton(stringResource(R.string.wi_fi_settings), Modifier.padding(top = 10.dp).fillMaxWidth(), R.drawable.ic_wifi) { vm.leaving(); runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) } } }
    } }
    if (leave) Ask(stringResource(R.string.stop_the_sync), stringResource(R.string.nothing_has_been_changed_yet_you_can_sync_ag), stringResource(R.string.stop), true, { leave = false }) { vm.stop() }
}

/** Android 17 asks before an app may talk to other devices in the same Wi-Fi. */
@Composable private fun nearby(): ((() -> Unit) -> Unit) {
    val c = LocalContext.current; var then by remember { mutableStateOf<(() -> Unit)?>(null) }; var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) then?.invoke() else refused = true; then = null }
    if (refused) Ask(stringResource(R.string.allow_nearby_devices), stringResource(R.string.without_this_permission_android_does_not_let), stringResource(R.string.open_settings), false, { refused = false }) { c.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) }
    return { f -> if (Build.VERSION.SDK_INT < 37 || ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED) f() else { then = f; ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) } }
}

/** One message in the middle of the screen, for the moments of waiting. */
@Composable private fun Stage(title: String, text: String, back: () -> Unit, art: @Composable ColumnScope.() -> Unit) = Screen("", back, big = false) {
    item("s") { Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = ty.headlineLarge, textAlign = TextAlign.Center); Text(text, Modifier.padding(top = 8.dp, bottom = 34.dp).widthIn(max = 420.dp), cs.onSurfaceVariant, style = ty.bodyLarge, textAlign = TextAlign.Center); art() } }
}
/** A bright screen is easier to scan. It goes back to normal afterwards. */
@Composable private fun Shine() { val w = LocalActivity.current?.window; DisposableEffect(w) { val old = w?.attributes?.screenBrightness ?: -1f; w?.attributes = w.attributes.apply { screenBrightness = 1f }; onDispose { w?.attributes = w.attributes.apply { screenBrightness = old } } } }
@Composable private fun CodeCard(b: Bitmap) { val t = rememberInfiniteTransition(label = "code"); val turn by t.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "turn"); val line = Brush.sweepGradient(listOf(cs.primary, cs.primary.copy(alpha = 0f), cs.tertiary, cs.tertiary.copy(alpha = 0f), cs.primary)); val name = stringResource(R.string.the_code_for_the_other_phone)
    // The light walks around the code. The code itself lies on white, whatever the theme, so that every camera can read it.
    Box(Modifier.widthIn(max = 330.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(34.dp)).drawBehind { rotate(turn) { drawCircle(line, size.maxDimension * 0.75f) } }.padding(5.dp).clip(RoundedCornerShape(30.dp)).background(Color.White).padding(18.dp)) { Image(b.asImageBitmap(), name, Modifier.fillMaxSize(), filterQuality = FilterQuality.None) } }

@Composable private fun ClockNote() = Note(stringResource(R.string.the_clocks_of_the_two_phones_differ_by_more), icon = R.drawable.ic_clock, warm = true)
@Composable private fun counts(c: Card) = listOf(pluralStringResource(R.plurals.documents, c.documents, c.documents), pluralStringResource(R.plurals.results, c.results, c.results)).joinToString(" · ")
@Composable private fun Face(c: Card, size: Dp = 44.dp) = Avatar(Profile(c.id, c.name, hue = c.hue), size)
@Composable private fun PairRow(p: Pairing, device: String) = Item(p.card.name, sub = when { p.there == null -> stringResource(R.string.new_for, device); p.here == null -> stringResource(R.string.new_on_this_phone) + " · " + counts(p.there); else -> stringResource(R.string.on_both_phones) }, leading = { Face(p.card) }, trailing = { Icon(when { p.there == null -> R.drawable.ic_arrow_right; p.here == null -> R.drawable.ic_arrow_left; else -> R.drawable.ic_sync }, tint = cs.primary) })

@Composable private fun ChooseScreen(s: Talk.Choose, vm: SyncVm, back: () -> Unit) {
    val open = s.pairs.filter { !it.closed }; var off by remember { mutableStateOf(emptySet<String>()) }; var same by remember { mutableStateOf(mapOf<String, Boolean>()) }; val twins = open.mapNotNull { it.twin?.id }.toSet()
    // Somebody who is said to be the same person is one line, not two.
    val lines = open.filter { p -> p.here != null || p.id !in twins || same[open.first { it.twin?.id == p.id }.id] == false }; val asked = lines.filter { it.twin != null }
    val on = lines.filter { it.id !in off }
    Screen(stringResource(R.string.sync_with, s.other.device), back, sub = stringResource(R.string.choose_who_takes_part_the_other_phone_is_ask), bottom = { PrimaryButton(stringResource(R.string.sync), Modifier.fillMaxWidth(), R.drawable.ic_sync, on.isNotEmpty() && on.all { it.twin == null || same[it.id] != null }) { vm.decide(Proposal(on.map { it.id }, on.filter { same[it.id] == true && it.twin != null }.associate { it.id to it.twin!!.id })) } }) {
        if (s.clock) item("clock") { ClockNote() }
        if (open.isEmpty()) item("none") { Empty(R.drawable.ic_family, stringResource(R.string.nobody_to_sync), stringResource(R.string.neither_phone_has_a_person_who_can_take_part)) }
        asked.forEach { p -> item("same${p.id}") { Panel(Modifier.animateItem(), color = cs.surfaceContainer) { Row(verticalAlignment = Alignment.CenterVertically) { Face(p.here!!, 48.dp); Icon(R.drawable.ic_link, tint = cs.outline, modifier = Modifier.padding(horizontal = 8.dp), size = 20.dp); Face(p.twin!!, 48.dp); Text(stringResource(R.string.is_the_same_person_on_both_phones, p.here.name), Modifier.weight(1f).padding(start = 14.dp), style = ty.titleMedium) }
            Spacer(Modifier.height(14.dp)); ChoiceFlow { Choice(stringResource(R.string.yes_the_same_person), same[p.id] == true) { same = same + (p.id to true) }; Choice(stringResource(R.string.no_two_people), same[p.id] == false) { same = same + (p.id to false) } } } } }
        item("l") { Group { lines.forEachIndexed { i, p -> if (i > 0) Hairline(); val joined = p.twin != null && same[p.id] == true
            SwitchItem(p.card.name, when { joined || p.here != null && p.there != null -> stringResource(R.string.on_both_phones); p.there == null -> stringResource(R.string.new_for, s.other.device); else -> stringResource(R.string.new_on_this_phone) + " · " + counts(p.there) }, on = p.id !in off) { off = if (it) off - p.id else off + p.id } } } }
        val shut = s.pairs.filter { it.closed }; if (shut.isNotEmpty()) item("shut") { Note(pluralStringResource(R.plurals.people_are_left_out_because_one_of_the_phone, shut.size, shut.size), icon = R.drawable.ic_lock) }
    }
}

@Composable private fun DoneScreen(s: Talk.Done, vm: SyncVm, people: List<Profile>, quiet: Set<String>, done: () -> Unit) {
    val r = s.report; val fresh = people.filter { it.id in r.arrived }; var pick by remember { mutableStateOf<Profile?>(null) }
    Screen("", done, big = false, bottom = { PrimaryButton(stringResource(R.string.done), Modifier.fillMaxWidth(), onClick = done) }) {
        item("top") { Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) { DoneMark(108.dp); Text(stringResource(R.string.both_phones_agree), Modifier.padding(top = 18.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = ty.headlineLarge, textAlign = TextAlign.Center); Text(if (r.added + r.updated == 0) stringResource(R.string.there_was_nothing_new_for_this_phone) else stringResource(R.string.in_sync_with, s.device), Modifier.padding(top = 6.dp), cs.onSurfaceVariant, style = ty.bodyLarge, textAlign = TextAlign.Center) } }
        if (r.added + r.updated > 0) item("n") { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf(r.added to stringResource(R.string.new_here), r.updated to stringResource(R.string.newer_version), r.files to stringResource(R.string.files)).forEach { (n, t) -> Panel(Modifier.weight(1f), padding = PaddingValues(14.dp)) { Counted(n); Text(t, style = ty.labelMedium, color = cs.onSurfaceVariant) } } } }
        if (!r.otherFinished) item("other") { Note(stringResource(R.string.the_other_phone_did_not_say_whether_it_finis), icon = R.drawable.ic_alert, warm = true) }
        fresh.forEach { p -> item("p${p.id}") { Column { Label(stringResource(R.string.new_on_this_phone)); Group { Item(p.name, sub = stringResource(R.string.who_is_this_to_you, text(p.relation.res)), leading = { Avatar(p) }, onClick = { pick = p }); Hairline(76.dp); SwitchItem(stringResource(R.string.remind_me_on_this_phone), stringResource(R.string.medicines_and_visits_the_other_phone_keeps_r), on = p.id !in quiet) { vm.remind(p.id, it) } } } } }
    }
    pick?.let { p -> Sheet(stringResource(R.string.who_is_to_you, p.name), { pick = null }) { ChoiceFlow { Relation.entries.forEach { r -> Choice(text(r.res), p.relation == r) { vm.relation(p, r); pick = null } } } } }
}
/** Counts up once. */
@Composable private fun Counted(n: Int) { val v = remember { Animatable(0f) }; LaunchedEffect(n) { v.animateTo(n.toFloat(), tween(700, easing = FastOutSlowInEasing)) }; Text("${v.value.toInt()}", style = ty.headlineMedium.digits) }

/** Two phones and what passes between them. [at] fills the way, [busy] sends sparks along it. */
@Composable private fun LinkArt(modifier: Modifier, at: Float, busy: Boolean) {
    val t = rememberInfiniteTransition(label = "link"); val run by t.animateFloat(0f, 1f, infiniteRepeatable(tween(if (busy) 1700 else 4200, easing = LinearEasing)), label = "run"); val a = cs.primary; val b = cs.tertiary; val soft = cs.primaryContainer; val warm = cs.tertiaryContainer; val rail = cs.outlineVariant; val paper = cs.surfaceContainer
    Canvas(modifier.clearAndSetSemantics { }) {
        val h = size.height * 0.86f; val w = h * 0.52f; val gap = (size.width * 0.42f).coerceAtMost(h * 1.5f); val x0 = size.width / 2 - gap / 2 - w; val x1 = size.width / 2 + gap / 2; val y = (size.height - h) / 2
        val from = Offset(x0 + w, size.height / 2); val to = Offset(x1, size.height / 2)
        for (side in listOf(-1f, 1f)) { val p = Path().apply { moveTo(from.x, from.y + side * h * 0.10f); cubicTo(from.x + gap * 0.33f, from.y + side * h * 0.34f, to.x - gap * 0.33f, to.y + side * h * 0.34f, to.x, to.y + side * h * 0.10f) }; val m = PathMeasure().apply { setPath(p, false) }; val color = if (side < 0) a else b
            drawPath(p, rail, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            if (busy && at > 0) { val part = Path(); if (side < 0) m.getSegment(0f, m.length * at, part, true) else m.getSegment(m.length * (1 - at), m.length, part, true); drawPath(part, color.copy(alpha = 0.55f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)) }
            val n = if (busy) 4 else 2; for (i in 0 until n) { val q = (run + i / n.toFloat()) % 1f; val o = m.getPosition(m.length * if (side < 0) q else 1 - q); val k = sin(q * PI).toFloat(); drawCircle(color.copy(alpha = 0.22f * k), 10.dp.toPx() * k, o); drawCircle(color, 4.dp.toPx() * k, o) } }
        phone(Offset(x0, y), Size(w, h), a, soft, paper); phone(Offset(x1, y), Size(w, h), b, warm, paper)
    }
}
private fun DrawScope.phone(o: Offset, s: Size, line: Color, fill: Color, paper: Color) { val r = CornerRadius(s.width * 0.2f); drawRoundRect(fill, o, s, r); drawRoundRect(line, o, s, r, style = Stroke(2.5.dp.toPx())); val m = s.width * 0.16f
    drawRoundRect(line, Offset(o.x + s.width * 0.38f, o.y + m * 0.6f), Size(s.width * 0.24f, 2.5.dp.toPx()), CornerRadius(9f))
    // A heart line on paper: records, not chat.
    drawRoundRect(paper, Offset(o.x + m, o.y + s.height * 0.2f), Size(s.width - 2 * m, s.height * 0.34f), CornerRadius(s.width * 0.08f)); val x = o.x + m * 1.5f; val l = s.width - 3 * m; val y = o.y + s.height * 0.38f; val k = s.height * 0.07f
    drawPath(Path().apply { moveTo(x, y); lineTo(x + l * 0.3f, y); lineTo(x + l * 0.42f, y - k); lineTo(x + l * 0.56f, y + k); lineTo(x + l * 0.68f, y); lineTo(x + l, y) }, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    for (i in 0..1) drawRoundRect(line.copy(alpha = 0.35f), Offset(o.x + m, o.y + s.height * (0.63f + i * 0.11f)), Size((s.width - 2 * m) * (1f - 0.35f * i), s.height * 0.045f), CornerRadius(9f)) }

/** The camera with a window for the code. */
@Composable private fun CodeScanner(back: () -> Unit, found: (String) -> Boolean) {
    val c = LocalContext.current; val owner = LocalLifecycleOwner.current; val view = LocalView.current; val cam = remember { CodeCamera() }; val request by cam.surface.collectAsStateWithLifecycle(); var broken by remember { mutableStateOf(false) }; var other by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    LaunchedEffect(owner) { try { cam.run(c, owner, view.display?.rotation ?: 0) { t -> scope.launch { if (!found(t)) other = true } } } catch (e: CancellationException) { throw e } catch (_: Exception) { broken = true } }
    LaunchedEffect(other) { if (other) { delay(2500); other = false } }
    val t = rememberInfiniteTransition(label = "scan"); val y by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "line"); val mint = Color(0xFF82D6C6)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        request?.let { CameraXViewfinder(it, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Canvas(Modifier.fillMaxSize()) { val s = minOf(size.width, size.height) * 0.72f; val o = Offset((size.width - s) / 2, (size.height - s) * 0.42f); val r = CornerRadius(30.dp.toPx())
            val window = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(androidx.compose.ui.geometry.Rect(o, Size(s, s)), r)) }; drawPath(Path.combine(PathOperation.Difference, Path().apply { addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size)) }, window), Color.Black.copy(alpha = 0.62f)); drawPath(window, mint, style = Stroke(3.dp.toPx()))
            val ly = o.y + s * (0.08f + 0.84f * y); drawLine(Brush.horizontalGradient(listOf(Color.Transparent, mint, Color.Transparent), o.x, o.x + s), Offset(o.x + s * 0.06f, ly), Offset(o.x + s * 0.94f, ly), 2.5.dp.toPx()) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) { RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), tint = Color.White, onClick = back); Spacer(Modifier.weight(1f))
            Text(when { broken -> stringResource(R.string.the_camera_is_not_available); other -> stringResource(R.string.this_is_not_a_healthvault_sync_code); else -> stringResource(R.string.point_at_the_code_on_the_other_phone) }, Modifier.fillMaxWidth().padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite }, Color.White, style = ty.titleLarge, textAlign = TextAlign.Center) }
    }
}
