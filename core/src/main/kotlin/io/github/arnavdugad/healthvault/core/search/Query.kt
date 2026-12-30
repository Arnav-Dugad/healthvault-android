package io.github.arnavdugad.healthvault.core.search

import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.AnalyteRegistry
import io.github.arnavdugad.healthvault.core.lab.Specimen
import io.github.arnavdugad.healthvault.core.util.Dates
import io.github.arnavdugad.healthvault.core.util.Fuzzy
import io.github.arnavdugad.healthvault.core.util.Money
import java.time.LocalDate
import java.time.YearMonth

enum class RecordType { DOCUMENT, LAB, MEDICATION, APPOINTMENT, DOCTOR, EXPENSE, NOTE, VACCINATION, INSURANCE, PROFILE }
enum class Relation { SELF, FATHER, MOTHER, SPOUSE, SON, DAUGHTER, BROTHER, SISTER, GRANDFATHER, GRANDMOTHER, OTHER }

data class Person(val id: String, val name: String, val relation: Relation)

/** What a typed sentence asks for. [terms] are the words left over for full-text search. */
data class Query(
    val raw: String,
    val terms: List<String> = emptyList(),
    val types: Set<RecordType> = emptySet(),
    val categories: Set<DocCategory> = emptySet(),
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
    val people: List<Person> = emptyList(),
    val analytes: List<String> = emptyList(),
    /** The words that named those tests, to find papers that mention them without a confirmed result. */
    val named: List<String> = emptyList(),
    val limit: Int? = null,
) { val isEmpty get() = terms.isEmpty() && types.isEmpty() && categories.isEmpty() && from == null && to == null && minAmount == null && maxAmount == null && people.isEmpty() && analytes.isEmpty() }

class QueryParser(private val registry: AnalyteRegistry = AnalyteRegistry.default) {

