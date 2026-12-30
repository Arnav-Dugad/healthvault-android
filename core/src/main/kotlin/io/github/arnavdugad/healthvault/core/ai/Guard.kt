package io.github.arnavdugad.healthvault.core.ai

import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import kotlin.math.abs

/** Fixed rules around the model. They decide what it is never allowed to say, and when a phone call matters more than any answer. */
object Guard {
    private val URGENT = Regex("chest pain|can'?t breathe|cannot breathe|difficulty (?:in )?breathing|short of breath now|unconscious|not waking up|suicid|kill (?:myself|himself|herself)|end my life|overdos|stroke now|face (?:is )?drooping|severe bleeding|bleeding (?:heavily|won'?t stop)|seizure now|heart attack|swallowed poison")
    fun urgent(question: String) = URGENT.containsMatchIn(question.lowercase().replace('’', '\''))

    private val ACT = "(?:start|stop|continue|avoid|increase|reduce|double|skip|change|lower|raise|take|taking|begin|discontinue)"
    private val THING = "(?:medicines?|medications?|tablets?|pills?|drugs?|dos(?:e|es|age)|supplements?|insulin|statins?|antibiotics?|injections?|capsules?|\\d+ ?mg)"
    /** "He takes 500 mg" describes. "He should take", "please take" and "Take" tell somebody what to do. */
    private val TELL = Regex("\\b(?:should|must|needs? to|ha(?:ve|s) to|ought to|can|could|may|might want to|recommend(?:ed)?|advise|suggest|it is (?:best|better|safe|fine|ok) to|please|try to|consider)\\b[^.]{0,24}?\\b$ACT\\b[^.]{0,40}\\b$THING|^\\W*(?!taking)$ACT\\b[^.]{0,40}\\b$THING", RegexOption.IGNORE_CASE)
    private val DIAGNOSE = Regex("\\b(?:you|he|she|they) (?:probably |likely |clearly |definitely )?(?:have|has|suffer|are suffering|is suffering) (?:from )?(?:a |an |early |mild |severe )?[\\w-]*\\s?(?:itis|emia|aemia|disease|diabetes|cancer|infection|syndrome|failure|disorder|deficiency)\\b|\\bthis (?:means|shows|proves|confirms) (?:that )?(?:you|he|she|they) (?:have|has)\\b", RegexOption.IGNORE_CASE)
    private val HEDGE = Regex("\\b(?:cannot|can't|can’t|not able|unable|don't|do not|never|without|no one|only (?:your|a|the) doctor|ask|asking|discuss|talk to|doctor (?:can|may|will|might|could|has|prescribed)|prescribed|recorded|record(?:s)? (?:show|say)|according to|whether|written|report (?:says|advises|recommends))\\b", RegexOption.IGNORE_CASE)
    /** Tells somebody to act on a medicine, or names a disease somebody has. Sending them to a doctor is fine. */
    fun advises(sentence: String) = (TELL.containsMatchIn(sentence) || DIAGNOSE.containsMatchIn(sentence)) && !HEDGE.containsMatchIn(sentence)
}

/** One numbered line the model was given. [status] is where the value sits in its printed range, as the app has worked out. */
data class Source(val n: Int, val text: String, val title: String = "", val status: RangeStatus? = null, /** Where earlier values on the same line sat. */ val before: Set<RangeStatus> = emptySet(), /** Every value on the line with its own status. */ val values: Map<String, RangeStatus> = emptyMap())

/** The answer after checking. [left] holds the sentences that did not agree with the records and were taken out, each with the reason. */
data class Checked(val text: String, val left: List<Pair<String, Problem>>, val cited: List<Int>, val next: List<String>)
enum class Problem { NUMBER, STATUS, ADVICE }

