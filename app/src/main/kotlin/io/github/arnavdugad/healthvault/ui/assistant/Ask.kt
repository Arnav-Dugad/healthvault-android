package io.github.arnavdugad.healthvault.ui.assistant

import androidx.compose.ui.res.stringResource
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ai.*
import io.github.arnavdugad.healthvault.core.ai.Guard
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.core.ai.Spoken
import io.github.arnavdugad.healthvault.voice.Deaf
import io.github.arnavdugad.healthvault.voice.Heard
import io.github.arnavdugad.healthvault.voice.Voice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

data class Turn(val id: Int, val question: String, val reply: Reply = Reply(Phase.LOOKING), val urgent: Boolean = false, val failed: Boolean = false, val stopped: Boolean = false) { val busy get() = !failed && !stopped && reply.phase != Phase.DONE }

/**
 * Questions and answers live only as long as this screen. Nothing of them is stored. Only the model answers here: without it,
 * the screen offers to set it up.
 */
@HiltViewModel
class AskVm @Inject constructor(private val mind: Mind, private val ai: LocalAi, private val settings: Settings, @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context, val voice: Voice, people: People, labs: Labs, care: Care, finance: Finance, messages: Messages) : Vm(messages) {
    val turns = MutableStateFlow<List<Turn>>(emptyList()); val prefs = settings.state; val model = ai.state; private var next = 0; private var job: Job? = null
    /** Questions that fit what is stored. */
    val ideas = combine(people.now, labs.confirmed, care.medications, care.appointments, finance.expenses) { a, l, m, v, e ->
        val series = l.groupBy { it.profileId to it.seriesKey }.values; val off = series.filter { it[0].rangeStatus in setOf(RangeStatus.ABOVE, RangeStatus.BELOW) }.sortedByDescending { it.size * 1000L + it[0].day / 30 }; val many = a.shown.size > 1; fun of(id: String) = a[id]?.takeIf { many || it.relation != io.github.arnavdugad.healthvault.core.search.Relation.SELF }?.name?.substringBefore(' ')
        buildList<(Context) -> String> {
            off.firstOrNull { it.size > 1 }?.let { s -> val n = of(s[0].profileId); add { c -> if (n == null) c.getString(R.string.how_has_my_changed_over_time, s[0].shortName) else c.getString(R.string.how_has_of_changed_over_time, s[0].shortName, n) } }
            if (l.isNotEmpty()) add { c -> c.getString(R.string.what_stands_out_in_the_newest_lab_report) }
            off.drop(1).firstOrNull()?.let { s -> val n = of(s[0].profileId); add { c -> if (n == null) c.getString(R.string.what_does_the_test_measure_and_what_is_my_va, s[0].shortName) else c.getString(R.string.what_does_the_test_measure_and_what_is_the_v, s[0].shortName, n) } }
            m.firstOrNull { it.running }?.let { x -> val n = of(x.profileId); add { c -> if (n == null) c.getString(R.string.which_medicines_am_i_taking_and_since_when) else c.getString(R.string.which_medicines_does_take, n) } }
            if (v.any { it.state == VisitState.PLANNED && it.at > System.currentTimeMillis() }) add { c -> c.getString(R.string.what_should_be_prepared_for_the_next_visit) }
            if (e.isNotEmpty()) add { c -> c.getString(R.string.what_did_we_spend_on_health_this_year) }
        }.take(5) }.keep()

