package io.github.arnavdugad.healthvault.ui

import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.ThemeMode
import io.github.arnavdugad.healthvault.data.repo.Documents
import io.github.arnavdugad.healthvault.data.repo.Imported
import io.github.arnavdugad.healthvault.data.repo.People
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.ui.assistant.AskScreen
import io.github.arnavdugad.healthvault.ui.assistant.SetupScreen
import io.github.arnavdugad.healthvault.ui.body.BodyScreen
import io.github.arnavdugad.healthvault.ui.backup.BackupScreen
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.emergency.EmergencyScreen
import io.github.arnavdugad.healthvault.ui.family.FamilyScreen
import io.github.arnavdugad.healthvault.ui.family.PersonEditScreen
import io.github.arnavdugad.healthvault.ui.family.PersonScreen
import io.github.arnavdugad.healthvault.ui.home.HomeScreen
import io.github.arnavdugad.healthvault.ui.labs.*
import io.github.arnavdugad.healthvault.ui.lock.LockScreen
import io.github.arnavdugad.healthvault.ui.meds.*
import io.github.arnavdugad.healthvault.ui.money.*
import io.github.arnavdugad.healthvault.ui.more.MoreScreen
import io.github.arnavdugad.healthvault.ui.onboarding.Onboarding
import io.github.arnavdugad.healthvault.ui.records.*
import io.github.arnavdugad.healthvault.ui.story.*
import io.github.arnavdugad.healthvault.ui.sync.*
import io.github.arnavdugad.healthvault.ui.scan.ScanScreen
import io.github.arnavdugad.healthvault.ui.search.SearchScreen
import io.github.arnavdugad.healthvault.ui.settings.*
import io.github.arnavdugad.healthvault.ui.summary.SummaryScreen
import io.github.arnavdugad.healthvault.ui.theme.HealthVaultTheme
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.timeline.TimelineScreen
import io.github.arnavdugad.healthvault.ui.vaccines.VaccinesScreen
import io.github.arnavdugad.healthvault.ui.visits.*
import javax.inject.Inject

@HiltViewModel
class AppVm @Inject constructor(val settings: Settings, val lock: AppLock, val people: People, val inbound: Inbound, val documents: Documents, val voice: io.github.arnavdugad.healthvault.voice.Voice, messages: Messages) : Vm(messages) {
    val prefs = settings.state
    /** Files another app sent. One goes straight to filing, several wait in the inbox. */
    fun importAll(files: List<android.net.Uri>, one: (String) -> Unit, many: () -> Unit) = act {
        inbound.files.value = emptyList(); var last: String? = null; var added = 0; var same = 0
        for (u in files) when (val r = documents.import(u)) { is Imported.New -> { added++; last = r.id }; is Imported.Duplicate -> { if (r.exact) same++ else { added++; last = r.id } } }
        if (same > 0) messages.say { it.resources.getQuantityString(R.plurals.files_were_already_in_your_records, same, same) }
        if (added == 1 && files.size == 1) one(last!!) else if (added > 0) many()
    }
}

