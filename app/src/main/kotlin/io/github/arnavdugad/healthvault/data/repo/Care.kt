package io.github.arnavdugad.healthvault.data.repo

import io.github.arnavdugad.healthvault.core.meds.DoseKey
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.reminders.Reminders
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** One dose of one day. [state] is null while it is still open; a dose is called missed four hours after its time. */
data class DueDose(val medication: Medication, val day: LocalDate, val minute: Int, val amount: Double, val state: DoseState?) {
    val id get() = DoseKey.of(medication.id, day, minute)
    val at: LocalDateTime get() = day.atTime(minute / 60, minute % 60)
}
val Medication.running: Boolean get() = endedAt == null && pausedAt == null && plan.end?.let { it >= LocalDate.now() } != false
/** Doses cannot have been missed before the medicine was entered in the app. */
private val Medication.known: LocalDateTime get() = java.time.Instant.ofEpochMilli(createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()

fun dosesOn(day: LocalDate, meds: List<Medication>, log: List<Dose>, now: LocalDateTime = LocalDateTime.now()): List<DueDose> {
    val byId = log.associateBy { it.id }
    return meds.filter { !it.asNeeded }.flatMap { m ->
        val live = m.endedAt == null && m.pausedAt == null
        val planned = m.plan.dosesOn(day).mapNotNull { t ->
            val d = DueDose(m, day, t.minute, t.amount, byId[DoseKey.of(m.id, day, t.minute)]?.state)
            when { d.state != null -> d; !live -> null; now > d.at.plusHours(4) -> if (d.at < m.known) null else d.copy(state = DoseState.MISSED); else -> d }
        }
        // A dose taken before the schedule was changed is history and stays.
        planned + log.filter { it.medicationId == m.id && it.day == day.toEpochDay() && planned.none { p -> p.minute == it.minute } }.map { DueDose(m, day, it.minute, it.amount, it.state) }
    }.sortedWith(compareBy({ it.minute }, { it.medication.name }))
}

@Singleton
class Care @Inject constructor(private val dao: CareDao, private val people: People, private val index: Indexer, private val reminders: Provider<Reminders>) {
    val medications: Flow<List<Medication>> = people.now.flatMapLatest { dao.medications(it.ids) }
    val doctors: Flow<List<Doctor>> = dao.doctors()
    val appointments: Flow<List<Appointment>> = people.now.flatMapLatest { dao.appointments(it.ids) }
    val vaccinations: Flow<List<Vaccination>> = people.now.flatMapLatest { dao.vaccinations(it.ids) }
    val events: Flow<List<HealthEvent>> = people.now.flatMapLatest { dao.events(it.ids) }
    fun doses(from: LocalDate, to: LocalDate) = dao.doses(from.toEpochDay(), to.toEpochDay())
    fun dosesOf(id: String) = dao.dosesOf(id)
    fun due(day: LocalDate): Flow<List<DueDose>> = combine(medications, doses(day, day)) { m, l -> dosesOn(day, m, l) }

    suspend fun medication(id: String) = dao.medication(id)
    suspend fun save(m: Medication) { dao.save(m.copy(updatedAt = System.currentTimeMillis())); index.medication(m); reminders.get().reschedule() }
    suspend fun delete(m: Medication) { dao.delete(m); index.remove(m.id); reminders.get().reschedule() }

    /** Stock follows what is logged, and goes back when a tap is undone. */
    suspend fun log(m: Medication, day: LocalDate, minute: Int, amount: Double, state: DoseState?) {
        val id = DoseKey.of(m.id, day, minute); val old = dao.dose(id)
        if (old?.state == state) return
        if (old?.state == DoseState.TAKEN) dao.addStock(m.id, old.amount)
        if (state == null) dao.deleteDose(id) else dao.save(Dose(id, m.id, day.toEpochDay(), minute, amount, state))
        if (state == DoseState.TAKEN) dao.addStock(m.id, -amount)
        reminders.get().handled(id); reminders.get().reschedule()
    }
    suspend fun log(d: DueDose, state: DoseState?) = log(d.medication, d.day, d.minute, d.amount, state)

    suspend fun doctor(id: String) = dao.doctor(id)
    suspend fun save(d: Doctor) { dao.save(d.copy(updatedAt = System.currentTimeMillis())); index.doctor(d) }
    suspend fun delete(d: Doctor) { dao.delete(d); index.remove(d.id) }
    suspend fun appointment(id: String) = dao.appointment(id)
    suspend fun save(a: Appointment) { dao.save(a.copy(updatedAt = System.currentTimeMillis())); index.appointment(a, a.doctorId?.let { dao.doctor(it)?.name }); reminders.get().reschedule() }
    suspend fun delete(a: Appointment) { dao.delete(a); index.remove(a.id); reminders.get().reschedule() }
    suspend fun save(v: Vaccination) { dao.save(v.copy(updatedAt = System.currentTimeMillis())); index.vaccination(v) }
    suspend fun delete(v: Vaccination) { dao.delete(v); index.remove(v.id) }
    suspend fun save(e: HealthEvent) { dao.save(e.copy(updatedAt = System.currentTimeMillis())); index.event(e) }
    suspend fun delete(e: HealthEvent) { dao.delete(e); index.remove(e.id) }
}

@Singleton
class Finance @Inject constructor(private val dao: MoneyDao, private val people: People, private val index: Indexer) {
    val expenses: Flow<List<Expense>> = people.now.flatMapLatest { dao.expenses(it.ids) }
    /** A policy shows when it covers somebody who is visible, or nobody in particular. */
    val policies: Flow<List<Policy>> = combine(dao.policies(), people.now) { l, a -> l.filter { p -> p.profileIds.isEmpty() || p.profileIds.any { it in a.ids } } }
    val claims: Flow<List<Claim>> = people.now.flatMapLatest { dao.claims(it.ids) }
    suspend fun save(e: Expense) { dao.save(e.copy(updatedAt = System.currentTimeMillis())); index.expense(e) }
    suspend fun delete(e: Expense) { dao.delete(e); index.remove(e.id) }
    suspend fun save(p: Policy) { dao.save(p.copy(updatedAt = System.currentTimeMillis())); index.policy(p) }
    suspend fun delete(p: Policy) { dao.delete(p); index.remove(p.id) }
    suspend fun save(c: Claim) = dao.save(c.copy(updatedAt = System.currentTimeMillis()))
    suspend fun delete(c: Claim) = dao.delete(c)
}
