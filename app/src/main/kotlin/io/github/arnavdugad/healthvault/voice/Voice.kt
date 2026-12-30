package io.github.arnavdugad.healthvault.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.core.ai.Spoken
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Why nothing was heard. */
enum class Deaf { NOTHING, NO_MICROPHONE, NO_PACK, NO_SERVICE, BUSY }
sealed interface Heard { /** From 0 to 1. */ data class Level(val value: Float) : Heard; data class Partial(val text: String) : Heard; data class Final(val text: String) : Heard; data class Failed(val why: Deaf) : Heard }
interface Ears {
    /** Whether this phone can turn speech into text by itself. */ val there: Boolean
    /** Listens to one question. Ends with [Heard.Final] or [Heard.Failed]. */ fun listen(): Flow<Heard>
    /** Takes what was said so far. */ fun enough()
    /** Lets the phone fetch its own language pack. [progress] runs from 0 to 100. True once it can be used. */ suspend fun fetch(progress: (Int) -> Unit): Boolean
}
interface Mouth {
    /** Whether a voice is installed that needs no network. */ suspend fun there(): Boolean
    /** Speaks the sentences one after another and emits the number of the one that begins. */ fun say(sentences: List<String>): Flow<Int>
}

/** A text that is being read aloud. [range] is the sentence being spoken, as places in the text that was given. */
data class Reading(val key: String, val range: IntRange?)

/**
 * Speaking and listening, on the phone alone. Speech goes to the recogniser that works without a network; if the phone has none, nothing
 * is sent anywhere instead. Answers are spoken only by voices that are installed.
 */
@Singleton
class Voice @Inject constructor(@ApplicationContext private val context: Context, private val scope: CoroutineScope) {
    var ears: Ears = PhoneEars(context); var mouth: Mouth = PhoneMouth(context)
    private val _reading = MutableStateFlow<Reading?>(null); val reading: StateFlow<Reading?> = _reading; private var job: Job? = null
    val microphone get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Reads a text aloud, or stops when it is the one being read. [silent] is called where no voice is installed. */
    fun read(key: String, text: String, silent: () -> Unit = {}) { val same = _reading.value?.key == key; hush(); if (same) return
        _reading.value = Reading(key, null)
        job = scope.launch(Dispatchers.Main) { try { if (!mouth.there()) silent() else aloud(text) { _reading.value = Reading(key, it) } } finally { if (_reading.value?.key == key) _reading.value = null } } }
    fun hush() { job?.cancel(); job = null; _reading.value = null }

    /** Speaks [text] and says which part of it is being spoken. Returns when all of it was said, with false if it was cut short. */
    suspend fun aloud(text: String, at: (IntRange) -> Unit): Boolean { val parts = Spoken.parts(text); return parts.isEmpty() || focus { mouth.say(parts.map { it.said }).collect { i -> parts.getOrNull(i)?.let { at(it.from until it.to) } } } }

    /** Other sound pauses meanwhile. If something else needs the speaker, such as a call, this stops. */
    private suspend fun focus(block: suspend () -> Unit): Boolean { val am = context.getSystemService(AudioManager::class.java)
        return kotlinx.coroutines.coroutineScope { val work = launch { block() }
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(SPEECH).setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) work.cancel() }.build()
            am.requestAudioFocus(r); try { work.join(); !work.isCancelled } finally { work.cancel(); am.abandonAudioFocusRequest(r) } } }
    companion object { val SPEECH: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build() }
}

