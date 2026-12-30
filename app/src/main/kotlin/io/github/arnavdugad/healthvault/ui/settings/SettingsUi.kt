package io.github.arnavdugad.healthvault.ui.settings

import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import android.content.Intent
import android.net.Uri
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.material3.LinearProgressIndicator
import io.github.arnavdugad.healthvault.ui.theme.Motion
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.LocalActivity
import io.github.arnavdugad.healthvault.BuildConfig
import io.github.arnavdugad.healthvault.data.*
import io.github.arnavdugad.healthvault.security.*
import io.github.arnavdugad.healthvault.ui.lock.NewPin
import io.github.arnavdugad.healthvault.ui.lock.PIN_LENGTH
import io.github.arnavdugad.healthvault.ui.lock.PinScreen
import io.github.arnavdugad.healthvault.update.UpdateState
import io.github.arnavdugad.healthvault.update.UpdateWorker
import io.github.arnavdugad.healthvault.update.Updater
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.ui.*
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.theme.meaning
import javax.inject.Inject

@HiltViewModel
class SettingsVm @Inject constructor(private val settings: Settings, val lock: AppLock, private val eraser: Eraser, private val updater: Updater, messages: Messages) : Vm(messages) {
    val prefs = settings.state; val update = updater.state
    fun set(f: (Prefs) -> Prefs) = act { settings.update(f) }
    fun autoUpdate(c: android.content.Context, on: Boolean) = act { settings.update { it.copy(autoUpdate = on) }; UpdateWorker.schedule(c, on) }
    fun pin(p: String, bio: Boolean) = act { lock.setPin(p); settings.update { it.copy(biometric = it.biometric || bio) }; lock.unlock(); messages.say { it.getString(R.string.the_app_lock_is_on) } }
    fun unlock() = act { lock.removeLock() }
    fun erase() = eraser.eraseEverything()
    fun check() = act { updater.check() }
    fun fetch() = act { updater.download() }
    fun install() = act { updater.install() }
    fun mayInstall() = updater.mayInstall()
    fun skip(v: String) = act { settings.update { it.copy(skippedUpdate = v) } }
}

