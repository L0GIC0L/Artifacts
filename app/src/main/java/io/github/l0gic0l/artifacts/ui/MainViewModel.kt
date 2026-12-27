package io.github.l0gic0l.artifacts.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.l0gic0l.artifacts.data.ApkId
import io.github.l0gic0l.artifacts.data.Artifact
import io.github.l0gic0l.artifacts.data.GitHubApi
import io.github.l0gic0l.artifacts.data.GitHubException
import io.github.l0gic0l.artifacts.data.InstallerChoice
import io.github.l0gic0l.artifacts.data.LookStore
import io.github.l0gic0l.artifacts.data.DEFAULT_OWNER
import io.github.l0gic0l.artifacts.data.RateLimitException
import io.github.l0gic0l.artifacts.data.Release
import io.github.l0gic0l.artifacts.data.ReleaseCache
import io.github.l0gic0l.artifacts.data.Repo
import io.github.l0gic0l.artifacts.data.SettingsStore
import io.github.l0gic0l.artifacts.data.UiPrefs
import io.github.l0gic0l.artifacts.data.readApkId
import io.github.l0gic0l.artifacts.install.AppRow
import io.github.l0gic0l.artifacts.install.AppUpdate
import io.github.l0gic0l.artifacts.install.Installer
import io.github.l0gic0l.artifacts.install.ReleasedApk
import io.github.l0gic0l.artifacts.install.Updater
import io.github.l0gic0l.artifacts.install.WatchApps
import io.github.l0gic0l.artifacts.install.apksFor
import io.github.l0gic0l.artifacts.install.catalog
import io.github.l0gic0l.artifacts.watch.Address
import io.github.l0gic0l.artifacts.watch.LibAdb
import io.github.l0gic0l.artifacts.watch.Watch
import io.github.l0gic0l.artifacts.watch.WatchFinder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface DownloadState {
    data class Progress(val read: Long, val total: Long) : DownloadState
    data class Ready(val files: List<File>) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/** What the first screen lists: released apps, or the repositories with what their Actions have built. */
enum class Tab(val label: String) { APPS("Apps"), BUILDS("Builds") }

data class WatchState(
    /** The model of the paired watch, or null before the first one. */
    val name: String? = null,
    val searching: Boolean = false,
    /** What is on the watch, or null while it is not connected. */
    val apps: WatchApps? = null,
    val problem: String? = null,
    /** Set while the dialog for pairing is open. */
    val pairing: Pairing? = null,
) {
    data class Pairing(
        /** Where a watch shows its code, once it is found. */
        val address: Address? = null,
        val busy: Boolean = false,
        val problem: String? = null,
        /** The code was right, but the watch was not found after that. */
        val paired: Boolean = false,
    )
}

data class UiState(
    val loadingSettings: Boolean = true,
    val token: String = "",
    /** Whose public apps are listed when not signed in. */
    val owner: String = DEFAULT_OWNER,
    /** The screen that asks for a token is open. */
    val signingIn: Boolean = false,
    val validating: Boolean = false,
    val tokenError: String? = null,
    val user: String? = null,
    val installer: InstallerChoice = InstallerChoice.APP_MANAGER,
    val hideEmpty: Boolean = true,
    val repos: List<Repo> = emptyList(),
    val counts: Map<Long, Int> = emptyMap(),
    val loadingRepos: Boolean = false,
    val reposError: String? = null,
    val query: String = "",
    val selected: Repo? = null,
    val artifacts: List<Artifact> = emptyList(),
    val loadingArtifacts: Boolean = false,
    val artifactsError: String? = null,
    val downloads: Map<Long, DownloadState> = emptyMap(),
    val updates: Updates = Updates(),
    val tab: Tab = Tab.APPS,
    val watch: WatchState = WatchState(),
) {
    val signedIn: Boolean get() = token.isNotBlank()
    /** GitHub gives builds only to those who are signed in. */
    val shownTab: Tab get() = if (signedIn) tab else Tab.APPS
    val visibleRepos: List<Repo>
        get() = repos.filter { r ->
            (query.isBlank() || r.fullName.contains(query.trim(), ignoreCase = true)) &&
                (!hideEmpty || (counts[r.id] ?: 0) > 0)
        }
    val visibleApps: List<AppRow>
        get() = updates.apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) || it.repo.fullName.contains(query.trim(), ignoreCase = true) }
    val scanning: Boolean get() = repos.isNotEmpty() && counts.size < repos.size
}

