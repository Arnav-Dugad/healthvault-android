package io.github.arnavdugad.healthvault.ui.records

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
class FilingVm @Inject constructor(private val documents: Documents, private val labs: Labs, people: People, care: Care, messages: Messages) : Vm(messages) {
    private val id = MutableStateFlow<String?>(null)
    val people = people.now.keep(); val doctors = care.doctors.keep()
    val document = MutableStateFlow<Document?>(null); val hint = MutableStateFlow<DocSuggestion?>(null); val busy = MutableStateFlow(false)
    fun load(doc: String) { if (id.value == doc) return; id.value = doc; act { documents.watch(doc).collect { d -> document.value = d; if (d != null && hint.value == null && d.profileId == null && (d.ocr == OcrState.DONE || d.ocr == OcrState.FAILED)) hint.value = documents.suggest(doc) } } }
    /** Files the document, then reads results out of a lab report. They wait for confirmation. */
    fun save(d: Document, then: (Boolean) -> Unit) = act { busy.value = true; try { val before = documents.get(d.id); documents.save(d.copy(ocr = before?.ocr ?: d.ocr, thumb = before?.thumb)); val moved = before?.profileId != null && before.profileId != d.profileId
        val found = if (d.category == DocCategory.LAB && (before?.profileId == null || moved || before.category != DocCategory.LAB)) { documents.watch(d.id).first { it == null || it.ocr == OcrState.DONE || it.ocr == OcrState.FAILED }; labs.extract(d) } else 0; then(found > 0) } finally { busy.value = false } }
    fun discard(d: String, then: () -> Unit) = act { documents.delete(d); then() }
    /** How surely a printed name belongs to somebody in the family. */
    fun match(printed: String?, all: List<Profile>): Profile? = printed?.let { n -> all.map { it to Fuzzy.nameSimilarity(it.name, n) }.filter { it.second >= 0.6 }.maxByOrNull { it.second }?.first }
}

