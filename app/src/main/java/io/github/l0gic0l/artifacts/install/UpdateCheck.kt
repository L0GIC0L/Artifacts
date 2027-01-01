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
import io.github.l0gic0l.artifacts.data.Settings
import io.github.l0gic0l.artifacts.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Looks for updates once a day while the app is closed, and tells of each once. A second job installs them, if that is turned on: see [QuietUpdates]. */
class UpdateCheck : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job = scope.launch {
            try {
                if (params.jobId == QUIET_ID) install(applicationContext) else look(applicationContext)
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
        private const val QUIET_ID = 2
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

        /** Has Android install updates from now on while the phone charges on Wi-Fi and nobody uses it, or no longer. */
        fun scheduleQuiet(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            when {
                !on -> jobs.cancel(QUIET_ID)
                jobs.getPendingJob(QUIET_ID) == null -> jobs.schedule(
                    JobInfo.Builder(QUIET_ID, ComponentName(context, UpdateCheck::class.java))
                        .setPeriodic(DAY_MS).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresCharging(true).setRequiresDeviceIdle(true).setPersisted(true).build(),
                )
            }
        }

        /** Whoever opens the app sees the updates there. */
        fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).run {
            cancel(ID)
            cancel(QUIET_ID)
        }

        private suspend fun look(context: Context) {
            val store = SettingsStore(context)
            val settings = store.load()
            if (!settings.news) return
            val updates = updates(context, settings, GitHubApi(settings.token), Updater(context))
            if (isNews(updates, store.told()) && tell(context, updates)) store.setTold(updates.map(::name).toSet())
        }

        private suspend fun install(context: Context) {
            val settings = SettingsStore(context).load()
            if (!settings.quiet) return
            val api = GitHubApi(settings.token)
            val phone = Updater(context)
            val updates = updates(context, settings, api, phone)
            QuietUpdates.run(context, api, phone, QuietUpdates.able(updates, context.packageName, phone::isMine)) { done ->
                // What was told of before is out of date now.
                if (done.size == updates.size) context.getSystemService(NotificationManager::class.java).cancel(ID)
                tellInstalled(context, done)
            }
        }

        /** What is new on GitHub for the apps on this phone. */
        private suspend fun updates(context: Context, settings: Settings, api: GitHubApi, phone: Updater): List<AppUpdate> {
            val file = ReleaseCache.file(context)
            val signedIn = settings.token.isNotBlank()
            val owner = if (signedIn) "" else settings.owner
            val repos = api.repos(owner)
            val reader = ReleaseReader(api, ReleaseCache.load(file).takeIf { it.owner == owner } ?: ReleaseCache(owner), signedIn, phone.abis)
            val found = reader.read(repos)
            ReleaseCache.save(file, reader.known.copy(repos = repos))
            return catalog(found.apks, phone, null).mapNotNull { it.pending }.filter { it.from != null && !it.otherKey }
        }

        private fun name(update: AppUpdate) = "${update.packageName} ${update.to}"

        /** Whether one of [updates] is not among those already [told] of. */
        internal fun isNews(updates: List<AppUpdate>, told: Set<String>) = updates.any { name(it) !in told }

        /** Shows a notification about [updates], and says whether it could. */
        internal fun tell(context: Context, updates: List<AppUpdate>): Boolean {
            val one = updates.singleOrNull()
            return show(
                context, ID, if (one != null) "${one.label} ${one.to} is out" else "${updates.size} updates",
                if (one != null) "Tap to see what is new" else names(updates),
            )
        }

        /** Says which [updates] went in by themselves, where notifications are allowed. */
        internal fun tellInstalled(context: Context, updates: List<AppUpdate>): Boolean =
            show(context, QUIET_ID, if (updates.size == 1) "Updated an app" else "Updated ${updates.size} apps", names(updates))

        private fun names(updates: List<AppUpdate>) = updates.joinToString { "${it.label} ${it.to}" }

        private fun show(context: Context, id: Int, title: String, text: String): Boolean {
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_LOW).apply { description = "New versions of the apps you have" })
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            manager.notify(
                id,
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_update)
                    .setContentTitle(title)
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
