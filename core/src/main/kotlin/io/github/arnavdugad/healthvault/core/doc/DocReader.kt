package io.github.arnavdugad.healthvault.core.doc

import io.github.arnavdugad.healthvault.core.lab.LabParser
import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.core.lab.Sex
import io.github.arnavdugad.healthvault.core.util.Dates
import java.time.LocalDate

enum class DocCategory { LAB, PRESCRIPTION, DISCHARGE, RADIOLOGY, CARDIOLOGY, PULMONARY, VACCINATION, BILL, INSURANCE, DENTAL, CONSULTATION, OTHER }

data class Guess<T>(val value: T, val confidence: Double)

/** Suggestions only. The app never files a document under a person without being told to. */
data class DocSuggestion(
    val category: Guess<DocCategory>?,
    val patient: Guess<String>?,
    val hospital: Guess<String>?,
    val doctor: Guess<String>?,
    val date: Guess<LocalDate>?,
    val sex: Sex?,
    val ageYears: Int?,
    val title: String?,
)

object DocReader {
    private val KEYWORDS: Map<DocCategory, List<Pair<Regex, Int>>> = mapOf(
        DocCategory.LAB to words("bio\\.? ?ref" to 5, "reference (range|interval)" to 4, "investigation" to 2, "ha?ematology" to 4, "biochemistry" to 4, "clinical pathology" to 4, "ha?emoglobin" to 2, "sample (type|collection)" to 3, "specimen" to 2, "patholog(y|ist)" to 2, "mg/dl" to 2, "microbiology" to 3),
        DocCategory.PRESCRIPTION to words("\\brx\\b" to 5, "\\b(tab|cap|syp|inj)\\b\\.?" to 3, "\\b[01]-[01]-[01]\\b" to 5, "\\b(od|bd|tds|qid|hs|sos)\\b" to 2, "prescription" to 4, "after food|before food" to 3, "advice" to 1, "\\bx \\d+ (days|weeks)" to 2),
        DocCategory.DISCHARGE to words("discharge summary" to 12, "date of admission|admitted on" to 5, "date of discharge" to 5, "course in (the )?hospital" to 5, "condition (at|on) discharge" to 4),
        DocCategory.RADIOLOGY to words("ultrasono\\w*" to 7, "\\busg\\b" to 4, "x-?ray|radiogra[mp]" to 7, "\\bmri\\b|magnetic resonance" to 7, "\\bct scan|computed tomography|\\bncct\\b|\\bhrct\\b" to 7, "radio(logist|diagnosis)" to 3, "mammogra" to 6, "fibroscan" to 5, "echopattern|echotexture" to 3),
        DocCategory.CARDIOLOGY to words("echocardiogra|\\becho with|2-?d echo" to 9, "\\blvef\\b" to 5, "electrocardiogra|\\becg\\b|\\bekg\\b" to 5, "\\bt\\.?m\\.?t\\b|treadmill" to 8, "\\bqrs\\b|\\bqtc?\\b" to 4, "valve" to 2, "holter" to 7, "cardiolog" to 2),
        DocCategory.PULMONARY to words("spirometr" to 9, "pulmonary function" to 9, "\\bfev ?1" to 6, "\\bfvc\\b" to 5, "\\bpef\\b" to 3),
        DocCategory.VACCINATION to words("vaccinat\\w* certificate" to 10, "immuni[sz]ation" to 6, "vaccin" to 5, "\\bdose \\d|batch (no|number)" to 2, "booster" to 3),
        DocCategory.BILL to words("invoice|tax invoice" to 6, "\\bgstin?\\b" to 4, "bill (no|date|amount)|cash memo|receipt" to 5, "grand total|net (amount|payable)|amount (paid|due)" to 5, "\\bmrp\\b" to 2, "\\bhsn\\b" to 4),
        DocCategory.INSURANCE to words("policy (no|number|schedule)" to 8, "sum insured" to 8, "premium" to 4, "insured" to 3, "third party administrator|\\btpa\\b" to 4, "\\birdai?\\b" to 5, "claim" to 2),
        DocCategory.DENTAL to words("\\bdental|dentist" to 7, "tooth|teeth" to 3, "root canal|\\brct\\b" to 5, "\\bopg\\b" to 5, "gingiv|molar" to 3),
        DocCategory.CONSULTATION to words("chief complaint|c/o" to 5, "on examination|\\bo/e\\b" to 4, "follow.?up" to 2, "provisional diagnosis" to 5, "consultation" to 3, "history of present" to 5, "\\bopd (slip|card|consultation)" to 4),
    )
    private fun words(vararg p: Pair<String, Int>) = p.map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

    fun classify(text: String): Guess<DocCategory>? {
        val scores = KEYWORDS.mapValues { (_, k) -> k.sumOf { (r, w) -> minOf(r.findAll(text).take(3).count(), 3).let { n -> if (n == 0) 0.0 else w * (1 + 0.25 * (n - 1)) } } }
        val order = scores.entries.sortedByDescending { it.value }
        val best = order[0]; val second = order[1]
        if (best.value < 5) return null
        return Guess(best.key, (best.value / (best.value + second.value + 3)).coerceIn(0.0, 0.98))
    }

