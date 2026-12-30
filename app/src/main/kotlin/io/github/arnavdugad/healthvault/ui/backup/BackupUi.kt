package io.github.arnavdugad.healthvault.ui.backup

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.backup.*
import io.github.arnavdugad.healthvault.data.repo.People
import io.github.arnavdugad.healthvault.security.AppLock
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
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
import io.github.arnavdugad.healthvault.ui.theme.meaning
import javax.inject.Inject

sealed interface Work { data object None : Work; data class Busy(val progress: Float, val restoring: Boolean) : Work; data class Saved(val name: String) : Work; data class Found(val preview: RestorePreview) : Work; data class Restored(val report: RestoreReport) : Work; data class Failed(val cause: Exception) : Work }

@HiltViewModel
class BackupVm @Inject constructor(private val backup: Backup, private val settings: Settings, people: People, private val lock: AppLock, messages: Messages) : Vm(messages) {
    val work = MutableStateFlow<Work>(Work.None); val prefs = settings.state; val audience = people.audience; private var password = CharArray(0)
    fun leaving() { lock.expectReturn = true }
    fun idle() { work.value = Work.None }
    private fun run(f: suspend () -> Unit) = act { try { f() } catch (e: kotlinx.coroutines.CancellationException) { work.value = Work.None; throw e } catch (e: Exception) { work.value = Work.Failed(e) } }
    fun save(c: Context, uri: Uri, pw: String, who: Set<String>?) = run { work.value = Work.Busy(0f, false); val p = pw.toCharArray(); try { backup.export(uri, p, who) { work.value = Work.Busy(it, false) } } finally { p.fill(' ') }; work.value = Work.Saved(name(c, uri)) }
    fun open(uri: Uri, pw: String) = run { work.value = Work.Busy(0f, true); password = pw.toCharArray(); work.value = Work.Found(backup.check(uri, password)) }
    fun restore(uri: Uri, mode: RestoreMode) = run { work.value = Work.Busy(0f, true); try { work.value = Work.Restored(backup.restore(uri, password, mode) { work.value = Work.Busy(it, true) }) } finally { password.fill(' ') } }
    fun remind(on: Boolean) = act { settings.update { it.copy(backupReminder = on) } }
    fun name(c: Context, u: Uri): String = runCatching { c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "HealthVault.hvault"
}

@Composable
fun BackupScreen(vm: BackupVm = hiltViewModel()) {
    val nav = LocalNav.current; val c = LocalContext.current; val prefs = vm.prefs.collectAsStateWithLifecycle().value ?: return; var save by remember { mutableStateOf(false) }; var restore by remember { mutableStateOf(false) }
    Screen(stringResource(R.string.backup), nav::back, sub = stringResource(R.string.one_encrypted_file_with_every_record_and_pag)) {
        item("last") { val old = prefs.lastBackup == 0L || System.currentTimeMillis() - prefs.lastBackup > 30L * 86_400_000
            Panel(color = if (old) cs.tertiaryContainer else cs.surfaceContainer) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(if (old) R.drawable.ic_cloud_off else R.drawable.ic_shield_lock, tint = if (old) cs.onTertiaryContainer else cs.primary, size = 30.dp); Column(Modifier.padding(start = 16.dp)) { Text(if (prefs.lastBackup == 0L) stringResource(R.string.no_backup_yet) else stringResource(R.string.last_backup, Format.dateTime(c, prefs.lastBackup)), style = ty.titleLarge); Text(stringResource(R.string.if_this_phone_is_lost_a_backup_is_the_only_w), Modifier.padding(top = 2.dp), style = ty.bodyMedium) } }
                PrimaryButton(stringResource(R.string.back_up_now), Modifier.fillMaxWidth().padding(top = 16.dp), R.drawable.ic_download) { save = true } } }
        item("more") { Group { Item(stringResource(R.string.restore_from_a_file), sub = stringResource(R.string.see_what_is_inside_before_anything_changes), icon = R.drawable.ic_history, onClick = { restore = true }); Hairline(58.dp); SwitchItem(stringResource(R.string.remind_me_every_month), icon = R.drawable.ic_bell, on = prefs.backupReminder) { vm.remind(it) } } }
        item("n1") { Note(stringResource(R.string.nobody_can_reset_the_password_of_a_backup_wr), icon = R.drawable.ic_key, warm = true) }
        item("n2") { Text(stringResource(R.string.aes_256_encryption_the_key_is_made_from_your), style = ty.bodySmall, color = cs.onSurfaceVariant) }
    }
    if (save) SaveSheet(vm) { save = false }; if (restore) RestoreSheet({ restore = false }) { }
}

