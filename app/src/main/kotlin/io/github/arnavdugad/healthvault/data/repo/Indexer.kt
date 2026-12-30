package io.github.arnavdugad.healthvault.data.repo

import io.github.arnavdugad.healthvault.core.lab.AnalyteRegistry
import io.github.arnavdugad.healthvault.core.search.RecordType
import io.github.arnavdugad.healthvault.data.db.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps the full-text index in step with the records. It lives in the same encrypted database. */
@Singleton
class Indexer @Inject constructor(private val dao: SearchDao, private val dump: DumpDao) {
    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    private fun text(vararg s: String?) = s.filterNot { it.isNullOrBlank() }.joinToString(" · ")
    private suspend fun put(id: String, vararg r: SearchRow) = dao.replace(id, r.toList())
    suspend fun remove(id: String) = dao.remove(id)

    private fun row(p: Profile) = SearchRow(RecordType.PROFILE, p.id, p.id, null, p.name, text(p.bloodGroup, p.abha, p.notes))
    private fun row(f: Fact) = SearchRow(RecordType.NOTE, f.id, f.profileId, f.day, f.title, text(f.detail), f.kind.name)
    private fun row(d: Document, pages: List<Page>) = if (d.profileId == null) null else SearchRow(RecordType.DOCUMENT, d.id, d.profileId, d.day, d.title, text(d.hospital, d.doctorName, d.notes, d.insight?.summary, d.insight?.findings?.joinToString(" · ") { it.text }) + "\n" + pages.sortedBy { it.number }.joinToString("\n") { it.text }, d.category.name)
    private fun row(l: LabResult) = AnalyteRegistry.default[l.code].let { a -> SearchRow(RecordType.LAB, l.id, l.profileId, l.day, a?.name ?: l.printedName, text(l.printedName, "${l.valueText} ${l.unit.orEmpty()}".trim(), l.lab, a?.aliases?.take(4)?.joinToString(" ")), text(l.code ?: "?", l.documentId)) }
    private fun row(m: Medication) = SearchRow(RecordType.MEDICATION, m.id, m.profileId, m.plan.startDay, text(m.name, m.strength), text(m.reason, m.instructions, m.doctorName))
    private fun row(d: Doctor) = SearchRow(RecordType.DOCTOR, d.id, null, null, d.name, text(d.specialty, d.hospital, d.phone, d.address, d.notes))
    private fun row(a: Appointment, doctor: String?) = SearchRow(RecordType.APPOINTMENT, a.id, a.profileId, day(a.at), a.title, text(doctor, a.place, a.notes, a.questions.joinToString(" ") { it.text }))
    private fun row(v: Vaccination) = SearchRow(RecordType.VACCINATION, v.id, v.profileId, v.day ?: v.dueDay, v.vaccine, text(v.place, v.batch, v.notes, "vaccine"))
    private fun row(e: Expense) = SearchRow(RecordType.EXPENSE, e.id, e.profileId, e.day, e.vendor.ifBlank { e.kind.name.lowercase() }, text(e.kind.name.lowercase(), e.note), "${e.amount}|${e.currency}")
    private fun row(p: Policy) = SearchRow(RecordType.INSURANCE, p.id, p.profileIds.firstOrNull(), p.endDay, text(p.insurer, p.plan), text(p.number, p.notes, "insurance policy"))
    private fun row(e: HealthEvent) = SearchRow(RecordType.NOTE, e.id, e.profileId, day(e.at), e.title, text(e.detail, e.doctorName, e.kind.name.lowercase()), e.kind.name)

    suspend fun profile(p: Profile) = put(p.id, row(p))
    suspend fun fact(f: Fact) = put(f.id, row(f))
    suspend fun document(d: Document, pages: List<Page>) = put(d.id, *listOfNotNull(row(d, pages)).toTypedArray())
    suspend fun lab(l: LabResult) = put(l.id, row(l))
    suspend fun medication(m: Medication) = put(m.id, row(m))
    suspend fun doctor(d: Doctor) = put(d.id, row(d))
    suspend fun appointment(a: Appointment, doctor: String?) = put(a.id, row(a, doctor))
    suspend fun vaccination(v: Vaccination) = put(v.id, row(v))
    suspend fun expense(e: Expense) = put(e.id, row(e))
    suspend fun policy(p: Policy) = put(p.id, row(p))
    suspend fun event(e: HealthEvent) = put(e.id, row(e))

    /** After a restore, or when somebody was deleted. */
    suspend fun rebuild() {
        dao.clear()
        val doctors = dump.doctors()
        dao.insert(dump.profiles().map(::row) + dump.facts().map(::row) + doctors.map(::row) + dump.medications().map(::row) + dump.vaccinations().map(::row) + dump.expenses().map(::row) + dump.policies().map(::row) + dump.events().map(::row) +
            dump.labs().filter { it.status != Verification.PENDING }.map(::row) + dump.appointments().map { a -> row(a, doctors.firstOrNull { it.id == a.doctorId }?.name) })
        dump.documents().forEach { d -> row(d, dump.pages(d.id))?.let { dao.insert(listOf(it)) } }
    }

    companion object { fun today() = LocalDate.now().toEpochDay() }
}
