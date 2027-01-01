package io.github.l0gic0l.artifacts.data

import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubApiTest {
    private val server = MockWebServer()
    private val here = server.url("").toString().trimEnd('/')
    private val anyone = GitHubApi("", here, here)
    private val asset = ReleaseAsset(7, "notes.apk", 10, "$here/api/7", "$here/public/notes.apk")

    @After fun stop() = server.shutdown()

    private fun json(body: String) = MockResponse().setBody(body)
    private fun leadsTo(path: String, code: Int = 302) = MockResponse().setResponseCode(code).setHeader("Location", "$here$path")

    @Test
    fun anyoneSeesThePublicRepos() = runBlocking {
        server.enqueue(json("""[{"id":1,"name":"notes","full_name":"octocat/notes","owner":{"login":"octocat"}}]"""))
        assertEquals("notes", anyone.repos("octocat").single().name)
        val asked = server.takeRequest()
        assertEquals("/users/octocat/repos?type=owner&per_page=100&page=1&sort=pushed", asked.path)
        assertNull(asked.getHeader("Authorization"))
        assertEquals(asset.publicUrl, anyone.fileUrl(asset))
        assertEquals(asset.url, GitHubApi("token", here, here).fileUrl(asset))
    }

    /** Only what has a release costs one of the few questions. */
    @Test
    fun theWebsiteSaysWhetherThereIsARelease() = runBlocking {
        server.enqueue(leadsTo("/octocat/notes/releases"))
        assertNull(anyone.latestRelease("octocat/notes"))
        assertEquals("HEAD", server.takeRequest().method)
        assertEquals(1, server.requestCount)

        server.enqueue(leadsTo("/octocat/notes/releases/tag/v1.1"))
        server.enqueue(json("""{"tag_name":"v1.1","assets":[]}"""))
        assertEquals("v1.1", anyone.latestRelease("octocat/notes")?.tag)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun aRenamedRepoIsFollowed() = runBlocking {
        server.enqueue(leadsTo("/octocat/jotter/releases/latest", 301))
        server.enqueue(leadsTo("/repositories/1/releases/latest", 301))
        server.enqueue(json("""{"tag_name":"v1.1","assets":[]}"""))
        assertEquals("v1.1", anyone.latestRelease("octocat/notes")?.tag)
    }

    @Test
    fun aDamagedFileIsRefused() = runBlocking {
        val file = File.createTempFile("notes", ".apk")
        val known = asset.copy(digest = "sha256:" + sha256("good".toByteArray()).uppercase())
        server.enqueue(json("good"))
        anyone.download(known, file)
        assertEquals("good", file.readText())
        server.enqueue(json("gone"))
        assertThrows(DamagedFileException::class.java) { runBlocking { anyone.download(known, file) } }
        assertFalse(file.exists())
        // GitHub has nothing to say about older files.
        server.enqueue(json("gone"))
        anyone.download(asset, file)
        assertEquals("gone", file.readText())
        file.delete()
        Unit
    }

    @Test
    fun saysUntilWhenItHasToWait() {
        server.enqueue(MockResponse().setResponseCode(403).setHeader("X-RateLimit-Remaining", "0").setHeader("X-RateLimit-Reset", "1798135000"))
        assertEquals(Instant.ofEpochSecond(1798135000), assertThrows(RateLimitException::class.java) { runBlocking { anyone.repos("octocat") } }.until)
        server.enqueue(MockResponse().setResponseCode(403).setHeader("X-RateLimit-Remaining", "59"))
        assertEquals(GitHubException::class.java, assertThrows(GitHubException::class.java) { runBlocking { anyone.repos("octocat") } }.javaClass)
    }
}
