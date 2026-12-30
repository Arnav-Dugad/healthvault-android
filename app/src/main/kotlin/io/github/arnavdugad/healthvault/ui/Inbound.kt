package io.github.arnavdugad.healthvault.ui

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** What another app, a notification or a widget asked for. It waits here until the lock is open. */
@Singleton
class Inbound @Inject constructor() {
    val files = MutableStateFlow<List<Uri>>(emptyList())
    val route = MutableStateFlow<String?>(null)
}
