package io.github.arnavdugad.healthvault

import android.database.sqlite.SQLiteDatabase
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.security.Keys
import io.github.arnavdugad.healthvault.security.PinCheck
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** Encryption at rest and who may see what. */
class VaultTest {
    @Before fun start() = fresh()

    @Test fun nothingReadableLiesOnTheDisk() = runBlocking {
        person("Zebulon Example"); val s = parts.vault.put { it.write("Zebulon private words".toByteArray()) }
        parts.db.query("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        val hits = app.dataDir.walkTopDown().filter { it.isFile && it.length() < 60_000_000 && !it.path.contains("/code_cache/") }.filter { f -> val b = f.readBytes(); String(b, Charsets.ISO_8859_1).contains("Zebulon") }.map { it.name }.toList()
        assertEquals(emptyList<String>(), hits); assertEquals("Zebulon private words", parts.vault.open(s.name).use { it.readBytes().decodeToString() })
    }
    @Test fun databaseDoesNotOpenWithoutTheKey() {
        val f = app.getDatabasePath(Keys.DB_NAME); assertTrue(f.exists()); assertFalse(String(f.inputStream().use { it.readNBytes(16) }, Charsets.ISO_8859_1).startsWith("SQLite format 3"))
        assertThrows(Exception::class.java) { SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY) { }.use { d -> d.rawQuery("SELECT * FROM profile", null).use { it.moveToFirst() } } }
    }
    @Test fun aChangedFileIsRefused() {
        val s = parts.vault.put { it.write(ByteArray(300_000) { i -> i.toByte() }) }; val f = File(app.noBackupFilesDir, "").walkTopDown().plus(app.filesDir.walkTopDown()).first { it.name == s.name }
        val b = f.readBytes(); b[b.size / 2] = (b[b.size / 2].toInt() xor 1).toByte(); f.writeBytes(b); assertThrows(Exception::class.java) { parts.vault.open(s.name).use { it.readBytes() } }
        val half = parts.vault.put { it.write(ByteArray(300_000)) }; val g = File(f.parentFile, half.name); g.writeBytes(g.readBytes().copyOf(150_000)); assertThrows(Exception::class.java) { parts.vault.open(half.name).use { it.readBytes() } }
    }
    @Test fun wrongPinsSlowDownAndTheRightOneOpens() = runBlocking {
        parts.lock.setPin("493817"); assertFalse(parts.settings.now().pin!!.contains("493817"))
        repeat(4) { assertEquals(PinCheck.Wrong(4 - it), parts.lock.check("000000")) }; assertTrue(parts.lock.check("000000") is PinCheck.Wait)
        assertTrue("the right PIN must wait too", parts.lock.check("493817") is PinCheck.Wait); parts.settings.update { it.copy(waitUntil = 0) }; assertEquals(PinCheck.Ok, parts.lock.check("493817")); assertEquals(0, parts.settings.now().fails)
    }
    @Test fun aLockedPersonIsNowhereUntilTheirPin() = runBlocking {
        val a = person(); val b = person("Rohan Example", "rohan", Relation.SPOUSE, 1); parts.care.save(Doctor(name = "Dr. Sample")); parts.people.save(Fact(profileId = b.id, kind = FactKind.CONDITION, title = "Migraine sample"))
        assertEquals(1, parts.search.run("migraine").hits.size); parts.people.setPin(b, "2468"); parts.people.close(b.id); parts.people.now.first { it.visible.size == 1 }
        assertEquals(listOf(a.id), parts.people.current().visibleIds); assertEquals(0, parts.search.run("migraine").hits.size); assertTrue(parts.people.facts.first().isEmpty()); assertFalse(parts.librarian.forQuestion("summary of rohan", 9000).facts.any { it.line.contains("Migraine") })
        val locked = parts.people.get(b.id)!!; assertFalse(parts.people.open(locked, "0000")); assertTrue(parts.people.open(locked, "2468")); parts.people.now.first { it.visible.size == 2 }; assertEquals(1, parts.search.run("migraine").hits.size)
        parts.lock.lockNow(); parts.people.now.first { it.visible.size == 1 }; parts.lock.unlock()
    }
    @Test fun deletingAPersonLeavesNothingBehind() = runBlocking {
        val p = person(); val id = parts.documents.import(pdf()).id; read(id); val d = parts.documents.get(id)!!.copy(profileId = p.id, title = "Sample report"); parts.documents.save(d); parts.labs.extract(d); parts.finance.save(Expense(profileId = p.id, kind = ExpenseKind.TESTS, amount = 100, day = 20000))
        assertTrue(parts.vault.names().isNotEmpty()); parts.personEraser.erase(p.id)
        val s = parts.backup.snapshot(); assertEquals(0, s.profiles.size + s.documents.size + s.pages.size + s.labs.size + s.expenses.size); assertEquals(emptyList<String>(), parts.vault.names()); assertTrue(parts.search.run("sample").hits.isEmpty())
    }
    @Test fun aNewEmergencyCardSaysNothing() { val c = io.github.arnavdugad.healthvault.data.db.EmergencyCard("x"); assertFalse(c.showName || c.showBirth || c.showBlood); assertTrue(c.factIds.isEmpty() && c.medicationIds.isEmpty() && c.contactIds.isEmpty() && c.instructions.isEmpty()) }
}
