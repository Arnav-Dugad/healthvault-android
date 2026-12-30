package io.github.arnavdugad.healthvault.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.BuildConfig
import io.github.arnavdugad.healthvault.core.crypto.BackupCrypto
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.Indexer
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.reminders.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable data class PersonNote(val id: String, val name: String)
@Serializable data class Manifest(val format: Int = 1, val schema: Int, val app: String, val createdAt: Long, val people: List<PersonNote>, val documents: Int, val results: Int, val medicines: Int, val files: Int)

@Serializable
data class Snapshot(
    val profiles: List<Profile> = emptyList(), val facts: List<Fact> = emptyList(), val contacts: List<EmergencyContact> = emptyList(), val documents: List<Document> = emptyList(), val pages: List<Page> = emptyList(), val labs: List<LabResult> = emptyList(),
    val aliases: List<TestAlias> = emptyList(), val measurements: List<Measurement> = emptyList(), val medications: List<Medication> = emptyList(), val doses: List<Dose> = emptyList(), val doctors: List<Doctor> = emptyList(), val appointments: List<Appointment> = emptyList(),
    val vaccinations: List<Vaccination> = emptyList(), val expenses: List<Expense> = emptyList(), val policies: List<Policy> = emptyList(), val claims: List<Claim> = emptyList(), val events: List<HealthEvent> = emptyList(), val emergencies: List<EmergencyCard> = emptyList(),
) {
    fun files(): Set<String> = (pages.flatMap { listOf(it.original, it.image) } + documents.flatMap { listOf(it.file, it.thumb) } + profiles.map { it.photo }).filterNotNull().toSet()
}

enum class RestoreMode { MERGE, REPLACE }
data class RestorePreview(val manifest: Manifest, val alreadyHere: Int)
data class RestoreReport(val added: Int, val updated: Int, val kept: Int, val duplicates: Int)
class DamagedBackupException(m: String) : IOException(m)
class NewerBackupException : IOException("This backup was made by a newer version of HealthVault.")

/** Pure rules for bringing two sets of records together. The newer of two versions wins, and nothing is ever removed. */
object Merge {
    fun plan(here: Snapshot, there: Snapshot): Pair<Snapshot, RestoreReport> {
        var added = 0; var updated = 0; var kept = 0
        fun <T> pick(old: List<T>, new: List<T>, id: (T) -> String, time: (T) -> Long): List<T> {
            val by = old.associateBy(id)
            return new.filter { n -> val o = by[id(n)]; when { o == null -> { added++; true }; time(n) > time(o) -> { updated++; true }; else -> { kept++; false } } }
        }
        // The same report may have been imported on both phones under two ids. It is taken over once.
        val hashes = here.documents.associateBy { it.sha256 }; val ids = here.documents.map { it.id }.toSet()
        val twins = there.documents.filter { it.id !in ids && it.sha256 in hashes }.associate { it.id to hashes.getValue(it.sha256).id }
        val docs = pick(here.documents, there.documents.filter { it.id !in twins }, { it.id }, { it.updatedAt })
        val taken = docs.map { it.id }.toSet()
        fun d(id: String?) = id?.let { twins[it] ?: it }
        val s = Snapshot(
            profiles = pick(here.profiles, there.profiles, { it.id }, { it.updatedAt }), facts = pick(here.facts, there.facts, { it.id }, { it.updatedAt }).map { it.copy(documentId = d(it.documentId)) }, contacts = pick(here.contacts, there.contacts, { it.id }, { it.updatedAt }),
            documents = docs, pages = there.pages.filter { it.documentId in taken }, labs = pick(here.labs, there.labs.filter { it.documentId !in twins }, { it.id }, { it.updatedAt }),
            aliases = there.aliases.filter { a -> here.aliases.none { it.printed == a.printed } }, measurements = pick(here.measurements, there.measurements, { it.id }, { it.updatedAt }), medications = pick(here.medications, there.medications, { it.id }, { it.updatedAt }).map { it.copy(documentId = d(it.documentId)) },
            doses = pick(here.doses, there.doses, { it.id }, { it.at }), doctors = pick(here.doctors, there.doctors, { it.id }, { it.updatedAt }), appointments = pick(here.appointments, there.appointments, { it.id }, { it.updatedAt }).map { a -> a.copy(documentIds = a.documentIds.mapNotNull(::d)) },
            vaccinations = pick(here.vaccinations, there.vaccinations, { it.id }, { it.updatedAt }).map { it.copy(documentId = d(it.documentId)) }, expenses = pick(here.expenses, there.expenses, { it.id }, { it.updatedAt }).map { it.copy(documentId = d(it.documentId)) },
            policies = pick(here.policies, there.policies, { it.id }, { it.updatedAt }).map { it.copy(documentId = d(it.documentId)) }, claims = pick(here.claims, there.claims, { it.id }, { it.updatedAt }), events = pick(here.events, there.events, { it.id }, { it.updatedAt }).map { it.copy(documentId = d(it.documentId)) },
            emergencies = pick(here.emergencies, there.emergencies, { it.profileId }, { it.updatedAt }),
        )
        return s to RestoreReport(added, updated, kept, twins.size)
    }

