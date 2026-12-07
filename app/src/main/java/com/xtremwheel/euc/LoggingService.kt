package com.xtremwheel.euc

import android.app.Service
import android.content.*
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.os.Binder
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.widget.Toast
import androidx.core.app.ServiceCompat
import com.xtremwheel.euc.data.TripDao
import com.xtremwheel.euc.gps.GpsTracker
import com.xtremwheel.euc.utils.Constants
import com.xtremwheel.euc.utils.FileUtil
import com.xtremwheel.euc.utils.NotificationUtil
import com.xtremwheel.euc.utils.ParserLogToWheelData
import com.xtremwheel.euc.utils.PermissionsUtil.checkExternalFilePermission
import com.xtremwheel.euc.utils.PermissionsUtil.checkBackgroundLocationPermission
import com.xtremwheel.euc.utils.PermissionsUtil.checkLocationPermission
import com.welie.blessed.ConnectionState
import kotlinx.coroutines.*
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LoggingService : Service() {
    private val appConfig: AppConfig by inject()
    private val notifications: NotificationUtil by inject()
    private val dao: TripDao by inject()
    private var sdf: SimpleDateFormat? = null
    private val mLocationManager: LocationManager by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    private var useGpsProvider = false
    private var logLocationData = false
    private var isForeground = false
    private lateinit var fileUtil: FileUtil
    private var ioState = CoroutineScope(Dispatchers.IO + Job())

    fun updateConnectionState(connectionState: ConnectionState) {
        if (logLocationData) {
            if (connectionState == ConnectionState.CONNECTED) {
                GpsTracker.acquire(this, GpsTracker.OWNER_LOGGING, useGpsProvider)
            } else {
                GpsTracker.release(GpsTracker.OWNER_LOGGING)
            }
        }
    }

    private val mBinder: IBinder = LocalBinder()

    override fun onBind(intent: Intent): IBinder? {
        if (WheelData.getInstance() == null) {
            stopSelf()
            return null
        }
        instance = this
        fileUtil = FileUtil(applicationContext)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (!checkExternalFilePermission(this)) {
                showToast(R.string.logging_error_no_storage_permission)
                stopSelf()
                return mBinder
            }
            if (!isExternalStorageReadable || !isExternalStorageWritable) {
                showToast(R.string.logging_error_storage_unavailable)
                stopSelf()
                return mBinder
            }
        }
        logLocationData = appConfig.logLocationData
        if (logLocationData && !checkLocationPermission(this)) {
            showToast(R.string.logging_error_no_location_permission)
            logLocationData = false
        }
        sdf = SimpleDateFormat("yyyy-MM-dd,HH:mm:ss.SSS", Locale.US)
        var writeToLastLog = false
        val mac = WheelData.getInstance().mac
        if (appConfig.continueThisDayLog &&
            appConfig.continueThisDayLogMacException != mac
        ) {
            val lastFileUtil = FileUtil.getLastLog(applicationContext)
            if (lastFileUtil?.file?.path?.contains(mac.replace(':', '_')) == true
            ) {
                fileUtil = lastFileUtil
                // parse prev log for filling wheeldata values
                val parser = ParserLogToWheelData()
                parser.parseFile(fileUtil)
                fileUtil.prepareStream()
                writeToLastLog = true
                // reset trip duration for recalculation in trip list
                ioState.launch {
                    dao.getTripByFileName(fileUtil.file!!.name)?.apply {
                        duration = 0
                        dao.update(this)
                    }
                }
            }
        }
        if (!writeToLastLog) {
            val sdFormatter = SimpleDateFormat("yyyy_MM_dd_HH_mm_ss", Locale.US)
            val filename = sdFormatter.format(Date()) + ".csv"
            if (!fileUtil.prepareFile(filename, WheelData.getInstance().mac)) {
                stopSelf()
                return mBinder
            }
            appConfig.continueThisDayLogMacException = ""
        }
        var locationHeaderString = ""
        if (logLocationData) {
            val isGPSEnabled = mLocationManager
                .isProviderEnabled(LocationManager.GPS_PROVIDER)

            // Getting Network Provider status
            val isNetworkEnabled = mLocationManager
                .isProviderEnabled(LocationManager.NETWORK_PROVIDER)

            // Getting if the users wants to use GPS
            var useGPS = appConfig.useGps
            if (!isGPSEnabled && !isNetworkEnabled) {
                logLocationData = false
                showToast(R.string.logging_error_all_location_providers_disabled)
            } else if (useGPS && !isGPSEnabled) {
                useGPS = false
                showToast(R.string.logging_error_gps_disabled)
            } else if (!useGPS && !isNetworkEnabled) {
                logLocationData = false
                showToast(R.string.logging_error_network_disabled)
            }
            if (logLocationData) {
                locationHeaderString =
                    "latitude,longitude,gps_speed,gps_alt,gps_heading,gps_distance,"
                useGpsProvider = useGPS
                if (!writeToLastLog) {
                    GpsTracker.resetTrack()
                }
                startForegroundLocation()
                if (GpsTracker.acquire(this, GpsTracker.OWNER_LOGGING, useGpsProvider) == GpsTracker.Status.NO_PERMISSION) {
                    logLocationData = false
                    locationHeaderString = ""
                    showToast(R.string.logging_error_no_location_permission)
                }
            }
        }
        if (!writeToLastLog) {
            fileUtil.writeLine("date,time," + locationHeaderString + "speed,voltage,phase_current,current,power,torque,pwm,battery_level,distance,totaldistance,system_temp,temp2,tilt,roll,mode,alert")
        }
        val serviceIntent = Intent(Constants.ACTION_LOGGING_SERVICE_TOGGLED)
        serviceIntent.putExtra(
            Constants.INTENT_EXTRA_LOGGING_FILE_LOCATION,
            fileUtil.absolutePath
        )
        serviceIntent.putExtra(Constants.INTENT_EXTRA_IS_RUNNING, true)
        sendBroadcast(serviceIntent)
        Timber.i("DataLogger Started")

        return mBinder
    }

    private fun isNullOrEmpty(s: String?): Boolean {
        return s == null || s.trim { it <= ' ' }.isEmpty()
    }

    override fun onDestroy() {
        var isBusy = false
        if (logLocationData) {
            GpsTracker.state.value.fix?.let {
                appConfig.lastLocationLaltitude = it.latitude
                appConfig.lastLocationLongitude = it.longitude
            }
        }
        // Le GPS n'est plus nécessaire dès l'arrêt de l'enregistrement (même pendant l'envoi electro.club).
        GpsTracker.release(GpsTracker.OWNER_LOGGING)
        stopForegroundLocation()
        val path = fileUtil.absolutePath
        fileUtil.close()
        Timber.wtf("DataLogger Stopping...")
        notifications.setCustomTitle("Uploading tack...")

        // electro.club upload
        if (fileUtil.fileName != "" && appConfig.autoUploadEc) {
            isBusy = true
            try {
                Timber.wtf("Uploading %s to electro.club", fileUtil.fileName)
                val data = fileUtil.readBytes() ?: run {
                    reallyDestroy(path)
                    return
                }
                ElectroClub.instance.uploadTrack(
                    data,
                    fileUtil.fileName,
                    true
                ) { success: Boolean? ->
                    if (!success!!) {
                        Timber.wtf("Upload failed...")
                        notifications.setCustomTitle("Upload failed.")
                    }
                    reallyDestroy(null)
                }
            } catch (e: IOException) {
                e.printStackTrace()
                Timber.wtf("Error upload log to electro.club: %s", e.toString())
                reallyDestroy(path)
            }
        }
        if (!isBusy) {
            reallyDestroy(path)
        }
    }

    private fun reallyDestroy(path: String?) {
        val serviceIntent = Intent(Constants.ACTION_LOGGING_SERVICE_TOGGLED)
        if (!isNullOrEmpty(path)) {
            serviceIntent.putExtra(Constants.INTENT_EXTRA_LOGGING_FILE_LOCATION, path)
        }
        serviceIntent.putExtra(Constants.INTENT_EXTRA_IS_RUNNING, false)
        sendBroadcast(serviceIntent)
        GpsTracker.release(GpsTracker.OWNER_LOGGING)
        stopForegroundLocation()
        instance = null
        Timber.wtf("DataLogger Stopped")
    }

    private val isExternalStorageWritable: Boolean
        /* Checks if external storage is available for read and write */
        get() {
            val state = Environment.getExternalStorageState()
            return Environment.MEDIA_MOUNTED == state
        }
    private val isExternalStorageReadable: Boolean
        /* Checks if external storage is available to at least read */
        get() {
            val state = Environment.getExternalStorageState()
            return Environment.MEDIA_MOUNTED == state || Environment.MEDIA_MOUNTED_READ_ONLY == state
        }

    fun updateFile() {
        var LocationDataString = ""
        if (logLocationData) {
            // Position récente uniquement : si le signal est perdu, on écrit des champs vides
            // plutôt que de répéter indéfiniment la dernière position connue.
            val fix = GpsTracker.freshFix
            LocationDataString = if (fix != null) {
                String.format(
                    Locale.US, "%s,%s,%s,%s,%s,%.0f,",
                    fix.latitude.toString(),
                    fix.longitude.toString(),
                    fix.speedKmh.toString(),
                    fix.altitude.toString(),
                    fix.bearing.toString(),
                    GpsTracker.state.value.distance
                )
            } else {
                String.format(Locale.US, ",,,,,%.0f,", GpsTracker.state.value.distance)
            }
        }
        val wd = WheelData.getInstance()
        fileUtil.writeLine(
            String.format(
                Locale.US, "%s,%s%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%d,%d,%d,%d,%d,%.2f,%.2f,%s,%s",
                sdf!!.format(WheelData.getInstance().timeStamp),
                LocationDataString,
                wd.speedDouble,
                wd.voltageDouble,
                wd.phaseCurrentDouble,
                wd.currentDouble,
                wd.powerDouble,
                wd.torque,
                wd.calculatedPwm,
                wd.batteryLevel,
                wd.distance,
                wd.totalDistance,
                wd.temperature,
                wd.temperature2,
                wd.angle,
                wd.roll,
                wd.modeStr,
                wd.alert
            )
        )
    }

    /**
     * Passe le service au premier plan (type « location ») en partageant la notification
     * principale : Android continue de fournir le GPS écran éteint / appli en arrière-plan
     * sans exiger la permission « toujours autoriser ».
     */
    private fun startForegroundLocation() {
        val notification = notifications.notification ?: return
        try {
            ServiceCompat.startForeground(
                this,
                Constants.MAIN_NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            )
            isForeground = true
        } catch (e: Exception) {
            // Démarrage depuis l'arrière-plan sans « toujours autoriser » (Android 12+/14+).
            Timber.wtf(e, "Impossible de passer LoggingService au premier plan")
            if (!checkBackgroundLocationPermission(this)) {
                showToast(R.string.gps_background_limited)
            }
        }
    }

    private fun stopForegroundLocation() {
        if (!isForeground) return
        try {
            // DETACH : la notification reste affichée, elle appartient aussi au BluetoothService.
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        } catch (_: Exception) {
        }
        isForeground = false
    }

    private fun showToast(messageId: Int) {
        for (i in 0..3) Toast.makeText(this, messageId, Toast.LENGTH_LONG).show()
    }

    inner class LocalBinder : Binder() {
        fun getService(): LoggingService {
            return this@LoggingService
        }
    }

    companion object {
        private var instance: LoggingService? = null
        fun isInstanceCreated(): Boolean {
            return instance != null
        }

        /** Nom du journal CSV en cours d'écriture (null si aucun) : relié au parcours GPS. */
        fun currentFileName(): String? = try {
            instance?.takeIf { it::fileUtil.isInitialized }?.fileUtil?.fileName?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }
}