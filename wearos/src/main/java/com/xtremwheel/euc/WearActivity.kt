package com.xtremwheel.euc

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xtremwheel.euc.databinding.ActivityWearBinding
import com.xtremwheel.euc.utils.CommonUtils.Companion.messagePath
import com.xtremwheel.euc.utils.CommonUtils.Companion.sendMessage
import com.xtremwheel.euc.utils.CommonUtils.Companion.vibrate
import com.google.android.gms.wearable.*
import com.xtremwheel.euc.shared.Constants
import com.xtremwheel.euc.shared.WearPage
import com.xtremwheel.euc.trace.TraceTracker
import com.xtremwheel.euc.shared.theme.AnimatedThemeBackground
import com.xtremwheel.euc.shared.theme.ThemeSpec
import java.util.*


class WearActivity : FragmentActivity(),
        MessageClient.OnMessageReceivedListener,
        DataClient.OnDataChangedListener {

    private lateinit var recyclerView: RecyclerView
    private lateinit var mMainRecyclerAdapter: MainRecyclerAdapter
    private var wd = WearData()
    private var toast: Toast? = null
    private lateinit var binding: ActivityWearBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupViews()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        vibrate(this, longArrayOf(0, 100))
        // for test
//        Timer().scheduleAtFixedRate(object : TimerTask() {
//            override fun run() {
//                wd.temperature = (Math.random() * 100).toInt()
//                wd.speed = (Math.random() * 50)
//                wd.maxSpeed = 60
//                wd.distance = (Math.random() * 5000).toLong()
//                mMainRecyclerAdapter.updateScreen()
//            }
//        }, 1000, 200)
    }

    override fun onResume() {
        super.onResume()
        Wearable.getDataClient(this).addListener(this)
        Wearable.getMessageClient(this).addListener(this)
        readCurrentPages()
        // Mise à jour reçue du téléphone pendant que l'app était fermée : la proposer une fois.
        if (com.xtremwheel.euc.update.WearUpdate.hasPending(this)) {
            startActivity(android.content.Intent(this, com.xtremwheel.euc.update.WearUpdateActivity::class.java))
        }
        themeBackground()?.let {
            it.setAnimationEnabled(AnimatedThemeBackground.shouldAnimate(this))
            it.start()
        }
        isResumedNow = true
        updateTrace()
    }

    override fun onPause() {
        super.onPause()
        isResumedNow = false
        // Veille / écran éteint / cadran affiché : l'animation s'arrête.
        themeBackground()?.stop()
        // Écran Trace : la localisation s'arrête quand l'app n'est plus affichée (batterie).
        TraceTracker.stop()
        Wearable.getMessageClient(this).removeListener(this)
        Wearable.getDataClient(this).removeListener(this)
    }

    private fun setupViews() {
        // Dernières pages reçues du téléphone (l'écran Trace est disponible dès le lancement).
        val savedPages = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PAGES, "").orEmpty()
        val pages = WearPage.deserialize(savedPages).takeIf { savedPages.isNotEmpty() && it.isNotEmpty() }
            ?: (WearPage.Main and WearPage.Voltage)
        mMainRecyclerAdapter = MainRecyclerAdapter(pages, wd).also { wireTrace(it) }
        binding = ActivityWearBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyTheme(getSharedPreferences(PREFS, MODE_PRIVATE).getInt(Constants.wearOsThemeData, 0))
        recyclerView = binding.recyclerView.apply {
            // Aligns the first and last items on the list vertically centered on the screen.
            isEdgeItemsCenteringEnabled = true
            isVerticalScrollBarEnabled = true

            // Improves performance because we know changes in content do not change the layout size of
            // the RecyclerView.
            setHasFixedSize(true)

            layoutManager = LinearLayoutManager(this@WearActivity)
            adapter = mMainRecyclerAdapter
            keepScreenOn = true
        }
    }

    private fun showAToast(message: String?) {
        toast?.cancel()
        toast = Toast.makeText(this, message, Toast.LENGTH_SHORT)
        toast?.show()
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == Constants.wearOsMapImagePath) {
            com.xtremwheel.euc.trace.TraceMap.onImage(messageEvent.data)
            return
        }
        if (messageEvent.path == messagePath) {
            when (messageEvent.data.toString(Charsets.UTF_8)) {
                // TODO: Localization
                Constants.wearOsPingMessage -> {
                    sendMessage(this, Constants.wearOsPongMessage)
                    showAToast("connected!")
                    vibrate(this, longArrayOf(0, 100))
                }
                Constants.wearOsFinishMessage -> finish()
                Constants.wearOsVoiceStartMessage -> startVoiceInput()
                Constants.wearOsLimiterOnMessage -> {
                    vibrate(this, longArrayOf(0, 60))
                    showAToast("25 km/h")
                }
                Constants.wearOsLimiterOffMessage -> {
                    vibrate(this, longArrayOf(0, 40, 80, 40))
                    showAToast("Vitesse normale")
                }
                Constants.wearOsLimiterFailMessage -> showAToast("Bridage impossible")
                else -> {
                    val text = messageEvent.data.toString(Charsets.UTF_8)
                    if (text.startsWith(Constants.wearOsTapResultPrefix)) {
                        // Réponse du téléphone à un geste : vibration courte + message discret.
                        val parts = text.removePrefix(Constants.wearOsTapResultPrefix).split("|", limit = 2)
                        val success = parts.getOrNull(0) == "1"
                        vibrate(this, if (success) longArrayOf(0, 50) else longArrayOf(0, 30, 60, 30, 60, 30))
                        parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { showAToast(it) }
                    } else {
                        showAToast("Unknown message: $text")
                    }
                }
            }
        }
    }

    private fun applyData(map: DataMap) {
        try {
            wd.apply {
                speed.apply {
                    value = map.getDouble(Constants.wearOsSpeedData)
                    max = map.getDouble(Constants.wearOsMaxSpeedData, max)
                }
                voltage.apply {
                    value = map.getDouble(Constants.wearOsVoltageData)
                }
                current.apply {
                    value = map.getDouble(Constants.wearOsCurrentData)
                    max = map.getDouble(Constants.wearOsMaxCurrentData, max)
                }
                pwm.apply {
                    value = map.getDouble(Constants.wearOsPWMData)
                    max = map.getDouble(Constants.wearOsMaxPWMData, max)
                }
                temperature.apply {
                    value = map.getDouble(Constants.wearOsTemperatureData)
                    max = map.getDouble(Constants.wearOsMaxTemperatureData, max)
                }
                power.apply {
                    value = map.getDouble(Constants.wearOsPowerData)
                    max = map.getDouble(Constants.wearOsMaxPowerData, max)
                }
                distance = map.getDouble(Constants.wearOsDistanceData, 0.0)
                battery = map.getInt(Constants.wearOsBatteryData)
                batteryLowest = map.getInt(Constants.wearOsBatteryLowData)
                mainUnit = map.getString(Constants.wearOsUnitData, "kmh")
                currentOnDial = map.getBoolean(Constants.wearOsCurrentOnDialData)
                val alarmInt = map.getInt(Constants.wearOsAlarmData)
                alarmSpeed = alarmInt and 1 == 1
                alarmCurrent = alarmInt and 2 == 1
                alarmTemp = alarmInt and 4 == 1
                timeStamp = map.getLong(Constants.wearOsTimestampData)
                timeString = map.getString(Constants.wearOsTimeStringData, "waiting...")
                weather = map.getString(Constants.wearOsWeatherData, "")
                alarmFactor1 = map.getInt(Constants.wearOsAlarmFactor1Data, 80)
                alarmFactor2 = map.getInt(Constants.wearOsAlarmFactor2Data, 90)
            }
            mMainRecyclerAdapter.updateScreen()
            if (wd.alarmTemp || wd.alarmSpeed || wd.alarmCurrent) {
                vibrate(this, longArrayOf(0, 500, 50, 300))
                // TODO: localization
                showAToast(
                    when {
                        wd.alarmTemp -> "temperature"
                        wd.alarmCurrent -> "current"
                        else -> "speed"
                    }
                )
            }
        } catch (ex: Exception) {
        }
    }

    // region Thème (synchronisé depuis le téléphone)
    private fun themeBackground() = binding.root.background as? AnimatedThemeBackground

    private fun watchImage(spec: ThemeSpec) = when (spec) {
        ThemeSpec.Carbon -> R.drawable.watch_bg_carbon
        ThemeSpec.Fire -> R.drawable.watch_bg_fire
        ThemeSpec.Ice -> R.drawable.watch_bg_ice
        ThemeSpec.Inferno -> R.drawable.watch_bg_inferno
        ThemeSpec.Batman -> R.drawable.watch_bg_batman
        ThemeSpec.Gold -> R.drawable.watch_bg_gold
        ThemeSpec.Toxic -> R.drawable.watch_bg_toxic
        ThemeSpec.Synthwave -> R.drawable.watch_bg_synthwave
        ThemeSpec.Thunder -> R.drawable.watch_bg_thunder
        ThemeSpec.Abyss -> R.drawable.watch_bg_abyss
        ThemeSpec.Chrome -> R.drawable.watch_bg_chrome
        ThemeSpec.Sunset -> R.drawable.watch_bg_sunset
        ThemeSpec.McWheeler -> R.drawable.watch_bg_mcwheeler
    }

    /** Thème d'origine : fond et filigrane d'origine. Autres thèmes : fond rond animé. */
    private fun applyTheme(themeId: Int) {
        val spec = ThemeSpec.fromId(themeId)
        if (::mMainRecyclerAdapter.isInitialized) mMainRecyclerAdapter.theme = spec
        val current = themeBackground()
        if (current?.spec == spec && (spec != null || current == null)) return
        current?.stop()
        if (spec == null) {
            binding.root.background = null
            binding.watermark.visibility = android.view.View.VISIBLE
            return
        }
        val bg = AnimatedThemeBackground(resources, watchImage(spec), spec, forWatch = true)
        bg.setAnimationEnabled(AnimatedThemeBackground.shouldAnimate(this))
        binding.root.background = bg
        binding.watermark.visibility = android.view.View.GONE
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) bg.start()
    }
    // endregion

    private fun updatePages(map: DataMap) {
        if (map.containsKey(Constants.wearOsThemeData)) {
            val themeId = map.getInt(Constants.wearOsThemeData, 0)
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(Constants.wearOsThemeData, themeId).apply()
            applyTheme(themeId)
        }
        val pagesString = map.getString(Constants.wearOsPagesV2Data)
            ?: map.getString(Constants.wearOsPagesData, "")
        if (pagesString != "") {
            val newPages = WearPage.deserialize(pagesString)
            if (newPages.isEmpty()) return
            // Mêmes pages (relecture à l'ouverture) : on garde la liste, donc la page affichée.
            if (::mMainRecyclerAdapter.isInitialized && mMainRecyclerAdapter.pages == newPages) return
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_PAGES, pagesString).apply()
            val newAdapter = MainRecyclerAdapter(newPages, wd).also { wireTrace(it) }
            newAdapter.theme = ThemeSpec.fromId(getSharedPreferences(PREFS, MODE_PRIVATE).getInt(Constants.wearOsThemeData, 0))
            recyclerView.swapAdapter(newAdapter, false)
            mMainRecyclerAdapter = newAdapter
            updateTrace()
        }
    }

    // region Micro de la montre (assistant vocal du téléphone)
    private val voiceInput = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val phrases = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS).orEmpty()
            .map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }
        if (phrases.isEmpty()) {
            showAToast(getString(R.string.voice_nothing_heard))
            return@registerForActivityResult
        }
        sendMessage(this, Constants.wearOsVoiceTextPrefix + phrases.joinToString("\n"))
    }

    /** Saisie vocale de Wear OS (micro de la montre) ; le texte part au téléphone qui l'exécute. */
    private fun startVoiceInput() {
        val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_prompt))
        }
        val hasMic = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_MICROPHONE)
        if (!hasMic || intent.resolveActivity(packageManager) == null) {
            sendMessage(this, Constants.wearOsVoiceUnavailableMessage)
            return
        }
        try {
            sendMessage(this, Constants.wearOsVoiceAckMessage)
            vibrate(this, longArrayOf(0, 30))
            voiceInput.launch(intent)
        } catch (e: Exception) {
            sendMessage(this, Constants.wearOsVoiceUnavailableMessage)
        }
    }
    // endregion

    /**
     * Relit le thème et les pages actuellement synchronisés par le téléphone : un changement fait
     * pendant que l'app montre était fermée ou en veille (écouteur retiré) n'est sinon jamais reçu.
     */
    private fun readCurrentPages() {
        val uri = android.net.Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME)
            .path(Constants.wearOsPagesItemPath).build()
        Wearable.getDataClient(this).getDataItems(uri, DataClient.FILTER_LITERAL)
            .addOnSuccessListener { items ->
                try {
                    // Le plus récent (s'il y a eu plusieurs téléphones) d'après l'horodatage envoyé.
                    items.map { DataMapItem.fromDataItem(it).dataMap }
                        .maxByOrNull { it.getLong(Constants.wearOsTimestampData, 0L) }
                        ?.let { updatePages(it) }
                } catch (e: Exception) {
                    android.util.Log.w("XwWear", "pages/thème illisibles", e)
                } finally {
                    items.release()
                }
            }
    }

    // region Écran Trace
    private var permissionAsked = false
    private var isResumedNow = false

    private fun wireTrace(adapter: MainRecyclerAdapter) {
        adapter.onTraceRequestPermission = { requestLocation() }
        adapter.onTraceFeedback = { msg ->
            vibrate(this, longArrayOf(0, 40))
            showAToast(msg)
        }
    }

    private fun requestLocation() {
        permissionAsked = true
        requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
    }

    /** Suivi de position seulement si la page Trace est affichée dans la liste et l'app visible. */
    private fun updateTrace() {
        val wanted = ::mMainRecyclerAdapter.isInitialized && mMainRecyclerAdapter.pages.contains(WearPage.Trace)
        if (!wanted) { TraceTracker.stop(); return }
        // (Pendant onResume, le cycle de vie n'est pas encore RESUMED : on suit notre propre état.)
        if (!isResumedNow) return
        if (TraceTracker.hasPermission(this)) TraceTracker.start(this)
        else if (!permissionAsked) requestLocation()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION) {
            updateTrace()
            mMainRecyclerAdapter.updateScreen()
        }
    }
    // endregion

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        dataEvents.forEach { event ->
            when(event.type) {
                DataEvent.TYPE_CHANGED -> {
                    val dataItem = event.dataItem
                    when (dataItem.uri.path) {
                        Constants.wearOsDataItemPath ->
                            applyData(DataMapItem.fromDataItem(dataItem).dataMap)
                        Constants.wearOsPagesItemPath ->
                            // Jamais de plantage sur des réglages reçus (sinon plus de thème ni de pages).
                            try { updatePages(DataMapItem.fromDataItem(dataItem).dataMap) } catch (e: Exception) {
                                android.util.Log.w("XwWear", "pages/thème illisibles", e)
                            }
                    }
                }
            }
        }
    }

    companion object {
        private const val PREFS = "xtremwheel_wear_theme"
        private const val KEY_PAGES = "pages"
        private const val REQUEST_LOCATION = 41
    }
}
