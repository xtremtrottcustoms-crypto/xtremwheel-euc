package com.xtremwheel.euc.map

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.databinding.ActivityRideStatsBinding
import com.xtremwheel.euc.theme.ThemeBackgrounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.modules.SqlTileWriter
import java.io.File
import java.util.Locale

/**
 * Cartes hors ligne.
 *
 * Le règlement des serveurs OpenStreetMap interdit d'y télécharger des zones entières (osmdroid
 * le bloque d'ailleurs pour cette source). L'application propose donc :
 *  - le cache des tuiles déjà vues (agrandi), utilisé automatiquement sans réseau ;
 *  - l'import de fichiers de carte (.mbtiles, .sqlite, .zip, .gemf) copiés dans le dossier
 *    osmdroid de l'application : le fournisseur de tuiles standard d'osmdroid les lit avant
 *    de télécharger (prise en compte à la prochaine ouverture d'une carte).
 */
class OfflineMapsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityRideStatsBinding
    private lateinit var colors: MapTheme.Colors
    private val d by lazy { resources.displayMetrics.density }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) import(uri)
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OsmConfig.init(this)
        ThemeBackgrounds.install(this)
        binding = ActivityRideStatsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.offline_title)
        colors = MapTheme.colors()
        MapTheme.setupToolbar(this, binding.rideToolbar, colors)
    }

    override fun onResume() {
        super.onResume()
        ThemeBackgrounds.resume(this)
        render()
    }

    override fun onPause() {
        super.onPause()
        ThemeBackgrounds.pause(this)
    }

    private fun dp(v: Int) = (v * d).toInt()

    private fun baseDir(): File = Configuration.getInstance().osmdroidBasePath

    private fun archives(): List<File> =
        baseDir().listFiles()?.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in EXTENSIONS }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }.orEmpty()

    private fun render() {
        lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) { archives() }
            val tiles = withContext(Dispatchers.IO) {
                try { SqlTileWriter().let { w -> w.getRowCount(null).also { w.onDetach() } } } catch (e: Exception) { -1L }
            }
            val root = binding.content
            root.removeAllViews()
            root.addView(card().apply {
                addView(text(getString(R.string.offline_info), 13f, colors.textDim))
                addView(chip(getString(R.string.offline_import), true) { picker.launch(arrayOf("*/*")) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(12) })
            })
            root.addView(card().apply {
                addView(title(getString(R.string.offline_files)))
                if (files.isEmpty()) addView(text(getString(R.string.offline_none), 13f, colors.textDim))
                files.forEach { f ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(8), 0, dp(8))
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(text(f.name, 14f, Color.WHITE, bold = true))
                            addView(text(size(f.length()), 12f, colors.textDim))
                        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(chip(getString(R.string.ride_delete), false) { confirmDelete(f) })
                    })
                }
            })
            root.addView(card().apply {
                addView(text(getString(R.string.offline_cache,
                    if (tiles >= 0) resources.getQuantityString(R.plurals.offline_tiles, tiles.toInt().coerceAtMost(Int.MAX_VALUE), tiles) else "—"),
                    14f, Color.WHITE))
                addView(chip(getString(R.string.offline_clear_cache), false) { clearCache() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(10) })
            })
        }
    }

    private fun import(uri: Uri) {
        val name = displayName(uri)?.replace('/', '_') ?: "carte"
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in EXTENSIONS) {
            Toast.makeText(this, R.string.offline_bad_type, Toast.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    val target = File(baseDir(), name)
                    val tmp = File(baseDir(), "$name.part")
                    contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { input.copyTo(it, 64 * 1024) }
                    } ?: return@withContext "?"
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) return@withContext "?"
                    null
                } catch (e: Exception) {
                    e.localizedMessage ?: e.javaClass.simpleName
                }
            }
            Toast.makeText(this@OfflineMapsActivity,
                if (error == null) getString(R.string.offline_imported, name) else getString(R.string.offline_import_failed, error),
                Toast.LENGTH_LONG).show()
            render()
        }
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    } ?: uri.lastPathSegment

    private fun confirmDelete(f: File) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.offline_delete_confirm, f.name))
            .setPositiveButton(R.string.ride_delete) { _, _ -> f.delete(); render() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun clearCache() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                try { SqlTileWriter().let { it.purgeCache(); it.onDetach() } } catch (_: Exception) { }
            }
            Toast.makeText(this@OfflineMapsActivity, R.string.offline_cache_cleared, Toast.LENGTH_SHORT).show()
            render()
        }
    }

    private fun size(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f Go", bytes / 1024.0 / 1024 / 1024)
        bytes >= 1024L * 1024 -> String.format(Locale.getDefault(), "%.1f Mo", bytes / 1024.0 / 1024)
        else -> String.format(Locale.getDefault(), "%.0f Ko", bytes / 1024.0)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MapTheme.panelBackground(context, colors)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(10) }
    }

    private fun title(s: String) = text(s.uppercase(Locale.FRANCE), 13f, colors.accent, bold = true).apply {
        letterSpacing = 0.08f; setPadding(0, 0, 0, dp(6))
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun chip(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = 16 * d
            if (filled) setColor(this@OfflineMapsActivity.colors.accent) else setStroke(dp(1).coerceAtLeast(1), this@OfflineMapsActivity.colors.panelStroke)
        }
        val darkText = ColorUtils.calculateLuminance(colors.accent) > 0.45
        setTextColor(if (!filled) colors.accent else if (darkText) 0xFF0A0C10.toInt() else Color.WHITE)
        setOnClickListener { onClick() }
    }

    companion object {
        private val EXTENSIONS = setOf("mbtiles", "sqlite", "zip", "gemf")
    }
}
