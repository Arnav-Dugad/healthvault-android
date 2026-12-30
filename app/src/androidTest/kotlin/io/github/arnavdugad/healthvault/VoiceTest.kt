package io.github.arnavdugad.healthvault

import com.google.zxing.RGBLuminanceSource
import io.github.arnavdugad.healthvault.core.meds.DoseKey
import io.github.arnavdugad.healthvault.core.meds.DosePlan
import io.github.arnavdugad.healthvault.core.meds.DoseTime
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.dosesOn
import io.github.arnavdugad.healthvault.scan.CodeCamera
import io.github.arnavdugad.healthvault.ui.family.Loop
import io.github.arnavdugad.healthvault.ui.family.personDay
import io.github.arnavdugad.healthvault.voice.Deaf
import io.github.arnavdugad.healthvault.voice.Heard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Reading aloud with a voice that only takes notes, and the parts of the app that need no screen. */
class VoiceTest {
    private val ears = parts.voice.ears; private val mouth = parts.voice.mouth
    @After fun back() { parts.voice.hush(); parts.voice.ears = ears; parts.voice.mouth = mouth }

    @Test fun everySentenceIsMarkedWhileItIsSpoken() = runBlocking { val m = FakeMouth(1); parts.voice.mouth = m; val text = "Vitamin D was 26.5 ng/mL [2]. The range is 30-100 ng/mL [2].\n• It rose."; val marked = ArrayList<String>()
        assertTrue(parts.voice.aloud(text) { marked += text.substring(it) })
        assertEquals(listOf("Vitamin D was 26.5 nanograms per millilitre.", "The range is 30 to 100 nanograms per millilitre.", "It rose."), m.said); assertEquals(3, marked.size); assertTrue(marked[0], marked[0].startsWith("Vitamin D")); assertEquals("It rose.", marked[2]) }
    @Test fun readingStopsWhenItIsTouchedAgain() = runBlocking { parts.voice.mouth = FakeMouth(2000); parts.voice.read("a", "One sentence. Another one."); withTimeout(5000) { parts.voice.reading.first { it?.range != null } }; parts.voice.read("a", "One sentence. Another one."); assertNull(parts.voice.reading.value)
        parts.voice.read("a", "One."); parts.voice.read("b", "Two."); assertEquals("b", parts.voice.reading.value?.key) }
    @Test fun withoutAVoiceItSaysSo() = runBlocking { parts.voice.mouth = FakeMouth(voice = false); val told = kotlinx.coroutines.CompletableDeferred<Unit>(); parts.voice.read("a", "One.") { told.complete(Unit) }; withTimeout(5000) { told.await(); parts.voice.reading.first { it == null } }; Unit }
    /** The real recogniser: without the permission nothing is recorded, and the reason is named. */
    @Test fun nothingListensWithoutPermission() = runBlocking { if (parts.voice.microphone) return@runBlocking; assertEquals(Heard.Failed(Deaf.NO_MICROPHONE), withTimeout(5000) { ears.listen().last() }) }

    @Test fun theCodeOfASyncIsReadAskewAndSmall() { val text = "HVSYNC1:192.168.1.24,10.0.0.7:45123:q83vEjRWeJCrze8SNFZ4kKvN7xI0VniQq83vEjRWeJA"; val code = parts.exporter.code(text, 420)
        for (turn in listOf(0f, 9f, 90f, 184f)) { val b = android.graphics.Bitmap.createBitmap(1280, 960, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).run { drawColor(0xFF6C6F72.toInt()); rotate(turn, 640f, 480f); drawBitmap(code, 640f - code.width / 2f, 480f - code.height / 2f, null) }
            val px = IntArray(1280 * 960); b.getPixels(px, 0, 1280, 0, 0, 1280, 960); assertEquals("turned by $turn", text, CodeCamera.read(RGBLuminanceSource(1280, 960, px))) }
        assertNull(CodeCamera.read(RGBLuminanceSource(64, 64, IntArray(64 * 64) { -1 }))) }

    @Test fun theRingsCountWhatIsOpen() { val today = LocalDate.now(); val t = today.toEpochDay(); val old = System.currentTimeMillis() - 20 * 86_400_000L; fun at(d: Long) = LocalDate.ofEpochDay(d).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val m = Medication(id = "m", profileId = "a", name = "Samplamin", plan = DosePlan(t - 10, times = listOf(DoseTime(1), DoseTime(1439))), createdAt = old); val dose = Dose(DoseKey.of("m", today, 1), "m", t, 1, state = DoseState.TAKEN)
        val d = personDay("a", today, listOf(m, m.copy(id = "x", profileId = "b")), listOf(dose), listOf(Vaccination(profileId = "a", vaccine = "Td", dueDay = t - 3), Vaccination(profileId = "a", vaccine = "Flu", day = t - 5), Vaccination(profileId = "a", vaccine = "Later", dueDay = t + 90)),
            listOf(Appointment(id = "v", profileId = "a", title = "Review", at = at(t + 4)), Appointment(profileId = "a", title = "Cancelled", at = at(t + 4), state = VisitState.CANCELLED), Appointment(profileId = "b", title = "Other", at = at(t + 4))), emptyList(), emptyList(), emptyList())
        assertEquals(Loop(1, 2), d.taken); assertEquals(listOf("Td", "Review"), d.due.map { it.title }); assertEquals(Loop(1, 3), d.checks); assertEquals(Loop(0, 0), d.results); assertEquals(7, d.week.size); assertEquals(Loop(1, 2), d.week.last()); assertEquals(0, d.week.first().done)
        val none = personDay("c", today, listOf(m), listOf(dose), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()); assertEquals(0, none.open); assertFalse(none.taken.closed); assertEquals(2, dosesOn(today, listOf(m), listOf(dose)).size) }
}
