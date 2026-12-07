package dev.sade.app.wear.install

import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.AtomicFile
import android.util.Base64
import dev.sade.app.data.EventStore
import dev.sade.app.wear.WearSync
import io.github.muntashirakon.adb.AdbConnection
import io.github.muntashirakon.adb.AdbStream
import io.github.muntashirakon.adb.PairingConnectionCtx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class WatchConnection(val host: String = "", val connectionPort: String = "", val paired: Boolean = false)

/** Direct, user-authorized installation of the bundled companion APK over paired wireless ADB. */
class WatchInstaller(context: Context) {
    private val context = context.applicationContext
    private val prefs = this.context.getSharedPreferences("sade_watch_install", Context.MODE_PRIVATE)
    private val ownAttempt = AtomicReference<Attempt?>(null)
    private val disposed = AtomicBoolean(false)

    private class Attempt {
        val id: String = UUID.randomUUID().toString()
        val cancelled = AtomicBoolean(false)
        val started = AtomicBoolean(false)
        @Volatile var connection: AdbConnection? = null
        @Volatile var future: Future<*>? = null
        val remoteApk = "/data/local/tmp/sade-watch-$id.apk"

        fun ensureActive() {
            if (cancelled.get() || Thread.currentThread().isInterrupted) throw InstallProblem("Kurulum durduruldu.")
        }

        fun cancel() {
            cancelled.set(true)
            future?.cancel(true)
            val ownedConnection = connection
            // Do not close PairingConnectionCtx concurrently with its native PAKE worker.
            // The process-wide guard remains held until that worker's finally block exits.
            if (ownedConnection != null) Thread({
                runCatching { ownedConnection.close() }
            }, "sade-watch-disconnect-$id").apply { isDaemon = true; start() }
        }
    }

    fun savedConnection() = WatchConnection(
        prefs.getString("host", "").orEmpty(), prefs.getString("port", "").orEmpty(), prefs.getBoolean("paired", false)
    )

    fun forgetConnection() {
        prefs.edit().remove("host").remove("port").remove("paired").apply()
    }

