package io.github.arnavdugad.healthvault.ui.onboarding

import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.Sex
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.Consent
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.data.repo.People
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.security.Biometric
import io.github.arnavdugad.healthvault.ui.Messages
import io.github.arnavdugad.healthvault.ui.Vm
import io.github.arnavdugad.healthvault.ui.backup.RestoreSheet
import io.github.arnavdugad.healthvault.ui.components.*
import io.github.arnavdugad.healthvault.ui.lock.NewPin
import io.github.arnavdugad.healthvault.ui.res
import io.github.arnavdugad.healthvault.ui.sync.SyncScreen
import io.github.arnavdugad.healthvault.ui.text
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning
import javax.inject.Inject

@HiltViewModel
class OnboardingVm @Inject constructor(private val settings: Settings, private val lock: AppLock, private val people: People, private val sample: io.github.arnavdugad.healthvault.demo.SampleFamily, messages: Messages) : Vm(messages) {
    val loading = kotlinx.coroutines.flow.MutableStateFlow<Float?>(null)
    fun lookAround() = act { if (loading.value != null) return@act; loading.value = 0f; try { sample.load { loading.value = it }; finish(null) } finally { loading.value = null } }
    val prefs = settings.state; val audience = people.audience
    fun setPin(pin: String, biometric: Boolean) = act { lock.setPin(pin); settings.update { it.copy(biometric = biometric) }; lock.unlock() }
    fun removePin() = act { lock.removeLock() }
    fun update(c: (io.github.arnavdugad.healthvault.data.Prefs) -> io.github.arnavdugad.healthvault.data.Prefs) = act { settings.update(c) }
    fun finish(p: Profile?) = act { if (p != null) people.save(p); lock.unlock(); settings.update { it.copy(onboarded = true) } }
}

@Composable
fun Onboarding(vm: OnboardingVm = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(0) }; var pin by remember { mutableStateOf(false) }; var restore by remember { mutableStateOf(false) }; var sync by rememberSaveable { mutableStateOf(false) }; val family = vm.audience.collectAsStateWithLifecycle().value?.everyone.orEmpty(); val context = LocalContext.current
    BackHandler(step > 0 || pin) { if (pin) pin = false else step-- }
    if (pin) { NewPin(stringResource(R.string.choose_a_6_digit_pin), { pin = false }) { vm.setPin(it, Biometric.available(context)); pin = false }; return }
    if (sync) { SyncScreen({ sync = false; if (family.isNotEmpty()) step = 1 }); return }
    AnimatedContent(step, transitionSpec = { val d = if (targetState > initialState) 1 else -1; (slideInHorizontally(Motion.soft()) { d * it / 4 } + fadeIn(tween(240))) togetherWith (slideOutHorizontally(Motion.soft()) { -d * it / 4 } + fadeOut(tween(140))) }, label = "step") { s ->
        when (s) { 0 -> Welcome(vm.loading.collectAsStateWithLifecycle().value, { step = 1 }, { sync = true }, { restore = true }) { vm.lookAround() }; 1 -> Privacy(vm, { step = 0 }, { pin = true }) { if (family.isEmpty()) step = 2 else vm.finish(null) }; else -> FirstPerson({ step = 1 }) { vm.finish(it) } }
    }
    if (restore) RestoreSheet({ restore = false }) { vm.finish(null) }
}

