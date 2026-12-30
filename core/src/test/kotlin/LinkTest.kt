import io.github.arnavdugad.healthvault.core.ai.Spoken
import io.github.arnavdugad.healthvault.core.crypto.*
import io.github.arnavdugad.healthvault.core.lab.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.net.*
import java.util.concurrent.*

class LinkTest {
    private val secret = ByteArray(32) { (it * 7).toByte() }
    /** Two ends in one process. [spoil] sees every byte that the guest receives. */
    private fun <T> pair(guest: ByteArray = secret, spoil: ((InputStream) -> InputStream) = { it }, work: (Channel, Channel) -> T): T {
        val pool = Executors.newSingleThreadExecutor(); ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { s -> Socket(s.inetAddress, s.localPort).use { a -> s.accept().use { b -> a.soTimeout = 5000; b.soTimeout = 5000
            try { val h = pool.submit(Callable { try { Link.meet(b.getInputStream(), b.getOutputStream(), secret, true) } catch (e: Exception) { b.close(); throw e } })
                val g = try { Link.meet(spoil(a.getInputStream()), a.getOutputStream(), guest, false) } catch (e: IOException) { a.close(); runCatching { h.get(5, TimeUnit.SECONDS) }; throw e }
                return work(h.get(5, TimeUnit.SECONDS), g) } finally { pool.shutdownNow() } } } }
    }
    @Test fun `messages of every length arrive whole and in order`() = pair { h, g -> val pool = Executors.newSingleThreadExecutor()
        for (n in listOf(0, 1, 65_535, 65_536, 65_537, 400_000)) { val b = ByteArray(n) { (it * 31).toByte() }; val f = pool.submit { h.send(b); h.send("next".toByteArray()) }; assertArrayEquals(b, g.receive(400_000)); assertEquals("next", String(g.receive(10))); f.get() }
        g.send("back".toByteArray()); assertEquals("back", String(h.receive(10))); pool.shutdown() }
    @Test fun `a message left half read does not spoil the next`() = pair { h, g -> val pool = Executors.newSingleThreadExecutor(); val f = pool.submit { h.send(ByteArray(200_000)); h.send(byteArrayOf(9)) }; g.receive().use { it.read() }; assertArrayEquals(byteArrayOf(9), g.receive(5)); f.get(); pool.shutdown() }
    @Test fun `a phone that has not seen the code is turned away`() { assertThrows(IOException::class.java) { pair(ByteArray(32)) { _, _ -> } } }
    @Test fun `a changed byte in the greeting or in a message is noticed`() {
        fun flip(at: Long) = { i: InputStream -> object : FilterInputStream(i) { var n = 0L
            override fun read(b: ByteArray, o: Int, l: Int): Int { val r = super.read(b, o, l); if (r > 0) { if (at in n until n + r) b[o + (at - n).toInt()] = (b[o + (at - n).toInt()] + 1).toByte(); n += r }; return r } } }
        for (at in listOf(10L, 79L, 90L)) assertThrows("greeting $at", IOException::class.java) { pair(spoil = flip(at)) { _, _ -> } }
        // The greeting is 80 bytes and the proof 32; then come the length and the text.
        for (at in listOf(112L, 115L, 120L)) assertThrows("message $at", IOException::class.java) { pair(spoil = flip(at)) { h, g -> h.send("hello".toByteArray()); g.receive(100) } }
    }
    @Test fun `a connection that ends early is an error`() { assertThrows(IOException::class.java) { pair(spoil = { i -> object : FilterInputStream(i) { var n = 0; override fun read(b: ByteArray, o: Int, l: Int): Int { if (n >= 118) return -1; val r = super.read(b, o, minOf(l, 118 - n)); n += maxOf(r, 0); return r } } }) { h, g -> h.send("hello".toByteArray()); g.receive(100) } } }
    @Test fun `too long a message is refused`() { pair { h, g -> h.send(ByteArray(50)); assertThrows(IOException::class.java) { g.receive(49) } } }
    @Test fun `the code is read back and only homes are accepted`() {
        val i = Invitation(listOf("192.168.1.20", "10.0.2.15"), 40123, secret); val r = Invitation.parse(i.text())!!; assertEquals(i.hosts, r.hosts); assertEquals(i.port, r.port); assertArrayEquals(secret, r.secret)
        for (bad in listOf("8.8.8.8", "172.32.0.1", "example.com", "192.168.1", "192.168.1.300", "")) assertNull(bad, Invitation.parse(Invitation(listOf(bad), 40123, secret).text()))
        assertTrue(Invitation.home("172.20.10.2")); assertNull(Invitation.parse("https://example.com")); assertNull(Invitation.parse(i.text().dropLast(4))); assertNull(Invitation.parse(Invitation(listOf("10.0.0.1"), 80, secret).text()))
    }
}