    fun parse(raw: String, people: List<Person>, today: LocalDate): Query {
        var t = " " + raw.lowercase().replace('’', '\'').replace(Regex("[?!\"“”]"), " ").replace(Regex("\\s+"), " ") + " "
        fun take(r: Regex, use: (MatchResult) -> Boolean) { r.find(t)?.let { m -> if (use(m)) t = t.removeRange(m.range).let { it.substring(0, m.range.first) + " " + it.substring(m.range.first) } } }

        var min: Long? = null; var max: Long? = null; var limit: Int? = null; var from: LocalDate? = null; var to: LocalDate? = null
        val money = "((?:₹|rs\\.?|inr)?\\s*\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|lakhs?|thousand)?(?:\\s*(?:rupees|rs))?(?=\\s)"
        fun amount(m: MatchResult, i: Int) = Money.parse(m.groupValues[i])?.let { it * when (m.groupValues[i + 1]) { "k", "thousand" -> 1000; "lakh", "lakhs" -> 100000; else -> 1 } }
        take(Regex(" between $money and $money")) { m -> min = amount(m, 1); max = amount(m, 3); min != null }
        take(Regex(" (?:above|over|more than|greater than|से ज़्यादा) $money")) { m -> amount(m, 1)?.also { min = it } != null }
        take(Regex(" (?:below|under|less than|upto|up to) $money")) { m -> amount(m, 1)?.also { max = it } != null }

        val number = "(\\d{1,3}|one|two|three|four|five|six|seven|eight|nine|ten|twelve)"
        fun n(s: String) = s.toIntOrNull() ?: mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "twelve" to 12)[s] ?: 1
        take(Regex(" (?:from |in |over |during |within )?(?:the )?(?:past|last|previous) $number? ?(day|week|month|year)s?(?= )")) { m ->
            val k = if (m.groupValues[1].isEmpty()) 1L else n(m.groupValues[1]).toLong()
            from = when (m.groupValues[2]) { "day" -> today.minusDays(k); "week" -> today.minusWeeks(k); "month" -> today.minusMonths(k); else -> today.minusYears(k) }; to = today; true
        }
        take(Regex(" (?:in |from )?(this|the current) (month|year|week)(?= )")) { m -> from = when (m.groupValues[2]) { "month" -> today.withDayOfMonth(1); "year" -> today.withDayOfYear(1); else -> today.minusDays((today.dayOfWeek.value - 1).toLong()) }; to = today; true }
        take(Regex(" (?:from |on )?(today|yesterday)(?= )")) { m -> val d = if (m.groupValues[1] == "today") today else today.minusDays(1); from = d; to = d; true }
        take(Regex(" (?:from |in |of |during |since |after |before )?(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sept?|oct|nov|dec)(?:,? (\\d{4}))?(?= )")) { m ->
            val month = Dates.month(m.groupValues[1]) ?: return@take false
            val y = m.groupValues[2].toIntOrNull() ?: if (month <= today.monthValue) today.year else today.year - 1
            val ym = YearMonth.of(y, month)
            when { m.value.startsWith(" since") || m.value.startsWith(" after") -> { from = ym.atDay(1); to = today }; m.value.startsWith(" before") -> to = ym.atDay(1).minusDays(1); else -> { from = ym.atDay(1); to = ym.atEndOfMonth() } }; true
        }
        take(Regex(" (since |after |before |in |from |of )?((?:19|20)\\d{2})(?= )(?! (?:iu|mg|mcg|ml|units?|rs|rupees)\\b)")) { m -> val y = m.groupValues[2].toInt(); if (m.groupValues[1].isEmpty() && y !in 1990..today.year + 1) return@take false; when (m.groupValues[1].trim()) { "since", "after" -> { from = LocalDate.of(y, 1, 1); to = today }; "before" -> to = LocalDate.of(y - 1, 12, 31); else -> { from = LocalDate.of(y, 1, 1); to = LocalDate.of(y, 12, 31) } }; true }
        Dates.findAll(t).firstOrNull()?.let { (r, d) -> from = d; to = d; t = t.removeRange(r) }
        take(Regex(" (?:last|latest|recent|previous|past) $number(?= )")) { m -> limit = n(m.groupValues[1]); true }

        // Whose records.
        val who = ArrayList<Person>()
        for (p in people) for (first in Fuzzy.nameTokens(p.name).filter { it.length > 2 }.take(1)) take(Regex(" ${Regex.escape(first)}(?:'s|s'|s)?(?= )")) { who += p; true }
        for ((words, relations) in RELATIONS) {
            val hit = people.filter { it.relation in relations }
            if (hit.isNotEmpty()) take(Regex(" (?:my |our )?(?:$words)(?:'s|s)?(?= )")) { who += hit; true }
        }

        val analytes = LinkedHashSet<String>(); val named = ArrayList<String>()
        // Longest names first, so "vitamin d" wins over "d" and "free t4" over "t4".
        val words = t.trim().split(' ').filter { it.isNotBlank() }.toMutableList()
        var size = minOf(5, words.size)
        while (size >= 1) {
            var i = 0
            while (i + size <= words.size) {
                val phrase = words.subList(i, i + size).joinToString(" ").trim(',', '.')
                if (phrase.length >= 2 && phrase !in STOP && phrase !in setOf("na", "k", "fe", "ph", "blood", "protein", "sugar", "glucose", "color", "colour", "reaction", "clarity")) {
                    val m = registry.match(phrase, Specimen.BLOOD)?.takeIf { it.score >= 0.9 || size == 1 && phrase.length > 6 && it.score >= 0.78 }
                    if (m != null) { analytes += m.analyte.code; named += phrase.split(' '); repeat(size) { words.removeAt(i) }; continue }
                }
                i++
            }
            size--
        }
        val rest = " " + words.joinToString(" ") + " "
        t = rest
        for ((r, codes) in FAMILIES) take(r) { analytes += codes; named += it.value.trim().split(' '); true }