@Composable private fun Welcome(loading: Float?, next: () -> Unit, sync: () -> Unit, restore: () -> Unit, look: () -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 560.dp).padding(horizontal = 28.dp)) {
        Papers(Modifier.fillMaxWidth().height(340.dp).clearAndSetSemantics { })
        Text(stringResource(R.string.your_familys_health_records_together_at_last), Modifier.semantics { heading() }, style = ty.displaySmall)
        Text(stringResource(R.string.photograph_or_import_a_report_healthvault_re), Modifier.padding(top = 14.dp), cs.onSurfaceVariant, style = ty.bodyLarge)
        Text(stringResource(R.string.no_account_no_ads_nothing_is_uploaded), Modifier.padding(top = 14.dp, bottom = 20.dp), cs.primary, style = ty.titleMedium)
    }
    Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 28.dp).padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) { if (loading != null) { Text(stringResource(R.string.preparing_an_invented_family), style = ty.titleMedium); androidx.compose.material3.LinearProgressIndicator({ loading }, Modifier.fillMaxWidth().padding(vertical = 18.dp)) } else { PrimaryButton(stringResource(R.string.get_started), Modifier.fillMaxWidth(), onClick = next); SoftButton(stringResource(R.string.my_family_is_on_another_phone), Modifier.padding(top = 10.dp).fillMaxWidth(), R.drawable.ic_phones, onClick = sync); FlowRow(Modifier.padding(top = 4.dp), Arrangement.Center) { TextButton(restore) { Text(stringResource(R.string.i_have_a_backup), style = ty.labelLarge) }; TextButton(look) { Text(stringResource(R.string.look_around_first), style = ty.labelLarge) } } } }
}

private const val KEY = "M54,38.2 a8.3,8.3 0 0,1 4.7,15.1 l4.3,12.4 a2.7,2.7 0 0,1 -2.55,3.6 h-12.9 a2.7,2.7 0 0,1 -2.55,-3.6 l4.3,-12.4 a8.3,8.3 0 0,1 4.7,-15.1 z"

/** Reports drift in from the edges and slip through the keyhole, one after another. */
@Composable private fun Papers(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "papers"); val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "p"); val key = remember { PathParser().parsePathString(KEY).toPath() }
    val teal = cs.primary; val soft = cs.primaryContainer; val paper = cs.surfaceContainer; val ink = cs.outlineVariant; val m = meaning
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height * 0.53f); val r = 88.dp.toPx()
        drawCircle(soft.copy(alpha = 0.45f), r * 1.42f, c); drawCircle(soft, r * 1.12f, c)
        val u = r / 25.5f; translate(c.x - 54 * u, c.y - 54 * u) { scale(u, u, Offset.Zero) { drawPath(key, teal) } }
        drawCircle(teal, r, c, style = Stroke(9.dp.toPx()))
        for (i in 0..3) {
            val q = (p + i / 4f) % 1f; val side = listOf(-1f, 1f, -0.75f, 0.8f)[i]; val from = Offset(c.x + side * size.width * 0.44f, c.y + listOf(-0.42f, -0.30f, 0.34f, 0.40f)[i] * size.height)
            // Rest first, then speed up towards the keyhole.
            val e = ((q - 0.45f) / 0.45f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; val show = (q / 0.12f).coerceIn(0f, 1f) * (1 - ((q - 0.84f) / 0.06f).coerceIn(0f, 1f)); val float = kotlin.math.sin((q * 9 + i) * 1.4f) * 5.dp.toPx() * (1 - e)
            val at = Offset(from.x + (c.x - from.x) * e, from.y + (c.y - from.y) * e + float); val s = 1f - 0.86f * e; val w = 74.dp.toPx() * s; val h = 96.dp.toPx() * s
            rotate((side * 13f) * (1 - e), at) {
                val o = Offset(at.x - w / 2, at.y - h / 2); drawRoundRect(teal.copy(alpha = 0.10f * show), o + Offset(0f, 5.dp.toPx() * s), Size(w, h), CornerRadius(11.dp.toPx() * s)); drawRoundRect(paper.copy(alpha = show), o, Size(w, h), CornerRadius(11.dp.toPx() * s)); drawRoundRect(ink.copy(alpha = show), o, Size(w, h), CornerRadius(11.dp.toPx() * s), style = Stroke(1.dp.toPx()))
                fun line(y: Float, a: Float, b: Float, col: androidx.compose.ui.graphics.Color, t: Float = 4f) = drawLine(col.copy(alpha = col.alpha * show), Offset(o.x + w * a, o.y + h * y), Offset(o.x + w * b, o.y + h * y), t.dp.toPx() * s, StrokeCap.Round)
                line(0.16f, 0.16f, 0.62f, teal, 5f)
                for (k in 0..2) { val y = 0.36f + k * 0.2f; line(y, 0.16f, 0.84f, ink); line(y, 0.34f, 0.64f, m.within.copy(alpha = 0.45f)); val x = listOf(0.5f, 0.74f, 0.42f)[(k + i) % 3]; drawCircle((if (x > 0.7f) m.above else teal).copy(alpha = show), 4.2.dp.toPx() * s, Offset(o.x + w * x, o.y + h * y)) }
            }
        }
    }
}

