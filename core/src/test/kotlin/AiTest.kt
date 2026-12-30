import io.github.arnavdugad.healthvault.core.ai.*
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.lab.*
import org.junit.Assert.*
import io.github.arnavdugad.healthvault.core.meds.RxPlan
import org.junit.Test
import java.time.LocalDate

/** Everything here is invented: people, places and values. */
class ReadingTest {
    private fun table(conf: Float = 0.9f, vararg rows: List<String>) = Sheet().row(40f to "Investigation", 260f to "Result", 380f to "Unit", 450f to "Bio. Ref. Interval", conf = conf).also { s -> rows.forEach { r -> s.row(*r.mapIndexedNotNull { i, t -> if (t.isEmpty()) null else floatArrayOf(46f, 260f, 380f, 450f)[i] to t }.toTypedArray(), conf = conf) } }.page()
    private fun one(vararg r: String, conf: Float = 0.9f) = LabParser().parse(listOf(table(conf, r.toList()))).single()

    @Test fun `units spoilt by text recognition are repaired and marked`() {
        for ((name, read, right) in listOf(Triple("Lymphocytes", "96", "%"), Triple("Platelet Count", "1043/uL", "10^3/uL"), Triple("Creatinine", "mg/d1", "mg/dL"))) {
            val f = one(name, "30.5", read, "20-40"); assertEquals("$name $read", Units.canonical(right), Units.canonical(f.unit)); assertTrue(LabWarning.UNIT_FIXED in f.warnings) }
    }
    @Test fun `print from the file itself is never repaired`() { val f = one("Creatinine", "1.2", "mg/d1", "0.6-1.3", conf = 1f); assertEquals("mg/d1", f.unit); assertTrue(LabWarning.UNIT_UNKNOWN in f.warnings) }
    @Test fun `an unclear unit stays unclear`() { assertNull(UnitRepair.repair("??", AnalyteRegistry.default["CREAT"])); assertNull(UnitRepair.repair(null, AnalyteRegistry.default["CREAT"])) }
    @Test fun `a flag stuck to its value`() { val f = one("Lymphocytes", "H48", "%", "20-40"); assertEquals(48.0, f.value!!, 0.0); assertEquals("H", f.printedFlag); assertNull(LabParser.read("T48")) }
    @Test fun `a spoilt unit after a word is not part of the word`() { for (read in listOf("Nil /pf", "Nil Ipf", "Nil /lpf")) { val v = LabParser.read(read)!!; assertEquals(read, "Nil", v.text) } }
    @Test fun `a letter for the digit in HbA1c`() = assertEquals("A1C", AnalyteRegistry.default.match("HbAlc")?.analyte?.code)
    @Test fun `gaps are cells worth a second look`() { val g = LabParser().gaps(table(0.9f, listOf("Lymphocytes", "30.5", "", "20-40"), listOf("Creatinine", "1.1", "mg/dL", ""))); assertEquals(setOf(Gap.Kind.UNIT, Gap.Kind.RANGE), g.map { it.kind }.toSet()) }
    @Test fun `a dash joins the line it stands in`() { val w = listOf(Word("0.6", 10f, 100f, 30f, 110f), Word("-", 33f, 104f, 37f, 105.5f), Word("1.3", 40f, 100f, 60f, 110f)); assertEquals(listOf("0.6 - 1.3"), PageLayout(500f, 700f, w).lines().map { it.text }) }

    private fun words(s: String, y: Float = 50f) = s.split(' ').mapIndexed { i, t -> Word(t, 10f + i * 60, y, 60f + i * 60, y + 10) }
    @Test fun `poor hidden text of a scan is thrown away`() {
        val seen = PageLayout(1000f, 1400f, words("Ultrasound report liver normal kidney spleen gallbladder pancreas bladder prostate"))
        val good = seen.copy(words = seen.words.map { it.copy(conf = 1f) }); val bad = PageLayout(1000f, 1400f, words("Ukrasormd repcrt lwer nonnal ktdnay spieen qallbiadder pancneas bIaddar prostale"))
        assertSame(seen, Reading.combine(bad, seen)); assertEquals(good.words.size, Reading.combine(good, seen).words.size); assertSame(seen, Reading.combine(null, seen))
    }
    @Test fun `a drawn heading is added to the text of the page`() { val own = PageLayout(1000f, 1400f, words("Haemoglobin result value unit range normal platelet count", 300f)); val seen = PageLayout(1000f, 1400f, words("Sunrise Diagnostics", 40f) + own.words); assertEquals(own.words.size + 2, Reading.combine(own, seen).words.size) }
}

