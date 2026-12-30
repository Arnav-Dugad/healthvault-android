package io.github.arnavdugad.healthvault.ai

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PersistableBundle
import android.os.StatFs
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.BuildConfig
import io.github.arnavdugad.healthvault.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** The models on offer. Address, size and checksum are fixed here, so nothing else can ever be loaded. [memory] is the least a phone should have. */
enum class Brain(val title: String, val bytes: Long, val sha: String, private val path: String, val memory: Long) {
    QUICK("Gemma 4 E2B", 2_481_831_936, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", "gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm", 5_400_000_000),
    DEEP("Gemma 4 E4B", 3_486_040_064, "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", "gemma-4-E4B-it-litert-lm/resolve/b36a48015f01c40eb6f973fc4dd3b7e67d1f734e/gemma-4-E4B-it.litertlm", 10_500_000_000);
    val url get() = "https://huggingface.co/litert-community/$path"
}
enum class Fit { OK, LOW_MEMORY, LOW_STORAGE }
sealed interface ModelState {
    data object Absent : ModelState
    /** [rate] is in bytes a second, or null while waiting for a network. */
    data class Loading(val brain: Brain, val bytes: Long, val rate: Long?) : ModelState
    data class Checking(val brain: Brain, val progress: Float) : ModelState
    data class Ready(val brain: Brain) : ModelState
    data class Failed(val brain: Brain, val offline: Boolean) : ModelState
}
/** One conversation: takes a message with pictures, reports thinking and the text so far, returns the whole answer. */
internal typealias Chat = suspend (String, List<ByteArray>, () -> Unit, suspend (String) -> Unit) -> String
/** Where the model runs. Known only once it has been started. */
enum class Runs { UNKNOWN, GPU, CPU }

/** The language model on this phone. It reads and writes for [Mind]; nothing it is given ever leaves the phone. */
@Singleton
class LocalAi @Inject constructor(@ApplicationContext private val context: Context, private val settings: Settings, private val scope: CoroutineScope) {
    private val dir = File(context.noBackupFilesDir, "model").apply { mkdirs() }
    private fun file(b: Brain) = File(dir, "${b.name.lowercase()}.litertlm"); private fun part(b: Brain) = File(dir, "${b.name.lowercase()}.part")
    private val installed get() = Brain.entries.lastOrNull { file(it).exists() }
    private val _state = MutableStateFlow(installed?.let { ModelState.Ready(it) } ?: ModelState.Absent as ModelState); val state: StateFlow<ModelState> = _state
    private val _runs = MutableStateFlow(Runs.UNKNOWN); val runs: StateFlow<Runs> = _runs
    val ready get() = state.value is ModelState.Ready || installed != null

    init {
        // The small model of version 1.0 could only reword. It is no longer used.
        File(dir, "model.litertlm").delete(); File(dir, "model.litertlm.part").delete()
        context.registerComponentCallbacks(object : ComponentCallbacks2 { override fun onConfigurationChanged(c: Configuration) = Unit; @Deprecated("") override fun onLowMemory() { scope.launch { free() } }; override fun onTrimMemory(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) scope.launch { free() } } })
    }

    // ---- getting the model ------------------------------------------------------------------------------------------

    internal var roomy = false
    private val memory get() = if (BuildConfig.DEBUG && roomy) 16_000_000_000 else total
    private val total by lazy { ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem }
    fun fit(b: Brain): Fit = when { memory < b.memory -> Fit.LOW_MEMORY; !file(b).exists() && StatFs(context.filesDir.path).availableBytes < b.bytes - part(b).length() + 600_000_000L -> Fit.LOW_STORAGE; else -> Fit.OK }
    val best get() = if (fit(Brain.DEEP) == Fit.OK) Brain.DEEP else Brain.QUICK

