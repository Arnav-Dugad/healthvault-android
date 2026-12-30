package io.github.arnavdugad.healthvault

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.repo.People
import io.github.arnavdugad.healthvault.ui.App
import io.github.arnavdugad.healthvault.ui.Inbound
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject lateinit var settings: Settings
    @Inject lateinit var people: People
    @Inject lateinit var inbound: Inbound

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        splash.setKeepOnScreenCondition { settings.state.value == null || people.audience.value == null }
        // Until the setting is known, the window is treated as secret.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        lifecycleScope.launch { settings.flow.map { it.blockScreenshots }.distinctUntilChanged().collect { on -> if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) } }
        if (savedInstanceState == null) take(intent)
        setContent { App() }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); take(intent) }

    private fun take(i: Intent) {
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (i.action) {
            Intent.ACTION_SEND -> i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { inbound.files.value = listOf(it) }
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { inbound.files.value = it.take(30) }
            Intent.ACTION_VIEW -> i.data?.takeIf { it.scheme == "healthvault" }?.lastPathSegment?.let { inbound.route.value = it }
        }
    }
}
