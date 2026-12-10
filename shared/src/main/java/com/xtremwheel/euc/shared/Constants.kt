package com.xtremwheel.euc.shared

class Constants {
    companion object {
        // settings
        const val wearPages = "wearos_pages"

        // for wearOs transport
        const val wearOsDataItemPath = "/wheel_data"
        const val wearOsPagesItemPath = "/page_settings"
        /** Écran Trace : la montre demande un fond de carte (texte « lat;lon;m/pixel;taille »). */
        const val wearOsMapRequestPath = "/xw/map/request"
        /** Réponse du téléphone : en-tête binaire (lat, lon, m/pixel, taille) + image WebP. */
        const val wearOsMapImagePath = "/xw/map/image"
        const val wearOsStartPath = "/start/wearos"
        const val wearOsDataMessagePath = "/messages"
        const val wearOsPingMessage = "ping"
        const val wearOsPongMessage = "pong"
        const val wearOsFinishMessage = "finish"

        // Installation / mise à jour de l'application montre depuis le téléphone.
        /** Capacité annoncée par l'app montre (res/values/wear.xml côté montre). */
        const val wearAppCapability = "xtremwheel_wear_app"
        /** Requête téléphone → montre : la montre répond son versionCode (texte). */
        const val wearAppVersionPath = "/xw/wear/version"
        /** Canal téléphone → montre : 8 octets de taille puis l'APK. */
        const val wearAppApkPath = "/xw/wear/apk"
        const val wearOsHornMessage = "horn"
        const val wearOsLightMessage = "light"
        // Bridage 25 km/h (double tap montre) et réponses du téléphone
        const val wearOsLimiterMessage = "limiter"
        const val wearOsLimiterOnMessage = "limiter_on"
        const val wearOsLimiterOffMessage = "limiter_off"
        const val wearOsLimiterFailMessage = "limiter_fail"
        // Actions tactiles configurables : la montre envoie le geste, le téléphone exécute
        // l'action réglée dans ses paramètres et répond « tap_result|1|message » (1 = succès).
        const val wearOsGestureSingleMessage = "gesture_single"
        const val wearOsGestureDoubleMessage = "gesture_double"
        const val wearOsGestureLongMessage = "gesture_long"
        const val wearOsTapResultPrefix = "tap_result|"
        // Micro de la montre pour l'assistant : le téléphone demande, la montre confirme puis
        // renvoie les phrases reconnues (séparées par des retours à la ligne) ou « indisponible ».
        const val wearOsVoiceStartMessage = "voice_start"
        const val wearOsVoiceAckMessage = "voice_ack"
        const val wearOsVoiceUnavailableMessage = "voice_unavailable"
        const val wearOsVoiceTextPrefix = "voice_text|"
        // Micro direct / écoute continue / haut-parleur de la montre (app montre ≥ 1.0.8).
        /** Montre → téléphone : "voice_caps|écoute directe 0/1|haut-parleur 0/1|micro autorisé 0/1". */
        const val wearOsVoiceCapsPrefix = "voice_caps|"
        /** Montre → téléphone : appli montre fermée / en veille (plus d'écoute ni de haut-parleur). */
        const val wearOsVoiceClosedMessage = "voice_closed"
        /** Téléphone → montre : démarrer / arrêter l'écoute en boucle. */
        const val wearOsVoiceLoopOnMessage = "voice_loop_on"
        const val wearOsVoiceLoopOffMessage = "voice_loop_off"
        /** Montre → téléphone : phrase entendue en écoute continue (traitée sans message d'échec). */
        const val wearOsVoiceLoopTextPrefix = "voice_loop_text|"
        /** Montre → téléphone : écoute continue impossible ("unavailable", "permission", "error"). */
        const val wearOsVoiceLoopFailPrefix = "voice_loop_fail|"
        /** Montre ≥ 1.0.10 : code d'erreur de la reconnaissance (« voice_err|13 »), pour le diagnostic. */
        const val wearOsVoiceErrorPrefix = "voice_err|"
        /** Montre ≥ 1.0.11 : appli active poignet baissé (mode toujours affiché), réglage du téléphone. */
        const val wearOsKeepActiveData = "keep_active"
        /** Canal téléphone → montre : son WAV d'une phrase à jouer sur le haut-parleur de la montre. */
        const val wearOsSpeakPath = "/xw_speak"
        /** Montre → téléphone : phrase jouée (ou abandonnée). Téléphone → montre : couper la phrase. */
        const val wearOsSpeakDoneMessage = "speak_done"
        const val wearOsSpeakStopMessage = "speak_stop"

        // wearOs dataSet keys
        const val wearOsSpeedData = "speed"
        const val wearOsMaxSpeedData = "max_speed"
        const val wearOsVoltageData = "voltage"
        const val wearOsCurrentData = "current"
        const val wearOsMaxCurrentData = "max_current"
        const val wearOsPowerData = "power"
        const val wearOsMaxPowerData = "max_power"
        const val wearOsPWMData = "pwm"
        const val wearOsMaxPWMData = "max_pwm"
        const val wearOsTemperatureData = "temperature"
        const val wearOsMaxTemperatureData = "max_temperature"
        const val wearOsBatteryData = "battery"
        const val wearOsBatteryLowData = "battery_lowest"
        const val wearOsDistanceData = "distance"
        const val wearOsUnitData = "main_unit"
        const val wearOsCurrentOnDialData = "current_on_dial"
        const val wearOsAlarmData = "alarm"
        const val wearOsTimestampData = "timestamp"
        const val wearOsTimeStringData = "time_string"
        const val wearOsWeatherData = "weather_string"
        /** Pages connues des anciennes apps montre (≤ 1.0.2) : elles plantaient sur un nom inconnu. */
        const val wearOsPagesData = "pages"
        /** Liste complète des pages (apps montre ≥ 1.0.3, dont l'écran Trace). */
        const val wearOsPagesV2Data = "pages_v2"
        const val wearOsThemeData = "theme"
        /**
         * Style du compteur choisi sur le téléphone (0 rond, 1 digital, 2 double anneau, 3 LED :
         * valeurs de GaugeStyle, ne pas les changer). Absent pour un ancien téléphone → rond.
         */
        const val wearOsGaugeStyleData = "gauge_style"
        /** Méthode d'écoute de la montre : "auto", "direct" ou "google". */
        const val wearOsVoiceModeData = "voice_mode"
        const val wearOsAlarmFactor1Data = "alarm_factor1"
        const val wearOsAlarmFactor2Data = "alarm_factor2"
    }
}