@Composable
fun FilingScreen(r: Filing, vm: FilingVm = hiltViewModel()) {
    LaunchedEffect(r.id) { vm.load(r.id) }; val nav = LocalNav.current
    val d = vm.document.collectAsStateWithLifecycle().value; val hint by vm.hint.collectAsStateWithLifecycle(); val audience by vm.people.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle(); val doctors by vm.doctors.collectAsStateWithLifecycle(); val people = audience?.visible.orEmpty()
    var who by rememberSaveable { mutableStateOf<String?>(null) }; var category by rememberSaveable { mutableStateOf<DocCategory?>(null) }; var title by rememberSaveable { mutableStateOf("") }; var day by rememberSaveable { mutableStateOf<Long?>(null) }; var hospital by rememberSaveable { mutableStateOf("") }; var doctor by rememberSaveable { mutableStateOf("") }; var notes by rememberSaveable { mutableStateOf("") }
    var filled by rememberSaveable { mutableStateOf(false) }; var drop by remember { mutableStateOf(false) }; var titled by rememberSaveable { mutableStateOf(false) }
    val reading = d != null && (d.ocr == OcrState.PENDING || d.ocr == OcrState.RUNNING); val matched = remember(hint, people) { vm.match(hint?.patient?.value, people) }
    LaunchedEffect(d?.id, hint, people.size) {
        if (d == null || filled) return@LaunchedEffect
        if (d.profileId != null) { who = d.profileId; category = d.category; title = d.title; titled = true; day = d.day; hospital = d.hospital; doctor = d.doctorName; notes = d.notes; filled = true }
        else hint?.let { h -> if (people.isEmpty()) return@let; if (who == null) who = matched?.id ?: people.singleOrNull()?.id; if (category == null) category = h.category?.value; if (title.isBlank()) title = h.title.orEmpty(); if (day == null) day = h.date?.value?.toEpochDay(); if (hospital.isBlank()) hospital = h.hospital?.value.orEmpty(); if (doctor.isBlank()) doctor = h.doctor?.value.orEmpty(); filled = true }
    }
    val fresh = d?.profileId == null; val fallback = category?.let { text(it.res) }.orEmpty(); val suggested = fresh && hint != null
    fun save() { val x = d ?: return; vm.save(x.copy(profileId = who, category = category ?: DocCategory.OTHER, title = title.ifBlank { fallback }.trim(), day = day ?: x.day, hospital = hospital.trim(), doctorName = doctor.trim(), doctorId = doctors.orEmpty().firstOrNull { it.name.equals(doctor.trim(), true) }?.id, notes = notes.trim())) { found -> if (found) nav.swap(Results(x.id)) else if (fresh) nav.swap(Viewer(x.id)) else nav.back() } }
    Screen(if (fresh) stringResource(R.string.file_this_document) else stringResource(R.string.edit_details), nav::back, sub = if (fresh) stringResource(R.string.check_what_was_read_nothing_is_filed_until_y) else null, actions = { if (fresh) RoundButton(R.drawable.ic_trash, stringResource(R.string.discard)) { drop = true } }, spacing = 14.dp,
        bottom = { PrimaryButton(if (busy) stringResource(R.string.reading_the_results) else if (fresh) stringResource(R.string.file_it) else stringResource(R.string.save), Modifier.fillMaxWidth(), R.drawable.ic_check, enabled = who != null && d != null, busy = busy) { save() } }) {
        if (d == null) { item { Skeleton(height = 200.dp) }; return@Screen }
        item("page") { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(170.dp, 226.dp).pressable { nav.go(Viewer(d.id)) }) { Thumb(d, Modifier.fillMaxSize(), 480, 14.dp); if (reading) ReadingLine(Modifier.fillMaxSize()) }
            Text(if (reading) stringResource(R.string.reading_the_pages_on_this_phone) else if (d.ocr == OcrState.FAILED) stringResource(R.string.no_text_could_be_read_you_can_still_file_it) else pluralStringResource(R.plurals.pages_text_read, d.pages, d.pages), Modifier.padding(top = 12.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
        item("who") { WhoPicker(people, who) { who = it } }
        val printed = hint?.patient?.value
        if (printed != null && fresh) item("name") { val chosen = people.firstOrNull { it.id == who }; val differs = chosen != null && matched?.id != chosen.id
            if (differs) Note(stringResource(R.string.the_report_is_printed_for_check_that_it_belo, printed, chosen!!.name), warm = true, icon = R.drawable.ic_alert) else Note(stringResource(R.string.printed_on_the_report, printed), icon = R.drawable.ic_user) }
        item("kind") { Column { Label(stringResource(R.string.what_is_it)); ChoiceFlow { DocCategory.entries.forEach { k -> Choice(text(k.res), category == k, icon = k.icon) { category = k } } } } }
        item("title") { Field(title, { title = it; titled = true }, stringResource(R.string.title), hint = fallback, max = 120, suggested = suggested && !titled && title.isNotBlank()) }
        item("day") { DateField(stringResource(R.string.date_on_the_document), day, { day = it }, future = false, suggested = suggested && day != null) }
        item("place") { Field(hospital, { hospital = it }, stringResource(R.string.hospital_or_laboratory), max = 120, suggested = suggested && hospital == hint?.hospital?.value) }
        item("doctor") { Field(doctor, { doctor = it }, stringResource(R.string.doctor), max = 120, suggested = suggested && doctor == hint?.doctor?.value) }
        item("notes") { Field(notes, { notes = it }, stringResource(R.string.notes), lines = 3, max = 4000) }
        if (suggested) item("spark") { Row(verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_spark, tint = cs.primary, size = 18.dp); Text(stringResource(R.string.marks_what_was_read_from_the_page_it_can_be), Modifier.padding(start = 8.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }
    }
    if (drop && d != null) Ask(stringResource(R.string.discard_this_document), stringResource(R.string.it_is_deleted_from_healthvault_the_file_you), stringResource(R.string.discard), true, { drop = false }) { vm.discard(d.id) { nav.back() } }
}

/** A line of light that passes over the page while its text is being read. */
@Composable fun ReadingLine(modifier: Modifier) { val t = rememberInfiniteTransition(label = "read"); val y by t.animateFloat(0.04f, 0.96f, infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y"); val c = Color(0xFF0B8D7C)
    Canvas(modifier) { val p = size.height * y; val h = 46.dp.toPx(); drawRect(Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = 0.22f)), p - h, p), Offset(0f, p - h), Size(size.width, h)); drawRect(c, Offset(0f, p - 1.dp.toPx()), Size(size.width, 2.dp.toPx())) } }
