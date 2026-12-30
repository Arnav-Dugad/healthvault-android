import io.github.arnavdugad.healthvault.core.lab.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Local aid: prints what the parser makes of word layouts kept outside the repository. Skipped everywhere else.
 * The layouts come from the "layouts" tool. ".text" is exact, so ".ocr" and ".photo" are scored against it.
 */
class PrivateLayouts {
    private fun load(f: File): List<PageLayout> {
        val pages = ArrayList<PageLayout>(); var words = ArrayList<Word>(); var w = 0f; var h = 0f
        fun flush() { if (w > 0) pages += PageLayout(w, h, words); words = ArrayList() }
        f.forEachLine { l -> val c = l.split('\t'); if (c[0] == "PAGE") { flush(); w = c[1].toFloat(); h = c[2].toFloat() } else if (c.size >= 5) words.add(Word(c[4], c[0].toFloat(), c[1].toFloat(), c[2].toFloat(), c[3].toFloat(), c.getOrNull(5)?.toFloat() ?: 1f)) }
        flush(); return pages
    }
    private fun id(x: LabFinding) = "${x.page}|${x.analyte?.code ?: AnalyteRegistry.normalise(x.printedName)}|${x.specimen}"
    private fun show(x: LabFinding) = "p%d %-30s %-7s %-10s %-14s [%s] %s..%s %s %.2f %s %s".format(x.page + 1, x.printedName.take(30), x.analyte?.code ?: "?", x.valueText, x.unit, x.range?.text?.take(44), x.range?.low, x.range?.high, x.status, x.confidence, x.date, x.warnings.joinToString(","))

    @Test fun dump() {
        val dir = System.getenv("HV_PRIVATE_LAYOUTS")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        val total = HashMap<String, IntArray>(); val log = File(dir, "score.txt").printWriter()
        dir!!.listFiles { f -> f.extension == "text" }!!.sorted().forEach { f ->
            val all = LabParser().parse(load(f));  File(dir, f.nameWithoutExtension + ".out").printWriter().use { o -> all.forEach { o.println(show(it)) } }
            log.println("${f.nameWithoutExtension}: ${all.size} results, ${all.count { it.warnings.isNotEmpty() }} with a warning")
            for (kind in listOf("ocr", "photo")) {
                val g = File(dir, "${f.nameWithoutExtension}.$kind"); if (!g.exists()) continue
                val seen = load(g); val truth = all.filter { seen.getOrNull(it.page)?.words?.isNotEmpty() == true }; val got = LabParser().parse(seen); File(dir, "${f.nameWithoutExtension}.$kind.out").printWriter().use { o -> got.forEach { o.println(show(it)) } }
                val by = got.groupBy(::id); val s = IntArray(7); s[0] = truth.size
                for (t in truth) { val m = by[id(t)]?.let { l -> l.firstOrNull { it.value == t.value && it.valueText.equals(t.valueText, true) } ?: l.first() }
                    if (m == null) { log.println("  $kind MISSING ${show(t)}"); continue }; s[1]++
                    val v = m.value == t.value && (t.value != null || m.valueText.equals(t.valueText, true)); val u = Units.same(m.unit, t.unit); val r = m.range?.low == t.range?.low && m.range?.high == t.range?.high
                    if (v) s[2]++; if (u) s[3]++; if (r) s[4]++; if (v && u && r) s[5]++ else log.println("  $kind DIFFERS ${if (v) "" else "VALUE "}${if (u) "" else "UNIT "}${if (r) "" else "RANGE "}\n      is  ${show(t)}\n      got ${show(m)}")
                    if (!v && m.warnings.isEmpty()) { s[6]++; log.println("      ^ wrong value without a warning") } }
                val ids = truth.map(::id).toSet(); got.filter { id(it) !in ids }.forEach { log.println("  $kind EXTRA ${show(it)}") }
                total.getOrPut(kind) { IntArray(7) }.let { for (i in s.indices) it[i] += s[i] }
            }
        }
        // What the language model read, joined with the parser: "NAME.KIND.ai" holds its raw answers page by page.
        dir.listFiles { f -> f.extension == "ai" }!!.sorted().forEach { f ->
            val src = File(dir, f.nameWithoutExtension); val pages = load(src); val truth = LabParser().parse(load(File(dir, f.name.substringBefore('.') + ".text"))); val rules = LabParser().parse(pages); val s = IntArray(8); val b = IntArray(3); log.println("AI ${f.name}")
            Regex("PAGE (\\d+)\n(.*?)(?=\nPAGE \\d+\n|$)", RegexOption.DOT_MATCHES_ALL).findAll(f.readText().replace("\r", "")).forEach { m ->
                val n = m.groupValues[1].toInt() - 1; val rows = io.github.arnavdugad.healthvault.core.ai.ResultReader.parse(m.groupValues[2]); val joined = io.github.arnavdugad.healthvault.core.ai.ResultReader.merge(rules, rows, pages[n], n)
                val t = truth.filter { it.page == n }; val before = rules.filter { it.page == n }; val after = joined.filter { it.page == n }
                fun right(l: List<LabFinding>, x: LabFinding) = l.firstOrNull { id(it) == id(x) && it.value == x.value && it.valueText.equals(x.valueText, true) && Units.same(it.unit, x.unit) && it.range?.low == x.range?.low && it.range?.high == x.range?.high }
                s[0] += t.size; s[1] += rows.size; s[2] += t.count { right(before, it) != null }; s[3] += t.count { right(after, it) != null }; b[0] += before.count { it.warnings.any { w -> w != LabWarning.NO_RANGE } }; b[1] += after.count { it.warnings.any { w -> w != LabWarning.NO_RANGE } }
                t.filter { right(after, it) == null }.forEach { x -> log.println("  still wrong  ${show(x)}\n      got ${after.firstOrNull { id(it) == id(x) }?.let(::show)}") }
                after.filter { a -> t.none { id(it) == id(a) } }.forEach { log.println("  extra ${show(it)}"); s[4]++ }; after.filter { LabWarning.AI_DIFFERS in it.warnings }.forEach { log.println("  differs ${show(it)}"); s[5]++ }
                after.filter { a -> t.any { id(it) == id(a) && it.value != a.value } && a.warnings.none { it != LabWarning.NO_RANGE } }.forEach { log.println("  WRONG UNFLAGGED ${show(it)}"); s[6]++ }
            }
            val m = "ai ${f.name}: ${s[0]} results, model rows ${s[1]}, right by rules ${s[2]}, right together ${s[3]}, extra ${s[4]}, differs ${s[5]}, wrong unflagged ${s[6]}, flagged before ${b[0]} after ${b[1]}"; log.println(m); println(m)
        }
        total.forEach { (k, s) -> val m = "$k: of ${s[0]} results found ${s[1]}, value right ${s[2]}, unit right ${s[3]}, range right ${s[4]}, all right ${s[5]}, wrong value unflagged ${s[6]}"; log.println(m); println(m) }
        log.close()
    }
}
