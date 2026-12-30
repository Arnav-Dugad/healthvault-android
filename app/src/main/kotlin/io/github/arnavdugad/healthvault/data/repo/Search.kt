package io.github.arnavdugad.healthvault.data.repo

import io.github.arnavdugad.healthvault.core.search.Fts
import io.github.arnavdugad.healthvault.core.search.Query
import io.github.arnavdugad.healthvault.core.search.QueryParser
import io.github.arnavdugad.healthvault.core.search.RecordType
import io.github.arnavdugad.healthvault.core.util.Fuzzy
import io.github.arnavdugad.healthvault.data.db.SearchDao
import io.github.arnavdugad.healthvault.data.db.SearchHit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class SearchFilter(val types: Set<RecordType> = emptySet(), val who: Set<String> = emptySet(), val from: Long? = null, val to: Long? = null)
data class SearchResult(val query: Query, val hits: List<SearchHit>, val corrected: String? = null)

@Singleton
class Search @Inject constructor(private val dao: SearchDao, private val people: People) {
    private val parser = QueryParser()

    suspend fun run(text: String, filter: SearchFilter = SearchFilter(), limit: Int = 200): SearchResult = withContext(Dispatchers.Default) {
        val q = parser.parse(text, people.persons(), LocalDate.now())
        // "Urea" means the confirmed results of that test, and also every paper that mentions it.
        val papers = if (q.analytes.isEmpty() || q.types.any { it != RecordType.LAB && it != RecordType.DOCUMENT }) emptyList() else find(q.copy(analytes = emptyList(), types = setOf(RecordType.DOCUMENT)), q.named + q.terms, filter, limit).filter { it.type == RecordType.DOCUMENT }
        val first = (find(q, q.terms, filter, limit) + papers).distinctBy { it.type to it.refId }.let { l -> if (papers.isEmpty()) l else l.sortedByDescending { it.day ?: Long.MAX_VALUE }.take(q.limit ?: limit) }
        if (first.isNotEmpty() || q.terms.isEmpty()) return@withContext SearchResult(q, first)
        // Nothing found: look for the closest words that do occur in the records.
        val vocabulary = dao.titles().flatMap { it.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")) }.filter { it.length > 3 }.toSet()
        val fixed = q.terms.map { t -> if (t.length < 4) t else vocabulary.maxByOrNull { Fuzzy.similarity(it, t) }?.takeIf { Fuzzy.similarity(it, t) >= 0.7 } ?: t }
        if (fixed == q.terms) SearchResult(q, emptyList()) else SearchResult(q, find(q, fixed, filter, limit), fixed.joinToString(" "))
    }

    private suspend fun find(q: Query, terms: List<String>, f: SearchFilter, limit: Int): List<SearchHit> {
        val visible = people.current().visibleIds
        var who = if (q.people.isNotEmpty()) q.people.map { it.id }.filter { it in visible } else visible
        if (f.who.isNotEmpty()) who = who.filter { it in f.who }
        val types = when { f.types.isNotEmpty() -> f.types; q.analytes.isNotEmpty() -> q.types + RecordType.LAB; else -> q.types }
        val match = Fts.match(terms)
        val rows = if (match != null) dao.match(match, who, 600) else if (q.isEmpty) emptyList() else dao.browse((types.ifEmpty { RecordType.entries.toSet() }).toList(), who, 5000)
        val from = f.from ?: q.from?.toEpochDay(); val to = f.to ?: q.to?.toEpochDay()
        return rows.asSequence()
            .filter { types.isEmpty() || it.type in types }
            .filter { q.people.isEmpty() && f.who.isEmpty() || it.profileId != null }
            .filter { (from == null || (it.day ?: return@filter false) >= from) && (to == null || (it.day ?: return@filter false) <= to) }
            .filter { it.type != RecordType.DOCUMENT || q.categories.isEmpty() || q.categories.any { c -> c.name == it.extra } }
            .filter { it.type != RecordType.LAB || q.analytes.isEmpty() || it.extra.substringBefore(' ') in q.analytes }
            .filter { h -> if (q.minAmount == null && q.maxAmount == null) true else h.type == RecordType.EXPENSE && h.extra.substringBefore('|').toLongOrNull()?.let { a -> (q.minAmount == null || a > q.minAmount!!) && (q.maxAmount == null || a < q.maxAmount!!) } == true }
            .take(q.limit ?: limit).toList()
    }
}