@Composable
fun SecurityScreen(vm: SettingsVm = hiltViewModel()) {
    val p = vm.prefs.collectAsStateWithLifecycle().value ?: return; val nav = LocalNav.current; val c = LocalContext.current; val act = LocalActivity.current as? FragmentActivity; var fresh by remember { mutableStateOf(false) }; var prove by remember { mutableStateOf<((Unit) -> Unit)?>(null) }; var erase by remember { mutableIntStateOf(0) }; val bio = remember { Biometric.available(c) }
    val res = LocalResources.current
    if (fresh) { BackHandler { fresh = false }; NewPin(stringResource(R.string.choose_a_6_digit_pin), { fresh = false }) { vm.pin(it, bio && !p.lock); fresh = false }; return }
    prove?.let { then -> BackHandler { prove = null }; ProvePin(vm, { prove = null }) { prove = null; then(Unit) }; return }
    Screen(stringResource(R.string.security), nav::back) {
        item("lock") { Group { SwitchItem(stringResource(R.string.app_lock), stringResource(R.string.ask_for_a_pin_when_healthvault_opens), R.drawable.ic_lock, p.lock) { on -> if (on) fresh = true else prove = { vm.unlock() } }
            if (p.lock) { Hairline(58.dp); SwitchItem(stringResource(R.string.fingerprint_or_face), if (bio) stringResource(R.string.the_pin_keeps_working) else stringResource(R.string.not_set_up_on_this_phone), R.drawable.ic_fingerprint, p.biometric && bio, bio) { on -> if (on && act != null) Biometric.ask(act, res.getString(R.string.confirm_it_is_you), res.getString(R.string.cancel)) { ok -> if (ok) vm.set { it.copy(biometric = true) } } else vm.set { it.copy(biometric = false) } }; Hairline(58.dp); Item(stringResource(R.string.change_the_pin), icon = R.drawable.ic_key, onClick = { prove = { fresh = true } }) } } }
        if (p.lock) item("after") { Column { Label(stringResource(R.string.lock_after_leaving_the_app)); Segments(listOf(0, 60, 300), p.lockAfterSeconds, { when (it) { 0 -> stringResource(R.string.at_once); 60 -> stringResource(R.string.n1_minute); else -> stringResource(R.string.n5_minutes) } }) { s -> vm.set { it.copy(lockAfterSeconds = s) } } } }
        item("show") { Column { SectionTitle(stringResource(R.string.what_others_can_see), Modifier.padding(bottom = 10.dp)); Group { SwitchItem(stringResource(R.string.block_screenshots), stringResource(R.string.also_hides_the_app_in_the_recent_apps_list), R.drawable.ic_eye_off, p.blockScreenshots) { on -> vm.set { it.copy(blockScreenshots = on) } }; Hairline(58.dp)
            SwitchItem(stringResource(R.string.details_in_notifications), stringResource(R.string.off_a_reminder_only_says_that_something_is_d), R.drawable.ic_bell, p.notifyDetails) { on -> vm.set { it.copy(notifyDetails = on) } }; Hairline(58.dp); SwitchItem(stringResource(R.string.details_on_widgets), stringResource(R.string.off_widgets_show_times_and_counts_no_names), R.drawable.ic_layout_grid, p.widgetDetails) { on -> vm.set { it.copy(widgetDetails = on) } } } } }
        item("how") { Note(stringResource(R.string.records_are_encrypted_with_a_key_held_by_thi), icon = R.drawable.ic_shield_half) }
        item("erase") { Column { SectionTitle(stringResource(R.string.delete), Modifier.padding(bottom = 10.dp)); Group { Item(stringResource(R.string.delete_everything), sub = stringResource(R.string.destroys_the_key_then_all_records_and_settin), icon = R.drawable.ic_trash, tint = cs.error, onClick = { if (p.lock) prove = { erase = 1 } else erase = 1 }) } } }
    }
    if (erase == 1) Ask(stringResource(R.string.delete_everything_fe0b), stringResource(R.string.all_people_records_pages_and_reminders_on_th), stringResource(R.string.continue_2e02), true, { if (erase == 1) erase = 0 }) { erase = 2 }
    if (erase == 2) { var word by remember { mutableStateOf("") }; val need = stringResource(R.string.delete_d6f5); Sheet(stringResource(R.string.this_cannot_be_undone), { erase = 0 }) { Text(stringResource(R.string.type_to_confirm, need), style = ty.bodyLarge); Field(word, { word = it }, need, Modifier.padding(vertical = 14.dp)); PrimaryButton(stringResource(R.string.delete_everything), Modifier.fillMaxWidth(), R.drawable.ic_trash, word.trim().equals(need, true), danger = true) { vm.erase() } } }
}
/** Asks for the present PIN before the lock is weakened. */
@Composable private fun ProvePin(vm: SettingsVm, back: () -> Unit, ok: () -> Unit) { var pin by remember { mutableStateOf("") }; var wrong by remember { mutableIntStateOf(0) }; var note by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope(); val res = LocalResources.current; var busy by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) { PinScreen(stringResource(R.string.enter_your_pin), note, pin, wrong, enabled = !busy) { pin = it; if (it.length == PIN_LENGTH) { busy = true; scope.launch { when (val r = vm.lock.check(it)) { PinCheck.Ok -> ok(); is PinCheck.Wrong -> { wrong++; note = res.getQuantityString(R.plurals.wrong_pin_tries_left, r.left, r.left) }; is PinCheck.Wait -> { wrong++; note = res.getQuantityString(R.plurals.wait_seconds, r.seconds, r.seconds) } }; pin = ""; busy = false } } }; RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), Modifier.padding(8.dp), onClick = back) } }

