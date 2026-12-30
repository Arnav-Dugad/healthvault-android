package io.github.arnavdugad.healthvault.ui.assistant

import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import io.github.arnavdugad.healthvault.ai.*
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.repo.People
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.records.Line
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import javax.inject.Inject

data class Turn(val id: Int, val question: String, val answer: Answer? = null, val worded: Worded? = null, val wording: Boolean = false)

/** Questions and answers live only as long as this screen. Nothing of them is stored. */
@HiltViewModel
class AskVm @Inject constructor(private val assistant: Assistant, val ai: LocalAi, private val settings: Settings, people: People, messages: Messages) : Vm(messages) {
    val turns = MutableStateFlow<List<Turn>>(emptyList()); val prefs = settings.state; val audience = people.audience; private var next = 0
    private fun set(id: Int, f: (Turn) -> Turn) { turns.value = turns.value.map { if (it.id == id) f(it) else it } }
    fun ask(q: String) { val text = q.trim(); if (text.isEmpty()) return; val id = next++; turns.value += Turn(id, text); act { val a = assistant.ask(text); set(id) { it.copy(answer = a) } } }
    fun reword(t: Turn) { val a = t.answer ?: return; set(t.id) { it.copy(wording = true, worded = null) }; act { try { ai.reword(t.question, a).collect { w -> set(t.id) { it.copy(worded = w) } } } finally { set(t.id) { it.copy(wording = false) } } } }
    fun fetch() { act { settings.update { it.copy(aiEnabled = true) } }; ai.download() }
    fun stop() = ai.cancel()
    fun remove() = act { ai.remove() }
    override fun onCleared() { ai.releaseSoon() }
}

@Composable
fun AskScreen(vm: AskVm = hiltViewModel()) {
    val turns by vm.turns.collectAsStateWithLifecycle(); val model by vm.ai.state.collectAsStateWithLifecycle(); val audience by vm.audience.collectAsStateWithLifecycle(); val nav = LocalNav.current; val g = gutter; val list = rememberLazyListState(); var typed by rememberSaveable { mutableStateOf("") }; var engine by remember { mutableStateOf(false) }; val keys = LocalFocusManager.current
    fun send(q: String) { vm.ask(q); typed = ""; keys.clearFocus() }
    LaunchedEffect(turns.size) { if (turns.isNotEmpty()) list.animateScrollToItem((turns.size - 1).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = nav::back); Text(stringResource(R.string.ask_your_records), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = ty.titleLarge); RoundButton(R.drawable.ic_cpu, stringResource(R.string.wording_model)) { engine = true } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, PaddingValues(horizontal = g, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (turns.isEmpty()) item("start") { Column(Modifier.animateItem()) {
                Text(stringResource(R.string.ask_about_what_is_stored_here_every_answer_n), style = ty.bodyLarge, color = cs.onSurfaceVariant)
                SectionTitle(stringResource(R.string.for_example), Modifier.padding(top = 18.dp, bottom = 10.dp)); val other = audience?.visible?.firstOrNull { it.id != audience?.selected?.id }?.name?.substringBefore(' ')
                Group { listOfNotNull(stringResource(R.string.what_was_the_last_hba1c), stringResource(R.string.when_was_vitamin_d_last_tested), other?.let { stringResource(R.string.which_medicines_does_take, it) }, stringResource(R.string.how_much_did_we_spend_this_year), stringResource(R.string.what_does_creatinine_mean)).forEachIndexed { i, q -> if (i > 0) Hairline(); Item(q, trailing = { Icon(R.drawable.ic_arrow_up_right, tint = cs.onSurfaceVariant, size = 20.dp) }, onClick = { send(q) }) } }
                Note(stringResource(R.string.it_finds_and_quotes_records_it_cannot_diagno), Modifier.padding(top = 14.dp), R.drawable.ic_stethoscope)
            } }
            itemsIndexed(turns, key = { _, t -> t.id }) { _, t -> TurnView(t, model == ModelState.Ready, vm, nav, Modifier.animateItem()) }
        }
        TextField(typed, { if (it.endsWith('\n') && it.isNotBlank()) send(it) else if (it.length <= 300) typed = it }, Modifier.fillMaxWidth().padding(horizontal = g).padding(top = 6.dp, bottom = 12.dp), placeholder = { Text(stringResource(R.string.ask_a_question), color = cs.onSurfaceVariant) }, textStyle = ty.bodyLarge, maxLines = 4, shape = RoundedCornerShape(20.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(typed) }),
            colors = TextFieldDefaults.colors(focusedContainerColor = cs.surfaceContainer, unfocusedContainerColor = cs.surfaceContainer, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent), trailingIcon = { RoundButton(R.drawable.ic_send, stringResource(R.string.ask), Modifier.padding(end = 4.dp), filled = typed.isNotBlank(), enabled = typed.isNotBlank()) { send(typed) } })
    }
    if (engine) EngineSheet(vm, model) { engine = false }
}

