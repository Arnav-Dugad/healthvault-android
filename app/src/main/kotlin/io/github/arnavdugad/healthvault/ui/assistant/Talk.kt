package io.github.arnavdugad.healthvault.ui.assistant

import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ai.Phase
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.visits.dial
import io.github.arnavdugad.healthvault.voice.Deaf
import io.github.arnavdugad.healthvault.voice.Voice

enum class TalkMode { LISTENING, THINKING, SPEAKING, RESTING }
/** A spoken conversation at one moment. [words] is the question as far as it was heard, [range] the sentence of the answer being spoken. */
data class Talk(val mode: TalkMode, val words: String = "", val range: IntRange? = null, val why: Deaf? = null, /** Percent of the language pack that has arrived. */ val fetching: Int? = null, /** It was asked for and is not there yet. */ val late: Boolean = false)

val LocalVoice = staticCompositionLocalOf<Voice?> { null }
/** Reads [text] aloud, and stops when it is touched again. */
@Composable fun ReadButton(key: String, text: String, modifier: Modifier = Modifier) { val v = LocalVoice.current ?: return; val on = v.reading.collectAsStateWithLifecycle().value?.key == key; val c = LocalContext.current; var none by remember { mutableStateOf(false) }
    RoundButton(if (on) R.drawable.ic_stop_f else R.drawable.ic_volume, if (on) stringResource(R.string.stop_reading) else stringResource(R.string.read_aloud), modifier, tint = if (on) cs.primary else cs.onSurfaceVariant) { v.read(key, text) { none = true } }
    if (none) Ask(stringResource(R.string.no_voice_for_reading_aloud), stringResource(R.string.this_phone_has_no_english_voice_that_works_w), stringResource(R.string.open_the_settings), dismiss = { none = false }) { runCatching { c.startActivity(Intent("com.android.settings.TTS_SETTINGS")) } } }
/** The sentence of this text that is being read right now. */
@Composable fun readRange(key: String): IntRange? = LocalVoice.current?.reading?.collectAsStateWithLifecycle()?.value?.takeIf { it.key == key }?.range

/**
 * Talking with the model. One question, one spoken answer, then it listens again. It takes the whole screen, and everything said stays
 * in the written conversation underneath.
 */
