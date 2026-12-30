package io.github.arnavdugad.healthvault.security

import android.app.ActivityManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Destroys the keys first, which makes every record unreadable at once, and then has Android clear all data of the app. */
class Eraser @Inject constructor(@ApplicationContext private val context: Context, private val keys: Keys) {
    fun eraseEverything() { keys.destroy(); context.getSystemService(ActivityManager::class.java).clearApplicationUserData() }
}
