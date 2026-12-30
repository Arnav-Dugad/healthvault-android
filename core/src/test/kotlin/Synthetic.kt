import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.core.lab.Word

/** Draws invented report pages: each text is placed at a column, words are spaced like print. */
class Sheet(private val width: Float = 595f, private val height: Float = 842f) {
    private val words = ArrayList<Word>(); private var y = 60f
    fun row(vararg cells: Pair<Float, String>, gap: Float = 14f, conf: Float = 1f): Sheet {
        for ((x, text) in cells) { var at = x; for (w in text.split(' ').filter { it.isNotEmpty() }) { val len = w.length * 4.6f; words += Word(w, at, y, at + len, y + 9f, conf); at += len + 2.6f } }
        y += gap; return this
    }
    fun page(shuffleSeed: Int? = null) = PageLayout(width, height, if (shuffleSeed == null) words.toList() else words.shuffled(kotlin.random.Random(shuffleSeed)))
}

/** Indian hospital style: method lines, wrapped names and flags left of the value. */
fun hospitalPage() = Sheet()
    .row(150f to "Shanti Nagar Hospital and Research Centre").row(250f to "HAEMATOLOGY")
    .row(40f to "UHID : 1002003", 200f to "Name : MRS. Kavita Example", 400f to "Collected : 04/03/26 08:10")
    .row(40f to "Reg. No. : OPD-1", 200f to "Age/Gender : 47 Y / FEMALE", 400f to "Reported : 05/03/26 11:00")
    .row(40f to "Investigation", 260f to "Result", 380f to "Unit", 450f to "Bio. Ref. Interval")
    .row(40f to "CBC (COMPLETE BLOOD COUNT)")
    .row(46f to "Haemoglobin (Hb)", 260f to "11.2", 380f to "g/dL", 450f to "12.00-15.00").row(46f to "Method: Non-Cyanide Colorimetric").row(46f to "Measurement")
    .row(46f to "Mean Corpuscular Hemoglobin", 260f to "28.1", 380f to "pg", 450f to "27.00-32.00").row(46f to "Method: Calculated")
    .row(46f to "Mean Corpuscular Hemoglobin", 260f to "32.4", 380f to "gm/dL", 450f to "31.50-34.50").row(46f to "Concentration (MCHC)").row(46f to "Method: Calculated")
    .row(46f to "Lymphocytes", 236f to "H", 260f to "44.6", 380f to "%", 450f to "20-40")
    .row(46f to "Platelet Count", 260f to "2,45,000", 380f to "/cumm", 450f to "150000-410000")
    .row(40f to "Remark :").row(60f to "Haemoglobin below 7 g/dL needs", 260f to "9", 330f to "attention in all adults")
    .page(7)

fun chemistryPage() = Sheet()
    .row(200f to "Sunrise Diagnostics").row(40f to "Patient Name : Mr. Rohan Example", 330f to "Collection Date : 11/Jul/2026 06:52AM")
    .row(250f to "BIOCHEMISTRY")
    .row(40f to "Test Name", 200f to "Result", 270f to "Unit", 330f to "Bio. Ref. Interval", 460f to "Method")
    .row(40f to "Cholesterol - Total", 200f to "184", 270f to "mg/dL", 330f to "Low (desirable): < 200", 460f to "Enzymatic").row(330f to "Moderate (borderline)").row(330f to "200-239 High: >= 240")
    .row(40f to "Cholesterol - HDL", 200f to "39", 270f to "mg/dL", 330f to "Male > 40, Female > 50")
    .row(40f to "Cholesterol : HDL Cholesterol", 200f to "4.7", 270f to "Ratio", 330f to "3.5-4.5")
    .row(40f to "Creatinine", 200f to "1.21", 270f to "mg/dL", 330f to "0.6-1.3")
    .row(40f to "eGFR", 200f to "73", 270f to "mL/min/1.73", 330f to ">=90").row(270f to "sq m")
    .row(40f to "TSH", 200f to "1.8Z8", 270f to "uIU/mL", 330f to "0.35-4.94")
    .row(40f to "T3, Total", 200f to "1.37", 270f to "ng/mL", 330f to "0.35 - 1.93")
    .row(40f to "BUN/Creatinine Ratio", 200f to "9.9", 270f to "Ratio", 330f to "12:1 - 20:1")
    .page(3)

fun urinePage() = Sheet()
    .row(230f to "CLINICAL PATHOLOGY").row(40f to "Investigation", 260f to "Result", 380f to "Unit", 450f to "Bio. Ref. Interval")
    .row(40f to "URINE ROUTINE & MICROSCOPY")
    .row(40f to "Colour", 260f to "PALE YELLOW", 450f to "PALE YELLOW").row(40f to "Protein", 260f to "Negative", 450f to "Negative")
    .row(40f to "Glucose", 260f to "Present ++", 450f to "Negative").row(40f to "Pus cells (WBCs)", 260f to "8-10", 380f to "/HPF", 450f to "0 - 5").page()