@Composable private fun Step(title: String, sub: String, back: () -> Unit, button: String, enabled: Boolean, next: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
    Row(Modifier.fillMaxWidth().padding(8.dp)) { RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = back) }
    Column(Modifier.weight(1f).widthIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(14.dp)) { Text(title, Modifier.semantics { heading() }, style = ty.headlineLarge); Text(sub, style = ty.bodyMedium, color = cs.onSurfaceVariant); content(); Spacer(Modifier.height(12.dp)) }
    PrimaryButton(button, Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), enabled = enabled, onClick = next)
}

@Composable private fun Privacy(vm: OnboardingVm, back: () -> Unit, pin: () -> Unit, next: () -> Unit) {
    val p = vm.prefs.collectAsStateWithLifecycle().value ?: return
    Step(stringResource(R.string.private_from_the_first_page), stringResource(R.string.records_are_encrypted_with_a_key_that_never), back, stringResource(R.string.continue_2e02), true, next) {
        Group {
            SwitchItem(stringResource(R.string.lock_the_app), stringResource(R.string.asks_for_a_pin_or_your_fingerprint_or_face), R.drawable.ic_shield_lock, p.lock) { if (it) pin() else vm.removePin() }; Hairline(58.dp)
            SwitchItem(stringResource(R.string.hide_the_screen_from_screenshots), stringResource(R.string.also_hides_it_in_the_list_of_recent_apps), R.drawable.ic_eye_off, p.blockScreenshots) { v -> vm.update { it.copy(blockScreenshots = v) } }; Hairline(58.dp)
            SwitchItem(stringResource(R.string.show_names_in_notifications), stringResource(R.string.off_a_reminder_only_says_that_a_medicine_is), R.drawable.ic_bell, p.notifyDetails) { v -> vm.update { it.copy(notifyDetails = v) } }; Hairline(58.dp)
            SwitchItem(stringResource(R.string.look_for_app_updates), stringResource(R.string.asks_github_once_a_day_sends_nothing_about_y), R.drawable.ic_refresh, p.autoUpdate) { v -> vm.update { it.copy(autoUpdate = v) } }
        }
        Note(stringResource(R.string.if_you_lose_this_phone_the_records_on_it_are), icon = R.drawable.ic_database)
        Note(stringResource(R.string.healthvault_keeps_records_in_order_it_does_n), icon = R.drawable.ic_stethoscope)
    }
}

@Composable private fun FirstPerson(back: () -> Unit, done: (Profile?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }; var birth by rememberSaveable { mutableStateOf<Long?>(null) }; var sex by rememberSaveable { mutableStateOf<Sex?>(null) }; var me by rememberSaveable { mutableStateOf(true) }
    Step(stringResource(R.string.who_comes_first), stringResource(R.string.start_with_yourself_or_anyone_you_look_after), back, stringResource(R.string.open_my_vault), name.isNotBlank(), { done(Profile(name = name.trim(), relation = if (me) Relation.SELF else Relation.OTHER, birthDay = birth, sex = sex, consent = if (me) Consent.SELF else Consent.NOT_RECORDED, consentAt = if (me) System.currentTimeMillis() else null)) }) {
        Segments(listOf(true, false), me, { if (it) stringResource(R.string.myself) else stringResource(R.string.someone_else) }) { me = it }
        Field(name, { name = it }, stringResource(R.string.name), max = 60, options = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words))
        DateField(stringResource(R.string.date_of_birth), birth, { birth = it }, future = false)
        Label(stringResource(R.string.sex_used_only_to_pick_the_right_column_of_a)); ChoiceFlow { Sex.entries.forEach { s -> Choice(text(s.res), sex == s) { sex = if (sex == s) null else s } } }
    }
}
