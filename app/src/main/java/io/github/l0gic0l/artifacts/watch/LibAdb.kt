package io.github.l0gic0l.artifacts.watch

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.ConnectException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator

/** [Adb] by the library that App Manager uses. The key that a watch learns to trust stays in this app's private storage. */
class LibAdb(context: Context) : Adb {
    private val keys = File(context.filesDir, "adb")
    private val manager by lazy { Manager(identity(keys)).apply { setApi(Build.VERSION.SDK_INT); setTimeout(10, TimeUnit.SECONDS); isThrowOnUnauthorised = true } }

    @Volatile private var opened = false
    override val connected get() = opened && manager.isConnected

    override suspend fun pair(address: Address, code: String) = blocking("The watch did not accept the code") {
        manager.pair(address.host, address.port, code)
        Unit
    }

    override suspend fun connect(address: Address) = blocking("The watch did not answer") {
        manager.disconnect()
        opened = manager.connect(address.host, address.port)
        if (!opened) throw IOException("The watch did not answer")
    }

    override suspend fun shell(command: String): String {
        val stream = open(command)
        return blocking(SILENT) { stream.use { answer(it) } }
    }

    override suspend fun send(command: String, input: File, onProgress: (Long) -> Unit): String {
        val stream = open(command)
        return blocking(SILENT) {
            stream.use {
                try {
                    // One packet at a time: the next may only go once the watch has confirmed the last.
                    val packet = ByteArray(minOf(64 * 1024, manager.adbConnection!!.maxData))
                    var sent = 0L
                    input.inputStream().use { file ->
                        while (true) {
                            val n = file.read(packet)
                            if (n < 0) break
                            stream.write(packet, 0, n)
                            sent += n
                            onProgress(sent)
                        }
                    }
                } catch (e: IOException) {
                    // A refusal closes the way in before all is sent. The reason can still be read.
                    if (!stream.isClosed || !manager.isConnected) throw e
                }
                answer(stream)
            }
        }
    }

    /**
     * Starts [command], with a second try: the library can miss an answer that comes at once, and would then wait for
     * ever, or take a command that is done already for one that was refused.
     */
    private suspend fun open(command: String): AdbStream {
        suspend fun attempt() = withTimeoutOrNull(OPEN_MS) { blocking(SILENT) { manager.openStream("exec:$command") } }
        val first = try {
            attempt()
        } catch (e: ConnectException) {
            null
        }
        return first ?: attempt() ?: throw IOException(SILENT)
    }

    /** All that comes until the watch closes [stream]. */
    private fun answer(stream: AdbStream): String {
        val all = ByteArrayOutputStream()
        val part = ByteArray(16 * 1024)
        while (true) {
            val n = stream.read(part, 0, part.size)
            if (n > 0) all.write(part, 0, n) else if (stream.isClosed) break
        }
        return all.toByteArray().decodeToString()
    }

    override fun close() {
        if (!opened) return
        opened = false
        // It waits for the connection's own thread.
        Thread { runCatching { manager.disconnect() } }.start()
    }

    /** Runs [action] off the main thread, and turns what the library throws into [problem], since it seldom has a message. */
    private suspend fun <T> blocking(problem: String, action: () -> T): T = try {
        runInterruptible(Dispatchers.IO, action)
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        if (e is ConnectException) throw e
        throw if (e.message.isNullOrBlank()) IOException(problem, e) else IOException("$problem (${e.message})", e)
    }

    private class Manager(private val identity: Pair<PrivateKey, Certificate>) : AbsAdbConnectionManager() {
        override fun getPrivateKey() = identity.first
        override fun getCertificate() = identity.second
        override fun getDeviceName() = "Artifacts on ${Build.MODEL}"
    }

    private companion object {
        const val OPEN_MS = 10_000L
        const val SILENT = "The watch stopped answering"

        /** The stored key and certificate, or new ones the first time. */
        fun identity(dir: File): Pair<PrivateKey, Certificate> {
            val key = File(dir, "key")
            val certificate = File(dir, "certificate")
            if (!key.exists() || !certificate.exists()) {
                dir.mkdirs()
                val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                key.writeBytes(pair.private.encoded)
                certificate.writeBytes(selfSigned(pair.private, pair.public.encoded))
            }
            return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key.readBytes())) to
                CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certificate.readBytes()))
        }

        /** The watch only looks at the key, but TLS wants it in a certificate. */
        fun selfSigned(key: PrivateKey, publicKey: ByteArray): ByteArray {
            val name = X500Name("CN=Artifacts")
            val algorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
            val now = System.currentTimeMillis()
            val body = V3TBSCertificateGenerator().apply {
                setSerialNumber(ASN1Integer(BigInteger.valueOf(now)))
                setSignature(algorithm)
                setIssuer(name)
                setSubject(name)
                setStartDate(Time(Date(now - 86_400_000L)))
                setEndDate(Time(Date(now + 30L * 365 * 86_400_000)))
                setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(publicKey))
            }.generateTBSCertificate()
            val signature = Signature.getInstance("SHA256withRSA").apply { initSign(key); update(body.getEncoded("DER")) }.sign()
            return DERSequence(ASN1EncodableVector().apply { add(body); add(algorithm); add(DERBitString(signature)) }).getEncoded("DER")
        }
    }
}
