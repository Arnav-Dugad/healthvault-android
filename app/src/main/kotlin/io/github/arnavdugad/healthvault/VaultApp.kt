package io.github.arnavdugad.healthvault

import android.app.Application
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Process
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.arnavdugad.healthvault.ai.Mind
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.repo.Documents
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.reminders.DailyWorker
import io.github.arnavdugad.healthvault.reminders.Reminders
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.update.UpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class VaultApp : Application(), Configuration.Provider {
    // Lazy, because this class also starts in the process that draws PDF pages, which must not touch keys or records.
    @Inject lateinit var workers: Lazy<HiltWorkerFactory>
    @Inject lateinit var lock: Lazy<AppLock>
    @Inject lateinit var settings: Lazy<Settings>
    @Inject lateinit var reminders: Lazy<Reminders>
    @Inject lateinit var documents: Lazy<Documents>
    @Inject lateinit var mind: Lazy<Mind>
    @Inject lateinit var vault: Lazy<FileVault>
    @Inject lateinit var scope: Lazy<CoroutineScope>

    override val workManagerConfiguration: Configuration get() = Configuration.Builder().setJobSchedulerJobIdRange(100_000, 1_000_000).setWorkerFactory(workers.get()).setMinimumLoggingLevel(android.util.Log.ERROR).build()

    override fun onCreate() {
        super.onCreate()
        if (Process.isIsolated()) return
        ProcessLifecycleOwner.get().lifecycle.addObserver(lock.get())
        scope.get().launch {
            lock.get().start()
            vault.get().clearShared()
            reminders.get().createChannels()
            shortcuts()
            // The rest can wait until the first screen has been drawn.
            delay(2500)
            DailyWorker.schedule(this@VaultApp); UpdateWorker.schedule(this@VaultApp, settings.get().now().autoUpdate)
            documents.get().resume(); documents.get().renew(); reminders.get().reschedule(); documents.get().sweep(); mind.get()
        }
    }

    private fun shortcuts() {
        fun s(route: String, label: String, icon: Int, rank: Int) = ShortcutInfo.Builder(this, route).setShortLabel(label).setIcon(Icon.createWithResource(this, icon)).setRank(rank)
            .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("healthvault://open/$route"), this, MainActivity::class.java)).build()
        runCatching { getSystemService(ShortcutManager::class.java).dynamicShortcuts = listOf(s("scan", tr2(1), R.drawable.ic_scan, 0), s("search", tr2(2), R.drawable.ic_search, 1), s("emergency", tr2(3), R.drawable.ic_emergency, 2)) }
    }
    private fun tr2(i: Int) = when (i) { 1 -> this.getString(R.string.scan_a_document); 2 -> this.getString(R.string.search_records); else -> this.getString(R.string.emergency_card) }
}
