package com.xtremwheel.euc.companion

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.WheelData
import com.xtremwheel.euc.utils.Alarms
import com.xtremwheel.euc.utils.SomeUtil
import com.xtremwheel.euc.utils.SpeedLimiter
import com.xtremwheel.euc.utils.TapActions
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.xtremwheel.euc.shared.Constants
import com.xtremwheel.euc.shared.serialize
import kotlinx.coroutines.*
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.*


class WearOs(var context: Context): MessageClient.OnMessageReceivedListener, SharedPreferences.OnSharedPreferenceChangeListener, KoinComponent {
    private val appConfig: AppConfig by inject()
    private val backgroundScope: CoroutineScope = CoroutineScope(Dispatchers.Default + Job())
    private var isConnected = false
    private var sendPingJob: Job

    fun sendUpdateData() {
        if (!isConnected) {
            sendMessage(Constants.wearOsPingMessage)
            return
        }
        val wd = WheelData.getInstance()
        val dataRequest = PutDataMapRequest.create(Constants.wearOsDataItemPath)
        dataRequest.dataMap.apply {
            putDouble(Constants.wearOsSpeedData, wd.speedDouble)
            putDouble(Constants.wearOsMaxSpeedData, wd.topSpeed.toDouble())
            putDouble(Constants.wearOsVoltageData, wd.voltageDouble)
            putDouble(Constants.wearOsCurrentData, wd.currentDouble)
            putDouble(Constants.wearOsMaxCurrentData, wd.maxCurrentDouble)
            putDouble(Constants.wearOsMaxCurrentData, wd.maxPhaseCurrentDouble)
            putDouble(Constants.wearOsPowerData, wd.powerDouble)
            putDouble(Constants.wearOsMaxPowerData, wd.maxPowerDouble)
            putDouble(Constants.wearOsPWMData, wd.calculatedPwm)
            putDouble(Constants.wearOsMaxPWMData, wd.maxPwm)
            putDouble(Constants.wearOsTemperatureData, wd.temperature.toDouble())
            putDouble(Constants.wearOsMaxTemperatureData, wd.maxTemp.toDouble())
            putInt(Constants.wearOsBatteryData,wd.batteryLevel)
            putInt(Constants.wearOsBatteryLowData, wd.batteryLowestLevel)
            putDouble(Constants.wearOsDistanceData, wd.distanceDouble)
            putString(Constants.wearOsUnitData,
                    if (appConfig.useMph)
                        context.getString(R.string.mph)
                    else
                        context.getString(R.string.kmh))
            putBoolean(Constants.wearOsCurrentOnDialData, appConfig.valueOnDial == "1")
            putInt(Constants.wearOsAlarmData, Alarms.alarm)
            putLong(Constants.wearOsTimestampData, wd.lastLifeData)
            val sdf = SimpleDateFormat("HH:mm", Locale.US)
            putString(Constants.wearOsTimeStringData, sdf.format(Date(wd.lastLifeData)))
            // Météo compacte (vide si désactivée ou pas encore reçue → rien n'est affiché sur la montre)
            val weather = com.xtremwheel.euc.weather.WeatherService.current
            putString(Constants.wearOsWeatherData,
                if (weather == null) ""
                else com.xtremwheel.euc.weather.WeatherFormat.main(weather, appConfig.useFahrenheit) +
                        if (weather.isStale) " ⏱" else "")
            putInt(Constants.wearOsAlarmFactor1Data, appConfig.alarmFactor1)
            putInt(Constants.wearOsAlarmFactor2Data, appConfig.alarmFactor2)
        }
        val request = dataRequest.asPutDataRequest()
        request.setUrgent()
        Wearable.getDataClient(context).putDataItem(request)
            .addOnFailureListener {
                Timber.e("[wear] %s", it.localizedMessage)
            }
    }

