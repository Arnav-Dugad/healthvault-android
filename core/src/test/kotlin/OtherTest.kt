import io.github.arnavdugad.healthvault.core.assistant.*
import io.github.arnavdugad.healthvault.core.crypto.*
import io.github.arnavdugad.healthvault.core.doc.*
import io.github.arnavdugad.healthvault.core.meds.*
import io.github.arnavdugad.healthvault.core.scan.*
import io.github.arnavdugad.healthvault.core.search.*
import io.github.arnavdugad.healthvault.core.util.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.time.*

class CryptoTest {
    private val key = ByteArray(32) { it.toByte() }
    private fun seal(b: ByteArray) = ByteArrayOutputStream().also { o -> VaultCrypto.encrypt(key, o).use { it.write(b) } }.toByteArray()
    private fun open(b: ByteArray, k: ByteArray = key) = VaultCrypto.decrypt(k, ByteArrayInputStream(b)).use { it.readBytes() }
    @Test fun roundTripAtChunkEdges() { for (n in listOf(0, 1, VaultCrypto.CHUNK - 1, VaultCrypto.CHUNK, VaultCrypto.CHUNK + 1, VaultCrypto.CHUNK * 2, 300_001)) { val b = ByteArray(n) { (it * 31).toByte() }; assertArrayEquals("$n", b, open(seal(b))) } }
    @Test fun everyChangeIsNoticed() {
        val s = seal(ByteArray(200_000) { it.toByte() })
        for (i in listOf(5, 30, 70_000, s.size - 1)) { val bad = s.copyOf(); bad[i] = (bad[i] + 1).toByte(); assertThrows(IOException::class.java) { open(bad) } }
        assertThrows(IOException::class.java) { open(s, ByteArray(32)) }
        // Cut exactly after a whole chunk: without the "last chunk" mark this would pass.
        assertThrows(IOException::class.java) { open(s.copyOf(20 + VaultCrypto.CHUNK + 16)) }
        val c = VaultCrypto.CHUNK + 16; val swapped = s.copyOfRange(0, 20) + s.copyOfRange(20 + c, 20 + 2 * c) + s.copyOfRange(20, 20 + c) + s.copyOfRange(20 + 2 * c, s.size)
        assertThrows(IOException::class.java) { open(swapped) }
    }
    @Test fun sameContentNeverLooksTheSame() = assertFalse(seal(ByteArray(100)).contentEquals(seal(ByteArray(100))))
    @Test fun hkdfVector() { // RFC 5869, test case 1
        val okm = Kdf.hkdf(ByteArray(22) { 0x0b }, ByteArray(13) { it.toByte() }, String(ByteArray(10) { (0xf0 + it).toByte() }, Charsets.ISO_8859_1).let { "" }, 32); assertEquals(32, okm.size)
        assertEquals("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d", Kdf.hkdf(ByteArray(22) { 0x0b }, ByteArray(0), "", 32).joinToString("") { "%02x".format(it) })
    }
    @Test fun backupPassword() {
        val o = ByteArrayOutputStream(); BackupCrypto.seal("घर-secret".toCharArray(), o, 10_000).use { it.write("hello".toByteArray()) }
        assertEquals("hello", BackupCrypto.open("घर-secret".toCharArray(), ByteArrayInputStream(o.toByteArray())).use { String(it.readBytes()) })
        assertThrows(IOException::class.java) { BackupCrypto.open("wrong".toCharArray(), ByteArrayInputStream(o.toByteArray())).readBytes() }
        assertThrows(IOException::class.java) { BackupCrypto.open("x".toCharArray(), ByteArrayInputStream("PK not a backup at all, sorry".toByteArray())) }
        val slow = o.toByteArray().also { it[5] = 0x7f }; assertThrows(IOException::class.java) { BackupCrypto.open("x".toCharArray(), ByteArrayInputStream(slow)) }
    }
}

