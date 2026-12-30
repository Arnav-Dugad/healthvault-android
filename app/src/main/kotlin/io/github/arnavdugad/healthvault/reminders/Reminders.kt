package io.github.arnavdugad.healthvault.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.MainActivity
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.Care
import io.github.arnavdugad.healthvault.data.repo.dosesOn
import io.github.arnavdugad.healthvault.data.repo.running
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One exact alarm is set at a time, for whatever comes next. When it fires, everything due is shown and the next one is
 * set. The plan is always worked out from the database, so a restart, an update or a new time zone cannot make it wrong.
 */
@Singleton
class Reminders @Inject constructor(@ApplicationContext private val context: Context, private val care: CareDao, private val money: MoneyDao, private val profiles: ProfileDao, private val settings: Settings) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notes = NotificationManagerCompat.from(context)

    fun createChannels() {
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(DOSES, context.getString(R.string.medicines), NotificationManager.IMPORTANCE_HIGH).apply { description = context.getString(R.string.when_a_dose_is_due); lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        m.createNotificationChannel(NotificationChannel(VISITS, context.getString(R.string.appointments), NotificationManager.IMPORTANCE_HIGH).apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        m.createNotificationChannel(NotificationChannel(DIGEST, context.getString(R.string.refills_renewals_and_vaccines), NotificationManager.IMPORTANCE_DEFAULT).apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        m.createNotificationChannel(NotificationChannel(UPDATES, context.getString(R.string.app_updates), NotificationManager.IMPORTANCE_LOW))
    }

    fun exactAllowed() = alarms.canScheduleExactAlarms()
    fun notificationsAllowed() = notes.areNotificationsEnabled() && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    suspend fun reschedule() {
        val now = Instant.now(); val zone = ZoneId.systemDefault()
        val times = ArrayList<Long>()
        val taken = care.doseList(LocalDate.now().toEpochDay(), LocalDate.now().plusDays(2).toEpochDay()).map { it.id }.toSet()
        val quiet = settings.now().quiet
        for (m in care.active()) if (m.profileId in quiet) continue else if (m.reminders && !m.asNeeded) {
            var at = now
            // A dose that was taken early needs no alarm.
            for (i in 0 until 12) { val n = m.plan.next(at, zone) ?: break; val local = n.first.atZone(zone); val planned = local.toLocalDate(); if (io.github.arnavdugad.healthvault.core.meds.DoseKey.of(m.id, planned, n.second.minute) !in taken) { times += n.first.toEpochMilli(); break }; at = n.first }
        }
        care.planned(now.toEpochMilli()).filter { it.profileId !in quiet }.forEach { a -> (a.at - a.remindBefore * 60_000L).let { if (it > now.toEpochMilli()) times += it } }
        settings.now().snoozes.mapNotNull { it.substringAfterLast('@').toLongOrNull() }.filter { it > now.toEpochMilli() }.let(times::addAll)
        val intent = alarmIntent()
        val next = times.minOrNull()
        if (next == null) alarms.cancel(intent) else if (exactAllowed()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        TodayWidget.refresh(context)
    }
    private fun alarmIntent() = PendingIntent.getBroadcast(context, 1, Intent(context, AlarmReceiver::class.java).setAction(ACTION_DUE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Shows what became due in the last hour and was not shown or dealt with yet. */
    suspend fun fire() {
        val p = settings.now(); val now = LocalDateTime.now(); val ms = System.currentTimeMillis()
        val people = profiles.list().associateBy { it.id }
        val days = listOf(now.toLocalDate().minusDays(1), now.toLocalDate())
        val log = care.doseList(days[0].toEpochDay(), days[1].toEpochDay())
        val snoozed = p.snoozes.associate { it.substringBeforeLast('@') to (it.substringAfterLast('@').toLongOrNull() ?: 0L) }
        val open = days.flatMap { dosesOn(it, care.active().filter { m -> m.reminders && m.profileId !in p.quiet }, log, now) }.filter { it.state == null }
        for (d in open) {
            val again = snoozed[d.id]
            val due = if (again != null) again <= ms else d.at <= now && d.at > now.minusMinutes(60)
            if (due && !(again == null && isShown(d.id))) showDose(d.medication, d.id, d.day, d.minute, d.amount, people[d.medication.profileId], p.notifyDetails)
        }
        if (snoozed.any { it.value <= ms }) settings.update { s -> s.copy(snoozes = s.snoozes.filter { (it.substringAfterLast('@').toLongOrNull() ?: 0) > ms }.toSet()) }
        for (a in care.planned(ms - 60_000)) if (a.profileId !in p.quiet && a.at - a.remindBefore * 60_000L <= ms && !isShown("visit" + a.id) && shownOnce.add(a.id + a.at)) showVisit(a, people[a.profileId], p.notifyDetails)
        reschedule()
    }
    private val shownOnce = HashSet<String>()
    private fun isShown(tag: String) = notes.activeNotifications.any { it.tag == tag }
    fun handled(id: String) = notes.cancel(id, 1)

    private fun open(route: String) = PendingIntent.getActivity(context, route.hashCode(), Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("healthvault://open/$route")).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun act(action: String, id: String, day: LocalDate, minute: Int, amount: Double) = PendingIntent.getBroadcast(context, (action + id).hashCode(),
        Intent(context, AlarmReceiver::class.java).setAction(action).setData(Uri.parse("dose:$id")).putExtra("id", id).putExtra("day", day.toEpochDay()).putExtra("minute", minute).putExtra("amount", amount), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Without the "show details" setting, and always for a locked person, a notification names neither medicine nor person. */
    private fun showDose(m: Medication, id: String, day: LocalDate, minute: Int, amount: Double, who: Profile?, details: Boolean) {
        val plain = details && who?.locked != true
        val hidden = context.getString(R.string.a_medicine_is_due)
        val b = base(DOSES, if (plain) listOf(m.name, m.strength).filter(String::isNotBlank).joinToString(" ") else hidden, if (plain) listOfNotNull(who?.name, foodText(context, m.food)).joinToString(" · ") else context.getString(R.string.open_healthvault_to_see_which_one))
            .setContentIntent(open("medicines")).setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.taken), act(ACTION_TAKEN, id, day, minute, amount)).addAction(0, context.getString(R.string.snooze_10_min), act(ACTION_SNOOZE, id, day, minute, amount)).addAction(0, context.getString(R.string.skip), act(ACTION_SKIP, id, day, minute, amount))
        post(id, b, hidden)
    }
    private fun showVisit(a: Appointment, who: Profile?, details: Boolean) {
        val at = Instant.ofEpochMilli(a.at).atZone(ZoneId.systemDefault()); val time = io.github.arnavdugad.healthvault.ui.Format.time(context, at.toLocalTime()); val plain = details && who?.locked != true
        val hidden = context.getString(R.string.an_appointment_is_coming_up)
        post("visit" + a.id, base(VISITS, if (plain) a.title else hidden, if (plain) listOf(time, a.place).filter(String::isNotBlank).joinToString(" · ") else time).setContentIntent(open("appointments")).setCategory(NotificationCompat.CATEGORY_EVENT).setPriority(NotificationCompat.PRIORITY_HIGH), hidden)
    }
    private fun base(channel: String, title: String, text: String) = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification).setColor(0xFF0B6B5F.toInt()).setContentTitle(title).setContentText(text).setAutoCancel(true)
    private fun post(tag: String, b: NotificationCompat.Builder, publicTitle: String) {
        if (!notificationsAllowed()) return
        b.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(NotificationCompat.Builder(context, DOSES).setSmallIcon(R.drawable.ic_notification).setContentTitle("HealthVault").setContentText(publicTitle).build())
        try { notes.notify(tag, 1, b.build()) } catch (_: SecurityException) { }
    }

    /** Once a day: refills, vaccines, renewals and follow-ups. One quiet notification with counts, never names. */
    suspend fun digest() {
        val today = LocalDate.now(); var n = 0; val quiet = settings.now().quiet
        care.active().filter { it.profileId !in quiet && it.running && it.stock != null }.forEach { m -> m.plan.lastsUntil(m.stock!!, today)?.let { if (it <= today.plusDays(m.refillDays.toLong())) n++ } }
        n += care.vaccinesDue().count { it.profileId !in quiet && it.dueDay!! in today.toEpochDay() - 1..today.toEpochDay() + 7 }
        n += money.policyList().count { p -> (p.profileIds.isEmpty() || p.profileIds.any { it !in quiet }) && p.endDay?.let { it - today.toEpochDay() in 0..p.remindDays.toLong() } == true }
        if (n > 0 && settings.now().seenDigest != today.toEpochDay()) {
            settings.update { it.copy(seenDigest = today.toEpochDay()) }
            val t = context.getString(R.string.refills_vaccines_or_renewals_need_a_look)
            post("digest", base(DIGEST, t, context.getString(R.string.open_healthvault_for_details)).setContentIntent(open("home")), t)
        }
    }

    fun update(version: String, intent: PendingIntent) = post("update", base(UPDATES, context.getString(R.string.healthvault_is_ready, version), context.getString(R.string.tap_to_install_your_records_stay_as_they_are)).setContentIntent(intent), "")
    fun openIntent(route: String) = open(route)

    suspend fun snooze(id: String, minutes: Long = 10) { settings.update { s -> s.copy(snoozes = s.snoozes.filterNot { it.startsWith("$id@") }.toSet() + "$id@${System.currentTimeMillis() + minutes * 60_000}") }; handled(id); reschedule() }

    companion object {
        const val DOSES = "doses"; const val VISITS = "visits"; const val DIGEST = "digest"; const val UPDATES = "updates"
        const val ACTION_DUE = "hv.DUE"; const val ACTION_TAKEN = "hv.TAKEN"; const val ACTION_SKIP = "hv.SKIP"; const val ACTION_SNOOZE = "hv.SNOOZE"
        fun foodText(c: Context, f: Food): String? = when (f) { Food.BEFORE -> c.getString(R.string.before_food); Food.AFTER -> c.getString(R.string.after_food); Food.WITH -> c.getString(R.string.with_food); Food.ANY -> null }
    }
}

@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: Reminders
    @Inject lateinit var care: Care
    @Inject lateinit var scope: CoroutineScope
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        scope.launch {
            try {
                val id = intent.getStringExtra("id")
                when (intent.action) {
                    Reminders.ACTION_TAKEN, Reminders.ACTION_SKIP -> if (id != null) care.medication(id.substringBefore('|'))?.let { m -> care.log(m, LocalDate.ofEpochDay(intent.getLongExtra("day", 0)), intent.getIntExtra("minute", 0), intent.getDoubleExtra("amount", 1.0), if (intent.action == Reminders.ACTION_TAKEN) DoseState.TAKEN else DoseState.SKIPPED) }
                    Reminders.ACTION_SNOOZE -> if (id != null) reminders.snooze(id)
                    // Restart, app update, new clock or new time zone.
                    else -> reminders.fire()
                }
            } finally { done.finish() }
        }
    }
}

@HiltWorker
class DailyWorker @AssistedInject constructor(@Assisted private val c: Context, @Assisted p: WorkerParameters, private val reminders: Reminders, private val vault: FileVault) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result { reminders.fire(); if (LocalDateTime.now().hour in 8..21) reminders.digest(); vault.clearShared(3_600_000); return Result.success() }
    companion object { fun schedule(c: Context) = WorkManager.getInstance(c).enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<DailyWorker>(6, TimeUnit.HOURS).setInitialDelay(Duration.ofMinutes(20)).build()) }
}
