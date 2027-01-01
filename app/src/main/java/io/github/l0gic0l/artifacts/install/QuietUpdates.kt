package io.github.l0gic0l.artifacts.install

import android.content.Context
import io.github.l0gic0l.artifacts.data.GitHubApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.io.File

/** Installs updates while nobody uses the phone. An update that Android wants a yes for is left to the person. */
object QuietUpdates {
    /** The [updates] that can go in without a question, with this app last, because Android closes it to update it. */
    internal fun able(updates: List<AppUpdate>, self: String, mine: (String) -> Boolean): List<AppUpdate> =
        updates.filter { it.from != null && !it.otherKey && !it.watch && mine(it.packageName) }.sortedBy { it.packageName == self }

    /** Downloads and installs [updates] one by one, and calls [done] with all that went in so far after each. One that fails does not stop the others. */
    suspend fun run(context: Context, api: GitHubApi, phone: Updater, updates: List<AppUpdate>, done: (List<AppUpdate>) -> Unit) {
        // Not the folder of the updates that somebody started in the app.
        val dir = File(context.cacheDir, "quiet-updates")
        val installed = mutableListOf<AppUpdate>()
        try {
            for (update in updates) {
                try {
                    val apk = withContext(Dispatchers.IO) {
                        dir.deleteRecursively()
                        dir.mkdirs()
                        File(dir, "${update.asset.id}.apk")
                    }
                    api.download(api.fileUrl(update.asset), apk, GitHubApi.FILE) { _, _ -> }
                    if (!withoutQuestion { asked -> phone.install(apk, update.packageName, gently = true) { asked() } }) continue
                    installed += update
                    done(installed)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // It is tried again the next time.
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Whether [install] went well. It is called off as soon as it has to ask something, since nobody is there to answer. */
    internal suspend fun withoutQuestion(install: suspend (asked: () -> Unit) -> String?): Boolean = coroutineScope {
        val question = CompletableDeferred<Unit>()
        val outcome = async { install { question.complete(Unit) } }
        select {
            outcome.onAwait { it == null }
            question.onAwait {
                outcome.cancel()
                false
            }
        }
    }
}