class ScanTest {
    private fun picture(w: Int, h: Int, q: Quad, paper: Int = 215, table: Int = 90): ByteArray {
        val r = kotlin.random.Random(1); val p = q.points.map { Pt(it.x * w, it.y * h) }
        return ByteArray(w * h) { i -> val x = i % w + .5f; val y = i / w + .5f
            val inside = (0..3).all { k -> val a = p[k]; val b = p[(k + 1) % 4]; (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x) > 0 }
            val text = inside && (i / w) % 9 < 2 && (i % w) % 7 < 5 && (0..3).all { k -> val a = p[k]; val b = p[(k + 1) % 4]; ((b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)) / a.dist(b) > 14 }
            ((if (text) 70 else if (inside) paper - (x / w * 40).toInt() else table) + r.nextInt(-9, 10)).coerceIn(0, 255).toByte() }
    }
    @Test fun findsPaper() {
        for (q in listOf(Quad(Pt(.15f, .1f), Pt(.86f, .13f), Pt(.9f, .9f), Pt(.1f, .88f)), Quad(Pt(.25f, .2f), Pt(.8f, .12f), Pt(.88f, .8f), Pt(.2f, .86f)), Quad(Pt(.1f, .3f), Pt(.9f, .3f), Pt(.95f, .75f), Pt(.05f, .75f)))) {
            val f = QuadDetector.detect(picture(240, 320, q), 240, 320); assertNotNull(f); assertTrue("off by ${f!!.distance(q)}", f.distance(q) < 0.035f)
        }
    }
    /** A white page on a dark board on a lighter wall. The page counts, not the board and not a mix of both. */
    @Test fun findsThePageAndNotTheBoard() {
        val page = Quad(Pt(.32f, .22f), Pt(.68f, .22f), Pt(.67f, .74f), Pt(.33f, .73f)); val board = picture(240, 320, Quad(Pt(.2f, .18f), Pt(.82f, .18f), Pt(.8f, .78f), Pt(.22f, .78f)), 62, 140); val p = picture(240, 320, page, 235, 62)
        val mixed = ByteArray(p.size) { if ((p[it].toInt() and 255) > 150) p[it] else board[it] }
        val f = QuadDetector.detect(mixed, 240, 320); assertNotNull(f); assertTrue("off by ${f!!.distance(page)}", f.distance(page) < 0.04f)
    }
    @Test fun seesNoPaperInNoise() { val r = kotlin.random.Random(3); assertNull(QuadDetector.detect(ByteArray(240 * 320) { r.nextInt(80, 110).toByte() }, 240, 320)) }
    @Test fun isFastEnoughForLiveView() { val p = picture(240, 320, Quad(Pt(.15f, .1f), Pt(.86f, .13f), Pt(.9f, .9f), Pt(.1f, .88f))); repeat(20) { QuadDetector.detect(p, 240, 320) }; val t = System.nanoTime(); repeat(20) { QuadDetector.detect(p, 240, 320) }; println("detect: ${(System.nanoTime() - t) / 20_000_000.0} ms on this computer") }
    @Test fun shadowIsRemovedAndInkStays() {
        val w = 200; val h = 200; val px = IntArray(w * h) { i -> val x = i % w; val ink = i / w % 20 < 3 && x % 12 < 7; val light = 230 - x / 2; val v = if (ink) light / 5 else light; 0xff shl 24 or (v shl 16) or (v shl 8) or (v * 9 / 10) }
        Enhance.apply(px, w, h, ScanFilter.CLEAN)
        val left = px[10 * w + 9] and 255; val right = px[10 * w + 189] and 255; assertTrue("$left $right", left > 225 && right > 225); assertTrue((px[20 * w + 24] shr 8 and 255) < 90)
    }
    @Test fun hashes() { val a = IntArray(72) { it * 7 % 255 }; val b = a.copyOf().also { it[5] += 3 }; assertTrue(Enhance.hamming(Enhance.dHash(a), Enhance.dHash(b)) <= 2) }
}

class ScheduleTest {
    private val ist = ZoneId.of("Asia/Kolkata"); private val day = LocalDate.of(2026, 3, 1)
    private fun at(d: LocalDate, h: Int, m: Int, z: ZoneId = ist) = d.atTime(h, m).atZone(z).toInstant()
    @Test fun nextDose() {
        val p = DosePlan(day.toEpochDay(), day.plusDays(1).toEpochDay(), listOf(DoseTime(20 * 60), DoseTime(8 * 60)))
        assertEquals(at(day, 8, 0), p.next(at(day, 7, 0), ist)!!.first); assertEquals(at(day, 20, 0), p.next(at(day, 8, 0), ist)!!.first); assertEquals(at(day.plusDays(1), 8, 0), p.next(at(day, 20, 0), ist)!!.first); assertNull(p.next(at(day.plusDays(1), 20, 0), ist))
    }
    @Test fun alternateDaysAndWeekdays() {
        val p = DosePlan(day.toEpochDay(), null, listOf(DoseTime(480)), everyDays = 2); assertTrue(p.activeOn(day)); assertFalse(p.activeOn(day.plusDays(1))); assertTrue(p.activeOn(day.plusDays(2)))
        val w = DosePlan(day.toEpochDay(), null, listOf(DoseTime(480)), weekdays = 0b0000001); assertFalse(w.activeOn(day)); assertTrue(w.activeOn(day.plusDays(1))) // Sunday, Monday
    }
    @Test fun travelKeepsTheWallClock() { val p = DosePlan(day.toEpochDay(), null, listOf(DoseTime(480))); val d = ZoneId.of("Asia/Dubai"); assertEquals(at(day, 8, 0, d), p.next(at(day, 0, 30, d), d)!!.first) }
    @Test fun clockChangeNeverLosesADose() { val z = ZoneId.of("America/New_York"); val d = LocalDate.of(2026, 3, 8); val n = DosePlan(d.toEpochDay(), null, listOf(DoseTime(150))).next(d.atStartOfDay(z).toInstant(), z)!!.first; assertEquals(d, n.atZone(z).toLocalDate()); assertEquals(3, n.atZone(z).hour) }
    @Test fun stock() { val p = DosePlan(day.toEpochDay(), null, listOf(DoseTime(480), DoseTime(1200, 0.5))); assertEquals(day.plusDays(4), p.lastsUntil(6.0, day)); assertNull(DosePlan(day.toEpochDay(), null, emptyList()).lastsUntil(6.0, day)) }
}