/** Rough strength in words. Length counts most. */
private fun strength(p: String): Int = when { p.length < 10 -> 0; p.length >= 16 || p.length >= 12 && listOf(p.any(Char::isDigit), p.any(Char::isUpperCase), p.any(Char::isLowerCase), p.any { !it.isLetterOrDigit() }).count { it } >= 3 -> 2; p.toSet().size < 6 -> 0; else -> 1 }

@Composable private fun Secret(value: String, label: String, error: String? = null, hint: String? = null, change: (String) -> Unit) { var show by remember { mutableStateOf(false) }
    Row { Field(value, change, label, Modifier.weight(1f), type = KeyboardType.Password, below = hint, error = error, max = 128, transform = if (show) VisualTransformation.None else PasswordVisualTransformation()); RoundButton(if (show) R.drawable.ic_eye_off else R.drawable.ic_eye, if (show) stringResource(R.string.hide) else stringResource(R.string.show), Modifier.padding(top = 12.dp)) { show = !show } } }

@Composable private fun SaveSheet(vm: BackupVm, dismiss: () -> Unit) {
    val work by vm.work.collectAsStateWithLifecycle(); val a = vm.audience.collectAsStateWithLifecycle().value; val c = LocalContext.current; var pw by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }; var some by remember { mutableStateOf(false) }; var who by remember { mutableStateOf(emptySet<String>()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> if (u != null) vm.save(c, u, pw, if (some) who else null) }
    fun close() { if (work !is Work.Busy) { vm.idle(); dismiss() } }
    Sheet(stringResource(R.string.back_up), ::close) { when (val w = work) {
        is Work.Busy -> Busy(stringResource(R.string.encrypting), w.progress)
        is Work.Saved -> Finished(stringResource(R.string.backup_saved), w.name, stringResource(R.string.copy_it_to_a_computer_or_a_drive_you_trust)) { close() }
        else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (a != null && a.everyone.size > 1) { Segments(listOf(false, true), some, { if (it) stringResource(R.string.chosen_people) else stringResource(R.string.whole_family) }) { some = it }; if (some) ChoiceFlow { a.visible.forEach { p -> Choice(p.name, p.id in who) { who = if (p.id in who) who - p.id else who + p.id } } } else if (a.hidden.isNotEmpty()) Text(stringResource(R.string.people_with_their_own_pin_are_included_too), style = ty.bodySmall, color = cs.onSurfaceVariant) }
            Secret(pw, stringResource(R.string.password_for_this_backup), hint = when { pw.isEmpty() -> stringResource(R.string.at_least_10_characters_several_words_work_we); strength(pw) == 0 -> stringResource(R.string.too_easy_to_guess); strength(pw) == 1 -> stringResource(R.string.fair_longer_is_better); else -> stringResource(R.string.strong) }) { pw = it }
            Secret(again, stringResource(R.string.the_same_password_again), error = if (again.isNotEmpty() && !pw.startsWith(again)) stringResource(R.string.does_not_match) else null, hint = if (again.isNotEmpty() && again.length < pw.length) stringResource(R.string.not_complete_yet) else null) { again = it }
            Failure(w)
            PrimaryButton(stringResource(R.string.choose_where_to_save), Modifier.fillMaxWidth(), R.drawable.ic_folder, strength(pw) > 0 && pw == again && (!some || who.isNotEmpty())) { vm.leaving(); pick.launch("HealthVault ${LocalDate.now()}.hvault") }
        }
    } }
}

