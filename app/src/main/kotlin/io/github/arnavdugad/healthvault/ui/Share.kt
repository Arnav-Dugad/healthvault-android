package io.github.arnavdugad.healthvault.ui

import io.github.arnavdugad.healthvault.R
import androidx.compose.ui.res.stringResource
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.security.AppLock
import io.github.arnavdugad.healthvault.ui.components.Ask
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** The one way out of the vault. */
@Singleton
class Share @Inject constructor(private val vault: FileVault, private val lock: AppLock) {
    fun send(c: Context, file: File) {
        val uri = vault.uri(file); val mime = when (file.extension.lowercase()) { "pdf" -> "application/pdf"; "png" -> "image/png"; "csv" -> "text/csv"; "json" -> "application/json"; else -> "application/octet-stream" }
        lock.expectReturn = true
        c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("", uri) }, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
@Composable fun ShareWarning(what: String, dismiss: () -> Unit, go: () -> Unit) = Ask(stringResource(R.string.share_outside_the_vault), stringResource(R.string.will_leave_healthvaults_encryption_whoever_r, what), stringResource(R.string.share), dismiss = dismiss, confirm = go)

/** Marked as sensitive, so the clipboard preview does not show it. */
fun copySecret(c: Context, text: String) = c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("HealthVault", text).apply { description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) } })
