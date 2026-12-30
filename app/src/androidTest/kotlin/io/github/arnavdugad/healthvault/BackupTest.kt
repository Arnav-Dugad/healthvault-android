package io.github.arnavdugad.healthvault

import android.net.Uri
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.backup.RestoreMode
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.core.ai.Insight
import io.github.arnavdugad.healthvault.core.ai.Point
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

class BackupTest {
    private val pw = "four quiet sample words".toCharArray(); private val file get() = File(app.cacheDir, "test.hvault"); private val uri get() = Uri.fromFile(file)
    @Before fun start() { fresh(); file.delete() }
    private suspend fun filled(): Pair<Profile, Profile> { val a = person(); val b = person("Dev Example", "dev", Relation.FATHER, 1); val id = parts.documents.import(pdf()).id; read(id); parts.documents.save(parts.documents.get(id)!!.copy(profileId = a.id, title = "Sample report", insight = Insight(title = "Sample report", summary = "Three tests.", next = listOf(Point("Come back in May", false))))); parts.people.save(a.copy(brief = Brief("All quiet.", "k1", 5))); parts.db.documents().seen(parts.documents.pageList(id).single().id, "Haemoglobin|11.4"); parts.finance.save(Expense(profileId = b.id, kind = ExpenseKind.PHARMACY, amount = 12_345, day = 20_000)); return a to b }

    @Test fun everythingComesBack() = runBlocking {
        filled(); val before = parts.backup.snapshot(); parts.backup.export(uri, pw, null) { }; assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("Example"))
        fresh(); assertEquals(0, parts.backup.snapshot().profiles.size); val look = parts.backup.check(uri, pw); assertEquals(2, look.manifest.people.size); assertEquals(1, look.manifest.documents)
        parts.backup.restore(uri, pw, RestoreMode.REPLACE) { }; val after = parts.backup.snapshot()
        assertEquals(before.profiles.map { it.name }.toSet(), after.profiles.map { it.name }.toSet()); assertEquals(before.expenses.map { it.amount }, after.expenses.map { it.amount }); assertEquals(before.pages.map { it.text }, after.pages.map { it.text })
        val d = after.documents.single(); assertEquals("Come back in May", d.insight?.next?.single()?.text); assertEquals("All quiet.", after.profiles.first { it.id == "kavita" }.brief?.text); assertEquals("Haemoglobin|11.4", after.pages.single().seen); assertEquals(d.bytes, parts.vault.open(d.file!!).use { it.readBytes().size }.toLong()); assertTrue(parts.search.run("sample report").hits.isNotEmpty())
    }
    @Test fun wrongPasswordAndDamageChangeNothing() = runBlocking {
        filled(); parts.backup.export(uri, pw, null) { }; val before = parts.backup.snapshot()
        assertTrue(runCatching { parts.backup.restore(uri, "another password".toCharArray(), RestoreMode.REPLACE) { } }.isFailure)
        val good = file.readBytes(); file.writeBytes(good.copyOf(good.size * 2 / 3)); assertTrue(runCatching { parts.backup.restore(uri, pw, RestoreMode.REPLACE) { } }.isFailure)
        file.writeBytes(good.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }); assertTrue(runCatching { parts.backup.restore(uri, pw, RestoreMode.REPLACE) { } }.isFailure)
        assertEquals(before, parts.backup.snapshot())
    }
    @Test fun mergingKeepsTheNewerRecordAndAddsTheRest() = runBlocking {
        val (a, _) = filled(); parts.backup.export(uri, pw, null) { }; Thread.sleep(20); parts.people.save(a.copy(name = "Kavita Changed")); val extra = person("Anaya Example", "anaya", Relation.DAUGHTER, 2); parts.personEraser.erase("dev")
        parts.backup.restore(uri, pw, RestoreMode.MERGE) { }; val s = parts.backup.snapshot(); assertEquals(setOf("Kavita Changed", "Dev Example", extra.name), s.profiles.map { it.name }.toSet()); assertEquals("not added twice", 1, s.documents.size); assertEquals(1, s.expenses.size)
    }
    @Test fun aChosenPersonTravelsAlone() = runBlocking { filled(); parts.backup.export(uri, pw, setOf("dev")) { }; fresh(); parts.backup.restore(uri, pw, RestoreMode.REPLACE) { }; val s = parts.backup.snapshot(); assertEquals(listOf("Dev Example"), s.profiles.map { it.name }); assertEquals(0, s.documents.size + s.pages.size); assertEquals(1, s.expenses.size); assertEquals(0, parts.vault.names().size) }
}
