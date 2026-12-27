package io.github.l0gic0l.artifacts.watch

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pairs with a real Wear OS, connects and installs an app, as the phone does. It runs on the watch itself, because two
 * emulators cannot reach each other. scripts/watch-test.sh prepares the emulator and brings the app to install.
 */
@RunWith(AndroidJUnit4::class)
@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
class WatchInstallTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    /** Asks the service behind Android's own page Wireless debugging. Only the shell may reach it, not an app. */
    private fun ask(name: String, arguments: String = "") {
        val code = Class.forName("android.debug.IAdbManager\$Stub").getDeclaredField("TRANSACTION_$name").apply { isAccessible = true }.getInt(null)
        val answer = shell("service call adb $code $arguments").decodeToString().trim()
        Log.i("WatchTest", "$name: $answer")
        // An answer begins with 0, unless the service has thrown something.
        check(Regex("""Parcel\(\s*00000000""") in answer) { "$name: $answer" }
    }

    /** Opens pairing, as "Pair new device" does, and returns the port and the code it shows. */
    private fun startPairing(): Pair<Int, String> {
        val said = LinkedBlockingQueue<Intent>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) { said += intent }
        }
        context.registerReceiver(receiver, IntentFilter("com.android.server.adb.WIRELESS_DEBUG_PAIRING_RESULT"), Context.RECEIVER_EXPORTED)
        ask("enablePairingByPairingCode")
        var port = 0
        var code: String? = null
        while (port == 0 || code == null) {
            val intent = said.poll(20, TimeUnit.SECONDS) ?: error("Android opened no pairing: port $port, code $code")
            Log.i("WatchTest", "pairing: ${intent.extras?.keySet()?.joinToString { "$it=${intent.extras?.get(it)}" }}")
            intent.getStringExtra("pairing_code")?.let { code = it }
            intent.getIntExtra("adb_port", 0).takeIf { it > 0 }?.let { port = it }
        }
        return port to code!!
    }

    @Test
    fun pairsConnectsAndInstalls() = runBlocking {
        val bssid = InstrumentationRegistry.getArguments().getString("bssid")!!
        instrumentation.uiAutomation.adoptShellPermissionIdentity()
        ask("allowWirelessDebugging", "i32 1 s16 $bssid")
        val watch = Watch(LibAdb(context))
        val finder = WatchFinder(context, own = true)

        val (port, code) = startPairing()
        val pairing = withTimeout(30_000) { finder.pairing().first() }
        assertEquals(port, pairing.port)
        assertNotNull("A wrong code is refused", runCatching { watch.pair(pairing, if (code == "000000") "000001" else "000000") }.exceptionOrNull())

        // A wrong code closes the pairing, as it does on the watch.
        ask("disablePairing")
        val (secondPort, secondCode) = startPairing()
        watch.pair(Address(pairing.host, secondPort), secondCode)

        val at = withTimeout(30_000) { finder.ready().first() }
        val name = watch.connect(at)
        assertTrue(watch.connected)

        val apk = File(context.cacheDir, "radar.apk").apply { writeBytes(shell("cat /data/local/tmp/radar.apk")) }
        assertTrue("${apk.length()}", apk.length() > 1_000_000)
        assertFalse(RADAR in watch.apps().versions)
        var sent = 0L
        val start = System.currentTimeMillis()
        assertNull(watch.install(apk) { sent = it })
        val took = System.currentTimeMillis() - start
        assertEquals(apk.length(), sent)
        assertEquals(3L, watch.apps().versions[RADAR])
        assertNull("Again, as an update", watch.install(apk))

        val broken = File(context.cacheDir, "broken.apk").apply { writeBytes(ByteArray(500_000)) }
        assertNotNull(watch.install(broken))
        assertTrue("It survives a refusal", watch.connected)
        assertNull(watch.uninstall(RADAR))
        assertFalse(RADAR in watch.apps().versions)
        watch.close()

        // The next day the watch still trusts the phone, from the stored key.
        val again = Watch(LibAdb(context))
        assertEquals(name, again.connect(at))
        again.close()
        Log.i("WatchTest", "RESULT paired with $name and installed ${apk.length()} bytes in $took ms")
        Unit
    }

    private companion object {
        const val RADAR = "io.github.l0gic0l.materialradar.wear"
    }
}
