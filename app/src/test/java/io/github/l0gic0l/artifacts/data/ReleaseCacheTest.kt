package io.github.l0gic0l.artifacts.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseCacheTest {
    private val repo = Repo(1, "notes", "octocat/notes", Owner("octocat"), pushedAt = "2026-12-24T18:06:32Z")
    private val release = Release("v1.1", assets = listOf(ReleaseAsset(7, "notes-1.1.apk", 10, "https://api.example.invalid/7", "https://example.invalid/notes-1.1.apk")))
    private val cache = ReleaseCache("octocat", listOf(repo), mapOf(1L to ReleaseCache.Latest(repo.pushedAt, release, 1000)), mapOf(7L to ApkId("com.example.notes", 5, "ab", watch = true)))

    @Test
    fun asksAgainOnlyAfterAPushOrADay() {
        assertEquals(release, cache.of(repo, 2000)?.release)
        // Another name is no reason: the repo stays the same one.
        assertNotNull(cache.of(repo.copy(name = "jotter", fullName = "octocat/jotter"), 2000))
        assertNull(cache.of(repo.copy(pushedAt = "2026-12-27T18:00:00Z"), 2000))
        assertNull(cache.of(repo, 1000 + 25 * 60 * 60 * 1000L))
        assertNull(cache.of(repo.copy(id = 2), 2000))
    }

    @Test
    fun outlivesTheApp() {
        val file = File.createTempFile("releases", ".json").apply { deleteOnExit() }
        ReleaseCache.save(file, cache)
        assertEquals(cache, ReleaseCache.load(file))
        file.writeText("{ broken")
        assertEquals(ReleaseCache(), ReleaseCache.load(file))
    }
}
