package com.xtremwheel.euc.map

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.viewpager2.widget.ViewPager2
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.data.TripParser
import com.xtremwheel.euc.databinding.ActivityMapBinding
import com.xtremwheel.euc.utils.SomeUtil.getColorEx
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineDataSet
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import kotlinx.coroutines.*
import java.io.*

class MapActivity : AppCompatActivity() {

    private val mapAdapter by lazy { MapActivityAdapter(this) }
    private lateinit var viewPager: ViewPager2
    private lateinit var tabs: TabLayout
    private val viewModel: MapViewModel by viewModels()

    private val backgroundScope: CoroutineScope = CoroutineScope(Dispatchers.Default + Job())

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = applicationContext

        OsmConfig.init(context)

        val binding = ActivityMapBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewPager = binding.pager
        viewPager.apply {
            offscreenPageLimit = 10
            isUserInputEnabled = false
            adapter = mapAdapter
        }

        val tabNames: Array<String> = arrayOf(
            getString(R.string.map_map_tab_name),
            getString(R.string.map_statistics_tab_name),
            getString(R.string.map_values_tab_name)
        )

        tabs = binding.tabs
        // Thème actif : onglets (indicateur et texte sélectionné) et barre (couleurs seulement).
        MapTheme.colors().let { c ->
            MapTheme.styleActionBar(this, c)
            tabs.setSelectedTabIndicatorColor(c.accent)
            tabs.setTabTextColors(c.textDim, c.accent)
        }
        TabLayoutMediator(tabs, viewPager) { tab, position ->
            tab.text = tabNames[position]
        }.attach()

        val extras = intent.extras
            ?: kotlin.run {
                this.finish()
                return
            }

        // async
        backgroundScope.launch {
            val tripData = parseFile(extras)
            if (isDestroyed) {
                return@launch
            }

            MainScope().launch {
                viewModel.selectItem(tripData)
            }
        }
    }

    private fun parseFile(extras: Bundle): TripData {
        val title = extras.getString("title", "undefined")
        val path = extras.getString("path", "undefined")
        val uri = Uri.parse(extras.getString("uri", "undefined"))
        val tripData = TripData(title)
        val parsed = TripParser.parseFile(applicationContext, title, path, uri)
        val list = parsed.first
        val db = parsed.second
        tripData.errorMessage = TripParser.lastError
        if (tripData.errorMessage != "") {
            return tripData
        }

        val geoLine = list.filter {
            it.latitude != 0.0 && it.longitude != 0.0
        }.map { tick ->
            LogGeoPoint(tick.latitude, tick.longitude, tick.altitude).also {
                it.speed = tick.speed
                it.voltage = tick.voltage
                it.battery = tick.batteryLevel
                it.distance = tick.distance
                it.temperature = tick.temperature
                it.timeString = tick.timeString
            }
        }

        val chart1DataSets = listOf(
            LineDataSet(
                list.map { Entry(it.timePlusDayOfWeek, it.batteryLevel.toFloat()) },
                getString(R.string.battery)
            ).apply {
                color = getColorEx(R.color.stats_battery)
                setDrawCircles(false)
                axisDependency = YAxis.AxisDependency.LEFT
                lineWidth = 2f
            },
            LineDataSet(
                list.map { Entry(it.timePlusDayOfWeek, it.speed.toFloat()) },
                getString(R.string.speed)
            ).apply {
                color = getColorEx(R.color.stats_speed)
                setDrawCircles(false)
                axisDependency = YAxis.AxisDependency.LEFT
                lineWidth = 2f
            },
            LineDataSet(
                list.map { Entry(it.timePlusDayOfWeek, it.temperature.toFloat()) },
                getString(R.string.temperature)
            ).apply {
                color = getColorEx(R.color.stats_temp)
                setDrawCircles(false)
                axisDependency = YAxis.AxisDependency.RIGHT
                lineWidth = 2f
            })
        val chart2DataSets = listOf(
            LineDataSet(
                list.map { Entry(it.timePlusDayOfWeek, it.pwm.toFloat()) },
                getString(R.string.pwm)
            ).apply {
                color = getColorEx(R.color.stats_pwm)
                setDrawCircles(false)
                axisDependency = YAxis.AxisDependency.LEFT
                lineWidth = 2f
            },
            LineDataSet(
                list.map { Entry(it.timePlusDayOfWeek, it.voltage.toFloat()) },
                getString(R.string.voltage)
            ).apply {
                color = getColorEx(R.color.stats_voltage)
                setDrawCircles(false)
                axisDependency = YAxis.AxisDependency.LEFT
                lineWidth = 2f
            },
            LineDataSet(
                list.map { Entry(it.timePlusDayOfWeek, it.power.toFloat()) },
                getString(R.string.power)
            ).apply {
                color = getColorEx(R.color.stats_power)
                setDrawCircles(false)
                axisDependency = YAxis.AxisDependency.RIGHT
                lineWidth = 2f
            },
            LineDataSet(
                list.map { Entry(it.timePlusDayOfWeek, it.current.toFloat()) },
                getString(R.string.current)
            ).apply {
                color = getColorEx(R.color.stats_current)
                setDrawCircles(false)
                axisDependency = YAxis.AxisDependency.LEFT
                lineWidth = 2f
            })

        val result = tripData.copy(
            geoLine = geoLine,
            stats1 = chart1DataSets,
            stats2 = chart2DataSets,
            tripDb = db
        )
        if (geoLine.isEmpty()) {
            result.errorMessage = getString(R.string.error_this_file_without_gps, title)
        }
        return result
    }
}