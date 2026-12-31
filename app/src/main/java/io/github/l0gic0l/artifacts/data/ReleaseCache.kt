package io.github.l0gic0l.artifacts.data

import android.content.Context
import java.io.File
import kotlinx.serialization.Serializable

/**
 * What GitHub last said, kept because it answers only 60 questions an hour to those who are not signed in, for a whole
 * household together. Publishing a release makes a tag, which counts as a push: a repo that was not pushed to since has
 * the same release as before.
 */
@Serializable
data class ReleaseCache(
    /** Whose repos these are. */
    val owner: String = "",
    val repos: List<Repo> = emptyList(),
    /** By the repo's id. */
    val latest: Map<Long, Latest> = emptyMap(),
    /** What the released APKs hold, by the id of the file. */
    val apks: Map<Long, ApkId> = emptyMap(),
) {
    @Serializable
    data class Latest(val pushedAt: String?, val release: Release?, val readAt: Long)

    /** The latest release as last read, unless the repo has changed since or that is more than a day ago. */
    fun of(repo: Repo, now: Long): Latest? = latest[repo.id]?.takeIf { it.pushedAt == repo.pushedAt && now - it.readAt in 0..DAY_MS }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Where it is kept, for the app and its daily look for updates alike. */
        fun file(context: Context) = File(context.filesDir, "releases.json")

        fun load(file: File): ReleaseCache = runCatching { GitHubApi.json.decodeFromString<ReleaseCache>(file.readText()) }.getOrDefault(ReleaseCache())
        fun save(file: File, cache: ReleaseCache) { runCatching { file.writeText(GitHubApi.json.encodeToString(serializer(), cache)) } }
    }
}
