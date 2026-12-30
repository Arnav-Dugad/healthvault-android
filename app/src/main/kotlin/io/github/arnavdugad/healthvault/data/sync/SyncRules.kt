package io.github.arnavdugad.healthvault.data.sync

import io.github.arnavdugad.healthvault.data.backup.Merge
import io.github.arnavdugad.healthvault.data.backup.RestoreReport
import io.github.arnavdugad.healthvault.data.backup.Snapshot
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.core.search.Relation

/** What a sync changes on this phone. */
class Outcome(val write: Snapshot, val report: RestoreReport, val undone: List<String>, val settled: List<String>, val arrived: List<String>, val changed: Set<String>)

/**
 * What happens when two phones compare notes. The newer of two versions wins. Nothing is deleted on the other phone, and what
 * was deleted here does not come back unless it was changed over there afterwards. Everything here is pure, so that it can be
 * worked out twice: once to know which files are needed, and once more when they have arrived.
 */
object SyncRules {
    fun rename(s: Snapshot, ids: Map<String, String>): Snapshot {
        if (ids.isEmpty()) return s
        fun r(id: String) = ids[id] ?: id
        return s.copy(profiles = s.profiles.map { it.copy(id = r(it.id)) }, facts = s.facts.map { it.copy(profileId = r(it.profileId)) }, contacts = s.contacts.map { it.copy(profileId = r(it.profileId)) }, documents = s.documents.map { it.copy(profileId = it.profileId?.let(::r)) }, labs = s.labs.map { it.copy(profileId = r(it.profileId)) },
            measurements = s.measurements.map { it.copy(profileId = r(it.profileId)) }, medications = s.medications.map { it.copy(profileId = r(it.profileId)) }, appointments = s.appointments.map { it.copy(profileId = r(it.profileId)) }, vaccinations = s.vaccinations.map { it.copy(profileId = r(it.profileId)) }, expenses = s.expenses.map { it.copy(profileId = r(it.profileId)) },
            policies = s.policies.map { it.copy(profileIds = it.profileIds.map(::r).distinct()) }, claims = s.claims.map { it.copy(profileId = r(it.profileId)) }, events = s.events.map { it.copy(profileId = r(it.profileId)) }, emergencies = s.emergencies.map { it.copy(profileId = r(it.profileId)) })
    }