    /** Drops rows whose person, document or medicine is missing, so that a damaged file cannot break the database. */
    fun clean(s: Snapshot, alsoPeople: Set<String> = emptySet(), alsoDocs: Set<String> = emptySet(), alsoMeds: Set<String> = emptySet(), alsoPolicies: Set<String> = emptySet()): Snapshot {
        val p = s.profiles.map { it.id }.toSet() + alsoPeople; val docs = s.documents.filter { it.profileId == null || it.profileId in p }; val d = docs.map { it.id }.toSet() + alsoDocs
        val meds = s.medications.filter { it.profileId in p }; val m = meds.map { it.id }.toSet() + alsoMeds; val pol = s.policies.map { it.id }.toSet() + alsoPolicies
        return s.copy(documents = docs, facts = s.facts.filter { it.profileId in p }, contacts = s.contacts.filter { it.profileId in p }, pages = s.pages.filter { it.documentId in d }, labs = s.labs.filter { it.profileId in p && (it.documentId == null || it.documentId in d) },
            measurements = s.measurements.filter { it.profileId in p }, medications = meds, doses = s.doses.filter { it.medicationId in m }, appointments = s.appointments.filter { it.profileId in p }, vaccinations = s.vaccinations.filter { it.profileId in p }, expenses = s.expenses.filter { it.profileId in p },
            claims = s.claims.filter { it.policyId in pol && it.profileId in p }, events = s.events.filter { it.profileId in p }, emergencies = s.emergencies.filter { it.profileId in p })
    }

    fun only(s: Snapshot, who: Set<String>): Snapshot {
        val docs = s.documents.filter { it.profileId in who }; val d = docs.map { it.id }.toSet(); val meds = s.medications.filter { it.profileId in who }; val m = meds.map { it.id }.toSet()
        val visits = s.appointments.filter { it.profileId in who }; val profiles = s.profiles.filter { it.id in who }
        val doctors = (visits.mapNotNull { it.doctorId } + meds.mapNotNull { it.doctorId } + docs.mapNotNull { it.doctorId } + profiles.mapNotNull { it.primaryDoctorId }).toSet()
        // A policy that also covers somebody else would give away that person, so only names from the selection stay in it.
        val policies = s.policies.filter { p -> p.profileIds.any { it in who } }.map { p -> p.copy(profileIds = p.profileIds.filter { it in who }) }
        return clean(s.copy(profiles = profiles, documents = docs, pages = s.pages.filter { it.documentId in d }, medications = meds, doses = s.doses.filter { it.medicationId in m }, appointments = visits, doctors = s.doctors.filter { it.id in doctors }, policies = policies))
    }
}

@Singleton
class Backup @Inject constructor(@ApplicationContext private val context: Context, private val db: HealthDb, private val vault: FileVault, private val index: Indexer, private val settings: Settings, private val reminders: Reminders) {

    suspend fun snapshot(): Snapshot = with(db.dump()) { val docs = documents(); Snapshot(profiles(), facts(), contacts(), docs, docs.flatMap { pages(it.id) }, labs(), aliases(), measurements(), medications(), doses(), doctors(), appointments(), vaccinations(), expenses(), policies(), claims(), events(), emergencies()) }

    suspend fun export(uri: Uri, password: CharArray, who: Set<String>?, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("The file cannot be written.")
        write(out, password, who, progress)
        if (who == null) settings.update { it.copy(lastBackup = System.currentTimeMillis()) }
    }

    suspend fun write(target: OutputStream, password: CharArray, who: Set<String>?, progress: (Float) -> Unit = {}, iterations: Int = BackupCrypto.ITERATIONS) {
        val all = snapshot(); val s = if (who == null) all else Merge.only(all, who); val files = s.files().filter(vault::exists)
        val m = Manifest(schema = HealthDb.VERSION, app = BuildConfig.VERSION_NAME, createdAt = System.currentTimeMillis(), people = s.profiles.map { PersonNote(it.id, it.name) }, documents = s.documents.size, results = s.labs.size, medicines = s.medications.size, files = files.size)
        ZipOutputStream(BackupCrypto.seal(password, target.buffered(1 shl 16), iterations)).use { z ->
            z.setLevel(1)
            z.putNextEntry(ZipEntry("manifest.json")); z.write(AppJson.encodeToString(m).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("records.json")); z.write(AppJson.encodeToString(s).toByteArray()); z.closeEntry()
            files.forEachIndexed { i, f -> z.putNextEntry(ZipEntry("files/$f")); vault.open(f).use { it.copyTo(z, 1 shl 16) }; z.closeEntry(); progress((i + 1f) / files.size) }
        }
    }

    private fun source(uri: Uri): InputStream = context.contentResolver.openInputStream(uri)?.buffered(1 shl 16) ?: throw IOException("The file cannot be opened.")

