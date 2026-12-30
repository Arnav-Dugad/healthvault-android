package io.github.arnavdugad.healthvault.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.arnavdugad.healthvault.core.ai.Insight
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.Box
import io.github.arnavdugad.healthvault.core.lab.Sex
import io.github.arnavdugad.healthvault.core.lab.Specimen
import io.github.arnavdugad.healthvault.core.meds.DosePlan
import io.github.arnavdugad.healthvault.core.search.RecordType
import io.github.arnavdugad.healthvault.core.search.Relation
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()
private fun now() = System.currentTimeMillis()

/** Days are epoch days (they have no time zone). Moments are epoch milliseconds. Money is whole minor units. */

/** An overview the model has written about a person. [key] tells whether the records have changed since. */
@Serializable data class Brief(val text: String, val key: String, val at: Long, val model: String = "")

enum class Consent { SELF, GUARDIAN, GIVEN, NOT_RECORDED }

@Serializable
@Entity(tableName = "profile")
data class Profile(
    @PrimaryKey val id: String = newId(), val name: String, val relation: Relation = Relation.OTHER, val photo: String? = null,
    val birthDay: Long? = null, val sex: Sex? = null, val heightCm: Double? = null, val bloodGroup: String? = null, val abha: String? = null,
    val primaryDoctorId: String? = null, val notes: String = "", val hue: Int = 0, val pin: String? = null, val consent: Consent = Consent.NOT_RECORDED,
    val consentAt: Long? = null, val position: Int = 0, val createdAt: Long = now(), val updatedAt: Long = now(), val brief: Brief? = null,
) {
    /** Records of a locked person stay out of every list, search and widget until their own PIN is entered. */
    val locked: Boolean get() = pin != null
}

enum class FactKind { ALLERGY, CONDITION, SURGERY }