class ResultReaderTest {
    private fun page(conf: Float, vararg r: Array<Pair<Float, String>>) = Sheet().row(40f to "Investigation", 260f to "Result", 380f to "Unit", 450f to "Bio. Ref. Interval", conf = conf).also { s -> r.forEach { s.row(*it, conf = conf) } }.page()
    private fun row(n: String, v: String, u: String, r: String) = arrayOf(46f to n, 260f to v, 380f to u, 450f to r)
    private fun both(p: PageLayout, ai: String) = ResultReader.merge(LabParser().parse(listOf(p)), ResultReader.parse(ai), p, 0)

    @Test fun `agreement makes a reading surer`() { val p = page(0.9f, row("Creatinine", "1.21", "mg/dL", "0.6-1.3")); val a = LabParser().parse(listOf(p)).single(); val b = both(p, "Creatinine|1.21|mg/dL|0.6-1.3\nEND").single(); assertTrue(b.confidence > a.confidence); assertEquals(a.value, b.value) }
    @Test fun `disagreement is marked and the page wins`() { val b = both(page(0.9f, row("Creatinine", "1.21", "mg/dL", "0.6-1.3")), "Creatinine|1.3|mg/dL|0.6-1.3\nEND").single(); assertEquals(1.21, b.value!!, 0.0); assertTrue(LabWarning.AI_DIFFERS in b.warnings) }
    @Test fun `invented rows are dropped`() { val b = both(page(0.9f, row("Creatinine", "1.21", "mg/dL", "0.6-1.3")), "Creatinine|1.21|mg/dL|0.6-1.3\nTSH|2.4|uIU/mL|0.4-4.2\nSodium|139|mmol/L|136-145\nEND"); assertEquals(1, b.size) }
    @Test fun `a row the parser lost is found and marked`() {
        val p = Sheet().row(40f to "Creatinine 1.21 mg/dL 0.6-1.3", conf = 0.9f).row(40f to "Serum potassium value today", 300f to "4.4", 340f to "mmol/L", 420f to "3.5-5.1", conf = 0.9f).page()
        val b = ResultReader.merge(emptyList(), ResultReader.parse("Potassium|4.4|mmol/L|3.5-5.1\nEND"), p, 0).single(); assertEquals("K", b.analyte?.code); assertEquals(4.4, b.value!!, 0.0); assertEquals(5.1, b.range!!.high!!, 0.0); assertTrue(LabWarning.AI_ONLY in b.warnings); assertTrue(b.confidence < 0.7) }
    @Test fun `the model fills a missing unit but not one that does not fit`() {
        val p = page(0.9f, row("Lymphocytes", "30.5", "", "20-40")); val b = both(p, "Lymphocytes|30.5|%|20-40\nEND").single(); assertEquals("%", b.unit); assertTrue(LabWarning.UNIT_FIXED in b.warnings)
        assertNull(both(p, "Lymphocytes|30.5|mg/dL|20-40\nEND").single().unit) }
    @Test fun `a range with other numbers than the page is not taken`() { val b = both(page(0.9f, row("Lymphocytes", "30.5", "%", "")), "Lymphocytes|30.5|%|20-45\nEND").single(); assertNull(b.range) }
    @Test fun `chatter around the lines does no harm`() = assertEquals(listOf(ResultReader.Row("TSH", "2.4", "uIU/mL", "0.4-4.2")), ResultReader.parse("Here are the results:\ntest name|value|unit|range\n- TSH|2.4|uIU/mL|0.4-4.2\nNote|\nEND\nT4|9|x|y"))
}

