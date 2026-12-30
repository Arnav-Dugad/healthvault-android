package io.github.arnavdugad.healthvault.data.repo

import io.github.arnavdugad.healthvault.data.db.DocumentDao
import io.github.arnavdugad.healthvault.data.db.DumpDao
import io.github.arnavdugad.healthvault.data.db.MoneyDao
import io.github.arnavdugad.healthvault.data.db.ProfileDao
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.reminders.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Deletes one person with everything that is theirs: rows, files, search entries and reminders. */
class PersonEraser @Inject constructor(private val profiles: ProfileDao, private val docs: DocumentDao, private val dump: DumpDao, private val money: MoneyDao, private val vault: FileVault, private val index: Indexer, private val reminders: Reminders, private val documents: Documents) {
    suspend fun erase(id: String) = withContext(Dispatchers.IO) {
        val p = profiles.get(id) ?: return@withContext; val own = dump.documents().filter { it.profileId == id }
        val files = own.flatMap { d -> listOf(d.file, d.thumb) + docs.pageList(d.id).flatMap { listOf(it.original, it.image) } } + p.photo
        // The database removes everything that hangs on the person. Policies are shared, so only the name goes.
        money.policyList().filter { id in it.profileIds }.forEach { x -> if (x.profileIds.size == 1) money.delete(x) else money.save(x.copy(profileIds = x.profileIds - id, updatedAt = System.currentTimeMillis())) }
        profiles.delete(id); files.forEach(vault::delete); documents.forget(); index.rebuild(); reminders.reschedule()
    }
}
