package io.github.l0gic0l.artifacts.install

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.l0gic0l.artifacts.R
import io.github.l0gic0l.artifacts.data.GitHubApi
import io.github.l0gic0l.artifacts.data.ReleaseCache
import io.github.l0gic0l.artifacts.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Looks for updates once a day while the app is closed, and tells of each once. It installs nothing. */
class UpdateCheck : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job = scope.launch {
            try {
                look(applicationContext)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No connection, an answer that makes no sense, or GitHub had enough of it. Tomorrow is another day.
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "updates"
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Has Android start this every day from now on, also after a restart, or no longer. */
        fun schedule(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            when {
                !on -> jobs.cancel(ID)
                // Starting over would put it off for another day.
                jobs.getPendingJob(ID) == null -> jobs.schedule(
                    JobInfo.Builder(ID, ComponentName(context, UpdateCheck::class.java))
                        .setPeriodic(DAY_MS).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).setPersisted(true).build(),
                )
            }
        }

        /** Whoever opens the app sees the updates there. */
        fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)

        private suspend fun look(context: Context) {
            val store = SettingsStore(context)
            val settings = store.load()
            if (!settings.news) return
            val file = ReleaseCache.file(context)
            val signedIn = settings.token.isNotBlank()
            val owner = if (signedIn) "" else settings.owner
            val api = GitHubApi(settings.token)
            val phone = Updater(context)
            val repos = api.repos(owner)
            val reader = ReleaseReader(api, ReleaseCache.load(file).takeIf { it.owner == owner } ?: ReleaseCache(owner), signedIn, phone.abis)
            val found = reader.read(repos)
            ReleaseCache.save(file, reader.known.copy(repos = repos))
            val updates = catalog(found.apks, phone, null).mapNotNull { it.pending }.filter { it.from != null && !it.otherKey }
            if (isNews(updates, store.told()) && tell(context, updates)) store.setTold(updates.map(::name).toSet())
        }

        private fun name(update: AppUpdate) = "${update.packageName} ${update.to}"

        /** Whether one of [updates] is not among those already [told] of. */
        internal fun isNews(updates: List<AppUpdate>, told: Set<String>) = updates.any { name(it) !in told }

        /** Shows a notification about [updates], and says whether it could. */
        internal fun tell(context: Context, updates: List<AppUpdate>): Boolean {
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_LOW).apply { description = "New versions of the apps you have" })
            val one = updates.singleOrNull()
            val text = if (one != null) "Tap to see what is new" else updates.joinToString { "${it.label} ${it.to}" }
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            manager.notify(
                ID,
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_update)
                    .setContentTitle(if (one != null) "${one.label} ${one.to} is out" else "${updates.size} updates")
                    .setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) })
                    .setAutoCancel(true)
                    .build(),
            )
            return true
        }
    }
}