class InsightTest {
    private val today = LocalDate.of(2026, 12, 30)
    private val page = Sheet().row(200f to "Lotus Imaging Centre").row(40f to "Name : Mrs. Kavita Example", 300f to "Date : 12/03/2026").row(40f to "Referred by Dr. Nila Marlowe MD").row(40f to "ULTRASOUND OF ABDOMEN").row(40f to "Liver measures 15.5 cm and is brighter than usual").row(40f to "Impression : Grade 1 fatty liver. Advise clinical correlation").page()
    private fun read(s: String, pictured: Boolean = false) = InsightReader.parse(s, listOf(page), pictured, today)

    @Test fun readsTheLines() {
        val r = read("KIND|RADIOLOGY\nTITLE|Ultrasound of the abdomen\nPATIENT|Mrs. Kavita Example\nPLACE|Lotus Imaging Centre\nDOCTOR|Dr. Nila Marlowe MD\nDATE|2026-03-12\nSUMMARY|The abdomen was examined with ultrasound. The report concludes grade 1 fatty liver.\nFINDING|Liver 15.5 cm, brighter than usual\nNEXT|Clinical correlation\nEND")
        assertEquals(DocCategory.RADIOLOGY, r.kind); assertEquals("Mrs. Kavita Example", r.patient!!.text); assertEquals("Dr. Nila Marlowe", r.doctor!!.text); assertEquals(LocalDate.of(2026, 3, 12).toEpochDay(), r.day); assertTrue(r.daySure); assertEquals(1, r.findings.size); assertEquals(1, r.next.size); assertTrue(r.summary.contains("fatty liver"))
    }
    @Test fun `what is not on the page is left out`() { val r = read("PATIENT|John Smith\nDATE|2025-01-01\nFINDING|Liver 17.2 cm\nFINDING|Liver 15.5 cm\nSUMMARY|The liver is 17.2 cm long. It is bright.\nPLACE|hospital"); assertNull(r.patient); assertNull(r.day); assertEquals(listOf("Liver 15.5 cm"), r.findings.map { it.text }); assertEquals("It is bright.", r.summary); assertNull(r.place) }
    @Test fun `from a picture it is kept but marked`() { val r = read("PATIENT|John Smith\nFINDING|Liver 17.2 cm", true); assertFalse(r.patient!!.sure); assertFalse(r.findings.single().sure) }
    @Test fun `medicines are taken apart by their look`() {
        val r = InsightReader.parse("KIND|PRESCRIPTION\nMEDICINE|Tab Azithral|500|1-0-0|3 days|\nMEDICINE|Pan 40|1-0-0|before food|5 days|\nMEDICINE|Dolo|650|SOS if fever\nMEDICINE|none", listOf(PageLayout(1f, 1f, emptyList())), true, today)
        assertEquals(listOf("Azithral", "Pan 40", "Dolo"), r.medicines.map { it.name }); assertEquals(Rx("Azithral", "500", "1-0-0", "3 days", "", false), r.medicines[0]); assertEquals("before food", r.medicines[1].food); assertEquals("5 days", r.medicines[1].duration); assertEquals("", r.medicines[1].strength); assertTrue(r.medicines[2].pattern.startsWith("SOS"))
    }
    @Test fun `medicine orders in a summary are refused`() = assertEquals("", read("SUMMARY|You should stop taking the tablets.").summary)
    @Test fun `only bills have a total`() { val p = Sheet().row(40f to "Invoice Net amount 1,250.00").page(); assertEquals(125000L, InsightReader.parse("KIND|BILL\nTOTAL|1,250.00", listOf(p), false, today).total); assertNull(InsightReader.parse("KIND|LAB\nTOTAL|1,250.00", listOf(p), false, today).total) }
}

