package io.github.arnavdugad.healthvault.data.repo

import io.github.arnavdugad.healthvault.core.ai.ResultReader
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.*
import io.github.arnavdugad.healthvault.data.db.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

val LabResult.range: RefRange? get() = rangeText?.let { RefRange(it, low, high, lowOpen, highOpen) }
val LabResult.rangeStatus: RangeStatus get() = range?.status(value, comparator, valueText) ?: RangeStatus.UNKNOWN
val LabResult.analyte: Analyte? get() = AnalyteRegistry.default[code]
val LabResult.name: String get() = analyte?.name ?: printedName
val LabResult.shortName: String get() = analyte?.shortName ?: printedName
val LabResult.date: LocalDate get() = LocalDate.ofEpochDay(day)
/** Tests the registry does not know still form a series of their own, by their printed name. */
val LabResult.seriesKey: String get() = code ?: "?" + AnalyteRegistry.normalise(printedName)
val LabResult.warningSet: Set<LabWarning> get() = warnings.split(',').mapNotNull { w -> LabWarning.entries.firstOrNull { it.name == w } }.toSet()
fun LabResult.point() = value?.let { TrendPoint(id, date, it, unit, range, lab.ifBlank { null }, documentId, method, comparator) }

@Singleton
class Labs @Inject constructor(private val dao: LabDao, private val documents: Documents, private val people: People, private val index: Indexer) {
    /** Only results somebody has confirmed. Unconfirmed ones never reach a chart, a comparison or a summary. */
    val confirmed: Flow<List<LabResult>> = people.now.flatMapLatest { dao.confirmed(it.ids) }
    val waiting: Flow<List<Waiting>> = people.now.flatMapLatest { dao.waiting(it.ids) }
    val measurements: Flow<List<Measurement>> = people.now.flatMapLatest { dao.measurements(it.ids) }
    fun ofDocument(id: String) = dao.ofDocument(id)
    suspend fun get(id: String) = dao.get(id)

    /** Reads the pages anew. A filed lab report is searched for results again as well. */
    suspend fun reread(id: String): Int { forgetRemoved(id); documents.read(id, fresh = true); val d = documents.get(id) ?: return 0; return if (d.profileId != null && (d.category == DocCategory.LAB || dao.listOfDocument(id).isNotEmpty())) extract(d) else 0 }

    private val removed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun forgetRemoved(document: String) { removed.removeIf { it.startsWith(document) } }

    /**
     * Reads results out of a filed document and leaves them waiting for confirmation. Returns how many there are.
     * What the model has read on a page so far is brought together with it. The same print always gets the same id, so this can run
     * again after every page the model has read, while the user is already checking.
     */
    suspend fun extract(d: Document): Int {
        val who = d.profileId ?: return 0
        val layouts = documents.layouts(d.id)
        val learned = dao.aliases().associate { it.printed to it.code }
        val found = withContext(Dispatchers.Default) { val names = if (learned.isEmpty()) AnalyteRegistry.default else AnalyteRegistry.load(learned); val sex = people.get(who)?.sex
            documents.pageList(d.id).filter { it.seen != null && it.number < layouts.size }.fold(LabParser(names).parse(layouts, sex)) { all, p -> ResultReader.merge(all, ResultReader.parse(p.seen!!), layouts[p.number], p.number, names, sex) } }
        val known = dao.listOfDocument(d.id).filter { it.status != Verification.PENDING }.map { (it.code ?: AnalyteRegistry.normalise(it.printedName)) + it.page }.toSet()
        val rows = found.filter { (it.analyte?.code ?: AnalyteRegistry.normalise(it.printedName)) + it.page !in known }.map { f ->
            LabResult(id = id(d.id, f), profileId = who, documentId = d.id, page = f.page, box = f.box, printedName = f.printedName, code = f.analyte?.code, specimen = f.specimen, valueText = f.valueText, value = f.value, comparator = f.comparator, unit = f.unit,
                rangeText = f.range?.text?.replace(Regex("(?<=\\d)\\s*[-–]\\s*(?=\\d)"), " – "), low = f.range?.low, high = f.range?.high, lowOpen = f.range?.lowOpen ?: false, highOpen = f.range?.highOpen ?: false, printedFlag = f.printedFlag, method = f.method,
                day = (f.date?.toEpochDay() ?: d.day), lab = d.hospital, confidence = f.confidence, warnings = f.warnings.joinToString(","), sourceText = f.sourceText, section = f.section)
        }
        val fresh = rows.distinctBy { it.id }.filter { it.documentId + it.id !in removed }; dao.replacePending(d.id, fresh)
        return fresh.size
    }

    private fun id(document: String, f: LabFinding) = java.util.UUID.nameUUIDFromBytes("$document|${f.page}|${f.analyte?.code ?: AnalyteRegistry.normalise(f.printedName)}|${f.valueText}|${f.specimen}".toByteArray()).toString()

    suspend fun confirm(l: LabResult) { val v = l.copy(status = if (l.status == Verification.MANUAL) l.status else Verification.VERIFIED, updatedAt = System.currentTimeMillis()); dao.save(v); index.lab(v) }
    suspend fun confirmAll(l: List<LabResult>) = l.forEach { confirm(it) }
    suspend fun save(l: LabResult, learn: Boolean) {
        val before = dao.get(l.id)
        if (learn && l.code != null && before?.code != l.code && l.printedName.isNotBlank()) dao.save(TestAlias(l.printedName, l.code))
        l.documentId?.let { removed -= it + l.id }; if (l.status == Verification.PENDING) dao.save(l) else confirm(l)
    }
    suspend fun delete(l: LabResult) { l.documentId?.let { removed += it + l.id }; dao.delete(l); index.remove(l.id) }
    suspend fun save(m: Measurement) = dao.save(m.copy(updatedAt = System.currentTimeMillis()))
    suspend fun delete(m: Measurement) = dao.delete(m)
}
