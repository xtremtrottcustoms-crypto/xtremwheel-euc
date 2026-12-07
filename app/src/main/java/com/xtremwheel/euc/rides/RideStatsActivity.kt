package com.xtremwheel.euc.rides

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.databinding.ActivityRideStatsBinding
import com.xtremwheel.euc.map.MapTheme
import com.xtremwheel.euc.theme.ThemeBackgrounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Rappels d'entretien enregistrés dans les préférences de l'application. */
object MaintenanceStore {
    private const val PREFS = "xtremwheel_maintenance"
    private const val KEY = "items"

    fun load(context: Context): List<MaintenanceItem> =
        MaintenanceCodec.decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, items: List<MaintenanceItem>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, MaintenanceCodec.encode(items)).apply()
    }
}

/** Statistiques globales : totaux par période, records, kilomètres par roue et entretien. */
class RideStatsActivity : AppCompatActivity() {
    private val appConfig: AppConfig by inject()
    private lateinit var binding: ActivityRideStatsBinding
    private lateinit var colors: MapTheme.Colors
    private lateinit var fmt: RideFormat
    private var rides: List<RideSummary> = emptyList()
    private var period = RidePeriod.MONTH
    private val d by lazy { resources.displayMetrics.density }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeBackgrounds.install(this)
        binding = ActivityRideStatsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.ride_stats_title)
        colors = MapTheme.colors()
        fmt = RideFormat(this, appConfig.useMph)
        MapTheme.setupToolbar(this, binding.rideToolbar, colors)
        savedInstanceState?.getInt(KEY_PERIOD)?.let { period = RidePeriod.entries.getOrElse(it) { RidePeriod.MONTH } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PERIOD, period.ordinal)
    }

    override fun onResume() {
        super.onResume()
        ThemeBackgrounds.resume(this)
        lifecycleScope.launch {
            rides = withContext(Dispatchers.IO) { RideStore.list(this@RideStatsActivity) }
            render()
        }
    }

    override fun onPause() {
        super.onPause()
        ThemeBackgrounds.pause(this)
    }

    private fun dp(v: Int) = (v * d).toInt()

    private fun render() {
        val root = binding.content
        root.removeAllViews()
        if (rides.isEmpty()) {
            root.addView(card().apply { addView(dimText(getString(R.string.ride_stats_empty), 14f)) })
        } else {
            root.addView(totalsCard())
            root.addView(recordsCard())
            root.addView(wheelsCard())
        }
        root.addView(maintenanceCard())
    }

    // --- Totaux ---------------------------------------------------------------------------------

    private fun totalsCard() = card().apply {
        addView(title(R.string.ride_stats_totals))
        val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(RidePeriod.WEEK to R.string.ride_period_week, RidePeriod.MONTH to R.string.ride_period_month,
            RidePeriod.YEAR to R.string.ride_period_year, RidePeriod.ALL to R.string.ride_period_all).forEach { (p, label) ->
            chips.addView(chip(getString(label), p == period) { period = p; render() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        }
        addView(chips)
        val t = RideTotals.totals(rides, RideTotals.periodStart(period, System.currentTimeMillis()))
        addView(grid(listOf(
            getString(R.string.ride_stats_count) to t.count.toString(),
            getString(R.string.ride_stat_distance) to fmt.distance(t.distanceM),
            getString(R.string.ride_stat_duration) to fmt.duration(t.durationMs),
            getString(R.string.ride_stat_avg) to fmt.speed(t.avgMovingKmh),
            getString(R.string.ride_stat_elevation) to "+${fmt.altitude(t.elevationGainM)}",
            getString(R.string.ride_stat_moving) to fmt.duration(t.movingMs),
        ), firstAccent = true))
    }

    // --- Records --------------------------------------------------------------------------------

    private fun recordsCard() = card().apply {
        addView(title(R.string.ride_stats_records))
        val r = RideTotals.records(rides)
        r.longest?.let { addView(rideRow(R.string.ride_record_longest, fmt.distance(it.stats.distanceM), it)) }
        r.fastest?.let { addView(rideRow(R.string.ride_record_fastest, fmt.speed(it.stats.topKmh), it)) }
        r.longestTime?.let { addView(rideRow(R.string.ride_record_longest_time, fmt.duration(it.stats.durationMs), it)) }
        r.mostClimb?.let { addView(rideRow(R.string.ride_record_climb, "+${fmt.altitude(it.stats.elevationGainM)}", it)) }
    }

    private fun rideRow(label: Int, value: String, ride: RideSummary) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        isClickable = true
        setOnClickListener { startActivity(RideReviewActivity.intent(this@RideStatsActivity, ride.id)) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(dimText(getString(label), 12f))
            val date = SimpleDateFormat("d MMM yyyy", Locale.FRANCE).format(Date(ride.stats.startTime))
            addView(TextView(context).apply {
                text = "${ride.name} · $date"; textSize = 12f; setTextColor(Color.WHITE); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context).apply {
            text = value; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(colors.accent)
            setPadding(dp(8), 0, 0, 0)
        })
    }

    // --- Par roue -------------------------------------------------------------------------------

    private fun wheelsCard() = card().apply {
        addView(title(R.string.ride_stats_wheels))
        RideTotals.perWheel(rides).forEach { (wheel, t) ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, dp(6))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply {
                        text = wheel.ifEmpty { getString(R.string.ride_stats_no_wheel) }
                        textSize = 14f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
                    })
                    addView(dimText(getString(R.string.ride_stats_rides_count, t.count) + " · " + fmt.duration(t.durationMs), 12f))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(context).apply {
                    text = fmt.distance(t.distanceM); textSize = 17f; setTypeface(typeface, Typeface.BOLD)
                    setTextColor(colors.accent)
                })
            })
        }
    }

    // --- Entretien ------------------------------------------------------------------------------

    private fun kmFor(wheel: String) = RideTotals.distanceFor(rides, wheel) / 1000.0

    private fun maintenanceCard() = card().apply {
        addView(title(R.string.ride_maint_title))
        addView(dimText(getString(R.string.ride_maint_hint), 12f))
        val items = MaintenanceStore.load(context)
        if (items.isEmpty()) addView(dimText(getString(R.string.ride_maint_empty), 13f).apply { setPadding(0, dp(8), 0, 0) })
        items.forEach { addView(maintenanceRow(it)) }
        addView(chip(getString(R.string.ride_maint_add), false) { editMaintenance() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
    }

    private fun maintenanceRow(item: MaintenanceItem) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(10), 0, dp(4))
        val total = kmFor(item.wheel)
        val due = item.isDue(total)
        val warn = 0xFFE53935.toInt()
        isLongClickable = true
        setOnLongClickListener { confirmDeleteMaintenance(item); true }
        setOnClickListener { editMaintenance(item) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = item.name + if (item.wheel.isNotEmpty()) " · ${item.wheel}" else ""
                    textSize = 14f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
                })
                addView(TextView(context).apply {
                    val left = (item.intervalKm - item.sinceKm(total)).coerceAtLeast(0.0)
                    text = getString(R.string.ride_maint_status, fmt.distance(item.sinceKm(total) * 1000),
                        fmt.distance(item.intervalKm * 1000)) + " · " +
                        if (due) getString(R.string.ride_maint_due) else getString(R.string.ride_maint_left, fmt.distance(left * 1000))
                    textSize = 12f
                    setTextColor(if (due) warn else colors.textDim)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(chip(getString(R.string.ride_maint_done), due) { markDone(item) })
        })
        addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = (item.progress(total).coerceIn(0.0, 1.0) * 1000).toInt()
            progressTintList = ColorStateList.valueOf(if (due) warn else colors.accent)
            progressBackgroundTintList = ColorStateList.valueOf(0x40FFFFFF)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)).apply { topMargin = dp(6) })
    }

    private fun markDone(item: MaintenanceItem) {
        val list = MaintenanceStore.load(this).map { if (it.id == item.id) it.copy(doneAtKm = kmFor(it.wheel)) else it }
        MaintenanceStore.save(this, list)
        Toast.makeText(this, getString(R.string.ride_maint_reset, item.name), Toast.LENGTH_SHORT).show()
        render()
    }

    private fun confirmDeleteMaintenance(item: MaintenanceItem) {
        AlertDialog.Builder(this)
            .setTitle(R.string.ride_maint_delete)
            .setMessage(getString(R.string.ride_maint_delete_confirm, item.name))
            .setPositiveButton(R.string.ride_delete) { _, _ ->
                MaintenanceStore.save(this, MaintenanceStore.load(this).filterNot { it.id == item.id })
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Ajout (ou modification de [existing]) d'un rappel : nom, intervalle en km, roue. */
    private fun editMaintenance(existing: MaintenanceItem? = null) {
        val wheels = listOf("") + rides.map { it.wheel }.filter { it.isNotEmpty() }.distinct()
        val name = EditText(this).apply {
            hint = getString(R.string.ride_maint_name); isSingleLine = true
            setText(existing?.name.orEmpty())
        }
        val interval = EditText(this).apply {
            hint = getString(R.string.ride_maint_interval)
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(existing?.intervalKm?.toInt()?.toString().orEmpty())
        }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
                wheels.map { it.ifEmpty { getString(R.string.ride_maint_all_wheels) } })
            setSelection(wheels.indexOf(existing?.wheel.orEmpty()).coerceAtLeast(0))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(name); addView(interval)
            if (wheels.size > 1) addView(spinner)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.ride_maint_title)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val n = name.text.toString().trim()
                val km = interval.text.toString().toDoubleOrNull() ?: 0.0
                if (n.isEmpty() || km <= 0) return@setPositiveButton
                val wheel = if (wheels.size > 1) wheels.getOrElse(spinner.selectedItemPosition) { "" } else ""
                val list = MaintenanceStore.load(this).toMutableList()
                if (existing == null) {
                    list += MaintenanceItem(System.currentTimeMillis().toString(), n, km, wheel, kmFor(wheel))
                } else {
                    val i = list.indexOfFirst { it.id == existing.id }
                    // Changement de roue : le compteur repart de zéro pour la nouvelle roue.
                    val done = if (wheel == existing.wheel) existing.doneAtKm else kmFor(wheel)
                    if (i >= 0) list[i] = existing.copy(name = n, intervalKm = km, wheel = wheel, doneAtKm = done)
                }
                MaintenanceStore.save(this, list)
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- Éléments visuels -----------------------------------------------------------------------

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MapTheme.panelBackground(context, colors)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(10) }
    }

    private fun title(res: Int) = TextView(this).apply {
        text = getString(res).uppercase(Locale.FRANCE)
        textSize = 13f
        letterSpacing = 0.08f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(colors.accent)
        setPadding(0, 0, 0, dp(8))
    }

    private fun dimText(s: String, size: Float) = TextView(this).apply {
        text = s; textSize = size; setTextColor(colors.textDim)
    }

    private fun chip(label: String, selected: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = 16 * d
            if (selected) setColor(this@RideStatsActivity.colors.accent) else setStroke(dp(1).coerceAtLeast(1), this@RideStatsActivity.colors.panelStroke)
        }
        val darkText = ColorUtils.calculateLuminance(colors.accent) > 0.45
        setTextColor(if (!selected) colors.accent else if (darkText) 0xFF0A0C10.toInt() else Color.WHITE)
        setOnClickListener { onClick() }
    }

    private fun grid(cells: List<Pair<String, String>>, firstAccent: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        cells.chunked(3).forEachIndexed { r, row ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
                row.forEachIndexed { i, (label, value) ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(dimText(label, 11f))
                        addView(TextView(context).apply {
                            text = value; textSize = 17f; setTypeface(typeface, Typeface.BOLD)
                            setTextColor(if (firstAccent && r == 0 && i == 1) colors.accent else Color.WHITE)
                        })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                repeat(3 - row.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            })
        }
    }

    companion object {
        private const val KEY_PERIOD = "period"
    }
}
