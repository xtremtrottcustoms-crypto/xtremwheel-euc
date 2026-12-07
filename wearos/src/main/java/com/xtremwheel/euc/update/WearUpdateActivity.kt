package com.xtremwheel.euc.update

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.xtremwheel.euc.R

/**
 * Écran montre « Mise à jour » : propose d'installer l'APK reçu du téléphone.
 * Si l'autorisation « installer des applis » manque, ouvre d'abord le réglage.
 */
class WearUpdateActivity : FragmentActivity() {
    private lateinit var message: TextView
    private var askedPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Proposé automatiquement une seule fois par fichier reçu (retour = plus tard).
        WearUpdate.dismiss(this)
        val d =resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val accent = 0xFF00E5FF.toInt()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // Marges larges : écran rond.
            setPadding(dp(24), dp(28), dp(24), dp(36))
        }
        column.addView(TextView(this).apply {
            text = getString(R.string.wear_update_title)
            textSize = 16f
            setTextColor(accent)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        message = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(10))
        }
        column.addView(message)
        fun button(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setTextColor(if (filled) Color.BLACK else accent)
            background = GradientDrawable().apply {
                cornerRadius = 22 * d
                if (filled) setColor(accent) else setStroke(dp(1).coerceAtLeast(1), accent)
            }
            setOnClickListener { onClick() }
        }
        val lp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(6) } }
        column.addView(button(getString(R.string.wear_update_install), true) { install() }, lp())
        column.addView(button(getString(R.string.wear_update_later), false) {
            WearUpdate.dismiss(this)
            finish()
        }, lp())
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isVerticalScrollBarEnabled = false
            addView(column)
        })
    }

    override fun onResume() {
        super.onResume()
        if (!WearUpdate.hasPending(this, ignoreDismissed = true)) {
            finish()
            return
        }
        message.text = getString(R.string.wear_update_ready, WearUpdate.pendingVersionName(this))
        // Retour du réglage d'autorisation : on enchaîne sur l'installation.
        if (askedPermission && WearUpdate.canInstall(this)) {
            askedPermission = false
            WearUpdate.install(this)
        }
    }

    private fun install() {
        if (!WearUpdate.canInstall(this) && WearUpdate.openInstallPermission(this)) {
            askedPermission = true
            message.text = getString(R.string.wear_update_allow)
            return
        }
        WearUpdate.install(this)
    }
}