    init { viewModelScope.launch { people.now.map { it.visibleIds.toSet() }.distinctUntilChanged().collect { if (turns.value.isNotEmpty()) clear() } } }
    private fun set(id: Int, f: (Turn) -> Turn) { turns.value = turns.value.map { if (it.id == id) f(it) else it } }
    fun ask(q: String, aloud: Boolean = false) {
        val text = q.trim(); if (text.isEmpty()) return; stop(); val id = next++; val earlier = turns.value.filter { !it.busy && it.reply.text.isNotBlank() && !it.urgent }.map { it.question to it.reply.text }
        if (Guard.urgent(text)) { turns.value += Turn(id, text, Reply(Phase.DONE), urgent = true); return }
        turns.value += Turn(id, text)
        job = viewModelScope.launch { try { mind.ask(text, earlier, aloud).collect { r -> set(id) { it.copy(reply = r) } } } catch (e: CancellationException) { set(id) { if (it.busy) it.copy(stopped = true) else it }; throw e } catch (_: Throwable) { set(id) { it.copy(failed = true) } } }
    }
    fun again(t: Turn) { turns.value -= t; ask(t.question) }
    fun stop() { job?.cancel(); job = null }
    fun clear() { stop(); turns.value = emptyList() }
    // ---- talking -----------------------------------------------------------------------------------------------------
    /** Null while the conversation is a written one. */
    val talk = MutableStateFlow<Talk?>(null); /** How loud the voice is, from 0 to 1. */ val level = MutableStateFlow(0f); private var talking: Job? = null
    fun begin() { voice.hush(); talk.value = Talk(TalkMode.RESTING) }
    /** Listens, answers and listens again, until nothing more is said. */
    fun talk() { if (talk.value == null) return; talking?.cancel(); stop(); talking = viewModelScope.launch { try { while (round()) Unit } finally { level.value = 0f; talk.value?.let { if (it.mode != TalkMode.RESTING) talk.value = Talk(TalkMode.RESTING) } } } }
    private suspend fun round(): Boolean {
        talk.value = Talk(TalkMode.LISTENING); var end: Heard? = null
        voice.ears.listen().collect { h -> when (h) { is Heard.Level -> level.value = h.value; is Heard.Partial -> talk.value = Talk(TalkMode.LISTENING, h.text); else -> end = h } }; level.value = 0f
        val words = (end as? Heard.Final)?.text?.trim().orEmpty(); if (words.isEmpty() || Spoken.over(words)) { talk.value = Talk(TalkMode.RESTING, why = if (words.isEmpty()) (end as? Heard.Failed)?.why ?: Deaf.NOTHING else null); return false }
        talk.value = Talk(TalkMode.THINKING, words); ask(words.replaceFirstChar { it.uppercase() }, true); val t = turns.first { l -> l.lastOrNull()?.busy != true }.lastOrNull() ?: return false
        val said = if (t.urgent) context.getString(R.string.this_sounds_like_an_emergency_do_not_wait_fo_b6b3) else t.reply.text.ifBlank { context.getString(R.string.i_could_not_answer_that) }
        if (settings.now().spoken && voice.mouth.there()) { talk.value = Talk(TalkMode.SPEAKING, words); if (!voice.aloud(said) { r -> talk.value = Talk(TalkMode.SPEAKING, words, r.takeIf { t.reply.text.isNotBlank() }) }) { talk.value = Talk(TalkMode.RESTING); return false } } else { talk.value = Talk(TalkMode.RESTING); return false }
        // After an emergency the button to call stays on the screen and nothing listens.
        if (t.urgent) { talk.value = Talk(TalkMode.RESTING); return false }; return true
    }
    fun rest() { talking?.cancel(); stop(); talk.value = Talk(TalkMode.RESTING) }
    /** Back to the written conversation. */
    fun hang() { talking?.cancel(); talking = null; talk.value = null; level.value = 0f }
    fun fetchPack() { talking?.cancel(); talking = act { talk.value = Talk(TalkMode.RESTING, fetching = 0); val ok = voice.ears.fetch { p -> talk.value = Talk(TalkMode.RESTING, fetching = p) }; talk.value = Talk(TalkMode.RESTING, why = if (ok) null else Deaf.NO_PACK, late = !ok) } }
    fun speakUp(on: Boolean) = act { settings.update { it.copy(spoken = on) } }
    override fun onCleared() { voice.hush() }

    fun think(on: Boolean) = act { settings.update { it.copy(aiThink = on) } }
    fun enable() = act { settings.update { it.copy(aiEnabled = true) } }
}