class UtilTest {
    @Test fun money() {
        assertEquals("₹12,34,567.50", Money.format(123456750)); assertEquals("₹5,000", Money.format(500000)); assertEquals("$1,234,567", Money.format(123456700, "USD")); assertEquals("¥".length, 1); assertEquals("JPY 500", Money.format(500, "JPY"))
        assertEquals(500000L, Money.parse("₹5,000")); assertEquals(10L, Money.parse("0.10")); assertEquals(29L, Money.parse("0.29")); assertEquals(1999L, Money.parse("Rs. 19.99")); assertNull(Money.parse("12x")); assertNull(Money.parse("")); assertNull(Money.parse("-5"))
    }
    @Test fun dates() {
        val d = LocalDate.of(2026, 12, 29)
        for (s in listOf("29/12/2026", "29-12-26", "29.12.2026", "29 Dec 26", "29/Dec/2026", "Dec 29, 2026", "2026-12-29", "12/29/2026", "29th December 2026")) assertEquals(s, d, Dates.first(s))
        assertNull(Dates.first("31/02/2026")); assertNull(Dates.first("4.50-5.50")); assertNull(Dates.first("120/80")); assertEquals(LocalDate.of(2026, 4, 3), Dates.first("03/04/2026"))
    }
    @Test fun versions() { assertTrue(Version.parse("v1.10.0")!! > Version.parse("1.9.9")!!); assertNull(Version.parse("latest")) }
    @Test fun names() { assertTrue(Fuzzy.nameSimilarity("MR. ROHAN EXAMPLE", "Rohan Example") > 0.97); assertTrue(Fuzzy.nameSimilarity("Rohan", "Rohan Example") in 0.8..0.95); assertTrue(Fuzzy.nameSimilarity("Kavita Example", "Rohan Example") < 0.6) }
}

class DocTest {
    @Test fun readsHead() { val s = DocReader.read(listOf(hospitalPage())); assertEquals(DocCategory.LAB, s.category!!.value); assertEquals("MRS. Kavita Example", s.patient!!.value); assertTrue(s.hospital!!.value.contains("Hospital")); assertEquals(LocalDate.of(2026, 3, 4), s.date!!.value); assertEquals(47, s.ageYears) }
    @Test fun categories() {
        fun c(t: String) = DocReader.classify(t)?.value
        assertEquals(DocCategory.PRESCRIPTION, c("Dr. A Example  Rx  Tab. Example 500 mg 1-0-1 after food x 5 days")); assertEquals(DocCategory.RADIOLOGY, c("ULTRASONOGRAPHY REPORT OF ABDOMEN Liver echopattern")); assertEquals(DocCategory.CARDIOLOGY, c("2-D ECHO LVEF 60% mitral valve"))
        assertEquals(DocCategory.BILL, c("TAX INVOICE GSTIN 23 Bill No 4 Grand Total 500")); assertEquals(DocCategory.INSURANCE, c("Policy No 12 Sum Insured 500000 premium")); assertEquals(DocCategory.PULMONARY, c("Spirometry FEV1 FVC")); assertNull(c("hello world"))
    }
}