    /** Has the system carry the download, so that it goes on when the app is left. [mobile] allows it to use mobile data. */
    fun download(b: Brain, mobile: Boolean) {
        val net = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).apply { if (!mobile) addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) }.build()
        val job = JobInfo.Builder(JOB, ComponentName(context, ModelJob::class.java)).setUserInitiated(true).setRequiredNetwork(net).setEstimatedNetworkBytes((b.bytes - part(b).length()).coerceAtLeast(1), 0).setExtras(PersistableBundle().apply { putString("brain", b.name) }).build()
        _state.value = ModelState.Loading(b, part(b).length(), null)
        if (context.getSystemService(JobScheduler::class.java).schedule(job) != JobScheduler.RESULT_SUCCESS) _state.value = ModelState.Failed(b, false)
    }
    fun cancel() { context.getSystemService(JobScheduler::class.java).cancel(JOB); _state.value = installed?.let { ModelState.Ready(it) } ?: ModelState.Absent }

    /** Goes on where an earlier attempt ended, and accepts the file only when its checksum fits. False asks for another try later. */
    internal suspend fun fetch(b: Brain): Boolean = withContext(Dispatchers.IO) {
        val part = part(b)
        try {
            if (part.length() > b.bytes) part.delete(); _state.value = ModelState.Loading(b, part.length(), 0)
            if (part.length() < b.bytes) {
                val c = URL(b.url).openConnection() as HttpURLConnection; c.connectTimeout = 15_000; c.readTimeout = 30_000; c.setRequestProperty("User-Agent", "HealthVault"); if (part.length() > 0) c.setRequestProperty("Range", "bytes=${part.length()}-")
                try {
                    val resumed = c.responseCode == 206; if (!resumed && c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
                    RandomAccessFile(part, "rw").use { o -> if (resumed) o.seek(part.length()) else o.setLength(0); var n = o.filePointer; val buffer = ByteArray(1 shl 18); var t0 = System.nanoTime(); var n0 = n; var rate = 0L
                        c.inputStream.use { i -> while (true) { coroutineContext.ensureActive(); val k = i.read(buffer); if (k < 0) break; o.write(buffer, 0, k); n += k; check(n <= b.bytes)
                            val dt = System.nanoTime() - t0; if (dt > 500_000_000) { val now = (n - n0) * 1_000_000_000 / dt; rate = if (rate == 0L) now else (rate * 3 + now) / 4; t0 = System.nanoTime(); n0 = n; _state.value = ModelState.Loading(b, n, rate) } } } }
                } finally { c.disconnect() }
                if (part.length() < b.bytes) throw IOException("cut off")
            }
            val d = MessageDigest.getInstance("SHA-256"); part.inputStream().use { i -> val buffer = ByteArray(1 shl 20); var n = 0L; while (true) { coroutineContext.ensureActive(); val k = i.read(buffer); if (k < 0) break; d.update(buffer, 0, k); n += k; _state.value = ModelState.Checking(b, n.toFloat() / b.bytes) } }
            if (d.digest().joinToString("") { "%02x".format(it) } != b.sha) { part.delete(); throw IllegalStateException() }
            free(); Brain.entries.filter { it != b }.forEach { file(it).delete(); part(it).delete() }; part.renameTo(file(b)); File(context.cacheDir, "ai").deleteRecursively()
            settings.update { it.copy(aiEnabled = true, aiGpu = 0) }; _runs.value = Runs.UNKNOWN; _state.value = ModelState.Ready(b); true
        } catch (e: CancellationException) { throw e } catch (e: IOException) { _state.value = ModelState.Failed(b, true); false } catch (e: Exception) { _state.value = ModelState.Failed(b, false); true }
    }
    suspend fun remove() { cancel(); free(); withContext(Dispatchers.IO) { dir.listFiles()?.forEach { it.delete() }; File(context.cacheDir, "ai").deleteRecursively() }; settings.update { it.copy(aiEnabled = false, aiGpu = 0) }; _state.value = ModelState.Absent }

    // ---- running it ---------------------------------------------------------------------------------------------------

    private class Running(val engine: Engine, val brain: Brain, val sees: Boolean)
    private var running: Running? = null; private val lock = Mutex(); private val waiting = AtomicInteger(); private var idle: Job? = null
    private class GiveWay : Exception()

    suspend fun free() = lock.withLock { close() }
    private fun close() { running?.let { runCatching { it.engine.close() } }; running = null }

    /**
     * Starts on the graphics chip where that works and on the processor otherwise. A driver can take the whole app down with it, so
     * the attempt is written down first: when it never came back, the next start goes straight to the processor.
     */
    private suspend fun engine(sees: Boolean): Engine {
        val brain = installed ?: throw IllegalStateException("No model"); running?.let { if (it.brain == brain && (it.sees || !sees)) return it.engine }; close()
        Engine.setNativeMinLogSeverity(LogSeverity.FATAL); val cache = File(context.cacheDir, "ai").apply { mkdirs() }.path; val tokens = if (memory < 7_000_000_000) 6144 else 8192
        fun make(b: () -> Backend) = Engine(EngineConfig(modelPath = file(brain).path, backend = b(), visionBackend = if (sees) b() else null, maxNumTokens = tokens, maxNumImages = if (sees) PICTURES else null, cacheDir = cache)).also { it.initialize() }
        var gpu = settings.now().aiGpu; if (gpu == TRYING) { gpu = NEVER; settings.update { it.copy(aiGpu = NEVER) } }
        val e = if (gpu != NEVER) { if (gpu == UNTRIED) settings.update { it.copy(aiGpu = TRYING) }; try { make { Backend.GPU() }.also { settings.update { p -> p.copy(aiGpu = WORKS) }; _runs.value = Runs.GPU } } catch (_: Throwable) { settings.update { it.copy(aiGpu = NEVER) }; null } } else null
        return (e ?: make { Backend.CPU() }.also { _runs.value = Runs.CPU }).also { running = Running(it, brain, sees) }
    }
    /** Room for the records in one question, in characters. About three of them make a token. */
    val room get() = if (memory < 7_000_000_000) 9_000 else 14_000

    /** Quiet work may have queued for the model before the question came. */
    private fun first(quiet: Boolean) { if (quiet && waiting.get() > 0) throw GiveWay() }
    /** One conversation. [quiet] work steps aside as soon as somebody asks a question, and starts over afterwards. */
    suspend fun <T> talk(system: String, sees: Boolean = false, quiet: Boolean = false, think: Boolean = false, warmth: Double = 0.0, max: Int = 1000, block: suspend Talk.() -> T): T = withContext(Dispatchers.Default) {
        if (!quiet) waiting.incrementAndGet()
        try {
            while (true) {
                if (quiet) while (waiting.get() > 0) delay(150)
                if (BuildConfig.DEBUG) stand?.let { s -> try { return@withContext lock.withLock { first(quiet); Talk(s(system, think, warmth, max), quiet).block() } } catch (_: GiveWay) { continue } }
                try { return@withContext lock.withLock { first(quiet); idle?.cancel(); val c = engine(sees).createConversation(ConversationConfig(systemInstruction = Contents.of(system), samplerConfig = SamplerConfig(if (warmth == 0.0) 1 else 24, 0.92, warmth, 0), maxOutputToken = max, thinkingConfig = if (think) ThinkingConfig(true, 500) else ThinkingConfig(false)))
                    try { Talk(chat(c), quiet).block() } finally { runCatching { c.close() }; idle = scope.launch { delay(REST); free() } } } } catch (_: GiveWay) { }
            }
            @Suppress("UNREACHABLE_CODE") error("")
        } finally { if (!quiet) waiting.decrementAndGet() }
    }

    private fun chat(c: Conversation): Chat = { text, pictures, thoughts, hear -> val out = StringBuilder(); var over = false
        try { c.sendMessageStream(Contents.of(pictures.take(PICTURES).map { Content.ImageBytes(it) } + Content.Text(text))).collect { m -> val t = m.contents.toString(); if (t.isEmpty()) { if (m.channels.isNotEmpty()) thoughts() } else { out.append(t); hear(out.toString()) } }; over = true } finally { if (!over) runCatching { c.cancelProcess() } }
        out.toString() }

    inner class Talk internal constructor(private val chat: Chat, private val quiet: Boolean) {
        /** [hear] gets the whole text so far, [thoughts] is called while the model is still thinking. */
        suspend fun say(text: String, pictures: List<ByteArray> = emptyList(), thoughts: () -> Unit = {}, hear: suspend (String) -> Unit = {}): String = if (!quiet) chat(text, pictures, thoughts, hear) else coroutineScope {
            // Looks up all the time, not only between words: reading a long page takes seconds before the first word comes.
            val work = async { chat(text, pictures, thoughts, hear) }; while (work.isActive) { if (waiting.get() > 0) { work.cancel(); throw GiveWay() }; withTimeoutOrNull(80) { work.join() } }; work.await() }
    }

    /** Debug builds only: something else speaks for the model, so that everything around it can be tested on any device. */
    internal var stand: ((system: String, think: Boolean, warmth: Double, max: Int) -> Chat)? = null
    internal suspend fun pretend(b: Brain?, f: ((String, Boolean, Double, Int) -> Chat)?) { if (!BuildConfig.DEBUG) return; stand = f; settings.update { it.copy(aiEnabled = b != null) }; _state.value = b?.let { ModelState.Ready(it) } ?: ModelState.Absent }

    companion object { const val PICTURES = 4; private const val JOB = 7001; private const val REST = 150_000L; private const val UNTRIED = 0; private const val TRYING = 1; private const val WORKS = 2; private const val NEVER = 3 }
}