@Composable
fun SettingsScreen(vm: SettingsVm = hiltViewModel()) {
    val p = vm.prefs.collectAsStateWithLifecycle().value ?: return; val nav = LocalNav.current; val c = LocalContext.current
    val used by produceState<Long?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { fun size(f: File): Long = f.listFiles()?.sumOf { if (it.isDirectory) size(it) else it.length() } ?: 0
        size(c.dataDir) } }
    Screen(stringResource(R.string.settings), nav::back) {
        item("look") { Column { SectionTitle(stringResource(R.string.appearance), Modifier.padding(bottom = 10.dp)); Segments(ThemeMode.entries, p.theme, { when (it) { ThemeMode.SYSTEM -> stringResource(R.string.as_the_phone); ThemeMode.LIGHT -> stringResource(R.string.light); ThemeMode.DARK -> stringResource(R.string.dark) } }) { t -> vm.set { it.copy(theme = t) } }
            Group(Modifier.padding(top = 12.dp)) { SwitchItem(stringResource(R.string.colours_from_the_wallpaper), icon = R.drawable.ic_palette, on = p.dynamicColor) { on -> vm.set { it.copy(dynamicColor = on) } }; Hairline(58.dp); SwitchItem(stringResource(R.string.larger_controls), stringResource(R.string.bigger_buttons_and_rows_for_steady_tapping), R.drawable.ic_hand, p.largeControls) { on -> vm.set { it.copy(largeControls = on) } } } } }
        item("ai") { Group { Item(stringResource(R.string.the_ai), sub = stringResource(R.string.reads_documents_answers_questions_and_writes), icon = R.drawable.ic_spark, onClick = { nav.go(AiSetup) }) } }
        item("read") { Column { SectionTitle(stringResource(R.string.scanning), Modifier.padding(bottom = 10.dp)); Group { SwitchItem(stringResource(R.string.read_hindi_print), stringResource(R.string.scans_with_hindi_text_are_read_a_second_time), R.drawable.ic_language, p.readHindi) { on -> vm.set { it.copy(readHindi = on) } } } } }
        item("money") { Picker(stringResource(R.string.currency_for_new_expenses), listOf("INR", "USD", "EUR", "GBP", "AED", "SGD"), p.currency, { java.util.Currency.getInstance(it).let { x -> "${x.currencyCode} · ${x.displayName}" } }) { x -> if (x != null) vm.set { it.copy(currency = x) } } }
        item("app") { Column { SectionTitle(stringResource(R.string.app), Modifier.padding(bottom = 10.dp)); Group { Item(stringResource(R.string.notifications), sub = stringResource(R.string.sounds_and_channels_are_set_in_android), icon = R.drawable.ic_bell, onClick = { c.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, c.packageName)) }); Hairline(58.dp)
            Item(stringResource(R.string.updates), sub = stringResource(R.string.version, BuildConfig.VERSION_NAME), icon = R.drawable.ic_refresh, onClick = { nav.go(Update) }); Hairline(58.dp); Item(stringResource(R.string.storage_used), sub = used?.let { Format.size(it) } ?: stringResource(R.string.counting), icon = R.drawable.ic_database); Hairline(58.dp); Item(stringResource(R.string.open_source_licences), icon = R.drawable.ic_file, onClick = { nav.go(Licences) }) } } }
    }
}

@Composable
fun UpdateScreen(vm: SettingsVm = hiltViewModel()) {
    val s by vm.update.collectAsStateWithLifecycle(); val p = vm.prefs.collectAsStateWithLifecycle().value ?: return; val nav = LocalNav.current; val c = LocalContext.current; LaunchedEffect(Unit) { if (s is UpdateState.Idle || s is UpdateState.Failed) vm.check() }
    var allowed by remember { mutableStateOf(vm.mayInstall()) }; var asked by rememberSaveable { mutableStateOf(false) }
    // Back from Android's permission page: the install that was asked for goes on by itself.
    LifecycleResumeEffect(Unit) { allowed = vm.mayInstall(); if (asked) { asked = false; if (allowed) vm.install() }; onPauseOrDispose { } }
    fun install() { if (vm.mayInstall()) vm.install() else { asked = true; vm.lock.expectReturn = true; c.startActivity(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))) } }
    Screen(stringResource(R.string.updates), nav::back, sub = stringResource(R.string.installed, BuildConfig.VERSION_NAME)) {
        item("state") { Panel(color = if (s is UpdateState.Available || s is UpdateState.Ready) cs.primaryContainer else cs.surfaceContainer) { when (val u = s) {
            UpdateState.Idle, UpdateState.Checking -> { Text(stringResource(R.string.looking_for_a_new_version), style = ty.titleLarge); LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp)) }
            UpdateState.Current -> { Row(verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_circle_check, tint = cs.primary, size = 30.dp); Text(stringResource(R.string.you_have_the_newest_version), Modifier.padding(start = 14.dp), style = ty.titleLarge) }; SoftButton(stringResource(R.string.check_again), Modifier.fillMaxWidth().padding(top = 16.dp), R.drawable.ic_refresh) { vm.check() } }
            is UpdateState.Available -> { Text(stringResource(R.string.version, u.version), style = ty.headlineSmall); Text(plain(u.notes), Modifier.padding(vertical = 12.dp), style = ty.bodyMedium); PrimaryButton(stringResource(R.string.download_758a, Format.size(u.bytes)), Modifier.fillMaxWidth(), R.drawable.ic_download) { vm.fetch() }; SoftButton(stringResource(R.string.skip_this_version), Modifier.fillMaxWidth().padding(top = 8.dp)) { vm.skip(u.version); nav.back() } }
            is UpdateState.Loading -> { Text(stringResource(R.string.downloading, u.version), style = ty.titleLarge); LinearProgressIndicator({ u.progress }, Modifier.fillMaxWidth().padding(top = 16.dp)) }
            is UpdateState.Ready -> { Text(stringResource(R.string.version_is_ready, u.version), style = ty.headlineSmall); if (u.notes.isNotBlank()) Text(plain(u.notes), Modifier.padding(top = 12.dp), style = ty.bodyMedium); if (!allowed) Text(stringResource(R.string.android_asks_once_whether_healthvault_may_in), Modifier.padding(top = 12.dp), style = ty.bodyMedium); PrimaryButton(stringResource(R.string.install), Modifier.fillMaxWidth().padding(top = 16.dp), R.drawable.ic_check) { install() } }
            is UpdateState.Installing -> { Text(stringResource(R.string.installing, u.version), style = ty.titleLarge); Text(stringResource(R.string.healthvault_closes_and_is_then_up_to_date_yo), Modifier.padding(top = 8.dp), style = ty.bodyMedium); LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp)) }
            is UpdateState.Failed -> { Text(if (u.offline) stringResource(R.string.no_connection) else stringResource(R.string.the_update_could_not_be_checked), style = ty.titleLarge); SoftButton(stringResource(R.string.try_again), Modifier.fillMaxWidth().padding(top = 16.dp), R.drawable.ic_refresh) { vm.check() } }
        } } }
        item("auto") { Group { SwitchItem(stringResource(R.string.update_by_itself), stringResource(R.string.looks_once_a_day_and_downloads_on_wi_fi), R.drawable.ic_refresh, p.autoUpdate) { vm.autoUpdate(c, it) } } }
        item("n") { Note(stringResource(R.string.updates_come_from_the_projects_public_page_o)) }
    }
}
private fun plain(md: String) = md.lines().joinToString("\n") { it.replace(Regex("^#+\\s*"), "").replace(Regex("^[-*]\\s+"), "•  ").replace("**", "").replace("`", "") }.trim().take(1600)