@Composable
fun AskScreen(r: AskAi, vm: AskVm = hiltViewModel()) {
    val turns by vm.turns.collectAsStateWithLifecycle(); val model by vm.model.collectAsStateWithLifecycle(); val prefs = vm.prefs.collectAsStateWithLifecycle().value ?: return; val ideas by vm.ideas.collectAsStateWithLifecycle(); val nav = LocalNav.current; val c = LocalContext.current; val g = gutter; val list = rememberLazyListState(); var typed by rememberSaveable { mutableStateOf("") }; val keys = LocalFocusManager.current; val h = LocalHapticFeedback.current
    val can = model is ModelState.Ready && prefs.aiEnabled; var asked by rememberSaveable { mutableStateOf(false) }; var tall by remember { mutableIntStateOf(0) }; val high = with(LocalDensity.current) { tall.toDp() }; val busy = turns.lastOrNull()?.busy == true
    fun send(q: String) { h.performHapticFeedback(HapticFeedbackType.Confirm); vm.ask(q); typed = ""; keys.clearFocus() }
    val talk by vm.talk.collectAsStateWithLifecycle(); var spoke by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(can) { if (can && r.talk && !spoke) { spoke = true; vm.begin() } }
    LaunchedEffect(can) { if (can && !asked && !r.question.isNullOrBlank()) { asked = true; vm.ask(r.question) } }
    // The new question moves to the top, and its answer has the whole screen to grow into.
    LaunchedEffect(turns.lastOrNull()?.id) { if (turns.isNotEmpty()) { delay(30); list.animateScrollToItem(turns.lastIndex) } }
    LaunchedEffect(turns.lastOrNull()?.reply?.phase) { if (turns.lastOrNull()?.reply?.phase == Phase.DONE && turns.last().reply.text.isNotBlank()) h.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = nav::back); Text(stringResource(R.string.the_ai), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = ty.titleLarge)
            if (turns.isNotEmpty()) RoundButton(R.drawable.ic_edit, stringResource(R.string.start_a_new_conversation), onClick = vm::clear); RoundButton(R.drawable.ic_settings, stringResource(R.string.settings)) { nav.go(AiSetup) } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().onSizeChanged { tall = it.height }, list, PaddingValues(horizontal = g, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            if (!can) item("none") { Closed(model, high, nav, vm::enable) }
            else if (turns.isEmpty()) item("start") { Column(Modifier.fillMaxWidth().animateItem(), horizontalAlignment = Alignment.CenterHorizontally) {
                Orb(132.dp, Modifier.padding(top = 10.dp)); Text(stringResource(R.string.what_would_you_like_to_know), Modifier.padding(top = 6.dp).semantics { heading() }, style = ty.headlineMedium, textAlign = TextAlign.Center)
                Text(stringResource(R.string.answers_come_from_your_records_only_and_ever), Modifier.padding(top = 6.dp, bottom = 20.dp).widthIn(max = 420.dp), cs.onSurfaceVariant, style = ty.bodyMedium, textAlign = TextAlign.Center)
                val l = ideas.orEmpty().map { it(c) }; if (l.isNotEmpty()) Group { l.forEachIndexed { i, q -> if (i > 0) Hairline(); Item(q, trailing = { Icon(R.drawable.ic_arrow_up_right, tint = cs.onSurfaceVariant, size = 20.dp) }, onClick = { send(q) }) } } else if (ideas != null) Note(stringResource(R.string.nothing_is_stored_yet_add_a_report_first_the))
            } }
            itemsIndexed(turns, key = { _, t -> t.id }) { i, t -> TurnView(t, vm, nav, ::send, i == turns.lastIndex, if (i == turns.lastIndex) Modifier.heightIn(min = high - 16.dp) else Modifier) }
        }
        if (can) Column(Modifier.padding(horizontal = g).padding(top = 6.dp, bottom = 12.dp)) {
            Choice(stringResource(R.string.think_longer), prefs.aiThink, icon = R.drawable.ic_wand) { vm.think(!prefs.aiThink) }
            val speak = remember { vm.voice.ears.there }
            TextField(typed, { if (it.endsWith('\n') && it.isNotBlank()) send(it) else if (it.length <= 400) typed = it }, Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text(if (turns.isEmpty()) stringResource(R.string.ask_a_question) else stringResource(R.string.ask_a_follow_up_question), color = cs.onSurfaceVariant) }, textStyle = ty.bodyLarge, maxLines = 5, shape = RoundedCornerShape(22.dp), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { if (typed.isNotBlank()) send(typed) }),
                colors = TextFieldDefaults.colors(focusedContainerColor = cs.surfaceContainer, unfocusedContainerColor = cs.surfaceContainer, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                trailingIcon = { if (busy && typed.isBlank()) RoundButton(R.drawable.ic_x, stringResource(R.string.stop), Modifier.padding(end = 4.dp), filled = true) { vm.stop() } else if (typed.isBlank() && speak) RoundButton(R.drawable.ic_mic, stringResource(R.string.talk_with_arnav_ai), Modifier.padding(end = 4.dp), tint = cs.primary) { keys.clearFocus(); vm.begin() } else RoundButton(R.drawable.ic_send, stringResource(R.string.ask), Modifier.padding(end = 4.dp), tint = if (typed.isNotBlank()) cs.primary else cs.outline, enabled = typed.isNotBlank()) { send(typed) } })
        }
    }
        androidx.compose.animation.AnimatedVisibility(talk != null, enter = fadeIn() + androidx.compose.animation.scaleIn(Motion.soft(), 0.94f), exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.96f)) { var held by remember { mutableStateOf(talk ?: Talk(TalkMode.RESTING)) }; talk?.let { held = it }; TalkView(held, vm, nav) }
    }
}

