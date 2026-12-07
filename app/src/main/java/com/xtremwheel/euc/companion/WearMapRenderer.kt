package com.xtremwheel.euc.companion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.google.android.gms.wearable.Wearable
import com.xtremwheel.euc.map.FastTileDownloader
import com.xtremwheel.euc.map.MapStyle
import com.xtremwheel.euc.map.MapTheme
import com.xtremwheel.euc.map.OsmConfig
import com.xtremwheel.euc.shared.Constants
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * Fond de carte de l'écran Trace de la montre, dessiné par le téléphone.
 *
 * La montre envoie sa position, l'échelle voulue (mètres par pixel) et la taille de l'image ; le
 * téléphone assemble les tuiles OpenStreetMap (cache osmdroid de la carte du téléphone, sinon
 * téléchargement avec le même User-Agent), applique le style de carte choisi sur le téléphone
 * (sombre teinté au thème par défaut) et renvoie une image WebP compacte. La montre ne télécharge
 * donc rien elle-même et redemande une image seulement après un déplacement ou un changement de zoom.
 */
object WearMapRenderer {
    private const val MAX_SIZE = 520
    private const val MAX_MESSAGE_BYTES = 95_000
    private const val EARTH_MPP_Z0 = 156_543.033_92 // m/pixel à l'équateur, zoom 0, tuiles 256 px

    private class Request(val node: String, val lat: Double, val lon: Double, val mpp: Double, val size: Int)

    private val executor = Executors.newSingleThreadExecutor()
    private val latest = AtomicReference<Request?>(null)
    private val source: OnlineTileSourceBase = TileSourceFactory.MAPNIK
    private var cache: SqlTileWriter? = null

    /** Demande reçue de la montre (on ne traite que la plus récente). */
    fun onRequest(context: Context, sourceNode: String, payload: String) {
        val parts = payload.split(';')
        val lat = parts.getOrNull(0)?.toDoubleOrNull() ?: return
        val lon = parts.getOrNull(1)?.toDoubleOrNull() ?: return
        val mpp = parts.getOrNull(2)?.toDoubleOrNull()?.takeIf { it > 0.05 && it < 2000 } ?: return
        val size = (parts.getOrNull(3)?.toIntOrNull() ?: 400).coerceIn(64, MAX_SIZE)
        val app = context.applicationContext
        if (latest.getAndSet(Request(sourceNode, lat, lon, mpp, size)) != null) return // déjà en file
        executor.execute {
            val req = latest.getAndSet(null) ?: return@execute
            try {
                val bytes = render(app, req) ?: return@execute
                Wearable.getMessageClient(app).sendMessage(req.node, Constants.wearOsMapImagePath, bytes)
            } catch (e: Throwable) {
                Timber.w(e, "[wear-map] rendu impossible")
            }
        }
    }

    private fun render(context: Context, req: Request): ByteArray? {
        OsmConfig.init(context)
        val writer = cache ?: SqlTileWriter().also { cache = it }
        val online = OsmConfig.isOnline(context)

        val cosLat = cos(Math.toRadians(req.lat))
        // Zoom de tuile le plus proche de l'échelle demandée (les tuiles sont ensuite mises à l'échelle).
        val z = log2(EARTH_MPP_Z0 * cosLat / req.mpp).roundToInt().coerceIn(2, 18)
        val tileMpp = EARTH_MPP_Z0 * cosLat / (1 shl z)
        val scale = (tileMpp / req.mpp).toFloat() // pixels de sortie par pixel de tuile
        val worldPx = 256.0 * (1 shl z)
        val cx = (req.lon + 180.0) / 360.0 * worldPx
        val latRad = Math.toRadians(req.lat)
        val cy = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * worldPx
        val half = req.size / 2.0 / scale
        val tx0 = floor((cx - half) / 256).toInt()
        val tx1 = floor((cx + half) / 256).toInt()
        val ty0 = floor((cy - half) / 256).toInt().coerceAtLeast(0)
        val ty1 = floor((cy + half) / 256).toInt().coerceAtMost((1 shl z) - 1)

        val out = Bitmap.createBitmap(req.size, req.size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val style = MapStyle.load(context)
        canvas.drawColor(if (style == MapStyle.STANDARD) 0xFFE5E3DF.toInt() else 0xFF0B0D11.toInt())
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            if (style != MapStyle.STANDARD) {
                colorFilter = ColorMatrixColorFilter(MapStyle.nightMatrix(if (style == MapStyle.THEME) MapTheme.colors().accent else null))
            }
        }
        val n = 1 shl z
        var drawn = 0
        for (ty in ty0..ty1) for (tx in tx0..tx1) {
            val wx = ((tx % n) + n) % n
            val index = MapTileIndex.getTileIndex(z, wx, ty)
            val bmp = tile(writer, index, online) ?: continue
            val left = ((tx * 256.0 - cx) * scale + req.size / 2.0).toFloat()
            val top = ((ty * 256.0 - cy) * scale + req.size / 2.0).toFloat()
            canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), RectF(left, top, left + 256 * scale, top + 256 * scale), paint)
            drawn++
        }
        if (drawn == 0) {
            out.recycle()
            Timber.i("[wear-map] aucune tuile (hors ligne ?)")
            return null
        }

        var quality = 62
        var image: ByteArray
        do {
            val bos = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            out.compress(Bitmap.CompressFormat.WEBP, quality, bos)
            image = bos.toByteArray()
            quality -= 14
        } while (image.size > MAX_MESSAGE_BYTES - 64 && quality > 10)
        out.recycle()
        if (image.size > MAX_MESSAGE_BYTES - 64) return null

        val msg = ByteArrayOutputStream()
        DataOutputStream(msg).use {
            it.writeDouble(req.lat)
            it.writeDouble(req.lon)
            it.writeDouble(req.mpp)
            it.writeInt(req.size)
            it.write(image)
        }
        Timber.i("[wear-map] image %s z%d %d tuiles %d o", String.format(Locale.US, "%.5f,%.5f", req.lat, req.lon), z, drawn, image.size)
        return msg.toByteArray()
    }

    /** Tuile du cache de la carte du téléphone, sinon téléchargée (et mise en cache) si en ligne. */
    private fun tile(writer: SqlTileWriter, index: Long, online: Boolean): Bitmap? {
        var d: Drawable? = try { writer.loadTile(source, index) } catch (_: Exception) { null }
        if (d == null && online) {
            d = try {
                FastTileDownloader().downloadTile(index, 0, source.getTileURLString(index), writer, source)
            } catch (_: Exception) { null }
        }
        return (d as? BitmapDrawable)?.bitmap
    }
}
