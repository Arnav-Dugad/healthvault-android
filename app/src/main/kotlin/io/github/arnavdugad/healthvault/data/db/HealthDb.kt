package io.github.arnavdugad.healthvault.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.arnavdugad.healthvault.core.ai.Insight
import io.github.arnavdugad.healthvault.core.lab.Box
import io.github.arnavdugad.healthvault.core.meds.DosePlan
import io.github.arnavdugad.healthvault.core.search.RecordType
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false; coerceInputValues = true }

class Converters {
    @TypeConverter fun box(b: Box?) = b?.let { "${it.x0},${it.y0},${it.x1},${it.y1}" }
    @TypeConverter fun box(s: String?) = s?.split(',')?.map { it.toFloat() }?.let { Box(it[0], it[1], it[2], it[3]) }
    @TypeConverter fun insight(i: Insight?) = i?.let { AppJson.encodeToString(it) }
    @TypeConverter fun insight(s: String?): Insight? = s?.let { runCatching { AppJson.decodeFromString<Insight>(it) }.getOrNull() }
    @TypeConverter fun brief(b: Brief?) = b?.let { AppJson.encodeToString(it) }
    @TypeConverter fun brief(s: String?): Brief? = s?.let { runCatching { AppJson.decodeFromString<Brief>(it) }.getOrNull() }
    @TypeConverter fun plan(p: DosePlan) = AppJson.encodeToString(p)
    @TypeConverter fun plan(s: String) = AppJson.decodeFromString<DosePlan>(s)
    @TypeConverter fun checks(l: List<Check>) = AppJson.encodeToString(l)
    @TypeConverter fun checks(s: String) = AppJson.decodeFromString<List<Check>>(s)
    @TypeConverter fun ids(l: List<String>) = l.joinToString("\n")
    @TypeConverter fun idList(s: String) = if (s.isEmpty()) emptyList() else s.split('\n')
}

@Dao interface ProfileDao {
    @Query("SELECT * FROM profile ORDER BY position, createdAt") fun all(): Flow<List<Profile>>
    @Query("SELECT * FROM profile ORDER BY position, createdAt") suspend fun list(): List<Profile>
    @Query("SELECT * FROM profile WHERE id = :id") suspend fun get(id: String): Profile?
    @Upsert suspend fun save(p: Profile)
    @Query("DELETE FROM profile WHERE id = :id") suspend fun delete(id: String)
    @Query("UPDATE profile SET brief = :b WHERE id = :id") suspend fun brief(id: String, b: Brief?)
    @Query("SELECT * FROM fact ORDER BY critical DESC, title") fun facts(): Flow<List<Fact>>
    @Upsert suspend fun save(f: Fact)
    @Delete suspend fun delete(f: Fact)
    @Query("SELECT * FROM contact ORDER BY name") fun contacts(): Flow<List<EmergencyContact>>
    @Upsert suspend fun save(c: EmergencyContact)
    @Delete suspend fun delete(c: EmergencyContact)
    @Query("SELECT * FROM emergency WHERE profileId = :id") fun emergency(id: String): Flow<EmergencyCard?>
    @Upsert suspend fun save(c: EmergencyCard)
}

@Dao interface DocumentDao {
    @Query("SELECT * FROM document WHERE profileId IN (:who) ORDER BY day DESC, createdAt DESC") fun all(who: List<String>): Flow<List<Document>>
    @Query("SELECT * FROM document WHERE id = :id") fun watch(id: String): Flow<Document?>
    @Query("UPDATE document SET thumb = :t WHERE id = :id") suspend fun thumb(id: String, t: String)
    @Query("SELECT * FROM document WHERE id = :id") suspend fun get(id: String): Document?
    @Query("SELECT * FROM document WHERE profileId IS NULL ORDER BY createdAt DESC") fun inbox(): Flow<List<Document>>
    @Query("SELECT * FROM document WHERE sha256 = :hash LIMIT 1") suspend fun byHash(hash: String): Document?
    @Query("SELECT * FROM document WHERE imageHash IS NOT NULL") suspend fun hashed(): List<Document>
    @Query("SELECT * FROM document WHERE ocr IN ('PENDING','RUNNING')") suspend fun unread(): List<Document>
    @Query("SELECT id FROM document") suspend fun ids(): List<String>
    @Upsert suspend fun save(d: Document)
    @Query("UPDATE document SET ocr = :s WHERE id = :id") suspend fun ocr(id: String, s: OcrState)
    @Query("UPDATE document SET insight = :i WHERE id = :id") suspend fun insight(id: String, i: Insight?)
    @Query("UPDATE page SET seen = :s WHERE id = :id") suspend fun seen(id: String, s: String?)
    @Query("SELECT id FROM document WHERE insight IS NULL AND ocr = 'DONE' ORDER BY createdAt DESC") fun unstudied(): Flow<List<String>>
    @Query("UPDATE document SET starred = :on WHERE id = :id") suspend fun star(id: String, on: Boolean)
    @Query("DELETE FROM document WHERE id = :id") suspend fun delete(id: String)
    @Query("SELECT * FROM page WHERE documentId = :id ORDER BY number") fun pages(id: String): Flow<List<Page>>
    @Query("SELECT * FROM page WHERE documentId = :id ORDER BY number") suspend fun pageList(id: String): List<Page>
    @Query("SELECT original FROM page WHERE original IS NOT NULL UNION SELECT image FROM page WHERE image IS NOT NULL UNION SELECT file FROM document WHERE file IS NOT NULL UNION SELECT thumb FROM document WHERE thumb IS NOT NULL UNION SELECT photo FROM profile WHERE photo IS NOT NULL") suspend fun usedFiles(): List<String>
    @Upsert suspend fun savePages(p: List<Page>)
    @Query("DELETE FROM page WHERE documentId = :id") suspend fun deletePages(id: String)
}

