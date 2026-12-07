package com.xtremwheel.euc.map

import android.graphics.drawable.Drawable
import android.util.Log
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.IRegisterReceiver
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.modules.CantContinueException
import org.osmdroid.tileprovider.modules.IFilesystemCache
import org.osmdroid.tileprovider.modules.INetworkAvailablityCheck
import org.osmdroid.tileprovider.modules.MapTileDownloader
import org.osmdroid.tileprovider.modules.TileDownloader
import org.osmdroid.tileprovider.tilesource.BitmapTileSourceBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * Téléchargeur de tuiles avec délais de connexion et de lecture.
 *
 * Le TileDownloader d'osmdroid 6.1.20 n'a AUCUN délai. Sur un réseau dont l'IPv6 est annoncé
 * mais ne passe pas (box avec IPv6 cassé : constaté sur téléphone réel, Wi-Fi), Android tente
 * d'abord l'adresse IPv6 et chaque tuile reste bloquée plusieurs minutes avant de basculer en
 * IPv4 : la carte reste grise. L'émulateur, sans IPv6, n'est pas concerné. Avec un délai de
 * connexion court, la pile HTTP d'Android passe à l'adresse suivante (IPv4) et mémorise la route
 * en échec : seules les premières tuiles attendent quelques secondes.
 */
class FastTileDownloader : TileDownloader() {

    override fun downloadTile(
        tileIndex: Long, redirectCount: Int, targetUrl: String?,
        cache: IFilesystemCache?, source: OnlineTileSourceBase
    ): Drawable? {
        if (targetUrl.isNullOrEmpty() || redirectCount > 3) return null
        val config = Configuration.getInstance()
        var c: HttpURLConnection? = null
        val start = System.currentTimeMillis()
        try {
            c = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = true
                val ua = if (source.tileSourcePolicy.normalizesUserAgent()) config.normalizedUserAgent
                    else config.userAgentValue
                setRequestProperty(config.userAgentHttpHeader, ua)
                config.additionalHttpRequestProperties.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = c.responseCode
            if (code in 300..399) {
                val location = c.getHeaderField("Location") ?: return null
                val next = URL(URL(targetUrl), location).toString()
                return downloadTile(tileIndex, redirectCount + 1, next, cache, source)
            }
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(OsmConfig.TAG, "Tuile HTTP $code : $targetUrl")
                return null
            }
            val bytes = c.inputStream.use { it.readBytes() }
            val expires = source.tileSourcePolicy.computeExpirationTime(c, System.currentTimeMillis())
            cache?.saveFile(source, tileIndex, ByteArrayInputStream(bytes), expires)
            logFirstSuccess(System.currentTimeMillis() - start)
            return source.getDrawable(ByteArrayInputStream(bytes))
        } catch (e: BitmapTileSourceBase.LowMemoryException) {
            Log.w(OsmConfig.TAG, "Mémoire insuffisante pour la tuile $targetUrl")
            throw CantContinueException(e)
        } catch (e: UnknownHostException) {
            logError("Serveur de tuiles introuvable (DNS) : ${e.message}")
        } catch (e: SocketTimeoutException) {
            logError("Délai dépassé pour $targetUrl après ${System.currentTimeMillis() - start} ms")
        } catch (e: Exception) {
            logError("Échec de la tuile $targetUrl : ${e.javaClass.simpleName} ${e.message}")
        } finally {
            try { c?.disconnect() } catch (_: Exception) { }
        }
        return null
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 2000
        const val READ_TIMEOUT_MS = 15000

        @Volatile private var successLogged = false
        @Volatile private var lastErrorLog = 0L

        private fun logFirstSuccess(ms: Long) {
            if (successLogged) return
            successLogged = true
            Log.i(OsmConfig.TAG, "Première tuile téléchargée en $ms ms")
        }

        /** Au plus un message d'erreur toutes les 5 s (pas d'inondation du Logcat). */
        private fun logError(msg: String) {
            val now = System.currentTimeMillis()
            if (now - lastErrorLog < 5000) return
            lastErrorLog = now
            Log.w(OsmConfig.TAG, msg)
        }
    }
}

/** Fournisseur de tuiles standard d'osmdroid, avec [FastTileDownloader] pour le téléchargement. */
class XwTileProvider(
    receiver: IRegisterReceiver, check: INetworkAvailablityCheck, source: ITileSource,
    context: android.content.Context
) : MapTileProviderBasic(receiver, check, source, context, null) {
    override fun createDownloaderProvider(
        check: INetworkAvailablityCheck?, source: ITileSource?
    ): MapTileDownloader = super.createDownloaderProvider(check, source).apply {
        setTileDownloader(FastTileDownloader())
    }
}
