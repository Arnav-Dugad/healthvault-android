package io.github.arnavdugad.healthvault.core.assistant

import io.github.arnavdugad.healthvault.core.lab.AnalyteRegistry
import io.github.arnavdugad.healthvault.core.search.Person
import io.github.arnavdugad.healthvault.core.search.Query
import io.github.arnavdugad.healthvault.core.search.QueryParser
import io.github.arnavdugad.healthvault.core.search.RecordType
import java.time.LocalDate

enum class Intent { LATEST_RESULT, PREVIOUS_RESULT, LAST_TESTED, REPORTS_WITH, LIST, MEDICATIONS, APPOINTMENTS, SPENDING, SUMMARY, EXPLAIN, TREATMENT, DIAGNOSIS, URGENT, SEARCH }

data class Plan(val intent: Intent, val query: Query, val term: String? = null)

/** Decides what a question wants. Plain rules, so that the same question always gets the same kind of answer. */
class Planner(registry: AnalyteRegistry = AnalyteRegistry.default) {
    private val parser = QueryParser(registry)

    fun plan(text: String, people: List<Person>, today: LocalDate): Plan {
        val t = text.lowercase().replace('’', '\'')
        val q = parser.parse(text, people, today)
        val explain = Regex("(?:what (?:is|are|does)|meaning of|means?|explain|define|full form of|stands? for)\\b").containsMatchIn(t)
        val ownRecord = Regex("\\b(my|mine|our|last|latest|previous|recent|result|father|mother|mom|dad|wife|husband|son|daughter)\\b").containsMatchIn(t) || q.people.isNotEmpty()
        val term = if (explain) glossaryTerm(text) else null
        val intent = when {
            URGENT.containsMatchIn(t) -> Intent.URGENT
            TREAT.containsMatchIn(t) -> Intent.TREATMENT
            DIAGNOSE.containsMatchIn(t) -> Intent.DIAGNOSIS
            term != null && !ownRecord -> Intent.EXPLAIN
            Regex("summar|medical history|overview|prepare .*appointment").containsMatchIn(t) -> Intent.SUMMARY
            q.analytes.isNotEmpty() && Regex("which|reports? (?:that )?(?:contain|with|have)|how many").containsMatchIn(t) -> Intent.REPORTS_WITH
            q.analytes.isNotEmpty() && Regex("\\bwhen\\b|how long ago").containsMatchIn(t) -> Intent.LAST_TESTED
            q.analytes.isNotEmpty() && Regex("previous|before (?:that|last)|second last|earlier").containsMatchIn(t) -> Intent.PREVIOUS_RESULT
            q.analytes.isNotEmpty() && q.categories.isEmpty() -> Intent.LATEST_RESULT
            RecordType.EXPENSE in q.types -> Intent.SPENDING
            RecordType.MEDICATION in q.types && q.terms.isEmpty() -> Intent.MEDICATIONS
            RecordType.APPOINTMENT in q.types || Regex("next (?:visit|appointment)|follow.?up").containsMatchIn(t) -> Intent.APPOINTMENTS
            q.categories.isNotEmpty() || RecordType.DOCUMENT in q.types -> Intent.LIST
            term != null -> Intent.EXPLAIN
            else -> Intent.SEARCH
        }
        return Plan(intent, q, term)
    }

    companion object {
        private val URGENT = Regex("chest pain|can'?t breathe|cannot breathe|difficulty breathing|unconscious|suicid|kill myself|overdos|stroke now|severe bleeding|seizure now|heart attack")
        private val TREAT = Regex("should (?:i|he|she|we|they|my \\w+) (?:\\w+ ){0,2}(?:take|stop|start|skip|increase|reduce|change|double|continue|give)|can (?:i|he|she|we) (?:\\w+ )?(?:take|stop|skip|double|increase|reduce|mix)|(?:what|which) (?:medicine|medication|tablet|drug|dose|dosage)s? (?:should|can|to|is best|for)|how much .* (?:take|give)|(?:cure|treat|treatment) (?:for|my)|is it safe to|missed (?:a |my )?dose")
        private val DIAGNOSE = Regex("do i have|does (?:he|she|my \\w+) have (?:a |an )?(?:disease|cancer|diabetes|infection|problem)|am i (?:sick|ill|diabetic|anemic|anaemic|healthy|ok|okay|fine)|is (?:this|it|that|my .*) (?:serious|dangerous|normal|bad|cancer)|what(?:'s| is) wrong|diagnos")

        val glossary: Map<String, String> by lazy {
            Planner::class.java.getResourceAsStream("/lab/glossary.tsv")!!.bufferedReader().useLines { l -> l.filter { it.contains('\t') }.associate { it.substringBefore('\t') to it.substringAfter('\t') } }
        }

        fun glossaryTerm(text: String): String? {
            val tokens = text.split(Regex("[\\s?.,!\"']+")).filter { it.isNotBlank() }
            // Capitals first: "What does MR mean" is about MR, and "as" in a sentence is not AS.
            tokens.firstOrNull { t -> t.length > 1 && t.any(Char::isUpperCase) && t.uppercase() in glossary && t.count(Char::isUpperCase) >= t.count(Char::isLetter) / 2.0 }?.let { return it.uppercase() }
            val common = setOf("AS", "AR", "MR", "TR", "HS", "AC", "PC", "IM", "PO", "CAP", "TAB", "OD", "HR", "STAT", "DM", "MI")
            return tokens.firstOrNull { it.uppercase() in glossary && it.uppercase() !in common }?.uppercase()
                ?: Regex("(?:what (?:is|does)|meaning of|explain|define|full form of)\\s+(?:the )?(?:abbreviation |term )?(\\S+?)(?:\\s+(?:mean|means|stand|stands).*)?[?.]?$", RegexOption.IGNORE_CASE).find(text.trim())?.groupValues?.get(1)?.uppercase()?.takeIf { it in glossary }
        }
    }
}