    fun stop() {
        sendMessage(Constants.wearOsFinishMessage)
        removeMessageListener()
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(this)
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == Constants.wearOsMapRequestPath) {
            // Écran Trace de la montre : fond de carte dessiné ici et renvoyé en image.
            WearMapRenderer.onRequest(context, messageEvent.sourceNodeId, messageEvent.data.toString(Charsets.UTF_8))
            return
        }
        if (messageEvent.path == Constants.wearOsDataMessagePath) {
            val text = messageEvent.data.toString(Charsets.UTF_8)
            if (text.startsWith(Constants.wearOsVoiceTextPrefix)) {
                // Phrase reconnue par le micro de la montre : même traitement qu'une écoute du téléphone.
                watchVoiceDone()
                val hypotheses = text.removePrefix(Constants.wearOsVoiceTextPrefix).split('\n').filter { it.isNotBlank() }
                com.xtremwheel.euc.voice.VoiceCommands.handleExternal(context, hypotheses) { heard ->
                    sendMessage(Constants.wearOsTapResultPrefix + (if (heard) "1" else "0") + "|" +
                        (hypotheses.firstOrNull() ?: "").replace("|", "/"))
                }
                return
            }
            when (text) {
                // TODO: localization
                Constants.wearOsPongMessage  -> {
                    Toast.makeText(context,"Montre Wear OS connectée avec succès !", Toast.LENGTH_LONG).show()
                    isConnected = true
                    sendUpdatePages()
                    sendPingJob.cancel()
                }
                Constants.wearOsHornMessage -> SomeUtil.playBeep()
                Constants.wearOsLightMessage -> WheelData.getInstance().adapter?.switchFlashlight()
                Constants.wearOsLimiterMessage -> {
                    val result = SpeedLimiter.toggleWithFeedback(context)
                    val reply = when (result) {
                        is SpeedLimiter.Result.Activated -> Constants.wearOsLimiterOnMessage
                        is SpeedLimiter.Result.Restored -> Constants.wearOsLimiterOffMessage
                        SpeedLimiter.Result.Pending, SpeedLimiter.Result.PendingCancelled ->
                            Constants.wearOsTapResultPrefix + "1|" + SpeedLimiter.describe(context, result)
                        else -> Constants.wearOsLimiterFailMessage
                    }
                    sendMessage(reply)
                    armDeferredLimiterNotice()
                }
                Constants.wearOsGestureSingleMessage -> onWatchGesture(TapActions.Gesture.SINGLE)
                Constants.wearOsGestureDoubleMessage -> onWatchGesture(TapActions.Gesture.DOUBLE)
                Constants.wearOsGestureLongMessage -> onWatchGesture(TapActions.Gesture.LONG)
                Constants.wearOsVoiceAckMessage -> watchVoiceAcked = true
                Constants.wearOsVoiceUnavailableMessage -> {
                    // Montre sans micro ni saisie vocale : micro du téléphone (ou de l'intercom).
                    watchVoiceDone()
                    com.xtremwheel.euc.voice.VoiceCommands.listenOnce(context)
                }
                else -> Timber.wtf("Unknown message from wear")
            }
        }
    }

    /** Geste reçu de la montre : action réglée dans les paramètres du téléphone, puis réponse. */
    private fun onWatchGesture(gesture: TapActions.Gesture) {
        if (TapActions.actionFor(gesture) == TapActions.Action.VOICE &&
            com.xtremwheel.euc.voice.AudioRoute.useWatchMic(context)) {
            startWatchVoice()
            return
        }
        val outcome = TapActions.perform(context, gesture) ?: return
        val message = outcome.message.orEmpty().replace("|", "/")
        sendMessage(Constants.wearOsTapResultPrefix + (if (outcome.success) "1" else "0") + "|" + message)
        armDeferredLimiterNotice()
    }

    /** Bridage mis en attente depuis la montre : la prévenir quand il est finalement appliqué. */
    private fun armDeferredLimiterNotice() {
        if (!SpeedLimiter.isPending()) return
        SpeedLimiter.onDeferredApplied = { result ->
            if (result is SpeedLimiter.Result.Activated) sendMessage(Constants.wearOsLimiterOnMessage)
        }
    }

    // region Micro de la montre
    @Volatile private var watchVoiceAcked = false
    private var watchVoiceJob: Job? = null

    /** Demande à la montre d'écouter ; sans confirmation en 2,5 s (ancienne app, pas de micro) : téléphone. */
    private fun startWatchVoice() {
        watchVoiceJob?.cancel()
        watchVoiceAcked = false
        sendMessage(Constants.wearOsVoiceStartMessage)
        watchVoiceJob = backgroundScope.launch {
            delay(2_500)
            if (!watchVoiceAcked) withContext(Dispatchers.Main) {
                Timber.i("[voice] pas de réponse de la montre : micro du téléphone")
                com.xtremwheel.euc.voice.VoiceCommands.listenOnce(context)
            }
        }
    }

    private fun watchVoiceDone() {
        watchVoiceJob?.cancel()
        watchVoiceJob = null
    }
    // endregion

    init {
        addMessageListener()
        sendUpdateData()
        sendPingJob = backgroundScope.launch {
            sendMessage(Constants.wearOsPingMessage)
            delay(500)
            ensureActive()
            // if the wear application did not receive a response from the ping,
            // then an attempt to launch it
            if (!isConnected) {
                sendMessage("", Constants.wearOsStartPath)
            }
        }
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        sharedPreferences.registerOnSharedPreferenceChangeListener(this)
        // Thème et pages actuels tout de suite (la montre les lira à sa prochaine ouverture).
        sendUpdatePages()
    }

    private fun sendMessage(message: String, path: String = Constants.wearOsDataMessagePath) {
        Wearable.getNodeClient(context).connectedNodes
            .addOnSuccessListener {
                it.forEach { node ->
                    if (node.isNearby) {
                        Wearable.getMessageClient(context)
                            .sendMessage(node.id, path, message.toByteArray(Charsets.UTF_8))
                    }
                }
            }
            .addOnFailureListener {
                Timber.e("[wear] exception %s", it.localizedMessage)
            }
    }

    private fun sendUpdatePages() = pushPages(context, appConfig)

    private fun addMessageListener() {
        Wearable.getMessageClient(context).addListener(this)
    }

    private fun removeMessageListener() {
        Wearable.getMessageClient(context).removeListener(this)
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (key == Constants.wearPages || key == context.getString(R.string.app_theme)) {
            sendUpdatePages()
        }
    }

    companion object {
        /**
         * Pages et thème de la montre (Data Layer : la montre les relit à chaque ouverture).
         * Envoyés sans attendre de réponse de la montre ni que le bouton montre soit activé :
         * avant, un thème changé dans ces cas-là n'arrivait jamais sur la montre.
         */
        fun pushPages(context: Context, appConfig: AppConfig) {
            try {
                val dataRequest = PutDataMapRequest.create(Constants.wearOsPagesItemPath)
                dataRequest.dataMap.apply {
                    val pages = appConfig.wearOsPages
                    // Ancienne clé sans la page Trace : une app montre ≤ 1.0.2 planterait sur ce nom
                    // inconnu (et ne recevrait plus ni le thème ni les pages).
                    val legacy = java.util.EnumSet.copyOf(pages).apply { remove(com.xtremwheel.euc.shared.WearPage.Trace) }
                    if (legacy.isEmpty()) legacy.add(com.xtremwheel.euc.shared.WearPage.Main)
                    putString(Constants.wearOsPagesData, legacy.serialize())
                    putString(Constants.wearOsPagesV2Data, pages.serialize())
                    putInt(Constants.wearOsThemeData, appConfig.appThemeInt)
                    putLong(Constants.wearOsTimestampData, System.currentTimeMillis())
                }
                val request = dataRequest.asPutDataRequest()
                request.setUrgent()
                Wearable.getDataClient(context.applicationContext).putDataItem(request)
                    .addOnFailureListener { Timber.w("[wear] %s", it.localizedMessage) }
            } catch (e: Exception) {
                Timber.w(e, "[wear] envoi du thème / des pages impossible")
            }
        }
    }
}
