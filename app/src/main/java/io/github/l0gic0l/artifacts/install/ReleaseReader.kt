package io.github.l0gic0l.artifacts.install

import io.github.l0gic0l.artifacts.data.GitHubApi
import io.github.l0gic0l.artifacts.data.GitHubException
import io.github.l0gic0l.artifacts.data.RateLimitException
import io.github.l0gic0l.artifacts.data.Release
import io.github.l0gic0l.artifacts.data.ReleaseCache
import io.github.l0gic0l.artifacts.data.Repo
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Reads which apps repositories have released, starting from what [cache] remembers. [abis] are the phone's processors. */
class ReleaseReader(private val api: GitHubApi, cache: ReleaseCache, private val signedIn: Boolean, private val abis: List<String>) {
    private val memory = MutableStateFlow(cache)

    /** The cache with all that was learned so far. */
    val known: ReleaseCache get() = memory.value

    /** [unreadable] repositories are closed to the token. Until [limitedUntil], if set, newer releases may be missing. */
    class Found(val apks: List<ReleasedApk>, val unreadable: Int, val limitedUntil: Instant?)

    suspend fun read(repos: List<Repo>): Found {
        val gate = Semaphore(8)
        val unreadable = AtomicInteger()
        val limit = AtomicReference<Instant>()
        val found = coroutineScope {
            repos.map { repo -> async { gate.withPermit { releasedIn(repo, limit::set) ?: emptyList<ReleasedApk>().also { unreadable.incrementAndGet() } } } }.awaitAll()
        }
        return Found(found.flatten(), unreadable.get(), limit.get())
    }

    /** The APKs of the latest release, or null if the token may not read it. */
    private suspend fun releasedIn(repo: Repo, limited: (Instant) -> Unit): List<ReleasedApk>? = try {
        val release = latestRelease(repo, limited)
        // Watches with the newest phones still run 32-bit code, which those phones no longer do.
        apksFor(release?.assets.orEmpty(), abis + WATCH_ABIS).mapNotNull { asset ->
            try {
                val id = known.apks[asset.id] ?: api.apkId(asset).also { id -> memory.update { it.copy(apks = it.apks + (asset.id to id)) } }
                ReleasedApk(repo, release!!.tag, asset, id, release)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // Not an APK, whatever its name says.
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e is GitHubException && e.code == 403) null else emptyList()
    }

    /** The latest release, from memory if nothing can have changed or GitHub answers no more. */
    private suspend fun latestRelease(repo: Repo, limited: (Instant) -> Unit): Release? {
        val now = System.currentTimeMillis()
        // With a token there are questions enough to always ask.
        if (!signedIn) known.of(repo, now)?.let { return it.release }
        return try {
            api.latestRelease(repo.fullName).also { release -> memory.update { it.copy(latest = it.latest + (repo.id to ReleaseCache.Latest(repo.pushedAt, release, now))) } }
        } catch (e: RateLimitException) {
            limited(e.until)
            known.latest[repo.id]?.release
        }
    }

    private companion object {
        val WATCH_ABIS = listOf("arm64-v8a", "armeabi-v7a")
    }
}
