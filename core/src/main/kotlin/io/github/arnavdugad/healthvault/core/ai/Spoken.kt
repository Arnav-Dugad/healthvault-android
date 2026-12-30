package io.github.arnavdugad.healthvault.core.ai

/** Turns written answers into words that sound right when they are read aloud: units, ranges, pressures and amounts. */
object Spoken {
    private val UNITS = listOf("mL/min/1.73m²" to "millilitres per minute", "mL/min/1.73m2" to "millilitres per minute", "mg/dL" to "milligrams per decilitre", "g/dL" to "grams per decilitre", "µg/dL" to "micrograms per decilitre", "ug/dL" to "micrograms per decilitre", "ng/dL" to "nanograms per decilitre", "ng/mL" to "nanograms per millilitre", "pg/mL" to "picograms per millilitre",
        "µIU/mL" to "micro units per millilitre", "uIU/mL" to "micro units per millilitre", "mIU/L" to "milli units per litre", "IU/mL" to "units per millilitre", "IU/L" to "units per litre", "U/L" to "units per litre", "mmol/L" to "millimoles per litre", "µmol/L" to "micromoles per litre", "umol/L" to "micromoles per litre", "mEq/L" to "milliequivalents per litre", "mg/L" to "milligrams per litre", "mg/g" to "milligrams per gram",
        "10³/µL" to "thousand per microlitre", "10^3/uL" to "thousand per microlitre", "10⁶/µL" to "million per microlitre", "10^6/uL" to "million per microlitre", "/µL" to "per microlitre", "/uL" to "per microlitre", "mm/hr" to "millimetres per hour", "mmHg" to "", "fL" to "femtolitres", "pg" to "picograms", "bpm" to "beats per minute", "mg" to "milligrams", "mcg" to "micrograms", "kg" to "kilograms", "cm" to "centimetres", "IU" to "units", "°F" to "degrees Fahrenheit", "°C" to "degrees Celsius")
    // A unit counts only behind a number, so that no word is taken for one.
    private val RULES = UNITS.map { (u, said) -> Regex("(?<=\\d)\\s?" + (if (u.startsWith("10")) "[x×*]?\\s?" else "") + Regex.escape(u) + "(?![\\p{L}\\d/])") to if (said.isEmpty()) "" else " $said" }
    private val CITE = Regex("\\s*\\[\\d{1,3}]")
    fun of(text: String): String { var t = CITE.replace(text, "").replace(Regex("(?m)^\\s*[•*-]\\s+"), "")
        t = Regex("₹\\s?([\\d,]+(?:\\.\\d+)?)").replace(t, "$1 rupees"); t = Regex("(?<![\\d/.])(\\d{2,3})/(\\d{2,3})(?![\\d/])").replace(t, "$1 over $2")
        for ((r, s) in RULES) t = r.replace(t, Regex.escapeReplacement(s))
        t = Regex("(\\d)\\s*%").replace(t, "$1 percent"); t = Regex("(\\d)\\s*[-–]\\s*(?=\\d)").replace(t, "$1 to "); t = Regex("<\\s?(?=\\d)").replace(t, "less than "); t = Regex(">\\s?(?=\\d)").replace(t, "more than ")
        t = t.replace("HbA1c", "H B A 1 C").replace(Regex("\\bDr\\.\\s"), "Doctor ").replace("→", " to ").replace(" · ", ", ")
        return t.replace(Regex("[ \\t]+"), " ").replace(Regex(" (?=[.,;:?!])"), "").trim() }
    /** Pieces to speak one after another. The screen marks the one that is being read. Each keeps the place it has in [text]. */
    fun parts(text: String): List<Part> { val l = ArrayList<Part>(); var at = 0
        for (line in text.split('\n')) { val lead = Regex("^\\s*(?:[•*-]\\s+)?").find(line)!!.value.length; var p = at + lead
            for (s in Sentences.of(line.drop(lead))) { val k = text.indexOf(s, p); if (k >= 0) { val said = of(s); if (said.any(Char::isLetterOrDigit)) l += Part(k, k + s.length, said); p = k + s.length } }; at += line.length + 1 }
        return l }
    /** Whether somebody only wants to end the conversation. */
    fun over(heard: String) = OVER.matches(heard.trim().trimEnd('.', '!'))
    private val OVER = Regex("(?:ok(?:ay)?,? |no,? )?(?:stop|thanks?|thank you(?: very much| so much)?|that(?:'s| is| was) (?:all|it)|nothing|no|bye|good ?bye|never ?mind)(?:,? (?:arnav|bye|thanks|thank you))?", RegexOption.IGNORE_CASE)
    data class Part(val from: Int, val to: Int, val said: String)
}
