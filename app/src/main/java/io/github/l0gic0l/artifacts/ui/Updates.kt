package io.github.l0gic0l.artifacts.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.l0gic0l.artifacts.install.AppRow
import io.github.l0gic0l.artifacts.install.AppUpdate
import io.github.l0gic0l.artifacts.ui.components.WavyProgress
import io.github.l0gic0l.artifacts.ui.expressive.Badge
import io.github.l0gic0l.artifacts.ui.expressive.ShapeBadge
import io.github.l0gic0l.artifacts.ui.theme.corner
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull

/** The released apps, and the run that installs or updates them. */
data class Updates(
    val checking: Boolean = false,
    val apps: List<AppRow> = emptyList(),
    val running: Running? = null,
    /** What kept an app from being installed, by its name. */
    val problems: Map<String, String> = emptyMap(),
    /** How many repositories the token may not read the releases of. */
    val unreadable: Int = 0,
    /** Until then GitHub answers no more questions, so newer releases may be missing. */
    val limitedUntil: Instant? = null,
) {
    /** The installed apps with a newer release. */
    val available: List<AppUpdate> = apps.mapNotNull { it.pending }.filter { it.from != null }

    /** What Update all installs. The others wait for a yes to lose their data. */
    val ready: List<AppUpdate> get() = available.filterNot { it.otherKey }
    val blocked: List<AppUpdate> get() = available.filter { it.otherKey }

    /** [fraction] of the download, or of what is sent to the watch, or null while Android installs. */
    data class Running(val label: String, val index: Int, val count: Int, val fraction: Float?, val sending: Boolean = false) {
        val step get() = if (fraction == null || fraction >= 1f && sending) "installing" else if (sending) "sending to the watch" else "downloading"
    }
}

@Composable
internal fun UpdatesCard(updates: Updates, onUpdateAll: () -> Unit, onReplace: (AppUpdate) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val running = updates.running
    val count = updates.ready.size
    val blocked = updates.blocked.size
    var replacing by remember { mutableStateOf<AppUpdate?>(null) }
    val pending = running != null || count + blocked > 0
    // This app is always there. Someone who has none of the others yet has nothing that could be up to date.
    val own = LocalContext.current.packageName
    val newcomer = updates.apps.isNotEmpty() && updates.apps.none { it.installed != null && (it.watch || it.packageName != own) }
    Surface(shape = corner(24.dp), color = if (pending) scheme.secondaryContainer else scheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    if (pending || updates.checking || newcomer) AppIcons.InstallMobile else Icons.Default.Check, Badge.PUFFY,
                    if (pending) scheme.primary else scheme.primaryContainer, if (pending) scheme.onPrimary else scheme.onPrimaryContainer,
                    active = running != null || updates.checking,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            running != null -> "Installing ${running.label}"
                            count == 1 -> "1 update"
                            count > 1 -> "$count updates"
                            blocked == 1 -> "1 app to replace"
                            blocked > 1 -> "$blocked apps to replace"
                            updates.checking -> "Checking for updates"
                            newcomer -> "Pick an app to install"
                            else -> "Your apps are up to date"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        when {
                            running != null -> "${running.index} of ${running.count} · ${running.step}"
                            count + blocked > 0 -> updates.ready.ifEmpty { updates.blocked }.joinToString { "${it.label} ${it.to}" }
                            newcomer -> "Android may ask you to allow it the first time. Updates show up here later"
                            else -> "Compares installed apps with their latest releases"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (running != null) IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Stop updating") }
            }
            if (running != null) {
                WavyProgress(running.fraction.takeIf { running.step != "installing" })
            }
            updates.limitedUntil?.let {
                Text("Checked too often for now. Newer releases may be missing until ${clock(it)}.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (updates.unreadable > 0) {
                Text(
                    "${if (updates.unreadable == 1) "1 private repository" else "${updates.unreadable} private repositories"} could not be checked. The token needs Contents: Read for that.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
            updates.problems.forEach { (label, problem) ->
                Text("$label: $problem", style = MaterialTheme.typography.bodySmall, color = scheme.error)
            }
            if (running == null && updates.ready.isNotEmpty()) {
                Button(onClick = onUpdateAll, modifier = Modifier.fillMaxWidth()) {
                    Icon(AppIcons.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Update all")
                }
            }
            if (running == null) {
                updates.blocked.forEach { update ->
                    val self = !update.watch && update.packageName == LocalContext.current.packageName
                    Text(
                        "${update.label} ${update.from.orEmpty()}".trim() + " is signed with another key, as test builds are, so it cannot be updated to ${update.to}." +
                            if (self) " Uninstall it and install the release from its page on GitHub." else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    // This app cannot go on once it is uninstalled.
                    if (!self) {
                        OutlinedButton(onClick = { replacing = update }, modifier = Modifier.fillMaxWidth()) { Text("Uninstall and install release") }
                    }
                }
            }
        }
    }
    replacing?.let { update ->
        AlertDialog(
            onDismissRequest = { replacing = null },
            icon = { Icon(Icons.Default.Warning, null) },
            title = { Text("Delete ${update.label}'s data?") },
            text = {
                Text(
                    "Uninstalling ${update.label} deletes everything it has stored on ${if (update.watch) "the watch" else "this phone"}. That cannot be undone. " +
                        "Then ${update.to} is installed, and later releases update it as usual." + if (update.watch) "" else " Android asks you to confirm both steps.",
                )
            },
            confirmButton = {
                TextButton(onClick = { replacing = null; onReplace(update) }) { Text("Delete and install", color = scheme.error) }
            },
            dismissButton = { TextButton(onClick = { replacing = null }) { Text("Cancel") } },
        )
    }
}

/** Turns the daily look for updates on or off. To turn it on, Android may first have to ask whether the app may show notifications. */
@Composable
internal fun rememberNewsSwitch(set: (Boolean) -> Unit): (Boolean) -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        // After two refusals Android no longer asks, and answers no at once.
        if (allowed) set(true) else Toast.makeText(context, "Allow notifications for Artifacts in Android's settings first", Toast.LENGTH_LONG).show()
    }
    return { on ->
        val blocked = Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (on && blocked) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else set(on)
    }
}

/** Asks once whether to tell of updates. Settings has the same switch. */
@Composable
internal fun NewsOffer(set: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val switch = rememberNewsSwitch(set)
    Surface(shape = corner(24.dp), color = scheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(Icons.Default.Notifications, Badge.COOKIE, scheme.primaryContainer, scheme.onPrimaryContainer)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Hear about updates?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Looks once a day and shows a notification. Nothing is installed without you", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = { switch(false) }) { Text("No thanks") }
                FilledTonalButton(onClick = { switch(true) }) { Text("Turn on") }
            }
        }
    }
}

/** Opens Android's question about an update once the app is in front, since Android ignores that from the background. */
@Composable
internal fun ConfirmUpdates(confirm: StateFlow<Intent?>, onShown: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(confirm, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            confirm.filterNotNull().collect {
                onShown()
                context.startActivity(it)
            }
        }
    }
}
