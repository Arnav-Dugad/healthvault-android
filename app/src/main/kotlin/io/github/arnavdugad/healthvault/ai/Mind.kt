package io.github.arnavdugad.healthvault.ai

import android.content.Context
import android.graphics.Bitmap
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.BuildConfig
import io.github.arnavdugad.healthvault.core.ai.*
import io.github.arnavdugad.healthvault.core.doc.DocCategory
import io.github.arnavdugad.healthvault.core.search.Relation
import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.*
import io.github.arnavdugad.healthvault.data.repo.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class Step { WAITING, UNDERSTANDING, RESULTS }
/** What the model is doing with a document right now. */
data class Work(val step: Step, val done: Int = 0, val of: Int = 0)
enum class Phase { LOOKING, THINKING, WRITING, CHECKING, DONE }
/** An answer while it is being written, and once it has been checked. [left] sentences did not agree with the records and were taken out. */
data class Reply(val phase: Phase, val text: String = "", val facts: Map<Int, Record> = emptyMap(), val next: List<String> = emptyList(), val left: Int = 0, val seconds: Int = 0, val brain: String = "")

/**
 * Everything the language model does in this app: it files documents, reads results a second time, answers questions and writes
 * summaries. No other part of the app answers or summarises. Its text passes [AnswerCheck] or [InsightReader] before anybody sees it as final.
 */