    private val PATIENT = Regex("(?:patient(?:'s)? name|customer name|name of patient|prepared for|pt\\.? name|(?<![a-z] )\\bname)\\s*[:.\\-]*\\s*((?:mr|mrs|ms|miss|master|baby|smt|shri|dr)?\\.?\\s*[\\p{L}][\\p{L}.' ]{2,48})", RegexOption.IGNORE_CASE)
    private val CUT = Regex("\\s{2,}|\\b(age|sex|gender|sr|reg|registration|uhid|collected|ref|referred|date|lab|id|consultant|report|sample|mobile|phone|dob|bill|visit|barcode|ward|bed|patient|male|female|opd|ipd)\\b.*", RegexOption.IGNORE_CASE)
    private val PLACE = Regex("\\b(hospitals?|laborator(y|ies)|labs?|diagnostics?|clinics?|medical (college|cent(er|re)|sciences)|patholog(y|ies)|health ?care|imaging|nursing home|polyclinic|institute|scans?|dental|pharmacy|medicos?|insurance)\\b", RegexOption.IGNORE_CASE)
    private val PLACE_NOT = Regex("\\b(tel|phone|email|www|http|registered office|road|floor|plot|report|reference|name|test|clinical pathology|collected|address|please|page|sample)\\b|@|\\d{5}", RegexOption.IGNORE_CASE)
    private val DOCTOR = Regex("\\bdr\\.?\\s*((?:[A-Z][A-Za-z.]*\\s*){1,4})")
    private val DOCTOR_LABEL = Regex("(consultant|referred by|ref\\.? by|ref\\.? doctor|doctor|physician|surgeon|checked by|reported by|signed by|consultant name)[^\\p{L}]*", RegexOption.IGNORE_CASE)
    private val DEGREE = Regex("\\b(MBBS|MD|MS|DM|DNB|MCH|FRCS|MRCP|DCH|BDS|MDS|REG|PATHOLOGIST|RADIOLOGIST|BIOCHEMIST|CARDIOLOGIST|CONSULTANT|NA|DTCD|DMRD|HEAD|PROFESSOR).*", RegexOption.IGNORE_CASE)

    fun read(pages: List<PageLayout>): DocSuggestion {
        val lines = pages.map { p -> p.lines() }
        val all = lines.joinToString("\n") { l -> l.joinToString("\n") { it.text } }
        val names = PATIENT.findAll(all).map { clean(it.groupValues[1].substringBefore('\n').replace(CUT, "")) }.filter { it.replace(Regex("(?i)^(mr|mrs|ms|miss|master|baby|smt|shri|dr)\\.?\\s*"), "").length >= 3 && !PLACE.containsMatchIn(it) }.toList()
        val patient = names.groupingBy { it.lowercase() }.eachCount().maxByOrNull { it.value }?.let { e -> Guess(titleCase(names.first { it.lowercase() == e.key }), if (e.value > 1) 0.95 else 0.8) }
        // Letterheads stand at the top and in large type.
        val top = lines.flatMapIndexed { i, l -> l.filter { it.cy < pages[i].height * 0.22f && PLACE.containsMatchIn(it.text) && !PLACE_NOT.containsMatchIn(it.text) && it.text.length in 5..70 } }
        val hospital = top.groupBy { it.text.trim().lowercase() }.maxByOrNull { (_, v) -> v.size + v.maxOf { it.h } / 6.0 }?.value?.first()?.let { Guess(titleCase(clean(it.text)), if (top.size > 1) 0.85 else 0.7) }
        val label = DOCTOR_LABEL.findAll(all).mapNotNull { m -> DOCTOR.find(all.substring(m.range.last + 1).take(60).substringBefore('\n'))?.let { doctor(it.groupValues[1]) } }.firstOrNull()
        val doctor = label?.let { Guess(it, 0.8) } ?: DOCTOR.findAll(all).mapNotNull { doctor(it.groupValues[1]) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.let { Guess(it.key, 0.55) }
        val date = lines.firstNotNullOfOrNull { LabParser.collected(it) }?.let { Guess(it, 0.9) } ?: Dates.first(all)?.let { Guess(it, 0.6) }
        val category = classify(all)
        val sex = lines.asSequence().flatten().firstNotNullOfOrNull { LabParser.sexOf(it.text) }
        val age = Regex("(?:age[^\\d\\n]{0,14}|/)(\\d{1,3})\\s*(?:y|yrs?|years?)\\b", RegexOption.IGNORE_CASE).find(all)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..120 }
        return DocSuggestion(category, patient, hospital, doctor, date?.takeIf { it.value <= LocalDate.now().plusDays(1) }, sex, age, null)
    }

    private fun doctor(raw: String): String? = clean(raw.replace(DEGREE, "")).takeIf { it.length >= 3 && it.any(Char::isLetter) }?.let { "Dr. " + titleCase(it) }
    private fun clean(s: String) = s.replace(Regex("\\s+"), " ").trim(' ', '.', ',', ':', '-', '|', '(', ')')
    private fun titleCase(s: String) = if (s.count(Char::isUpperCase) > s.count(Char::isLetter) * 0.6) s.lowercase().replace(Regex("(^|[ .(-])\\p{L}")) { it.value.uppercase() } else s
}
