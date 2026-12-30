package io.github.arnavdugad.healthvault

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.arnavdugad.healthvault.ai.Librarian
import io.github.arnavdugad.healthvault.ai.LocalAi
import io.github.arnavdugad.healthvault.ai.Mind
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.backup.Backup
import io.github.arnavdugad.healthvault.data.db.HealthDb
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.data.sync.Sync
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.demo.SampleFamily
import io.github.arnavdugad.healthvault.export.Exporter
import io.github.arnavdugad.healthvault.reminders.Reminders
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.security.Keys

/** The real, wired parts of the app, for tests that run on a device. Not in releases. */
@EntryPoint @InstallIn(SingletonComponent::class)
interface Parts {
    val db: HealthDb; val people: People; val documents: Documents; val labs: Labs; val care: Care; val finance: Finance; val search: Search; val backup: Backup; val vault: FileVault; val keys: Keys; val lock: AppLock
    val settings: Settings; val mind: Mind; val ai: LocalAi; val librarian: Librarian; val exporter: Exporter; val reminders: Reminders; val sample: SampleFamily; val personEraser: PersonEraser; val sync: Sync; val voice: io.github.arnavdugad.healthvault.voice.Voice
    companion object { fun of(c: Context): Parts = EntryPointAccessors.fromApplication(c.applicationContext, Parts::class.java) }
}
