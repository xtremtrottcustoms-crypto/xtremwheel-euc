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
    /** Micro direct, écoute en boucle et haut-parleur pour l'assistant du téléphone. */
    private lateinit var voice: com.xtremwheel.euc.voice.WatchVoice

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupViews()
        voice = com.xtremwheel.euc.voice.WatchVoice(this).also {
            it.googleInput = { startVoiceInput() }
            it.mode = getSharedPreferences(PREFS, MODE_PRIVATE).getString(Constants.wearOsVoiceModeData, "auto") ?: "auto"
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setupAmbient()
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
        readCurrentData()
        voice.registerChannel()
        voice.onResume()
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
        voice.onPause()
        voice.unregisterChannel()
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
        mMainRecyclerAdapter.gaugeStyle = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(Constants.wearOsGaugeStyleData, 0)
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
                    voice.sendCaps()
                    showAToast("connected!")
                    vibrate(this, longArrayOf(0, 100))
                }
                Constants.wearOsFinishMessage -> finish()
                Constants.wearOsVoiceStartMessage -> voice.startOnce()
                Constants.wearOsVoiceLoopOnMessage -> voice.startLoop()
                Constants.wearOsVoiceLoopOffMessage -> voice.stopLoop()
                Constants.wearOsSpeakStopMessage -> voice.stopPlayer(sendDone = true)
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

    private fun applyData(map: DataMap, alarms: Boolean = true) {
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
            if (inAmbient) updateAmbientView()
            if (alarms && (wd.alarmTemp || wd.alarmSpeed || wd.alarmCurrent)) {
                vibrate(this, longArrayOf(0, 500, 50, 300))
                showAToast(
                    getString(when {
                        wd.alarmTemp -> R.string.alarm_temperature
                        wd.alarmCurrent -> R.string.alarm_current
                        else -> R.string.alarm_speed
                    })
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
        // Appli active poignet baissé (réglage du téléphone) : pris en compte en relançant l'écran.
        if (map.containsKey(Constants.wearOsKeepActiveData)) {
            val keep = map.getBoolean(Constants.wearOsKeepActiveData, true)
            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
            if (prefs.getBoolean(KEY_KEEP_ACTIVE, true) != keep) {
                prefs.edit().putBoolean(KEY_KEEP_ACTIVE, keep).apply()
                if (keep != (ambientObserver != null)) recreate()
            }
        }
        // Méthode d'écoute de la montre (réglage du téléphone).
        if (map.containsKey(Constants.wearOsVoiceModeData)) {
            val mode = map.getString(Constants.wearOsVoiceModeData, "auto") ?: "auto"
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(Constants.wearOsVoiceModeData, mode).apply()
            if (::voice.isInitialized) voice.mode = mode
        }
        // Style du compteur choisi sur le téléphone (même dessin que le compteur du téléphone).
        if (map.containsKey(Constants.wearOsGaugeStyleData)) {
            val style = map.getInt(Constants.wearOsGaugeStyleData, 0)
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(Constants.wearOsGaugeStyleData, style).apply()
            if (::mMainRecyclerAdapter.isInitialized) mMainRecyclerAdapter.gaugeStyle = style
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
            newAdapter.gaugeStyle = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(Constants.wearOsGaugeStyleData, 0)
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

    /**
     * Relit les dernières données envoyées par le téléphone (heure, météo, valeurs) : sinon, une
     * montre ouverte après l'envoi reste vide jusqu'au prochain changement. Sans alarme rejouée.
     */
    private fun readCurrentData() {
        val uri = android.net.Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME)
            .path(Constants.wearOsDataItemPath).build()
        Wearable.getDataClient(this).getDataItems(uri, DataClient.FILTER_LITERAL)
            .addOnSuccessListener { items ->
                try {
                    items.map { DataMapItem.fromDataItem(it).dataMap }
                        .maxByOrNull { it.getLong(Constants.wearOsTimestampData, 0L) }
                        ?.let { applyData(it, alarms = false) }
                } catch (e: Exception) {
                    android.util.Log.w("XwWear", "données illisibles", e)
                } finally {
                    items.release()
                }
            }
    }

    // region Toujours affiché (poignet baissé)
    /**
     * Poignet baissé : au lieu d'être mise en pause (retour au cadran), l'appli passe en affichage
     * simplifié et économe (vitesse en blanc sur noir) ; elle reste active, donc l'écoute et la voix
     * de la montre continuent. Nécessite « Écran toujours allumé » sur la montre.
     */
    private var ambientObserver: androidx.wear.ambient.AmbientLifecycleObserver? = null
    private var inAmbient = false
    private var ambientLayer: android.widget.LinearLayout? = null
    private var ambientSpeed: android.widget.TextView? = null
    private var ambientInfo: android.widget.TextView? = null

    private val ambientCallback = object : androidx.wear.ambient.AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: androidx.wear.ambient.AmbientLifecycleObserver.AmbientDetails) {
            inAmbient = true
            themeBackground()?.stop()
            ambientLayer?.visibility = android.view.View.VISIBLE
            updateAmbientView()
        }

        override fun onUpdateAmbient() {
            updateAmbientView()
        }

        override fun onExitAmbient() {
            inAmbient = false
            ambientLayer?.visibility = android.view.View.GONE
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) themeBackground()?.start()
            mMainRecyclerAdapter.updateScreen()
        }
    }

    private fun setupAmbient() {
        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_KEEP_ACTIVE, true)) return
        try {
            val speed = android.widget.TextView(this).apply {
                setTextColor(android.graphics.Color.WHITE)
                textSize = 60f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.CENTER
            }
            val info = android.widget.TextView(this).apply {
                setTextColor(0xFFAAAAAA.toInt())
                textSize = 16f
                gravity = android.view.Gravity.CENTER
            }
            val layer = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setBackgroundColor(android.graphics.Color.BLACK)
                isClickable = true // rien ne passe aux pages dessous
                visibility = android.view.View.GONE
                addView(speed)
                addView(info)
            }
            binding.root.addView(layer, android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
            ambientLayer = layer
            ambientSpeed = speed
            ambientInfo = info
            ambientObserver = androidx.wear.ambient.AmbientLifecycleObserver(this, ambientCallback).also {
                lifecycle.addObserver(it)
            }
        } catch (e: Exception) {
            android.util.Log.w("XwWear", "mode toujours affiché indisponible", e)
        }
    }

    private fun updateAmbientView() {
        ambientSpeed?.text = String.format(Locale.FRANCE, "%.0f", wd.speed.value)
        // Unité lisible (« kmh » reçu du téléphone → « km/h »), heure de la montre (le téléphone
        // n'envoie l'heure qu'avec la roue) et batterie de la roue si elle est connue.
        val unit = if (wd.mainUnit.contains("mph", ignoreCase = true)) "mph" else "km/h"
        val time = java.text.SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date())
        ambientInfo?.text = listOf(unit, time, if (wd.battery > 0) "${wd.battery} %" else "")
            .filter { it.isNotBlank() }.joinToString("  ·  ")
    }
    // endregion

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
        if (requestCode == com.xtremwheel.euc.voice.WatchVoice.REQUEST_MIC) {
            voice.onPermissionResult(grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
            return
        }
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
        private const val KEY_KEEP_ACTIVE = "keep_active"
        private const val REQUEST_LOCATION = 41
    }
}