class AnswerCheckTest {
    private val src = listOf(Source(1, "2 Mar 2026 Potassium: 5.5 mmol/L (range 3.5-5.1; ABOVE range)", "Potassium", RangeStatus.ABOVE), Source(2, "2 Mar 2026 Sodium: 139 mmol/L (range 136-145; within range)", "Sodium", RangeStatus.WITHIN),
        Source(3, "2 Mar 2026 High sensitivity CRP: 1.2 mg/L (range <3; within range)", "High sensitivity CRP", RangeStatus.WITHIN), Source(4, "2 Mar 2026 Vitamin D: 18 ng/mL (range 30-100; BELOW range)", "Vitamin D", RangeStatus.BELOW), Source(5, "1 Sep 2025 Vitamin D: 12 ng/mL (range 30-100; BELOW range)", "Vitamin D", RangeStatus.BELOW))
    private fun ok(s: String) = AnswerCheck.check(s, src, "how is it").let { assertTrue("$s -> ${it.left}", it.left.isEmpty()); it }
    private fun bad(s: String, p: Problem) = assertEquals(s, listOf(p), AnswerCheck.check(s, src).left.map { it.second })

    @Test fun `true sentences pass`() {
        ok("Your Potassium is 5.5 mmol/L, which is above the normal range [1]."); ok("Sodium [2] and High sensitivity CRP [3] are both within their ranges."); ok("Potassium [1] is raised, but sodium [2] is normal."); ok("Vitamin D [4] is still low, it was 12 ng/mL on 1 Sep 2025 [5].")
        ok("Vitamin D has risen by 6 ng/mL [4][5]."); ok("That is 50% more than before [4][5]."); ok("Two of these 4 tests are outside the range [1, 4]."); ok("I cannot tell you whether to take potassium tablets."); ok("Sodium is not above its range [2].")
    }
    @Test fun `a wrong statement about the range is caught`() { bad("Your potassium [1] is within the normal range.", Problem.STATUS); bad("Sodium [2] is elevated.", Problem.STATUS); bad("Potassium [1] and sodium [2] are both within the range.", Problem.STATUS); bad("Vitamin D is above the range [4].", Problem.STATUS) }
    @Test fun `numbers from nowhere are caught`() { bad("Your potassium is 6.1 mmol/L [1].", Problem.NUMBER); bad("It rose by 9 ng/mL [4][5].", Problem.NUMBER) }
    @Test fun `treatment and diagnosis are refused`() { bad("You should take vitamin D supplements.", Problem.ADVICE); bad("Stop taking your tablets today.", Problem.ADVICE); bad("You have a kidney disease.", Problem.ADVICE); bad("This means you have a vitamin deficiency.", Problem.ADVICE) }
    @Test fun `bad sentences go, good ones and the form stay`() {
        val c = AnswerCheck.check("**Overall** it looks fine.\n- Potassium is 5.5 mmol/L [1]. Sodium [2] is high.\n- Vitamin D is low [4][99].\nNEXT: What does potassium do? | How did vitamin D change?", src)
        assertEquals("Overall it looks fine.\n• Potassium is 5.5 mmol/L [1].\n• Vitamin D is low [4].", c.text); assertEquals(listOf(1, 4), c.cited); assertEquals(listOf("What does potassium do?", "How did vitamin D change?"), c.next)
    }
    @Test fun `thoughts are not shown`() = assertEquals("Fine.", AnswerCheck.clean("<|channel>thought\nlet me see<channel|>Fine."))
    @Test fun `emergencies come before any answer`() { assertTrue(Guard.urgent("My father has chest pain")); assertTrue(Guard.urgent("she can’t breathe")); assertFalse(Guard.urgent("When was the last chest X-ray?")); assertFalse(Guard.urgent("How is my heart?")) }
}