        val types = LinkedHashSet<RecordType>(); val categories = LinkedHashSet<DocCategory>()
        for ((r, c) in CATEGORY) take(r) { categories += c; types += RecordType.DOCUMENT; true }
        for ((r, ty) in TYPES) take(r) { types += ty; true }
        if (analytes.isNotEmpty() && categories == setOf(DocCategory.LAB)) { types += RecordType.LAB }
        val terms = t.split(' ').map { it.trim(',', '.', '\'', ':', ';', '-') }.map { it.removeSuffix("'s") }.filter { it.length > 1 && it !in STOP }
        return Query(raw.trim(), terms, types, categories, from, to, min, max, who.distinct(), analytes.toList(), named, limit)
    }

    companion object {
        private val RELATIONS = listOf(
            "father|dad|daddy|papa|pitaji|पिता|पापा" to setOf(Relation.FATHER), "mother|mom|mum|mummy|maa|mata|माँ|मां|माता|मम्मी" to setOf(Relation.MOTHER),
            "wife|husband|spouse|पत्नी|पति" to setOf(Relation.SPOUSE), "son|बेटे|बेटा|पुत्र" to setOf(Relation.SON), "daughter|बेटी|पुत्री" to setOf(Relation.DAUGHTER),
            "brother|भाई" to setOf(Relation.BROTHER), "sister|बहन" to setOf(Relation.SISTER), "grandfather|grandpa|dadaji|nanaji|दादाजी|नानाजी" to setOf(Relation.GRANDFATHER),
            "grandmother|grandma|dadi|nani|दादी|नानी" to setOf(Relation.GRANDMOTHER), "children|kids|child" to setOf(Relation.SON, Relation.DAUGHTER), "parents" to setOf(Relation.FATHER, Relation.MOTHER),
            "mine|my own|myself|मेरा|मेरी|मेरे" to setOf(Relation.SELF),
        )
        private val FAMILIES = listOf(
            Regex(" thyroid(?= )") to listOf("TSH", "T3", "T4", "FT3", "FT4"), Regex(" (?:lipids?|lipid profile)(?= )") to listOf("CHOL", "HDL", "LDL", "VLDL", "TG"),
            Regex(" (?:kidney|renal|kft|rft)(?: function)?(?= )") to listOf("CREA", "UREA", "BUN", "EGFR", "URIC"), Regex(" (?:liver|lft)(?: function)?(?= )") to listOf("ALT", "AST", "ALP", "TBIL", "GGT"),
            Regex(" (?:sugar|glucose|diabetes|शुगर)(?= )") to listOf("A1C", "FBG", "PPBG", "RBG"), Regex(" (?:cbc|complete blood count)(?= )") to listOf("HGB", "WBC", "PLT", "RBC"),
        )
        private val CATEGORY = listOf(
            Regex(" (?:blood|lab|laboratory|pathology|urine) (?:tests?|reports?|results?|work)(?= )") to DocCategory.LAB, Regex(" (?:prescriptions?|पर्चा|पर्चे)(?= )") to DocCategory.PRESCRIPTION,
            Regex(" discharge (?:summar(?:y|ies))?(?= )") to DocCategory.DISCHARGE, Regex(" (?:x-?rays?|mri|ct|ultrasounds?|usg|sonograph(?:y|ies)|radiology|scans?)(?: scans?| reports?)?(?= )") to DocCategory.RADIOLOGY,
            Regex(" (?:ecgs?|echo|echocardiograms?|tmt|cardiology)(?: reports?)?(?= )") to DocCategory.CARDIOLOGY, Regex(" (?:pft|spirometry|pulmonary)(?: function)?(?: tests?| reports?)?(?= )") to DocCategory.PULMONARY,
            Regex(" (?:bills?|receipts?|invoices?)(?= )") to DocCategory.BILL, Regex(" dental(?: records?)?(?= )") to DocCategory.DENTAL,
        )
        private val TYPES = listOf(
            Regex(" (?:expenses?|spending|spent|costs?|खर्च)(?= )") to RecordType.EXPENSE, Regex(" (?:medicines?|medications?|tablets?|pills?|drugs?|दवा|दवाई|दवाएं)(?= )") to RecordType.MEDICATION,
            Regex(" (?:appointments?|visits?|consultations?)(?= )") to RecordType.APPOINTMENT, Regex(" doctors?(?= )") to RecordType.DOCTOR, Regex(" (?:vaccines?|vaccinations?|vaccinated|boosters?|टीका|टीके)(?= )") to RecordType.VACCINATION,
            Regex(" (?:insurance|polic(?:y|ies)|claims?|बीमा)(?= )") to RecordType.INSURANCE, Regex(" (?:symptoms?|notes?)(?= )") to RecordType.NOTE, Regex(" (?:reports?|documents?|records?|files?|रिपोर्ट)(?= )") to RecordType.DOCUMENT,
            Regex(" (?:results?|readings?|levels?)(?= )") to RecordType.LAB,
        )
        val STOP = setOf("a", "an", "the", "of", "from", "in", "on", "for", "to", "my", "me", "and", "or", "with", "by", "at", "show", "find", "list", "all", "any", "what", "was", "is", "are", "were", "when", "did", "do", "does", "have", "has", "had", "which", "contain", "contains", "containing", "measurement", "measurements", "please", "get", "give", "medical", "health", "last", "latest", "recent", "previous", "test", "tests", "tested", "i", "we", "our", "his", "her", "their", "that", "this", "there", "about", "value", "values", "during", "since", "before", "after", "ka", "ki", "ke", "का", "की", "के", "में", "से", "दिखाओ")

        /** Words that mean the same thing in medical papers. Full-text search asks for any of them. */
        private val SYNONYMS = listOf(
            setOf("hypertension", "bp", "htn"), setOf("diabetes", "diabetic", "sugar", "dm"), setOf("xray", "x-ray", "radiograph", "radiogram"), setOf("ultrasound", "ultrasonography", "sonography", "usg"),
            setOf("heart", "cardiac", "cardio"), setOf("kidney", "renal"), setOf("liver", "hepatic"), setOf("lung", "lungs", "pulmonary", "chest"), setOf("fever", "pyrexia", "temperature"), setOf("skin", "dermatology", "derma"),
            setOf("eye", "ophthalmology", "vision"), setOf("dentist", "dental", "tooth", "teeth"), setOf("ecg", "ekg", "electrocardiogram"), setOf("echo", "echocardiogram", "echocardiography"), setOf("stone", "calculus", "calculi"),
            setOf("fatty", "steatosis"), setOf("vaccine", "vaccination", "immunization", "immunisation"), setOf("hemoglobin", "haemoglobin", "hb"), setOf("acidity", "gerd", "reflux"), setOf("cold", "rhinitis", "urti"), setOf("paracetamol", "acetaminophen"),
        )
        fun synonyms(word: String): Set<String> = SYNONYMS.firstOrNull { word in it } ?: setOf(word)
    }
}

object Fts {
    /** Builds an FTS4 MATCH text in which user input can only ever be words, never operators. */
    fun match(terms: List<String>): String? = terms.mapNotNull { t ->
        val parts = t.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter(String::isNotBlank)
        when { parts.isEmpty() -> null; parts.size > 1 -> parts.joinToString(" ") { "\"$it*\"" }
            else -> QueryParser.synonyms(parts[0]).flatMap { it.split('-', ' ') }.filter { it.length > 1 }.distinct().let { s -> if (s.isEmpty()) "\"${parts[0]}*\"" else s.joinToString(" OR ") { "\"$it*\"" } } }
    }.takeIf { it.isNotEmpty() }?.joinToString(" ")
}
