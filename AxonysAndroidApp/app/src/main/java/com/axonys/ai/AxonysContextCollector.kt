package com.axonys.ai

import android.Manifest
import android.app.ActivityManager
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.Cursor
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.Settings
import android.util.Log
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

/** Événement du calendrier local Android (peu de données, léger à transmettre). */
data class LocalCalendarEvent(
    val id: String,
    val title: String,
    val start: Long,   // epoch millis
    val end: Long,     // epoch millis
    val location: String? = null
)

class AxonysContextCollector(context: Context) : SensorEventListener {

    companion object {
        const val FEATURE_LIGHT_LEVEL = 19
        const val FEATURE_STATIONARY = 16
        const val FEATURE_CALENDAR_PROXIMITY = 18
        const val FEATURE_ALARM_PROXIMITY = 56
        const val FEATURE_IS_INTERACTIVE = 20
        const val FEATURE_IS_MUSIC_ACTIVE = 21
    }

    private val applicationContext = context.applicationContext
    private var sensorManager: SensorManager = applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val audioManager = applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val connectivityManager = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val activityManager = applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val usageStatsManager = applicationContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private val alarmManager = applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    
    private var lastAccelerometerValues = FloatArray(3)
    private var lastMagValues = FloatArray(3)
    private var lastGyroValues = FloatArray(3)
    private var lastPressure = 1013.25f
    
    private var isStationary = 1.0f
    private var lightLevel = 500f 

    init {
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        when (event?.sensor?.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val delta = abs(event.values[0] - lastAccelerometerValues[0]) +
                            abs(event.values[1] - lastAccelerometerValues[1]) +
                            abs(event.values[2] - lastAccelerometerValues[2])
                isStationary = if (delta < 0.05f) 1.0f else 0.0f
                System.arraycopy(event.values, 0, lastAccelerometerValues, 0, 3)
            }
            Sensor.TYPE_LIGHT -> {
                lightLevel = event.values[0]
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, lastMagValues, 0, 3)
            }
            Sensor.TYPE_GYROSCOPE -> {
                System.arraycopy(event.values, 0, lastGyroValues, 0, 3)
            }
            Sensor.TYPE_PRESSURE -> {
                lastPressure = event.values[0]
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun getNextCalendarEventProximity(): Float {
        if (applicationContext.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return 1.0f
        }
        val now = System.currentTimeMillis()
        val projection = arrayOf(CalendarContract.Instances.BEGIN)
        
        return try {
            val cursor = CalendarContract.Instances.query(
                applicationContext.contentResolver,
                projection,
                now,
                now + 1000 * 60 * 60 * 24 // Prochaines 24h
            )
            var proximity = 1.0f
            cursor?.use { eventCursor ->
                if (eventCursor.moveToFirst()) {
                    val beginTime = eventCursor.getLong(0)
                    val diffMinutes = (beginTime - now) / 60000f
                    proximity = (diffMinutes / 1440f).coerceIn(0f, 1f)
                }
            }
            proximity
        } catch (e: Exception) { 1.0f }
    }

    private fun getNextAlarmProximity(): Float {
        val nextAlarm = alarmManager.nextAlarmClock
        return if (nextAlarm != null) {
            val diffMinutes = (nextAlarm.triggerTime - System.currentTimeMillis()) / 60000f
            (diffMinutes / 1440f).coerceIn(0f, 1f)
        } else 1.0f
    }

    /** Crée un événement dans le calendrier local du téléphone. Retourne l'ID de l'événement créé. */
    @SuppressLint("MissingPermission")
    fun createLocalCalendarEvent(
        title: String,
        startMillis: Long,
        endMillis: Long,
        location: String? = null
    ): String? {
        if (applicationContext.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val values = ContentValues().apply {
            put(CalendarContract.Events.DTSTART, startMillis)
            put(CalendarContract.Events.DTEND, endMillis)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.EVENT_LOCATION, location ?: "")
            put(CalendarContract.Events.HAS_ALARM, 0)
            put(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_BUSY)
        }
        return try {
            val uri = applicationContext.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            uri?.lastPathSegment
        } catch (e: Exception) {
            null
        }
    }

    /** Liste les événements du calendrier local des 24 prochaines heures. */
    fun getLocalCalendarEvents(): List<LocalCalendarEvent> {
        if (applicationContext.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val now = System.currentTimeMillis()
        val projection = arrayOf(
            CalendarContract.Instances._ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
        )
        return try {
            val cursor = CalendarContract.Instances.query(
                applicationContext.contentResolver,
                projection,
                now,
                now + 1000 * 60 * 60 * 24, // 24 prochaines heures
            )
            cursor?.use { eventCursor ->
                val events = mutableListOf<LocalCalendarEvent>()
                while (eventCursor.moveToNext()) {
                    val id = eventCursor.getString(eventCursor.getColumnIndex(CalendarContract.Instances._ID)) ?: ""
                    val title = eventCursor.getString(eventCursor.getColumnIndex(CalendarContract.Instances.TITLE)) ?: "Sans titre"
                    val begin = eventCursor.getLong(eventCursor.getColumnIndex(CalendarContract.Instances.BEGIN))
                    val end = eventCursor.getLong(eventCursor.getColumnIndex(CalendarContract.Instances.END))
                    val location = eventCursor.getString(eventCursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION))
                    if (begin > now) {
                        events.add(LocalCalendarEvent(id, title, begin, end, location))
                    }
                }
                events
            } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun getUnreadSmsCount(): Int {
        if (applicationContext.checkSelfPermission("android.permission.READ_SMS") != PackageManager.PERMISSION_GRANTED) {
            return 0
        }
        return try {
            val cursor = applicationContext.contentResolver.query(
                Uri.parse("content://sms/inbox"),
                arrayOf("_id"), "read = 0", null, null
            )
            cursor?.use { it.count } ?: 0
        } catch (e: Exception) { 0 }
    }

    private fun getMissedCallsCount(): Int {
        if (applicationContext.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return 0
        }
        return try {
            val cursor = applicationContext.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                null, "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE} AND ${CallLog.Calls.NEW} = 1",
                null, null
            )
            cursor?.use { it.count } ?: 0
        } catch (e: Exception) { 0 }
    }

    @Suppress("DEPRECATION")
    private fun getForegroundAppInfo(): Pair<Float, Float> {
        val endTime = System.currentTimeMillis()
        val startTime = endTime - 1000 * 60 * 10 // 10 minutes
        val events = try { usageStatsManager.queryEvents(startTime, endTime) } catch (e: Exception) { null }
        var lastAppPackage: String? = null
        var lastAppTime = 0L
        
        if (events != null) {
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    lastAppPackage = event.packageName
                    lastAppTime = event.timeStamp
                }
            }
        }
        
        val duration = if (lastAppTime > 0) (endTime - lastAppTime) / 60000f else 0f
        val category = when {
            lastAppPackage == null -> 0f
            lastAppPackage.contains("android") -> 0f
            lastAppPackage.contains("whatsapp") || lastAppPackage.contains("facebook") -> 1f
            lastAppPackage.contains("slack") || lastAppPackage.contains("teams") -> 2f
            lastAppPackage.contains("game") -> 3f
            lastAppPackage.contains("youtube") || lastAppPackage.contains("netflix") -> 4f
            else -> 0.5f
        }
        return category to duration.coerceIn(0f, 1f)
    }