/** Also offered on the very first screen, for moving to a new phone. */
@Composable fun RestoreSheet(dismiss: () -> Unit, vm: BackupVm = hiltViewModel(), onRestored: () -> Unit) {
    val work by vm.work.collectAsStateWithLifecycle(); val a = vm.audience.collectAsStateWithLifecycle().value; val c = LocalContext.current; var file by remember { mutableStateOf<Uri?>(null) }; var pw by remember { mutableStateOf("") }; var mode by remember { mutableStateOf(RestoreMode.MERGE) }; var sure by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) file = it }
    fun close() { if (work !is Work.Busy) { val done = work is Work.Restored; vm.idle(); dismiss(); if (done) onRestored() } }
    Sheet(stringResource(R.string.restore), ::close) { when (val w = work) {
        is Work.Busy -> Busy(if (w.progress == 0f) stringResource(R.string.opening_the_backup) else stringResource(R.string.restoring), w.progress)
        is Work.Restored -> Finished(stringResource(R.string.restored), listOf(pluralStringResource(R.plurals.records_added, w.report.added, w.report.added), pluralStringResource(R.plurals.updated, w.report.updated, w.report.updated)).joinToString(", "), if (w.report.duplicates > 0) pluralStringResource(R.plurals.documents_were_already_here_and_were_not_add, w.report.duplicates, w.report.duplicates) else null) { close() }
        is Work.Found -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { val m = w.preview.manifest; Group { Line(stringResource(R.string.made_on), Format.dateTime(c, m.createdAt)); Hairline(); Line(stringResource(R.string.people), m.people.joinToString { it.name }); Hairline(); Line(stringResource(R.string.documents), "${m.documents}"); Hairline(); Line(stringResource(R.string.results), "${m.results}"); Hairline(); Line(stringResource(R.string.medicines), "${m.medicines}") }
            if (a != null && a.everyone.isNotEmpty()) { Segments(RestoreMode.entries, mode, { if (it == RestoreMode.MERGE) stringResource(R.string.add_to_what_is_here) else stringResource(R.string.replace_everything) }) { mode = it }; Text(if (mode == RestoreMode.MERGE) stringResource(R.string.records_from_the_backup_are_added_where_both) else stringResource(R.string.everything_now_on_this_phone_is_deleted_firs), color = if (mode == RestoreMode.REPLACE) cs.error else cs.onSurfaceVariant, style = ty.bodyMedium) }
            PrimaryButton(if (mode == RestoreMode.REPLACE) stringResource(R.string.replace_everything) else stringResource(R.string.restore), Modifier.fillMaxWidth(), R.drawable.ic_history, danger = mode == RestoreMode.REPLACE) { if (mode == RestoreMode.REPLACE) sure = true else file?.let { vm.restore(it, mode) } } }
        else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Tappable(stringResource(R.string.backup_file), file?.let { vm.name(c, it) } ?: stringResource(R.string.choose_a_hvault_file), R.drawable.ic_folder) { vm.leaving(); pick.launch(arrayOf("*/*")) }; if (file != null) Secret(pw, stringResource(R.string.password_of_this_backup)) { pw = it; vm.idle() }; Failure(w)
            PrimaryButton(stringResource(R.string.look_inside), Modifier.fillMaxWidth(), R.drawable.ic_lock_open, file != null && pw.isNotEmpty()) { file?.let { vm.open(it, pw) } } }
    } }
    if (sure) Ask(stringResource(R.string.delete_everything_on_this_phone_and_restore), stringResource(R.string.records_that_are_not_in_the_backup_are_lost), stringResource(R.string.delete_and_restore), true, { sure = false }) { file?.let { vm.restore(it, RestoreMode.REPLACE) } }
}
/** Said inside the sheet, because a sheet covers the message line of the screen below it. */
@Composable private fun Failure(w: Work) { if (w is Work.Failed) Note(problem(LocalContext.current, w.cause), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, icon = R.drawable.ic_alert, warm = true) }
@Composable private fun Busy(label: String, p: Float) = Column(Modifier.fillMaxWidth().padding(vertical = 28.dp)) { Text(label, style = ty.titleLarge); if (p > 0) LinearProgressIndicator({ p }, Modifier.fillMaxWidth().padding(top = 16.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp)); Text(stringResource(R.string.keep_healthvault_open), Modifier.padding(top = 12.dp), cs.onSurfaceVariant, style = ty.bodyMedium) }
@Composable private fun Finished(title: String, sub: String, note: String?, done: () -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { DoneMark(); Text(title, Modifier.padding(top = 14.dp), style = ty.headlineSmall); Text(sub, Modifier.padding(top = 4.dp), cs.onSurfaceVariant, style = ty.bodyMedium); if (note != null) Text(note, Modifier.padding(top = 8.dp), cs.onSurfaceVariant, style = ty.bodyMedium); PrimaryButton(stringResource(R.string.done), Modifier.fillMaxWidth().padding(top = 22.dp), onClick = done) }
