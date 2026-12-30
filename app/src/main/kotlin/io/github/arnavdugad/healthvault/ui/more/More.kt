package io.github.arnavdugad.healthvault.ui.more

import io.github.arnavdugad.healthvault.ai.ModelState
import io.github.arnavdugad.healthvault.ai.LocalAi
import androidx.compose.ui.res.stringResource
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.update.UpdateState
import io.github.arnavdugad.healthvault.update.Updater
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
import io.github.arnavdugad.healthvault.ui.theme.meaning
import javax.inject.Inject

@HiltViewModel
class MoreVm @Inject constructor(settings: Settings, private val lock: AppLock, updater: Updater, ai: LocalAi, messages: Messages) : Vm(messages) { val prefs = settings.state; val update = updater.state; val model = ai.state; fun lockNow() = lock.lockNow() }

private class Door(val label: Int, val icon: Int, val to: Any)
private val care = listOf(Door(R.string.medicines, R.drawable.ic_pill, Medicines), Door(R.string.visits, R.drawable.ic_calendar, Visits), Door(R.string.vaccines, R.drawable.ic_vaccine, Vaccines), Door(R.string.doctors, R.drawable.ic_stethoscope, Doctors), Door(R.string.timeline, R.drawable.ic_history, Timeline()), Door(R.string.emergency_card, R.drawable.ic_emergency, Emergency()))
private val papers = listOf(Door(R.string.expenses, R.drawable.ic_wallet, Expenses), Door(R.string.insurance, R.drawable.ic_umbrella, Insurance), Door(R.string.pdf_for_a_doctor, R.drawable.ic_file_pdf, Summary()), Door(R.string.ask, R.drawable.ic_message, AskAi()))

@Composable
fun MoreScreen(vm: MoreVm = hiltViewModel()) {
    val nav = LocalNav.current; val c = LocalContext.current; val p = vm.prefs.collectAsStateWithLifecycle().value ?: return; val up by vm.update.collectAsStateWithLifecycle(); val model by vm.model.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.more), actions = { if (p.lock) RoundButton(R.drawable.ic_lock, stringResource(R.string.lock_now), onClick = vm::lockNow); RoundButton(R.drawable.ic_search, stringResource(R.string.search)) { nav.go(SearchAll) } }) {
        val news = when (val u = up) { is UpdateState.Available -> u.version; is UpdateState.Ready -> u.version; else -> null }
        if (news != null) item("up") { Panel(color = cs.primaryContainer, onClick = { nav.go(Update) }) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(R.drawable.ic_refresh, tint = cs.onPrimaryContainer); Text(stringResource(R.string.version_is_ready, news), Modifier.weight(1f).padding(start = 14.dp), cs.onPrimaryContainer, style = ty.titleMedium); Icon(R.drawable.ic_chevron_right, tint = cs.onPrimaryContainer) } } }
        item("care") { Doors(care, nav) }
        item("papers") { Column { SectionTitle(stringResource(R.string.papers_and_money), Modifier.padding(bottom = 10.dp)); Doors(papers, nav) } }
        item("vault") { Column { SectionTitle(stringResource(R.string.the_vault), Modifier.padding(bottom = 10.dp)); Group {
            Item(stringResource(R.string.the_ai), sub = when (val m = model) { is ModelState.Ready -> if (p.aiEnabled) stringResource(R.string.reads_documents_answers_questions_and_writes) else stringResource(R.string.switched_off); is ModelState.Loading -> stringResource(R.string.downloading_0e58, "${m.bytes * 100 / m.brain.bytes}"); is ModelState.Checking -> stringResource(R.string.checking_the_download); else -> stringResource(R.string.not_set_up) }, icon = R.drawable.ic_spark, onClick = { nav.go(AiSetup) }); Hairline(58.dp)
            Item(stringResource(R.string.backup), sub = if (p.lastBackup == 0L) stringResource(R.string.no_backup_yet) else stringResource(R.string.last_backup, Format.dateTime(c, p.lastBackup)), subColor = if (p.lastBackup == 0L) meaning.above else cs.onSurfaceVariant, icon = R.drawable.ic_shield_lock, onClick = { nav.go(BackupRestore) }); Hairline(58.dp)
            Item(stringResource(R.string.sync_with_another_phone), sub = if (p.lastSync == 0L) stringResource(R.string.over_your_own_wi_fi_without_a_server) else stringResource(R.string.last_synced, Format.dateTime(c, p.lastSync)), icon = R.drawable.ic_phones, onClick = { nav.go(Syncing) }); Hairline(58.dp)
            Item(stringResource(R.string.security), sub = if (p.lock) stringResource(R.string.app_lock_is_on) else stringResource(R.string.app_lock_is_off), subColor = if (p.lock) cs.onSurfaceVariant else meaning.above, icon = R.drawable.ic_lock, onClick = { nav.go(SecuritySettings) }); Hairline(58.dp)
            Item(stringResource(R.string.settings), icon = R.drawable.ic_settings, onClick = { nav.go(AppSettings) }); Hairline(58.dp); Item(stringResource(R.string.help_and_privacy), icon = R.drawable.ic_help, onClick = { nav.go(Help) }) } } }
    }
}
@Composable private fun Doors(l: List<Door>, nav: Nav) { val wide = windowSize.width >= 720.dp; val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f; val n = if (wide) 3 else if (big) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { l.chunked(n).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { r.forEach { d -> Panel(Modifier.weight(1f), onClick = { nav.go(d.to) }, padding = PaddingValues(16.dp)) { Icon(d.icon, tint = cs.primary, size = 26.dp); Text(text(d.label), Modifier.padding(top = 14.dp), style = ty.titleMedium) } }; repeat(n - r.size) { Spacer(Modifier.weight(1f)) } } } } }