/** The last word belongs to the records: every sentence of an answer is held against the lines it was made from. */
object AnswerCheck {
    private val CITE = Regex("\\[(\\d{1,3}(?:\\s*[,;]\\s*\\d{1,3})*)]"); private val NUMBER = Regex("(?<![\\p{L}\\d.-])\\d+(?:[.,]\\d+)*(?![\\p{L}\\d]|-[A-Za-z])")
    private val WITHIN = Regex("\\b(?:with)?in (?:the |its |their |your |his |her |both |a )?(?:[a-z']+ ){0,3}(?:ranges?|limits?)\\b|\\b(?:is|are|was|were|be|looks?|both|all|also|now|stayed|remains?|generally|completely|perfectly) normal\\b(?! (?:range|limit|value))|\\bnot (?:above|below|elevated|raised|high|low)\\b", RegexOption.IGNORE_CASE)
    private val ABOVE = Regex("(?<!not )\\babove\\b(?! (?:mentioned|results?|values?|list))|(?<!not )\\b(?:elevated|raised)\\b|\\b(?:is|are|was|were|slightly|little|bit|too|mildly|very|also|both|still) high\\b(?!-)", RegexOption.IGNORE_CASE)
    private val BELOW = Regex("(?<!not )\\bbelow\\b(?! (?:are|is|you))|\\b(?:is|are|was|were|slightly|little|bit|too|mildly|very|also|both|still) low\\b(?!-)", RegexOption.IGNORE_CASE)
    private val NAMES = Regex("\\bhigh[- ]sensitiv\\w*|\\b(?:very[- ])?(?:high|low)[- ]density\\b", RegexOption.IGNORE_CASE); private val CLAUSE = Regex(";|,? \\b(?:but|while|whereas|however|although|though)\\b|, and (?=your|the|his|her)", RegexOption.IGNORE_CASE)
    private val PAST = Regex("\\b(?:was|were|had|earlier|before|previous\\w*|last (?:time|year|month)|since|from|until|\\d{4})\\b", RegexOption.IGNORE_CASE)
    private val FOLLOW = Regex("^\\W*(?:NEXT|FOLLOW[- ]?UPS?)\\W*[:|]\\s*", RegexOption.IGNORE_CASE)

    private val TAIL = Regex("(?:\\s*\\|\\s*[^|?]{8,140}\\?)+\\s*$")
    /** An offer by the assistant is no question the person could ask. */
    private val OFFER = Regex("^\\W*(?:would you|do you|did you|are you|have you|should (?:i|we)|shall|may i|can i (?:look|tell|help|check|show|find|get|provide|give|assist)|let me|is there anything)\\b|\\byou(?:r|'ve)?\\b", RegexOption.IGNORE_CASE)
    /** Now and then the model repeats a piece of what it was given. */ private val ECHO = Regex("^\\W*(?:ABOUT|RECORDS|QUESTION|ANSWER)\\W*:|\\b(?:the reader is|read by a relative)\\b")
    private val TARGET = Regex("\\b(?:target|goal|ideal|recommended|healthy|safe|desired|optimal) (ranges?|limits?|levels?|values?)\\b", RegexOption.IGNORE_CASE)
    private val SORRY = Regex("^\\W*(?:i (?:do )?apologi[sz]e|(?:my )?apologies|(?:i am|i'm|i’m)? ?sorry (?:for|about|if)|you are right|thank you for|i (?:will|have) (?:now )?(?:re-?check|correct|review)|let me (?:re-?check|correct)|here is the correct(?:ed|ion)?)\\b", RegexOption.IGNORE_CASE)
    private fun bare(s: String) = CITE.replace(s, "").filter(Char::isLetterOrDigit).lowercase()