@Composable fun TalkView(t: Talk, vm: AskVm, nav: Nav) {
    val turns by vm.turns.collectAsStateWithLifecycle(); val prefs = vm.prefs.collectAsStateWithLifecycle().value; val loud = vm.level.collectAsStateWithLifecycle(); val h = LocalHapticFeedback.current; val c = LocalContext.current; val view = LocalView.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.talk() }
    LaunchedEffect(Unit) { if (vm.voice.microphone) vm.talk() else ask.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.hang() }; BackHandler { vm.hang() }
    LaunchedEffect(t.mode) { if (t.mode == TalkMode.LISTENING) h.performHapticFeedback(HapticFeedbackType.ToggleOn) else if (t.mode == TalkMode.THINKING) h.performHapticFeedback(HapticFeedbackType.Confirm) }
    val turn = turns.lastOrNull(); val asking = t.mode == TalkMode.THINKING || t.mode == TalkMode.LISTENING && t.words.isNotBlank(); val answer = turn != null && !asking && t.why.let { it == null || it == Deaf.NOTHING } && (turn.reply.text.isNotBlank() || turn.urgent || turn.failed)
    val energy by animateFloatAsState(if (t.mode == TalkMode.LISTENING) loud.value else if (t.mode == TalkMode.SPEAKING) 0.35f else 0f, tween(110), label = "energy"); val orb by animateDpAsState(if (answer) 116.dp else 236.dp, Motion.soft(), label = "orb"); val tone = cs.primary
    Box(Modifier.fillMaxSize().background(cs.background).pointerInput(Unit) { detectTapGestures { } }.drawBehind { val r = size.width * (0.75f + 0.35f * energy); drawRect(Brush.radialGradient(listOf(tone.copy(alpha = 0.13f + 0.12f * energy), tone.copy(alpha = 0f)), Offset(size.width / 2, size.height * if (answer) 0.18f else 0.34f), r)) }) {
        Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(60.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(R.drawable.ic_x, stringResource(R.string.end_the_conversation)) { vm.hang() }; Text(stringResource(R.string.the_ai), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = ty.titleLarge) }
            if (!answer) Spacer(Modifier.weight(0.5f))
            Orb(orb, Modifier.graphicsLayer { val s = 1f + 0.16f * energy; scaleX = s; scaleY = s }, busy = t.mode != TalkMode.RESTING)
            val status = when (t.mode) { TalkMode.LISTENING -> stringResource(R.string.listening); TalkMode.THINKING -> turn?.takeIf { it.busy }?.let { words(it.reply.phase, it.reply.facts.size) } ?: stringResource(R.string.one_moment); TalkMode.SPEAKING -> stringResource(R.string.speaking); TalkMode.RESTING -> if (t.fetching != null) stringResource(R.string.getting_the_language_pack_7dd1, "${t.fetching} %") else when (t.why) { null -> stringResource(R.string.touch_the_microphone_to_ask); Deaf.NOTHING -> if (answer) stringResource(R.string.touch_the_microphone_to_ask_more) else stringResource(R.string.nothing_was_heard); Deaf.NO_MICROPHONE -> stringResource(R.string.the_microphone_is_not_allowed); Deaf.NO_PACK -> stringResource(R.string.a_language_pack_is_missing); Deaf.NO_SERVICE -> stringResource(R.string.this_phone_cannot_listen_by_itself); Deaf.BUSY -> stringResource(R.string.listening_did_not_work) } }
            AnimatedContent(status, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, transitionSpec = { (fadeIn(tween(200, 60)) + slideInVertically { it / 2 }) togetherWith fadeOut(tween(90)) }, label = "status") { Text(it, style = ty.titleMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center) }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = gutter).widthIn(max = 640.dp)) {
                if (answer) Answer(t, turn, vm, nav) else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val hint = when { t.fetching != null -> stringResource(R.string.your_phone_fetches_it_from_its_own_speech_se); t.why == Deaf.NO_MICROPHONE -> stringResource(R.string.it_is_only_used_while_this_screen_listens_sp); t.late -> stringResource(R.string.the_language_pack_is_not_there_yet_your_phon); t.why == Deaf.NO_PACK -> stringResource(R.string.with_it_your_phone_understands_speech_withou); t.why == Deaf.NO_SERVICE -> stringResource(R.string.you_can_still_type_a_question_and_have_the_a); t.mode == TalkMode.LISTENING && t.words.isBlank() -> stringResource(R.string.ask_about_results_medicines_visits_or_costs); else -> null }
                    if (t.words.isNotBlank()) Text(t.words, style = ty.headlineMedium, textAlign = TextAlign.Center) else if (hint != null) Text(hint, Modifier.widthIn(max = 380.dp), cs.onSurfaceVariant, style = ty.bodyLarge, textAlign = TextAlign.Center)
                    if (t.fetching == null) when (t.why) { Deaf.NO_MICROPHONE -> SoftButton(stringResource(R.string.allow_the_microphone), Modifier.padding(top = 18.dp), R.drawable.ic_mic) { val a = c as? android.app.Activity; if (a?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true) ask.launch(Manifest.permission.RECORD_AUDIO) else c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))) }
                        Deaf.NO_PACK -> SoftButton(stringResource(R.string.get_the_language_pack), Modifier.padding(top = 18.dp), R.drawable.ic_download) { vm.fetchPack() }; else -> {} }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                RoundButton(R.drawable.ic_keyboard, stringResource(R.string.type_instead), filled = true) { vm.hang() }
                val (icon, label) = when (t.mode) { TalkMode.LISTENING -> R.drawable.ic_send to stringResource(R.string.ask_now); TalkMode.THINKING -> R.drawable.ic_stop_f to stringResource(R.string.stop); TalkMode.SPEAKING -> R.drawable.ic_mic to stringResource(R.string.interrupt_and_ask); TalkMode.RESTING -> R.drawable.ic_mic to stringResource(R.string.speak) }; val src = remember { MutableInteractionSource() }
                Surface({ if (t.mode == TalkMode.LISTENING) vm.voice.ears.enough() else if (t.mode == TalkMode.THINKING) vm.rest() else if (!vm.voice.microphone) ask.launch(Manifest.permission.RECORD_AUDIO) else vm.talk() }, Modifier.size(80.dp).press(src, 0.92f).semantics { contentDescription = label }, shape = CircleShape, color = cs.primary, contentColor = cs.onPrimary, interactionSource = src) { Box(contentAlignment = Alignment.Center) { AnimatedContent(icon, transitionSpec = { (scaleIn(Motion.lively(), 0.6f) + fadeIn()) togetherWith fadeOut(tween(80)) }, label = "main") { Icon(it, size = 32.dp) } } }
                val on = prefs?.spoken != false; RoundButton(if (on) R.drawable.ic_volume else R.drawable.ic_volume_off, if (on) stringResource(R.string.do_not_speak_the_answers) else stringResource(R.string.speak_the_answers), filled = true) { vm.speakUp(!on) }
            }
        }
    }
}
/** The answer, with the sentence being spoken marked and kept in view. */
@Composable private fun Answer(t: Talk, turn: Turn, vm: AskVm, nav: Nav) { val s = rememberScrollState(); val c = LocalContext.current; val r = turn.reply
    LaunchedEffect(t.range) { t.range?.let { x -> val all = s.maxValue + s.viewportSize; s.animateScrollTo((all * (x.first.toFloat() / r.text.length.coerceAtLeast(1)) - s.viewportSize * 0.25f).toInt().coerceIn(0, s.maxValue), tween(500)) } }
    Column(Modifier.fillMaxSize().verticalScroll(s).padding(top = 14.dp, bottom = 20.dp), Arrangement.spacedBy(14.dp)) {
        Text(turn.question, Modifier.fillMaxWidth(), cs.onSurfaceVariant, style = ty.titleSmall, textAlign = TextAlign.Center)
        if (turn.urgent) Panel(Modifier.fillMaxWidth(), color = cs.errorContainer) { Text(stringResource(R.string.this_sounds_like_an_emergency_do_not_wait_fo_f964), color = cs.onErrorContainer, style = ty.titleLarge); PrimaryButton(stringResource(R.string.call_112), Modifier.fillMaxWidth().padding(top = 14.dp), R.drawable.ic_phone, danger = true) { dial(c, "112") } }
        else if (r.text.isBlank()) Text(stringResource(R.string.the_ai_could_not_answer_the_phone_may_be_sho_4813), color = cs.onSurfaceVariant, style = ty.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        else { Cited(r.text, style = ty.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(500), lineHeight = ty.headlineMedium.lineHeight), facts = r.facts, spoken = t.range, nav = nav) { n -> r.facts[n]?.let { x -> vm.hang(); nav.open(x) } }; if (r.phase == Phase.DONE) Written(r.brain, seconds = r.seconds, left = r.left) }
    } }
