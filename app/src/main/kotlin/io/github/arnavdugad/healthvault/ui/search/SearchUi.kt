package io.github.arnavdugad.healthvault.ui.search

import io.github.arnavdugad.healthvault.core.lab.Units
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.AnalyteRegistry
import io.github.arnavdugad.healthvault.core.search.RecordType
import io.github.arnavdugad.healthvault.data.db.LabDao
import io.github.arnavdugad.healthvault.data.db.SearchHit
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import java.time.LocalDate
import javax.inject.Inject

data class SearchState(val text: String, val types: Set<RecordType>, val result: SearchResult?, val values: Map<String, String>, val people: Audience)

@HiltViewModel
class SearchVm @Inject constructor(private val search: Search, people: People, private val labs: LabDao, messages: Messages) : Vm(messages) {
    val text = MutableStateFlow(""); val types = MutableStateFlow(emptySet<RecordType>())
    val state = combine(text.debounce { if (it.isBlank()) 0L else 90L }, types, people.now, ::Triple).mapLatest { (t, k, a) -> val r = if (t.isBlank() && k.isEmpty()) null else search.run(t, SearchFilter(k)); SearchState(t, k, r, r?.hits.orEmpty().filter { it.type == RecordType.LAB }.take(60).mapNotNull { h -> labs.get(h.refId)?.let { h.refId to "${it.valueText} ${Units.shown(it.unit)}".trim() } }.toMap(), a) }.keep()
    fun open(h: SearchHit, nav: Nav) = act { when (h.type) { RecordType.DOCUMENT -> nav.go(Viewer(h.refId)); RecordType.LAB -> labs.get(h.refId)?.let { nav.go(Test(it.profileId, it.seriesKey)) }; RecordType.MEDICATION -> nav.go(MedicineView(h.refId)); RecordType.APPOINTMENT -> nav.go(VisitView(h.refId)); RecordType.DOCTOR -> nav.go(Doctors); RecordType.EXPENSE -> nav.go(Expenses); RecordType.NOTE -> nav.go(if (h.extra in setOf("ALLERGY", "CONDITION", "SURGERY")) PersonView(h.profileId!!) else Timeline(h.profileId)); RecordType.VACCINATION -> nav.go(Vaccines); RecordType.INSURANCE -> nav.go(PolicyView(h.refId)); RecordType.PROFILE -> nav.go(PersonView(h.refId)) } }
}