@Dao interface LabDao {
    @Query("SELECT * FROM lab WHERE profileId IN (:who) AND status != 'PENDING' ORDER BY day DESC") fun confirmed(who: List<String>): Flow<List<LabResult>>
    @Query("SELECT * FROM lab WHERE documentId = :id ORDER BY page, rowid") fun ofDocument(id: String): Flow<List<LabResult>>
    @Query("SELECT * FROM lab WHERE documentId = :id ORDER BY page, rowid") suspend fun listOfDocument(id: String): List<LabResult>
    @Query("SELECT documentId, COUNT(*) AS n FROM lab WHERE status = 'PENDING' AND documentId IS NOT NULL AND profileId IN (:who) GROUP BY documentId") fun waiting(who: List<String>): Flow<List<Waiting>>
    @Query("SELECT * FROM lab WHERE id = :id") suspend fun get(id: String): LabResult?
    @Query("DELETE FROM lab WHERE documentId = :id AND status = 'PENDING' AND id NOT IN (:keep)") suspend fun clearPendingBut(id: String, keep: List<String>)
    @Transaction suspend fun replacePending(id: String, l: List<LabResult>) { clearPendingBut(id, l.map { it.id }); val sure = listOfDocument(id).filter { it.status != Verification.PENDING }.map { it.id }.toSet(); saveAll(l.filter { it.id !in sure }) }
    @Upsert suspend fun save(l: LabResult)
    @Upsert suspend fun saveAll(l: List<LabResult>)
    @Delete suspend fun delete(l: LabResult)
    @Query("SELECT * FROM alias") suspend fun aliases(): List<TestAlias>
    @Upsert suspend fun save(a: TestAlias)
    @Query("SELECT * FROM measurement WHERE profileId IN (:who) ORDER BY at DESC") fun measurements(who: List<String>): Flow<List<Measurement>>
    @Upsert suspend fun save(m: Measurement)
    @Delete suspend fun delete(m: Measurement)
}
data class Waiting(val documentId: String, val n: Int)

@Dao interface CareDao {
    @Query("SELECT * FROM medication WHERE profileId IN (:who) ORDER BY name") fun medications(who: List<String>): Flow<List<Medication>>
    @Query("SELECT * FROM medication WHERE endedAt IS NULL AND pausedAt IS NULL") suspend fun active(): List<Medication>
    @Query("SELECT * FROM medication WHERE id = :id") suspend fun medication(id: String): Medication?
    @Upsert suspend fun save(m: Medication)
    @Delete suspend fun delete(m: Medication)
    @Query("SELECT * FROM dose WHERE day BETWEEN :from AND :to") fun doses(from: Long, to: Long): Flow<List<Dose>>
    @Query("SELECT * FROM dose WHERE day BETWEEN :from AND :to") suspend fun doseList(from: Long, to: Long): List<Dose>
    @Query("SELECT * FROM dose WHERE medicationId = :id ORDER BY day DESC, minute DESC") fun dosesOf(id: String): Flow<List<Dose>>
    @Query("SELECT * FROM dose WHERE id = :id") suspend fun dose(id: String): Dose?
    @Upsert suspend fun save(d: Dose)
    @Query("DELETE FROM dose WHERE id = :id") suspend fun deleteDose(id: String)
    @Query("UPDATE medication SET stock = MAX(0, stock + :by) WHERE id = :id AND stock IS NOT NULL") suspend fun addStock(id: String, by: Double)