@Composable private fun TurnView(t: Turn, canWord: Boolean, vm: AskVm, nav: Nav, m: Modifier) = Column(m.fillMaxWidth().animateContentSize(Motion.soft()), Arrangement.spacedBy(12.dp)) {
    Text(t.question, Modifier.align(Alignment.End).widthIn(max = 480.dp).padding(start = 48.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(cs.primaryContainer).padding(horizontal = 16.dp, vertical = 11.dp), cs.onPrimaryContainer, style = ty.bodyLarge)
    val a = t.answer; if (a == null) { Skeleton(height = 64.dp); return@Column }
    val urgent = a.kind == AnswerKind.URGENT
    if (urgent) { val c = LocalContext.current; Panel(color = cs.errorContainer) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_ambulance, tint = cs.onErrorContainer); Text(a.text, Modifier.padding(start = 14.dp).semantics { liveRegion = LiveRegionMode.Assertive }, cs.onErrorContainer, style = ty.titleMedium) }; PrimaryButton(stringResource(R.string.call_112), Modifier.fillMaxWidth().padding(top = 14.dp), R.drawable.ic_phone, danger = true) { io.github.arnavdugad.healthvault.ui.visits.dial(c, "112") } } }
    else Text(a.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = ty.titleLarge)
    t.worded?.let { w -> Panel(color = cs.secondaryContainer) { Tag(stringResource(R.string.reworded_on_this_phone), icon = R.drawable.ic_cpu); Text(w.text, Modifier.padding(top = 10.dp), style = ty.bodyLarge)
        if (w.done && (w.unsupported.isNotEmpty() || w.advice)) Text(if (w.advice) stringResource(R.string.this_wording_sounds_like_advice_do_not_rely) else stringResource(R.string.not_found_in_the_records_rely_on_the_records, w.unsupported.joinToString()), Modifier.padding(top = 10.dp), cs.error, style = ty.bodyMedium) } }
    if (a.lines.isNotEmpty()) Group { a.lines.forEachIndexed { i, l -> if (i > 0) Hairline(); Row(Modifier.fillMaxWidth().then(if (l.documentId != null) Modifier.clickable(role = Role.Button) { nav.go(Viewer(l.documentId, l.page ?: 0)) } else Modifier).padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(l.title, style = ty.titleMedium); if (l.detail.isNotBlank()) Text(l.detail, style = ty.bodySmall.digits, color = cs.onSurfaceVariant); if (l.value.length > 24) Text(l.value, Modifier.padding(top = 3.dp), style = ty.bodyMedium) }
        if (l.value.isNotBlank() && l.value.length <= 24) Text(l.value, style = ty.titleMedium.digits); if (l.documentId != null) Icon(R.drawable.ic_chevron_right, stringResource(R.string.open_the_source), tint = cs.onSurfaceVariant, size = 20.dp) } } }
    a.passages.forEach { p -> Panel(onClick = { nav.go(Viewer(p.documentId, p.page)) }) { Text(p.text, style = ty.bodyMedium); Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(R.drawable.ic_file, tint = cs.primary, size = 18.dp); Text(stringResource(R.string.page, p.title, "${p.page + 1}"), Modifier.weight(1f), cs.primary, style = ty.labelLarge) } } }
    if (a.careNote) Text(stringResource(R.string.discuss_results_and_symptoms_with_a_clinicia), style = ty.bodySmall, color = cs.onSurfaceVariant)
    if (canWord && a.kind == AnswerKind.RECORDS && (a.lines.isNotEmpty() || a.passages.isNotEmpty())) SoftButton(if (t.wording) stringResource(R.string.writing) else stringResource(R.string.say_it_in_plain_words), icon = R.drawable.ic_spark, enabled = !t.wording) { vm.reword(t) }
}

