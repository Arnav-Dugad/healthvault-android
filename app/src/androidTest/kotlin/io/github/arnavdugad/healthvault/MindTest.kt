package io.github.arnavdugad.healthvault

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.arnavdugad.healthvault.ai.Brain
import io.github.arnavdugad.healthvault.ai.Phase
import io.github.arnavdugad.healthvault.ai.Reply
import io.github.arnavdugad.healthvault.core.ai.InsightReader
import io.github.arnavdugad.healthvault.core.ai.Prompts
import io.github.arnavdugad.healthvault.core.ai.ResultReader
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.LabWarning
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.Imported
import io.github.arnavdugad.healthvault.data.repo.warningSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The rules around the model. A script speaks in its place, so that wrong answers can be made on purpose. */
class MindTest {
    @get:Rule val old = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), HealthDb::class.java)
    @Before fun start() = fresh()
    @After fun end() = runBlocking { parts.ai.pretend(null, null) }
    private fun model(f: suspend (system: String, text: String) -> String) = runBlocking { parts.ai.pretend(Brain.QUICK) { system, _, _, _ -> { text, _, _, hear -> val a = f(system, text); hear(a); a } } }
    private suspend fun until(what: String, f: suspend () -> Boolean) { repeat(150) { if (f()) return; delay(100) }; fail("$what did not happen") }
    private suspend fun result(who: String, v: Double, day: Long, state: Verification = Verification.VERIFIED, doc: String? = null) { val l = LabResult(id = "r$who$day", profileId = who, documentId = doc, printedName = "Haemoglobin", code = "HGB", valueText = "$v", value = v, unit = "g/dL", rangeText = "12.0 - 15.0", low = 12.0, high = 15.0, day = day, status = state); if (state == Verification.PENDING) parts.db.labs().save(l) else parts.labs.confirm(l) }

    @Test fun theOldDatabaseGrows() { val name = "grow.db"; old.createDatabase(name, 1).use { it.execSQL("INSERT INTO alias (printed, code) VALUES ('Hb', 'HGB')") }; old.runMigrationsAndValidate(name, HealthDb.VERSION, true, *HealthDb.MIGRATIONS).use { db -> db.query("SELECT code FROM alias").use { assertTrue(it.moveToFirst()); assertEquals("HGB", it.getString(0)) } } }

    @Test fun nothingIsWrittenWithoutAModel() = runBlocking { val p = person(); assertFalse(parts.mind.on.first()); val id = (parts.documents.import(pdf()) as Imported.New).id; read(id); parts.mind.study(id); assertNull(parts.documents.get(id)!!.insight); assertNull(parts.db.profiles().get(p.id)!!.brief) }

    @Test fun aDocumentIsUnderstoodAndItsResultsAreReadTwice() = runBlocking {
        val p = person(); model { s, _ -> when (s) { InsightReader.PROMPT -> "KIND|LAB\nTITLE|Blood test\nPATIENT|Kavita Example\nPLACE|Sunrise Diagnostics\nDATE|2026-12-02\nSUMMARY|All bad.\nEND"; ResultReader.PROMPT -> "Haemoglobin|11.4|g/dL|12.0 - 15.0\nCreatinine|0.62|mg/dL|0.60 - 1.10\nTSH|3.10|uIU/mL|0.35 - 4.94\nInvented|9.9|mg/dL|1 - 2"; else -> error(s) } }
        val id = (parts.documents.import(pdf()) as Imported.New).id; read(id); until("the first reading") { parts.documents.get(id)?.insight != null }; val i = parts.documents.get(id)!!.insight!!; assertEquals(DocCategory.LAB, i.kind); assertEquals("Kavita Example", i.patient?.text); assertTrue(i.patient!!.sure); assertEquals("nothing is said about unconfirmed values", "", i.summary)
        val d = parts.documents.get(id)!!.copy(profileId = p.id, category = DocCategory.LAB, title = "Blood test"); parts.documents.save(d); parts.labs.extract(d); parts.mind.resume(id); until("the second reading") { parts.documents.pageList(id).all { it.seen != null } }; until("the end") { parts.mind.work.value.isEmpty() }
        val l = parts.labs.ofDocument(id).first(); assertEquals("what is not on the page is not taken over", 3, l.size); assertEquals("a number the page does not show changes nothing", setOf(11.4, 0.82, 3.1), l.map { it.value }.toSet())
        parts.labs.confirm(l.first { it.value == 11.4 }.copy(valueText = "11.5", value = 11.5)); parts.labs.extract(parts.documents.get(id)!!); val now = parts.labs.ofDocument(id).first(); assertEquals("confirmed by hand stays", 1, now.count { it.value == 11.5 && it.status == Verification.VERIFIED }); assertEquals(3, now.size)
    }

    @Test fun aWrongSentenceIsCorrectedOrLeftOut() = runBlocking {
        person(); result("kavita", 11.4, 20_000); val seen = ArrayList<String>()
        model { _, t -> seen += t; val n = Regex("\\[(\\d+)] Hemoglobin").find(seen[0])!!.groupValues[1]; if (seen.size == 1) "Your haemoglobin was 14.9 g/dL [$n]." else "Your haemoglobin was 11.4 g/dL, below the range [$n]. You should take iron tablets." }
        val all = parts.mind.ask("How is my haemoglobin?", emptyList()).toList(); val r = all.last(); assertEquals(Phase.DONE, r.phase); assertEquals(2, seen.size); assertTrue(all.any { it.phase == Phase.CHECKING }); assertTrue(r.text, r.text.startsWith("Your haemoglobin was 11.4 g/dL, below the range [")); assertFalse("no advice about medicines", "iron" in r.text); assertEquals(1, r.left); assertEquals("11.4 g/dL", r.facts.values.single().value)
    }

    @Test fun onlyConfirmedRecordsOfVisiblePeopleReachTheModel() = runBlocking {
        person(); person("Dev Example", "dev", Relation.FATHER, 1); result("kavita", 11.4, 20_000); result("dev", 9.7, 20_001); val id = (parts.documents.import(pdf()) as Imported.New).id; read(id); parts.documents.save(parts.documents.get(id)!!.copy(profileId = "kavita", title = "New")); result("kavita", 7.7, 20_100, Verification.PENDING, id)
        suspend fun text(q: String) = Prompts.ask(parts.librarian.forQuestion(q, 14_000).sources, q)
        val a = text("What was the newest haemoglobin in the family?"); assertTrue(a, "11.4" in a && "9.7" in a); assertFalse("unconfirmed", "7.7" in a)
        for (q in listOf("What is the creatinine in the report?", "Find sunrise creatinine")) assertFalse("raw print of an unchecked report", "0.82" in text(q))
        val dev = parts.people.current()["dev"]!!; parts.people.setPin(dev, "246802"); parts.people.close("dev"); parts.people.now.first { "dev" !in it.visibleIds }; val b = text("What was the newest haemoglobin of Dev?"); assertFalse("a hidden person", "9.7" in b || "Dev Example" in b)
    }

    @Test fun aQuestionGoesBeforeQuietWork() = runBlocking {
        person(); result("kavita", 11.4, 20_000); model { s, _ -> if (s == Prompts.ANSWER) "It was 11.4 g/dL [2]." else { delay(9000); "x" } }
        val quiet = launch(Dispatchers.Default) { repeat(3) { launch { parts.ai.talk("quiet", quiet = true) { say("read") } } } }; delay(700); val t = System.currentTimeMillis(); val r: Reply = parts.mind.ask("How is my haemoglobin?", emptyList()).last(); val took = System.currentTimeMillis() - t; assertEquals(Phase.DONE, r.phase); assertTrue("it took $took ms", took < 4000); quiet.cancel()
    }

    @Test fun aSummaryKnowsWhenItIsOutdated() = runBlocking {
        person(); val id = (parts.documents.import(pdf()) as Imported.New).id; read(id); parts.documents.save(parts.documents.get(id)!!.copy(profileId = "kavita", title = "Blood test")); result("kavita", 11.4, 20_000, doc = id)
        model { s, _ -> if (s == Prompts.REPORT) "The haemoglobin was 11.4 g/dL [1]." else "KIND|LAB" }; val r = parts.mind.explain(parts.documents.get(id)!!).last(); assertEquals(Phase.DONE, r.phase); val i = parts.documents.get(id)!!.insight!!; assertEquals("The haemoglobin was 11.4 g/dL.", i.summary); assertEquals(parts.mind.key(parts.labs.ofDocument(id).first()), i.from)
        result("kavita", 11.9, 20_000, doc = id); assertNotEquals(parts.mind.key(parts.labs.ofDocument(id).first()), i.from)
    }
}