/** No model, no answers. */
@Composable private fun Closed(model: ModelState, high: androidx.compose.ui.unit.Dp, nav: Nav, enable: () -> Unit) = Column(Modifier.fillMaxWidth().heightIn(min = high - 16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    val load = model as? ModelState.Loading; Orb(168.dp, busy = load != null)
    val (t, d) = when { model is ModelState.Ready -> stringResource(R.string.the_ai_is_switched_off) to stringResource(R.string.only_the_ai_answers_questions_here); load != null || model is ModelState.Checking -> stringResource(R.string.the_ai_is_on_its_way) to stringResource(R.string.you_can_ask_as_soon_as_the_download_is_done); else -> stringResource(R.string.ask_your_records_anything) to stringResource(R.string.answers_are_written_by_an_ai_that_runs_on_th) }
    Text(t, Modifier.padding(top = 10.dp).semantics { heading() }, style = ty.headlineMedium, textAlign = TextAlign.Center); Text(d, Modifier.padding(top = 8.dp).widthIn(max = 420.dp), cs.onSurfaceVariant, style = ty.bodyLarge, textAlign = TextAlign.Center)
    if (load != null) Text("${load.bytes * 100 / load.brain.bytes} %", Modifier.padding(top = 14.dp), cs.primary, style = ty.displaySmall.digits)
    PrimaryButton(when { model is ModelState.Ready -> stringResource(R.string.switch_it_on); load != null || model is ModelState.Checking -> stringResource(R.string.see_the_download); else -> stringResource(R.string.set_up_the_ai) }, Modifier.padding(top = 22.dp), R.drawable.ic_spark) { if (model is ModelState.Ready) enable() else nav.go(AiSetup) }
}

@Composable private fun TurnView(t: Turn, vm: AskVm, nav: Nav, send: (String) -> Unit, last: Boolean, m: Modifier) = Column(m.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
    val c = LocalContext.current; val r = t.reply
    Text(t.question, Modifier.align(Alignment.End).widthIn(max = 480.dp).padding(start = 48.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(cs.primaryContainer).padding(horizontal = 16.dp, vertical = 11.dp), cs.onPrimaryContainer, style = ty.bodyLarge)
    if (t.urgent) { Panel(color = cs.errorContainer) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_ambulance, tint = cs.onErrorContainer); Text(stringResource(R.string.this_sounds_like_an_emergency_do_not_wait_fo), Modifier.padding(start = 14.dp).semantics { liveRegion = LiveRegionMode.Assertive }, cs.onErrorContainer, style = ty.titleMedium) }; PrimaryButton(stringResource(R.string.call_112), Modifier.fillMaxWidth().padding(top = 14.dp), R.drawable.ic_phone, danger = true) { io.github.arnavdugad.healthvault.ui.visits.dial(c, "112") } }; return@Column }
    if (t.busy) { var secs by remember { mutableIntStateOf(0) }; LaunchedEffect(Unit) { while (true) { delay(1000); secs++ } }; Working(words(r.phase, r.facts.size), seconds = secs) }
    if (r.text.isNotBlank()) Cited(r.text, Modifier.animateContentSize(Motion.quick()), t.busy, facts = r.facts, nav = nav, spoken = readRange("turn${t.id}"), open = { n -> r.facts[n]?.let(nav::open) })
    if (t.failed || t.stopped || r.phase == Phase.DONE && r.text.isBlank()) { Text(if (t.stopped) stringResource(R.string.stopped) else if (t.failed) stringResource(R.string.the_ai_could_not_answer_the_phone_may_be_sho) else stringResource(R.string.nothing_could_be_answered_that_agrees_with_y), color = cs.onSurfaceVariant, style = ty.bodyMedium); SoftButton(stringResource(R.string.try_again), icon = R.drawable.ic_refresh) { vm.again(t) } }
    AnimatedVisibility(!t.busy && !t.failed && !t.stopped && r.text.isNotBlank(), enter = fadeIn() + expandVertically(Motion.soft())) { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Sources(r.text, r.facts, nav)
        if (last && r.next.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { r.next.forEach { q -> Panel(Modifier.fillMaxWidth(), onClick = { send(q) }, color = cs.surfaceContainerHigh, padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Text(q, Modifier.weight(1f).padding(end = 12.dp), style = ty.titleSmall); Icon(R.drawable.ic_arrow_up_right, tint = cs.primary, size = 20.dp) } } } }
        Row(verticalAlignment = Alignment.CenterVertically) { Written(r.brain, Modifier.weight(1f), r.seconds, r.left); ReadButton("turn${t.id}", r.text); RoundButton(R.drawable.ic_copy, stringResource(R.string.copy_the_answer), tint = cs.onSurfaceVariant) { copy(c, r.text) } }
    } }
}
/** Marked as sensitive, so that the keyboard and the system do not show it. */
private fun copy(c: Context, s: String) { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("HealthVault", s.replace(Regex("\\s*\\[\\d+]"), "")).apply { description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) } }) }
