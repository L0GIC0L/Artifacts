package io.github.l0gic0l.artifacts.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

enum class InstallerChoice(val label: String) {
    APP_MANAGER("App Manager"),
    SYSTEM("System installer"),
    ASK("Ask every time"),
}

data class Settings(
    /** Blank when not signed in. */
    val token: String,
    /** Whose public apps are listed when not signed in. */
    val owner: String,
    val installer: InstallerChoice,
    val hideEmpty: Boolean,
    /** The model of the paired watch, if there is one. */
    val watch: String? = null,
    /** Looks for updates once a day, and tells of them. */
    val news: Boolean = false,
    /** Whether to do that has been asked. */
    val newsAsked: Boolean = false,
    /** Installs updates by itself while the phone charges on Wi-Fi. */
    val quiet: Boolean = false,
)

/** The apps that come with this one, so that it works without any setup. */
const val DEFAULT_OWNER = "L0GIC0L"

private val Context.dataStore by preferencesDataStore("settings")

/** Stored in app-private storage; backups are disabled in the manifest. */
class SettingsStore(private val context: Context) {
    private val tokenKey = stringPreferencesKey("token")
    private val ownerKey = stringPreferencesKey("owner")
    private val installerKey = stringPreferencesKey("installer")
    private val hideEmptyKey = booleanPreferencesKey("hide_empty")
    private val watchKey = stringPreferencesKey("watch")
    private val newsKey = booleanPreferencesKey("news")
    private val quietKey = booleanPreferencesKey("quiet_updates")
    private val toldKey = stringSetPreferencesKey("told")

    suspend fun load(): Settings {
        val p = context.dataStore.data.first()
        return Settings(
            token = p[tokenKey].orEmpty(),
            owner = p[ownerKey] ?: DEFAULT_OWNER,
            installer = runCatching { InstallerChoice.valueOf(p[installerKey].orEmpty()) }
                .getOrDefault(InstallerChoice.APP_MANAGER),
            hideEmpty = p[hideEmptyKey] ?: true,
            watch = p[watchKey],
            news = p[newsKey] ?: false,
            newsAsked = p[newsKey] != null,
            quiet = p[quietKey] ?: false,
        )
    }

    suspend fun setToken(value: String) = context.dataStore.edit { it[tokenKey] = value }
    suspend fun setOwner(value: String) = context.dataStore.edit { it[ownerKey] = value }
    suspend fun setInstaller(value: InstallerChoice) = context.dataStore.edit { it[installerKey] = value.name }
    suspend fun setHideEmpty(value: Boolean) = context.dataStore.edit { it[hideEmptyKey] = value }
    suspend fun setNews(value: Boolean) = context.dataStore.edit { it[newsKey] = value }
    suspend fun setQuiet(value: Boolean) = context.dataStore.edit { it[quietKey] = value }

    /** The updates that a notification has told of, so that each is told once. */
    suspend fun told(): Set<String> = context.dataStore.data.first()[toldKey].orEmpty()
    suspend fun setTold(value: Set<String>) = context.dataStore.edit { it[toldKey] = value }
    suspend fun setWatch(value: String) = context.dataStore.edit { it[watchKey] = value }
}
