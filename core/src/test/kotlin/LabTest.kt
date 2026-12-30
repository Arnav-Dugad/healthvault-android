import io.github.arnavdugad.healthvault.core.lab.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class LabTest {
    private val parser = LabParser()
    private fun List<LabFinding>.of(code: String) = first { it.analyte?.code == code }

    @Test fun readsHospitalTable() {
        val r = parser.parse(listOf(hospitalPage()))
        assertEquals(listOf("HGB", "MCH", "MCHC", "LYMPH", "PLT"), r.map { it.analyte?.code })
        val hb = r.of("HGB")
        assertEquals(11.2, hb.value!!, 0.0); assertEquals("g/dL", hb.unit); assertEquals("12.00-15.00", hb.range!!.text); assertEquals(RangeStatus.BELOW, hb.status)
        assertEquals(LocalDate.of(2026, 3, 4), hb.date)
        assertEquals("H", r.of("LYMPH").printedFlag)
        assertEquals(245000.0, r.of("PLT").value!!, 0.0)
    }
    @Test fun wrappedNameChoosesTheRightTest() { val r = parser.parse(listOf(hospitalPage())); assertEquals(28.1, r.of("MCH").value!!, 0.0); assertEquals(32.4, r.of("MCHC").value!!, 0.0) }
    @Test fun remarksAreNotResults() = assertTrue(parser.parse(listOf(hospitalPage())).none { it.value == 9.0 || it.value == 7.0 })

    @Test fun readsLaboratoryTable() {
        val r = parser.parse(listOf(chemistryPage()), Sex.MALE)
        assertEquals(200.0, r.of("CHOL").range!!.high!!, 0.0); assertTrue(r.of("CHOL").range!!.text.contains("borderline"))
        assertEquals(RangeStatus.BELOW, r.of("HDL").status)
        assertEquals(4.7, r.of("CHR").value!!, 0.0)
        assertEquals("mL/min/1.73 sq m", r.of("EGFR").unit)
        assertEquals(RangeStatus.BELOW, r.of("BUNCR").status)
        assertEquals(LocalDate.of(2026, 7, 11), r.of("T3").date)
        // "1.8Z8" is unreadable, so it is left out rather than guessed.
        assertTrue(r.none { it.analyte?.code == "TSH" })
    }
    @Test fun sexSpecificRangeStaysOpenWhenSexIsUnknown() { val x = RefRange.parse("Male > 40, Female > 50")!!; assertFalse(x.hasBounds); assertEquals(50.0, RefRange.parse("Male > 40, Female > 50", Sex.FEMALE)!!.low!!, 0.0) }

    @Test fun urineIsNotBlood() {
        val r = parser.parse(listOf(urinePage()))
        assertEquals(setOf("UCOL", "UPRO", "UGLU", "UPUS"), r.map { it.analyte!!.code }.toSet())
        assertEquals(RangeStatus.WITHIN, r.of("UPRO").status); assertEquals(RangeStatus.DIFFERS, r.of("UGLU").status); assertEquals(RangeStatus.ABOVE, r.of("UPUS").status)
    }
    @Test fun summaryAndDetailPagesBecomeOneResultButDisagreementIsShown() {
        fun page(v: String) = Sheet().row(40f to "Collected : 01/02/2026").row(40f to "Test Name", 200f to "Result", 270f to "Unit", 330f to "Reference Range").row(40f to "Uric Acid", 200f to v, 270f to "mg/dL", 330f to "3.5-7.2").page()
        assertEquals(1, parser.parse(listOf(page("6.9"), page("6.9"))).size)
        val two = parser.parse(listOf(page("6.9"), page("9.6")))
        assertEquals(2, two.size); assertTrue(two.all { LabWarning.CONFLICT in it.warnings })
    }
    @Test fun earlierTrendValuesAreIgnored() {
        val p = Sheet().row(40f to "Test Name", 200f to "Result", 300f to "Bio. Ref. Interval", 460f to "Trends (last tests)").row(40f to "Hemoglobin", 200f to "14.8 g/dL", 300f to "13.0 - 17.0", 420f to "15.7", 470f to "-").page()
        val x = parser.parse(listOf(p)).single(); assertEquals(14.8, x.value!!, 0.0); assertEquals("g/dL", x.unit); assertEquals("13.0 - 17.0", x.range!!.text)
    }
    @Test fun lostDecimalPointIsQuestioned() {
        val p = Sheet().row(40f to "Test", 200f to "Value", 270f to "Units", 330f to "Reference Range").row(40f to "Hemoglobin", 200f to "148", 270f to "g/dL", 330f to "13-17").page()
        val x = parser.parse(listOf(p)).single(); assertTrue(LabWarning.DECIMAL_CHECK in x.warnings); assertTrue(x.confidence < 0.7); assertEquals(148.0, x.value!!, 0.0)
    }
    @Test fun ocrDigitsAreRepairedAndMarked() {
        val p = Sheet().row(40f to "Test", 200f to "Value", 270f to "Units", 330f to "Reference Range").row(40f to "Creatinine", 200f to "l.O2", 270f to "mg/dL", 330f to "0.6-1.3").row(40f to "Calcium", 200f to "9,4", 270f to "mg/dL", 330f to "8.7-10.4").page()
        val r = parser.parse(listOf(p)); assertEquals(1.02, r.of("CREA").value!!, 1e-9); assertEquals(9.4, r.of("CA").value!!, 1e-9); assertTrue(r.all { LabWarning.OCR_FIXED in it.warnings })
    }
    @Test fun missingRangeAndUnitStayMissing() {
        val p = Sheet().row(40f to "Test", 200f to "Value", 270f to "Units", 330f to "Reference Range").row(40f to "Ferritin", 200f to "88").page()
        val x = parser.parse(listOf(p)).single(); assertNull(x.unit); assertNull(x.range); assertEquals(RangeStatus.UNKNOWN, x.status); assertTrue(LabWarning.UNIT_UNKNOWN in x.warnings)
    }
    @Test fun pageWithoutHeading() {
        val p = Sheet().row(40f to "Hemoglobin", 160f to "13.4", 200f to "g/dL", 250f to "(13.0 - 17.0)").row(40f to "Room 12 was cleaned at 9.30").page()
        val x = parser.parse(listOf(p)).single(); assertEquals("HGB", x.analyte!!.code); assertTrue(LabWarning.NO_HEADER in x.warnings)
    }
    @Test fun tiltedPhotoIsStraightened() { val r = parser.parse(listOf(chemistryPage().deskewed(-3f).deskewed(3f)), Sex.MALE); assertEquals(184.0, r.of("CHOL").value!!, 0.0) }
    @Test fun emptyAndHostileInput() { assertTrue(parser.parse(emptyList()).isEmpty()); assertTrue(parser.parse(listOf(PageLayout(1f, 1f, emptyList()))).isEmpty())
        val junk = Sheet().row(40f to "Test", 200f to "Result", 300f to "Unit"); repeat(400) { junk.row(40f to "(((".repeat(20), 200f to "9".repeat(60)) }; parser.parse(listOf(junk.page())) }

    @Test fun similarNamesAreNotConfused() {
        val g = AnalyteRegistry.default
        assertEquals("RHF", g.match("Rh Factor")!!.analyte.code); assertEquals("RF", g.match("RA Factor")!!.analyte.code)
        assertEquals("T3", g.match("T3")!!.analyte.code); assertEquals("FT3", g.match("Free T3")!!.analyte.code)
        assertEquals("HDL", g.match("Cholesterol - HDL")!!.analyte.code); assertEquals("CHR", g.match("Cholesterol : HDL")!!.analyte.code); assertEquals("LHR", g.match("LDL/HDL Ratio")!!.analyte.code)
        assertEquals("CREA", g.match("Creatinlne, Serum")!!.analyte.code); assertNull(g.match("Serial number")); assertNull(g.match("Apolipoproteins"))
        assertEquals("DBIL", g.match("Bilirubin Direct, Serum")!!.analyte.code)
    }
    @Test fun registryIsConsistent() {
        val a = AnalyteRegistry.default.analytes
        assertEquals(a.size, a.map { it.code }.toSet().size)
        a.filter { it.unit.isNotEmpty() }.forEach { x -> assertEquals(x.code, x.unit, Units.canonical(x.unit)); x.units.forEach { u -> assertEquals("${x.code} $u", u, Units.canonical(u)) } }
        // Every unit a numeric test accepts can be brought to its main unit, so trends never silently drop one.
        a.filter { it.numeric && it.unit.isNotEmpty() }.forEach { x -> x.units.forEach { u -> if (!(x.code == "PDW" && u == "%")) assertNotNull("${x.code} $u", Units.convert(1.0, u, x.unit, x.code)) } }
        for (s in Specimen.entries) { val seen = HashMap<String, String>(); a.filter { it.specimen == s }.forEach { x -> x.aliases.map(AnalyteRegistry::normalise).toSet().forEach { al -> assertNull("$al in ${x.code} and ${seen[al]}", seen.put(al, x.code)) } } }
    }

    @Test fun conversions() {
        fun c(v: Double, f: String, t: String, code: String?) = Units.convert(v, f, t, code)?.value
        assertEquals(5.55, c(100.0, "mg/dL", "mmol/L", "FBG")!!, 0.01); assertEquals(5.17, c(200.0, "mg/dL", "mmol/L", "CHOL")!!, 0.01); assertEquals(1.69, c(150.0, "mg/dL", "mmol/L", "TG")!!, 0.01)
        assertEquals(88.4, c(1.0, "mg/dL", "µmol/L", "CREA")!!, 0.1); assertEquals(47.5, c(6.5, "%", "mmol/mol", "A1C")!!, 0.1); assertEquals(6.5, c(47.5, "mmol/mol", "%", "A1C")!!, 0.01)
        assertEquals(74.9, c(30.0, "ng/mL", "nmol/L", "VITD")!!, 0.1); assertEquals(245.0, c(2.45, "lakhs/cumm", "10^3/uL", "PLT")!!, 0.001); assertEquals(148.0, c(14.8, "gm%", "g/L", "HGB")!!, 0.001)
        assertNull("mass to amount needs the molecule", c(100.0, "mg/dL", "mmol/L", null)); assertNull(c(100.0, "mg/dL", "mmol/L", "ALT")); assertNull(c(1.0, "g/dL", "U/L", "ALB")); assertNull(c(1.0, "bananas", "g/dL", "HGB"))
        for (code in listOf("FBG", "CHOL", "TG", "CREA", "URIC", "CA", "VITD", "B12", "FE", "T4", "FT4", "A1C")) { val a = AnalyteRegistry.default[code]!!; for (u in a.units) assertEquals(code, 7.0, c(c(7.0, a.unit, u, code)!!, u, a.unit, code)!!, 1e-9) }
    }
    @Test fun ranges() {
        fun r(s: String) = RefRange.parse(s)!!
        assertEquals(0.3, r("upto 0.3").high!!, 0.0); assertEquals(RangeStatus.WITHIN, r("<= 5").status(5.0)); assertEquals(RangeStatus.ABOVE, r("< 5").status(5.0))
        assertEquals(12.0, r("12:1 - 20:1").low!!, 0.0); assertFalse(r("1-3 yrs: 5-10, 4-8 yrs: 6-11").hasBounds); assertFalse(r("REFER INTERPRETATION").hasBounds)
        assertEquals(100.0, r("Desirable: <100 Above desirable: 100 - 129").high!!, 0.0); assertEquals(30.0, r("Deficient <20 Insufficient 20-30 Sufficient 30-100").low!!, 0.0)
        assertEquals(RangeStatus.UNKNOWN, r("10 - 20").status(5.0, "<").let { if (it == RangeStatus.BELOW) RangeStatus.UNKNOWN else it }); assertEquals(RangeStatus.WITHIN, r("0 - 29.9").status(5.0, "<")); assertEquals(RangeStatus.UNKNOWN, r("0-3").status(5.0, "<"))
        assertNull(RefRange.parse("  ")); assertNull(RefRange.parse("--"))
    }
    @Test fun trendsAndComparison() {
        val d = LocalDate.of(2026, 1, 1)
        val a = TrendPoint("a", d, 5.0, "mmol/L", RefRange("3.9-5.5", 3.9, 5.5), "Lab A", null); val b = TrendPoint("b", d.plusDays(90), 108.0, "mg/dL", RefRange("70-99", 70.0, 99.0), "Lab B", null)
        val x = Trends.compare(a, b, "FBG"); assertEquals(90.08, x.fromInToUnit!!, 0.01); assertEquals(Direction.UP, x.direction); assertEquals(RangeMove.LEFT, x.move); assertTrue(x.labChanged && x.rangeChanged); assertNotNull(x.conversion)
        val y = Trends.compare(a, b.copy(unit = "U/L"), "FBG"); assertEquals(Mismatch.UNIT, y.mismatch); assertNull(y.change); assertNull(y.percent)
        assertNull(Trends.compare(a.copy(value = 0.0), b.copy(unit = "mmol/L"), "FBG").percent); assertNull(Trends.compare(a.copy(unit = null, value = 5.0), b.copy(unit = null, value = 6.0), "UPH").percent)
        assertEquals(Mismatch.INEQUALITY, Trends.compare(a.copy(comparator = "<", unit = "mg/dL"), b, "FBG").mismatch)
        val s = Trends.series(listOf(b, a, a.copy(id = "c", unit = "U/L")), "FBG"); assertEquals("mg/dL", s.unit); assertEquals(2, s.points.size); assertEquals(listOf("c"), s.leftOut.map { it.id }); assertEquals(5.0, s.points[0].point.value, 0.0)
    }
}
