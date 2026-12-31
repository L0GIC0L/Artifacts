package io.github.l0gic0l.artifacts.install

import io.github.l0gic0l.artifacts.data.ApkId
import io.github.l0gic0l.artifacts.data.Release
import io.github.l0gic0l.artifacts.data.ReleaseAsset
import io.github.l0gic0l.artifacts.data.Repo

/** One APK of a repository's latest release. */
data class ReleasedApk(val repo: Repo, val tag: String, val asset: ReleaseAsset, val id: ApkId, val release: Release? = null)

/** A released app, and what is known of it on the phone or, for an app made for watches, on the watch. */
data class AppRow(
    val repo: Repo,
    val packageName: String,
    val label: String,
    val watch: Boolean,
    val version: String,
    /** The name of the installed version, where Android tells. */
    val installed: String?,
    /** What installs or updates it, or null if there is nothing to do. */
    val pending: AppUpdate?,
    /** The latest release, for what is new in it. */
    val release: Release? = null,
    /** The file of that release for this device. */
    val asset: ReleaseAsset? = null,
) {
    /** Where anyone can download it, for sharing. A private repository opens to its owner alone, and a watch cannot use a link. */
    val link get() = asset?.publicUrl?.takeIf { !repo.isPrivate && !watch }

    /** One app can be there twice, for the phone and for the watch. */
    val key get() = "$packageName $watch"
}

/** What is installed on a device: see [Updater] for the phone and [WatchApps] for the watch. */
interface Device {
    /** The processors whose code it runs, best first. */
    val abis: List<String>
    fun installed(packageName: String): Installed?
}

data class Installed(val versionCode: Long, val versionName: String?, val label: String?, val certificates: Set<String>?)

/** What the watch said it has. [otherKey] holds the apps it refused to update, because their copy has another signature. */
data class WatchApps(override val abis: List<String>, val versions: Map<String, Long>, val otherKey: Set<String> = emptySet()) : Device {
    override fun installed(packageName: String) = versions[packageName]?.let { Installed(it, null, null, if (packageName in otherKey) emptySet() else null) }
}

/**
 * What to call an app that is not installed: the name of its file before the version, as "larder-1.1.1.apk" in the
 * repository Photogram, or that of the repository if they only differ in how they are written.
 */
internal fun appName(repo: String, file: String): String {
    fun letters(s: String) = s.filter { it.isLetterOrDigit() }.lowercase()
    val stem = file.substringBeforeLast('.').split(Regex("[-_ ]v?(?=\\d)"), limit = 2).first().removeSuffix("-wear")
    val name = if (stem.none { it.isLetter() } || letters(stem) == letters(repo) || stem.startsWith("app")) repo else stem
    val words = name.split('-', '_', ' ').filter { it.isNotEmpty() }
    // "material-radar" has no capitals of its own, "FEundation" has.
    return words.joinToString(" ") { if (name == name.lowercase()) it.replaceFirstChar(Char::uppercase) else it }
}

/**
 * Every app among [apks], each once, with what [phone] and [watch] have of it. Without a watch at hand, its apps are
 * listed with nothing to do.
 */
fun catalog(apks: List<ReleasedApk>, phone: Device, watch: Device?): List<AppRow> =
    apks.groupBy { it.id.packageName to it.id.watch }.mapNotNull { (key, builds) ->
        val (packageName, forWatch) = key
        val device = if (forWatch) watch else phone
        // Two repositories could release the same app; the newer release counts.
        val newest = builds.maxOf { it.id.versionCode }
        val candidates = builds.filter { it.id.versionCode == newest }
        val best = if (device == null) candidates.first() else {
            val asset = apksFor(candidates.map { it.asset }, device.abis).firstOrNull() ?: return@mapNotNull null
            candidates.first { it.asset == asset }
        }
        val installed = device?.installed(packageName)
        val name = installed?.label ?: apks.filter { it.repo.id == best.repo.id && !it.id.watch }.firstNotNullOfOrNull { phone.installed(it.id.packageName)?.label } ?: appName(best.repo.name, (apks.firstOrNull { it.repo.id == best.repo.id && !it.id.watch } ?: best).asset.name)
        val version = best.tag.removePrefix("v").removePrefix("V")
        val pending = if (device == null || (installed != null && installed.versionCode >= newest)) null else AppUpdate(
            packageName, if (forWatch) "$name (watch)" else name, installed?.let { it.versionName ?: "" }, version, best.asset,
            otherKey = best.id.certificate != null && installed?.certificates?.contains(best.id.certificate) == false, watch = forWatch,
        )
        AppRow(best.repo, packageName, name, forWatch, version, installed?.let { it.versionName ?: "" }, pending, best.release, best.asset)
    }.sortedWith(compareBy({ it.watch }, { it.label.lowercase() }))