    fun collect(
        currentSpeed: Float = 0f,
        currentLat: Double = 0.0,
        currentLng: Double = 0.0,
        homeLat: Double = 0.0,
        homeLng: Double = 0.0,
        workLat: Double = 0.0,
        workLng: Double = 0.0,
        notifs1m: Int = 0,
        notifs5m: Int = 0,
        notifs15m: Int = 0,
        notifComplexity: Float = 0f,
        xrConnected: Boolean = false,
        xrBattery: Float = 0f,
        lastActionSuccess: Float = 0.5f,
        timeSinceLastAxonys: Float = 1.0f
    ): FloatArray {
        val features = FloatArray(64)
        val calendar = Calendar.getInstance()

        // 0-1. Heure (sin/cos)
        val hour = calendar.get(Calendar.HOUR_OF_DAY) + calendar.get(Calendar.MINUTE) / 60f
        features[0] = sin(2.0 * PI * hour / 24.0).toFloat()
        features[1] = cos(2.0 * PI * hour / 24.0).toFloat()

        // 2-3. Jour (sin/cos)
        val dayMapped = when(calendar.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 0; Calendar.TUESDAY -> 1; Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3; Calendar.FRIDAY -> 4; Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6; else -> 0
        }
        features[2] = sin(2.0 * PI * dayMapped / 7.0).toFloat()
        features[3] = cos(2.0 * PI * dayMapped / 7.0).toFloat()

        // 4-7. One-Hot Location (avec vérification des coordonnées configurées)
        val hasHomeConfigured = abs(homeLat) > 0.001 && abs(homeLng) > 0.001
        val hasWorkConfigured = abs(workLat) > 0.001 && abs(workLng) > 0.001
        val hasCurrentLocation = abs(currentLat) > 0.001 && abs(currentLng) > 0.001

        val isHome = if (hasHomeConfigured && hasCurrentLocation) {
            calculateDistance(currentLat, currentLng, homeLat, homeLng) < 100
        } else false

        val isWork = if (hasWorkConfigured && hasCurrentLocation) {
            calculateDistance(currentLat, currentLng, workLat, workLng) < 100
        } else false

        val isTransit = currentSpeed > 5.0f
        
        features[4] = if (isHome) 1.0f else 0.0f
        features[5] = if (isWork) 1.0f else 0.0f
        features[6] = if (isTransit) 1.0f else 0.0f
        features[7] = if (!isHome && !isWork && !isTransit) 1.0f else 0.0f

        // 8-11. Mobile Metrics
        features[8] = currentSpeed
        features[9] = notifs1m.toFloat()
        features[10] = notifs5m.toFloat()
        features[11] = notifs15m.toFloat()
        features[12] = notifComplexity

        // 13-14. XR Status
        features[13] = if (xrConnected) 1.0f else 0.0f
        features[14] = xrBattery

        // 15-18. Environment & Accel
        features[FEATURE_STATIONARY] = isStationary
        features[FEATURE_CALENDAR_PROXIMITY] = getNextCalendarEventProximity()
        features[FEATURE_LIGHT_LEVEL] = (lightLevel / 1000f).coerceIn(0f, 1f)

        // --- FEATURES EXISTANTES (20-25) ---
        features[FEATURE_IS_INTERACTIVE] = if (powerManager.isInteractive) 1.0f else 0.0f
        features[FEATURE_IS_MUSIC_ACTIVE] = if (audioManager.isMusicActive) 1.0f else 0.0f
        
        val batteryIntent = applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val voltage = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val temp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        features[22] = if (level >= 0 && scale > 0) (level / scale.toFloat()).coerceIn(0f, 1f) else 0.5f
        features[23] = (voltage / 5000f).coerceIn(0f, 1f)
        features[25] = (lastAccelerometerValues[2] / 9.81f).coerceIn(-1f, 1f)

        // --- NOUVELLES FEATURES (26-30) : Connectivité ---
        val activeNetwork = connectivityManager.activeNetwork
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
        features[26] = if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) 1.0f else 0.0f
        
