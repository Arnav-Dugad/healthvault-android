import io.github.arnavdugad.healthvault.core.lab.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Local aid: prints what the parser makes of word layouts kept outside the repository. Skipped everywhere else. */
class PrivateLayouts {
    @Test fun dump() {
        val dir = System.getenv("HV_PRIVATE_LAYOUTS")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        dir!!.listFiles { f -> f.extension == "tsv" }!!.sorted().forEach { f ->
            val pages = ArrayList<PageLayout>(); var words = ArrayList<Word>(); var w = 0f; var h = 0f
            fun flush() { if (w > 0) pages += PageLayout(w, h, words); words = ArrayList() }
            f.forEachLine { l -> val c = l.split('\t'); if (c[0] == "PAGE") { flush(); w = c[1].toFloat(); h = c[2].toFloat() } else words.add(Word(c[4], c[0].toFloat(), c[1].toFloat(), c[2].toFloat(), c[3].toFloat())) }
            flush()
            val r = LabParser().parse(pages)
            File(dir, f.nameWithoutExtension + ".out").printWriter().use { o -> r.forEach { x -> o.println("p%d %-26s %-7s %-10s %-14s [%s] %s..%s %s %s %.2f %s %s".format(x.page + 1, x.printedName.take(26), x.analyte?.code ?: "?", x.valueText, x.unit, x.range?.text?.take(34), x.range?.low, x.range?.high, x.status, x.printedFlag ?: "", x.confidence, x.date, x.warnings.joinToString(","))) } }
            println("${f.name}: ${r.size} results")
        }
    }
}