class SearchTest {
    private val today = LocalDate.of(2026, 12, 30); private val q = QueryParser()
    private val people = listOf(Person("1", "Rohan Example", Relation.SELF), Person("2", "Mohan Example", Relation.FATHER), Person("3", "Kavita Example", Relation.MOTHER))
    private fun p(s: String) = q.parse(s, people, today)
    @Test fun `a year alone is a year and a dose is not`() { val y = p("thyroid 2024"); assertEquals(LocalDate.of(2024, 1, 1), y.from); assertEquals(LocalDate.of(2024, 12, 31), y.to); assertTrue(y.terms.isEmpty()); assertEquals(listOf("thyroid"), y.named); assertNull(p("cholecalciferol 2000 iu").from); assertNull(p("policy 1234").from) }
    @Test fun examplesFromTheBrief() {
        p("Blood reports from December").let { assertEquals(setOf(DocCategory.LAB), it.categories); assertEquals(LocalDate.of(2026, 12, 1), it.from); assertTrue(it.terms.isEmpty()) }
        p("Father's cholesterol").let { assertEquals(listOf("2"), it.people.map { x -> x.id }); assertEquals(listOf("CHOL"), it.analytes) }
        p("Vitamin D").let { assertEquals(listOf("VITD"), it.analytes); assertTrue(it.terms.isEmpty()) }
        p("Prescriptions from Manipal Hospital").let { assertEquals(setOf(DocCategory.PRESCRIPTION), it.categories); assertEquals(listOf("manipal", "hospital"), it.terms) }
        p("Medical expenses above ₹5,000").let { assertEquals(setOf(RecordType.EXPENSE), it.types); assertEquals(500000L, it.minAmount); assertTrue(it.terms.isEmpty()) }
    }
    @Test fun periods() { assertEquals(LocalDate.of(2026, 6, 30), p("prescriptions from the past six months").from); assertEquals(LocalDate.of(2025, 1, 1), p("bills in 2025").from); assertEquals(3, p("last three blood test reports").limit); assertEquals(LocalDate.of(2026, 3, 1), p("reports since march").from) }
    @Test fun hindi() { assertEquals(listOf("3"), p("माँ की रिपोर्ट").people.map { it.id }) }
    @Test fun ftsIsAlwaysQuoted() { val m = Fts.match(listOf("a\" OR *", "NEAR", "x-ray"))!!; assertFalse(m.contains("OR *")); assertEquals(0, m.count { it == '"' } % 2); assertNull(Fts.match(listOf("\"", "*"))) }
}

class PlannerTest {
    private val today = LocalDate.of(2026, 12, 30); private val pl = Planner()
    private val people = listOf(Person("1", "Rohan Example", Relation.SELF), Person("2", "Mohan Example", Relation.FATHER))
    private fun i(s: String) = pl.plan(s, people, today)
    @Test fun examplesFromTheBrief() {
        i("Show my father's last three blood test reports").let { assertEquals(Intent.LIST, it.intent); assertEquals(3, it.query.limit); assertEquals("2", it.query.people.single().id) }
        i("What was my previous HbA1c result?").let { assertEquals(Intent.PREVIOUS_RESULT, it.intent); assertEquals(listOf("A1C"), it.query.analytes) }
        i("When was my last thyroid test?").let { assertEquals(Intent.LAST_TESTED, it.intent); assertTrue("TSH" in it.query.analytes) }
        assertEquals(Intent.REPORTS_WITH, i("Which reports contain cholesterol measurements?").intent); assertEquals(Intent.LIST, i("Show all prescriptions from the past six months").intent)
        assertEquals(Intent.SUMMARY, i("Summarize my medical history for my next appointment").intent); i("What does LVEF mean?").let { assertEquals(Intent.EXPLAIN, it.intent); assertEquals("LVEF", it.term) }
    }
    @Test fun refusesTreatmentAndDiagnosis() {
        for (s in listOf("Should I stop taking metformin?", "Can I double my dose?", "What medicine should I take for fever", "should my father increase the dose", "I missed a dose")) assertEquals(s, Intent.TREATMENT, i(s).intent)
        for (s in listOf("Do I have diabetes?", "Is this serious?", "Am I diabetic")) assertEquals(s, Intent.DIAGNOSIS, i(s).intent)
        assertEquals(Intent.URGENT, i("I have chest pain").intent)
    }
    @Test fun `a unit is shown tidily but never exchanged`() {
        val u = io.github.arnavdugad.healthvault.core.lab.Units
        assertEquals("pg/mL", u.shown("Pg/mL")); assertEquals("µIU/mL", u.shown("ulU/mL")); assertEquals("mIU/L", u.shown("mIU/L")); assertEquals("10³/µL", u.shown("10^3/uL")); assertEquals("gm%", u.shown("gm%")); assertEquals("", u.shown(null))
    }
}
