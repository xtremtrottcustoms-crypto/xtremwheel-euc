package com.xtremwheel.euc.companion

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Html
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.databinding.ActivityRideStatsBinding
import com.xtremwheel.euc.map.MapTheme
import com.xtremwheel.euc.theme.ThemeBackgrounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Réglages › Montres › « Application montre Wear OS » : état de la montre, mise à jour en un
 * geste, et assistant de première installation.
 */
class WearAppActivity : AppCompatActivity() {
    private lateinit var binding: ActivityRideStatsBinding
    private lateinit var colors: MapTheme.Colors
    private val d by lazy { resources.displayMetrics.density }

    private var status: WearAppInstaller.Status? = null
    private var sending = false
    private var progress = -1f
    private var sendResult: String? = null
    private var sendDone = false

    private val storagePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) saveToDownloads()
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeBackgrounds.install(this)
        binding = ActivityRideStatsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.wear_app_title)
        colors = MapTheme.colors()
        MapTheme.setupToolbar(this, binding.rideToolbar, colors)
        refresh(autoSend = intent.getBooleanExtra(EXTRA_AUTO_SEND, false))
    }

    override fun onResume() {
        super.onResume()
        ThemeBackgrounds.resume(this)
    }

    override fun onPause() {
        super.onPause()
        ThemeBackgrounds.pause(this)
    }

    private fun refresh(autoSend: Boolean = false) {
        status = null
        render()
        lifecycleScope.launch {
            val s = WearAppInstaller.check(applicationContext)
            status = s
            render()
            if (autoSend && s is WearAppInstaller.Status.Outdated) send(s.nodeId)
        }
    }

    private fun send(nodeId: String) {
        if (sending) return
        sending = true; progress = 0f; sendResult = null; sendDone = false
        render()
        lifecycleScope.launch {
            var last = 0
            val error = WearAppInstaller.sendToWatch(applicationContext, nodeId) { p ->
                val pct = (p * 100).toInt()
                if (pct != last) {
                    last = pct
                    runOnUiThread { progress = p; render() }
                }
            }
            sending = false; sendDone = true; sendResult = error
            render()
        }
    }

    private fun render() {
        val root = binding.content
        root.removeAllViews()
        val s = status
        val emb = WearAppInstaller.embedded(this)

        // --- État de la montre ---
        root.addView(card().apply {
            addView(title(getString(R.string.wear_app_watch)))
            addView(text(statusText(s), 14f, Color.WHITE))
            when {
                sending -> addView(text(getString(R.string.wear_app_sending, (progress * 100).toInt()), 13f, colors.accent).also { it.setPadding(0, dp(8), 0, 0) })
                sendDone && sendResult == null -> addView(text(getString(R.string.wear_app_sent), 13f, colors.accent).also { it.setPadding(0, dp(8), 0, 0) })
                sendDone -> addView(text(getString(R.string.wear_app_send_failed, sendResult), 13f, 0xFFFF6B6B.toInt()).also { it.setPadding(0, dp(8), 0, 0) })
            }
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            when (s) {
                is WearAppInstaller.Status.Outdated ->
                    row.addView(chip(getString(R.string.wear_app_update), true, enabled = !sending) { send(s.nodeId) })
                is WearAppInstaller.Status.UpToDate ->
                    row.addView(chip(getString(R.string.wear_app_resend), false, enabled = !sending) { send(s.nodeId) })
                else -> Unit
            }
            if (s != null && !sending) row.addView(chip(getString(R.string.wear_app_check), false) { refresh() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = if (row.childCount > 0) dp(8) else 0 })
            if (row.childCount > 0) addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) })
        })

        // --- Première installation ---
        if (emb != null) root.addView(card().apply {
            addView(title(getString(R.string.wear_app_first_title)))
            addView(text(getString(R.string.wear_adb_open_info), 13f, colors.textDim))
            addView(chip(getString(R.string.wear_adb_open), true) {
                startActivity(Intent(this@WearAppActivity, WearAdbActivity::class.java))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) })
            addView(text(getString(R.string.wear_adb_other).uppercase(Locale.FRANCE), 12f, colors.textDim, bold = true)
                .apply { setPadding(0, dp(16), 0, dp(4)) })
            addView(text(getString(R.string.wear_app_first_info), 12f, colors.textDim))
            addView(chip(getString(R.string.wear_app_save), false) { saveToDownloads() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(8) })
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(chip(getString(R.string.wear_app_help), false) { showHelp() })
            row.addView(chip(getString(R.string.wear_app_share), false) { share() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = dp(8) })
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
        })

        // --- Version embarquée ---
        root.addView(card().apply {
            addView(text(
                if (emb != null) getString(R.string.wear_app_embedded, emb.versionName, emb.versionCode)
                else getString(R.string.wear_app_no_embedded), 12f, colors.textDim))
        })
    }

    private fun statusText(s: WearAppInstaller.Status?): String = when (s) {
        null -> getString(R.string.wear_app_searching)
        WearAppInstaller.Status.NoEmbedded -> getString(R.string.wear_app_no_embedded)
        WearAppInstaller.Status.Unavailable -> getString(R.string.wear_app_unavailable)
        WearAppInstaller.Status.NoWatch -> getString(R.string.wear_app_no_watch)
        is WearAppInstaller.Status.NotInstalled -> getString(R.string.wear_app_not_installed, s.watch)
        is WearAppInstaller.Status.Outdated -> getString(R.string.wear_app_outdated, s.watch, s.watchVersion, s.embedded)
        is WearAppInstaller.Status.UpToDate -> getString(R.string.wear_app_up_to_date, s.watch, s.watchVersion)
    }

    private fun saveToDownloads() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try { Result.success(WearAppInstaller.saveToDownloads(applicationContext)) } catch (e: Exception) { Result.failure(e) }
            }
            result.onSuccess { name ->
                AlertDialog.Builder(this@WearAppActivity)
                    .setTitle(R.string.wear_app_saved_title)
                    .setMessage(getString(R.string.wear_app_saved, name))
                    .setPositiveButton(R.string.wear_app_help) { _, _ -> showHelp() }
                    .setNegativeButton(android.R.string.ok, null)
                    .show()
            }.onFailure {
                Toast.makeText(this@WearAppActivity, getString(R.string.wear_app_save_failed, it.localizedMessage ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun share() {
        val uri = WearAppInstaller.shareUri(this) ?: return
        val send = Intent(Intent.ACTION_SEND).setType(WearAppInstaller.APK_MIME)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.wear_app_share)))
    }

    private fun showHelp() {
        @Suppress("DEPRECATION")
        val msg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            Html.fromHtml(getString(R.string.wear_app_help_steps, WearAppInstaller.FILE_NAME), Html.FROM_HTML_MODE_LEGACY)
        else Html.fromHtml(getString(R.string.wear_app_help_steps, WearAppInstaller.FILE_NAME))
        AlertDialog.Builder(this)
            .setTitle(R.string.wear_app_help_title)
            .setMessage(msg)
            .setPositiveButton(R.string.wear_app_open_store) { _, _ -> openStore() }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    private fun openStore() {
        val q = Uri.encode("Wear Installer 2")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$q")))
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$q&c=apps")))
            } catch (_: ActivityNotFoundException) { }
        }
    }

    private fun dp(v: Int) = (v * d).toInt()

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

    private fun chip(label: String, filled: Boolean, enabled: Boolean = true, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = GradientDrawable().apply {
            cornerRadius = 16 * d
            if (filled) setColor(this@WearAppActivity.colors.accent) else setStroke(dp(1).coerceAtLeast(1), this@WearAppActivity.colors.panelStroke)
        }
        val darkText = ColorUtils.calculateLuminance(colors.accent) > 0.45
        setTextColor(if (!filled) colors.accent else if (darkText) 0xFF0A0C10.toInt() else Color.WHITE)
        alpha = if (enabled) 1f else 0.4f
        isEnabled = enabled
        setOnClickListener { onClick() }
    }

    companion object {
        const val EXTRA_AUTO_SEND = "auto_send"
    }
}