    fun check(answer: String, sources: List<Source>, question: String = ""): Checked {
        val by = sources.associateBy { it.n }; val known = numbers(sources.joinToString("\n") { it.text }); val asked = numbers(question); val left = ArrayList<Pair<String, Problem>>(); val next = ArrayList<String>(); val lines = ArrayList<String>(); val told = ArrayList<List<Source>>()
        val put = WORDS.findAll(question.lowercase()).map { it.value }.toSet(); fun again(s: String) = WORDS.findAll(s.lowercase()).map { it.value }.filter { it.length > 3 && it !in setOf("what", "when", "which", "does", "were", "that", "this") }.toList().let { w -> w.isNotEmpty() && w.all { it in put } }
        fun ideas(s: String) { next += s.split('|', '?').map { it.trim(' ', '-', '"', '.') }.filter { it.length in 8..110 && !OFFER.containsMatchIn(it) && !TARGET.containsMatchIn(it) && !again(it) }.map { "$it?" } }
        for (whole in clean(answer).lines().filterNot { ECHO.containsMatchIn(it) }) {
            FOLLOW.find(whole)?.let { m -> ideas(whole.substring(m.range.last + 1)); null } ?: run {
                if (FOLLOW.containsMatchIn(whole)) return@run
                // Sometimes the questions hang on the last sentence, without their word in front.
                val raw = TAIL.find(whole)?.let { m -> ideas(m.value); whole.substring(0, m.range.first) } ?: whole
                val lead = Regex("^\\s*(?:[-•*]|\\d+[.)])\\s+").find(raw)?.value.orEmpty(); val body = raw.substring(lead.length); if (body.isBlank()) { lines += ""; return@run }
                val keep = Sentences.of(body).filterNot(SORRY::containsMatchIn).map { source(it, sources, body) }.map { if (CITE.containsMatchIn(it)) TARGET.replace(it, "$1") else it }.filter { s -> val p = problem(s, by, known, asked) ?: Problem.STATUS.takeIf { !agrees(s, told, sources) }; cited(s, by).let { if (it.isNotEmpty()) told += it }; if (p != null) left += s to p; p == null }.joinToString(" ") { cite(it, by) }
                val bare = bare(keep); if (keep.isNotBlank() && (lead.isEmpty() || lines.none { bare(it) == bare })) lines += (if (lead.isEmpty()) "" else "• ") + keep
            }
        }
        val text = lines.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        return Checked(text, left, CITE.findAll(text).flatMap { m -> m.groupValues[1].split(',', ';').mapNotNull { it.trim().toIntOrNull() } }.distinct().toList(), next.distinct().take(3))
    }