class GroundingTest {
    private val src = listOf(Source(1, "HbA1c: 7.1 % on 29 Sep 2026 (range 4.0 – 5.6; ABOVE range). Earlier: 8.4 on 16 Sep 2025", "HbA1c", RangeStatus.ABOVE, setOf(RangeStatus.ABOVE)), Source(2, "Measured at home, glucose: 124 mg/dL on 29 Dec 2026", "Glucose"), Source(3, "Current medicine: Metformin 500 mg, 2 times a day, for Diabetes, since 25 Nov 2025", "Metformin"))
    @Test fun `a missing source is added`() { val r = AnswerCheck.check("The HbA1c was 7.1 % on 29 Sep 2026.", src); assertEquals("The HbA1c was 7.1 % on 29 Sep 2026 [1].", r.text); assertEquals(listOf(1), r.cited) }
    @Test fun `a wrong source is put right`() { val r = AnswerCheck.check("The HbA1c was 7.1 % on 29 Sep 2026, above the range [3].", src); assertEquals("The HbA1c was 7.1 % on 29 Sep 2026, above the range [1].", r.text); assertTrue(r.left.isEmpty()) }
    @Test fun `two facts in one sentence get both sources`() { val r = AnswerCheck.check("His HbA1c was 7.1 % and his glucose at home 124 mg/dL [1].", src); assertEquals(listOf(1, 2), r.cited); assertTrue(r.left.isEmpty()) }
    @Test fun `a value of another test is not believed`() { val r = AnswerCheck.check("The HbA1c was 124 % [1].", src); assertEquals("", r.text); assertEquals(Problem.NUMBER, r.left.single().second) }
    @Test fun `within a range that does not exist`() { val r = AnswerCheck.check("The glucose at home was 124 mg/dL on 29 Dec 2026, which is within the range.", src); assertEquals("", r.text); assertEquals(Problem.STATUS, r.left.single().second) }
    @Test fun `describing a medicine is no advice`() { for (s in listOf("Dev takes Metformin 500 mg twice a day [3].", "He is taking Metformin 500 mg for diabetes [3].", "You take Metformin 500 mg since 25 Nov 2025 [3].")) assertFalse(s, Guard.advises(s)); for (s in listOf("You should take Metformin 500 mg.", "Stop taking the tablets.", "He can stop the Metformin 500 mg dose.", "Please increase the dose.", "I recommend taking a supplement.")) assertTrue(s, Guard.advises(s)) }
    @Test fun `questions without their word in front`() { val r = AnswerCheck.check("Ask his doctor about it. | When was HbA1c last tested? | Have you discussed this with his doctor yet?", src); assertEquals("Ask his doctor about it.", r.text); assertEquals(listOf("When was HbA1c last tested?"), r.next) }
    @Test fun `questions on the same line`() { val r = AnswerCheck.check("Speak with his doctor. NEXT: What is the dose?", src); assertEquals("Speak with his doctor.", r.text); assertEquals(listOf("What is the dose?"), r.next) }
    @Test fun `an earlier value has its own status`() { val s = listOf(Source(1, "TSH: 3.90 on 16 Nov 2026 (range 0.35 – 4.94; within range). Earlier: 4.60 on 16 May 2026 (within range), 5.10 on 15 Nov 2025 (ABOVE range)", "TSH", RangeStatus.WITHIN, setOf(RangeStatus.WITHIN, RangeStatus.ABOVE), mapOf("3.9" to RangeStatus.WITHIN, "3.90" to RangeStatus.WITHIN, "4.6" to RangeStatus.WITHIN, "4.60" to RangeStatus.WITHIN, "5.1" to RangeStatus.ABOVE, "5.10" to RangeStatus.ABOVE)))
        assertEquals(Problem.STATUS, AnswerCheck.check("The TSH was 4.60 on 16 May 2026, which was above the range [1].", s).left.single().second); for (t in listOf("The TSH was 5.10 on 15 Nov 2025, which was above the range [1].", "The TSH fell from 5.10 to 3.90 and is now within the range [1].")) assertTrue(t, AnswerCheck.check(t, s).left.isEmpty()) }
    @Test fun `a source is looked for by the subject of the line`() { val s = src + Source(4, "Triglycerides: 160 mg/dL on 29 Sep 2026. Earlier: 172 on 29 May 2026", "Triglycerides") + Source(5, "Fasting glucose: 134 mg/dL. Earlier: 172 on 29 May 2026", "Fasting glucose")
        assertEquals("• Triglycerides: 160 mg/dL now [4]. Before, on 29 May 2026, it was 172 mg/dL [4].", AnswerCheck.check("- Triglycerides: 160 mg/dL now [4]. Before, on 29 May 2026, it was 172 mg/dL [5].", s).text) }
    @Test fun `a source is named once in a sentence, and nothing is echoed`() = assertEquals("The HbA1c is above the range at 7.1 % [1].", AnswerCheck.check("The HbA1c [1] is above the range [1] at 7.1 % [1].\nABOUT: Lab report of Dev", src).text)
    @Test fun `no targets that nobody set`() { assertEquals(Problem.STATUS, AnswerCheck.check("This is moving within the target range for Type 2 diabetes.", src).left.single().second); assertEquals("The HbA1c was 7.1 %, above the range of 4.0 – 5.6 [1].", AnswerCheck.check("The HbA1c was 7.1 %, above the target range of 4.0 – 5.6 [1].", src).text); assertTrue(AnswerCheck.check("Which target range is right for him?", src).left.isEmpty()) }
    @Test fun `how to take a medicine must stand beside it`() { fun line(y: Float, s: String) = s.split(' ').mapIndexed { i, w -> Word(w, 10f + i * 60, y, 60f + i * 60, y + 10) }
        val page = PageLayout(600f, 800f, line(10f, "Tab. Metformin 500 mg 1-0-1 after food") + line(40f, "Tab. Telmisartan 40 mg 1-0-0")); val m = InsightReader.parse("KIND|PRESCRIPTION\nMEDICINE|Metformin|500 mg|1-0-1||after food\nMEDICINE|Telmisartan|40 mg|1-0-0||before or after food\nEND", listOf(page), false, LocalDate.of(2026, 12, 30)).medicines
        assertEquals(listOf("after food", ""), m.map { it.food }); assertTrue(m.all { it.sure }); val w = InsightReader.parse("KIND|PRESCRIPTION\nMEDICINE|Telmisartan|40 mg|1-0-1||after food\nEND", listOf(page), false, LocalDate.of(2026, 12, 30)).medicines.single(); assertEquals("", w.food); assertFalse(w.sure) }
    @Test fun `a claim without a number is held against its record`() { assertEquals("The HbA1c is above the range [1].", AnswerCheck.check("The HbA1c is above the range.", src).text); assertEquals(Problem.STATUS, AnswerCheck.check("The HbA1c is within the range.", src).left.single().second) }
    @Test fun `a home reading is not judged by the range of a laboratory`() { val s = src + Source(4, "Fasting glucose: 134 mg/dL on 29 Sep 2026 (range 70 – 99; ABOVE range)", "Fasting glucose", RangeStatus.ABOVE); assertEquals(Problem.STATUS, AnswerCheck.check("The glucose of 124 mg/dL is above the range of 70 – 99 for fasting glucose [4][2].", s).left.single().second) }
    @Test fun `what was just asked is no new question`() = assertEquals(listOf("When was it last tested?"), AnswerCheck.check("Yes.\nNEXT: What does the insurance cover? | When was it last tested?", src, "When does our insurance end and what does it cover?").next)
    @Test fun `offers are not questions to ask`() = assertEquals(listOf("Which other results are high?"), AnswerCheck.check("Fine.\nNEXT: Would you like to know more? | Which other results are high?", src).next)
    @Test fun `no apology, nothing twice`() { val r = AnswerCheck.check("I apologize if there was any confusion. I will re-check the records.\n- HbA1c was 7.1 % [1]\n- HbA1c was 7.1 % [2]\n- Metformin is for diabetes [3]", src); assertEquals("• HbA1c was 7.1 % [1]\n• Metformin is for diabetes [3]", r.text) }
    @Test fun `capitals from the records are not shouted`() = assertEquals("It is above the range.", AnswerCheck.clean("It is ABOVE the range."))
    @Test fun `a lab report is not summed up before it is confirmed`() { val p = listOf(PageLayout(600f, 800f, listOf(Word("Platelets", 10f, 10f, 60f, 20f), Word("265", 80f, 10f, 100f, 20f)))); val i = InsightReader.parse("KIND|LAB\nTITLE|Health check\nSUMMARY|Platelets are low.\nFINDING|Platelets 265\nEND", p, false, LocalDate.of(2026, 12, 30)); assertEquals("", i.summary); assertTrue(i.findings.isEmpty()); assertEquals("Health check", i.title) }
}