    /** Reads the whole file to the end, so a wrong password, a cut-off copy or a flipped bit shows up before anything changes. */
    suspend fun check(uri: Uri, password: CharArray): RestorePreview = withContext(Dispatchers.IO) { inspect(source(uri), password) }
    suspend fun inspect(input: InputStream, password: CharArray): RestorePreview {
        var manifest: Manifest? = null; var records: Snapshot? = null; val seen = HashSet<String>()
        ZipInputStream(BackupCrypto.open(password, input)).use { z ->
            while (true) { val e = z.nextEntry ?: break; when { e.name == "manifest.json" -> manifest = parse(z); e.name == "records.json" -> records = parse(z); e.name.startsWith("files/") -> { seen += e.name.removePrefix("files/"); z.skipAll() } } }
        }
        val m = manifest ?: throw DamagedBackupException("The backup has no contents list."); val r = records ?: throw DamagedBackupException("The backup has no records.")
        if (m.format > 1 || m.schema > HealthDb.VERSION) throw NewerBackupException()
        if (m.files != seen.size || !r.files().containsAll(seen)) throw DamagedBackupException("The backup is incomplete.")
        val here = db.dump().profiles().map { it.id }.toSet()
        return RestorePreview(m, r.profiles.count { it.id in here })
    }
    private inline fun <reified T> parse(z: ZipInputStream): T = try { AppJson.decodeFromString<T>(String(z.readBytes())) } catch (e: IllegalArgumentException) { throw DamagedBackupException("The backup cannot be read.") }
    private fun InputStream.skipAll() { val b = ByteArray(1 shl 16); while (read(b) >= 0) Unit }

    suspend fun restore(uri: Uri, password: CharArray, mode: RestoreMode, progress: (Float) -> Unit): RestoreReport = withContext(Dispatchers.IO) { restore({ source(uri) }, password, mode, progress) }
    suspend fun restore(open: () -> InputStream, password: CharArray, mode: RestoreMode, progress: (Float) -> Unit = {}): RestoreReport {
        val total = inspect(open(), password).manifest.files.coerceAtLeast(1)
        val before = if (mode == RestoreMode.REPLACE) vault.names() else emptyList()
        var report = RestoreReport(0, 0, 0, 0); var records: Snapshot? = null; val renamed = HashMap<String, String>()
        try {
            // Files first, under new names. Records are switched over in one transaction at the end, so a restore either happens or does not.
            ZipInputStream(BackupCrypto.open(password, open())).use { z ->
                var n = 0
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name == "records.json") records = parse<Snapshot>(z)
                    else if (e.name.startsWith("files/")) { renamed[e.name.removePrefix("files/")] = vault.put(Long.MAX_VALUE) { z.copyTo(it, 1 shl 16) }.name; progress(++n / total.toFloat()) }
                }
            }
            val r = records ?: throw DamagedBackupException("The backup has no records.")
            fun f(name: String?) = name?.let { renamed[it] }
            val incoming = r.copy(profiles = r.profiles.map { it.copy(photo = f(it.photo)) }, documents = r.documents.map { it.copy(file = f(it.file), thumb = f(it.thumb)) }, pages = r.pages.map { it.copy(original = f(it.original), image = f(it.image)) })
            db.withTransaction {
                val here = if (mode == RestoreMode.REPLACE) { wipe(); Snapshot() } else snapshot()
                val (plan, rep) = Merge.plan(here, incoming); report = rep
                val s = Merge.clean(plan, here.profiles.map { it.id }.toSet(), here.documents.map { it.id }.toSet(), here.medications.map { it.id }.toSet(), here.policies.map { it.id }.toSet())
                put(s)
                index.rebuild()
            }
        } catch (e: Throwable) { renamed.values.forEach(vault::delete); throw e }
        before.forEach(vault::delete)
        val used = db.documents().usedFiles().toSet(); renamed.values.filter { it !in used }.forEach(vault::delete)
        reminders.reschedule()
        return report
    }

    /** Writes rows as they are, in an order in which nothing points to something that is not there yet. */
    suspend fun put(s: Snapshot) { with(db.dump()) { putProfiles(s.profiles); putDocuments(s.documents); putPages(s.pages); putFacts(s.facts); putContacts(s.contacts); putLabs(s.labs); putAliases(s.aliases); putMeasurements(s.measurements); putMedications(s.medications); putDoses(s.doses); putDoctors(s.doctors)
                    putAppointments(s.appointments); putVaccinations(s.vaccinations); putExpenses(s.expenses); putPolicies(s.policies); putClaims(s.claims); putEvents(s.events); putEmergencies(s.emergencies) } }
    private suspend fun wipe() { listOf("search", "emergency", "event", "claim", "policy", "expense", "vaccination", "appointment", "doctor", "dose", "medication", "measurement", "alias", "lab", "page", "document", "contact", "fact", "profile", "gone").forEach { db.openHelper.writableDatabase.execSQL("DELETE FROM $it") } }
}
