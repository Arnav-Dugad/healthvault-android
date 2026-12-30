package io.github.arnavdugad.healthvault.ui.assistant

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ai.*
import io.github.arnavdugad.healthvault.data.Prefs
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import javax.inject.Inject

@HiltViewModel
class SetupVm @Inject constructor(val ai: LocalAi, mind: Mind, private val settings: Settings, messages: Messages) : Vm(messages) {
    val prefs = settings.state; val work = mind.work
    fun set(f: (Prefs) -> Prefs) = act { settings.update(f) }
    fun remove() = act { ai.remove() }
}

/** Where the model is chosen, fetched, watched and removed. */
@Composable
fun SetupScreen(vm: SetupVm = hiltViewModel()) {
    val nav = LocalNav.current; val s by vm.ai.state.collectAsStateWithLifecycle(); val p = vm.prefs.collectAsStateWithLifecycle().value ?: return; val runs by vm.ai.runs.collectAsStateWithLifecycle(); val work by vm.work.collectAsStateWithLifecycle()
    val best = remember { vm.ai.best }; var pick by rememberSaveable { mutableStateOf(best) }; var mobile by rememberSaveable { mutableStateOf(false) }; var drop by remember { mutableStateOf(false) }; var change by rememberSaveable { mutableStateOf(false) }
    val ready = s as? ModelState.Ready; val busy = s is ModelState.Loading || s is ModelState.Checking; val choosing = !busy && (ready == null || change); val fit = remember(pick, s) { vm.ai.fit(pick) }
    LaunchedEffect(ready) { if (ready != null) { change = false; pick = ready.brain } }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Screen(stringResource(R.string.the_ai), nav::back, big = false, spacing = 14.dp, bottom = when {
        choosing -> ({ PrimaryButton(stringResource(R.string.download_758a, Format.size(pick.bytes)), Modifier.fillMaxWidth(), R.drawable.ic_download, enabled = fit == Fit.OK && pick != ready?.brain) { vm.ai.download(pick, mobile); notify.launch(Manifest.permission.POST_NOTIFICATIONS) } })
        busy -> ({ SoftButton(stringResource(R.string.stop_the_download), Modifier.fillMaxWidth(), R.drawable.ic_x) { vm.ai.cancel() } })
        else -> ({ PrimaryButton(stringResource(R.string.ask_something), Modifier.fillMaxWidth(), R.drawable.ic_message, enabled = p.aiEnabled) { nav.go(AskAi()) } }) }) {
        item("orb") { Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val part = when (val x = s) { is ModelState.Loading -> x.bytes.toFloat() / x.brain.bytes; is ModelState.Checking -> x.progress; else -> 0f }; val ring by animateFloatAsState(part, spring(1f, 60f), label = "ring"); val a by animateFloatAsState(if (busy) 1f else 0f, tween(400), label = "ringAlpha"); val c = cs.primary; val soft = cs.surfaceContainerHighest
            Box(Modifier.size(196.dp), Alignment.Center) { Orb(if (busy) 150.dp else 176.dp, busy = busy || work.isNotEmpty()); Canvas(Modifier.fillMaxSize().padding(5.dp)) { val w = 7.dp.toPx(); val o = Offset(w / 2, w / 2); val z = Size(size.width - w, size.height - w); drawArc(soft.copy(alpha = a), 0f, 360f, false, o, z, style = Stroke(w)); drawArc(c.copy(alpha = c.alpha * a), -90f, 360f * ring, false, o, z, style = Stroke(w, cap = StrokeCap.Round)) } }
            val (t, sub) = when (val x = s) {
                is ModelState.Loading -> "${(part * 100).toInt()} %" to if (x.rate == null) (if (mobile) stringResource(R.string.waiting_for_a_connection) else stringResource(R.string.waiting_for_wi_fi)) else listOfNotNull(stringResource(R.string.of, Format.size(x.bytes), Format.size(x.brain.bytes)), if (x.rate > 0) stringResource(R.string.a_second, Format.size(x.rate)) else null, if (x.rate > 100_000) left(((x.brain.bytes - x.bytes) / x.rate).toInt()) else null).joinToString(" · ")
                is ModelState.Checking -> stringResource(R.string.checking_the_file) to stringResource(R.string.it_must_be_exactly_the_one_healthvault_was_m)
                is ModelState.Ready -> if (!p.aiEnabled) stringResource(R.string.the_ai_is_switched_off) to stringResource(R.string.nothing_is_read_or_written_by_it) else if (work.isNotEmpty()) stringResource(R.string.reading_your_documents) to pluralStringResource(R.plurals.documents_are_waiting_to_be_read, work.size, work.size) else stringResource(R.string.ready) to stringResource(R.string.it_reads_new_documents_by_itself_and_answers)
                is ModelState.Failed -> if (x.offline) stringResource(R.string.the_connection_was_lost) to stringResource(R.string.the_download_goes_on_where_it_stopped) else stringResource(R.string.the_file_was_not_right) to stringResource(R.string.it_did_not_pass_its_check_and_was_deleted_pl)
                ModelState.Absent -> stringResource(R.string.an_ai_that_never_leaves_your_phone) to stringResource(R.string.it_reads_your_papers_explains_results_in_pla) }
            Text(t, Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = if (s is ModelState.Loading) ty.displaySmall.digits else ty.headlineMedium, textAlign = TextAlign.Center)
            AnimatedContent(sub, Modifier.padding(top = 6.dp).widthIn(max = 420.dp), transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, contentKey = { if (s is ModelState.Loading) "" else it }, label = "sub") { Text(it, Modifier.fillMaxWidth(), cs.onSurfaceVariant, style = ty.bodyLarge.digits, textAlign = TextAlign.Center) } } }
        if (busy) item("leave") { Note(stringResource(R.string.you_can_leave_the_app_or_lock_the_phone_the_fcd3), icon = R.drawable.ic_device) }
        if (choosing) {
            if (ready == null) item("does") { Group { listOf(Triple(R.drawable.ic_scan, stringResource(R.string.reads_every_document), stringResource(R.string.names_dates_findings_and_medicines_also_from)), Triple(R.drawable.ic_message, stringResource(R.string.answers_with_proof), stringResource(R.string.every_number_is_checked_against_your_records)), Triple(R.drawable.ic_cloud_off, stringResource(R.string.works_without_internet), stringResource(R.string.after_the_download_nothing_it_reads_or_write))).forEachIndexed { i, (ic, t, d) -> if (i > 0) Hairline(58.dp); Item(t, sub = d, icon = ic) } } }
            item("models") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { SectionTitle(stringResource(R.string.choose_one)); Brain.entries.forEach { b -> Model(b, b == pick, b == best, b == ready?.brain, remember(b, s) { vm.ai.fit(b) }) { pick = b } } } }
            item("net") { Group { SwitchItem(stringResource(R.string.mobile_data_too), stringResource(R.string.otherwise_the_download_waits_for_wi_fi), R.drawable.ic_download, mobile) { mobile = it } } }
            item("priv") { Note(stringResource(R.string.the_file_comes_from_huggingface_co_that_site), icon = R.drawable.ic_shield_half) }
            if (ready != null) item("keep") { SoftButton(stringResource(R.string.keep, ready.brain.title), Modifier.fillMaxWidth()) { change = false; pick = ready.brain } }
        }
        if (ready != null && !change) {
            item("on") { Group { SwitchItem(stringResource(R.string.use_the_ai), stringResource(R.string.off_no_answers_no_summaries_and_documents_ar), R.drawable.ic_spark, p.aiEnabled) { on -> vm.set { it.copy(aiEnabled = on) } }; Hairline(58.dp); SwitchItem(stringResource(R.string.think_longer), stringResource(R.string.better_for_hard_questions_answers_take_about), R.drawable.ic_wand, p.aiThink, p.aiEnabled) { on -> vm.set { it.copy(aiThink = on) } } } }
            item("facts") { Group { Fact(stringResource(R.string.model), ready.brain.title); Hairline(); Fact(stringResource(R.string.runs_on), when (runs) { Runs.GPU -> stringResource(R.string.graphics_chip); Runs.CPU -> stringResource(R.string.processor); Runs.UNKNOWN -> stringResource(R.string.known_after_the_first_answer) }); Hairline(); Fact(stringResource(R.string.takes_up), Format.size(ready.brain.bytes)); Hairline(); Fact(stringResource(R.string.licence), "Apache 2.0") } }
            item("more") { Group { Item(stringResource(R.string.change_the_model), sub = if (ready.brain == Brain.QUICK) stringResource(R.string.understands_more, Brain.DEEP.title) else stringResource(R.string.is_faster_and_smaller, Brain.QUICK.title), icon = R.drawable.ic_compare, onClick = { pick = Brain.entries.first { it != ready.brain }; change = true }); Hairline(58.dp); Item(stringResource(R.string.remove_the_ai), sub = stringResource(R.string.frees_the_storage_texts_it_has_written_stay), icon = R.drawable.ic_trash, tint = cs.error, onClick = { drop = true }) } }
            item("care") { Note(stringResource(R.string.it_explains_records_it_does_not_diagnose_and), icon = R.drawable.ic_stethoscope, warm = true) }
        }
    }
    if (drop) Ask(stringResource(R.string.remove_the_ai_a592), stringResource(R.string.ask_and_new_summaries_stop_working_until_you), stringResource(R.string.remove), true, { drop = false }) { vm.remove() }
}
@Composable private fun Fact(l: String, v: String) = io.github.arnavdugad.healthvault.ui.records.Line(l, v)
@Composable private fun left(s: Int): String = if (s < 90) stringResource(R.string.about_a_minute_left) else pluralStringResource(R.plurals.minutes_left, (s + 30) / 60, (s + 30) / 60)