/** The recogniser of the phone that works without a network. The one that may use a network is never asked. */
private class PhoneEars(private val context: Context) : Ears {
    override val there get() = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private var now: SpeechRecognizer? = null; private var tongue: String? = null
    private fun intent(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, language).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        // General words of medicine help it to hear them. Nothing of the records is given to it.
        .putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, WORDS)
    private suspend fun support(r: SpeechRecognizer): RecognitionSupport? = withTimeoutOrNull(4000) { suspendCancellableCoroutine { k -> r.checkRecognitionSupport(intent(PLAIN[0]), context.mainExecutor, object : RecognitionSupportCallback { override fun onSupportResult(s: RecognitionSupport) { if (k.isActive) k.resume(s) }; override fun onError(e: Int) { if (k.isActive) k.resume(null) } }) } }
    private fun best(l: List<String>) = PLAIN.firstNotNullOfOrNull { w -> l.firstOrNull { it.equals(w, true) } } ?: l.firstOrNull { it.startsWith("en", true) }

    override fun listen(): Flow<Heard> = callbackFlow {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { trySend(Heard.Failed(Deaf.NO_MICROPHONE)); close(); return@callbackFlow }
        if (!there) { trySend(Heard.Failed(Deaf.NO_SERVICE)); close(); return@callbackFlow }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context); now = r; var last = ""
        r.setRecognitionListener(object : RecognitionListener {
            private fun words(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            override fun onRmsChanged(db: Float) { trySend(Heard.Level(((db + 2f) / 12f).coerceIn(0f, 1f))) }
            override fun onPartialResults(b: Bundle?) { words(b).takeIf { it.isNotBlank() }?.let { last = it; trySend(Heard.Partial(it)) } }
            override fun onResults(b: Bundle?) { val w = words(b).ifBlank { last }; trySend(if (w.isBlank()) Heard.Failed(Deaf.NOTHING) else Heard.Final(w)); close() }
            override fun onError(e: Int) { trySend(when (e) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (last.isNotBlank()) Heard.Final(last) else Heard.Failed(Deaf.NOTHING)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Heard.Failed(Deaf.NO_MICROPHONE)
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> { tongue = null; Heard.Failed(Deaf.NO_PACK) }
                else -> Heard.Failed(Deaf.BUSY) }); close() }
            override fun onReadyForSpeech(b: Bundle?) {}; override fun onBeginningOfSpeech() {}; override fun onBufferReceived(b: ByteArray?) {}; override fun onEndOfSpeech() { trySend(Heard.Level(0f)) }; override fun onEvent(t: Int, b: Bundle?) {}
        })
        val language = tongue ?: support(r).let { s -> if (s == null) PLAIN[0] else best(s.installedOnDeviceLanguages) }?.also { tongue = it }
        if (language == null) { trySend(Heard.Failed(Deaf.NO_PACK)); close() } else r.startListening(intent(language))
        awaitClose { if (now === r) now = null; r.cancel(); r.destroy() }
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.Main)
    override fun enough() { now?.stopListening() }

    override suspend fun fetch(progress: (Int) -> Unit): Boolean = withContext(Dispatchers.Main) { val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try { val s = support(r); if (s != null && best(s.installedOnDeviceLanguages) != null) return@withContext true; val want = best(s?.supportedOnDeviceLanguages.orEmpty()) ?: PLAIN[0]; val done = CompletableDeferred<Boolean>()
            r.triggerModelDownload(intent(want), context.mainExecutor, object : ModelDownloadListener { override fun onProgress(p: Int) { progress(p) }; override fun onSuccess() { tongue = want; done.complete(true) }; override fun onScheduled() { done.complete(false) }; override fun onError(e: Int) { done.complete(false) } }); done.await()
        } finally { r.destroy() } }
    private companion object { val PLAIN = listOf("en-IN", "en-GB", "en-US")
        val WORDS = arrayListOf("haemoglobin", "HbA1c", "creatinine", "cholesterol", "triglycerides", "LDL", "HDL", "TSH", "T3", "T4", "vitamin D", "vitamin B12", "ferritin", "platelets", "bilirubin", "SGPT", "SGOT", "urea", "uric acid", "eGFR", "blood sugar", "blood pressure", "lab report", "prescription", "vaccination") }
}

/** A voice that is installed on the phone. Indian English comes first. */
private class PhoneMouth(private val context: Context) : Mouth {
    private var engine: TextToSpeech? = null
    private suspend fun engine(): TextToSpeech? { engine?.let { return it }; return withContext(Dispatchers.Main) { withTimeoutOrNull(6000) { suspendCancellableCoroutine { k -> var t: TextToSpeech? = null; t = TextToSpeech(context) { ok -> if (k.isActive) k.resume(if (ok == TextToSpeech.SUCCESS) t else null) } } } }
        ?.takeIf { t -> val v = runCatching { t.voices }.getOrNull().orEmpty().filter { it.locale.language == "en" && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }.maxWithOrNull(compareBy({ listOf("US", "GB", "IN").indexOf(it.locale.country) }, { it.quality }, { it.name }))
            if (v == null) { t.shutdown(); false } else { t.voice = v; t.setAudioAttributes(Voice.SPEECH); true } }?.also { engine = it } }
    override suspend fun there() = engine() != null
    override fun say(sentences: List<String>): Flow<Int> = callbackFlow { val t = engine(); if (t == null || sentences.isEmpty()) { close(); return@callbackFlow }; val run = UUID.randomUUID().toString()
        fun number(id: String?) = id?.substringAfter("$run-", "")?.toIntOrNull()
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() { override fun onStart(id: String?) { number(id)?.let { trySend(it) } }; override fun onDone(id: String?) { if (number(id) == sentences.lastIndex) close() }
            @Deprecated("") override fun onError(id: String?) { if (number(id) != null) close() }; override fun onError(id: String?, code: Int) { if (number(id) != null) close() } })
        sentences.forEachIndexed { i, s -> if (t.speak(s.take(TextToSpeech.getMaxSpeechInputLength() - 1), if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "$run-$i") != TextToSpeech.SUCCESS) { engine = null; t.shutdown(); close(); return@callbackFlow } }
        awaitClose { t.stop() } }.buffer(Channel.UNLIMITED)
}
