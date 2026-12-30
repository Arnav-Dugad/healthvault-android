package io.github.arnavdugad.healthvault.data.repo

import io.github.arnavdugad.healthvault.core.search.Person
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.EmergencyCard
import io.github.arnavdugad.healthvault.data.db.EmergencyContact
import io.github.arnavdugad.healthvault.data.db.Fact
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.data.db.ProfileDao
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.security.Pins
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Whose records are on show. [selected] is null for the whole family. */
data class Audience(val everyone: List<Profile>, val visible: List<Profile>, val selected: Profile?) {
    val shown: List<Profile> get() = selected?.let(::listOf) ?: visible
    val ids: List<String> get() = shown.map { it.id }
    val visibleIds: List<String> get() = visible.map { it.id }
    val hidden: List<Profile> get() = everyone - visible.toSet()
    operator fun get(id: String?) = visible.firstOrNull { it.id == id }
}

/**
 * The one gate every list, search, summary and widget passes. A person with their own PIN is left out until that PIN is
 * entered, and is hidden again when the app locks.
 */
@Singleton
class People @Inject constructor(private val dao: ProfileDao, private val settings: Settings, private val vault: FileVault, private val index: Indexer, lock: AppLock, scope: CoroutineScope) {
    private val opened = MutableStateFlow(emptySet<String>())
    init { scope.launch { lock.locked.collect { if (it) opened.value = emptySet() } } }

    val audience: StateFlow<Audience?> = combine(dao.all(), opened, settings.flow.map { it.selected }.distinctUntilChanged()) { all, open, sel ->
        val visible = all.filter { !it.locked || it.id in open }
        Audience(all, visible, visible.firstOrNull { it.id == sel })
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)
    val now: Flow<Audience> = audience.filterNotNull()
    suspend fun current(): Audience = now.first()

    /** What a widget or a reminder may know when nobody has entered any PIN. */
    suspend fun unlockedList(): List<Profile> = dao.list().filter { !it.locked }

    suspend fun select(id: String?) = settings.update { it.copy(selected = id) }
    suspend fun open(profile: Profile, pin: String): Boolean = withContext(Dispatchers.Default) { (profile.pin == null || Pins.matches(pin, profile.pin)).also { if (it) opened.value += profile.id } }
    fun close(id: String) { opened.value -= id }
    suspend fun setPin(profile: Profile, pin: String?) = withContext(Dispatchers.Default) { save(profile.copy(pin = pin?.let { Pins.hash(it) })); if (pin != null) opened.value += profile.id }

    suspend fun get(id: String) = dao.get(id)
    suspend fun save(p: Profile) { dao.save(p.copy(updatedAt = System.currentTimeMillis())); index.profile(p) }
    suspend fun persons() = current().visible.map { Person(it.id, it.name, it.relation) }

    val facts: Flow<List<Fact>> = combine(dao.facts(), now) { f, a -> f.filter { it.profileId in a.visibleIds } }
    val contacts: Flow<List<EmergencyContact>> = combine(dao.contacts(), now) { f, a -> f.filter { it.profileId in a.visibleIds } }
    suspend fun save(f: Fact) { dao.save(f.copy(updatedAt = System.currentTimeMillis())); index.fact(f) }
    suspend fun delete(f: Fact) { dao.delete(f); index.remove(f.id) }
    suspend fun save(c: EmergencyContact) = dao.save(c.copy(updatedAt = System.currentTimeMillis()))
    suspend fun delete(c: EmergencyContact) = dao.delete(c)
    fun emergency(id: String) = dao.emergency(id)
    suspend fun save(c: EmergencyCard) = dao.save(c.copy(updatedAt = System.currentTimeMillis()))
    suspend fun savePhoto(bytes: ByteArray): String = withContext(Dispatchers.IO) { vault.put { it.write(bytes) }.name }
}
