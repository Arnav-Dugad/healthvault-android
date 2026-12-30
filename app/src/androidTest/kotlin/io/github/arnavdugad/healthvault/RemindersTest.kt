package io.github.arnavdugad.healthvault

import android.app.NotificationManager
import io.github.arnavdugad.healthvault.core.meds.DosePlan
import io.github.arnavdugad.healthvault.core.meds.DoseTime
import io.github.arnavdugad.healthvault.data.db.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class RemindersTest {
    private val notes get() = app.getSystemService(NotificationManager::class.java)
    @Before fun start() { fresh(); shell("pm grant ${app.packageName} android.permission.POST_NOTIFICATIONS"); notes.cancelAll() }
    @After fun end() = notes.cancelAll()
    private fun alarm(): String? = shell("dumpsys alarm").lines().let { l -> l.indexOfFirst { it.contains("RTC_WAKEUP") && it.contains(app.packageName) }.takeIf { it >= 0 }?.let { l.subList(it, minOf(l.size, it + 12)).joinToString("\n") } }
    private fun medicine(minute: Int) = Medication(id = "m1", profileId = "kavita", name = "Samplamin", strength = "10 mg", plan = DosePlan(LocalDate.now().toEpochDay() - 1, times = listOf(DoseTime(minute))), stock = 10.0)

    @Test fun aMedicineSetsAnAlarmAndItsEndRemovesIt() = runBlocking { person(); assertNull(alarm()); parts.care.save(medicine(23 * 60 + 58)); assertNotNull(alarm()); assertTrue("exact", parts.reminders.exactAllowed()); parts.care.save(medicine(23 * 60 + 58).copy(endedAt = 1)); assertNull(alarm()) }
    @Test fun aDueDoseIsAnnouncedWithoutItsName() = runBlocking {
        person(); val t = LocalTime.now().minusMinutes(1); parts.care.save(medicine(t.hour * 60 + t.minute)); parts.reminders.createChannels(); parts.reminders.fire(); delay(400)
        val n = notes.activeNotifications.first { it.tag != null && it.tag.startsWith("m1") }.notification; val said = n.extras.keySet().mapNotNull { n.extras.getCharSequence(it)?.toString() }.joinToString(" "); assertFalse(said, said.contains("Samplamin") || said.contains("Kavita"))
        notes.cancelAll(); parts.settings.update { it.copy(notifyDetails = true) }; delay(300); parts.reminders.fire(); delay(400); assertTrue(notes.activeNotifications.any { b -> b.notification.extras.getCharSequence("android.title").toString().contains("Samplamin") })
    }
    @Test fun aTakenDoseStaysQuietAndCountsDown() = runBlocking { person(); val t = LocalTime.now().minusMinutes(1); val m = medicine(t.hour * 60 + t.minute); parts.care.save(m); notes.cancelAll(); parts.care.log(m, LocalDate.now(), t.hour * 60 + t.minute, 1.0, DoseState.TAKEN); parts.reminders.fire(); delay(300); assertTrue(notes.activeNotifications.none { it.tag?.startsWith("m1") == true }); assertEquals(9.0, parts.care.medication("m1")!!.stock!!, 0.0) }
    @Test fun aVisitIsAnnouncedAhead() = runBlocking { person(); parts.care.save(Appointment(id = "v1", profileId = "kavita", title = "Sample visit", at = System.currentTimeMillis() + 3_600_000, remindBefore = 120)); parts.reminders.fire(); delay(300); assertTrue(notes.activeNotifications.any { it.tag == "visitv1" }) }
    @Test fun aSnoozedDoseReturns() = runBlocking {
        fun shown() = notes.activeNotifications.firstOrNull { it.tag?.startsWith("m1") == true }?.tag
        person(); val t = LocalTime.now().minusMinutes(1); parts.care.save(medicine(t.hour * 60 + t.minute)); parts.reminders.createChannels(); parts.reminders.fire(); delay(400)
        val id = shown()!!; parts.reminders.snooze(id); delay(400); assertNull("put away", shown()); parts.reminders.fire(); delay(400); assertNull("quiet while snoozed", shown())
        parts.settings.update { it.copy(snoozes = setOf("$id@${System.currentTimeMillis() - 1000}")) }; parts.reminders.fire(); delay(400); assertEquals("back again", id, shown())
    }
}
