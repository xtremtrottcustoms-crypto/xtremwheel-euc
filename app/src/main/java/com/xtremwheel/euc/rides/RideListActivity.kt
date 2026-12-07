package com.xtremwheel.euc.rides

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.databinding.ActivityRideListBinding
import com.xtremwheel.euc.databinding.ItemRideBinding
import com.xtremwheel.euc.map.MapTheme
import com.xtremwheel.euc.theme.ThemeBackgrounds
import com.xtremwheel.euc.utils.FileUtil
import com.xtremwheel.euc.utils.MathsUtil
import com.xtremwheel.euc.views.TripAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** « Mes parcours » : parcours enregistrés depuis la carte, du plus récent au plus ancien. */
class RideListActivity : AppCompatActivity() {
    private val appConfig: AppConfig by inject()
    private lateinit var binding: ActivityRideListBinding
    private lateinit var colors: MapTheme.Colors
    private lateinit var fmt: RideFormat
    private val adapter = Adapter()
    private var logAdapter: TripAdapter? = null
    private var showLogs = false
    private var rideCount = 0
    private var logCount = 0

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeBackgrounds.install(this)
        binding = ActivityRideListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.ride_list_title)
        colors = MapTheme.colors()
        fmt = RideFormat(this, appConfig.useMph)
        MapTheme.setupToolbar(this, binding.rideToolbar, colors)
        binding.rideList.layoutManager = LinearLayoutManager(this)
        binding.rideList.adapter = adapter
        binding.logList.layoutManager = LinearLayoutManager(this)
        showLogs = savedInstanceState?.getBoolean(KEY_LOGS) ?: intent.getBooleanExtra(EXTRA_LOGS, false)
        binding.tabRides.setOnClickListener { selectTab(false) }
        binding.tabLogs.setOnClickListener { selectTab(true) }
        binding.maintBanner.background = MapTheme.panelBackground(this, colors.copy(panelStroke = 0xFFE53935.toInt()))
        binding.maintBanner.setOnClickListener { startActivity(Intent(this, RideStatsActivity::class.java)) }
        selectTab(showLogs)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LOGS, showLogs)
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menuInflater.inflate(R.menu.ride_list, menu)
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_stats -> startActivity(Intent(this, RideStatsActivity::class.java))
            R.id.action_offline -> startActivity(Intent(this, com.xtremwheel.euc.map.OfflineMapsActivity::class.java))
            android.R.id.home -> finish()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    override fun onResume() {
        super.onResume()
        ThemeBackgrounds.resume(this)
        reload()
    }

    override fun onPause() {
        super.onPause()
        ThemeBackgrounds.pause(this)
    }

    /** Un seul historique : parcours GPS de la carte, ou journaux CSV de la roue (page Trajets). */
    private fun selectTab(logs: Boolean) {
        showLogs = logs
        styleTab(binding.tabRides, !logs)
        styleTab(binding.tabLogs, logs)
        binding.rideList.isVisible = !logs
        binding.logList.isVisible = logs
        if (logs && logAdapter == null) loadLogs()
        updateEmpty()
    }

    private fun styleTab(tab: android.widget.TextView, selected: Boolean) {
        val d = resources.displayMetrics.density
        tab.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 20 * d
            if (selected) setColor(this@RideListActivity.colors.accent) else {
                setColor(this@RideListActivity.colors.panel)
                setStroke((1 * d).toInt().coerceAtLeast(1), this@RideListActivity.colors.panelStroke)
            }
        }
        val darkText = androidx.core.graphics.ColorUtils.calculateLuminance(colors.accent) > 0.45
        tab.setTextColor(when {
            !selected -> colors.textDim
            darkText -> 0xFF0A0C10.toInt()
            else -> android.graphics.Color.WHITE
        })
    }

    private fun updateEmpty() {
        binding.emptyText.setText(if (showLogs) R.string.ride_logs_empty else R.string.ride_list_empty)
        binding.emptyText.isVisible = if (showLogs) logAdapter != null && logCount == 0 else rideCount == 0
    }

    private fun loadLogs() {
        lifecycleScope.launch {
            val trips = withContext(Dispatchers.IO) {
                try { FileUtil.fillTrips(this@RideListActivity) } catch (e: Exception) { ArrayList() }
            }
            logCount = trips.size
            val a = logAdapter
            if (a == null) {
                logAdapter = TripAdapter(this@RideListActivity, trips).also { binding.logList.adapter = it }
            } else {
                a.updateTrips(trips)
            }
            updateEmpty()
        }
    }

    private fun reload() {
        lifecycleScope.launch {
            val rides = withContext(Dispatchers.IO) { RideStore.list(this@RideListActivity) }
            adapter.items = rides
            adapter.notifyDataSetChanged()
            rideCount = rides.size
            updateEmpty()
            // Rappels d'entretien arrivés à échéance.
            val due = MaintenanceStore.load(this@RideListActivity)
                .filter { it.isDue(RideTotals.distanceFor(rides, it.wheel) / 1000.0) }
            binding.maintBanner.isVisible = due.isNotEmpty()
            binding.maintBanner.text = getString(R.string.ride_maint_banner, due.joinToString(", ") { it.name })
        }
        if (logAdapter != null) loadLogs()
    }

    private inner class Holder(val b: ItemRideBinding) : RecyclerView.ViewHolder(b.root)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        var items: List<RideSummary> = emptyList()
        private val dateFormat = SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.FRANCE)

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemRideBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(h: Holder, position: Int) {
            val r = items[position]
            val t = r.stats
            h.b.root.background = MapTheme.panelBackground(this@RideListActivity, colors)
            h.b.rideName.text = r.name
            h.b.rideMain.setTextColor(colors.accent)
            h.b.rideMain.text = getString(R.string.ride_main_line, fmt.duration(t.durationMs), fmt.distance(t.distanceM))
            val date = dateFormat.format(Date(t.startTime)).replaceFirstChar { it.uppercase() }
            val wheel = if (r.wheel.isNotEmpty()) " · ${r.wheel}" else ""
            h.b.rideSub.text = getString(R.string.ride_list_sub, date, fmt.speed(t.avgMovingKmh), fmt.speed(t.topKmh)) + wheel
            h.b.rideMenu.imageTintList = android.content.res.ColorStateList.valueOf(colors.textDim)
            h.b.root.setOnClickListener { startActivity(RideReviewActivity.intent(this@RideListActivity, r.id)) }
            h.b.rideMenu.setOnClickListener { v ->
                PopupMenu(this@RideListActivity, v).apply {
                    menu.add(0, 1, 0, R.string.ride_export)
                    menu.add(0, 2, 1, R.string.ride_rename)
                    menu.add(0, 3, 2, R.string.ride_delete)
                    setOnMenuItemClickListener {
                        when (it.itemId) {
                            1 -> RideActions.export(this@RideListActivity, r.id)
                            2 -> RideActions.rename(this@RideListActivity, r) { reload() }
                            3 -> RideActions.delete(this@RideListActivity, r) { reload() }
                        }
                        true
                    }
                }.show()
            }
        }
    }

    companion object {
        private const val KEY_LOGS = "show_logs"
        /** Ouvrir directement l'onglet des journaux roue. */
        const val EXTRA_LOGS = "show_logs"
    }
}