/** Without being [online] it asks nobody for anything, for tests that show made-up apps. */
class MainViewModel @JvmOverloads constructor(private val app: Application, private val online: Boolean = true) : AndroidViewModel(app) {
    private val finder by lazy { WatchFinder(app) }
    private val watch = Watch(LibAdb(app))
    private var watchJob: Job? = null
    private var pairingJob: Job? = null

    /** The APKs of all latest releases. */
    private var released: List<ReleasedApk> = emptyList()
    private var known = ReleaseCache()
    private val knownFile get() = File(app.filesDir, "releases.json")

    private val store = SettingsStore(app)
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private val lookStore = LookStore(app.getSharedPreferences("look", Context.MODE_PRIVATE))
    private val _look = MutableStateFlow(lookStore.load())

    /** The look and motion chosen in Settings. */
    val look = _look.asStateFlow()

    fun changeLook(change: UiPrefs.() -> UiPrefs) = lookStore.save(_look.updateAndGet { it.change() })

    private var api = GitHubApi()
    private var reposJob: Job? = null
    private var artifactsJob: Job? = null
    private var updatesJob: Job? = null
    private val updater = Updater(app)
    private val _confirm = MutableStateFlow<Intent?>(null)

    /** Android's question about an update that waits to be shown. */
    val confirm = _confirm.asStateFlow()
    private val downloadJobs = mutableMapOf<Long, Job>()
    private val cacheRoot get() = File(app.cacheDir, "artifacts")

    init {
        viewModelScope.launch {
            val s = store.load()
            _state.update {
                it.copy(loadingSettings = false, token = s.token, owner = s.owner, installer = s.installer, hideEmpty = s.hideEmpty, watch = WatchState(name = s.watch))
            }
            api = GitHubApi(s.token)
            known = withContext(Dispatchers.IO) { ReleaseCache.load(knownFile) }
            loadRepos()
            if (s.watch != null && online) connectWatch(quietly = true)
        }
    }

    // --- Account -----------------------------------------------------------

