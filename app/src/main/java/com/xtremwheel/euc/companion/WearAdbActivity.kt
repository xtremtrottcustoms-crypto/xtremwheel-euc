package com.xtremwheel.euc.companion

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.Html
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xtremwheel.euc.BuildConfig
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.databinding.ActivityRideStatsBinding
import com.xtremwheel.euc.map.MapTheme
import com.xtremwheel.euc.theme.ThemeBackgrounds
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.util.Locale

/**
 * Assistant « Installer sur la montre » : installation de l'app montre par le débogage sans fil,
 * directement depuis Xtremwheel (pas de Play Store, pas d'appli tierce, pas de fichier à choisir).
 * L'utilisateur active le débogage sans fil sur la montre et tape le code à 6 chiffres.
 */
class WearAdbActivity : AppCompatActivity() {
    private lateinit var binding: ActivityRideStatsBinding
    private lateinit var colors: MapTheme.Colors
    private val d by lazy { resources.displayMetrics.density }

    /** Derniers services vus sur le Wi-Fi (par type), pour l'association et la connexion. */
    private var pairing: WearAdb.Service? = null
    private var connectSvc: WearAdb.Service? = null

    private var job: Job? = null
    private var busy = false

    private lateinit var searchText: TextView
    private lateinit var codeField: EditText
    private lateinit var goButton: TextView
    private lateinit var directButton: TextView
    private lateinit var disableBox: CheckBox
    private lateinit var progressCard: LinearLayout
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var manualBox: LinearLayout
    private lateinit var manualHost: EditText
    private lateinit var manualPairPort: EditText
    private lateinit var manualConnectPort: EditText

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeBackgrounds.install(this)
        binding = ActivityRideStatsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.wear_adb_title)
        colors = MapTheme.colors()
        MapTheme.setupToolbar(this, binding.rideToolbar, colors)
        build()
        updateUi()
        // Recherche de la montre tant que l'écran est visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
              // La découverte réseau d'Android rate parfois l'apparition de l'écran du code (annonce
              // manquée, résolution bloquée) : tant qu'il n'est pas trouvé, on la relance toutes les 8 s.
              while (true) {
                withTimeoutOrNull(if (pairing == null) 8_000L else 60_000L) {
                WearAdb.discover(this@WearAdbActivity).collect { e ->
                    when (e) {
                        is WearAdb.Event.Found -> {
                            val s = e.service
                            Timber.i("[wear-adb] trouvé %s %s:%d", s.type, s.host, s.port)
                            if (s.isPairing) pairing = s else connectSvc = s
                        }
                        is WearAdb.Event.Lost -> {
                            Timber.i("[wear-adb] perdu %s %s", e.type, e.name)
                            // Écran du code fermé ou débogage coupé : ne plus viser un port fermé.
                            if (e.isPairing) { if (pairing?.name == e.name) pairing = null }
                            else if (connectSvc?.name == e.name) connectSvc = null
                        }
                    }
                    updateUi()
                }
                }
              }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ThemeBackgrounds.resume(this)
    }

    override fun onPause() {
        super.onPause()
        ThemeBackgrounds.pause(this)
    }

    // --- Écran ----------------------------------------------------------------------------------

    private fun build() {
        val root = binding.content
        root.removeAllViews()

        // 1. Sur la montre
        root.addView(card().apply {
            addView(title(getString(R.string.wear_adb_steps_title)))
            // Tutoriel vidéo (YouTube) : l'étape la plus technique de l'appli.
            addView(chip(getString(R.string.wear_tutorial_video), filled = false) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(com.xtremwheel.euc.utils.AppLinks.WEAR_TUTORIAL_URL)))
                } catch (_: Exception) { }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) })
            // Avertissement en tête : sans ça, la montre coupe son Wi-Fi et l'installation échoue.
            addView(html(getString(R.string.wear_adb_bt_warning)).apply {
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = 10 * d
                    setColor(ColorUtils.setAlphaComponent(this@WearAdbActivity.colors.accent, 0x2E))
                    setStroke(dp(2).coerceAtLeast(1), this@WearAdbActivity.colors.accent)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) })
            addView(html(getString(R.string.wear_adb_steps)))
        })

        // 2. Code d'association
        root.addView(card().apply {
            addView(title(getString(R.string.wear_adb_code_title)))
            searchText = text("", 13f, colors.textDim)
            addView(searchText)
            codeField = field(getString(R.string.wear_adb_code_hint), InputType.TYPE_CLASS_NUMBER).apply {
                textSize = 26f
                letterSpacing = 0.3f
                gravity = Gravity.CENTER
                filters = arrayOf(android.text.InputFilter.LengthFilter(6))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun afterTextChanged(s: Editable?) = updateUi()
                })
            }
            addView(codeField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) })
            disableBox = CheckBox(context).apply {
                text = getString(R.string.wear_adb_disable_after)
                setTextColor(Color.WHITE)
                textSize = 13f
                isChecked = true
                buttonTintList = android.content.res.ColorStateList.valueOf(colors.accent)
            }
            addView(disableBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) })
            goButton = chip(getString(R.string.wear_adb_go), true) { start(withCode = true) }
            addView(goButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
            directButton = chip(getString(R.string.wear_adb_direct), false) { start(withCode = false) }
            addView(directButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
        })

        // 3. Avancement
        progressCard = card().apply {
            addView(title(getString(R.string.wear_adb_progress_title)))
            progressText = text("", 14f, Color.WHITE)
            addView(progressText)
            progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progressTintList = android.content.res.ColorStateList.valueOf(colors.accent)
            }
            addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
            visibility = View.GONE
        }
        root.addView(progressCard)

        // 4. Aide et saisie manuelle
        root.addView(card().apply {
            addView(title(getString(R.string.wear_adb_trouble_title)))
            addView(html(getString(R.string.wear_adb_trouble)))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(chip(getString(R.string.wear_adb_wifi), false) { openWifi() })
            row.addView(chip(getString(R.string.wear_adb_manual), false) {
                manualBox.visibility = if (manualBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(8) })
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) })
            manualBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                addView(text(getString(R.string.wear_adb_manual_info), 12f, colors.textDim).apply { setPadding(0, dp(10), 0, 0) })
                manualHost = field(getString(R.string.wear_adb_manual_ip), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
                manualPairPort = field(getString(R.string.wear_adb_manual_pair_port), InputType.TYPE_CLASS_NUMBER)
                manualConnectPort = field(getString(R.string.wear_adb_manual_connect_port), InputType.TYPE_CLASS_NUMBER)
                listOf(manualHost, manualPairPort, manualConnectPort).forEach { f ->
                    f.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                        override fun afterTextChanged(s: Editable?) = updateUi()
                    })
                    addView(f, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(6) })
                }
            }
            addView(manualBox)
        })
    }

    private fun manualHostValue() = manualHost.text.toString().trim().takeIf { it.isNotEmpty() }
    private fun manualPairPortValue() = manualPairPort.text.toString().trim().toIntOrNull()
    private fun manualConnectPortValue() = manualConnectPort.text.toString().trim().toIntOrNull()

    /** Où s'associer : saisie manuelle prioritaire, sinon le service trouvé sur le Wi-Fi. */
    private fun pairTarget(): Pair<String, Int>? {
        val h = manualHostValue(); val p = manualPairPortValue()
        if (h != null && p != null) return h to p
        return pairing?.let { it.host to it.port }
    }

    private fun connectTarget(): Pair<String, Int>? {
        val h = manualHostValue(); val p = manualConnectPortValue()
        if (h != null && p != null) return h to p
        return connectSvc?.let { it.host to it.port }
    }

    private fun updateUi() {
        if (!::searchText.isInitialized) return
        searchText.text = when {
            pairing != null -> getString(R.string.wear_adb_found_pairing, pairing!!.host)
            connectSvc != null -> getString(R.string.wear_adb_found_connect, connectSvc!!.host)
            else -> getString(R.string.wear_adb_searching)
        }
        searchText.setTextColor(if (pairing != null || connectSvc != null) colors.accent else colors.textDim)
        val codeOk = codeField.text.length == 6
        // Actif dès que le code est complet : si la montre n'est pas encore repérée, on la cherche au clic.
        setEnabled(goButton, !busy && codeOk)
        // Déjà associé (installation précédente) : connexion directe, sans code.
        directButton.visibility = if (connectTarget() != null && pairTarget() == null) View.VISIBLE else View.GONE
        setEnabled(directButton, !busy)
        codeField.isEnabled = !busy
    }

    private fun setEnabled(v: View, enabled: Boolean) {
        v.isEnabled = enabled
        v.alpha = if (enabled) 1f else 0.4f
    }

    private fun showProgress(msg: String, color: Int = Color.WHITE, progress: Int? = null) {
        progressCard.visibility = View.VISIBLE
        progressText.text = msg
        progressText.setTextColor(color)
        progressBar.visibility = if (progress == null) View.GONE else View.VISIBLE
        if (progress != null) progressBar.progress = progress
        binding.root.post { progressCard.parent?.requestChildFocus(progressCard, progressCard) }
    }

    // --- Installation ---------------------------------------------------------------------------

    private fun start(withCode: Boolean) {
        if (busy) return
        val emb = WearAppInstaller.embedded(this)
        if (emb == null) {
            showProgress(getString(R.string.wear_app_no_embedded), ERROR)
            return
        }
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(codeField.windowToken, 0)
        busy = true
        updateUi()
        val code = codeField.text.toString()
        job = lifecycleScope.launch {
            try {
                var pairAt = pairTarget()
                if (withCode && pairAt == null) {
                    showProgress(getString(R.string.wear_adb_step_search))
                    pairAt = withTimeoutOrNull(20_000) {
                        var t: Pair<String, Int>? = null
                        while (t == null) { delay(300); t = pairTarget() }
                        t
                    } ?: throw Failure(getString(R.string.wear_adb_err_no_pairing))
                }
                if (withCode && pairAt != null) {
                    showProgress(getString(R.string.wear_adb_step_pair))
                    val ok = try {
                        WearAdb.pair(applicationContext, pairAt.first, pairAt.second, code)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Timber.w(e, "[wear-adb] association")
                        // Port refusé : l'écran du code n'est plus ouvert sur la montre (port périmé).
                        if (isRefused(e)) { pairing = null; throw Failure(getString(R.string.wear_adb_err_pair_closed)) }
                        throw Failure(pairError(e))
                    }
                    if (!ok) throw Failure(getString(R.string.wear_adb_err_code))
                    pairing = null
                    showProgress(getString(R.string.wear_adb_paired))
                }
                // Le port de connexion est annoncé par la montre ; il change à chaque activation du
                // débogage sans fil, et l'annonce peut arriver quelques secondes après l'association :
                // on réessaie pendant ~25 s en reprenant à chaque fois le dernier port annoncé.
                showProgress(getString(R.string.wear_adb_step_connect))
                var connected = false
                var lastError: Exception? = null
                withTimeoutOrNull(25_000) {
                    while (!connected) {
                        val target = connectTarget()
                        if (target == null) { delay(300); continue }
                        try {
                            connected = WearAdb.connect(applicationContext, target.first, target.second)
                            if (!connected) throw Failure(getString(R.string.wear_adb_err_not_paired))
                        } catch (e: AdbPairingRequiredException) {
                            throw Failure(getString(R.string.wear_adb_err_not_paired))
                        } catch (e: Failure) {
                            throw e
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Timber.w(e, "[wear-adb] connexion %s:%d", target.first, target.second)
                            lastError = e
                            if (!isNetwork(e)) throw Failure(networkError(e))
                            // Port périmé : l'oublier et attendre la nouvelle annonce.
                            if (isRefused(e) && manualConnectPortValue() == null) connectSvc = null
                            delay(1500)
                        }
                    }
                }
                if (!connected) throw Failure(
                    if (lastError == null) getString(R.string.wear_adb_err_no_connect) else getString(R.string.wear_adb_err_network))

                showProgress(getString(R.string.wear_adb_step_install, 0), progress = 0)
                var last = -1
                val error = try {
                    WearAdb.install(applicationContext, emb.file) { p ->
                        val pct = (p * 100).toInt()
                        if (pct != last) {
                            last = pct
                            runOnUiThread { showProgress(getString(R.string.wear_adb_step_install, pct), progress = pct) }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.w(e, "[wear-adb] installation")
                    e.localizedMessage ?: e.javaClass.simpleName
                }
                if (error != null) throw Failure(installError(error))

                showProgress(getString(R.string.wear_adb_step_launch))
                WearAdb.launch(applicationContext, BuildConfig.APPLICATION_ID)
                if (disableBox.isChecked) WearAdb.disableWirelessDebugging(applicationContext)
                else WearAdb.disconnect(applicationContext)
                showProgress(getString(R.string.wear_adb_done, emb.versionName), colors.accent)
                codeField.text.clear()
            } catch (f: Failure) {
                WearAdb.disconnect(applicationContext)
                showProgress(f.message ?: "", ERROR)
            } catch (e: CancellationException) {
                WearAdb.disconnect(applicationContext)
                throw e
            } catch (e: Exception) {
                Timber.e(e, "[wear-adb]")
                WearAdb.disconnect(applicationContext)
                showProgress(getString(R.string.wear_adb_err_generic, e.localizedMessage ?: e.javaClass.simpleName), ERROR)
            } finally {
                busy = false
                if (!isDestroyed) updateUi()
            }
        }
    }

    private class Failure(msg: String) : Exception(msg)

    private fun isNetwork(e: Throwable?): Boolean {
        var c = e
        while (c != null) {
            if (c is ConnectException || c is NoRouteToHostException || c is SocketTimeoutException) return true
            c = c.cause
        }
        return false
    }

    private fun isRefused(e: Throwable?): Boolean {
        var c = e
        while (c != null) {
            if (c is ConnectException && c.message?.contains("ECONNREFUSED") == true) return true
            c = c.cause
        }
        return false
    }

    private fun networkError(e: Exception) =
        if (isNetwork(e)) getString(R.string.wear_adb_err_network)
        else getString(R.string.wear_adb_err_generic, e.localizedMessage ?: e.javaClass.simpleName)

    /** Échec d'association : réseau, sinon code faux ou expiré (le dialogue montre a changé). */
    private fun pairError(e: Exception) =
        if (isNetwork(e)) getString(R.string.wear_adb_err_network) else getString(R.string.wear_adb_err_code)

    private fun installError(raw: String) = when {
        raw.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || raw.contains("signatures do not match") ->
            getString(R.string.wear_adb_err_signature)
        raw.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") -> getString(R.string.wear_adb_err_storage)
        raw.contains("INSTALL_FAILED_VERSION_DOWNGRADE") -> getString(R.string.wear_adb_err_downgrade)
        raw.contains("INSTALL_FAILED_OLDER_SDK") -> getString(R.string.wear_adb_err_old)
        else -> getString(R.string.wear_adb_err_install, raw)
    }

    private fun openWifi() {
        try { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } catch (_: Exception) { }
    }

    // --- Vues -----------------------------------------------------------------------------------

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

    private fun html(s: String) = text("", 13f, Color.WHITE).apply {
        @Suppress("DEPRECATION")
        text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY) else Html.fromHtml(s)
        setLineSpacing(0f, 1.15f)
    }

    private fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        isSingleLine = true
        setTextColor(Color.WHITE)
        setHintTextColor(colors.textDim)
        textSize = 15f
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = 10 * d
            setColor(0x33000000)
            setStroke(dp(1).coerceAtLeast(1), this@WearAdbActivity.colors.panelStroke)
        }
    }

    private fun chip(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(14), dp(9), dp(14), dp(9))
        background = GradientDrawable().apply {
            cornerRadius = 18 * d
            if (filled) setColor(this@WearAdbActivity.colors.accent) else setStroke(dp(1).coerceAtLeast(1), this@WearAdbActivity.colors.panelStroke)
        }
        val darkText = ColorUtils.calculateLuminance(colors.accent) > 0.45
        setTextColor(if (!filled) colors.accent else if (darkText) 0xFF0A0C10.toInt() else Color.WHITE)
        setOnClickListener { if (isEnabled) onClick() }
    }

    companion object {
        private const val ERROR = 0xFFFF6B6B.toInt()
    }
}