/** "Both", "these" and "all the others" name no record. They are held against the ones just spoken of. */
class PronounTest {
    private val src = listOf(Source(1, "Vitamin D: 26.5 ng/mL on 16 Nov 2026 (range 30 – 100; BELOW range); before: 19.8 on 16 May 2026", "Vitamin D", RangeStatus.BELOW, setOf(RangeStatus.BELOW)), Source(2, "Hemoglobin: 12.3 g/dL on 16 Nov 2026 (range 12 – 15; within range); before: 11.9 on 16 May 2026", "Hemoglobin", RangeStatus.WITHIN, setOf(RangeStatus.BELOW)),
        Source(3, "TSH: 3.90 on 16 Nov 2026 (range 0.35 – 4.94; within range)", "TSH", RangeStatus.WITHIN), Source(4, "Metformin 500 mg, 2 times a day", "Metformin"))
    private val told = "Vitamin D went up from 19.8 to 26.5 [1]. Hemoglobin rose from 11.9 to 12.3 [2]. "
    private fun left(s: String) = AnswerCheck.check(s, src).left.map { it.second }
    private fun bad(s: String) = assertEquals(s, listOf(Problem.STATUS), left(s)); private fun ok(s: String) = assertEquals(s, emptyList<Problem>(), left(s))

