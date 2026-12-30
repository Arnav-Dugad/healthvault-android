package io.github.arnavdugad.healthvault.security

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.arnavdugad.healthvault.core.crypto.Kdf
import io.github.arnavdugad.healthvault.core.crypto.VaultCrypto
import io.github.arnavdugad.healthvault.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Slow, salted PIN hashes. Text form: rounds:salt:hash. */
object Pins {
    private const val ROUNDS = 210_000
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun bytes(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    fun hash(pin: String, pepper: ByteArray? = null): String { val salt = VaultCrypto.randomBytes(16); return "$ROUNDS:${hex(salt)}:${hex(derive(pin, salt, ROUNDS, pepper))}" }
    fun matches(pin: String, stored: String, pepper: ByteArray? = null): Boolean {
        val p = stored.split(':'); if (p.size != 3) return false
        return MessageDigest.isEqual(derive(pin, bytes(p[1]), p[0].toIntOrNull() ?: return false, pepper), bytes(p[2]))
    }
    private fun derive(pin: String, salt: ByteArray, rounds: Int, pepper: ByteArray?): ByteArray { val k = Kdf.password(pin.toCharArray(), salt, rounds); return if (pepper == null) k else Kdf.hmac(pepper, k) }
}

sealed interface PinCheck { data object Ok : PinCheck; data class Wrong(val left: Int) : PinCheck; data class Wait(val seconds: Int) : PinCheck }

@Singleton
class AppLock @Inject constructor(private val settings: Settings, private val keys: Keys) : DefaultLifecycleObserver {
    /** Starts locked. It only opens once the settings say there is no lock, or the lock was opened. */
    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked
    private var leftAt = 0L
    private var opened = false
    /** Set while another app is in front on our behalf, such as the file picker. */
    var expectReturn = false

    suspend fun start() { if (!settings.now().lock) unlock() }
    fun unlock() { opened = true; _locked.value = false }
    fun lockNow() { opened = false; _locked.value = true }

    override fun onStop(owner: LifecycleOwner) { leftAt = SystemClock.elapsedRealtime() }
    override fun onStart(owner: LifecycleOwner) {
        val p = settings.state.value ?: return
        val away = (SystemClock.elapsedRealtime() - leftAt) / 1000
        val allowed = if (expectReturn) maxOf(p.lockAfterSeconds, 300) else p.lockAfterSeconds
        expectReturn = false
        if (p.lock && opened && leftAt > 0 && away >= allowed) lockNow()
    }

    suspend fun setPin(pin: String) = withContext(Dispatchers.Default) { val h = Pins.hash(pin, keys.pin()); settings.update { it.copy(lock = true, pin = h, fails = 0, waitUntil = 0) } }
    suspend fun removeLock() = settings.update { it.copy(lock = false, pin = null, biometric = false, fails = 0, waitUntil = 0) }

    /** Five free tries, then waits that double from 30 seconds up to an hour. They outlast a restart of the app. */
    suspend fun check(pin: String): PinCheck = withContext(Dispatchers.Default) {
        val p = settings.now(); val now = System.currentTimeMillis()
        val wait = (p.waitUntil - now) / 1000
        if (wait in 1..3600) return@withContext PinCheck.Wait(wait.toInt() + 1)
        if (p.pin != null && Pins.matches(pin, p.pin, keys.pin())) { settings.update { it.copy(fails = 0, waitUntil = 0) }; return@withContext PinCheck.Ok }
        val fails = p.fails + 1
        val pause = if (fails < 5) 0L else minOf(3600L, 30L shl minOf(fails - 5, 10))
        settings.update { it.copy(fails = fails, waitUntil = if (pause == 0L) 0 else now + pause * 1000) }
        if (pause > 0) PinCheck.Wait(pause.toInt()) else PinCheck.Wrong(5 - fails)
    }
}