    suspend fun install(
        host: String,
        connectionPort: String,
        pairingPort: String?,
        pairingCode: String?,
        onPaired: () -> Unit = {},
        onProgress: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        if (disposed.get()) throw InstallProblem("Kurulum durduruldu.")
        val address = validatedAddress(host)
        val pairPort = pairingPort?.let(::validatedPort)
        val saved = savedConnection()
        val port = if (connectionPort.isBlank() && (pairPort != null || saved.paired && saved.host == address)) 0
            else validatedPort(connectionPort)
        if (pairPort != null && !pairingCode.orEmpty().matches(Regex("[0-9]{6}"))) {
            throw InstallProblem("Saatteki 6 haneli eşleştirme kodunu gir.")
        }
        val attempt = Attempt()
        if (!activeAttempt.compareAndSet(null, attempt)) {
            throw InstallProblem("Önceki saat bağlantısı kapanıyor. Biraz sonra tekrar dene.")
        }
        ownAttempt.set(attempt)
        if (disposed.get()) {
            attempt.cancel()
            activeAttempt.compareAndSet(attempt, null)
            ownAttempt.compareAndSet(attempt, null)
            throw InstallProblem("Kurulum durduruldu.")
        }
        val worker = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "sade-watch-installer-${attempt.id}").apply { isDaemon = true }
        }
        fun release() {
            activeAttempt.compareAndSet(attempt, null)
            ownAttempt.compareAndSet(attempt, null)
        }
        val task = object : FutureTask<String>(Callable {
            attempt.started.set(true)
            try {
                attempt.ensureActive()
                installBlocking(attempt, address, port, pairPort, pairingCode,
                    onPaired = { attempt.ensureActive(); onPaired() },
                    progress = { message ->
                        attempt.ensureActive()
                        if (activeAttempt.get() === attempt) onProgress(message)
                    })
            } finally { release() }
        }) {
            override fun done() {
                // A task cancelled before execution has no worker-finally to release its guard.
                // If it has just begun, ensureActive prevents any I/O after cancellation.
                if (!attempt.started.get()) release()
            }
        }
        attempt.future = task
        worker.execute(task)
        try {
            task.get(150, TimeUnit.SECONDS)
        } catch (error: ExecutionException) {
            if (error.cause is LinkageError) throw InstallProblem("Saat bağlantı modülü başlatılamadı. Telefon uygulamasını güncelle.")
            throw error.cause ?: error
        } catch (_: TimeoutException) {
            attempt.cancel()
            throw InstallProblem("Kurulum sonucu doğrulanamadı. Saat bağlantısını kontrol edip tekrar dene.")
        } finally {
            task.cancel(true)
            worker.shutdownNow()
            // The active guard is intentionally NOT released here. A cancelled Future can
            // complete before a library socket returns; only its owned worker may release it.
        }
    }

    fun cancel() { ownAttempt.get()?.cancel() }

    fun close() { disposed.set(true); cancel() }

    private fun installBlocking(attempt: Attempt, host: String, port: Int, pairPort: Int?, code: String?, onPaired: () -> Unit, progress: (String) -> Unit): String {
        val apk = bundledApk(attempt)
        try {
            attempt.ensureActive()
            val info = context.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_CONFIGURATIONS)
                ?: throw InstallProblem("Saat paketi okunamadı. Telefon uygulamasını güncelle.")
            if (info.packageName != PACKAGE || info.reqFeatures?.none { it.name == "android.hardware.type.watch" } != false) {
                throw InstallProblem("Bu kurulum paketi saat için hazırlanmadı.")
            }
            val identity = Identity.load(context)
            if (pairPort != null) {
                attempt.ensureActive(); progress("Saatle eşleştiriliyor…")
                val pairingClient = PairingConnectionCtx(host, pairPort, code.orEmpty().toByteArray(Charsets.UTF_8),
                    identity.privateKey, identity.certificate, "sade-phone")
                try {
                    pairingClient.start()
                } catch (error: Exception) {
                    attempt.ensureActive()
                    if (error is InterruptedException) throw error
                    if (error is java.net.ConnectException || error is java.net.SocketTimeoutException) {
                        throw InstallProblem("Eşleştirme bağlantısı kurulamadı. Saatteki eşleştirme portunu kontrol et.")
                    }
                    throw InstallProblem("Eşleştirme kodu doğrulanamadı. Saatten yeni bir kod alıp tekrar dene.")
                } finally { runCatching { pairingClient.close() } }
                attempt.ensureActive()
                check(prefs.edit().putString("host", host).putString("port", if (port > 0) port.toString() else "").putBoolean("paired", true).commit()) {
                    "Saat eşleştirmesi kaydedilemedi."
                }
                onPaired()
            }
            attempt.ensureActive(); progress("Saate bağlanıyor…")
            // A watch may change its ADB port after restarting. Prefer its current mDNS port.
            val currentPort = discoverPort(attempt, host) ?: port
            if (currentPort == 0) throw InstallProblem("Eşleştirme kaydedildi; saat bağlantısı henüz yayınlanmadı. Kablosuz hata ayıklamayı açık tutup tekrar Saate kur’a dokun.")
            attempt.ensureActive()
            val transport = AdbConnection.create(host, currentPort, identity.privateKey, identity.certificate, 33)
            attempt.connection = transport
            attempt.ensureActive()
            transport.setDeviceName("sade-phone")
            if (!transport.connect(15, TimeUnit.SECONDS, true)) {
                throw InstallProblem("Saat yanıt vermedi. Kablosuz hata ayıklamayı ve bağlantı portunu kontrol et.")
            }
            attempt.ensureActive()
            val characteristics = shell(attempt, transport, "getprop ro.build.characteristics").trim().lowercase()
            val manufacturer = shell(attempt, transport, "getprop ro.product.manufacturer").trim().lowercase()
            if (!characteristics.split(',').contains("watch") || !manufacturer.contains("samsung")) {
                throw InstallProblem("Bu adres bir Samsung saate ait değil. Saatteki IP adresini kontrol et.")
            }
            prefs.edit().putString("host", host).putString("port", currentPort.toString()).putBoolean("paired", true).apply()
            progress("Saat paketi aktarılıyor…")
            push(attempt, transport, apk)
            attempt.ensureActive(); progress("Saate kuruluyor…")
            val result = shell(attempt, transport, "pm install -r ${attempt.remoteApk}")
            if (!result.lineSequence().any { it.trim() == "Success" }) {
                throw InstallProblem(when {
                    result.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") -> "Saatte farklı imzalı bir sade sürümü var. Saatteki eski sürümü kaldırıp tekrar dene."
                    result.contains("INSTALL_FAILED_VERSION_DOWNGRADE") -> "Saatte daha yeni bir sade sürümü var. Telefon uygulamasını güncelle."
                    result.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") -> "Saatte yeterli boş alan yok. Biraz yer açıp tekrar dene."
                    else -> "Saat kurulumu tamamlanamadı. Saati açık tutup tekrar dene."
                })
            }
            attempt.ensureActive(); progress("Kurulum doğrulanıyor…")
            val installed = shell(attempt, transport, "dumpsys package $PACKAGE")
            val installedVersion = Regex("\\bversionCode=([0-9]+)").find(installed)?.groupValues?.get(1)?.toLongOrNull()
            @Suppress("DEPRECATION") val expectedVersion = info.versionCode.toLong()
            val installedPath = shell(attempt, transport, "pm path $PACKAGE")
            if (installedVersion != expectedVersion || !installedPath.lineSequence().any { it.startsWith("package:") }) {
                throw InstallProblem("Kurulum sonucu doğrulanamadı. Saatte sade’yi kontrol et.")
            }
            attempt.ensureActive()
            runCatching { shell(attempt, transport, "am start -n dev.sade.app/dev.sade.wear.WatchActivity") }
            runCatching { WearSync.publish(context, EventStore(context).all()) }
            return "sade ${info.versionName.orEmpty()} saatine kuruldu."
        } finally {
            attempt.connection?.let { transport ->
                if (!attempt.cancelled.get()) runCatching { shell(attempt, transport, "rm -f ${attempt.remoteApk}") }
                runCatching { transport.close() }
            }
            attempt.connection = null
            apk.delete()
        }
    }

    private fun bundledApk(attempt: Attempt): File {
        attempt.ensureActive()
        val file = File.createTempFile("sade-watch-${attempt.id}-", ".apk", context.cacheDir)
        try {
            context.assets.open("sade-watch6.apk").use { input -> file.outputStream().use { input.copyTo(it) } }
        } catch (_: IOException) {
            file.delete()
            throw InstallProblem("Saat paketi bulunamadı. Telefon uygulamasını yeniden yükle.")
        }
        return file
    }

    /** Sync-v1 restricts each attempt to its own generated temporary APK path. */
    private fun push(attempt: Attempt, transport: AdbConnection, apk: File) {
        transport.open("sync:").use { stream ->
            fun packet(command: String, value: Int, bytes: ByteArray = byteArrayOf()) {
                attempt.ensureActive()
                val payload = ByteBuffer.allocate(8 + bytes.size).order(ByteOrder.LITTLE_ENDIAN)
                    .put(command.toByteArray(Charsets.US_ASCII)).putInt(value).put(bytes).array()
                stream.write(payload, 0, payload.size); stream.flush()
            }
            val path = "${attempt.remoteApk},33188".toByteArray(Charsets.UTF_8)
            packet("SEND", path.size, path)
            apk.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    packet("DATA", count, if (count == buffer.size) buffer else buffer.copyOf(count))
                }
            }
            packet("DONE", (System.currentTimeMillis() / 1000).toInt())
            val reply = readExactly(attempt, stream, 8)
            if (String(reply, 0, 4, Charsets.US_ASCII) != "OKAY") {
                throw InstallProblem("Saat paketi aktarılamadı. Bağlantıyı kontrol et.")
            }
        }
    }

    private fun readExactly(attempt: Attempt, stream: AdbStream, size: Int): ByteArray {
        val result = ByteArray(size)
        var count = 0
        while (count < size) {
            attempt.ensureActive()
            val read = stream.read(result, count, size - count)
            if (read <= 0) throw IOException("Watch stream closed")
            count += read
        }
        return result
    }

    private fun shell(attempt: Attempt, transport: AdbConnection, command: String): String {
        attempt.ensureActive()
        transport.open("shell:$command").use { stream ->
            val result = ByteArrayOutputStream()
            val bytes = ByteArray(8192)
            while (result.size() < 1_000_000) {
                attempt.ensureActive()
                val count = try { stream.read(bytes, 0, bytes.size) } catch (error: IOException) {
                    if (stream.isClosed) break else throw error
                }
                if (count <= 0) break
                result.write(bytes, 0, count)
            }
            return result.toString("UTF-8")
        }
    }

    @Suppress("DEPRECATION")
    private fun discoverPort(attempt: Attempt, host: String): Int? {
        attempt.ensureActive()
        val manager = context.getSystemService(NsdManager::class.java) ?: return null
        val latch = CountDownLatch(1)
        val discoveryClosed = AtomicBoolean(false)
        val waiting = ConcurrentLinkedQueue<NsdServiceInfo>()
        val resolveLock = Any()
        var resolving = false
        var found: Int? = null
        fun resolveNext() {
            val service = synchronized(resolveLock) {
                if (resolving || discoveryClosed.get()) return
                val next = waiting.poll() ?: return
                resolving = true
                next
            }
            fun finishResolution() {
                synchronized(resolveLock) { resolving = false }
                resolveNext()
            }
            runCatching {
                manager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { finishResolution() }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (!discoveryClosed.get() && serviceInfo.host?.hostAddress == host && serviceInfo.port in 1..65535) {
                            found = serviceInfo.port; discoveryClosed.set(true); latch.countDown()
                        }
                        finishResolution()
                    }
                })
            }.onFailure { finishResolution() }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { latch.countDown() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (discoveryClosed.get()) return
                waiting.add(serviceInfo)
                resolveNext()
            }
        }
        return try {
            manager.discoverServices("_adb-tls-connect._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
            latch.await(5, TimeUnit.SECONDS)
            found
        } catch (_: Exception) { null }
        finally { discoveryClosed.set(true); waiting.clear(); runCatching { manager.stopServiceDiscovery(listener) } }
    }

    class InstallProblem(message: String) : IOException(message)

    companion object {
        private const val PACKAGE = "dev.sade.app"
        private val activeAttempt = AtomicReference<Attempt?>(null)

        fun validatedAddress(raw: String): String {
            val parts = raw.trim().split('.')
            val octets = parts.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
            if (parts.size != 4 || octets.size != 4 || parts.any { !it.matches(Regex("[0-9]{1,3}")) }) {
                throw InstallProblem("Saatteki IP adresini gir. Örneğin 192.168.1.20.")
            }
            val local = octets[0] == 10 || octets[0] == 192 && octets[1] == 168 ||
                octets[0] == 172 && octets[1] in 16..31 || octets[0] == 169 && octets[1] == 254
            if (!local) throw InstallProblem("Saatin aynı Wi-Fi ağındaki yerel IP adresini kullan.")
            return octets.joinToString(".")
        }

        private fun validatedPort(raw: String): Int = raw.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: throw InstallProblem("Saatte gösterilen port numarasını gir.")

        fun friendlyError(error: Throwable): String = when {
            error is InstallProblem -> error.message.orEmpty()
            error.javaClass.simpleName.contains("Pairing") || error.javaClass.simpleName.contains("Authentication") ->
                "Saat eşleştirmesi gerekli. Yeni eşleştirme koduyla tekrar dene."
            error is java.util.concurrent.CancellationException || error is InterruptedException -> "Kurulum durduruldu."
            error is javax.net.ssl.SSLException -> "Eşleştirme doğrulanamadı. Saatten yeni bir kod alıp tekrar dene."
            else -> "Saate bağlanılamadı. Aynı Wi-Fi ağını, kablosuz hata ayıklamayı ve portları kontrol et."
        }
    }
}