    private fun name(d: Doctor) = d.name.lowercase().replace(Regex("^\\s*(dr|doctor|prof)\\b\\.?\\s*"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    private fun phone(d: Doctor) = d.phone.filter(Char::isDigit).takeLast(10)

    /**
     * [gone] is what was deleted here and when, [undone] the doses whose entry was taken back over there. [file] turns the name a file has
     * on the other phone into the one it has here; it is asked only for files that are really needed.
     */
    fun merge(here: Snapshot, there: Snapshot, gone: Map<String, Long>, undone: Map<String, Long>, file: (String) -> String?): Outcome {
        val known = here.profiles.associateBy { it.id }
        // Doctors carry no person. The same one entered on both phones is recognised by name.
        val mine = here.doctors.map { it.id }.toSet(); val byName = here.doctors.groupBy(::name)
        val twins = there.doctors.filter { it.id !in mine }.mapNotNull { d -> byName[name(d)]?.singleOrNull()?.takeIf { phone(it).isEmpty() || phone(d).isEmpty() || phone(it) == phone(d) }?.let { d.id to it.id } }.toMap()
        fun doc(id: String?) = id?.let { twins[it] ?: it }
        fun <T> alive(l: List<T>, old: List<T>, id: (T) -> String, who: (T) -> String?, at: (T) -> Long): List<T> { val present = old.mapTo(HashSet(), id); return l.filter { x -> id(x) in present || who(x) !in known || (gone[id(x)] ?: Long.MIN_VALUE) < at(x) } }

        val documents = alive(there.documents, here.documents, { it.id }, { it.profileId }, { it.updatedAt }).map { it.copy(doctorId = doc(it.doctorId)) }
        val oldDocs = here.documents.associateBy { it.id }; val newDocs = documents.filter { it.id !in oldDocs }.mapTo(HashSet()) { it.id }
        // A result somebody has confirmed always counts more than one that is still waiting, on either phone.
        val oldLabs = here.labs.associateBy { it.id }; val lost = there.documents.mapTo(HashSet()) { it.id } - documents.mapTo(HashSet()) { it.id }
        val labs = there.labs.filter { l -> l.documentId !in lost && (l.documentId in newDocs || l.id in oldLabs || l.profileId !in known || (gone[l.id] ?: Long.MIN_VALUE) < l.updatedAt) }.mapNotNull { l -> val o = oldLabs[l.id]
            when { l.status == Verification.PENDING -> l.takeIf { it.documentId in newDocs }; o?.status == Verification.PENDING -> l.copy(updatedAt = maxOf(l.updatedAt, o.updatedAt + 1)); else -> l } }
        val meds = alive(there.medications, here.medications, { it.id }, { it.profileId }, { it.updatedAt }).map { it.copy(doctorId = doc(it.doctorId)) }
        val medPerson = (here.medications + there.medications).associate { it.id to it.profileId }
        val dropped = here.doses.filter { (undone[it.id] ?: Long.MIN_VALUE) >= it.at }.map { it.id }; val base = here.copy(doses = here.doses.filter { it.id !in dropped })
        val doses = alive(there.doses, base.doses, { it.id }, { medPerson[it.medicationId] }, { it.at })
        val oldPages = here.pages.associateBy { it.documentId to it.number }
        val pages = there.pages.map { p -> oldPages[p.documentId to p.number]?.let { o -> p.copy(id = o.id, original = o.original, image = o.image) } ?: p }

        val incoming = there.copy(doctors = alive(there.doctors.filter { it.id !in twins }, here.doctors, { it.id }, { here.profiles.firstOrNull()?.id }, { it.updatedAt }), documents = documents, labs = labs, medications = meds, doses = doses, pages = pages,
            facts = alive(there.facts, here.facts, { it.id }, { it.profileId }, { it.updatedAt }), contacts = alive(there.contacts, here.contacts, { it.id }, { it.profileId }, { it.updatedAt }), measurements = alive(there.measurements, here.measurements, { it.id }, { it.profileId }, { it.updatedAt }),
            appointments = alive(there.appointments, here.appointments, { it.id }, { it.profileId }, { it.updatedAt }).map { it.copy(doctorId = doc(it.doctorId)) }, vaccinations = alive(there.vaccinations, here.vaccinations, { it.id }, { it.profileId }, { it.updatedAt }), expenses = alive(there.expenses, here.expenses, { it.id }, { it.profileId }, { it.updatedAt }),
            policies = alive(there.policies, here.policies, { it.id }, { p -> p.profileIds.firstOrNull { it in known } }, { it.updatedAt }), claims = alive(there.claims, here.claims, { it.id }, { it.profileId }, { it.updatedAt }), events = alive(there.events, here.events, { it.id }, { it.profileId }, { it.updatedAt }))
        val (plan, report) = Merge.plan(base, incoming)

        // What a person is to the owner of a phone, their PIN and their colour belong to that phone.
        val arrived = plan.profiles.filter { it.id !in known }.map { it.id }; val hues = here.profiles.map { it.hue }.toMutableList(); var place = (here.profiles.maxOfOrNull { it.position } ?: -1)
        val profiles = plan.profiles.map { p -> val o = known[p.id]
            if (o != null) p.copy(relation = o.relation, pin = o.pin, hue = o.hue, position = o.position, consent = o.consent, consentAt = o.consentAt, createdAt = o.createdAt, brief = o.brief, photo = p.photo?.let(file), primaryDoctorId = doc(p.primaryDoctorId))
            else p.copy(relation = Relation.OTHER, hue = (if (p.hue in hues) (0..7).minBy { h -> hues.count { it == h } } else p.hue).also { hues += it }, position = ++place, consent = if (p.consent == Consent.SELF) Consent.GIVEN else p.consent, photo = p.photo?.let(file), primaryDoctorId = doc(p.primaryDoctorId)) }
        val docs = plan.documents.map { d -> val o = oldDocs[d.id]
            if (o != null) d.copy(file = o.file, thumb = o.thumb, insight = o.insight ?: d.insight, starred = o.starred, ocr = o.ocr) else d.copy(file = d.file?.let(file), thumb = d.thumb?.let(file), ocr = if (d.ocr == OcrState.RUNNING) OcrState.PENDING else d.ocr) }
        val readPages = plan.pages.map { p -> if (p.documentId in oldDocs) p else p.copy(original = p.original?.let(file), image = p.image?.let(file)) }

        // Each phone knows only some of the people a policy covers. Together they know all of them.
        val theirs = there.policies.associateBy { it.id }; val written = plan.policies.associateBy { it.id }
        val policies = (written.values + here.policies.filter { it.id !in written && it.id in theirs }).mapNotNull { p -> val all = (here.policies.firstOrNull { it.id == p.id }?.profileIds.orEmpty() + theirs.getValue(p.id).profileIds).distinct(); if (p.id in written || all.toSet() != p.profileIds.toSet()) p.copy(profileIds = all) else null }

        // The stock is counted down by doses the phone whose entry is kept has not heard of yet, and back up by those taken back.
        val after = base.doses.associateBy { it.id } + plan.doses.associateBy { it.id }; val wonMeds = plan.medications.associateBy { it.id }
        fun taken(l: Collection<Dose>, m: Medication) = l.filter { it.medicationId == m.id && it.state == DoseState.TAKEN && it.at > m.updatedAt }.sumOf { it.amount }
        val medications = (plan.medications + here.medications.filter { it.id !in wonMeds }).mapNotNull { m -> val won = m.id in wonMeds; val stock = m.stock ?: return@mapNotNull m.takeIf { won }
            val by = taken(after.values, m) - taken(if (won) there.doses else here.doses, m); if (won || by != 0.0) m.copy(stock = (stock - by).coerceAtLeast(0.0)) else null }

        val write = Merge.clean(plan.copy(profiles = profiles, documents = docs, pages = readPages, policies = policies, medications = medications), known.keys, oldDocs.keys, here.medications.mapTo(HashSet()) { it.id }, here.policies.mapTo(HashSet()) { it.id })
        // Everything on a report was confirmed over there, so what is still waiting for the same report here has been dealt with.
        val confirmed = there.labs.filter { it.documentId in oldDocs }.groupBy { it.documentId }.filterValues { l -> l.none { it.status == Verification.PENDING } }; val sure = there.labs.mapTo(HashSet()) { it.id }
        val settled = here.labs.filter { it.status == Verification.PENDING && it.documentId in confirmed && it.id !in sure }.map { it.id }
        return Outcome(write, report, dropped, settled, arrived, touched(write, medPerson))
    }

    /** Who has something new, for the last page of the sync. */
    private fun touched(s: Snapshot, meds: Map<String, String>): Set<String> = (s.profiles.map { it.id } + s.documents.mapNotNull { it.profileId } + s.labs.map { it.profileId } + s.facts.map { it.profileId } + s.contacts.map { it.profileId } + s.measurements.map { it.profileId } + s.medications.map { it.profileId } + s.doses.mapNotNull { meds[it.medicationId] } +
        s.appointments.map { it.profileId } + s.vaccinations.map { it.profileId } + s.expenses.map { it.profileId } + s.claims.map { it.profileId } + s.events.map { it.profileId }).toSet()
}
