package com.xtremwheel.euc.map

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.preference.PreferenceManager
import com.xtremwheel.euc.BuildConfig
import org.osmdroid.config.Configuration
import android.util.Log
import java.io.File

/**
 * Configuration osmdroid partagée par la carte de relecture et la carte en direct.
 *
 * Sur téléphone réel, la carte peut rester grise si osmdroid garde un dossier de cache
 * hérité (stockage externe, préférence enregistrée par une ancienne version) qui n'est plus
 * accessible en écriture : aucune tuile n'est alors enregistrée ni affichée. On impose
 * donc, sur toutes les versions d'Android, des dossiers privés à l'application, toujours
 * accessibles sans permission, et un User-Agent explicite (exigé par les serveurs OSM).
 *
 * Logcat : filtrer sur le tag « XwMap » (et « OsmDroid » en version debug).
 */
object OsmConfig {
    const val TAG = "XwMap"

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        try {
            Configuration.getInstance().apply {
                load(appContext, PreferenceManager.getDefaultSharedPreferences(appContext))
                userAgentValue = "XtremwheelEUC/${BuildConfig.VERSION_NAME} " +
                    "(Android ${Build.VERSION.RELEASE}; ${BuildConfig.APPLICATION_ID})"
                val base = File(appContext.filesDir, "osmdroid").apply { mkdirs() }
                osmdroidBasePath = base
                osmdroidTileCache = File(appContext.cacheDir, "osmdroid-tiles").apply { mkdirs() }
                // Cache des tuiles vues, réutilisé sans réseau (cartes hors ligne) : 400 Mo,
                // réduit à 320 Mo quand il est plein.
                tileFileSystemCacheMaxBytes = 400L * 1024 * 1024
                tileFileSystemCacheTrimBytes = 320L * 1024 * 1024
                tileDownloadThreads = 4
                // Journal des téléchargements de tuiles (tag OsmDroid) en debug, sans la grille de
                // coordonnées que dessinent isDebugMode / isDebugTileProviders.
                isDebugMapTileDownloader = BuildConfig.DEBUG
                Log.i(TAG, "osmdroid prêt : UA=$userAgentValue, cache=${osmdroidTileCache.absolutePath} " +
                    "(écriture ${osmdroidTileCache.canWrite()}), réseau=${networkSummary(appContext)}")
            }
            initialized = true
        } catch (e: Exception) {
            Log.e(TAG, "Configuration osmdroid impossible", e)
        }
    }

    /**
     * Pose la source de tuiles OpenStreetMap sur [map] avec un téléchargeur à délais courts
     * ([FastTileDownloader] : bascule rapide en IPv4 quand l'IPv6 du réseau ne passe pas) et un
     * test réseau moderne ([isOnline], NetworkCapabilities) au lieu de l'ancienne API
     * getActiveNetworkInfo d'osmdroid. Les deux tests sont comparés dans Logcat.
     */
    fun attachTiles(map: org.osmdroid.views.MapView) {
        val ctx = map.context.applicationContext
        val legacy = org.osmdroid.tileprovider.modules.NetworkAvailabliltyCheck(ctx)
        val legacyResult = try { legacy.networkAvailable } catch (e: Exception) { null }
        Log.i(TAG, "Test réseau : osmdroid d'origine=$legacyResult, moderne=${isOnline(ctx)}")
        val check = object : org.osmdroid.tileprovider.modules.INetworkAvailablityCheck {
            override fun getNetworkAvailable() = isOnline(ctx)
            override fun getWiFiNetworkAvailable() = hasTransport(ctx, NetworkCapabilities.TRANSPORT_WIFI)
            override fun getCellularDataNetworkAvailable() = hasTransport(ctx, NetworkCapabilities.TRANSPORT_CELLULAR)
            override fun getRouteToPathExists(hostAddress: Int) = true
        }
        val provider = XwTileProvider(
            org.osmdroid.tileprovider.util.SimpleRegisterReceiver(ctx), check,
            org.osmdroid.tileprovider.tilesource.TileSourceFactory.MAPNIK, ctx
        )
        map.setTileProvider(provider)
        // Style du fond de carte choisi (sombre au thème par défaut) : simple filtre de couleurs.
        MapStyle.apply(map)
    }

    private fun hasTransport(context: Context, transport: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return isOnline(context)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        return try {
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(transport) == true
        } catch (_: Exception) {
            true
        }
    }

    /** Vrai si une connexion Internet utilisable existe (Wi-Fi, mobile…). */
    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                cm.activeNetworkInfo?.isConnected == true
            }
        } catch (_: Exception) {
            true
        }
    }

    /** Résumé du réseau pour Logcat (aucune donnée personnelle). */
    fun networkSummary(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "inconnu"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return if (isOnline(context)) "connecté" else "aucun"
        return try {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "aucun"
            val type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                else -> "autre"
            }
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            "$type${if (validated) "" else " (non validé)"}" +
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
                    ", économiseur de données actif" else ""
        } catch (_: Exception) {
            "inconnu"
        }
    }
}