private data class Identity(val privateKey: PrivateKey, val certificate: X509Certificate) {
    companion object {
        private val lock = Any()
        fun load(context: Context): Identity = synchronized(lock) {
            val file = AtomicFile(File(context.noBackupFilesDir, "watch-adb-identity.json"))
            if (file.baseFile.exists()) {
                val data = JSONObject(file.openRead().bufferedReader().use { it.readText() })
                val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(data.getString("private"), Base64.NO_WRAP)))
                val certificate = CertificateFactory.getInstance("X.509").generateCertificate(Base64.decode(data.getString("certificate"), Base64.NO_WRAP).inputStream()) as X509Certificate
                return@synchronized Identity(StablePrivateKey(privateKey as RSAPrivateCrtKey), certificate)
            }
            val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = X500Name("CN=sade-phone")
            val provider = BouncyCastleProvider()
            val now = System.currentTimeMillis()
            val certificate = JcaX509CertificateConverter().setProvider(provider).getCertificate(
                JcaX509v3CertificateBuilder(name, BigInteger(128, SecureRandom()), Date(now - 86_400_000),
                    Date(now + 10L * 365 * 86_400_000), name, keyPair.public)
                    .build(JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(keyPair.private)))
            val data = JSONObject().put("private", Base64.encodeToString(keyPair.private.encoded, Base64.NO_WRAP))
                .put("certificate", Base64.encodeToString(certificate.encoded, Base64.NO_WRAP)).toString()
            val output = file.startWrite()
            try { output.write(data.toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
            catch (error: Exception) { file.failWrite(output); throw error }
            Identity(StablePrivateKey(keyPair.private as RSAPrivateCrtKey), certificate)
        }
    }
}

// LibADB closes a transport by destroying its key. Its TLS context is process-cached,
// so the persistent app identity must stay usable for subsequent installs in this process.
private class StablePrivateKey(private val key: RSAPrivateCrtKey) : RSAPrivateCrtKey by key {
    override fun destroy() = Unit
    override fun isDestroyed() = false
}