/** Allergies, conditions and surgeries, as told by the family or written by a clinician. */
@Serializable
@Entity(tableName = "fact", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId", "kind")])
data class Fact(@PrimaryKey val id: String = newId(), val profileId: String, val kind: FactKind, val title: String, val detail: String = "", val day: Long? = null, val critical: Boolean = false, val byClinician: Boolean = false, val documentId: String? = null, val updatedAt: Long = now())

@Serializable
@Entity(tableName = "contact", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId")])
data class EmergencyContact(@PrimaryKey val id: String = newId(), val profileId: String, val name: String, val relation: String = "", val phone: String, val updatedAt: Long = now())

enum class DocSource { SCAN, IMAGE, PDF }
enum class OcrState { PENDING, RUNNING, DONE, FAILED }

/**
 * [profileId] is null until somebody has said whose document this is. An imported PDF is kept untouched as [file].
 * Photographed pages keep their untouched picture in [Page.original] and the enhanced copy in [Page.image].
 */
@Serializable
@Entity(tableName = "document", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId", "day"), Index("sha256"), Index("category")])
data class Document(
    @PrimaryKey val id: String = newId(), val profileId: String? = null, val category: DocCategory = DocCategory.OTHER, val title: String = "", val hospital: String = "", val doctorName: String = "", val doctorId: String? = null,
    val day: Long, val source: DocSource, val mime: String, val file: String? = null, val thumb: String? = null, val pages: Int = 1, val bytes: Long = 0,
    val sha256: String, val imageHash: Long? = null, val ocr: OcrState = OcrState.PENDING, val notes: String = "", val starred: Boolean = false, val createdAt: Long = now(), val updatedAt: Long = now(),
    /** What the model on this phone understood of it. */ val insight: Insight? = null,
)

/** One page: its text for search and the word positions that let a result point back to its place on the page. */
@Serializable
@Entity(tableName = "page", foreignKeys = [ForeignKey(Document::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE)], indices = [Index("documentId", "number", unique = true)])
data class Page(@PrimaryKey val id: String = newId(), val documentId: String, val number: Int, val original: String? = null, val image: String? = null, val text: String = "", val layout: String? = null, val edited: Boolean = false, /** The result lines the model read on this page, as it wrote them. */ val seen: String? = null)

enum class Verification { PENDING, VERIFIED, MANUAL }

@Serializable
@Entity(tableName = "lab", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE), ForeignKey(Document::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId", "code", "day"), Index("documentId"), Index("status")])
data class LabResult(
    @PrimaryKey val id: String = newId(), val profileId: String, val documentId: String? = null, val page: Int? = null, val box: Box? = null,
    val printedName: String, val code: String? = null, val specimen: Specimen = Specimen.BLOOD, val valueText: String, val value: Double? = null, val comparator: String? = null, val unit: String? = null,
    val rangeText: String? = null, val low: Double? = null, val high: Double? = null, val lowOpen: Boolean = false, val highOpen: Boolean = false, val printedFlag: String? = null, val method: String? = null,
    val day: Long, val lab: String = "", val confidence: Double = 1.0, val warnings: String = "", val status: Verification = Verification.PENDING, val sourceText: String = "", val section: String? = null, val updatedAt: Long = now(),
)

/** Test names the user has matched by hand. The parser uses them from then on. */
@Serializable
@Entity(tableName = "alias")
data class TestAlias(@PrimaryKey val printed: String, val code: String)

enum class MeasureKind { WEIGHT, BLOOD_PRESSURE, HEART_RATE, OXYGEN, GLUCOSE, TEMPERATURE, CUSTOM }

@Serializable
@Entity(tableName = "measurement", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId", "kind", "at")])
data class Measurement(@PrimaryKey val id: String = newId(), val profileId: String, val kind: MeasureKind, val value: Double, val second: Double? = null, val unit: String, val name: String = "", val context: String = "", val note: String = "", val at: Long, val updatedAt: Long = now())

enum class Food { ANY, BEFORE, AFTER, WITH }

@Serializable
@Entity(tableName = "medication", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId")])
data class Medication(
    @PrimaryKey val id: String = newId(), val profileId: String, val name: String, val strength: String = "", val form: String = "", val instructions: String = "", val food: Food = Food.ANY, val plan: DosePlan,
    val doctorId: String? = null, val doctorName: String = "", val documentId: String? = null, val reason: String = "", val longTerm: Boolean = false, val asNeeded: Boolean = false, val reminders: Boolean = true,
    val stock: Double? = null, val refillDays: Int = 5, val pausedAt: Long? = null, val endedAt: Long? = null, val createdAt: Long = now(), val updatedAt: Long = now(),
)

enum class DoseState { TAKEN, SKIPPED, MISSED }

/** [id] is made of medication, day and minute, so one slot has one entry. */
@Serializable
@Entity(tableName = "dose", foreignKeys = [ForeignKey(Medication::class, ["id"], ["medicationId"], onDelete = ForeignKey.CASCADE)], indices = [Index("medicationId", "day"), Index("day")])
data class Dose(@PrimaryKey val id: String, val medicationId: String, val day: Long, val minute: Int, val amount: Double = 1.0, val state: DoseState, val at: Long = now())

@Serializable
@Entity(tableName = "doctor")
data class Doctor(@PrimaryKey val id: String = newId(), val name: String, val specialty: String = "", val hospital: String = "", val phone: String = "", val email: String = "", val address: String = "", val notes: String = "", val updatedAt: Long = now())

enum class VisitState { PLANNED, DONE, CANCELLED }

@Serializable
data class Check(val text: String, val done: Boolean = false)

@Serializable
@Entity(tableName = "appointment", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId", "at"), Index("doctorId")])
data class Appointment(
    @PrimaryKey val id: String = newId(), val profileId: String, val doctorId: String? = null, val title: String, val place: String = "", val at: Long, val minutes: Int = 30, val state: VisitState = VisitState.PLANNED,
    val notes: String = "", val questions: List<Check> = emptyList(), val checklist: List<Check> = emptyList(), val documentIds: List<String> = emptyList(), val remindBefore: Int = 120, val followUpDay: Long? = null, val updatedAt: Long = now(),
)

@Serializable
@Entity(tableName = "vaccination", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId")])
data class Vaccination(@PrimaryKey val id: String = newId(), val profileId: String, val vaccine: String, val dose: Int = 1, val totalDoses: Int? = null, val day: Long? = null, val dueDay: Long? = null, val place: String = "", val batch: String = "", val travel: Boolean = false, val scheduledBy: String = "", val documentId: String? = null, val notes: String = "", val updatedAt: Long = now())

enum class ExpenseKind { CONSULTATION, HOSPITAL, TESTS, PHARMACY, PREMIUM, DENTAL, OTHER }

@Serializable
@Entity(tableName = "expense", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId", "day"), Index("day")])
data class Expense(@PrimaryKey val id: String = newId(), val profileId: String, val kind: ExpenseKind, val amount: Long, val currency: String = "INR", val reimbursed: Long = 0, val vendor: String = "", val day: Long, val note: String = "", val documentId: String? = null, val claimId: String? = null, val updatedAt: Long = now())

@Serializable
@Entity(tableName = "policy")
data class Policy(@PrimaryKey val id: String = newId(), val insurer: String, val number: String = "", val plan: String = "", val profileIds: List<String> = emptyList(), val insured: Long = 0, val premium: Long = 0, val currency: String = "INR", val startDay: Long? = null, val endDay: Long? = null, val remindDays: Int = 30, val phone: String = "", val documentId: String? = null, val notes: String = "", val updatedAt: Long = now())

enum class ClaimState { DRAFT, SUBMITTED, QUERY, APPROVED, SETTLED, REJECTED }

@Serializable
@Entity(tableName = "claim", foreignKeys = [ForeignKey(Policy::class, ["id"], ["policyId"], onDelete = ForeignKey.CASCADE)], indices = [Index("policyId"), Index("profileId")])
data class Claim(@PrimaryKey val id: String = newId(), val policyId: String, val profileId: String, val number: String = "", val reason: String = "", val claimed: Long = 0, val approved: Long = 0, val state: ClaimState = ClaimState.DRAFT, val day: Long, val checklist: List<Check> = emptyList(), val notes: String = "", val updatedAt: Long = now())

enum class EventKind { SYMPTOM, HOSPITALIZATION, DIAGNOSIS, NOTE }

@Serializable
@Entity(tableName = "event", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId", "at")])
data class HealthEvent(@PrimaryKey val id: String = newId(), val profileId: String, val kind: EventKind, val title: String, val detail: String = "", val severity: Int = 0, val at: Long, val endDay: Long? = null, val doctorName: String = "", val documentId: String? = null, val updatedAt: Long = now())

/** Only what is ticked here can ever leave through the emergency card. Nothing is ticked at first. */
@Serializable
@Entity(tableName = "emergency", foreignKeys = [ForeignKey(Profile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)])
data class EmergencyCard(@PrimaryKey val profileId: String, val showName: Boolean = false, val showBirth: Boolean = false, val showBlood: Boolean = false, val factIds: List<String> = emptyList(), val medicationIds: List<String> = emptyList(), val contactIds: List<String> = emptyList(), val instructions: String = "", val instructionsBy: String = "", val updatedAt: Long = now())

/** Remembers that something was deleted on this phone, so that a sync with another phone does not bring it back. Written by triggers, see [HealthDb.TRIGGERS]. */
@Entity(tableName = "gone")
data class Gone(@PrimaryKey val id: String, val at: Long)

@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, notIndexed = ["type", "refId", "profileId", "day", "extra"])
@Entity(tableName = "search")
data class SearchRow(val type: RecordType, val refId: String, val profileId: String?, val day: Long?, val title: String, val body: String, val extra: String = "")