class ShiftTest {
    private fun p(v: Double, lo: Double? = 70.0, hi: Double? = 100.0) = TrendPoint("x", java.time.LocalDate.of(2026, 1, 1), v, "mg/dL", if (lo == null && hi == null) null else RefRange("", lo, hi), null, null)
    @Test fun `better and worse are measured against the printed range`() {
        assertEquals(Shift.ENTERED, Shifts.of(p(120.0), p(95.0))); assertEquals(Shift.LEFT, Shifts.of(p(95.0), p(120.0))); assertEquals(Shift.CLOSER, Shifts.of(p(150.0), p(120.0))); assertEquals(Shift.FURTHER, Shifts.of(p(60.0), p(50.0)))
        assertEquals(Shift.STAYED_WITHIN, Shifts.of(p(80.0), p(99.0))); assertEquals(Shift.STILL_OUTSIDE, Shifts.of(p(150.0), p(148.0))) }
    @Test fun `from one side to the other is not an improvement`() = assertEquals(Shift.STILL_OUTSIDE, Shifts.of(p(150.0), p(65.0)))
    @Test fun `without a range nothing is claimed`() { assertEquals(Shift.UNKNOWN, Shifts.of(p(120.0, null, null), p(95.0))); assertEquals(Shift.UNKNOWN, Shifts.of(p(120.0), p(95.0, null, null))) }
    @Test fun `ranges with one limit`() { assertEquals(Shift.CLOSER, Shifts.of(p(160.0, null, 100.0), p(130.0, null, 100.0))); assertEquals(Shift.ENTERED, Shifts.of(p(30.0, 40.0, null), p(45.0, 40.0, null))) }
}

class SpokenTest {
    @Test fun `units ranges and pressures become words`() {
        assertEquals("Haemoglobin is 11.2 grams per decilitre, the range is 12 to 15.", Spoken.of("Haemoglobin is 11.2 g/dL, the range is 12-15 [3]."))
        assertEquals("The pressure was 128 over 82.", Spoken.of("The pressure was 128/82 mmHg [1].")); assertEquals("H B A 1 C 6.1 percent", Spoken.of("HbA1c 6.1%"))
        assertEquals("250 thousand per microlitre", Spoken.of("250 10³/µL")); assertEquals("2,400 rupees", Spoken.of("₹2,400")); assertEquals("less than 100 milligrams per decilitre", Spoken.of("<100 mg/dL")) }
    @Test fun `dates and plain words are left alone`() { assertEquals("On 12/03/2026 page 4 of the MG road clinic", Spoken.of("On 12/03/2026 page 4 of the MG road clinic")) }
    @Test fun `parts keep their place in the text`() { val t = "First one [1]. Second one.\n• A line [2]."; val l = Spoken.parts(t); assertEquals(listOf("First one.", "Second one.", "A line."), l.map { it.said }); assertEquals(listOf("First one [1].", "Second one.", "A line [2]."), l.map { t.substring(it.from, it.to) }) }
}

class OverTest {
    @Test fun goodbyesEndAConversation() { listOf("Thank you", "okay stop", "no thanks", "That's all.", "bye", "Thank you very much").forEach { assertTrue(it, Spoken.over(it)) }; listOf("Stop which medicine", "How is my sugar", "Is nothing outside the range", "No, I meant my father").forEach { assertFalse(it, Spoken.over(it)) } }
}
class PlaceTest {
    @Test fun everyGroupButOtherHasOnePlace() {
        LabGroup.entries.forEach { g -> assertEquals(g.name, if (g == LabGroup.OTHER) 0 else 1, Place.entries.count { g in it.groups }) }
        assertNull(Place.of(LabGroup.OTHER)); assertEquals(Place.PANCREAS, Place.of(LabGroup.SUGAR))
    }
    @Test fun aPlaceShowsWhatIsOutside() {
        assertEquals(PlaceLook(3, 1, RangeStatus.ABOVE), PlaceLook.of(listOf(RangeStatus.WITHIN, RangeStatus.ABOVE, RangeStatus.UNKNOWN)))
        assertEquals(PlaceLook(2, 2, RangeStatus.DIFFERS), PlaceLook.of(listOf(RangeStatus.BELOW, RangeStatus.ABOVE)))
        assertEquals(RangeStatus.BELOW, PlaceLook.of(listOf(RangeStatus.BELOW)).status); assertEquals(RangeStatus.WITHIN, PlaceLook.of(listOf(RangeStatus.UNKNOWN, RangeStatus.WITHIN)).status)
        assertEquals(PlaceLook(0, 0, RangeStatus.UNKNOWN), PlaceLook.of(emptyList()))
    }
}
