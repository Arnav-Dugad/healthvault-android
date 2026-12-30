package io.github.arnavdugad.healthvault.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.arnavdugad.healthvault.MainActivity
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.CareDao
import io.github.arnavdugad.healthvault.data.repo.People
import io.github.arnavdugad.healthvault.data.repo.dosesOn
import io.github.arnavdugad.healthvault.ui.Format
import io.github.arnavdugad.healthvault.ui.theme.Dark
import io.github.arnavdugad.healthvault.ui.theme.Light
import java.time.LocalDate
import java.time.LocalDateTime

@EntryPoint @InstallIn(SingletonComponent::class)
interface WidgetParts { fun settings(): Settings; fun people(): People; fun care(): CareDao }

private val colors: ColorProviders = ColorProviders(light = Light, dark = Dark)
private fun open(c: Context, route: String) = actionStartActivity(Intent(Intent.ACTION_VIEW, Uri.parse("healthvault://open/$route"), c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

private data class Slot(val time: String, val name: String?, val count: Int)
private data class Day(val left: Int, val taken: Int, val rows: List<Slot>, val visit: String?)

/** Shows how much is left of the day. Names appear only when that was switched on, and never for a person with their own PIN. */
class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(120.dp, 60.dp), DpSize(180.dp, 110.dp), DpSize(270.dp, 110.dp)))
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val day = runCatching { load(context) }.getOrDefault(Day(0, 0, emptyList(), null))
        provideContent { GlanceTheme(colors) { Content(day) } }
    }
    private suspend fun load(c: Context): Day {
        val p = EntryPointAccessors.fromApplication(c, WidgetParts::class.java); val show = p.settings().now().widgetDetails; val now = LocalDateTime.now(); val today = LocalDate.now()
        val who = p.people().unlockedList().map { it.id }.toSet()
        val all = dosesOn(today, p.care().active().filter { it.profileId in who }, p.care().doseList(today.toEpochDay(), today.toEpochDay()), now)
        val open = all.filter { it.state == null }
        val visit = p.care().planned(System.currentTimeMillis()).firstOrNull { it.profileId in who && Format.zoned(it.at).toLocalDate() == today }
        return Day(open.size, all.count { it.state == io.github.arnavdugad.healthvault.data.db.DoseState.TAKEN }, open.groupBy { it.minute }.entries.take(3).map { (m, l) -> Slot(Format.time(c, m), if (show) l.joinToString(", ") { it.medication.name } else null, l.size) },
            visit?.let { Format.time(c, Format.zoned(it.at).toLocalTime()) + if (show) " · " + it.title else "" })
    }

    @Composable private fun Content(d: Day) {
        val c = LocalContext.current; val size = LocalSize.current; val soft = TextStyle(GlanceTheme.colors.onSurfaceVariant, 13.sp); val strong = TextStyle(GlanceTheme.colors.onSurface, 15.sp, FontWeight.Medium)
        Column(GlanceModifier.fillMaxSize().background(GlanceTheme.colors.surfaceVariant).cornerRadius(24.dp).padding(16.dp).clickable(open(c, "medicines")), verticalAlignment = Alignment.CenterVertically) {
            Text(if (d.left > 0) c.resources.getQuantityString(R.plurals.doses_left_today, d.left, d.left) else if (d.taken > 0) c.getString(R.string.all_doses_done_today) else c.getString(R.string.nothing_due_today), style = TextStyle(GlanceTheme.colors.onSurface, 17.sp, FontWeight.Bold))
            if (size.height >= 100.dp) {
                d.rows.forEach { r -> Row(GlanceModifier.padding(top = 5.dp)) { Text(r.time, style = strong.copy(color = GlanceTheme.colors.primary)); Spacer(GlanceModifier.width(10.dp)); Text(r.name ?: c.resources.getQuantityString(R.plurals.medicines_0435, r.count, r.count), style = strong, maxLines = 1) } }
                if (d.visit != null) Row(GlanceModifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { Image(ImageProvider(R.drawable.ic_calendar), null, GlanceModifier.size(16.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary)); Spacer(GlanceModifier.width(8.dp)); Text(d.visit, style = soft, maxLines = 1) }
            } else d.rows.firstOrNull()?.let { Text(c.getString(R.string.next_at, it.time), style = soft) }
        }
    }
    companion object { suspend fun refresh(c: Context) { runCatching { TodayWidget().updateAll(c) } } }
}
class TodayWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = TodayWidget() }

/** Three ways in, and nothing about anybody. */
class QuickWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent { GlanceTheme(colors) {
        val c = LocalContext.current
        Row(GlanceModifier.fillMaxSize().background(GlanceTheme.colors.surfaceVariant).cornerRadius(28.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun Cell(route: String, icon: Int, label: String, main: Boolean, m: GlanceModifier) = Box(m.fillMaxHeight().cornerRadius(20.dp).then(if (main) GlanceModifier.background(GlanceTheme.colors.primary) else GlanceModifier).clickable(open(c, route)).semantics { contentDescription = label }, Alignment.Center) { Image(ImageProvider(icon), null, GlanceModifier.size(26.dp), colorFilter = ColorFilter.tint(if (main) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSurface)) }
            Cell("scan", R.drawable.ic_scan, c.getString(R.string.scan_a_document), true, GlanceModifier.defaultWeight()); Spacer(GlanceModifier.width(6.dp))
            Cell("search", R.drawable.ic_search, c.getString(R.string.search_records), false, GlanceModifier.defaultWeight()); Cell("emergency", R.drawable.ic_emergency, c.getString(R.string.emergency_card), false, GlanceModifier.defaultWeight())
        }
    } }
}
class QuickWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = QuickWidget() }