    @Query("SELECT * FROM doctor ORDER BY name") fun doctors(): Flow<List<Doctor>>
    @Query("SELECT * FROM doctor WHERE id = :id") suspend fun doctor(id: String): Doctor?
    @Upsert suspend fun save(d: Doctor)
    @Delete suspend fun delete(d: Doctor)
    @Query("SELECT * FROM appointment WHERE profileId IN (:who) ORDER BY at") fun appointments(who: List<String>): Flow<List<Appointment>>
    @Query("SELECT * FROM appointment WHERE state = 'PLANNED' AND at > :after ORDER BY at") suspend fun planned(after: Long): List<Appointment>
    @Query("SELECT * FROM appointment WHERE id = :id") suspend fun appointment(id: String): Appointment?
    @Upsert suspend fun save(a: Appointment)
    @Delete suspend fun delete(a: Appointment)
    @Query("SELECT * FROM vaccination WHERE profileId IN (:who) ORDER BY COALESCE(day, dueDay) DESC") fun vaccinations(who: List<String>): Flow<List<Vaccination>>
    @Query("SELECT * FROM vaccination WHERE day IS NULL AND dueDay IS NOT NULL") suspend fun vaccinesDue(): List<Vaccination>
    @Upsert suspend fun save(v: Vaccination)
    @Delete suspend fun delete(v: Vaccination)
    @Query("SELECT * FROM event WHERE profileId IN (:who) ORDER BY at DESC") fun events(who: List<String>): Flow<List<HealthEvent>>
    @Upsert suspend fun save(e: HealthEvent)
    @Delete suspend fun delete(e: HealthEvent)
}

@Dao interface MoneyDao {
    @Query("SELECT * FROM expense WHERE profileId IN (:who) ORDER BY day DESC") fun expenses(who: List<String>): Flow<List<Expense>>
    @Upsert suspend fun save(e: Expense)
    @Delete suspend fun delete(e: Expense)
    @Query("SELECT * FROM policy ORDER BY endDay") fun policies(): Flow<List<Policy>>
    @Query("SELECT * FROM policy") suspend fun policyList(): List<Policy>
    @Upsert suspend fun save(p: Policy)
    @Delete suspend fun delete(p: Policy)
    @Query("SELECT * FROM claim WHERE profileId IN (:who) ORDER BY day DESC") fun claims(who: List<String>): Flow<List<Claim>>
    @Upsert suspend fun save(c: Claim)
    @Delete suspend fun delete(c: Claim)
}

data class SearchHit(val type: RecordType, val refId: String, val profileId: String?, val day: Long?, val title: String, val snippet: String, val extra: String)

@Dao interface SearchDao {
    /** [who] holds only people whose records may be shown now, so a locked profile can never turn up in a result. */
    @Query("""SELECT type, refId, profileId, day, title, snippet(search, char(2), char(3), '…', -1, 18) AS snippet, extra FROM search
        WHERE search MATCH :match AND (profileId IS NULL OR profileId IN (:who)) ORDER BY day DESC LIMIT :limit""")
    suspend fun match(match: String, who: List<String>, limit: Int): List<SearchHit>
    @Query("""SELECT type, refId, profileId, day, title, substr(body, 1, 140) AS snippet, extra FROM search
        WHERE type IN (:types) AND (profileId IS NULL OR profileId IN (:who)) ORDER BY day DESC LIMIT :limit""")
    suspend fun browse(types: List<RecordType>, who: List<String>, limit: Int): List<SearchHit>
    @Query("SELECT DISTINCT title FROM search") suspend fun titles(): List<String>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(r: List<SearchRow>)
    @Query("DELETE FROM search WHERE refId = :id") suspend fun remove(id: String)
    @Query("DELETE FROM search") suspend fun clear()
    @Query("SELECT COUNT(*) FROM search") suspend fun count(): Int
    @Transaction suspend fun replace(id: String, rows: List<SearchRow>) { remove(id); if (rows.isNotEmpty()) insert(rows) }
}