@Composable
fun App(vm: AppVm = hiltViewModel()) {
    val prefs = vm.prefs.collectAsStateWithLifecycle().value ?: return; val locked by vm.lock.locked.collectAsStateWithLifecycle(); val audience by vm.people.audience.collectAsStateWithLifecycle()
    HealthVaultTheme(prefs.theme, prefs.dynamicColor) {
        val dark = when (prefs.theme) { ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
        val window = LocalActivity.current?.window
        LaunchedEffect(dark, window) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
        // Nothing is read aloud behind a lock or from the background.
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { vm.voice.hush() }; LaunchedEffect(locked) { if (locked) vm.voice.hush() }
        CompositionLocalProvider(io.github.arnavdugad.healthvault.ui.assistant.LocalVoice provides vm.voice, LocalPhotos provides { n, w -> vm.documents.image(n, w)?.asImageBitmap() }) {
            Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = cs.background, contentColor = cs.onBackground) {
                val stage = when { audience == null -> 0; !prefs.onboarded -> 1; locked -> 2; else -> 3 }
                AnimatedContent(stage, transitionSpec = { (fadeIn(tween(260)) + scaleIn(tween(320), 0.97f)) togetherWith fadeOut(tween(160)) }, label = "stage") { s ->
                    when (s) { 1 -> Onboarding(); 2 -> LockScreen(); 3 -> Main(vm); else -> Box(Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

private class Tab(val route: Any, val label: Int, val icon: Int, val on: Int)
private val tabs = listOf(Tab(Home, R.string.home, R.drawable.ic_home, R.drawable.ic_home_f), Tab(Records, R.string.records, R.drawable.ic_records, R.drawable.ic_records_f), Tab(Health, R.string.health, R.drawable.ic_health, R.drawable.ic_health), Tab(Family, R.string.family, R.drawable.ic_family, R.drawable.ic_family), Tab(More, R.string.more, R.drawable.ic_more, R.drawable.ic_more))

@Composable
private fun Main(vm: AppVm) {
    val c = rememberNavController(); val nav = remember(c) { Nav(c) }; val context = LocalContext.current; val snack = remember { SnackbarHostState() }
    val entry by c.currentBackStackEntryAsState(); val tab = tabs.firstOrNull { t -> entry?.destination?.hasRoute(t.route::class) == true }
    val wide = windowSize.width >= 720.dp
    LaunchedEffect(Unit) { vm.messages.flow.collect { m -> if (snack.showSnackbar(m.text(context), m.action?.invoke(context), duration = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short) == SnackbarResult.ActionPerformed) m.undo?.invoke() } }
    val route by vm.inbound.route.collectAsStateWithLifecycle(); val files by vm.inbound.files.collectAsStateWithLifecycle()
    LaunchedEffect(route) { val r = route ?: return@LaunchedEffect; vm.inbound.route.value = null; when (r) { "home" -> nav.home(); "medicines" -> nav.go(Medicines); "appointments" -> nav.go(Visits); "update" -> nav.go(Update); "ai" -> nav.go(AiSetup); "ask" -> nav.go(AskAi()); "talk" -> { if (c.currentDestination?.hasRoute(AskAi::class) == true) nav.back(); nav.go(AskAi(talk = true)) }; "sync" -> nav.go(Syncing); "scan" -> nav.go(Scan); "search" -> nav.go(SearchAll); "emergency" -> nav.go(Emergency()) } }
    LaunchedEffect(files) { if (files.isNotEmpty()) vm.importAll(files, { nav.go(Filing(it, true)) }, { nav.tab(Records) }) }
    CompositionLocalProvider(LocalNav provides nav) {
        Row(Modifier.fillMaxSize()) {
            if (wide) AnimatedVisibility(tab != null, enter = expandHorizontally(Motion.soft()) + fadeIn(), exit = shrinkHorizontally(Motion.soft()) + fadeOut()) { Rail(tab, nav) }
            Box(Modifier.weight(1f)) {
                val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                SharedTransitionLayout { CompositionLocalProvider(LocalShared provides this, LocalBarPadding provides if (tab != null && !wide) bar + 152.dp else bar) { Graph(c) } }
                if (!wide) Column(Modifier.align(Alignment.BottomCenter)) {
                    AnimatedVisibility(tab != null, enter = slideInVertically(Motion.soft()) { it } + fadeIn(), exit = slideOutVertically(Motion.quick()) { it } + fadeOut()) { BottomBar(tab, nav) }
                }
                val lift = if (tab != null && !wide) 74.dp else 0.dp
                SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = lift)) { Snackbar(it, shape = RoundedCornerShape(16.dp), containerColor = cs.inverseSurface, contentColor = cs.inverseOnSurface, actionColor = cs.inversePrimary) }
            }
        }
    }
}

@Composable private fun BottomBar(tab: Tab?, nav: Nav) = Column(Modifier.fillMaxWidth()) {
    AnimatedVisibility(tab?.route != More, Modifier.align(Alignment.End).padding(end = 16.dp, bottom = 14.dp), enter = scaleIn(Motion.lively()) + fadeIn(), exit = scaleOut() + fadeOut()) { ScanButton(nav) }
    Column(Modifier.background(cs.surfaceContainer)) {
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(70.dp)) { tabs.forEach { t -> Destination(t, t === tab, nav, Modifier.weight(1f).fillMaxHeight()) } }
    }
}
@Composable private fun Destination(t: Tab, on: Boolean, nav: Nav, modifier: Modifier) {
    val h = LocalHapticFeedback.current; val w by animateFloatAsState(if (on) 1f else 0f, Motion.soft(), label = "tab"); val c by animateColorAsState(if (on) cs.onSurface else cs.onSurfaceVariant, label = "tabColor"); val pill = cs.primaryContainer
    Column(modifier.selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { h.performHapticFeedback(HapticFeedbackType.SegmentTick); if (t.route == Home && !on) nav.home() else nav.tab(t.route) }, Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(58.dp, 32.dp), Alignment.Center) { Box(Modifier.fillMaxSize().graphicsLayer { scaleX = 0.4f + 0.6f * w; alpha = w }.background(pill, CircleShape)); Icon(if (on) t.on else t.icon, tint = if (on) cs.onPrimaryContainer else c) }
        Text(text(t.label), Modifier.padding(top = 3.dp), c, style = ty.labelMedium, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(9.sp, ty.labelMedium.fontSize, 0.5.sp))
    }
}
@Composable private fun ScanButton(nav: Nav, small: Boolean = false) { val src = remember { MutableInteractionSource() }; val label = stringResource(R.string.scan)
    Surface({ nav.go(Scan) }, Modifier.press(src, 0.94f).semantics { contentDescription = label }, shape = RoundedCornerShape(20.dp), color = cs.primary, contentColor = cs.onPrimary, shadowElevation = if (small) 0.dp else 5.dp, interactionSource = src) { Row(Modifier.height(if (small) 56.dp else 60.dp).padding(horizontal = if (small) 16.dp else 20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(R.drawable.ic_scan, size = 25.dp); if (!small) Text(label, style = ty.titleMedium) } } }
@Composable private fun Rail(tab: Tab?, nav: Nav) = Column(Modifier.fillMaxHeight().width(96.dp).background(cs.surfaceContainer).systemBarsPadding().padding(vertical = 16.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    ScanButton(nav, true); Spacer(Modifier.height(18.dp)); tabs.forEach { Destination(it, it === tab, nav, Modifier.fillMaxWidth().height(72.dp)) }
}

private inline fun <reified T : Any> NavGraphBuilder.page(crossinline content: @Composable (T) -> Unit) = composable<T> { e: NavBackStackEntry -> CompositionLocalProvider(LocalScene provides this) { content(e.toRoute<T>()) } }

@Composable private fun Graph(c: androidx.navigation.NavHostController) {
    fun AnimatedContentTransitionScope<NavBackStackEntry>.flat() = tabs.any { initialState.destination.hasRoute(it.route::class) } && tabs.any { targetState.destination.hasRoute(it.route::class) }
    NavHost(c, Home, Modifier.fillMaxSize(),
        enterTransition = { if (flat()) fadeIn(tween(200, 60)) + scaleIn(tween(240, 60), 0.985f) else slideInHorizontally(Motion.soft()) { it / 5 } + fadeIn(tween(220)) }, exitTransition = { if (flat()) fadeOut(tween(90)) else slideOutHorizontally(Motion.soft()) { -it / 10 } + fadeOut(tween(160)) },
        popEnterTransition = { if (flat()) fadeIn(tween(200, 60)) else slideInHorizontally(Motion.soft()) { -it / 10 } + fadeIn(tween(220)) }, popExitTransition = { if (flat()) fadeOut(tween(90)) else slideOutHorizontally(Motion.soft()) { it / 5 } + fadeOut(tween(160)) }) {
        page<Home> { HomeScreen() }; page<Records> { RecordsScreen() }; page<Health> { HealthScreen() }; page<Family> { FamilyScreen() }; page<More> { MoreScreen() }
        page<Scan> { ScanScreen() }; page<Filing> { FilingScreen(it) }; page<Results> { ResultsScreen(it) }; page<Viewer> { ViewerScreen(it) }; page<Report> { ReportScreen(it) }; page<Story> { StoryScreen(it) }
        page<Body> { BodyScreen(it) }; page<Test> { TestScreen(it) }; page<Measures> { MeasuresScreen(it) }; page<Compare> { CompareScreen(it) }; page<Timeline> { TimelineScreen(it) }
        page<Medicines> { MedicinesScreen() }; page<MedicineEdit> { MedicineEditScreen(it) }; page<MedicineView> { MedicineScreen(it) }
        page<Visits> { VisitsScreen() }; page<VisitEdit> { VisitEditScreen(it) }; page<VisitView> { VisitScreen(it) }; page<Doctors> { DoctorsScreen() }; page<Vaccines> { VaccinesScreen() }
        page<Expenses> { ExpensesScreen() }; page<Receipt> { ExpensesScreen(it.document) }; page<Insurance> { InsuranceScreen() }; page<PolicyView> { PolicyScreen(it) }; page<Emergency> { EmergencyScreen(it) }; page<SearchAll> { SearchScreen() }; page<AskAi> { AskScreen(it) }; page<AiSetup> { SetupScreen() }
        page<Summary> { SummaryScreen(it) }; page<BackupRestore> { BackupScreen() }; page<Syncing> { SyncScreen() }; page<SecuritySettings> { SecurityScreen() }; page<AppSettings> { SettingsScreen() }; page<Help> { HelpScreen() }; page<Licences> { LicencesScreen() }; page<Update> { UpdateScreen() }
        page<PersonEdit> { PersonEditScreen(it) }; page<PersonView> { PersonScreen(it) }
    }
}
