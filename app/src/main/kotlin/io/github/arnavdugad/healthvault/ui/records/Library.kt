package io.github.arnavdugad.healthvault.ui.records

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.data.db.Document
import io.github.arnavdugad.healthvault.data.db.OcrState
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

data class LibraryState(val audience: Audience, val documents: List<Document>, val inbox: List<Document>, val waiting: Map<String, Int>)

@HiltViewModel
class LibraryVm @Inject constructor(private val documents: Documents, labs: Labs, private val people: People, private val lock: AppLock, messages: Messages) : Vm(messages) {
    val state = combine(people.now, documents.all, documents.inbox, labs.waiting) { a, d, i, w -> LibraryState(a, d, i, w.associate { it.documentId to it.n }) }.keep()
    fun choose(p: Profile?) = act { people.select(p?.id) }
    fun delete(ids: Set<String>) = act { ids.forEach { documents.delete(it) }; messages.say { it.resources.getQuantityString(R.plurals.documents_deleted, ids.size, ids.size) } }
    fun leaving() { lock.expectReturn = true }
}

@Composable
fun RecordsScreen(vm: LibraryVm = hiltViewModel(), app: AppVm = hiltViewModel()) {
    val s = vm.state.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current; val g = gutter
    var category by rememberSaveable { mutableStateOf<DocCategory?>(null) }; var starred by rememberSaveable { mutableStateOf(false) }; var grid by rememberSaveable { mutableStateOf(false) }; var picked by remember { mutableStateOf(emptySet<String>()) }; var delete by remember { mutableStateOf(false) }; var add by remember { mutableStateOf(false) }
    BackHandler(picked.isNotEmpty()) { picked = emptySet() }
    fun taken(l: List<android.net.Uri>) { if (l.isNotEmpty()) app.importAll(l, { nav.go(Filing(it, true)) }) { } }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { taken(it) }; val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { taken(it) }
    fun tap(d: Document) { if (picked.isNotEmpty()) picked = if (d.id in picked) picked - d.id else picked + d.id else nav.go(Viewer(d.id)) }
    Screen(if (picked.isEmpty()) stringResource(R.string.records) else pluralStringResource(R.plurals.selected, picked.size, picked.size), actions = {
        if (picked.isNotEmpty()) { RoundButton(R.drawable.ic_trash, stringResource(R.string.delete)) { delete = true }; RoundButton(R.drawable.ic_x, stringResource(R.string.clear_selection)) { picked = emptySet() } }
        else { RoundButton(if (grid) R.drawable.ic_list else R.drawable.ic_layout_grid, if (grid) stringResource(R.string.show_as_a_list) else stringResource(R.string.show_as_a_grid)) { grid = !grid }; RoundButton(R.drawable.ic_search, stringResource(R.string.search_records)) { nav.go(SearchAll) }; RoundButton(R.drawable.ic_upload, stringResource(R.string.import_files)) { add = true } }
    }) {
        if (s == null) { items(5) { Skeleton(height = 78.dp) }; return@Screen }
        if (s.audience.visible.size > 1) item("people") { PeopleStrip(s.audience.visible, s.audience.selected, Modifier.bleed(g)) { vm.choose(it) } }
        if (s.inbox.isNotEmpty()) item("inbox") { Column { SectionTitle(stringResource(R.string.to_file), Modifier.padding(bottom = 10.dp)); Group { s.inbox.forEachIndexed { i, d -> if (i > 0) Hairline(78.dp); Item(if (d.ocr == OcrState.DONE || d.ocr == OcrState.FAILED) stringResource(R.string.say_whose_it_is) else stringResource(R.string.reading_the_pages), sub = pluralStringResource(R.plurals.pages, d.pages, d.pages) + " · " + Format.dateTime(c, d.createdAt), leading = { Thumb(d, Modifier.size(46.dp, 60.dp), 200, 7.dp) }, onClick = { nav.go(Filing(d.id, true)) }) } } } }
        if (s.documents.isEmpty()) { if (s.inbox.isEmpty()) item("empty") { Empty(R.drawable.ic_records, stringResource(R.string.no_records_yet), stringResource(R.string.scan_a_report_or_bring_in_pdfs_and_photos_yo), action = stringResource(R.string.import_files)) { add = true } }; return@Screen }
        val used = s.documents.groupingBy { it.category }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        item("filter") { ChoiceRow(Modifier.bleed(g)) { Spacer(Modifier.width(g - 8.dp)); Choice(stringResource(R.string.starred), starred, icon = R.drawable.ic_star) { starred = !starred }; used.forEach { k -> Choice(text(k.res), category == k, icon = k.icon) { category = if (category == k) null else k } }; Spacer(Modifier.width(g - 8.dp)) } }
        val shown = s.documents.filter { (category == null || it.category == category) && (!starred || it.starred) }; val by = s.audience.visible.associateBy { it.id }.takeIf { s.audience.shown.size > 1 }.orEmpty()
        if (shown.isEmpty()) item("none") { Empty(R.drawable.ic_filter, stringResource(R.string.nothing_matches), stringResource(R.string.try_another_filter), action = stringResource(R.string.show_everything)) { category = null; starred = false } }
        shown.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.day)) }.forEach { (m, list) ->
            item("m$m") { Text(Format.month(c, m.atDay(1)), Modifier.padding(top = 10.dp), cs.onSurfaceVariant, style = ty.titleSmall) }
            if (!grid) item("l$m") { Group(Modifier.animateItem()) { list.forEachIndexed { i, d -> if (i > 0) Hairline(78.dp); Column { DocRow(d, by[d.profileId], selected = d.id in picked, onLongClick = { picked = picked + d.id }) { tap(d) }; s.waiting[d.id]?.let { n -> Row(Modifier.padding(start = 78.dp, bottom = 12.dp)) { Tag(pluralStringResource(R.plurals.results_to_check, n, n), icon = R.drawable.ic_flask) } } } } } }
            else items(list.chunked(2).size, { "g$m$it" }) { r -> Row(Modifier.animateItem(), Arrangement.spacedBy(14.dp)) { list.chunked(2)[r].let { row -> row.forEach { d -> Column(Modifier.weight(1f).pressable { tap(d) }) { Box { Thumb(d, Modifier.fillMaxWidth().aspectRatio(0.8f), 480, 16.dp); if (d.id in picked) Icon(R.drawable.ic_circle_check, stringResource(R.string.selected_9a97), Modifier.align(Alignment.TopEnd).padding(10.dp), cs.primary, 28.dp) }; Text(d.name(), Modifier.padding(top = 8.dp), style = ty.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(listOfNotNull(by[d.profileId]?.name, Format.long(c, d.day)).joinToString(" · "), style = ty.labelMedium, color = cs.onSurfaceVariant) } }; if (row.size == 1) Spacer(Modifier.weight(1f)) } } }
        }
    }
    if (delete) Ask(pluralStringResource(R.plurals.delete_documents, picked.size, picked.size), stringResource(R.string.the_files_and_the_results_read_from_them_are), stringResource(R.string.delete), true, { delete = false }) { vm.delete(picked); picked = emptySet() }
    if (add) ImportSheet({ add = false }, { add = false; vm.leaving(); photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, { add = false; vm.leaving(); pdf.launch(arrayOf("application/pdf", "image/*")) }) { add = false; nav.go(Scan) }
}
@Composable fun ImportSheet(dismiss: () -> Unit, photos: () -> Unit, files: () -> Unit, scan: (() -> Unit)?) = Sheet(stringResource(R.string.add_records), dismiss) { Group {
    if (scan != null) { Item(stringResource(R.string.scan_with_the_camera), sub = stringResource(R.string.finds_the_page_straightens_and_cleans_it), icon = R.drawable.ic_scan, onClick = scan); Hairline(58.dp) }
    Item(stringResource(R.string.choose_photos), sub = stringResource(R.string.only_the_pictures_you_pick_are_read), icon = R.drawable.ic_photo, onClick = photos); Hairline(58.dp); Item(stringResource(R.string.choose_files), sub = stringResource(R.string.pdf_reports_from_email_or_downloads), icon = R.drawable.ic_file_pdf, onClick = files) }
    Text(stringResource(R.string.you_can_also_share_a_pdf_from_any_app_straig), style = ty.bodySmall, color = cs.onSurfaceVariant) }
