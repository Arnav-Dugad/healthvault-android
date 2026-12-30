package io.github.arnavdugad.healthvault.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

private val Context.store by preferencesDataStore("settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Prefs(
    val onboarded: Boolean = false, val theme: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = false, val largeControls: Boolean = false,
    val lock: Boolean = false, val pin: String? = null, val biometric: Boolean = false, val lockAfterSeconds: Int = 60, val blockScreenshots: Boolean = true,
    val fails: Int = 0, val waitUntil: Long = 0, val notifyDetails: Boolean = false, val widgetDetails: Boolean = false, val readHindi: Boolean = false,
    val currency: String = "INR", val autoUpdate: Boolean = true, val lastUpdateCheck: Long = 0, val skippedUpdate: String? = null, val lastBackup: Long = 0, val backupReminder: Boolean = true,
    val selected: String? = null, val snoozes: Set<String> = emptySet(), val aiEnabled: Boolean = false, val seenDigest: Long = 0, /** How starting the model on the graphics chip went, see LocalAi. */ val aiGpu: Int = 0, val aiOffer: Boolean = true, val aiThink: Boolean = false,
    /** Which generation of the document reader has gone over the stored documents. */ val reader: Int = 0,
    /** People whose reminders another phone takes care of. */ val quiet: Set<String> = emptySet(), val lastSync: Long = 0, /** Reports whose health story has been looked at. */ val stories: Set<String> = emptySet(), val spoken: Boolean = true,
)

/** Settings hold nothing medical. */
@Singleton
class Settings @Inject constructor(@ApplicationContext private val context: Context, scope: CoroutineScope) {
    private object K {
        val onboarded = booleanPreferencesKey("onboarded"); val theme = stringPreferencesKey("theme"); val dynamic = booleanPreferencesKey("dynamic"); val large = booleanPreferencesKey("large")
        val lock = booleanPreferencesKey("lock"); val pin = stringPreferencesKey("pin"); val bio = booleanPreferencesKey("bio"); val after = intPreferencesKey("after"); val shots = booleanPreferencesKey("shots")
        val fails = intPreferencesKey("fails"); val wait = longPreferencesKey("wait"); val notify = booleanPreferencesKey("notifyDetails"); val widget = booleanPreferencesKey("widgetDetails"); val hindi = booleanPreferencesKey("readHindi")
        val currency = stringPreferencesKey("currency"); val auto = booleanPreferencesKey("autoUpdate"); val check = longPreferencesKey("lastCheck"); val skip = stringPreferencesKey("skip"); val backup = longPreferencesKey("lastBackup"); val remind = booleanPreferencesKey("backupReminder")
        val selected = stringPreferencesKey("selected"); val snoozes = stringSetPreferencesKey("snoozes"); val ai = booleanPreferencesKey("ai"); val digest = longPreferencesKey("digest"); val reader = intPreferencesKey("reader"); val gpu = intPreferencesKey("aiGpu"); val offer = booleanPreferencesKey("aiOffer"); val think = booleanPreferencesKey("aiThink"); val quiet = stringSetPreferencesKey("quiet"); val sync = longPreferencesKey("lastSync"); val stories = stringSetPreferencesKey("stories"); val spoken = booleanPreferencesKey("spoken")
    }
    private fun read(p: Preferences) = Prefs(p[K.onboarded] ?: false, p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM, p[K.dynamic] ?: false, p[K.large] ?: false, p[K.lock] ?: false, p[K.pin], p[K.bio] ?: false,
        p[K.after] ?: 60, p[K.shots] ?: true, p[K.fails] ?: 0, p[K.wait] ?: 0, p[K.notify] ?: false, p[K.widget] ?: false, p[K.hindi] ?: false, p[K.currency] ?: "INR", p[K.auto] ?: true, p[K.check] ?: 0, p[K.skip], p[K.backup] ?: 0, p[K.remind] ?: true,
        p[K.selected], p[K.snoozes] ?: emptySet(), p[K.ai] ?: false, p[K.digest] ?: 0, p[K.gpu] ?: 0, p[K.offer] ?: true, p[K.think] ?: false, p[K.reader] ?: 0, p[K.quiet] ?: emptySet(), p[K.sync] ?: 0, p[K.stories] ?: emptySet(), p[K.spoken] ?: true)

    val flow = context.store.data.map(::read)
    /** Null until the first read. The app shows nothing of the vault before that, so a lock can never be missed. */
    val state: StateFlow<Prefs?> = flow.stateIn(scope, SharingStarted.Eagerly, null)
    suspend fun now(): Prefs = flow.first()

    suspend fun update(change: (Prefs) -> Prefs) {
        context.store.edit { p ->
            val n = change(read(p))
            p[K.onboarded] = n.onboarded; p[K.theme] = n.theme.name; p[K.dynamic] = n.dynamicColor; p[K.large] = n.largeControls; p[K.lock] = n.lock; if (n.pin == null) p.remove(K.pin) else p[K.pin] = n.pin
            p[K.bio] = n.biometric; p[K.after] = n.lockAfterSeconds; p[K.shots] = n.blockScreenshots; p[K.fails] = n.fails; p[K.wait] = n.waitUntil; p[K.notify] = n.notifyDetails; p[K.widget] = n.widgetDetails; p[K.hindi] = n.readHindi
            p[K.currency] = n.currency; p[K.auto] = n.autoUpdate; p[K.check] = n.lastUpdateCheck; if (n.skippedUpdate == null) p.remove(K.skip) else p[K.skip] = n.skippedUpdate; p[K.backup] = n.lastBackup; p[K.remind] = n.backupReminder
            if (n.selected == null) p.remove(K.selected) else p[K.selected] = n.selected; p[K.snoozes] = n.snoozes; p[K.ai] = n.aiEnabled; p[K.digest] = n.seenDigest; p[K.reader] = n.reader; p[K.gpu] = n.aiGpu; p[K.offer] = n.aiOffer; p[K.think] = n.aiThink; p[K.quiet] = n.quiet; p[K.sync] = n.lastSync; p[K.stories] = n.stories; p[K.spoken] = n.spoken
        }
    }
    suspend fun clear() { context.store.edit { it.clear() } }
}
