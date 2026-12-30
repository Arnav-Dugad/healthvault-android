package io.github.arnavdugad.healthvault.ai

import android.app.Notification
import android.app.PendingIntent
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Intent
import android.net.Uri
import dagger.hilt.android.AndroidEntryPoint
import io.github.arnavdugad.healthvault.MainActivity
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.reminders.Reminders
import io.github.arnavdugad.healthvault.ui.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Carries the download of the model while the user does something else. Started by the user only, and visible the whole time. */
@AndroidEntryPoint
class ModelJob : JobService() {
    @Inject lateinit var ai: LocalAi
    @Inject lateinit var scope: CoroutineScope
    private var work: Job? = null

    override fun onStartJob(p: JobParameters): Boolean {
        val brain = runCatching { Brain.valueOf(p.extras.getString("brain")!!) }.getOrNull() ?: return false
        show(p, brain, 0)
        work = scope.launch {
            val bar = launch { var last = -1; ai.state.collect { s -> if (s is ModelState.Loading) { val n = (s.bytes * 100 / brain.bytes).toInt(); if (n != last) { last = n; show(p, brain, n) } } } }
            val done = ai.fetch(brain); bar.cancel(); jobFinished(p, !done)
        }
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean { work?.cancel(); return true }

    private fun show(p: JobParameters, b: Brain, percent: Int) {
        val open = PendingIntent.getActivity(this, 71, Intent(Intent.ACTION_VIEW, Uri.parse("healthvault://open/ai"), this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        setNotification(p, 71, Notification.Builder(this, Reminders.UPDATES).setSmallIcon(R.drawable.ic_notification).setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.downloading_the_ai_for_this_phone) + " · " + Format.size(b.bytes)).setProgress(100, percent, percent == 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).build(), JOB_END_NOTIFICATION_POLICY_REMOVE)
    }
}