@Singleton
class Mind @Inject constructor(
    @ApplicationContext private val context: Context, private val ai: LocalAi, private val settings: Settings, private val librarian: Librarian, private val documents: Documents,
    private val dao: DocumentDao, private val labDao: LabDao, private val profiles: ProfileDao, private val labs: Labs, private val index: Indexer, scope: CoroutineScope,
) {
    /** True when a model is there and the user has it switched on. */
    val on: Flow<Boolean> = combine(ai.state, settings.flow) { s, p -> s is ModelState.Ready && p.aiEnabled }.distinctUntilChanged()
    private suspend fun on() = ai.ready && settings.now().aiEnabled
    private val _work = MutableStateFlow<Map<String, Work>>(emptyMap()); val work: StateFlow<Map<String, Work>> = _work
    private fun work(id: String, w: Work?) { _work.value = if (w == null) _work.value - id else _work.value + (id to w) }

    init { scope.launch { combine(on, dao.unstudied(), ::Pair).distinctUntilChanged().collect { (on, ids) -> if (on) ids.forEach { start(it) } } } }

    // ---- reading documents -------------------------------------------------------------------------------------------

    fun start(id: String, again: Boolean = false) { if (id !in _work.value) work(id, Work(Step.WAITING)); WorkManager.getInstance(context).enqueueUniqueWork("mind-$id", if (again) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<MindWorker>().setInputData(workDataOf("id" to id)).setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS).build()) }
    /** Reads on where the model stopped, if there is one. */
    suspend fun resume(id: String) { if (on()) start(id) }
    /** Forgets what the model wrote about a document and lets it read again. */
    suspend fun again(id: String) { dao.insight(id, null); dao.pageList(id).forEach { dao.seen(it.id, null) }; labs.forgetRemoved(id); start(id, again = true) }

    /** First what the document is, then every page with results. Each step is stored, so an interrupted reading goes on where it stopped. */
    suspend fun study(id: String) {
        if (!on()) { work(id, null); return }
        try {
            var d = dao.get(id) ?: return; if (d.ocr != OcrState.DONE && d.ocr != OcrState.FAILED) return
            val pages = dao.pageList(id); val layouts = documents.layouts(id)
            if (d.insight == null) { work(id, Work(Step.UNDERSTANDING)); val i = understand(d, pages, layouts); dao.insight(id, i); d = (dao.get(id) ?: return); index.document(d, pages) }
            if (d.category != DocCategory.LAB && (d.profileId != null || d.insight?.kind !in setOf(null, DocCategory.LAB, DocCategory.OTHER))) return
            // Pages seen through a camera gain most from a second reader, so they come first.
            val todo = pages.filter { p -> p.seen == null && layouts.getOrNull(p.number)?.let(PageText::hasResults) == true }.sortedBy { p -> layouts[p.number].words.let { w -> w.isNotEmpty() && w.all { it.conf >= 1f } } }
            todo.forEachIndexed { n, p -> work(id, Work(Step.RESULTS, n, todo.size)); val out = ai.talk(ResultReader.PROMPT, quiet = true, max = 1500) { say(ResultReader.ask(layouts[p.number])) }; dao.seen(p.id, out)
                dao.get(id)?.takeIf { it.profileId != null && it.category == DocCategory.LAB }?.let { labs.extract(it) } }
        } finally { work(id, null) }
    }

    private suspend fun understand(d: Document, pages: List<Page>, layouts: List<PageLayout>): Insight {
        // A photo or a scan says more than what text recognition made of it: the model gets to see it as well.
        fun poor(l: PageLayout) = l.words.size < 60 || l.words.any { it.conf < 1f }
        val look = pages.filter { p -> layouts.getOrNull(p.number)?.let(::poor) != false }.filter { it.number < 2 || it.number == pages.size - 1 }.take(2)
        val pictures = look.flatMap { p -> runCatching { strips(documents.page(d, p, 1500, cached = false)) }.getOrDefault(emptyList()) }
        val out = ai.talk(InsightReader.PROMPT, sees = pictures.isNotEmpty(), quiet = true, max = 800) { say(InsightReader.ask(layouts), pictures) }
        return InsightReader.parse(out, layouts, pictures.isNotEmpty(), LocalDate.now()).copy(model = brain(), at = System.currentTimeMillis())
    }
    /** Each picture gets the same number of tokens, whatever its size. Two halves show small print twice as clearly as one page. */
    private fun strips(b: Bitmap): List<ByteArray> { val h = b.height; val o = h / 30; val tall = h > b.width; val cuts = if (tall) listOf(0 to h / 2 + o, h / 2 - o to h) else listOf(0 to h)
        return cuts.map { (y0, y1) -> val s = Bitmap.createBitmap(b, 0, y0, b.width, y1 - y0); ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray() } }
    private fun brain() = (ai.state.value as? ModelState.Ready)?.brain?.title.orEmpty()

    // ---- answers and summaries ---------------------------------------------------------------------------------------

    /** With [aloud], the answer is meant for the ear: a few plain sentences, without a list. */
    fun ask(question: String, earlier: List<Pair<String, String>>, aloud: Boolean = false): Flow<Reply> = channelFlow { send(Reply(Phase.LOOKING)); val d = librarian.forQuestion(listOfNotNull(question, earlier.lastOrNull()?.first?.takeIf { question.length < 60 }).joinToString(" "), ai.room); write(Prompts.ANSWER, d, "QUESTION: " + question.take(400) + if (aloud) "\nThe answer will be read aloud. Write two to four short sentences, no list. Keep the record numbers." else "", earlier, 0.25, settings.now().aiThink && !aloud, question) { send(it) } }

    /** Writes, checks and, where a sentence does not agree with the records, lets the model write once more. */
    private suspend fun write(system: String, d: Dossier, task: String, earlier: List<Pair<String, String>>, warmth: Double, think: Boolean, question: String = "", emit: suspend (Reply) -> Unit): Reply {
        val t0 = System.currentTimeMillis(); val src = d.sources; val facts = d.facts.withIndex().associate { it.index + 1 to it.value }; val about = "$question ${d.about}"; fun secs() = ((System.currentTimeMillis() - t0 + 500) / 1000).toInt()
        emit(Reply(Phase.THINKING, facts = facts))
        val r = ai.talk(system, think = think, warmth = warmth, max = if (think) 1500 else 900) {
            suspend fun once(text: String): Checked { val out = say(text, thoughts = { }) { s -> val c = AnswerCheck.clean(s); emit(if (c.isEmpty()) Reply(Phase.THINKING, facts = facts) else Reply(Phase.WRITING, c.substringBefore("\nNEXT").replace(HALF, "").trim(), facts)) }; return AnswerCheck.check(out, src, about).also { c -> if (BuildConfig.DEBUG) c.left.forEach { (s, p) -> trace?.invoke("removed, $p: $s") } } }
            val first = once(Prompts.ask(src, task, earlier, d.about)); if (first.left.isEmpty()) first else { emit(Reply(Phase.CHECKING, first.text, facts)); val second = once(Prompts.correct(first)); if (second.text.isNotBlank() && second.left.size <= first.left.size) second else first }
        }
        return Reply(Phase.DONE, r.text, facts.filterKeys { it in r.cited }, r.next, r.left.size, secs(), brain()).also { emit(it) }
    }

    /** Explains a lab report from its confirmed results. Kept with the document until those results change. */
    fun explain(d: Document): Flow<Reply> = channelFlow { val here = labDao.listOfDocument(d.id); val x = librarian.forReport(d, ai.room); val r = write(Prompts.REPORT, x, "Write the summary.", emptyList(), 0.2, false) { send(it) }
        if (r.text.isNotBlank()) dao.get(d.id)?.let { now -> dao.insight(d.id, (now.insight ?: Insight(at = System.currentTimeMillis())).copy(summary = plain(r.text), from = librarian.key(here), model = r.brain, at = System.currentTimeMillis())); index.document(dao.get(d.id)!!, dao.pageList(d.id)) } }
    fun key(l: List<LabResult>) = librarian.key(l)

    fun overview(p: Profile, key: String): Flow<Reply> = channelFlow { val r = write(Prompts.PERSON, librarian.forPerson(p, ai.room), "Write the overview.", emptyList(), 0.2, false) { send(it) }; if (r.text.isNotBlank()) profiles.brief(p.id, Brief(plain(r.text), key, System.currentTimeMillis(), r.brain)) }

    /** Questions for a doctor. The user picks; nothing is added by itself. */
    suspend fun questions(p: Profile, visit: Appointment?, doctor: Doctor?, report: Document? = null): List<String> { val d = if (report != null) librarian.forReport(report, ai.room) else librarian.forPerson(p, ai.room); val task = "VISIT: ${visit?.title ?: "to talk about this report"}${doctor?.let { ", ${it.name} ${it.specialty}" }.orEmpty()}\nAlready noted: ${visit?.questions.orEmpty().joinToString("; ") { it.text }.ifBlank { "nothing" }}\n" + (if (p.relation == Relation.SELF) "The patient asks. Write \"my\" and \"I\"." else "A relative asks. Call the patient \"${p.name.substringBefore(' ')}\" or he, she, never \"my\" or \"I\".") + " Write the questions."
        val out = ai.talk(Prompts.QUESTIONS, warmth = 0.3, max = 500) { say(Prompts.ask(d.sources, task, about = d.about)) }
        return AnswerCheck.clean(out).lines().map { plain(it).trim(' ', '-', '•', '*').replace(Regex("^\\d+[.)]\\s*"), "") }.filter { it.endsWith("?") && it.length in 15..260 && AnswerCheck.check(it, d.sources, d.about).left.isEmpty() }.distinct().take(6) }

    /** Debug builds only: what was taken out, and why. */ internal var trace: ((String) -> Unit)? = null
    private val HALF = Regex("\nN(?:EX?)?$")
    private fun plain(s: String) = s.replace(Regex("\\s*\\[\\d+]"), "")
}

@HiltWorker
class MindWorker @AssistedInject constructor(@Assisted c: Context, @Assisted p: WorkerParameters, private val mind: Mind) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result { val id = inputData.getString("id") ?: return Result.failure(); return try { mind.study(id); Result.success() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { if (runAttemptCount < 2) Result.retry() else Result.failure() } }
}
