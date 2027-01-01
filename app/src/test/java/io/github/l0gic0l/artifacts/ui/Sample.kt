package io.github.l0gic0l.artifacts.ui

import io.github.l0gic0l.artifacts.data.Artifact
import io.github.l0gic0l.artifacts.data.Owner
import io.github.l0gic0l.artifacts.data.Release
import io.github.l0gic0l.artifacts.data.ReleaseAsset
import io.github.l0gic0l.artifacts.data.Repo
import io.github.l0gic0l.artifacts.data.WorkflowRun
import io.github.l0gic0l.artifacts.install.AppRow
import io.github.l0gic0l.artifacts.install.AppUpdate
import io.github.l0gic0l.artifacts.install.WatchApps
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

private fun ago(hours: Long) = Instant.now().minus(hours, ChronoUnit.HOURS).toString()

private fun repo(id: Long, name: String, hours: Long, private: Boolean = false) = Repo(id, name, "octocat/$name", Owner("octocat"), private, pushedAt = ago(hours))

private fun artifact(id: Long, name: String, megabytes: Long, hours: Long, sha: String, expired: Boolean = false) =
    Artifact(id, name, megabytes * 1_000_000, "https://example.invalid/$id", expired, ago(hours), WorkflowRun(id, "main", sha))

/** Made-up repositories and artifacts, as after signing in and opening none of them. */
val sampleState = UiState(
    loadingSettings = false, token = "sample", user = "octocat",
    repos = listOf(repo(1, "weather-app", 2), repo(2, "notes", 26, private = true), repo(3, "chess", 50), repo(4, "radar", 200)),
    counts = mapOf(1L to 4, 2L to 12, 3L to 1, 4L to 7), tab = Tab.BUILDS,
)

/** [sampleState] with the first repository open: one artifact each to download, on its way, ready, failed and expired. */
val sampleOpen = sampleState.copy(
    selected = sampleState.repos.first(),
    artifacts = listOf(
        artifact(11, "weather-apk", 12, 2, "a1b2c3d4e5"), artifact(12, "weather-debug", 24, 3, "b2c3d4e5f6"),
        artifact(13, "weather-beta", 12, 27, "c3d4e5f6a7"), artifact(14, "lint-report", 1, 28, "d4e5f6a7b8"), artifact(15, "weather-old", 11, 2400, "e5f6a7b8c9", expired = true),
    ),
    downloads = mapOf(
        12L to DownloadState.Progress(9_000_000, 24_000_000), 13L to DownloadState.Ready(listOf(File("weather-beta.apk"))),
        14L to DownloadState.Failed("No APK found in this artifact"),
    ),
)

/** An app in version [to], over [from] if that is installed. */
private fun app(name: String, from: String?, to: String, otherKey: Boolean = false, watch: Boolean = false, reachable: Boolean = true): AppRow {
    val asset = ReleaseAsset(1, "$name.apk", 12_000_000, "https://example.invalid/$name", digest = "sha256:00")
    val update = AppUpdate("com.example.$name", if (watch) "$name (watch)" else name, from, to, asset, otherKey, watch)
    return AppRow(repo(name.hashCode().toLong(), name, 3).copy(description = "Made up to show how $name looks here"), update.packageName, name, watch, to, from, update.takeIf { reachable && from != to }, Release("v$to", "A calmer $name.\n\n- $name can be sorted by date or by name\n- Search finds words inside $name\n- Opens twice as fast\n\n**To install**: download it", ago(5)), asset)
}

/** Two installed apps have a newer release. */
val sampleUpdates = sampleState.copy(tab = Tab.APPS, updates = Updates(apps = listOf(app("Notes", "1.0", "1.1"), app("Weather", "2.3", "2.4"))))

/** One of them is signed with another key. */
val sampleBlocked = sampleState.copy(tab = Tab.APPS, updates = Updates(apps = listOf(app("Notes", "1.0", "1.1"), app("Weather", "2.3", "2.4", otherKey = true))))

/** Not signed in: an app each to open, to update and to install, and one for a watch that is not set up. */
val sampleFamily = sampleState.copy(
    token = "", user = null, owner = "octocat", counts = emptyMap(),
    updates = Updates(apps = listOf(app("Chess", "2.1", "2.1"), app("Notes", "1.0", "1.1"), app("Weather", null, "2.4"), app("Weather", null, "2.4", watch = true, reachable = false))),
)

/** Nothing installed yet, as when someone in the family opens it for the first time. */
val sampleNew = sampleFamily.copy(updates = Updates(apps = listOf(app("Chess", null, "2.1"), app("Notes", null, "1.1"), app("Weather", null, "2.4"))))

/** The same with a watch at hand. */
val sampleWatch = sampleFamily.copy(
    updates = Updates(apps = sampleFamily.updates.apps.dropLast(1) + app("Weather", "2.3", "2.4", watch = true)),
    watch = WatchState(name = "Pixel Watch 3", apps = WatchApps(listOf("armeabi-v7a"), mapOf("com.example.Weather" to 1L))),
)

/** Shows [state] without asking GitHub. */
@Suppress("UNCHECKED_CAST")
fun MainViewModel.show(state: UiState) {
    val field = MainViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }
    (field.get(this) as MutableStateFlow<UiState>).value = state
}