/** Whole tables, for backup and restore. */
@Dao interface DumpDao {
    @Query("SELECT * FROM profile") suspend fun profiles(): List<Profile>
    @Query("SELECT * FROM fact") suspend fun facts(): List<Fact>
    @Query("SELECT * FROM contact") suspend fun contacts(): List<EmergencyContact>
    @Query("SELECT * FROM document") suspend fun documents(): List<Document>
    @Query("SELECT * FROM page WHERE documentId = :id") suspend fun pages(id: String): List<Page>
    @Query("SELECT * FROM lab") suspend fun labs(): List<LabResult>
    @Query("SELECT * FROM alias") suspend fun aliases(): List<TestAlias>
    @Query("SELECT * FROM measurement") suspend fun measurements(): List<Measurement>
    @Query("SELECT * FROM medication") suspend fun medications(): List<Medication>
    @Query("SELECT * FROM dose") suspend fun doses(): List<Dose>
    @Query("SELECT * FROM doctor") suspend fun doctors(): List<Doctor>
    @Query("SELECT * FROM appointment") suspend fun appointments(): List<Appointment>
    @Query("SELECT * FROM vaccination") suspend fun vaccinations(): List<Vaccination>
    @Query("SELECT * FROM expense") suspend fun expenses(): List<Expense>
    @Query("SELECT * FROM policy") suspend fun policies(): List<Policy>
    @Query("SELECT * FROM claim") suspend fun claims(): List<Claim>
    @Query("SELECT * FROM event") suspend fun events(): List<HealthEvent>
    @Query("SELECT * FROM emergency") suspend fun emergencies(): List<EmergencyCard>
    @Query("SELECT * FROM gone") suspend fun gone(): List<Gone>
    @Query("DELETE FROM gone WHERE id IN (:ids)") suspend fun back(ids: List<String>)
    @Query("DELETE FROM dose WHERE id IN (:ids)") suspend fun dropDoses(ids: List<String>)
    @Query("DELETE FROM lab WHERE id IN (:ids) AND status = 'PENDING'") suspend fun dropWaiting(ids: List<String>)
    @Upsert suspend fun putProfiles(l: List<Profile>)
    @Upsert suspend fun putFacts(l: List<Fact>)
    @Upsert suspend fun putContacts(l: List<EmergencyContact>)
    @Upsert suspend fun putDocuments(l: List<Document>)
    @Upsert suspend fun putPages(l: List<Page>)
    @Upsert suspend fun putLabs(l: List<LabResult>)
    @Upsert suspend fun putAliases(l: List<TestAlias>)
    @Upsert suspend fun putMeasurements(l: List<Measurement>)
    @Upsert suspend fun putMedications(l: List<Medication>)
    @Upsert suspend fun putDoses(l: List<Dose>)
    @Upsert suspend fun putDoctors(l: List<Doctor>)
    @Upsert suspend fun putAppointments(l: List<Appointment>)
    @Upsert suspend fun putVaccinations(l: List<Vaccination>)
    @Upsert suspend fun putExpenses(l: List<Expense>)
    @Upsert suspend fun putPolicies(l: List<Policy>)
    @Upsert suspend fun putClaims(l: List<Claim>)
    @Upsert suspend fun putEvents(l: List<HealthEvent>)
    @Upsert suspend fun putEmergencies(l: List<EmergencyCard>)
}

@Database(version = HealthDb.VERSION, exportSchema = true, entities = [Profile::class, Fact::class, EmergencyContact::class, Document::class, Page::class, LabResult::class, TestAlias::class, Measurement::class, Medication::class, Dose::class,
    Doctor::class, Appointment::class, Vaccination::class, Expense::class, Policy::class, Claim::class, HealthEvent::class, EmergencyCard::class, SearchRow::class, Gone::class])
@TypeConverters(Converters::class)
abstract class HealthDb : RoomDatabase() {
    abstract fun profiles(): ProfileDao
    abstract fun documents(): DocumentDao
    abstract fun labs(): LabDao
    abstract fun care(): CareDao
    abstract fun money(): MoneyDao
    abstract fun search(): SearchDao
    abstract fun dump(): DumpDao
    companion object {
        const val VERSION = 3
        /** Every schema change adds one here. There is no destructive fallback: records are never thrown away to upgrade. */
        val MIGRATIONS: Array<Migration> = arrayOf(object : Migration(1, 2) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE profile ADD COLUMN brief TEXT"); db.execSQL("ALTER TABLE document ADD COLUMN insight TEXT"); db.execSQL("ALTER TABLE page ADD COLUMN seen TEXT") } },
            object : Migration(2, 3) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("CREATE TABLE IF NOT EXISTS `gone` (`id` TEXT NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`id`))"); TRIGGERS.forEach(db::execSQL) } })
        /**
         * Every deletion leaves a mark, whichever way it happens. Results nobody has confirmed are replaced all the time and leave none,
         * and neither do the doses of a medicine that is deleted with them.
         */
        val TRIGGERS: List<String> = listOf("document", "lab", "measurement", "medication", "dose", "doctor", "appointment", "vaccination", "expense", "policy", "claim", "event", "fact", "contact").map { t ->
            val only = when (t) { "lab" -> "WHEN OLD.status != 'PENDING' "; "dose" -> "WHEN EXISTS (SELECT 1 FROM medication WHERE id = OLD.medicationId) "; else -> "" }
            "CREATE TRIGGER IF NOT EXISTS gone_$t AFTER DELETE ON `$t` ${only}BEGIN INSERT OR REPLACE INTO gone(id, at) VALUES (OLD.id, CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)); END"
        }
        val MARKS = object : Callback() { override fun onCreate(db: SupportSQLiteDatabase) = TRIGGERS.forEach(db::execSQL) }
    }
}
