package io.github.l0gic0l.artifacts.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.l0gic0l.artifacts.data.InstallerChoice
import io.github.l0gic0l.artifacts.install.Installer
import io.github.l0gic0l.artifacts.ui.settings.SettingPage
import io.github.l0gic0l.artifacts.ui.settings.settingGroup

/** What opens a downloaded APK, and the files kept from earlier downloads. */
@Composable
internal fun installPage(s: UiState, vm: MainViewModel): SettingPage {
    val context = LocalContext.current
    val hasAppManager = remember { Installer.isAppManagerInstalled(context) }
    val switch = rememberNewsSwitch(vm::setNews)
    val note = when (s.installer) {
        InstallerChoice.APP_MANAGER -> if (hasAppManager) "Hands the APK to App Manager" else "App Manager is not installed, so Android's picker opens instead"
        InstallerChoice.SYSTEM -> "Needs “Install unknown apps” allowed for this app"
        InstallerChoice.ASK -> "Android's app picker opens for each APK"
    }
    return SettingPage(
        "install", "Updates and installing", "Being told of updates, and what opens an APK", Icons.Rounded.InstallMobile, 158f,
        groups = listOf(
            settingGroup {
                toggle("Tell me about updates", "Looks once a day and shows a notification", Icons.Rounded.Notifications, s.news, words = "notification daily", set = switch)
                toggle("Update while charging", "Installs updates by itself on Wi-Fi while nobody uses the phone. Only for apps that Artifacts has installed or updated before", Icons.Rounded.BatteryChargingFull, s.quiet, words = "automatic auto install night", set = vm::setQuiet)
            },
            settingGroup {
                pick("Install with", note, Icons.Rounded.InstallMobile, listOf("App Manager", "System", "Ask"), s.installer.ordinal) { vm.setInstaller(InstallerChoice.entries[it]) }
                action("Clear downloaded files", "Removes the APKs kept from earlier downloads", Icons.Rounded.DeleteSweep, vm::clearDownloads)
            },
        ),
    )
}

/** Whose apps are listed, and the token that shows more of them. */
internal fun accountPage(s: UiState, vm: MainViewModel, onOwner: () -> Unit) = SettingPage(
    "account", "GitHub", if (s.signedIn) "Signed in as ${s.user ?: "…"}" else "Apps by ${s.owner}", Icons.Rounded.AccountCircle, 68f,
    groups = listOf(
        settingGroup {
            if (s.signedIn) {
                toggle("Only with artifacts", "Hides repositories that have nothing to download under Builds", Icons.Rounded.FilterAlt, s.hideEmpty, set = vm::setHideEmpty)
                action("Sign out", "Removes the stored token, and lists the public apps by ${s.owner}", Icons.AutoMirrored.Rounded.Logout, vm::signOut)
            } else {
                action("Account", "Lists the apps that ${s.owner} has released", Icons.Rounded.AccountCircle, onOwner)
                action("Sign in with a token", "Adds private repositories and test builds", Icons.Rounded.Key) { vm.signIn(true) }
            }
        },
    ),
)

/** Asks for the GitHub name whose apps to list. */
@Composable
internal fun OwnerDialog(owner: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(owner) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Whose apps?") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("GitHub name") }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onSave(name); onDismiss() }, enabled = name.isNotBlank()) { Text("Show apps") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
