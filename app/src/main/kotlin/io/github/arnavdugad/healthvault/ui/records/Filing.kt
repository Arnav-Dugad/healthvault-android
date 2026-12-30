package io.github.arnavdugad.healthvault.ui.records

import io.github.arnavdugad.healthvault.ui.assistant.Written
import io.github.arnavdugad.healthvault.ui.assistant.InsightView
import io.github.arnavdugad.healthvault.ui.assistant.WorkLine
import io.github.arnavdugad.healthvault.ui.assistant.Orb
import io.github.arnavdugad.healthvault.ai.Step
import io.github.arnavdugad.healthvault.ai.Mind
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.doc.DocSuggestion
import io.github.arnavdugad.healthvault.core.util.Fuzzy
import io.github.arnavdugad.healthvault.data.db.Document
import io.github.arnavdugad.healthvault.data.db.OcrState
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@HiltViewModel
class FilingVm @Inject constructor(private val documents: Documents, private val labs: Labs, private val mind: Mind, people: People, care: Care, messages: Messages) : Vm(messages) {
    private val id = MutableStateFlow<String?>(null)
    val work = mind.work; val people = people.now.keep(); val doctors = care.doctors.keep()
    val document = MutableStateFlow<Document?>(null); val hint = MutableStateFlow<DocSuggestion?>(null); val busy = MutableStateFlow(false)
    fun load(doc: String) { if (id.value == doc) return; id.value = doc; act { documents.watch(doc).collect { d -> document.value = d; if (d != null && hint.value == null && d.profileId == null && (d.ocr == OcrState.DONE || d.ocr == OcrState.FAILED)) hint.value = documents.suggest(doc) } } }
    /** Files the document, then reads results out of a lab report. They wait for confirmation. */
    fun save(d: Document, then: (Boolean) -> Unit) = act { busy.value = true; try { val before = documents.get(d.id); documents.save(d.copy(ocr = before?.ocr ?: d.ocr, thumb = before?.thumb, insight = before?.insight)); val moved = before?.profileId != null && before.profileId != d.profileId
        val found = if (d.category == DocCategory.LAB && (before?.profileId == null || moved || before.category != DocCategory.LAB)) { documents.watch(d.id).first { it == null || it.ocr == OcrState.DONE || it.ocr == OcrState.FAILED }; labs.extract(d) } else 0; if (d.category == DocCategory.LAB) mind.resume(d.id); then(found > 0) } finally { busy.value = false } }
    fun discard(d: String, then: () -> Unit) = act { documents.delete(d); then() }
    /** How surely a printed name belongs to somebody in the family. */
    fun match(printed: String?, all: List<Profile>): Profile? = printed?.let { n -> all.map { it to Fuzzy.nameSimilarity(it.name, n) }.filter { it.second >= 0.6 }.maxByOrNull { it.second }?.first }
}

