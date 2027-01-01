package io.github.l0gic0l.artifacts.ui

import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.l0gic0l.artifacts.install.AppRow
import io.github.l0gic0l.artifacts.install.whatIsNew
import io.github.l0gic0l.artifacts.ui.components.AppBadge
import io.github.l0gic0l.artifacts.ui.components.EmptyNote
import io.github.l0gic0l.artifacts.ui.components.QrCode
import io.github.l0gic0l.artifacts.ui.components.WavyProgress
import io.github.l0gic0l.artifacts.ui.expressive.Badge
import io.github.l0gic0l.artifacts.ui.expressive.SectionTitle
import io.github.l0gic0l.artifacts.ui.expressive.ShapeBadge
import io.github.l0gic0l.artifacts.ui.expressive.Stack
import io.github.l0gic0l.artifacts.ui.expressive.arriving
import io.github.l0gic0l.artifacts.ui.expressive.pressedStackShape
import io.github.l0gic0l.artifacts.ui.theme.corner
import io.github.l0gic0l.artifacts.watch.Address

/** The released apps for the phone, and unless they stand [beside] these, the updates, the watch and the apps for it. */
internal fun LazyListScope.apps(s: UiState, vm: MainViewModel, beside: Boolean) {
    val searching = s.query.isNotBlank()
    val looking = s.updates.apps.isEmpty() && (s.loadingRepos || s.updates.checking)
    if (looking) {
        item(key = "looking") { EmptyNote(AppIcons.InstallMobile, "Finding apps", if (s.signedIn) null else "Looking up what ${s.owner} has released", Modifier.animateItem(), busy = true) }
    } else if (!searching && !beside) {
        updates(s, vm)
    }
    val (watch, phone) = s.visibleApps.partition { it.watch }
    rows(phone, s, vm)
    if (s.visibleApps.isEmpty() && !looking && s.reposError == null) {
        item(key = "none") {
            if (searching) {
                EmptyNote(Icons.Default.Search, "No app of that name", null, Modifier.animateItem())
            } else {
                EmptyNote(AppIcons.InstallMobile, "No released apps", if (s.signedIn) null else "${s.owner} has not released an app yet. Settings, GitHub lists those of someone else.", Modifier.animateItem())
            }
        }
    }
    if (!beside) watch(watch, s, vm)
}

/** What stands beside the apps where there is room for two panes: the updates, the watch and the apps for it. */
@Composable
internal fun AppsAside(s: UiState, vm: MainViewModel) {
    Surface(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            updates(s, vm)
            watch(s.visibleApps.filter { it.watch }, s, vm)
        }
    }
}

private fun LazyListScope.updates(s: UiState, vm: MainViewModel) {
    if (s.repos.isEmpty()) return
    item(key = "updates") {
        UpdatesCard(s.updates, vm::updateAll, vm::replace, vm::stopUpdating, Modifier.animateItem().arriving(0).padding(bottom = 10.dp))
    }
    // Of no use before there is an app that could get an update.
    if (s.offerNews && s.updates.apps.any { it.installed != null }) {
        item(key = "news") { NewsOffer(vm::setNews, Modifier.animateItem().arriving(1).padding(bottom = 10.dp)) }
    }
}

private fun LazyListScope.watch(apps: List<AppRow>, s: UiState, vm: MainViewModel) {
    if (s.query.isBlank()) {
        item(key = "watch title") { SectionTitle("Watch", Modifier.padding(top = 14.dp, bottom = 6.dp)) }
        item(key = "watch") { WatchCard(s.watch, vm, Modifier.animateItem().arriving(1).padding(bottom = 10.dp)) }
    }
    rows(apps, s, vm)
}

private fun LazyListScope.rows(apps: List<AppRow>, s: UiState, vm: MainViewModel) =
    itemsIndexed(apps, key = { _, app -> app.key }) { i, app ->
        val running = s.updates.running
        AppCard(app, i, apps.size, busy = running != null, installing = running != null && running.label == app.pending?.label, onInstall = { app.pending?.let(vm::installApp) }, onOpen = { vm.openApp(app) }, Modifier.animateItem().arriving(i + 1))
    }

/** What the button of an app does. */
private enum class AppAction { NONE, INSTALL, UPDATE, INSTALLING, OPEN }