@HiltViewModel
class HelpVm @Inject constructor(private val sample: io.github.arnavdugad.healthvault.demo.SampleFamily, people: io.github.arnavdugad.healthvault.data.repo.People, messages: Messages) : Vm(messages) { val audience = people.audience; fun removeSample() = act { sample.remove(); messages.say { it.getString(R.string.the_invented_family_is_gone) } } }

@Composable
fun HelpScreen(vm: HelpVm = hiltViewModel()) {
    val who = vm.audience.collectAsStateWithLifecycle().value; val nav = LocalNav.current; val c = LocalContext.current
    Screen(stringResource(R.string.help_and_privacy), nav::back) {
        if (who?.everyone.orEmpty().any { it.id.startsWith(io.github.arnavdugad.healthvault.demo.SampleFamily.PREFIX) }) item("sample") { Panel(color = cs.primaryContainer) { Text(stringResource(R.string.you_are_looking_at_an_invented_family), style = ty.titleLarge); Text(stringResource(R.string.remove_it_before_you_add_your_own_records), Modifier.padding(top = 4.dp), style = ty.bodyMedium); PrimaryButton(stringResource(R.string.remove_the_invented_family), Modifier.fillMaxWidth().padding(top = 14.dp), R.drawable.ic_trash) { vm.removeSample() } } }
        item("private") { Column { SectionTitle(stringResource(R.string.your_privacy), Modifier.padding(bottom = 10.dp)); Group { listOf(Triple(R.drawable.ic_device, stringResource(R.string.records_stay_on_this_phone), stringResource(R.string.they_are_encrypted_and_never_uploaded_there)), Triple(R.drawable.ic_cpu, stringResource(R.string.reading_happens_here), stringResource(R.string.text_recognition_and_answers_run_on_the_phon)), Triple(R.drawable.ic_mic, stringResource(R.string.the_microphone_is_only_for_talking), stringResource(R.string.it_listens_only_while_the_screen_says_so_you)), Triple(R.drawable.ic_eye_off, stringResource(R.string.nobody_watches), stringResource(R.string.no_ads_no_analytics_no_crash_reports)),
            Triple(R.drawable.ic_external, stringResource(R.string.what_uses_the_internet), stringResource(R.string.only_two_things_looking_for_updates_on_githu)), Triple(R.drawable.ic_phones, stringResource(R.string.a_sync_goes_from_phone_to_phone), stringResource(R.string.it_stays_inside_your_own_wi_fi_is_encrypted)), Triple(R.drawable.ic_share, stringResource(R.string.what_you_share_is_yours_to_judge), stringResource(R.string.files_you_share_or_print_leave_the_encryptio))).forEachIndexed { i, (icon, t, d) -> if (i > 0) Hairline(58.dp); Item(t, sub = d, icon = icon) } } } }
        item("faq") { Column { SectionTitle(stringResource(R.string.questions), Modifier.padding(bottom = 10.dp)); Group { listOf(
            stringResource(R.string.how_do_i_add_a_report) to stringResource(R.string.tap_the_round_scan_button_or_share_a_pdf_fro),
            stringResource(R.string.why_must_i_confirm_results) to stringResource(R.string.reading_print_can_go_wrong_only_values_you_c),
            stringResource(R.string.where_do_the_ranges_come_from) to stringResource(R.string.from_the_report_itself_laboratories_differ_s),
            stringResource(R.string.what_does_above_the_range_mean) to stringResource(R.string.only_that_the_number_is_higher_than_the_rang),
            stringResource(R.string.i_forgot_the_pin) to stringResource(R.string.the_pin_cannot_be_recovered_you_can_delete_t),
            stringResource(R.string.how_do_two_phones_share_the_family) to stringResource(R.string.connect_both_to_the_same_wi_fi_open_more_syn),
            stringResource(R.string.how_do_i_move_to_a_new_phone) to stringResource(R.string.make_a_backup_copy_the_file_to_the_new_phone),
            stringResource(R.string.reminders_come_late_or_not_at_all) to stringResource(R.string.allow_notifications_and_exact_alarms_and_tak)).forEachIndexed { i, (q, a) -> if (i > 0) Hairline(); Question(q, a) } } } }
        item("care") { Note(stringResource(R.string.healthvault_keeps_records_it_is_not_a_medica), icon = R.drawable.ic_stethoscope, warm = true) }
        item("links") { Group { Item(stringResource(R.string.source_code_and_problems), sub = "github.com/${BuildConfig.UPDATE_REPO}", icon = R.drawable.ic_external, onClick = { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.UPDATE_REPO}"))) } }); Hairline(58.dp); Item(stringResource(R.string.open_source_licences), icon = R.drawable.ic_file, onClick = { nav.go(Licences) }) } }
    }
}
@Composable private fun Question(q: String, a: String) { var open by rememberSaveable(q) { mutableStateOf(false) }; Column(Modifier.animateContentSize(Motion.soft())) { Item(q, trailing = { Icon(if (open) R.drawable.ic_minus else R.drawable.ic_plus, tint = cs.primary, size = 20.dp) }, onClick = { open = !open }); if (open) Text(a, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp), cs.onSurfaceVariant, style = ty.bodyMedium) } }

private val parts = listOf("AndroidX, Jetpack Compose, Room, CameraX, WorkManager, Glance" to "Apache 2.0 · The Android Open Source Project", "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache 2.0 · JetBrains", "Dagger and Hilt" to "Apache 2.0 · Google", "SQLCipher for Android" to "BSD style · Zetetic LLC", "ML Kit text recognition" to "ML Kit Terms of Service · Google", "LiteRT-LM" to "Apache 2.0 · Google", "Gemma 4 (downloaded only when you ask for it)" to "Apache 2.0 · Google DeepMind", "ZXing core" to "Apache 2.0 · ZXing authors", "Tabler Icons" to "MIT · Paweł Kuna", "Anek Latin" to "SIL Open Font License 1.1 · Ek Type")
@Composable
fun LicencesScreen() { val nav = LocalNav.current; val c = LocalContext.current; var open by remember { mutableStateOf<String?>(null) }; val files = remember { c.assets.list("")!!.filter { it.endsWith(".txt") }.sorted() }
    Screen(stringResource(R.string.open_source_licences), nav::back, sub = stringResource(R.string.healthvault_is_built_with_these)) { item { Group { parts.forEachIndexed { i, (n, l) -> if (i > 0) Hairline(); Item(n, sub = l) } } }; item { Column { SectionTitle(stringResource(R.string.licence_texts), Modifier.padding(bottom = 10.dp)); Group { files.forEachIndexed { i, f -> if (i > 0) Hairline(); Item(f.removeSuffix(".txt").replace('-', ' '), onClick = { open = f }) } } } } }
    open?.let { f -> Sheet(f.removeSuffix(".txt").replace('-', ' '), { open = null }) { Text(remember(f) { c.assets.open(f).bufferedReader().readText().trimStart('\uFEFF') }, style = ty.bodySmall) } } }
