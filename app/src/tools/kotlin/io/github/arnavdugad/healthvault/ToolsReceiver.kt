package io.github.arnavdugad.healthvault

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.ThemeMode
import io.github.arnavdugad.healthvault.demo.SampleFamily
import io.github.arnavdugad.healthvault.security.AppLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** adb shell am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p <package> --es do sample|light|dark|shots */
@AndroidEntryPoint
class ToolsReceiver : BroadcastReceiver() {
    @Inject lateinit var sample: SampleFamily; @Inject lateinit var settings: Settings; @Inject lateinit var scope: CoroutineScope; @Inject lateinit var lock: AppLock
    override fun onReceive(context: Context, intent: Intent) { val what = intent.getStringExtra("do"); scope.launch { try { when (what) {
        "shots" -> settings.update { it.copy(blockScreenshots = false) }
        "sample" -> { settings.update { it.copy(blockScreenshots = false) }; val t = System.currentTimeMillis(); sample.load(); settings.update { it.copy(onboarded = true) }; lock.unlock(); Log.i("HealthVaultTools", "sample ready in ${System.currentTimeMillis() - t} ms") }
        "light" -> settings.update { it.copy(theme = ThemeMode.LIGHT) }; "dark" -> settings.update { it.copy(theme = ThemeMode.DARK) }
    } } catch (e: Exception) { Log.e("HealthVaultTools", "failed", e) } } }
}
