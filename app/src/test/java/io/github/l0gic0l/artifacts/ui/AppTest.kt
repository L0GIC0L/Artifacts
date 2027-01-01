package io.github.l0gic0l.artifacts.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.graphics.drawable.shapes.RectShape
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import io.github.l0gic0l.artifacts.data.AccentColor
import io.github.l0gic0l.artifacts.data.Corners
import io.github.l0gic0l.artifacts.data.InstallerChoice
import io.github.l0gic0l.artifacts.data.PaletteStyle
import io.github.l0gic0l.artifacts.data.ThemeMode
import io.github.l0gic0l.artifacts.data.UiPrefs
import io.github.l0gic0l.artifacts.ui.adaptive.Fold
import io.github.l0gic0l.artifacts.watch.Address
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app on made-up repositories. With -Proborazzi.test.record=true it leaves pictures in src/test/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class AppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var model: MainViewModel

    private fun newModel() = MainViewModel(compose.activity.application, online = false)

    private fun open(prefs: UiPrefs = UiPrefs(theme = ThemeMode.LIGHT, dynamicColor = false), fold: Fold = Fold(), state: UiState? = sampleState) {
        model = newModel()
        model.changeLook { prefs }
        compose.setContent { App(model, fold) }
        // The stored settings come first, or they would replace the made-up state.
        compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); !model.state.value.loadingSettings }
        if (state != null) model.show(state)
        compose.waitForIdle()
    }

    /** Puts made-up apps on the phone, each with an icon of its own. */
    private fun install(vararg names: String) {
        val packages = compose.activity.packageManager
        names.forEachIndexed { i, name ->
            val app = "com.example.$name"
            shadowOf(packages).installPackage(PackageInfo().apply { packageName = app; applicationInfo = ApplicationInfo().apply { packageName = app } })
            val front = ShapeDrawable(if (i % 2 == 0) OvalShape() else RectShape()).apply { paint.color = Color.WHITE }
            shadowOf(packages).setApplicationIcon(app, AdaptiveIconDrawable(ColorDrawable(ICONS[i % ICONS.size]), InsetDrawable(front, 0.36f)))
        }
    }

    private fun go(text: String) {
        compose.onAllNodesWithText(text).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun settings() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun picture(name: String) = captureScreenRoboImage("src/test/screenshots/$name.png")

    private fun tour(name: String, prefs: UiPrefs) {
        open(prefs)
        picture("$name-list")
        model.show(sampleOpen)
        compose.waitForIdle()
        picture("$name-detail")
        model.show(sampleState)
        compose.waitForIdle()
        settings()
        picture("$name-settings")
        go("Look")
        picture("$name-look")
    }

    @Test fun light() = tour("light", UiPrefs(theme = ThemeMode.LIGHT, dynamicColor = false))

    @Test fun dark() = tour("dark", UiPrefs(theme = ThemeMode.DARK, dynamicColor = false))

    @Test fun another() = tour("another", UiPrefs(theme = ThemeMode.DARK, dynamicColor = false, pureBlack = true, accent = AccentColor.TEAL, palette = PaletteStyle.PLAYFUL, corners = Corners.SHARP))

    /** Someone who only wants the apps never has to know what a token is. */
    @Test
    fun withoutATokenItListsTheApps() {
        install("Chess", "Notes")
        open(state = sampleFamily)
        compose.onNodeWithText("Apps").assertIsDisplayed()
        compose.onNodeWithText("Builds").assertDoesNotExist()
        compose.onNodeWithText("1 update").assertIsDisplayed()
        compose.onNodeWithText("Install").assertIsDisplayed()
        compose.onNodeWithText("Open").assertIsDisplayed()
        compose.onNodeWithText("Update").assertIsDisplayed()
        picture("light-apps")
        compose.onNodeWithText("2.4 · connect the watch to install").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Set up watch").assertIsDisplayed()
        picture("light-apps-end")
    }

    @Test
    fun aTokenIsAskedForInSettings() {
        open(state = sampleFamily)
        settings()
        go("GitHub")
        picture("light-account")
        go("Sign in with a token")
        compose.onNodeWithText("Connect GitHub").assertIsDisplayed()
        picture("light-token")
        back()
        compose.onNodeWithText("Connect GitHub").assertDoesNotExist()
    }

    @Test
    fun anotherAccountCanBeListed() {
        open(state = sampleFamily)
        model.setOwner(" @hubot ")
        assertEquals("hubot", model.state.value.owner)
        assertTrue(model.state.value.updates.apps.isEmpty())
        model.setOwner("../orgs")
        assertEquals("hubot", model.state.value.owner)
    }

    @Test
    fun theAppsOfAWatchAreUpdatedWithTheOthers() {
        open(state = sampleWatch)
        assertEquals(listOf("Notes", "Weather (watch)"), model.state.value.updates.ready.map { it.label })
        compose.onNodeWithText("Pixel Watch 3 is connected").performScrollTo().assertIsDisplayed()
        picture("light-watch")
    }

    @Test
    fun pairingAsksForTheCodeAndThenForTheAddressIfItMust() {
        open(state = sampleFamily.copy(watch = WatchState(pairing = WatchState.Pairing())))
        compose.onNodeWithText("Pair").assertIsNotEnabled()
        compose.onNode(hasText("Six-digit code") and hasSetTextAction()).performTextInput("123456")
        compose.onNodeWithText("Pair").assertIsNotEnabled()
        model.show(sampleFamily.copy(watch = WatchState(pairing = WatchState.Pairing(Address("192.168.1.20", 37123)))))
        compose.waitForIdle()
        compose.onNodeWithText("Found the watch at 192.168.1.20.").assertIsDisplayed()
        compose.onNodeWithText("Pair").assertIsEnabled()
        picture("light-pair")
        model.show(sampleFamily.copy(watch = WatchState(pairing = WatchState.Pairing(paired = true, problem = "No watch found."))))
        compose.waitForIdle()
        compose.onNodeWithText("Connect").assertIsNotEnabled()
        compose.onNode(hasText("Address on the watch") and hasSetTextAction()).performTextInput("192.168.1.20:40001")
        compose.onNodeWithText("Connect").assertIsEnabled()
        picture("light-pair-address")
    }

    @Test
    fun aRepositoryOpensAndBackReturnsToTheList() {
        open()
        go("notes")
        assertEquals("notes", model.state.value.selected?.name)
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        back()
        assertNull(model.state.value.selected)
        compose.onNodeWithText("Repositories").assertIsDisplayed()
        compose.onNodeWithText("weather-app").assertIsDisplayed()
    }

    @Test
    fun updatesAreOfferedFollowedAndExplained() {
        open(state = sampleState.copy(tab = Tab.APPS))
        compose.onNodeWithText("Your apps are up to date").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertDoesNotExist()
        model.show(sampleUpdates)
        compose.waitForIdle()
        compose.onNodeWithText("2 updates").assertIsDisplayed()
        compose.onNodeWithText("Notes 1.1, Weather 2.4").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertIsDisplayed()
        picture("light-updates")
        val updates = sampleUpdates.updates
        model.show(sampleUpdates.copy(updates = updates.copy(running = Updates.Running("Weather", 2, 2, 0.4f))))
        compose.waitForIdle()
        compose.onNodeWithText("2 of 2 · downloading").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertDoesNotExist()
        picture("light-updating")
        model.show(sampleUpdates.copy(updates = updates.copy(apps = updates.apps.take(1), problems = mapOf("Notes" to "Not confirmed"))))
        compose.waitForIdle()
        compose.onNodeWithText("Notes: Not confirmed").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertIsDisplayed()
    }

    @Test
    fun aTestBuildIsReplacedOnlyAfterAWarning() {
        open()
        model.show(sampleBlocked)
        compose.waitForIdle()
        assertEquals(listOf("Notes"), model.state.value.updates.ready.map { it.label })
        compose.onNodeWithText("Update all").assertIsDisplayed()
        compose.onNodeWithText("1 update").assertIsDisplayed()
        picture("light-blocked")
        go("Uninstall and install release")
        compose.onNodeWithText("Delete Weather's data?").assertIsDisplayed()
        picture("light-replace")
        go("Cancel")
        model.show(sampleBlocked.copy(updates = Updates(apps = sampleBlocked.updates.apps.drop(1))))
        compose.waitForIdle()
        compose.onNodeWithText("1 app to replace").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertDoesNotExist()
        compose.onNodeWithText("Delete Weather's data?").assertDoesNotExist()
        assertNull(model.state.value.updates.running)
    }

    @Test
    fun anAppSaysWhatIsNewInIt() {
        install("Chess", "Notes")
        open(state = sampleFamily)
        go("Notes")
        compose.onNodeWithText("New in 1.1").assertIsDisplayed()
        compose.onNodeWithText("• Notes can be sorted by date or by name").assertIsDisplayed()
        compose.onNodeWithText("See on GitHub").assertIsDisplayed()
        picture("light-app")
        // The sheet is a window of its own, with its own way back.
        Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithText("New in 1.1").assertDoesNotExist()
        assertNull(model.state.value.openApp)
    }

    @Test
    fun anAppCanBeSharedByCodeAndByLink() {
        install("Chess", "Notes")
        open(state = sampleFamily)
        go("Notes")
        compose.onNodeWithContentDescription("Share").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("QR code to download Notes").assertIsDisplayed()
        compose.onNodeWithText("New in 1.1").assertDoesNotExist()
        picture("light-share")
        go("Send a link")
        @Suppress("DEPRECATION") val sent = shadowOf(compose.activity.application).nextStartedActivity.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals("Notes 1.1 for Android: https://example.invalid/Notes", sent.getStringExtra(android.content.Intent.EXTRA_TEXT))
    }

    @Test
    fun whatOthersCannotDownloadIsNotShared() {
        val notes = sampleFamily.updates.apps.first { it.label == "Notes" }
        assertEquals("https://example.invalid/Notes", notes.link)
        assertNull(notes.copy(repo = notes.repo.copy(isPrivate = true)).link)
        assertNull(notes.copy(watch = true).link)
    }

    /** The code says what it should, read by the library's own reader. */
    @Test
    fun theCodeLeadsToTheLink() {
        val link = "https://github.com/octocat/notes/releases/download/v1.1/notes-1.1.apk"
        val rows = io.github.l0gic0l.artifacts.ui.components.qrSquares(link)
        val matrix = com.google.zxing.common.BitMatrix(rows.size).apply { rows.forEachIndexed { y, row -> row.forEachIndexed { x, black -> if (black) set(x, y) } } }
        assertEquals(link, com.google.zxing.qrcode.decoder.Decoder().decode(matrix).text)
    }

    @Test
    fun updatesCanBeToldOf() {
        install("Chess", "Notes")
        open(state = sampleFamily.copy(offerNews = true))
        picture("light-news")
        go("No thanks")
        compose.onNodeWithText("Hear about updates?").assertDoesNotExist()
        assertFalse(model.state.value.news)
        shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        settings()
        go("Updates and installing")
        go("Tell me about updates")
        assertTrue(model.state.value.news)
        assertFalse(model.state.value.quiet)
        go("Update while charging")
        assertTrue(model.state.value.quiet)
        picture("light-settings-updates")
    }

    /** With room for two panes the apps lie beside what there is to do with them. */
    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun unfoldedTheAppsLieBesideTheUpdatesAndTheWatch() {
        install("Chess", "Notes")
        open(state = sampleFamily)
        val app = compose.onNodeWithText("Chess").fetchSemanticsNode().boundsInWindow
        for (text in listOf("Update all", "Set up watch")) {
            val beside = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            assertTrue("$text $beside", beside.left > app.right)
        }
        picture("unfolded-apps")
        model.show(sampleWatch)
        compose.waitForIdle()
        picture("unfolded-watch")
    }

    @Test
    fun theFirstVisitSaysWhatToDo() {
        open(state = sampleNew)
        compose.onNodeWithText("Pick an app to install").assertIsDisplayed()
        compose.onNodeWithText("Your apps are up to date").assertDoesNotExist()
        picture("light-first")
        model.show(sampleNew.copy(repos = emptyList(), updates = Updates(), loadingRepos = true))
        compose.waitForIdle()
        compose.onNodeWithText("Finding apps").assertIsDisplayed()
        picture("light-loading")
        model.show(sampleNew.copy(repos = emptyList(), updates = Updates()))
        compose.waitForIdle()
        compose.onNodeWithText("No released apps").assertIsDisplayed()
        picture("light-none")
    }

    @Test
    fun settingsChangeTheLookAndAreKept() {
        open()
        settings()
        go("Look")
        compose.onNodeWithText("Dark").performScrollTo().performClick()
        compose.onNodeWithText("Sharp").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ThemeMode.DARK, model.look.value.theme)
        assertEquals(Corners.SHARP, model.look.value.corners)
        // As after the app was closed.
        assertEquals(model.look.value, newModel().look.value)
    }

    @Test
    fun accentsWaitForDynamicColorToGoOff() {
        open(UiPrefs(theme = ThemeMode.LIGHT))
        settings()
        go("Look")
        compose.onNodeWithContentDescription("Teal").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Dynamic color").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Teal").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(AccentColor.TEAL, model.look.value.accent)
    }

    @Test
    fun theSearchFindsTheInstaller() {
        open()
        settings()
        go("Search settings")
        compose.onNode(hasSetTextAction()).performTextInput("install with")
        go("System")
        assertEquals(InstallerChoice.SYSTEM, model.state.value.installer)
        picture("light-search")
    }

    @Test
    fun signingOutLeavesThePublicApps() {
        open()
        settings()
        go("Updates and installing")
        picture("light-install")
        back()
        go("GitHub")
        go("Only with artifacts")
        assertFalse(model.state.value.hideEmpty)
        go("Sign out")
        assertFalse(model.state.value.signedIn)
        compose.onNodeWithText("Sign in with a token").assertIsDisplayed()
    }

    @Test
    fun resetKeepsTheAccount() {
        open()
        settings()
        go("About and reset")
        go("Reset settings")
        compose.onNodeWithText("Reset").performClick()
        compose.waitForIdle()
        assertEquals(UiPrefs(), model.look.value)
        assertEquals("octocat", model.state.value.user)
    }

    @Test
    fun backGoesThroughSettingsToTheList() {
        open()
        settings()
        go("Motion")
        picture("light-motion")
        back()
        compose.onNodeWithText("Search settings").assertIsDisplayed()
        back()
        compose.onNodeWithText("Repositories").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun theListAndTheRepositoryLieOnEitherSideOfTheHinge() {
        // 841 dp at two pixels each, with a hinge of 20 pixels.
        val hinge = Rect(831f, 0f, 851f, 1402f)
        open(fold = Fold(book = true, hinge = hinge), state = sampleOpen)
        val left = compose.onNodeWithText("notes").fetchSemanticsNode().boundsInWindow
        val right = compose.onNodeWithText("weather-apk").fetchSemanticsNode().boundsInWindow
        assertTrue("$left", left.right <= hinge.left)
        assertTrue("$right", right.left >= hinge.right)
        picture("open-list")
    }

    @Test
    @Config(qualifiers = "w701dp-h841dp-xhdpi")
    fun settingsKeepClearOfAHingeAcross() {
        val hinge = Rect(0f, 831f, 1402f, 851f)
        open(fold = Fold(tabletop = true, hinge = hinge))
        settings()
        go("Look")
        val rows = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().maxOf { it.boundsInWindow.top }
        assertTrue("$rows", rows >= hinge.bottom)
        picture("tabletop-look")
    }

    private companion object {
        val ICONS = listOf(0xFF7A4B2A.toInt(), 0xFF2A7A5B.toInt())
    }
}