    /** What to show while the words are still coming. */
    fun clean(s: String) = s.replace(Regex("<\\|?(?:think|channel)[^>]*>.*?(?:<\\|?/?(?:think|channel)\\|?>|$)", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("\\*\\*|__|`|^#+\\s*", RegexOption.MULTILINE), "").replace(Regex("\\b(ABOVE|BELOW|WITHIN|DIFFERS)\\b")) { it.value.lowercase() }.replace(Regex("\\b(?:the )?RECORDS\\b"), "the records").replace(Regex("(?<=\\S)[ \\t]+NEXT:"), "\nNEXT:").trim()

    /**
     * Points a sentence to the records that hold its numbers. The model often states a fact correctly and names the wrong line, or none.
     * A record only comes into question when it is about something the sentence mentions, so a value cannot move to another test.
     */
    private fun source(s: String, sources: List<Source>, line: String = s): String {
        val nums = NUMBER.findAll(CITE.replace(s, " ")).map { Evidence.norm(it.value) }.toSet(); if (nums.isEmpty() || nums.size == 1 && small(nums.first())) return if (CITE.containsMatchIn(s)) s else named(s, sources)
        val cited = CITE.findAll(s).flatMap { m -> m.groupValues[1].split(',', ';').mapNotNull { n -> sources.find { it.n == n.trim().toIntOrNull() } } }.distinct().toList(); val have = sources.associateWith { numbers(it.text) }
        val judges = WITHIN.containsMatchIn(s) || ABOVE.containsMatchIn(s) || BELOW.containsMatchIn(s); fun known(r: Source) = r.status != null && r.status != RangeStatus.UNKNOWN
        if (cited.isNotEmpty() && nums.all { n -> cited.any { n in have.getValue(it) } } && (!judges || cited.any(::known)) && cited.any { mentions(it, line) > 0 || sources.none { r -> mentions(r, line) > 0 } }) return s
        val words = WORDS.findAll(line.lowercase()).map { it.value }.toSet(); val about = sources.associateWith { mentions(it, line) }
        val top = about.values.maxOrNull() ?: 0.0; val fit = sources.filter { top == 0.0 || about.getValue(it) > 0 }; fun rank(r: Source) = (if (judges && known(r)) 1000 else 0) + about.getValue(r) * 100 + WORDS.findAll(r.text.lowercase()).map { it.value }.toSet().count { it in words }
        val one = fit.filter { r -> nums.all { it in have.getValue(r) } }.maxByOrNull(::rank); if (one != null) return cite(s, listOf(one), emptyList())
        val keep = cited.filter { r -> r in fit && nums.any { !small(it) && it in have.getValue(r) } || about.getValue(r) > 0 }.toMutableList(); val more = ArrayList<Source>(); var open = nums.filter { n -> !small(n) && keep.none { n in have.getValue(it) } }.toSet()
        while (open.isNotEmpty() && more.size < 4) { val r = fit.filter { r -> open.any { it in have.getValue(r) } }.maxWithOrNull(compareBy<Source> { r -> open.count { it in have.getValue(r) } }.thenBy(::rank)) ?: return s; more += r; open = open.filter { it !in have.getValue(r) }.toSet() }
        return if (more.isEmpty()) s else cite(s, more, keep)
    }
    /** How much of a record's title stands in [line], from 0 to 1. "Triglyceride" counts for "Triglycerides". */
    private fun mentions(r: Source, line: String): Double { val words = WORDS.findAll(line.lowercase()).map { it.value }.toSet(); val t = WORDS.findAll(r.title.lowercase()).map { it.value }.toSet(); return if (t.isEmpty()) 0.0 else t.count { w -> words.any { it == w || w.length > 5 && it.startsWith(w.take(w.length - 2)) } }.toDouble() / t.size }
    /** "The HbA1c is above the range" names its record in words. With the number added, the claim can be checked and followed. */
    private fun named(s: String, sources: List<Source>): String { if (listOf(WITHIN, ABOVE, BELOW).count { it.containsMatchIn(s) } != 1 || CLAUSE.containsMatchIn(s)) return s; val words = WORDS.findAll(s.lowercase()).map { it.value }.toSet()
        val hit = sources.filter { r -> r.status != null && r.status != RangeStatus.UNKNOWN && WORDS.findAll(r.title.lowercase()).map { it.value }.toList().let { t -> t.isNotEmpty() && t.all { it in words } } }.groupBy { it.title }.mapNotNull { (_, l) -> l.singleOrNull() ?: l.singleOrNull { it.text.substringBefore(',').lowercase() in words } }
        return if (hit.isEmpty() || hit.size > 4) s else cite(s, hit, emptyList()) }
    private fun cite(s: String, more: List<Source>, keep: List<Source>): String { val t = CITE.replace(s) { m -> m.groupValues[1].split(',', ';').mapNotNull { it.trim().toIntOrNull() }.filter { n -> keep.any { it.n == n } }.joinToString("") { "[$it]" } }.replace(Regex(" +(?=[.,;]|$)"), "").replace("  ", " "); val end = t.takeLastWhile { it in ".!?" }
        return t.dropLast(end.length).trimEnd() + " " + more.joinToString("") { "[${it.n}]" } + end }
    /** Days, counts and doses stand in many records and say little about where a sentence comes from. */
    private fun small(n: String) = '.' !in n && n.length < 3 || n.length == 4 && (n.startsWith("19") || n.startsWith("20"))
    private fun numbers(s: String) = NUM.findAll(s).map { Evidence.norm(it.value) }.toSet()
    private val WORDS = Regex("[a-z]{3,}")

    private fun cite(s: String, by: Map<Int, Source>) = CITE.replace(s) { m -> m.groupValues[1].split(',', ';').mapNotNull { it.trim().toIntOrNull() }.filter { n -> n in by && !Regex("\\[(?:\\d+[,; ]+)*$n(?:[,; ]+\\d+)*]").containsMatchIn(s.substring(m.range.last + 1)) }.distinct().joinToString("") { "[$it]" } }.replace(Regex(" +(?=[.,;])"), "").replace("  ", " ")

    private fun problem(s: String, by: Map<Int, Source>, known: Set<String>, asked: Set<String>): Problem? {
        if (Guard.advises(s)) return Problem.ADVICE
        // Laboratories print ranges. A target is set by a doctor, and nobody has told the model one.
        if (TARGET.containsMatchIn(s) && !s.trimEnd().endsWith("?")) return Problem.STATUS
        val refs = CITE.findAll(s).flatMap { m -> m.groupValues[1].split(',', ';').mapNotNull { by[it.trim().toIntOrNull()] } }.toList()
        val bare = CITE.replace(s, " "); val held = refs.flatMap { numbers(it.text) }.toSet(); val near = refs.flatMap { r -> NUM.findAll(r.text).mapNotNull { it.value.replace(",", "").toDoubleOrNull() } }
        for (m in NUMBER.findAll(bare)) { val v = m.value.replace(",", ""); val n = v.toDoubleOrNull() ?: continue; val norm = Evidence.norm(m.value)
            // A number has to stand in a record the sentence names, not just in any.
            if (norm in asked || norm in held || norm in known && (refs.isEmpty() || small(norm))) continue
            // Counting ("3 tests") and the difference between two cited values are the model's own arithmetic, and allowed when right.
            if (n <= 20 && '.' !in v && Regex("^\\s*(?!%)[a-z]{3,}", RegexOption.IGNORE_CASE).containsMatchIn(bare.substring(m.range.last + 1))) continue
            val tol = if ('.' in v) 0.051 else 0.51
            if (near.any { a -> near.any { b -> abs(abs(a - b) - n) < tol || b != 0.0 && abs(abs(a - b) / b * 100 - n) < 1.0 } }) continue
            return Problem.NUMBER }
        val t = bareNames(s, refs)
        for (c in t.split(CLAUSE)) { val claims = buildSet { if (WITHIN.containsMatchIn(c)) add(RangeStatus.WITHIN); val out = WITHIN.replace(c, " "); if (ABOVE.containsMatchIn(out)) add(RangeStatus.ABOVE); if (BELOW.containsMatchIn(out)) add(RangeStatus.BELOW) }; if (claims.isEmpty()) continue
            // The value itself is known: then its own status decides, not the one of the newest value.
            val cs = CITE.findAll(c).flatMap { m -> m.groupValues[1].split(',', ';').mapNotNull { by[it.trim().toIntOrNull()] } }.toList(); val own = NUMBER.findAll(CITE.replace(c, " ")).mapNotNull { m -> val k = Evidence.norm(m.value); cs.firstNotNullOfOrNull { it.values[k] } }.filter { it != RangeStatus.UNKNOWN }.toSet()
            if (own.isNotEmpty() && RangeStatus.DIFFERS !in own) { if (claims.any { it !in own }) return Problem.STATUS; continue }
            // "Within the range" about a number that has no range, or that no record holds, is made up.
            val named = CITE.findAll(c).flatMap { m -> m.groupValues[1].split(',', ';').mapNotNull { by[it.trim().toIntOrNull()] } }.toList(); if (NUMBER.containsMatchIn(CITE.replace(c, " ")) && named.isNotEmpty() && named.all { it.status == null || it.status == RangeStatus.UNKNOWN }) return Problem.STATUS
            // A reading from home next to the range of a laboratory test: the range is not made for it.
            val ranged = named.filter { it.status != null && it.status != RangeStatus.UNKNOWN }.flatMap { numbers(it.text) }.toSet(); val loose = named.filter { it.status == null || it.status == RangeStatus.UNKNOWN }.flatMap { numbers(it.text) }.toSet(); if (ranged.isNotEmpty() && NUMBER.findAll(CITE.replace(c, " ")).map { Evidence.norm(it.value) }.any { !small(it) && it in loose && it !in ranged }) return Problem.STATUS
            for (r in CITE.findAll(c).flatMap { m -> m.groupValues[1].split(',', ';').mapNotNull { by[it.trim().toIntOrNull()] } }) { val st = when (r.status) { null, RangeStatus.UNKNOWN -> continue; RangeStatus.DIFFERS -> RangeStatus.ABOVE; else -> r.status }; if (st !in claims && (r.before.none { it in claims } || !PAST.containsMatchIn(c)) && !(r.status == RangeStatus.DIFFERS && RangeStatus.WITHIN !in claims)) return Problem.STATUS } }
        return null
    }
    private fun cited(s: String, by: Map<Int, Source>) = CITE.findAll(s).flatMap { m -> m.groupValues[1].split(',', ';').mapNotNull { by[it.trim().toIntOrNull()] } }.distinct().toList()

    private val SOME = Regex("\\b(?:some|several|(?:a )?few|most|many|not all|one|two|three|four|five|\\d+)\\b", RegexOption.IGNORE_CASE); private val NONE = Regex("\\b(?:none|neither|no (?:other )?(?:results?|values?|tests?|levels?))\\b", RegexOption.IGNORE_CASE)
    private val REST = Regex("\\b(?:others?|the rest|remaining|everything else)\\b", RegexOption.IGNORE_CASE); private val BOTH = Regex("\\b(?:both|neither)\\b", RegexOption.IGNORE_CASE)
    private val THESE = Regex("^\\W*(?:and |so |overall,? )?(?:it|this|that|these|those|they)\\b|\\b(?:all|none|each|every one) of (?:them|these|those|which)\\b|\\bthey (?:are|were|both|all)\\b", RegexOption.IGNORE_CASE); private val ALL = Regex("\\b(?:all|every|everything|none|no (?:results?|values?|tests?|levels?))\\b", RegexOption.IGNORE_CASE)
    /**
     * "Both of these are within the range" names no record, so nothing else would check it. Such a sentence speaks about what was [told] just before,
     * about all records, or about those not mentioned yet, and has to be true for them.
     */
    private fun agrees(s: String, told: List<List<Source>>, sources: List<Source>): Boolean {
        if (s.trimEnd().let { it.endsWith("?") || it.endsWith(":") }) return true
        for (c in NAMES.replace(s, "it").split(CLAUSE)) {
            if (CITE.containsMatchIn(c)) continue
            val claims = buildSet { if (WITHIN.containsMatchIn(c)) add(RangeStatus.WITHIN); val out = WITHIN.replace(c, " "); if (ABOVE.containsMatchIn(out)) add(RangeStatus.ABOVE); if (BELOW.containsMatchIn(out)) add(RangeStatus.BELOW) }; if (claims.isEmpty()) continue
            val about = when { BOTH.containsMatchIn(c) -> told.flatten().asReversed().distinct().take(2); THESE.containsMatchIn(c) -> told.lastOrNull().orEmpty(); SOME.containsMatchIn(c) -> continue; REST.containsMatchIn(c) -> sources - told.flatten().toSet(); ALL.containsMatchIn(c) -> sources; else -> continue }.filter { it.status != null && it.status != RangeStatus.UNKNOWN }
            // With nothing to hold it against, it stays a claim out of nowhere.
            if (about.isEmpty()) return false
            fun fits(r: Source) = r.status in claims || r.status == RangeStatus.DIFFERS && RangeStatus.WITHIN !in claims || PAST.containsMatchIn(c) && r.before.any { it in claims }
            if (if (NONE.containsMatchIn(c)) about.any(::fits) else !about.all(::fits)) return false
        }
        return true
    }
    private fun bareNames(s: String, refs: List<Source>): String { var t = s; refs.forEach { r -> if (r.title.length > 3) t = t.replace(r.title, "it", ignoreCase = true) }; return NAMES.replace(t, "it") }
    private val NUM = Regex("\\d+(?:[.,]\\d+)*")
}