/** Actions communes à la liste et à la revue d'un parcours. */
object RideActions {
    fun export(activity: AppCompatActivity, id: String) {
        activity.lifecycleScope.launch {
            val uri = withContext(Dispatchers.IO) {
                try { RideStore.exportGpx(activity, id) } catch (e: Exception) { null }
            }
            if (uri == null) {
                Toast.makeText(activity, R.string.ride_export_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(share, activity.getString(R.string.ride_export)))
        }
    }

    /** Ouvre le journal CSV de la roue enregistré pendant le parcours (relecture d'origine). */
    fun openLog(activity: AppCompatActivity, fileName: String) {
        activity.lifecycleScope.launch {
            val trip = withContext(Dispatchers.IO) {
                try {
                    FileUtil.fillTrips(activity).firstOrNull { it.fileName == fileName || it.title == fileName }
                } catch (e: Exception) { null }
            }
            if (trip == null) {
                Toast.makeText(activity, R.string.ride_log_not_found, Toast.LENGTH_LONG).show()
                return@launch
            }
            activity.startActivity(Intent(activity, com.xtremwheel.euc.map.MapActivity::class.java).apply {
                putExtra("uri", trip.uri.toString())
                putExtra("path", trip.pathLegacyAndroid)
                putExtra("title", trip.title)
            })
        }
    }

    fun rename(activity: Activity, ride: RideSummary, done: (String) -> Unit) {
        val input = EditText(activity).apply {
            setText(ride.name)
            setSelectAllOnFocus(true)
            isSingleLine = true
        }
        val pad = MathsUtil.dpToPx(activity, 20)
        val box = FrameLayout(activity).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        AlertDialog.Builder(activity)
            .setTitle(R.string.ride_rename)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    RideStore.rename(activity, ride.id, name)
                    done(name)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun delete(activity: Activity, ride: RideSummary, done: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.ride_delete)
            .setMessage(activity.getString(R.string.ride_delete_confirm, ride.name))
            .setPositiveButton(R.string.ride_delete) { _, _ ->
                RideStore.delete(activity, ride.id)
                done()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