@Composable
fun SearchScreen(vm: SearchVm = hiltViewModel()) {
    val res = LocalResources.current
    val s = vm.state.collectAsStateWithLifecycle().value; val typed by vm.text.collectAsStateWithLifecycle(); val types by vm.types.collectAsStateWithLifecycle(); val nav = LocalNav.current; val c = LocalContext.current; val focus = remember { FocusRequester() }; val keys = LocalFocusManager.current; val g = gutter; var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!asked) { focus.requestFocus(); asked = true } }
    val voice = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) }; val canSpeak = remember { android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(c) }; val mic = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.text.value = it } }
    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = nav::back)
            TextField(typed, { if (it.length < 200) vm.text.value = it }, Modifier.weight(1f).padding(end = 8.dp).focusRequester(focus), placeholder = { Text(stringResource(R.string.search_all_records), color = cs.onSurfaceVariant) }, singleLine = true, textStyle = ty.bodyLarge, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false), keyboardActions = KeyboardActions { keys.clearFocus() }, colors = TextFieldDefaults.colors(focusedContainerColor = cs.surfaceContainer, unfocusedContainerColor = cs.surfaceContainer, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                trailingIcon = { if (typed.isNotEmpty()) RoundButton(R.drawable.ic_x, stringResource(R.string.clear)) { vm.text.value = "" } else if (canSpeak) RoundButton(R.drawable.ic_mic, stringResource(R.string.speak)) { runCatching { mic.launch(voice) } } }) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = g, end = g, top = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("types") { ChoiceRow(Modifier.bleed(g)) { Spacer(Modifier.width(g - 8.dp)); RecordType.entries.forEach { t -> Choice(text(t.res), t in types, icon = t.icon) { vm.types.value = if (t in types) types - t else types + t } }; Spacer(Modifier.width(g - 8.dp)) } }
            val r = s?.result
            if (typed.isBlank() && types.isEmpty()) { item("ideas") { Column { SectionTitle(stringResource(R.string.try_word), Modifier.padding(bottom = 10.dp)); val name = s?.people?.visible?.lastOrNull()?.name?.substringBefore(' '); Group { listOfNotNull(stringResource(R.string.lab_reports_from_last_year), stringResource(R.string.vitamin_d), name?.let { stringResource(R.string.prescriptions_of, it) }, stringResource(R.string.expenses_above_2000)).forEachIndexed { i, t -> if (i > 0) Hairline(58.dp); Item(t, icon = R.drawable.ic_search, onClick = { vm.text.value = t; keys.clearFocus() }, trailing = {}) } }; Text(stringResource(R.string.everything_is_searched_on_this_phone_includi), Modifier.padding(top = 14.dp), cs.onSurfaceVariant, style = ty.bodySmall) } }; return@LazyColumn }
            if (r == null) return@LazyColumn
            val q = r.query; val understood = listOfNotNull(q.people.takeIf { it.isNotEmpty() }?.joinToString { it.name }, q.categories.takeIf { it.isNotEmpty() }?.map { res.getString(it.res) }?.joinToString(), q.analytes.takeIf { it.isNotEmpty() }?.joinToString { AnalyteRegistry.default[it]?.name ?: it }, q.from?.let { a -> q.to?.let { b -> "${Format.date(a)} – ${Format.date(b)}" } ?: res.getString(R.string.from_4de8, Format.date(a)) } ?: q.to?.let { res.getString(R.string.until_e94d, Format.date(it)) })
            if (understood.isNotEmpty()) item("u") { Text(stringResource(R.string.looking_for, understood.joinToString(" · ")), style = ty.bodySmall, color = cs.onSurfaceVariant) }
            r.corrected?.let { item("fix") { Text(stringResource(R.string.nothing_for_showing, typed.trim(), it), style = ty.bodyMedium, color = cs.primary) } }
            if (typed.trim().contains(' ')) item("ask") { Group { Item(stringResource(R.string.ask_the_ai), sub = typed.trim(), icon = R.drawable.ic_spark, onClick = { keys.clearFocus(); nav.go(AskAi(typed.trim())) }) } }
            if (r.hits.isEmpty()) item("none") { Empty(R.drawable.ic_search, stringResource(R.string.nothing_found), stringResource(R.string.try_fewer_words_or_part_of_a_name)) }
            r.hits.groupBy { it.type }.toList().sortedBy { (t, _) -> if (t == RecordType.LAB && q.analytes.isNotEmpty()) -1 else t.ordinal }.forEach { (t, l) -> item("h$t") { Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Text(text(t.res), style = ty.titleMedium); Text("${l.size}", style = ty.titleSmall.digits, color = cs.onSurfaceVariant) } }
                item("l$t") { Group { l.take(if (r.hits.map { it.type }.distinct().size == 1) 80 else 6).forEachIndexed { i, h -> if (i > 0) Hairline(58.dp); Hit(h, s.people, s.values[h.refId]) { keys.clearFocus(); vm.open(h, nav) } } } }; if (l.size > 6 && r.hits.map { it.type }.distinct().size > 1) item("m$t") { SoftButton(stringResource(R.string.show_all, "${l.size}")) { vm.types.value = setOf(t) } } }
        }
    }
}
@Composable private fun Hit(h: SearchHit, a: Audience, value: String?, click: () -> Unit) { val c = LocalContext.current; val who = a[h.profileId]?.name?.takeIf { a.visible.size > 1 }
    Row(Modifier.fillMaxWidth().then(Modifier.pressRow(click)).padding(horizontal = 18.dp, vertical = 12.dp)) { Icon(h.type.icon, tint = cs.primary, modifier = Modifier.padding(top = 0.dp)); Column(Modifier.weight(1f).padding(start = 16.dp)) { Text(h.title.ifBlank { text(h.type.res) }, style = ty.titleMedium); Text(listOfNotNull(who, h.day?.let { Format.long(c, LocalDate.ofEpochDay(it)) }).joinToString(" · "), style = ty.bodySmall, color = cs.onSurfaceVariant)
        // Matches come marked with two control characters.
        if ('\u0002' in h.snippet && h.type != RecordType.LAB) Text(buildAnnotatedString { h.snippet.replace('\n', ' ').split('\u0002').forEachIndexed { i, p -> if (i == 0) append(p) else { withStyle(SpanStyle(cs.primary, fontWeight = FontWeight.SemiBold)) { append(p.substringBefore('\u0003')) }; append(p.substringAfter('\u0003', "")) } } }, Modifier.padding(top = 3.dp), style = ty.bodySmall, maxLines = 2) }
        if (value != null) Text(value, style = ty.titleMedium.digits) } }
private fun Modifier.pressRow(f: () -> Unit) = clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = f)
