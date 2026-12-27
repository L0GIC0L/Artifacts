package io.github.l0gic0l.artifacts.watch

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WatchTest {
    private class Fake(private val answers: Map<String, String>) : Adb {
        override var connected = false
        val asked = mutableListOf<String>()
        override suspend fun pair(address: Address, code: String) = Unit
        override suspend fun connect(address: Address) { connected = true }
        override suspend fun shell(command: String): String { asked += command; return answers.entries.firstOrNull { it.key in command }?.value.orEmpty() }
        override suspend fun send(command: String, input: File, onProgress: (Long) -> Unit): String { onProgress(input.length()); return shell(command) }
        override fun close() { connected = false }
    }

    private val at = Address("192.168.1.20", 37123)

    @Test
    fun readsAnAddressAsTheWatchShowsIt() {
        assertEquals(at, Address.parse(" 192.168.1.20:37123 "))
        for (wrong in listOf("", "192.168.1.20", "192.168.1:80", "300.1.1.1:80", "192.168.1.20:70000", "watch:80")) assertNull(wrong, Address.parse(wrong))
    }

    @Test
    fun connectsToAWatch() = runBlocking {
        assertEquals("Pixel Watch 3", Watch(Fake(mapOf("characteristics" to "nosdcard,watch\r\nPixel Watch 3\r\n"))).connect(at))
    }

    @Test
    fun letsAnythingElseGo() {
        val phone = Fake(mapOf("characteristics" to "nosdcard\nPixel 9\n"))
        assertEquals("Pixel 9 is not a watch", assertThrows(IOException::class.java) { runBlocking { Watch(phone).connect(at) } }.message)
        assertFalse(phone.connected)
    }

    @Test
    fun readsWhatIsInstalled() = runBlocking {
        val apps = Watch(Fake(mapOf("abilist" to "arm64-v8a,armeabi-v7a\n", "list packages" to "package:com.a versionCode:12\npackage:com.b.c versionCode:3000000001\n"))).apps()
        assertEquals(listOf("arm64-v8a", "armeabi-v7a"), apps.abis)
        assertEquals(mapOf("com.a" to 12L, "com.b.c" to 3000000001L), apps.versions)
    }

    @Test
    fun sendsAnAppAndSaysHowItWent() = runBlocking {
        val apk = File.createTempFile("app", ".apk").apply { writeBytes(ByteArray(1234)); deleteOnExit() }
        val adb = Fake(mapOf("package install" to "Success\n"))
        var sent = 0L
        assertNull(Watch(adb).install(apk) { sent = it })
        assertEquals(1234L, sent)
        assertEquals("cmd package install -r -S 1234", adb.asked.single())
        assertEquals(Watch.OTHER_KEY, Watch.problem("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package com.a signatures do not match]"))
        assertEquals("INSTALL_FAILED_INVALID_APK: broken", Watch.problem("Failure [INSTALL_FAILED_INVALID_APK: broken]\n"))
        assertEquals("The watch stopped answering", Watch.problem(""))
    }

    @Test
    fun uninstallsOnlyPackages() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { Watch(Fake(emptyMap())).uninstall("a; reboot") } }
    }
}
