package com.xtremwheel.euc.companion

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import timber.log.Timber
import java.io.File
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installation de l'app montre par débogage sans fil (ADB), sans Play Store ni appli tierce.
 *
 * La montre (Wear OS 3+) doit avoir le mode développeur, « Débogage ADB » et « Débogage sans fil »
 * activés, et être sur le même Wi-Fi que le téléphone. Le téléphone la trouve sur le réseau
 * (mDNS : services `_adb-tls-pairing._tcp` pendant l'affichage du code d'association,
 * `_adb-tls-connect._tcp` quand le débogage sans fil est actif), s'associe avec le code à
 * 6 chiffres affiché sur la montre (une seule fois), se connecte, envoie l'APK montre embarqué
 * (`cmd package install`), ouvre l'app sur la montre et peut couper le débogage sans fil.
 *
 * Bibliothèque : libadb-android (GPL-3.0-or-later ou Apache-2.0) + Conscrypt pour TLS 1.3.
 */
object WearAdb {
    const val TYPE_PAIRING = "_adb-tls-pairing._tcp"
    const val TYPE_CONNECT = "_adb-tls-connect._tcp"

    data class Service(val type: String, val name: String, val host: String, val port: Int) {
        val isPairing get() = type.startsWith(TYPE_PAIRING)
    }

    /** Événements de découverte : service apparu (résolu) ou disparu (écran fermé, Wi-Fi coupé…). */
    sealed class Event {
        data class Found(val service: Service) : Event()
        data class Lost(val type: String, val name: String) : Event() {
            val isPairing get() = type.trim('.').startsWith(TYPE_PAIRING)
        }
    }

    /** Clé et certificat de ce téléphone, gardés dans files/adb (l'association reste valable). */
    private class Manager(context: Context) : AbsAdbConnectionManager() {
        private val key: PrivateKey
        private val cert: Certificate

