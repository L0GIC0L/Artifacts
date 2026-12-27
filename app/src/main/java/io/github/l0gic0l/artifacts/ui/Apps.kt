package io.github.l0gic0l.artifacts.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.l0gic0l.artifacts.install.AppRow
import io.github.l0gic0l.artifacts.ui.expressive.Badge
import io.github.l0gic0l.artifacts.ui.expressive.SectionTitle
import io.github.l0gic0l.artifacts.ui.expressive.ShapeBadge
import io.github.l0gic0l.artifacts.ui.expressive.arriving
import io.github.l0gic0l.artifacts.ui.expressive.stackShape
import io.github.l0gic0l.artifacts.ui.theme.corner
import io.github.l0gic0l.artifacts.watch.Address

/** The released apps: those for the phone, then the watch and those for it. */
internal fun LazyListScope.apps(s: UiState, vm: MainViewModel) {
    val searching = s.query.isNotBlank()
    if (s.repos.isNotEmpty() && !searching) {
        item(key = "updates") { UpdatesCard(s.updates, vm::updateAll, vm::replace, vm::stopUpdating, Modifier.animateItem().padding(bottom = 10.dp)) }
    }
    val (watch, phone) = s.visibleApps.partition { it.watch }
    rows(phone, s, vm)
    if (!searching) {
        item(key = "watch title") { SectionTitle("Watch", Modifier.padding(top = 14.dp, bottom = 6.dp)) }
        item(key = "watch") { WatchCard(s.watch, vm, Modifier.animateItem().padding(bottom = 10.dp)) }
    }
    rows(watch, s, vm)
    if (s.visibleApps.isEmpty() && !s.loadingRepos && !s.updates.checking && s.reposError == null) {
        item(key = "none") {
            Text(if (searching) "No app of that name." else "No released apps.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun LazyListScope.rows(apps: List<AppRow>, s: UiState, vm: MainViewModel) =
    itemsIndexed(apps, key = { _, app -> "${app.packageName} ${app.watch}" }) { i, app ->
        AppCard(app, i, apps.size, busy = s.updates.running != null, onInstall = { app.pending?.let(vm::installApp) }, Modifier.animateItem().arriving(i))
    }

@Composable
private fun AppCard(app: AppRow, index: Int, total: Int, busy: Boolean, onInstall: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val pending = app.pending
    Surface(shape = stackShape(index, total), color = scheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(if (app.watch) Icons.Rounded.Watch else Icons.Rounded.Android, Badge.COOKIE, scheme.primaryContainer, scheme.onPrimaryContainer)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status(app), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (app.installed == null && !app.repo.description.isNullOrBlank()) {
                    Text(app.repo.description, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(12.dp))
            when {
                pending?.otherKey == true -> Unit // The card on top explains it.
                pending != null -> Button(onClick = onInstall, enabled = !busy) { Text(if (pending.from == null) "Install" else "Update") }
                !app.watch && app.packageName != context.packageName -> FilledTonalButton(onClick = { open(context, app.packageName) }) { Text("Open") }
            }
        }
    }
}

private fun status(app: AppRow): String = when {
    app.pending?.otherKey == true -> "${app.version} · installed with another key"
    app.pending?.from != null -> if (app.installed.isNullOrEmpty()) "${app.version} is out" else "${app.installed} → ${app.version}"
    app.pending != null -> app.version
    app.installed != null -> "${app.installed.ifEmpty { app.version }} · up to date"
    else -> "${app.version} · connect the watch to install"
}

private fun open(context: Context, packageName: String) {
    context.packageManager.getLaunchIntentForPackage(packageName)?.let { runCatching { context.startActivity(it) } }
}

// --- Watch ---------------------------------------------------------------------------

@Composable
private fun WatchCard(watch: WatchState, vm: MainViewModel, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val connected = watch.apps != null
    Surface(shape = corner(24.dp), color = if (connected) scheme.secondaryContainer else scheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    Icons.Rounded.Watch, Badge.PUFFY, if (connected) scheme.primary else scheme.primaryContainer, if (connected) scheme.onPrimary else scheme.onPrimaryContainer,
                    active = watch.searching,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            watch.searching -> "Looking for ${watch.name ?: "the watch"}"
                            connected -> "${watch.name} is connected"
                            watch.name != null -> "${watch.name} is not connected"
                            else -> "Install apps on your watch"
                        },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        when {
                            connected -> "Turn Wireless debugging off on the watch when you are done, to save its battery"
                            watch.name != null -> "Turn on Wireless debugging in the watch's Developer options, then connect"
                            else -> "Over Wi-Fi, for watches with Wear OS. Takes a minute the first time"
                        },
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            }
            watch.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
            when {
                watch.searching -> LinearProgressIndicator(Modifier.fillMaxWidth())
                connected -> Unit
                watch.name == null -> Button(onClick = vm::startPairing, modifier = Modifier.fillMaxWidth()) { Text("Set up watch") }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.connectWatch() }, modifier = Modifier.weight(1f)) { Text("Connect") }
                    TextButton(onClick = vm::startPairing) { Text("Pair again") }
                }
            }
        }
    }
}