@Composable
fun FilingScreen(r: Filing, vm: FilingVm = hiltViewModel()) {
    LaunchedEffect(r.id) { vm.load(r.id) }; val nav = LocalNav.current
    val d = vm.document.collectAsStateWithLifecycle().value; val hint by vm.hint.collectAsStateWithLifecycle(); val audience by vm.people.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle(); val doctors by vm.doctors.collectAsStateWithLifecycle(); val people = audience?.visible.orEmpty()
    var who by rememberSaveable { mutableStateOf<String?>(null) }; var category by rememberSaveable { mutableStateOf<DocCategory?>(null) }; var title by rememberSaveable { mutableStateOf("") }; var day by rememberSaveable { mutableStateOf<Long?>(null) }; var hospital by rememberSaveable { mutableStateOf("") }; var doctor by rememberSaveable { mutableStateOf("") }; var notes by rememberSaveable { mutableStateOf("") }
    var filled by rememberSaveable { mutableStateOf(false) }; var drop by remember { mutableStateOf(false) }; var short by remember { mutableStateOf(false) }; /* What somebody has set by hand stays, whatever is read later. */ var own by rememberSaveable { mutableStateOf(emptyList<String>()) }; val work by vm.work.collectAsStateWithLifecycle(); val job = work[r.id]; val ai = d?.insight
    val reading = d != null && (d.ocr == OcrState.PENDING || d.ocr == OcrState.RUNNING); val printed = ai?.patient?.takeIf { it.sure || hint?.patient == null }?.text ?: hint?.patient?.value; val matched = remember(printed, people) { vm.match(printed, people) }
    LaunchedEffect(d?.id, hint, ai, people.size) {
        if (d == null || d.profileId != null && filled) return@LaunchedEffect
        if (d.profileId != null) { who = d.profileId; category = d.category; title = d.title; day = d.day; hospital = d.hospital; doctor = d.doctorName; notes = d.notes; filled = true }
        else if (people.isNotEmpty() && (hint != null || ai != null)) { val h = hint
            // The model understands a page better than fixed rules do. Where only the picture shows it, the rules' finding goes first.
            if ("who" !in own) who = matched?.id ?: people.singleOrNull()?.id ?: who; if ("kind" !in own) category = ai?.kind ?: h?.category?.value ?: category; if ("title" !in own) title = ai?.title?.ifBlank { null } ?: h?.title.orEmpty()
            if ("day" !in own) day = ai?.day?.takeIf { ai.daySure || h?.date == null } ?: h?.date?.value?.toEpochDay() ?: day; if ("place" !in own) hospital = ai?.place?.takeIf { it.sure || h?.hospital == null }?.text ?: h?.hospital?.value.orEmpty(); if ("doctor" !in own) doctor = ai?.doctor?.takeIf { it.sure || h?.doctor == null }?.text ?: h?.doctor?.value.orEmpty(); filled = true }
    }
    val fresh = d?.profileId == null; val fallback = category?.let { text(it.res) }.orEmpty(); val suggested = fresh && (hint != null || ai != null); fun mine(k: String) { if (k !in own) own = own + k }
    fun save() { val x = d ?: return; vm.save(x.copy(profileId = who, category = category ?: DocCategory.OTHER, title = title.ifBlank { fallback }.trim(), day = day ?: x.day, hospital = hospital.trim(), doctorName = doctor.trim(), doctorId = doctors.orEmpty().firstOrNull { it.name.equals(doctor.trim(), true) }?.id, notes = notes.trim())) { found -> if (found) nav.swap(Results(x.id)) else if (fresh) nav.swap(Viewer(x.id)) else nav.back() } }
    Screen(if (fresh) stringResource(R.string.file_this_document) else stringResource(R.string.edit_details), nav::back, sub = if (fresh) stringResource(R.string.check_what_was_read_nothing_is_filed_until_y) else null, actions = { if (fresh) RoundButton(R.drawable.ic_trash, stringResource(R.string.discard)) { drop = true } }, spacing = 14.dp,
        bottom = { PrimaryButton(if (busy) stringResource(R.string.reading_the_results) else if (fresh) stringResource(R.string.file_it) else stringResource(R.string.save), Modifier.fillMaxWidth(), R.drawable.ic_check, enabled = who != null && d != null, busy = busy) { save() } }) {
        if (d == null) { item { Skeleton(height = 200.dp) }; return@Screen }
        item("page") { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(170.dp, 226.dp).pressable { nav.go(Viewer(d.id)) }) { Thumb(d, Modifier.fillMaxSize(), 480, 14.dp); if (reading || job?.step == Step.UNDERSTANDING) ReadingLine(Modifier.fillMaxSize()) }
            Text(if (reading) stringResource(R.string.reading_the_pages_on_this_phone) else if (d.ocr == OcrState.FAILED) stringResource(R.string.no_text_could_be_read_you_can_still_file_it) else pluralStringResource(R.plurals.pages_text_read, d.pages, d.pages), Modifier.padding(top = 12.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
        if (job != null && !reading) item("ai") { WorkLine(job, Modifier.animateItem()) }
        if (ai != null && ai.summary.isNotBlank()) item("sum") { Panel(Modifier.fillMaxWidth().animateItem(), onClick = { short = true }) { Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Orb(26.dp, moving = false); Column(Modifier.weight(1f)) { Text(ai.summary, style = ty.bodyMedium, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Text(stringResource(R.string.everything_it_found), Modifier.padding(top = 8.dp), cs.primary, style = ty.labelLarge) } } } }
        item("who") { WhoPicker(people, who) { who = it; mine("who") } }
        if (printed != null && fresh) item("name") { val chosen = people.firstOrNull { it.id == who }; val differs = chosen != null && matched?.id != chosen.id
            if (differs) Note(stringResource(R.string.the_report_is_printed_for_check_that_it_belo, printed, chosen!!.name), warm = true, icon = R.drawable.ic_alert) else Note(stringResource(R.string.printed_on_the_report, printed), icon = R.drawable.ic_user) }
        item("kind") { Column { Label(stringResource(R.string.what_is_it)); ChoiceFlow { DocCategory.entries.forEach { k -> Choice(text(k.res), category == k, icon = k.icon) { category = k; mine("kind") } } } } }
        item("title") { Field(title, { title = it; mine("title") }, stringResource(R.string.title), hint = fallback, max = 120, suggested = suggested && "title" !in own && title.isNotBlank()) }
        item("day") { DateField(stringResource(R.string.date_on_the_document), day, { day = it; mine("day") }, future = false, suggested = suggested && "day" !in own && day != null) }
        item("place") { Field(hospital, { hospital = it; mine("place") }, stringResource(R.string.hospital_or_laboratory), max = 120, suggested = suggested && "place" !in own && hospital.isNotBlank()) }
        item("doctor") { Field(doctor, { doctor = it; mine("doctor") }, stringResource(R.string.doctor), max = 120, suggested = suggested && "doctor" !in own && doctor.isNotBlank()) }
        item("notes") { Field(notes, { notes = it }, stringResource(R.string.notes), lines = 3, max = 4000) }
        if (suggested) item("spark") { Row(verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_spark, tint = cs.primary, size = 18.dp); Text(stringResource(R.string.marks_what_was_read_from_the_page_it_can_be), Modifier.padding(start = 8.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
    }
    if (short && ai != null) Sheet(stringResource(R.string.in_short), { short = false }) { InsightView(ai); Written(ai.model) }
    if (drop && d != null) Ask(stringResource(R.string.discard_this_document), stringResource(R.string.it_is_deleted_from_healthvault_the_file_you), stringResource(R.string.discard), true, { drop = false }) { vm.discard(d.id) { nav.back() } }
}

/** A line of light that passes over the page while its text is being read. */
@Composable fun ReadingLine(modifier: Modifier) { val t = rememberInfiniteTransition(label = "read"); val y by t.animateFloat(0.04f, 0.96f, infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y"); val c = Color(0xFF0B8D7C)
    Canvas(modifier) { val p = size.height * y; val h = 46.dp.toPx(); drawRect(Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = 0.22f)), p - h, p), Offset(0f, p - h), Size(size.width, h)); drawRect(c, Offset(0f, p - 1.dp.toPx()), Size(size.width, 2.dp.toPx())) } }