        init {
            setApi(Build.VERSION_CODES.R)
            setTimeout(15, TimeUnit.SECONDS)
            val dir = File(context.filesDir, "adb").apply { mkdirs() }
            val keyFile = File(dir, "private.key")
            val certFile = File(dir, "cert.der")
            var k: PrivateKey? = null
            var c: Certificate? = null
            if (keyFile.exists() && certFile.exists()) {
                try {
                    k = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                    c = certFile.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
                } catch (e: Exception) {
                    Timber.w(e, "[wear-adb] clé illisible, nouvelle clé")
                }
            }
            if (k == null || c == null) {
                val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val name = X500Name("CN=Xtremwheel EUC")
                val now = System.currentTimeMillis()
                val holder = JcaX509v3CertificateBuilder(name, BigInteger.valueOf(now), Date(now - 86_400_000L),
                    Date(now + 30L * 365 * 86_400_000L), name, kp.public)
                    .build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private))
                k = kp.private
                c = JcaX509CertificateConverter().getCertificate(holder)
                keyFile.writeBytes(k.encoded)
                certFile.writeBytes(c.encoded)
            }
            key = k!!
            cert = c!!
        }

        override fun getPrivateKey() = key
        override fun getCertificate() = cert
        override fun getDeviceName() = "Xtremwheel EUC"
    }

    @Volatile private var manager: Manager? = null

    private fun manager(context: Context): Manager =
        manager ?: synchronized(this) { manager ?: Manager(context.applicationContext).also { manager = it } }

    // --- Découverte sur le Wi-Fi -------------------------------------------------------------------

    /** Adresses de ce téléphone (pour ignorer son propre débogage sans fil). */
    private fun localAddresses(): Set<String> = try {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .map { it.hostAddress.orEmpty().substringBefore('%') }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    /**
     * Services ADB annoncés sur le réseau local par d'autres appareils (montre). Émet chaque
     * service résolu ; s'arrête à l'annulation du collecteur.
     */
    fun discover(context: Context): Flow<Event> = callbackFlow {
        val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        val mine = localAddresses()
        // NsdManager ne résout qu'un service à la fois : file d'attente.
        val queue = ConcurrentLinkedQueue<NsdServiceInfo>()
        val resolving = AtomicBoolean(false)
        var resolvingSince = 0L
        fun next() {
            // Résolution sans réponse depuis plus de 4 s (bloquée) : on passe au service suivant.
            if (resolving.get() && android.os.SystemClock.elapsedRealtime() - resolvingSince > 4_000) resolving.set(false)
            if (!resolving.compareAndSet(false, true)) return
            resolvingSince = android.os.SystemClock.elapsedRealtime()
            val info = queue.poll()
            if (info == null) { resolving.set(false); return }
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {
                    resolving.set(false); next()
                }
                override fun onServiceResolved(si: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val addr: InetAddress? = si.host
                    val host = addr?.hostAddress?.substringBefore('%')
                    // Adresse lien-local IPv6 : garder l'interface (%wlan0) pour pouvoir s'y connecter.
                    if (host != null && host !in mine && si.port > 0) {
                        val target = if (addr is Inet4Address) host else addr.hostAddress!!
                        trySend(Event.Found(Service(si.serviceType.trim('.'), si.serviceName, target, si.port)))
                    }
                    resolving.set(false); next()
                }
            })
        }
        val listeners = listOf(TYPE_PAIRING, TYPE_CONNECT).map { type ->
            object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Timber.w("[wear-adb] découverte %s impossible (%d)", serviceType, errorCode)
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onServiceFound(info: NsdServiceInfo) { queue.add(info); next() }
                override fun onServiceLost(info: NsdServiceInfo) {
                    queue.removeAll { it.serviceName == info.serviceName && it.serviceType == info.serviceType }
                    trySend(Event.Lost(info.serviceType ?: type, info.serviceName))
                }
            }.also { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, it) }
        }
        awaitClose {
            listeners.forEach { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) { } }
        }
    }.flowOn(Dispatchers.Main)

    // --- Association, connexion, installation -----------------------------------------------------

    /** Association avec le code à 6 chiffres affiché sur la montre. */
    suspend fun pair(context: Context, host: String, port: Int, code: String): Boolean = withContext(Dispatchers.IO) {
        manager(context).pair(host, port, code.trim()).also { Timber.i("[wear-adb] association %s:%d -> %b", host, port, it) }
    }

    /** Connexion au débogage sans fil de la montre (après association). */
    suspend fun connect(context: Context, host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        val m = manager(context)
        if (m.isConnected) try { m.disconnect() } catch (_: Exception) { }
        m.connect(host, port)
    }

    suspend fun disconnect(context: Context) = withContext(Dispatchers.IO) {
        try { manager?.disconnect() } catch (_: Exception) { }
    }

    private fun readAll(stream: AdbStream): String =
        stream.openInputStream().use { it.readBytes().toString(Charsets.UTF_8) }.trim()

    /** Lance une commande shell sur la montre et renvoie sa sortie. */
    suspend fun shell(context: Context, command: String): String = withContext(Dispatchers.IO) {
        manager(context).openStream("shell:$command").use { readAll(it) }
    }

    /** Paquet installé sur la montre ? (versionCode, ou -1). */
    suspend fun installedVersion(context: Context, pkg: String): Long {
        val out = shell(context, "dumpsys package $pkg | grep versionCode")
        return Regex("versionCode=(\\d+)").find(out)?.groupValues?.get(1)?.toLongOrNull() ?: -1
    }

    /**
     * Installe [apk] sur la montre (remplace la version présente). Renvoie null si réussi,
     * sinon le message d'erreur du gestionnaire de paquets.
     */
    suspend fun install(context: Context, apk: File, onProgress: (Float) -> Unit): String? = withContext(Dispatchers.IO) {
        val size = apk.length()
        manager(context).openStream("exec:cmd package install -r -t -S $size").use { stream ->
            stream.openOutputStream().use { out ->
                apk.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        onProgress(sent.toFloat() / size)
                    }
                }
                out.flush()
            }
            val result = readAll(stream)
            Timber.i("[wear-adb] installation : %s", result)
            if (result.contains("Success")) null else result.ifEmpty { "pas de réponse de la montre" }
        }
    }

    /** Ouvre l'app sur la montre. */
    suspend fun launch(context: Context, pkg: String) {
        try { shell(context, "monkey -p $pkg -c android.intent.category.LAUNCHER 1") } catch (_: Exception) { }
    }

    /** Coupe le débogage sans fil de la montre (la connexion se ferme). */
    suspend fun disableWirelessDebugging(context: Context) {
        try { shell(context, "settings put global adb_wifi_enabled 0") } catch (_: Exception) { }
        disconnect(context)
    }
}
