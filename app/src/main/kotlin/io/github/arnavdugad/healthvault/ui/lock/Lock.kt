package io.github.arnavdugad.healthvault.ui.lock

import io.github.arnavdugad.healthvault.ui.components.windowSize
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.security.Biometric
import io.github.arnavdugad.healthvault.security.Eraser
import io.github.arnavdugad.healthvault.security.PinCheck
import io.github.arnavdugad.healthvault.ui.Messages
import io.github.arnavdugad.healthvault.ui.Vm
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import kotlinx.coroutines.delay
import javax.inject.Inject

const val PIN_LENGTH = 6

@HiltViewModel
class LockVm @Inject constructor(private val lock: AppLock, settings: Settings, private val eraser: Eraser, messages: Messages) : Vm(messages) {
    val prefs = settings.state
    fun open() = lock.unlock()
    suspend fun check(pin: String) = lock.check(pin)
    fun erase() = eraser.eraseEverything()
}

@Composable
fun LockScreen(vm: LockVm = hiltViewModel()) {
    val prefs by vm.prefs.collectAsStateWithLifecycle(); val context = LocalContext.current; val activity = LocalActivity.current as? FragmentActivity
    var pin by remember { mutableStateOf("") }; var note by remember { mutableStateOf<String?>(null) }; var wrong by remember { mutableIntStateOf(0) }; var wait by remember { mutableIntStateOf(0) }; var forgot by remember { mutableStateOf(false) }; var erase by remember { mutableStateOf(false) }
    val title = stringResource(R.string.open_healthvault); val usePin = stringResource(R.string.use_pin); val bio = prefs?.biometric == true && Biometric.available(context)
    fun biometric() { if (activity != null) Biometric.ask(activity, title, usePin) { if (it) vm.open() } }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(bio) { if (bio) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { delay(250); biometric(); kotlinx.coroutines.awaitCancellation() } }
    LaunchedEffect(prefs?.waitUntil) { while (true) { wait = (((prefs?.waitUntil ?: 0) - System.currentTimeMillis()) / 1000 + 1).toInt().coerceAtLeast(0); if (wait <= 0) break; delay(500) } }
    val res = LocalResources.current
    LaunchedEffect(pin) { if (pin.length == PIN_LENGTH) { when (val r = vm.check(pin)) { PinCheck.Ok -> vm.open(); is PinCheck.Wrong -> { note = res.getQuantityString(R.plurals.wrong_pin_tries_left, r.left, r.left); wrong++; pin = "" }; is PinCheck.Wait -> { note = null; wrong++; pin = "" } } } }
    PinScreen(stringResource(R.string.enter_your_pin), if (wait > 0) (if (wait > 90) pluralStringResource(R.plurals.too_many_tries_wait_minutes, wait / 60 + 1, wait / 60 + 1) else pluralStringResource(R.plurals.too_many_tries_wait_seconds, wait, wait)) else note, pin, wrong, enabled = wait == 0, biometric = if (bio) ::biometric else null, foot = { TextButton({ forgot = true }) { Text(stringResource(R.string.forgot_pin), style = ty.labelLarge) } }) { pin = it }
    if (forgot) Sheet(stringResource(R.string.forgot_your_pin), { forgot = false }) {
        Text(stringResource(R.string.the_pin_is_known_only_to_this_phone_so_nobod), style = ty.bodyMedium)
        Text(stringResource(R.string.otherwise_you_can_erase_healthvault_and_star), style = ty.bodyMedium, color = cs.onSurfaceVariant)
        PrimaryButton(stringResource(R.string.erase_everything), Modifier.fillMaxWidth(), R.drawable.ic_trash, danger = true) { erase = true }
    }
    if (erase) Ask(stringResource(R.string.erase_all_records_on_this_phone), stringResource(R.string.every_document_result_medicine_and_reminder), stringResource(R.string.erase), true, { erase = false }) { vm.erase() }
}