        val bluetoothAdapter = (applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        features[27] = if (bluetoothAdapter?.isEnabled == true) 1.0f else 0.0f
        features[28] = if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) 1.0f else 0.0f
        features[29] = if (Settings.Global.getInt(applicationContext.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0) 1.0f else 0.0f
        features[30] = if (caps != null) (caps.linkDownstreamBandwidthKbps / 100000f).coerceIn(0f, 1f) else 0f 

        // --- NOUVELLES FEATURES (31-35) : Santé Système ---
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        features[31] = (1.0f - (memInfo.availMem.toFloat() / memInfo.totalMem.toFloat())).coerceIn(0f, 1f)
        
        val stat = StatFs(Environment.getDataDirectory().path)
        features[32] = (stat.availableBlocksLong.toFloat() / stat.blockCountLong.toFloat()).coerceIn(0f, 1f)
        features[33] = (temp / 500f).coerceIn(0f, 1f) 
        features[35] = (SystemClock.elapsedRealtime() / 86400000f).coerceIn(0f, 1f) 

        // --- NOUVELLES FEATURES (36-45) : Capteurs Précis ---
        features[36] = (lastMagValues[0] / 50f).coerceIn(-1f, 1f)
        features[37] = (lastMagValues[1] / 50f).coerceIn(-1f, 1f)
        features[38] = (lastMagValues[2] / 50f).coerceIn(-1f, 1f)
        features[39] = (lastGyroValues[0] / 10f).coerceIn(-1f, 1f)
        features[40] = (lastGyroValues[1] / 10f).coerceIn(-1f, 1f)
        features[41] = (lastGyroValues[2] / 10f).coerceIn(-1f, 1f)
        features[42] = (lastPressure / 1013.25f).coerceIn(0.9f, 1.1f)

        // --- NOUVELLES FEATURES (46-50) : Usage des Apps ---
        val appInfo = getForegroundAppInfo()
        features[46] = appInfo.first 
        features[47] = appInfo.second

        // --- NOUVELLES FEATURES (51-55) : Communications ---
        features[51] = (getMissedCallsCount() / 10f).coerceIn(0f, 1f)
        features[52] = (getUnreadSmsCount() / 20f).coerceIn(0f, 1f)

        // --- NOUVELLES FEATURES (56-60) : Événements Proches ---
        features[FEATURE_ALARM_PROXIMITY] = getNextAlarmProximity()

        // --- NOUVELLES FEATURES (61-63) : Boucle de Feedback ---
        features[61] = lastActionSuccess
        features[62] = timeSinceLastAxonys.coerceIn(0f, 1f)

        Log.d("AxonysVector", "Vector[${FEATURE_CALENDAR_PROXIMITY}] (Calendar): ${features[FEATURE_CALENDAR_PROXIMITY]}, Vector[${FEATURE_ALARM_PROXIMITY}] (Alarm): ${features[FEATURE_ALARM_PROXIMITY]}, Vector[4-7] (Loc): ${features[4]},${features[5]},${features[6]},${features[7]}")

        return features
    }

    private fun calculateDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371e3
        val phi1 = lat1 * PI / 180
        val phi2 = lat2 * PI / 180
        val deltaPhi = (lat2 - lat1) * PI / 180
        val deltaLambda = (lon2 - lon1) * PI / 180
        val a = sin(deltaPhi / 2) * sin(deltaPhi / 2) +
                cos(phi1) * cos(phi2) *
                sin(deltaLambda / 2) * sin(deltaLambda / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    fun unregister() {
        sensorManager.unregisterListener(this)
    }
}
