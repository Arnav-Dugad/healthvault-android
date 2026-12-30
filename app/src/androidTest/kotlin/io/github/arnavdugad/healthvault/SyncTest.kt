package io.github.arnavdugad.healthvault

import androidx.room.Room
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.meds.DoseKey
import io.github.arnavdugad.healthvault.core.meds.DosePlan
import io.github.arnavdugad.healthvault.core.meds.DoseTime
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.backup.Backup
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.data.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** Two databases on one phone talk to each other through a real connection. */
class SyncTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private inner class Phone(val db: HealthDb) {
        val index = Indexer(db.search(), db.dump()); val people = People(db.profiles(), parts.settings, parts.vault, index, parts.lock, scope); val backup = Backup(app, db, parts.vault, index, parts.settings, parts.reminders)
        val sync = Sync(app, db, parts.vault, backup, index, parts.settings, parts.reminders, people, parts.documents)
        suspend fun all() = backup.snapshot(); suspend fun add(p: Profile) { db.profiles().save(p); people.now.first { a -> a.everyone.any { it.id == p.id } } }
        suspend fun everyone() = db.profiles().list().map { it.id }.toSet()
    }
    private lateinit var a: Phone; private lateinit var b: Phone
    @Before fun start() { fresh(); a = Phone(parts.db); b = Phone(Room.inMemoryDatabaseBuilder(app, HealthDb::class.java).addCallback(HealthDb.MARKS).build()) }
    @After fun end() { scope.cancel(); b.db.close(); fresh() }

    /** [same] is what the person holding the scanning phone, b, says about people of the same name. */
    private suspend fun meet(who: (Set<String>) -> Set<String> = { it }, same: Boolean = true, hostSays: Boolean = true): Pair<SyncReport, SyncReport> = coroutineScope {
        val post = a.sync.open(listOf("127.0.0.1")); val host = async(Dispatchers.IO) { post.use { it.accept() } }; val i = io.github.arnavdugad.healthvault.core.crypto.Invitation(listOf("127.0.0.1"), post.invitation.port, post.invitation.secret); val guest = withContext(Dispatchers.IO) { b.sync.connect(i) }; val h = host.await()
        val ha = a.sync.hello(who(a.everyone())); val hb = b.sync.hello(who(b.everyone())); val x = async { a.sync.greet(h, ha) }; val toB = b.sync.greet(guest, hb); val toA = x.await()
        val pairs = b.sync.pairs(hb, toB).filter { !it.closed }; val twins = if (same) pairs.filter { it.twin != null }.associate { it.id to it.twin!!.id } else emptyMap(); val p = Proposal(pairs.map { it.id }, twins)
        val ask = async(Dispatchers.IO) { b.sync.propose(guest, p) }; val heard = withContext(Dispatchers.IO) { a.sync.proposal(h).also { a.sync.answer(h, hostSays) } }; try { ask.await() } catch (e: Exception) { h.close(); throw e }
        val ra = async { a.sync.run(h, heard, ha, toA) { } }; val rb = b.sync.run(guest, p, hb, toB) { }; ra.await().also { h.close(); guest.close() } to rb
    }
    private val asha = Profile("m-asha", "Asha Example", Relation.SELF, consent = Consent.SELF); private val ravi = Profile("n-ravi", "Ravi Example", Relation.SELF, hue = 1)
    private fun med(stock: Double? = 30.0) = Medication("med", asha.id, "Samplin", plan = DosePlan(LocalDate.now().toEpochDay() - 10, times = listOf(DoseTime(480))), stock = stock, createdAt = 1, updatedAt = 1000)
    private fun dose(day: Long, state: DoseState = DoseState.TAKEN, at: Long = 5000 + day) = Dose(DoseKey.of("med", LocalDate.ofEpochDay(day), 480), "med", day, 480, 1.0, state, at)

    @Test fun twoPhonesEndWithTheSameRecords() = runBlocking {
        a.add(asha); b.add(ravi); val id = parts.documents.import(pdf()).id; read(id); parts.documents.save(parts.documents.get(id)!!.copy(profileId = asha.id, category = DocCategory.LAB, title = "Sample report"))
        parts.db.labs().save(LabResult("l1", asha.id, id, printedName = "Haemoglobin", code = "HGB", valueText = "11.4", value = 11.4, day = 20_000, status = Verification.VERIFIED)); b.db.care().save(Vaccination("v1", ravi.id, "Tetanus"))
        val (ra, rb) = meet(); assertTrue(ra.otherFinished && rb.otherFinished); assertEquals(listOf(ravi.id), ra.arrived); assertEquals(listOf(asha.id), rb.arrived)
        val x = a.all(); val y = b.all(); assertEquals(x.labs, y.labs); assertEquals(x.vaccinations, y.vaccinations); assertEquals(x.pages.map { it.text }, y.pages.map { it.text }); assertEquals(setOf(asha.id, ravi.id), y.profiles.map { it.id }.toSet())
        val there = y.documents.single(); assertNotEquals("own copy under an own name", x.documents.single().file, there.file); assertArrayEquals(parts.vault.open(x.documents.single().file!!).use { it.readBytes() }, parts.vault.open(there.file!!).use { it.readBytes() })
        val asked = y.profiles.first { it.id == asha.id }; assertEquals("nobody is Me on two phones", Relation.OTHER, asked.relation); assertEquals(Consent.GIVEN, asked.consent); assertTrue(asha.id in parts.settings.now().quiet)
        val (sa, sb) = meet(); assertEquals("nothing new the second time", 0, sa.added + sa.updated + sb.added + sb.updated + sa.files + sb.files); assertEquals(x, a.all()); assertEquals(y, b.all())
    }
    @Test fun theNewerVersionWinsAndDeletionsStay() = runBlocking {
        a.add(asha); listOf("old", "both", "kept").forEach { a.db.care().save(HealthEvent(it, asha.id, EventKind.NOTE, it, at = 5, updatedAt = 5)) }; meet()
        a.db.care().save(HealthEvent("both", asha.id, EventKind.NOTE, "from a", at = 5, updatedAt = 10)); b.db.care().save(HealthEvent("both", asha.id, EventKind.NOTE, "from b", at = 5, updatedAt = 20)); a.db.care().delete(HealthEvent("old", asha.id, EventKind.NOTE, "", at = 5)); meet()
        assertEquals(listOf("from b", "kept"), a.all().events.map { it.title }.sorted()); assertEquals("nothing is deleted on the other phone", 3, b.all().events.size)
        b.db.care().save(HealthEvent("old", asha.id, EventKind.NOTE, "changed later", at = 5, updatedAt = System.currentTimeMillis() + 5000)); meet(); assertTrue(a.all().events.any { it.title == "changed later" })
    }
    @Test fun onePersonEnteredOnBothPhonesBecomesOne() = runBlocking {
        a.add(asha); b.add(Profile("a-asha", "asha  example", Relation.MOTHER, pin = null, hue = 3)); a.db.profiles().save(Fact("f1", asha.id, FactKind.ALLERGY, "Penicillin")); b.db.profiles().save(Fact("f2", "a-asha", FactKind.CONDITION, "Asthma")); a.db.money().save(Policy("p1", "Sample Insurance", profileIds = listOf(asha.id)))
        meet(); for (p in listOf(a, b)) { val s = p.all(); assertEquals(listOf("a-asha"), s.profiles.map { it.id }); assertEquals(setOf("f1", "f2"), s.facts.map { it.id }.toSet()); assertTrue(s.facts.all { it.profileId == "a-asha" }); assertEquals(listOf("a-asha"), s.policies.single().profileIds) }
        assertEquals("what somebody is to the owner stays with the phone", Relation.SELF, a.all().profiles.single().relation); assertEquals(Relation.MOTHER, b.all().profiles.single().relation)
    }
    @Test fun differentPeopleOfOneNameStayApart() = runBlocking { a.add(asha); b.add(Profile("a-asha", "Asha Example")); meet(same = false); assertEquals(2, a.all().profiles.size); assertEquals(2, b.all().profiles.size) }
    @Test fun onlyChosenPeopleTravel() = runBlocking {
        a.add(asha); a.add(ravi); a.db.profiles().save(Fact("f1", ravi.id, FactKind.ALLERGY, "Nuts")); a.db.money().save(Policy("p1", "Sample", profileIds = listOf(asha.id, ravi.id))); meet({ it - ravi.id })
        val s = b.all(); assertEquals(listOf(asha.id), s.profiles.map { it.id }); assertEquals(0, s.facts.size); assertEquals(listOf(asha.id), s.policies.single().profileIds); assertEquals("nobody is dropped from the policy", 2, a.all().policies.single().profileIds.size)
        meet(); assertEquals("and the rest follows later", setOf(asha.id, ravi.id), b.all().policies.single().profileIds.toSet())
    }
    @Test fun dosesAndStockAgree() = runBlocking {
        a.add(asha); a.db.care().save(med()); meet(); val d = 20_000L
        a.db.care().save(dose(d)); a.db.care().addStock("med", -1.0); a.db.care().save(dose(d + 1)); a.db.care().addStock("med", -1.0); b.db.care().save(dose(d + 2)); b.db.care().addStock("med", -1.0); meet()
        assertEquals(27.0, a.all().medications.single().stock!!, 0.0); assertEquals(27.0, b.all().medications.single().stock!!, 0.0); assertEquals(3, b.all().doses.size)
        a.db.care().deleteDose(dose(d).id); a.db.care().addStock("med", 1.0); meet(); assertEquals("a dose taken back is taken back on both", 2, b.all().doses.size); assertEquals(28.0, b.all().medications.single().stock!!, 0.0); assertEquals(28.0, a.all().medications.single().stock!!, 0.0)
    }
    @Test fun aConfirmedResultReplacesTheWaitingOne() = runBlocking {
        a.add(asha); val doc = Document("d1", asha.id, DocCategory.LAB, "Report", day = 20_000, source = DocSource.PDF, mime = "application/pdf", sha256 = "x", ocr = OcrState.DONE, updatedAt = 5); a.db.documents().save(doc)
        fun lab(id: String, s: Verification, at: Long) = LabResult(id, asha.id, "d1", printedName = id, valueText = "1", value = 1.0, day = 20_000, status = s, updatedAt = at)
        a.db.labs().saveAll(listOf(lab("l1", Verification.PENDING, 5), lab("wrong", Verification.PENDING, 5))); meet(); assertEquals(2, b.all().labs.count { it.status == Verification.PENDING })
        a.db.labs().save(lab("l1", Verification.VERIFIED, 10)); a.db.labs().delete(lab("wrong", Verification.PENDING, 5)); b.db.labs().save(lab("l1", Verification.PENDING, 50)); meet()
        assertEquals(listOf("l1" to Verification.VERIFIED), b.all().labs.map { it.id to it.status }); assertEquals(listOf("l1" to Verification.VERIFIED), a.all().labs.map { it.id to it.status })
    }
    @Test fun noMeansNo() = runBlocking { a.add(asha); assertTrue(runCatching { meet(hostSays = false) }.exceptionOrNull() is DeclinedException); assertEquals(0, b.all().profiles.size) }
    @Test fun aLockedPersonIsNeitherNamedNorSent() = runBlocking { a.add(asha.copy(pin = "x")); a.add(ravi); val h = a.sync.hello(a.everyone()); assertEquals(listOf("Ravi Example"), h.people.map { it.name }); assertEquals(listOf(asha.id), h.closed) }
}
