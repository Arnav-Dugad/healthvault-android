package io.github.arnavdugad.healthvault

import io.github.arnavdugad.healthvault.voice.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.abs
import kotlin.math.sin

/** Hears the given questions one after another, word by word, and after that nothing. Not in releases. */
class FakeEars(questions: List<String>, private val pace: Long = 240, var pack: Boolean = true) : Ears {
    private val left = ArrayDeque(questions); override val there = true; private var stop = false
    override fun listen(): Flow<Heard> = flow { stop = false; if (!pack) { emit(Heard.Failed(Deaf.NO_PACK)); return@flow }; val q = left.removeFirstOrNull(); if (q == null) { for (i in 0 until 12) { emit(Heard.Level(0.1f)); delay(pace / 2) }; emit(Heard.Failed(Deaf.NOTHING)); return@flow }
        delay(pace * 2); var said = ""; for (w in q.split(' ')) { said = "$said $w".trim(); emit(Heard.Partial(said)); for (i in 0..3) { emit(Heard.Level(abs(sin(said.length + i * 1.3f)))); delay(pace / 4) }; if (stop) break }; emit(Heard.Final(said)) }
    override fun enough() { stop = true }
    override suspend fun fetch(progress: (Int) -> Unit): Boolean { for (i in 0..100 step 20) { progress(i); delay(pace) }; pack = true; return true }
}
/** Remembers what it was told to say. */
class FakeMouth(private val pace: Long = 60, private val voice: Boolean = true) : Mouth { val said = ArrayList<String>()
    override suspend fun there() = voice
    override fun say(sentences: List<String>): Flow<Int> = flow { sentences.forEachIndexed { i, s -> emit(i); said += s; delay(pace * s.split(' ').size) } }
}