    fun saveToken(raw: String) {
        val token = raw.trim()
        if (token.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(validating = true, tokenError = null) }
            try {
                val candidate = GitHubApi(token)
                val user = candidate.me()
                store.setToken(token)
                api = candidate
                _state.update { it.copy(validating = false, signingIn = false, token = token, user = user.login) }
                loadRepos()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(validating = false, tokenError = e.friendly()) }
            }
        }
    }

    fun signIn(open: Boolean) = _state.update { it.copy(signingIn = open, tokenError = null) }

    /** Lists the public apps of [name] from now on. */
    fun setOwner(name: String) {
        val owner = name.trim().removePrefix("@")
        // What GitHub allows in a name; anything else would change the address that is asked.
        if (!owner.matches(Regex("[A-Za-z0-9-]{1,39}")) || owner == _state.value.owner) return
        forget()
        viewModelScope.launch { store.setOwner(owner) }
        _state.update { it.copy(owner = owner) }
        loadRepos()
    }

    fun signOut() {
        forget()
        api = GitHubApi()
        viewModelScope.launch { store.setToken("") }
        _state.update { it.copy(token = "") }
        loadRepos()
    }

    /** Stops all that is going on and empties the lists. */
    private fun forget() {
        reposJob?.cancel()
        artifactsJob?.cancel()
        updatesJob?.cancel()
        _confirm.value = null
        released = emptyList()
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        _state.update { UiState(loadingSettings = false, token = it.token, owner = it.owner, installer = it.installer, hideEmpty = it.hideEmpty, watch = it.watch) }
    }

    // --- Settings ------------------------------------------------------------

    fun setInstaller(choice: InstallerChoice) {
        _state.update { it.copy(installer = choice) }
        viewModelScope.launch { store.setInstaller(choice) }
    }

    fun setHideEmpty(value: Boolean) {
        _state.update { it.copy(hideEmpty = value) }
        viewModelScope.launch { store.setHideEmpty(value) }
    }

    fun setTab(value: Tab) = _state.update { it.copy(tab = value) }

    fun setQuery(value: String) = _state.update { it.copy(query = value) }

    fun clearDownloads() {
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        viewModelScope.launch(Dispatchers.IO) { cacheRoot.deleteRecursively() }
        _state.update { it.copy(downloads = emptyMap()) }
    }

    // --- Repos -----------------------------------------------------------------

    fun loadRepos() {
        if (!online) return
        val api = api
        reposJob?.cancel()
        val signedIn = _state.value.signedIn
        val owner = if (signedIn) "" else _state.value.owner
        reposJob = viewModelScope.launch {
            _state.update { it.copy(loadingRepos = true, reposError = null) }
            try {
                if (signedIn && _state.value.user == null) {
                    runCatching { api.me() }.onSuccess { u -> _state.update { it.copy(user = u.login) } }
                }
                if (known.owner != owner) known = ReleaseCache(owner)
                val repos = try {
                    api.repos(owner)
                } catch (e: RateLimitException) {
                    known.repos.ifEmpty { throw e }
                }
                known = known.copy(repos = repos)
                _state.update { it.copy(repos = repos, counts = emptyMap(), loadingRepos = false) }
                checkUpdates(repos)

                if (!signedIn) return@launch
                // Count artifacts per repo so empty repos can be hidden.
                val gate = Semaphore(8)
                coroutineScope {
                    repos.forEach { repo ->
                        launch {
                            val count = gate.withPermit {
                                try {
                                    api.artifacts(repo.fullName, perPage = 1).totalCount
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    0 // Actions disabled or no access.
                                }
                            }
                            _state.update { it.copy(counts = it.counts + (repo.id to count)) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingRepos = false, reposError = e.friendly()) }
            }
        }
    }

    // --- Updates -----------------------------------------------------------------

    /** Reads which apps the repos have released, and compares them with what is installed. */
    private fun checkUpdates(repos: List<Repo>) {
        val api = api
        if (_state.value.updates.running != null) return
        updatesJob?.cancel()
        updatesJob = viewModelScope.launch {
            setUpdates { it.copy(checking = true, problems = emptyMap()) }
            val gate = Semaphore(8)
            val unreadable = AtomicInteger()
            val limit = AtomicReference<Instant>()
            val found = coroutineScope {
                repos.map { repo -> async { gate.withPermit { releasedIn(api, repo, limit::set) ?: emptyList<ReleasedApk>().also { unreadable.incrementAndGet() } } } }.awaitAll()
            }
            released = found.flatten()
            refreshApps()
            setUpdates { it.copy(checking = false, unreadable = unreadable.get(), limitedUntil = limit.get()) }
            val cache = known
            withContext(Dispatchers.IO) { ReleaseCache.save(knownFile, cache) }
        }
    }

    /** The APKs of the latest release, or null if the token may not read it. */
    private suspend fun releasedIn(api: GitHubApi, repo: Repo, limited: (Instant) -> Unit): List<ReleasedApk>? = try {
        val release = latestRelease(api, repo, limited)
        // Watches with the newest phones still run 32-bit code, which those phones no longer do.
        apksFor(release?.assets.orEmpty(), updater.abis + WATCH_ABIS).mapNotNull { asset ->
            try {
                val id = known.apks[asset.id] ?: api.apkId(asset).also { known = known.copy(apks = known.apks + (asset.id to it)) }
                ReleasedApk(repo, release!!.tag, asset, id)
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
    private suspend fun latestRelease(api: GitHubApi, repo: Repo, limited: (Instant) -> Unit): Release? {
        val now = System.currentTimeMillis()
        // With a token there are questions enough to always ask.
        if (!_state.value.signedIn) known.of(repo, now)?.let { return it.release }
        return try {
            api.latestRelease(repo.fullName).also { known = known.copy(latest = known.latest + (repo.id to ReleaseCache.Latest(repo.pushedAt, it, now))) }
        } catch (e: RateLimitException) {
            limited(e.until)
            known.latest[repo.id]?.release
        }
    }

    /** Compares the releases with the phone and the watch again, as after an install. */
    private suspend fun refreshApps() {
        val apps = withContext(Dispatchers.Default) { catalog(released, updater, _state.value.watch.apps) }
        setUpdates { it.copy(apps = apps) }
    }

    /** Apps may have come or gone while another app was in front. */
    fun resumed() {
        if (released.isEmpty() || _state.value.updates.running != null) return
        viewModelScope.launch { refreshApps() }
    }

    /** Installs one app that is not there yet, or updates it. */
    fun installApp(update: AppUpdate) = update(listOf(update))

    // This app comes last, because Android closes it to update it.
    fun updateAll() = update(_state.value.updates.ready.sortedBy { !it.watch && it.packageName == app.packageName })

    /** Uninstalls the copy with another key, and its data, and installs the release. */
    fun replace(update: AppUpdate) = update(listOf(update))

    private fun update(all: List<AppUpdate>) {
        val api = api
        if (_state.value.updates.running != null || all.isEmpty()) return
        updatesJob?.cancel()
        updatesJob = viewModelScope.launch {
            val dir = File(app.cacheDir, "updates")
            setUpdates { it.copy(checking = false, problems = emptyMap()) }
            try {
                all.forEachIndexed { i, update ->
                    val step = Updates.Running(update.label, i + 1, all.size, 0f)
                    setUpdates { it.copy(running = step) }
                    var uninstalled = false
                    val problem = try {
                        val apk = withContext(Dispatchers.IO) {
                            dir.deleteRecursively()
                            dir.mkdirs()
                            File(dir, "${update.asset.id}.apk")
                        }
                        var lastReported = 0L
                        api.download(api.fileUrl(update.asset), apk, GitHubApi.FILE) { read, _ ->
                            if (read - lastReported >= 256 * 1024) {
                                lastReported = read
                                setUpdates { it.copy(running = step.copy(fraction = read.toFloat() / update.asset.size)) }
                            }
                        }
                        setUpdates { it.copy(running = step.copy(fraction = null)) }
                        // Only now, so that a failed download costs nothing.
                        val kept = when {
                            !update.otherKey -> null
                            update.watch -> watch.uninstall(update.packageName)
                            else -> updater.uninstall(update.packageName) { _confirm.value = it }
                        }
                        uninstalled = update.otherKey && kept == null
                        kept ?: if (update.watch) {
                            watch.install(apk) { sent -> setUpdates { it.copy(running = step.copy(fraction = sent.toFloat() / apk.length(), sending = true)) } }
                        } else {
                            updater.install(apk, update.packageName) { _confirm.value = it }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.friendly()
                    }
                    if (update.watch) readWatch(update.packageName.takeIf { problem == Watch.OTHER_KEY })
                    refreshApps()
                    if (problem != null) {
                        setUpdates { it.copy(problems = it.problems + (update.label to if (uninstalled) "$problem. The old copy is uninstalled; install the release from the list below." else problem)) }
                    }
                }
            } finally {
                _confirm.value = null
                if (all.any { it.watch } && !watch.connected) setWatch { it.copy(apps = null) }
                setUpdates { it.copy(running = null) }
                dir.deleteRecursively()
            }
        }
    }

    fun stopUpdating() {
        updatesJob?.cancel()
    }

    fun confirmShown() {
        _confirm.value = null
    }

    private fun setUpdates(change: (Updates) -> Updates) = _state.update { it.copy(updates = change(it.updates)) }

    // --- Watch ---------------------------------------------------------------------

    /** Looks for the paired watch in the Wi-Fi. When the app does that by itself, [quietly], not finding it is no problem. */
    fun connectWatch(quietly: Boolean = false) {
        if (_state.value.watch.searching || _state.value.updates.running != null) return
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            setWatch { it.copy(searching = true, problem = null) }
            try {
                val problem = reachWatch()
                if (problem != null && !quietly) setWatch { it.copy(problem = problem) }
            } finally {
                setWatch { it.copy(searching = false) }
            }
        }
    }

    /** Connects to the first watch that trusts this phone, at [address] or wherever one is found. Returns what went wrong, or null. */
    private suspend fun reachWatch(address: Address? = null): String? {
        var refused: String? = null
        suspend fun reaches(at: Address): Boolean = try {
            val name = watch.connect(at)
            store.setWatch(name)
            setWatch { it.copy(name = name) }
            readWatch()
            refreshApps()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            refused = e.message
            false
        }
        val reached = if (address != null) reaches(address) else withTimeoutOrNull(SEARCH_MS) { finder.ready().firstOrNull { reaches(it) } } != null
        return if (reached) null else refused ?: "No watch found. Turn on Wireless debugging on it, in the same Wi-Fi as this phone."
    }

    /** Asks the watch what it has. [otherKey] is an app that it just refused to update. */
    private suspend fun readWatch(otherKey: String? = null) {
        val before = _state.value.watch.apps?.otherKey.orEmpty()
        val apps = try {
            watch.apps()
        } catch (e: IOException) {
            null
        }
        setWatch { it.copy(apps = apps?.copy(otherKey = (before + listOfNotNull(otherKey)).filter { p -> p in apps.versions }.toSet())) }
    }

    /** Opens the dialog for pairing, and looks for a watch that shows a code. */
    fun startPairing() {
        watchJob?.cancel()
        pairingJob?.cancel()
        setWatch { it.copy(pairing = WatchState.Pairing(), problem = null) }
        pairingJob = viewModelScope.launch {
            finder.pairing().collect { found -> setPairing { it.copy(address = found) } }
        }
    }

    fun stopPairing() {
        pairingJob?.cancel()
        setWatch { it.copy(pairing = null) }
    }

    /** Pairs with the [code] on the watch, then connects. [address] is for a Wi-Fi in which devices cannot find each other. */
    fun pairWatch(code: String, address: Address? = null) {
        val at = address ?: _state.value.watch.pairing?.address ?: return
        pairingJob?.cancel()
        pairingJob = viewModelScope.launch {
            setPairing { it.copy(address = at, busy = true, problem = null) }
            try {
                watch.pair(at, code)
            } catch (e: IOException) {
                setPairing { it.copy(busy = false, problem = "Pairing failed. Check the code: the watch makes a new one each time, and it must stay on show.") }
                // The watch may show a new code at another port.
                finder.pairing().collect { found -> setPairing { it.copy(address = found) } }
                return@launch
            }
            finishPairing(null)
        }
    }

    /** Connects to the watch at the [address] that it shows under Wireless debugging. */
    fun connectWatchAt(address: Address) {
        pairingJob?.cancel()
        pairingJob = viewModelScope.launch { finishPairing(address) }
    }

    private suspend fun finishPairing(address: Address?) {
        setPairing { it.copy(busy = true, paired = true, problem = null) }
        val problem = reachWatch(address)
        if (problem == null) setWatch { it.copy(pairing = null) } else setPairing { it.copy(busy = false, problem = problem) }
    }

    private fun setPairing(change: (WatchState.Pairing) -> WatchState.Pairing) = setWatch { it.copy(pairing = it.pairing?.let(change)) }

    private fun setWatch(change: (WatchState) -> WatchState) = _state.update { it.copy(watch = change(it.watch)) }

    override fun onCleared() = watch.close()

    // --- Artifacts -------------------------------------------------------------------

    fun select(repo: Repo?) {
        artifactsJob?.cancel()
        _state.update { it.copy(selected = repo, artifacts = emptyList(), artifactsError = null) }
        if (repo != null) loadArtifacts()
    }

    fun loadArtifacts() {
        val api = api
        val repo = _state.value.selected ?: return
        artifactsJob?.cancel()
        artifactsJob = viewModelScope.launch {
            _state.update { it.copy(loadingArtifacts = true, artifactsError = null) }
            try {
                val list = api.artifacts(repo.fullName).artifacts
                // Re-attach files from earlier downloads.
                val cached = withContext(Dispatchers.IO) {
                    list.associate { a -> a.id to Installer.cached(File(cacheRoot, a.id.toString())) }
                        .filterValues { it.isNotEmpty() }
                }
                _state.update { s ->
                    val downloads = s.downloads.toMutableMap()
                    cached.forEach { (id, files) ->
                        if (downloads[id] !is DownloadState.Progress) downloads[id] = DownloadState.Ready(files)
                    }
                    s.copy(artifacts = list, loadingArtifacts = false, downloads = downloads)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingArtifacts = false, artifactsError = e.friendly()) }
            }
        }
    }

    // --- Download & install ------------------------------------------------------

    fun download(artifact: Artifact) {
        val api = api
        if (downloadJobs[artifact.id]?.isActive == true) return
        downloadJobs[artifact.id] = viewModelScope.launch {
            setDownload(artifact.id, DownloadState.Progress(0, artifact.sizeInBytes))
            try {
                val dir = File(cacheRoot, artifact.id.toString())
                val files = withContext(Dispatchers.IO) {
                    dir.deleteRecursively()
                    dir.mkdirs()
                    val zip = File(dir, "artifact.zip.part")
                    var lastReported = 0L
                    api.download(artifact.downloadUrl, zip) { read, total ->
                        if (read - lastReported >= 256 * 1024 || read == total) {
                            lastReported = read
                            val size = if (total > 0) total else artifact.sizeInBytes
                            setDownload(artifact.id, DownloadState.Progress(read, size))
                        }
                    }
                    Installer.extract(zip, dir).also { zip.delete() }
                }
                if (files.isEmpty()) {
                    setDownload(artifact.id, DownloadState.Failed("No APK found in this artifact"))
                } else {
                    setDownload(artifact.id, DownloadState.Ready(files))
                    if (files.size == 1) install(files.first())
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(downloads = it.downloads - artifact.id) }
                throw e
            } catch (e: Exception) {
                setDownload(artifact.id, DownloadState.Failed(e.friendly()))
            }
        }
    }

    fun cancelDownload(id: Long) {
        downloadJobs.remove(id)?.cancel()
        _state.update { it.copy(downloads = it.downloads - id) }
    }

    fun install(file: File) {
        viewModelScope.launch {
            val forWatch = withContext(Dispatchers.IO) { runCatching { fileId(file).watch }.getOrDefault(false) }
            val message = when {
                !forWatch -> Installer.install(app, file, _state.value.installer)
                !watch.connected -> "${file.name} is for a watch. Connect yours under Apps first."
                else -> {
                    Toast.makeText(app, "Installing on the watch", Toast.LENGTH_SHORT).show()
                    val problem = try {
                        watch.install(file)
                    } catch (e: IOException) {
                        e.friendly()
                    }
                    readWatch()
                    refreshApps()
                    problem ?: "Installed on the watch"
                }
            }
            if (message != null) Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    private suspend fun fileId(apk: File): ApkId = RandomAccessFile(apk, "r").use { file ->
        readApkId(file.length()) { from, until ->
            file.seek(from)
            ByteArray((until - from).toInt()).also(file::readFully)
        }
    }

    private fun setDownload(id: Long, value: DownloadState) =
        _state.update { it.copy(downloads = it.downloads + (id to value)) }
}

/** The time of day here, as in 14:05. */
internal fun clock(at: Instant): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(at.atZone(ZoneId.systemDefault()))

private const val SEARCH_MS = 12_000L
private val WATCH_ABIS = listOf("arm64-v8a", "armeabi-v7a")

private fun Throwable.friendly(): String = when (this) {
    is RateLimitException -> "Checked too often for now. It works again at ${clock(until)}."
    is GitHubException -> when (code) {
        401 -> "GitHub rejected the token (401). Check it hasn't expired."
        403 -> "Access denied (403). The token needs Actions: read, or the rate limit was hit."
        404 -> "Not found (404). Check the account name, or whether the token covers this repository."
        410 -> "This artifact has expired (410)."
        else -> "GitHub error $code"
    }
    is UnknownHostException -> "No connection. Check the internet and try again."
    is IOException -> "Network error: ${message ?: javaClass.simpleName}"
    else -> message ?: javaClass.simpleName
}
