package com.xtremwheel.euc.trace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.os.SystemClock
import com.google.android.gms.wearable.Wearable
import com.xtremwheel.euc.shared.Constants
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.Locale
import kotlin.math.abs

/**
 * Fond de carte de l'écran Trace : image dessinée par le téléphone (tuiles OpenStreetMap au style
 * de la carte du téléphone) autour d'une position. La montre la décale et la fait tourner elle-même
 * entre deux images ; elle n'en redemande une qu'après un déplacement ou un changement de zoom.
 * Sans téléphone joignable (ou hors ligne), l'écran reste en mode HUD sans fond.
 */
object TraceMap {
    class Image(val bitmap: Bitmap, val lat: Double, val lon: Double, val mpp: Double, val size: Int)

    @Volatile var image: Image? = null
        private set

    private var lastRequestAt = 0L
    private var lastRequestMpp = 0.0
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    /**
     * Demande une nouvelle image si nécessaire.
     * @param mpp mètres par pixel de l'image voulue ; @param size côté de l'image (px) ;
     * @param neededPx rayon (en pixels d'image) qui doit rester couvert autour de la position.
     */
    fun maybeRequest(context: Context, lat: Double, lon: Double, mpp: Double, size: Int, neededPx: Float) {
        val now = SystemClock.elapsedRealtime()
        val img = image
        val zoomChanged = abs(lastRequestMpp - mpp) > mpp * 0.05
        val stale = when {
            img == null -> true
            abs(img.mpp - mpp) > mpp * 0.05 -> true
            else -> {
                val d = FloatArray(1)
                Location.distanceBetween(img.lat, img.lon, lat, lon, d)
                // La marge entre le bord de l'image et la zone visible est presque consommée.
                d[0] / img.mpp > (img.size / 2f - neededPx).coerceAtLeast(img.size * 0.08f)
            }
        }
        if (!stale) return
        // Au plus une demande toutes les 4 s (0,8 s après un changement de zoom).
        if (now - lastRequestAt < if (zoomChanged) 800L else 4_000L) return
        lastRequestAt = now
        lastRequestMpp = mpp
        val payload = String.format(Locale.US, "%.6f;%.6f;%.3f;%d", lat, lon, mpp, size).toByteArray(Charsets.UTF_8)
        val app = context.applicationContext
        Wearable.getNodeClient(app).connectedNodes.addOnSuccessListener { nodes ->
            nodes.filter { it.isNearby }.forEach { node ->
                Wearable.getMessageClient(app).sendMessage(node.id, Constants.wearOsMapRequestPath, payload)
            }
        }
    }

    /** Image reçue du téléphone. */
    fun onImage(data: ByteArray) {
        try {
            val input = DataInputStream(ByteArrayInputStream(data))
            val lat = input.readDouble()
            val lon = input.readDouble()
            val mpp = input.readDouble()
            val size = input.readInt()
            val header = 8 * 3 + 4
            val bmp = BitmapFactory.decodeByteArray(data, header, data.size - header) ?: return
            image = Image(bmp, lat, lon, mpp, size)
            listeners.forEach { it() }
        } catch (_: Exception) {
        }
    }
}
