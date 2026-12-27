package io.github.l0gic0l.artifacts.watch

import io.github.l0gic0l.artifacts.install.WatchApps
import java.io.File
import java.io.IOException

/** Where a watch listens. Android picks new ports each time Wireless debugging is turned on. */
data class Address(val host: String, val port: Int) {
    override fun toString() = "$host:$port"

    companion object {
        /** Reads an address as the watch shows it, such as 192.168.1.20:37123. */
        fun parse(text: String): Address? {
            val (host, port) = Regex("""^\s*([0-9]{1,3}(?:\.[0-9]{1,3}){3})\s*:\s*([0-9]{1,5})\s*$""").find(text)?.destructured ?: return null
            if (host.split('.').any { it.toInt() > 255 } || port.toInt() !in 1..65535) return null
            return Address(host, port.toInt())
        }
    }
}

/** Android's debug bridge, which is the only way to install an app on a watch from outside the Play Store. */
interface Adb {
    val connected: Boolean

    /** Makes the watch trust this phone. [code] is the one it shows under "Pair new device". */
    suspend fun pair(address: Address, code: String)
    suspend fun connect(address: Address)

    /** Runs a shell command and returns what it prints. */
    suspend fun shell(command: String): String

    /** Runs [command] with [input] as its standard input and returns what it prints. */
    suspend fun send(command: String, input: File, onProgress: (sent: Long) -> Unit): String
    fun close()
}

/** The watch on the other end of [adb]. */
class Watch(private val adb: Adb) {
    val connected: Boolean get() = adb.connected

    suspend fun pair(address: Address, code: String) = adb.pair(address, code)

    /** Connects and returns the model's name. Anything but a watch is let go again. */
    suspend fun connect(address: Address): String {
        adb.connect(address)
        val (kind, model) = adb.shell("getprop ro.build.characteristics; getprop ro.product.model").lines().map { it.trim() } + listOf("", "")
        if ("watch" !in kind.split(',')) {
            adb.close()
            throw IOException("${model.ifEmpty { "The device" }} is not a watch")
        }
        return model.ifEmpty { "Watch" }
    }

    suspend fun apps(): WatchApps {
        val abis = adb.shell("getprop ro.product.cpu.abilist").trim().split(',').filter { it.isNotBlank() }
        return WatchApps(abis, versions(adb.shell("cmd package list packages --show-versioncode")))
    }

    /** Installs [apk], over an older version if there is one. Returns what went wrong, or null. */
    suspend fun install(apk: File, onProgress: (sent: Long) -> Unit = {}): String? =
        problem(adb.send("cmd package install -r -S ${apk.length()}", apk, onProgress))

    suspend fun uninstall(packageName: String): String? {
        require(PACKAGE.matches(packageName)) { "Not a package name" }
        return problem(adb.shell("cmd package uninstall $packageName"))
    }

    fun close() = adb.close()

    companion object {
        const val OTHER_KEY = "The copy on the watch has another signature, as test builds do."
        private val PACKAGE = Regex("[A-Za-z0-9_.]+")

        internal fun versions(list: String): Map<String, Long> =
            Regex("""^package:(\S+) versionCode:(\d+)""", RegexOption.MULTILINE).findAll(list).associate { it.groupValues[1] to it.groupValues[2].toLong() }

        internal fun problem(output: String): String? = when {
            output.lines().any { it.trim() == "Success" } -> null
            "UPDATE_INCOMPATIBLE" in output -> OTHER_KEY
            "INSUFFICIENT_STORAGE" in output -> "Not enough free space on the watch"
            "OLDER_SDK" in output -> "Needs a newer version of Wear OS"
            "VERSION_DOWNGRADE" in output -> "The watch has a newer version"
            else -> Regex("""\[(.+)]""").find(output)?.groupValues?.get(1) ?: output.trim().ifEmpty { "The watch stopped answering" }
        }
    }
}