@Composable fun EngineSheet(vm: AskVm = hiltViewModel(), model: ModelState = vm.ai.state.collectAsStateWithLifecycle().value, dismiss: () -> Unit) = Sheet(stringResource(R.string.wording_model), dismiss) {
    val fit = remember { vm.ai.fit() }; var sure by remember { mutableStateOf(false) }
    Text(stringResource(R.string.answers_already_work_without_this_an_optiona), style = ty.bodyLarge)
    Group(Modifier.padding(top = 16.dp)) { Line(stringResource(R.string.model), LocalAi.MODEL + " · Apache 2.0"); Hairline(); Line(stringResource(R.string.download), Format.size(LocalAi.BYTES)); Hairline(); Line(stringResource(R.string.from), "huggingface.co"); Hairline(); Line(stringResource(R.string.state), stringResource(R.string.experimental)) }
    Note(stringResource(R.string.downloading_tells_huggingface_co_that_this_p), Modifier.padding(vertical = 14.dp))
    when (model) {
        is ModelState.Loading -> { LinearProgressIndicator({ model.progress }, Modifier.fillMaxWidth().padding(vertical = 8.dp)); Text(stringResource(R.string.of, Format.size((LocalAi.BYTES * model.progress).toLong()), Format.size(LocalAi.BYTES)), style = ty.bodyMedium.digits); SoftButton(stringResource(R.string.stop), Modifier.fillMaxWidth().padding(top = 10.dp)) { vm.stop() } }
        ModelState.Checking -> { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp)); Text(stringResource(R.string.checking_the_download), style = ty.bodyMedium) }
        ModelState.Ready -> { Note(stringResource(R.string.ready_look_for_say_it_in_plain_words_under_a), icon = R.drawable.ic_circle_check); SoftButton(stringResource(R.string.remove_the_model), Modifier.fillMaxWidth().padding(top = 12.dp), R.drawable.ic_trash, danger = true) { vm.remove() } }
        else -> { if (model is ModelState.Failed) Note(if (model.offline) stringResource(R.string.no_connection_the_download_continues_where_i) else stringResource(R.string.the_download_failed_its_check_and_was_discar), Modifier.padding(bottom = 12.dp), warm = true)
            when (fit) { Fit.OK -> PrimaryButton(stringResource(R.string.download_758a, Format.size(LocalAi.BYTES)), Modifier.fillMaxWidth(), R.drawable.ic_download) { if (sure) vm.fetch() else sure = true }; Fit.LOW_MEMORY -> Note(stringResource(R.string.this_phone_does_not_have_enough_memory_for_t), warm = true); Fit.LOW_STORAGE -> Note(stringResource(R.string.there_is_not_enough_free_storage_for_the_mod), warm = true) }
            AnimatedVisibility(sure) { Text(stringResource(R.string.best_on_wi_fi_tap_again_to_start), Modifier.padding(top = 10.dp), cs.onSurfaceVariant, style = ty.bodyMedium) } }
    }
}
