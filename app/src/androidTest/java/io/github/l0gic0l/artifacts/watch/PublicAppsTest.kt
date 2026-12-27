package io.github.l0gic0l.artifacts.watch

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.l0gic0l.artifacts.data.DEFAULT_OWNER
import io.github.l0gic0l.artifacts.data.GitHubApi
import io.github.l0gic0l.artifacts.data.RateLimitException
import io.github.l0gic0l.artifacts.install.ReleasedApk
import io.github.l0gic0l.artifacts.install.Updater
import io.github.l0gic0l.artifacts.install.WatchApps
import io.github.l0gic0l.artifacts.install.apksFor
import io.github.l0gic0l.artifacts.install.catalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Test
import org.junit.runner.RunWith

/** Lists the real apps as someone without a token sees them. Machines of GitHub share an address, whose questions may be used up. */
@RunWith(AndroidJUnit4::class)
class PublicAppsTest {
    @Test
    fun listsTheReleasedApps() = runBlocking {
        val api = GitHubApi()
        val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        val apks = try {
            api.repos(DEFAULT_OWNER).flatMap { repo ->
                val release = api.latestRelease(repo.fullName)
                apksFor(release?.assets.orEmpty(), abis).map { ReleasedApk(repo, release!!.tag, it, api.apkId(it)) }
            }
        } catch (e: RateLimitException) {
            Log.i("WatchTest", "RESULT GitHub answers no more questions, so the public apps were not read")
            assumeNoException(e)
            return@runBlocking
        }
        val apps = catalog(apks, Updater(InstrumentationRegistry.getInstrumentation().targetContext), WatchApps(abis, emptyMap()))
        Log.i("WatchTest", "RESULT without a token: ${apps.joinToString { "${it.label} ${it.version}${if (it.watch) " (watch)" else ""}" }}")
        assertTrue("${apps.size}", apps.size >= 10)
        assertTrue(apps.any { it.watch })
    }
}