/** Walks through pairing. Most Wi-Fi networks let the phone find the watch; [Address]es typed in by hand are for the others. */
@Composable
internal fun PairScreen(pairing: WatchState.Pairing, onPair: (String, Address?) -> Unit, onConnect: (Address) -> Unit, onClose: () -> Unit) {
    val links = LocalUriHandler.current
    val scheme = MaterialTheme.colorScheme
    var code by rememberSaveable { mutableStateOf("") }
    var byHand by rememberSaveable { mutableStateOf(false) }
    // Before and after pairing the watch has different addresses.
    var typed by rememberSaveable(pairing.paired) { mutableStateOf("") }
    val address = Address.parse(typed)
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().imePadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ShapeBadge(Icons.Rounded.Watch, Badge.PUFFY, scheme.primaryContainer, scheme.onPrimaryContainer, size = 80.dp, active = pairing.busy)
                Text(if (pairing.paired) "Connect the watch" else "Set up the watch", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (!pairing.paired) {
                    listOf(
                        "On the watch, open Settings, System, About, Versions, and tap Build number seven times. Some watches have About right in Settings.",
                        "Go back until you see Developer options and open it. Turn on ADB debugging, then Wireless debugging, and allow it for this Wi-Fi.",
                        "Under Wireless debugging, tap Pair new device, leave the code on show, and type it here.",
                    ).forEachIndexed { i, step ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${i + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = scheme.primary)
                            Text(step, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    OutlinedTextField(
                        code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("Six-digit code") }, singleLine = true, enabled = !pairing.busy,
                        supportingText = {
                            Text(if (pairing.address == null) "Looking for the watch. It has to be in the same Wi-Fi as this phone." else "Found the watch at ${pairing.address.host}.")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
                    )
                } else if (pairing.problem != null) {
                    Text("The code was right, but the watch was not found after that. Type the address that it shows on the page Wireless debugging.", style = MaterialTheme.typography.bodyMedium)
                }
                if (if (pairing.paired) pairing.problem != null else byHand) {
                    OutlinedTextField(
                        typed, { typed = it }, label = { Text("Address on the watch") }, placeholder = { Text("192.168.1.20:37123") }, singleLine = true, enabled = !pairing.busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (pairing.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                pairing.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onClose) { Text("Cancel") }
                    if (pairing.paired) {
                        Button(onClick = { address?.let(onConnect) }, enabled = !pairing.busy && address != null) { Text("Connect") }
                    } else {
                        val at = if (byHand) address else pairing.address
                        Button(onClick = { at?.let { onPair(code, it) } }, enabled = !pairing.busy && code.length == 6 && at != null) { Text("Pair") }
                    }
                }
                if (!pairing.paired) {
                    Row {
                        TextButton(onClick = { byHand = !byHand }) { Text(if (byHand) "Find the watch for me" else "Type its address instead") }
                        TextButton(onClick = { runCatching { links.openUri(HELP) } }) { Text("Help") }
                    }
                }
            }
        }
    }
}

private const val HELP = "https://developer.android.com/training/wearables/get-started/debug-wifi"