/** The pad that opens the app, sets a PIN, and opens a person with their own PIN. */
@Composable
fun PinScreen(title: String, note: String?, pin: String, wrong: Int, modifier: Modifier = Modifier, enabled: Boolean = true, biometric: (() -> Unit)? = null, mark: Boolean = true, foot: @Composable () -> Unit = {}, change: (String) -> Unit) {
    val h = LocalHapticFeedback.current; val shake = remember { Animatable(0f) }; val wide = windowSize.let { it.width > it.height && it.height < 520.dp }
    LaunchedEffect(wrong) { if (wrong > 0) { h.performHapticFeedback(HapticFeedbackType.Reject); for (x in listOf(16f, -13f, 9f, -5f, 0f)) shake.animateTo(x, Motion.quick()) } }
    fun add(d: Char) { if (enabled && pin.length < PIN_LENGTH) { h.performHapticFeedback(HapticFeedbackType.VirtualKey); change(pin + d) } }
    val keys = Modifier.onKeyEvent { e -> if (e.type != KeyEventType.KeyDown) false else if (e.key == Key.Backspace) { change(pin.dropLast(1)); true } else e.utf16CodePoint.toChar().takeIf { it in '0'..'9' }?.let { add(it); true } ?: false }
    val head: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (mark) androidx.compose.foundation.Image(painterResource(R.drawable.ic_mark), null, Modifier.size(64.dp)); Text(title, Modifier.padding(top = 18.dp), style = ty.headlineMedium, textAlign = TextAlign.Center)
            val said = stringResource(R.string.of_digits_entered, "${pin.length}", "$PIN_LENGTH")
            Row(Modifier.padding(top = 26.dp).graphicsLayer { translationX = shake.value.dp.toPx() }.clearAndSetSemantics { contentDescription = said }, Arrangement.spacedBy(16.dp)) { repeat(PIN_LENGTH) { i -> val on = i < pin.length; val s by animateFloatAsState(if (on) 1f else 0.72f, Motion.lively(), label = "dot"); val c by animateColorAsState(if (on) cs.primary else cs.outlineVariant, label = "dotColor"); Box(Modifier.size(16.dp).graphicsLayer { scaleX = s; scaleY = s }.background(c, CircleShape)) } }
            Box(Modifier.padding(top = 16.dp).heightIn(min = 44.dp).padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }, Alignment.Center) { AnimatedContent(note, label = "note") { Text(it.orEmpty(), color = cs.error, style = ty.bodyMedium, textAlign = TextAlign.Center) } }
        }
    }
    val pad: @Composable () -> Unit = {
        Column(Modifier.widthIn(max = 320.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            listOf("123", "456", "789").forEach { r -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { r.forEach { d -> PadKey("$d", enabled) { add(d) } } } }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                if (biometric != null) PadIcon(R.drawable.ic_fingerprint, stringResource(R.string.use_fingerprint_or_face), biometric) else Spacer(Modifier.size(76.dp))
                PadKey("0", enabled) { add('0') }
                if (pin.isNotEmpty()) PadIcon(R.drawable.ic_backspace, stringResource(R.string.delete_last_digit)) { change(pin.dropLast(1)) } else Spacer(Modifier.size(76.dp))
            }
            foot()
        }
    }
    if (wide) Row(modifier.fillMaxSize().then(keys).safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()), Arrangement.SpaceEvenly, Alignment.CenterVertically) { head(); pad() }
    else Column(modifier.fillMaxSize().then(keys).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) { head(); pad() }
}
@Composable private fun PadKey(d: String, enabled: Boolean, click: () -> Unit) { val s = remember { MutableInteractionSource() }; Box(Modifier.size(76.dp).press(s, 0.9f).clip(CircleShape).background(cs.surfaceContainer).clickable(s, ripple(), enabled, role = Role.Button, onClick = click), Alignment.Center) { Text(d, style = ty.headlineMedium.digits, color = if (enabled) cs.onSurface else cs.outline) } }
@Composable private fun PadIcon(i: Int, label: String, click: () -> Unit) = Box(Modifier.size(76.dp).clip(CircleShape).clickable(role = Role.Button, onClick = click), Alignment.Center) { Icon(i, label, size = 28.dp) }

/** Choosing a PIN: once, and once more to be sure. */
@Composable
fun NewPin(title: String, back: () -> Unit, done: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }; var pin by remember { mutableStateOf("") }; var note by remember { mutableStateOf<String?>(null) }; var wrong by remember { mutableIntStateOf(0) }
    val easy = stringResource(R.string.that_pin_is_easy_to_guess_choose_another_one); val differs = stringResource(R.string.the_two_pins_were_not_the_same_start_again)
    val res = LocalResources.current
    LaunchedEffect(pin) { if (pin.length == PIN_LENGTH) { delay(120); when { first == null && guessable(pin) -> { note = easy; wrong++ }; first == null -> { first = pin; note = null }; first == pin -> { done(pin); return@LaunchedEffect }; else -> { first = null; note = differs; wrong++ } }; pin = "" } }
    Box(Modifier.fillMaxSize().background(cs.background)) { PinScreen(if (first == null) title else stringResource(R.string.enter_it_once_more), note, pin, wrong, mark = false) { pin = it }; RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), Modifier.safeDrawingPadding().padding(8.dp), onClick = back) }
}
fun guessable(p: String) = p.toSet().size < 3 || p.zipWithNext().all { (a, b) -> b - a == 1 } || p.zipWithNext().all { (a, b) -> a - b == 1 } || p.length % 2 == 0 && p.take(p.length / 2) == p.drop(p.length / 2)
