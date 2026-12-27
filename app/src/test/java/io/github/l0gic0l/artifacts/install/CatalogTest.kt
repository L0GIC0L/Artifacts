package io.github.l0gic0l.artifacts.install

import io.github.l0gic0l.artifacts.data.ApkId
import io.github.l0gic0l.artifacts.data.Owner
import io.github.l0gic0l.artifacts.data.ReleaseAsset
import io.github.l0gic0l.artifacts.data.Repo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private class Fake(override val abis: List<String>, private vararg val apps: Pair<String, Installed>) : Device {
        override fun installed(packageName: String) = apps.toMap()[packageName]
    }

    private val radar = Repo(1, "material-radar", "octocat/material-radar", Owner("octocat"))
    private var nextId = 0L

    private fun apk(name: String, packageName: String, code: Long = 3, watch: Boolean = false, repo: Repo = radar) =
        ReleasedApk(repo, "v1.2.0", ReleaseAsset(++nextId, name, 1, "https://example.invalid"), ApkId(packageName, code, "key", watch))

    private val phone = Fake(listOf("arm64-v8a"))
    private val both = listOf(apk("material-radar-1.2.0.apk", "radar"), apk("material-radar-wear-1.2.0.1.apk", "radar.wear", watch = true))

    @Test
    fun appsForTheWatchWaitForIt() {
        val (app, wear) = catalog(both, phone, null)
        assertEquals("Material Radar" to null, app.pending?.label to app.pending?.from)
        assertEquals("Material Radar", wear.label)
        assertTrue(wear.watch)
        assertNull(wear.pending)
    }

    @Test
    fun theWatchIsComparedByItself() {
        fun wear(vararg on: Pair<String, Long>, otherKey: Set<String> = emptySet()) = catalog(both, phone, WatchApps(listOf("armeabi-v7a"), on.toMap(), otherKey)).last()
        assertEquals("Material Radar (watch)", wear().pending?.label)
        assertNull(wear().installed)
        assertEquals("", wear("radar.wear" to 2).pending?.from)
        assertNull(wear("radar.wear" to 3).pending)
        assertEquals(false, wear("radar.wear" to 2).pending?.otherKey)
        assertEquals(true, wear("radar.wear" to 2, otherKey = setOf("radar.wear")).pending?.otherKey)
    }

    /** Google wants both to have the same name, so it does not tell them apart. */
    @Test
    fun oneNameCanBeOnBoth() {
        val same = listOf(apk("a-1.0.apk", "a"), apk("a-wear-1.0.apk", "a", watch = true))
        assertEquals(listOf(false, true), catalog(same, Fake(listOf("arm64-v8a"), "a" to Installed(3, "1.0", "A", null)), WatchApps(listOf("arm64-v8a"), emptyMap())).map { it.pending != null })
    }

    @Test
    fun takesTheBuildForTheProcessor() {
        val slicer = Repo(2, "AndSlice", "octocat/AndSlice", Owner("octocat"))
        val builds = listOf("x86_64", "universal", "arm64-v8a").map { apk("andslice-0.2.0-$it.apk", "slice", repo = slicer) }
        assertEquals("andslice-0.2.0-arm64-v8a.apk", catalog(builds, phone, null).single().pending?.asset?.name)
        assertTrue(catalog(builds.take(1), phone, null).isEmpty())
    }

    @Test
    fun namesAppsAsPeopleKnowThem() {
        assertEquals("Larder", appName("Photogram", "larder-1.1.1.apk"))
        assertEquals("Classy Calc", appName("Classy_Calc", "classy-calc-1.1.0.apk"))
        assertEquals("NPP Tracker", appName("NPP-Tracker", "npp-tracker-1.1.apk"))
        assertEquals("FEundation", appName("FEundation", "feundation-1.0.0.apk"))
        assertEquals("Squall", appName("material-radar", "squall-wear-1.3.0.apk"))
        assertEquals("AndSlice", appName("AndSlice", "andslice-0.2.0-arm64-v8a.apk"))
        assertEquals("Notes", appName("notes", "app-release.apk"))
    }
}
