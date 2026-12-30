package io.github.arnavdugad.healthvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.Socket
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Lets a developer's computer run the model for an emulator that is too small for it: tools/model_bridge.py answers on port 8765 after
 * "adb reverse tcp:8765 tcp:8765". Only in debug builds, only to this address, and meant for the invented family.
 */
object Bridge {
    fun open(system: String, think: Boolean, warmth: Double, max: Int): suspend (String, List<ByteArray>, () -> Unit, suspend (String) -> Unit) -> String { val id = UUID.randomUUID().toString()
        return { text, pictures, thoughts, hear -> withContext(Dispatchers.IO) { Socket("127.0.0.1", 8765).use { s ->
            val q = JSONObject().put("id", id).put("system", system).put("think", think).put("warmth", warmth).put("max", max).put("text", text).put("pictures", JSONArray(pictures.map { android.util.Base64.encodeToString(it, 2) }))
            s.getOutputStream().run { write((q.toString() + "\n").toByteArray()); flush() }; val out = StringBuilder(); val r = s.getInputStream().bufferedReader()
            while (true) { coroutineContext.ensureActive(); val l = r.readLine() ?: throw java.io.IOException("bridge closed"); val m = JSONObject(l); if (m.optBoolean("end")) break; if (m.has("error")) error(m.getString("error")); if (m.has("t")) { out.append(m.getString("t")); hear(out.toString()) } else thoughts() }
            out.toString() } } } }
}