private fun actionFor(app: AppRow, installing: Boolean, context: Context): AppAction {
    val pending = app.pending
    return when {
        installing -> AppAction.INSTALLING
        pending?.otherKey == true -> AppAction.NONE // The card with the updates explains it.
        pending != null -> if (pending.from == null) AppAction.INSTALL else AppAction.UPDATE
        !app.watch && app.installed != null && app.packageName != context.packageName -> AppAction.OPEN
        else -> AppAction.NONE
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppCard(app: AppRow, index: Int, total: Int, busy: Boolean, installing: Boolean, onInstall: () -> Unit, onOpen: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onOpen, interactionSource = interaction, shape = pressedStackShape(index, total, pressed), color = scheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppBadge(app, active = installing || pressed)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status(app), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (app.installed == null && !app.repo.description.isNullOrBlank()) {
                    Text(app.repo.description, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(12.dp))
            val action = actionFor(app, installing, context)
            val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
            val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            AnimatedContent(action, transitionSpec = { (scaleIn(spring, 0.7f) + fadeIn(fade)) togetherWith (scaleOut(spring, 0.7f) + fadeOut(fade)) }, contentAlignment = Alignment.Center, label = "action") { shown ->
                when (shown) {
                    AppAction.NONE -> Unit
                    AppAction.INSTALLING -> LoadingIndicator()
                    AppAction.INSTALL -> Button(onClick = onInstall, enabled = !busy) { Text("Install") }
                    AppAction.UPDATE -> Button(onClick = onInstall, enabled = !busy) { Text("Update") }
                    AppAction.OPEN -> FilledTonalButton(onClick = { open(context, app.packageName) }) { Text("Open") }
                }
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

/** What is new in an app's latest release, with the button of its row. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSheet(app: AppRow, busy: Boolean, installing: Boolean, onInstall: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val scheme = MaterialTheme.colorScheme
    val release = app.release
    val news = remember(release) { whatIsNew(release?.body) }
    val link = app.link
    var sharing by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppBadge(app, active = installing)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(status(app), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                if (link != null) {
                    FilledTonalIconToggleButton(sharing, onCheckedChange = { sharing = it }) { Icon(if (sharing) Icons.Default.Close else Icons.Default.Share, if (sharing) "Stop sharing" else "Share") }
                }
            }
            if (sharing && link != null) ShareCard(app, link, Modifier.weight(1f, fill = false)) else Surface(Modifier.fillMaxWidth().weight(1f, fill = false), shape = corner(24.dp), color = scheme.surfaceContainerHighest) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("New in ${app.version}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (news.isEmpty()) Text("The release does not say.", style = MaterialTheme.typography.bodyMedium)
                    news.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    val facts = listOfNotNull(release?.publishedAt?.let { "Released ${relative(it)}" }, app.pending?.let { Formatter.formatShortFileSize(context, it.asset.size) })
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    if (app.asset?.sha256 != null) Text("Downloads are compared with the fingerprint GitHub keeps of this file.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val main = Modifier.weight(1f)
                when (actionFor(app, installing, context)) {
                    AppAction.INSTALL -> Button(onClick = onInstall, enabled = !busy, modifier = main) { Text("Install") }
                    AppAction.UPDATE -> Button(onClick = onInstall, enabled = !busy, modifier = main) { Text("Update") }
                    AppAction.OPEN -> FilledTonalButton(onClick = { onClose(); open(context, app.packageName) }, modifier = main) { Text("Open") }
                    AppAction.NONE, AppAction.INSTALLING -> Spacer(main)
                }
                TextButton(onClick = { runCatching { links.openUri(release?.page ?: "https://github.com/${app.repo.fullName}") } }) { Text("See on GitHub") }
            }
        }
    }
}

/** Hands an app on: a code for a phone close by, and its link for one far away. */
@Composable
private fun ShareCard(app: AppRow, link: String, modifier: Modifier) {
    val context = LocalContext.current
    Surface(modifier.fillMaxWidth(), shape = corner(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            QrCode(link, "QR code to download ${app.label}", Modifier.size(248.dp))
            Text("Scan this with the camera of another Android phone to download ${app.label} ${app.version}. It asks there whether the browser may install apps.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            FilledTonalButton(onClick = { send(context, app, link) }, modifier = Modifier.fillMaxWidth()) { Text("Send a link") }
        }
    }
}

private fun send(context: Context, app: AppRow, link: String) {
    val text = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, app.label).putExtra(Intent.EXTRA_TEXT, "${app.label} ${app.version} for Android: $link")
    runCatching { context.startActivity(Intent.createChooser(text, "Send ${app.label}")) }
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
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                watch.searching -> WavyProgress(null)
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

private val PAIR_STEPS = listOf(
    "On the watch, open Settings, System, About, Versions, and tap Build number seven times. Some watches have About right in Settings.",
    "Go back until you see Developer options and open it. Turn on ADB debugging, then Wireless debugging, and allow it for this Wi-Fi.",
    "Under Wireless debugging, tap Pair new device, leave the code on show, and type it here.",
)

/** Walks through pairing. Most Wi-Fi networks let the phone find the watch; [Address]es typed in by hand are for the others. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
                    Stack(PAIR_STEPS.withIndex().toList()) { (i, step), shape ->
                        Surface(shape = shape, color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth().arriving(i)) {
                            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(Modifier.size(36.dp).background(scheme.primaryContainer, MaterialShapes.Cookie9Sided.toShape()), contentAlignment = Alignment.Center) {
                                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                                }
                                Text(step, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            }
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
                if (pairing.busy) WavyProgress(null)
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