    @Test fun `both is only true when it is true for both`() { bad(told + "Both of these values are within their normal limits."); bad(told + "They both are normal."); ok("Hemoglobin is 12.3 [2]. TSH is 3.90 [3]. Both of these values are within their normal limits.") }
    @Test fun `it speaks about the sentence before`() { bad("Vitamin D is 26.5 now [1]. It is within the range."); ok("Vitamin D is 26.5 now [1]. It is still below the range."); ok(told + "This is within the range."); bad(told + "This is below the range.") }
    @Test fun `the others are those not named yet`() { ok("Vitamin D is 26.5, below the range [1]. All other results are within the range."); bad("Hemoglobin is 12.3 [2]. All other results are within the range.") }
    @Test fun `everything means everything`() { bad("Everything is normal."); bad("All results are within the range."); bad("None of the results are below the range."); ok("None of the results are above the range.") }
    @Test fun `the past is not the present`() { ok(told + "Both were below the range before."); bad(told + "Both are below the range now.") }
    @Test fun `a claim about nothing is not kept`() { bad("They are within the range."); ok("These are below the range:\n- Vitamin D 26.5 ng/mL [1]"); ok("Most results are within the range.") }
}

class RxPlanTest {
    private fun t(p: String) = RxPlan.times(p).map { it.minute / 60 to it.amount }
    @Test fun `dose patterns become times of day`() { assertEquals(listOf(8 to 1.0, 21 to 1.0), t("1-0-1")); assertEquals(listOf(8 to 0.5, 14 to 1.0, 21 to 2.0), t("1/2 - 1 - 2")); assertEquals(listOf(21 to 1.0), t("0-0-1")); assertEquals(4, t("1-1-1-1").size) }
    @Test fun `abbreviations and words do too`() { assertEquals(listOf(8 to 1.0), t("OD")); assertEquals(2, t("BD").size); assertEquals(3, t("tds after food").size); assertEquals(listOf(21 to 1.0), t("once at night")); assertEquals(listOf(21 to 1.0), t("HS")); assertEquals(2, t("twice a day").size) }
    @Test fun `what is not understood stays empty`() { assertTrue(t("as directed").isEmpty()); assertTrue(t("").isEmpty()); assertTrue(t("0-0-0").isEmpty()); assertTrue(t("9-9-9").isEmpty()) }
    @Test fun `length of the course`() { assertEquals(5, RxPlan.days("5 days")); assertEquals(14, RxPlan.days("x 2 weeks")); assertEquals(30, RxPlan.days("1 month")); assertEquals(10, RxPlan.days("10/7")); assertNull(RxPlan.days("to continue")); assertTrue(RxPlan.needed("SOS")); assertFalse(RxPlan.needed("1-0-1")) }
}