@Composable private fun Model(b: Brain, on: Boolean, best: Boolean, has: Boolean, fit: Fit, choose: () -> Unit) {
    val edge by animateColorAsState(if (on) cs.primary else cs.outlineVariant, label = "edge"); val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(cs.surfaceContainer).border(if (on) 2.dp else 1.dp, edge, shape).selectable(on, role = Role.RadioButton, onClick = choose).padding(18.dp), Arrangement.spacedBy(14.dp)) {
        Icon(if (on) R.drawable.ic_circle_check else R.drawable.ic_circle_dashed, tint = if (on) cs.primary else cs.outline)
        Column(Modifier.weight(1f)) { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { Text(if (b == Brain.QUICK) stringResource(R.string.quick) else stringResource(R.string.thorough), style = ty.titleLarge); if (has) Tag(stringResource(R.string.in_use)) else if (best) Tag(stringResource(R.string.best_for_this_phone), fg = cs.onPrimaryContainer, bg = cs.primaryContainer) }
            Text(if (b == Brain.QUICK) stringResource(R.string.answers_in_seconds_and_reads_documents_well) else stringResource(R.string.understands_difficult_documents_and_question), Modifier.padding(top = 4.dp), style = ty.bodyMedium)
            Text("${b.title} · ${Format.size(b.bytes)}", Modifier.padding(top = 6.dp), cs.onSurfaceVariant, style = ty.bodySmall.digits)
            if (fit != Fit.OK) Text(if (fit == Fit.LOW_MEMORY) stringResource(R.string.this_phone_has_too_little_memory_for_it) else stringResource(R.string.there_is_not_enough_free_storage_for_it), Modifier.padding(top = 6.dp), cs.error, style = ty.bodySmall) }
    }
}
