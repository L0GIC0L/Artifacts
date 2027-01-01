package io.github.l0gic0l.artifacts.install

import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.Manifest
import android.app.Application
import io.github.l0gic0l.artifacts.data.ApkId
import io.github.l0gic0l.artifacts.data.GitHubApi
import io.github.l0gic0l.artifacts.data.Owner
import io.github.l0gic0l.artifacts.data.ReleaseAsset
import io.github.l0gic0l.artifacts.data.ReleaseCache
import io.github.l0gic0l.artifacts.data.Repo
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NewsTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun update(name: String, to: String) = AppUpdate("com.example.$name", name, "1.0", to, ReleaseAsset(1, "$name.apk", 1, ""))

    @Test
    fun keepsWhatIsNewAndDropsHowToInstall() {
        assertEquals(
            listOf("Three things are new:", "• Notes can be\nsorted".replace('\n', ' '), "• A page of help", "Fixed: the clock was late."),
            whatIsNew("Three things\nare **new**:\n\n- Notes can be\n  sorted\n- A [page of help](https://example.invalid)\n\nFixed: the `clock` was late.\r\n\r\n**To install on a phone** (Android 12): download\n\nMore"),
        )
        assertEquals(listOf("What's new", "Faster"), whatIsNew("## What's new\nFaster"))
        assertEquals(emptyList<String>(), whatIsNew(null))
        assertEquals(emptyList<String>(), whatIsNew("**To install**: download it"))
    }

    @Test
    fun tellsOfEachUpdateOnce() {
        val notes = update("Notes", "1.1")
        assertTrue(UpdateCheck.isNews(listOf(notes), emptySet()))
        assertFalse(UpdateCheck.isNews(listOf(notes), setOf("com.example.Notes 1.1")))
        assertTrue(UpdateCheck.isNews(listOf(notes, update("Chess", "3")), setOf("com.example.Notes 1.1")))
        assertTrue(UpdateCheck.isNews(listOf(update("Notes", "1.2")), setOf("com.example.Notes 1.1")))
        assertFalse(UpdateCheck.isNews(emptyList(), emptySet()))
    }

    @Test
    fun theNotificationNamesTheApps() {
        assertFalse("not allowed yet", UpdateCheck.tell(app, listOf(update("Notes", "1.1"))))
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateCheck.tell(app, listOf(update("Notes", "1.1"))))
        fun shown() = shadowOf(manager).allNotifications.single().extras
        assertEquals("Notes 1.1 is out", shown().getCharSequence("android.title").toString())
        UpdateCheck.tell(app, listOf(update("Notes", "1.1"), update("Chess", "3")))
        assertEquals("2 updates", shown().getCharSequence("android.title").toString())
        assertEquals("Notes 1.1, Chess 3", shown().getCharSequence("android.text").toString())
        UpdateCheck.clear(app)
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }

    @Test
    fun looksOnceADayUntilTurnedOff() {
        val jobs = app.getSystemService(JobScheduler::class.java)
        UpdateCheck.schedule(app, true)
        val job = jobs.getPendingJob(1)
        assertNotNull(job)
        assertEquals(24 * 60 * 60 * 1000L, job!!.intervalMillis)
        assertTrue(job.isPersisted)
        UpdateCheck.schedule(app, false)
        assertNull(jobs.getPendingJob(1))
    }

    @Test
    fun installsByItselfOnlyWhileChargingOnWifiAndUnused() {
        val jobs = app.getSystemService(JobScheduler::class.java)
        UpdateCheck.scheduleQuiet(app, true)
        val job = jobs.getPendingJob(2)!!
        assertTrue(job.isRequireCharging)
        assertTrue(job.isRequireDeviceIdle)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, job.networkType)
        UpdateCheck.scheduleQuiet(app, false)
        assertNull(jobs.getPendingJob(2))
    }

    @Test
    fun onlyAppsThatNeedNoQuestionGoInByThemselves() {
        val self = update("Artifacts", "2")
        val notes = update("Notes", "1.1")
        val all = listOf(self, notes, notes.copy(packageName = "new", from = null), notes.copy(packageName = "key", otherKey = true), notes.copy(packageName = "watch", watch = true), notes.copy(packageName = "store"))
        assertEquals(listOf(notes, self), QuietUpdates.able(all, self.packageName) { it != "store" })
    }

    @Test
    fun aQuestionCallsTheInstallOff() = runBlocking {
        assertTrue(QuietUpdates.withoutQuestion { null })
        assertFalse(QuietUpdates.withoutQuestion { "Not enough free space" })
        assertFalse(QuietUpdates.withoutQuestion { asked -> asked(); awaitCancellation() })
    }

    @Test
    fun saysWhatWentInByItself() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateCheck.tellInstalled(app, listOf(update("Notes", "1.1"), update("Chess", "3"))))
        val shown = shadowOf(manager).allNotifications.single().extras
        assertEquals("Updated 2 apps", shown.getCharSequence("android.title").toString())
        assertEquals("Notes 1.1, Chess 3", shown.getCharSequence("android.text").toString())
        UpdateCheck.clear(app)
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }

    /** What is known of a file is not read again, and what a release says goes along. */
    @Test
    fun readsReleasesAndRemembersThem() = runBlocking {
        val server = MockWebServer()
        val here = server.url("").toString().trimEnd('/')
        val repo = Repo(1, "notes", "octocat/notes", Owner("octocat"), pushedAt = "2026-12-31T00:00:00Z")
        val cache = ReleaseCache("octocat", apks = mapOf(7L to ApkId("com.example.notes", 5, "ab", watch = false)))
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "$here/octocat/notes/releases/tag/v1.1"))
        server.enqueue(MockResponse().setBody("""{"tag_name":"v1.1","body":"Faster","published_at":"2026-12-31T00:00:00Z","html_url":"$here/page","assets":[{"id":7,"name":"notes-1.1.apk","size":10,"url":"$here/7"}]}"""))
        val reader = ReleaseReader(GitHubApi("", here, here), cache, signedIn = false, abis = listOf("arm64-v8a"))
        val apk = reader.read(listOf(repo)).apks.single()
        assertEquals("Faster", apk.release?.body)
        assertEquals("Faster", reader.known.latest[1L]?.release?.body)
        // Nothing was pushed since, so nobody is asked.
        assertEquals("v1.1", reader.read(listOf(repo)).apks.single().tag)
        assertEquals(2, server.requestCount)
        server.shutdown()
    }
}
