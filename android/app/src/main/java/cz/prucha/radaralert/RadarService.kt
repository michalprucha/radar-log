package cz.prucha.radaralert

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Bundle
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

interface UiListener {
    fun onStatus(s: String)
    fun onAlert(a: Boolean)
    fun onFound(list: List<Pair<String, String>>)
    fun onPackets(count: Int, last: String)
    fun onLog(lines: List<String>)
    fun onBattery(p: Int)
    fun onLight(m: Int)
    fun onModeInfo() {}
    fun onBrake(msg: String) {}
    fun onDiffRadar() {}
    fun onLink(noData: Boolean)
    fun onCars()
    fun onNavGlance()
    fun onGps() {}
}

@SuppressLint("MissingPermission")
class RadarService : Service() {

    companion object {
        var ui: UiListener? = null
        var instance: RadarService? = null
        var displayWanted = false
        var status = "Nepřipojeno"
        const val OUT_OF_RANGE = "Radar není v dosahu. Po zapnutí se připojí sám."
        var alert = false
        var mapUntil = 0L           // do kdy má nad zámkem svítit mapa (elapsedRealtime)
        val mapLit get() = android.os.SystemClock.elapsedRealtime() < mapUntil
        var ending = false          // auta už zmizela, výstraha jen dobíhá
        var passedNear = false      // poslední auto, které zmizelo, bylo do 20 m
        var found: List<Pair<String, String>> = emptyList()
        var packets = 0
        var lastPacket = ""
        var battery = -1
        var lightMode = -1
        var modeList: List<Int> = emptyList()
        var modeBusy = ""
        var brakeMask = -1          // brzdové světlo po režimech (bit n = režim n), -1 neznámé
        var brakeBusy = false
        var modeStep = 0
        var modeSteps = 0
        var carCount = 0
        var replaying = false
        var carDist = -1
        var carDists = IntArray(0)      // všechna auta, nejbližší první
        var carSpeed = -1
        var carEta = -1
        var noData = false
        fun lightName(m: Int): String = when (m) {
            0 -> "Stálé světlo"
            1 -> "Blikání"
            2 -> "Pulzování"
            3 -> "Režim peloton"
            4 -> "Střídání (rotace)"
            5 -> "Rychlé blikání"
            6 -> "Samostatný radar"
            else -> if (m < 0) "–" else "Neznámý režim (kód $m)"
        }
        val BAT_SVC: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BAT_CH: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val logLines = ArrayList<String>()

        val SVC: UUID = UUID.fromString("8ce5cc01-0a4d-11e9-ab14-d663bd873d93")
        val U02: UUID = UUID.fromString("8ce5cc02-0a4d-11e9-ab14-d663bd873d93")
        val U03: UUID = UUID.fromString("8ce5cc03-0a4d-11e9-ab14-d663bd873d93")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        const val CH_STATUS = "radar_status"
        const val CH_ALERT = "radar_alert"
        const val HOLD_MS = 10000L
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private lateinit var nm: NotificationManager

    private var gatt: BluetoothGatt? = null
    private var c02: BluetoothGattCharacteristic? = null
    private var c03: BluetoothGattCharacteristic? = null
    private var pendingNotify: BluetoothGattCharacteristic? = null
    private var started = false
    private var streamSeen = 0
    private var linked = false
    private var scanGen = 0
    private var scanRetry = 0
    private var lastConnectMs = 0L

    // Bluetooth zapnutý/vypnutý kdykoli (i v systému): uklidí staré spojení a po zapnutí se samo připojí
    private val btRx = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val st = i?.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1) ?: return
            if (st == android.bluetooth.BluetoothAdapter.STATE_OFF) {
                log("Bluetooth vypnut")
                main.removeCallbacks(batTick)
                stopWatch()
                setAlert(false)
                episode = false
                linked = false
                started = false
                c02 = null
                c03 = null
                try { gatt?.close() } catch (e: Exception) {}
                gatt = null
                setStatus("Zapni Bluetooth")
            } else if (st == android.bluetooth.BluetoothAdapter.STATE_ON) {
                val mac = prefs.getString("mac", null)
                if (mac != null && !userDisconnected) {
                    log("Bluetooth zapnut, připojuji")
                    setStatus("Bluetooth zapnut, připojuji…")
                    main.postDelayed({ if (!linked && !userDisconnected && gatt == null) connect(mac) }, 1500)
                }
            }
        }
    }
    private var userDisconnected = false

    private var scanner: BluetoothLeScanner? = null
    private val foundMap = LinkedHashMap<String, String>()

    private var lastHit = 0L
    private var closest = 999      // nejbližší auto od posledního tónu „auto pryč“
    // obrazovka zhasne hned po projetí, zvuk bere vracející se auto jako nové až po holdSec
    private var episode = false
    private var lastBeep = 0L
    private var lastNotif = 0L
    private var lastHex = ""
    private var idleCount = 0
    private var lastData = 0L
    private var lastRestart = 0L
    private var noDataWarned = false
    private var noDataDropped = false
    private var lastUnits = -1

    private val watch = object : Runnable {
        override fun run() {
            if (instance !== this@RadarService) return
            val now = System.currentTimeMillis()
            val silent = now - lastData
            if (silent > 5000) {
                if (!noData) {
                    noData = true
                    log("bez dat 5 s")
                    setStatus("Z radaru nechodí data")
                    ui?.onLink(true)
                }
                if (silent > 12000 && !noDataDropped) {
                    noDataDropped = true
                    forceDrop()
                }
                if (now - lastRestart > 10000) {
                    lastRestart = now
                    restartStream()
                }
                if (silent > 20000 && !noDataWarned) {
                    noDataWarned = true
                    playTone(toneDisconnect(), true)
                    notice(13, "Radar nehlídá", "Z radaru nechodí data.", false)
                }
            }
            main.postDelayed(this, 1000)
        }
    }

    /** Spojení „visí", ale radar mlčí (třeba je vypnutý): shodí ho a začne obnovovat. */
    private fun forceDrop() {
        val g = gatt ?: return
        log("bez dat 12 s, shazuji spojení")
        try { g.disconnect() } catch (e: Exception) {}
        main.postDelayed({
            if (gatt === g && linked) {
                // Android o odpojení nedal vědět, uklidíme ručně
                val dev = g.device
                try { g.close() } catch (e: Exception) {}
                gatt = null
                linked = false
                started = false
                c02 = null
                c03 = null
                main.removeCallbacks(batTick)
                stopWatch()
                setAlert(false)
                episode = false
                setStatus("Radar odpojen, nehlídá!")
                warnDisconnected()
                if (!userDisconnected) reconnectLater(dev, 500)
            }
        }, 4000)
    }

    private fun clearCars() {
        if (carCount != 0 || carSpeed != -1) {
            passedNear = closest <= 20
            carCount = 0
            carDists = IntArray(0)
            carDist = -1
            carSpeed = -1
            carEta = -1
            lastUnits = -1
            ui?.onCars()
        }
    }

    /** b[4] má 2 bity na cíl, b[6..8] po 6 bitech vzdálenost (jednotka 3,125 m), jako ANT+ radar. */
    private fun distances(b: ByteArray): IntArray {
        val r = (b[6].toInt() and 0xff) or ((b[7].toInt() and 0xff) shl 8) or ((b[8].toInt() and 0xff) shl 16)
        return (0 until 4).filter { (b[4].toInt() shr (2 * it)) and 3 != 0 }
            .map { Math.round(((r shr (6 * it)) and 63) * 3.125).toInt() }.sorted().toIntArray()
    }

    private fun updateCars(b: ByteArray) {
        val n = Integer.bitCount(b[4].toInt() and 0xff)
        if (n == 0) {
            clearCars()
            return
        }
        lastUnits = if (n == 1) b[6].toInt() and 0xff else -1
        val sp = b[9].toInt() and 0xff
        var s = sp and 0x0f
        if (s == 0) s = (sp shr 4) and 0x0f
        if (s > 0) carSpeed = Math.round(s * 11.5).toInt()
        carDists = distances(b)
        if (n == 1) {
            val u = b[6].toInt() and 0xff
            carDist = carDists.firstOrNull() ?: -1
            carEta = if (s > 0) Math.round(u.toDouble() / s).toInt() else carEta
        } else {
            carDist = -1
            carEta = -1
        }
        carCount = n
        ui?.onCars()
    }

    private fun stopWatch() {
        clearCars()
        main.removeCallbacks(watch)
        noDataWarned = false
        noDataDropped = false
        nm.cancel(13)
        if (modeBusy.isNotEmpty()) modeEnd()
        brakeDone("Radar se odpojil.")
        brakeMask = -1
        if (noData || lightMode != -1) {
            noData = false
            lightMode = -1
            ui?.onLink(false)
            ui?.onLight(-1)
        }
    }

    private var track: AudioTrack? = null
    private val pcmCache = HashMap<Int, ShortArray>()
    private val discRunnables = ArrayList<Runnable>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("radar", Context.MODE_PRIVATE)
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannels()
        instance = this
        Trip.dir = filesDir
        Nav.load()
        Trip.load(prefs)
        try { registerReceiver(btRx, android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)) } catch (e: Exception) {}
        startFg()
        updateGps()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "scan" -> startScan()
            "connect" -> {
                val mac = intent.getStringExtra("mac")
                if (mac != null) connect(mac)
            }
            "disconnect" -> disconnectUser()
            "replay" -> replay(intent.getStringExtra("log") ?: "")
            "replayStop" -> stopReplay()
            "quit" -> quitAll()
            "restart" -> restartStream()
            "tripStart" -> tripStart()
            "tripStop" -> tripStop()
            "gps" -> updateGps()
            "test" -> playTone(intent.getIntExtra("tone", 0), false, intent.getFloatExtra("vol", 1f))
            else -> {
                val mac = prefs.getString("mac", null)
                if (mac != null && gatt == null) connect(mac)
            }
        }
        return START_STICKY
    }

    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsReady = false
    private var ttsMissingTold = false
    private var pendingSay: String? = null
    private var focusReq: android.media.AudioFocusRequest? = null
    private val navAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private fun abandonVoiceFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            focusReq?.let { am.abandonAudioFocusRequest(it) }
            focusReq = null
        } catch (e: Exception) {}
    }

    private var toneUntil = 0L

    private var litWas = false
    private var offAt = 0L
    private var movedAt = 0L

    /** Před odbočkou a při sjetí z trasy rozsvítí nad zámkem mapu. Volá se po každé poloze. */
    fun navGlance() {
        if (!prefs.getBoolean("navWake", false)) { mapUntil = 0L; litWas = false; return }
        val t = android.os.SystemClock.elapsedRealtime()
        if (Trip.speed !in 0f..2f) movedAt = t
        if (!Nav.off) offAt = 0L else if (offAt == 0L) offAt = t
        // 50 m, v rychlosti aspoň 5 s předem; „rovně“ displej nebudí; při stání se po chvíli přestane svítit
        val near = if (Nav.off) t - offAt < 12000
            else !Nav.finished && Nav.nextTurnType != 4 && (Nav.onRing || Nav.nextTurnM <= maxOf(50.0, Trip.speed / 3.6 * 5))
        if (Nav.active && near && t - movedAt < 20000) mapUntil = t + 5000
        val lit = mapLit
        if (lit && !litWas) {
            val u = ui
            if (u != null) u.onNavGlance()
            else if ((getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked)
                notice(15, if (Nav.off) "Mimo trasu" else Nav.turnText(Nav.nextTurnType), if (Nav.off) "Ukazuju mapu" else "Za " + Nav.distText(Nav.nextTurnM), true, true)
        }
        if (!lit && litWas) nm.cancel(15)
        litWas = lit
    }

    /** Pokyn navigace; s autem za zády jen číslo výjezdu, a to když nezní varování. */
    fun navSpeech(now: Long) {
        val idle = android.os.SystemClock.elapsedRealtime() >= toneUntil
        val s = if (carCount == 0) Nav.nextSpeech(now) else if (idle) Nav.exitSpeech() else null
        // krátké číslo výjezdu nesmí useknout rozmluvenou hlášku
        s?.let { speak(it, it.endsWith("výjezd") && !it.contains(",")) }
    }

    fun speak(text: String, queue: Boolean = false) {
        if (tts == null) {
            pendingSay = text
            tts = android.speech.tts.TextToSpeech(applicationContext) { st ->
                val t = tts
                if (st == android.speech.tts.TextToSpeech.SUCCESS && t != null) {
                    val r = t.setLanguage(java.util.Locale("cs", "CZ"))
                    if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                        ttsReady = false
                        if (!ttsMissingTold) {
                            ttsMissingTold = true
                            Handler(Looper.getMainLooper()).post {
                                android.widget.Toast.makeText(applicationContext, "Český hlas není nainstalovaný. Nastavení telefonu → Převod textu na řeč → stáhnout češtinu.", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    } else {
                        t.setAudioAttributes(navAttrs)
                        t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) { abandonVoiceFocus() }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) { abandonVoiceFocus() }
                        })
                        ttsReady = true
                        pendingSay?.let { pendingSay = null; speak(it) }
                    }
                }
            }
            return
        }
        if (!ttsReady) { pendingSay = text; return }
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(navAttrs).build()
            am.requestAudioFocus(req)
            focusReq = req
        } catch (e: Exception) {}
        tts?.speak(text, if (queue) android.speech.tts.TextToSpeech.QUEUE_ADD else android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "nav")
    }

    override fun onDestroy() {
        try { unregisterReceiver(btRx) } catch (e: Exception) {}
        stopGps()
        updateBaro()
        // staré časovače nesmí přežít službu, jinak by hlásily „nechodí data“ vedle nově spuštěné
        stopWatch()
        cancelDisc()
        main.removeCallbacksAndMessages(null)
        linked = false
        if (instance === this) instance = null
        // po ukončení nesmí zůstat staré „OK“
        alert = false
        episode = false
        noData = false
        status = "Nepřipojeno"
        stopScan()
        gatt?.close()
        gatt = null
        track?.release()
        try { tts?.shutdown() } catch (e: Exception) {}
        super.onDestroy()
    }


    // ---------- GPS a jízda ----------
    private var gpsOn = false
    private var lastLoc: android.location.Location? = null
    private val altF = AltFilter()
    private val climb = Climb()
    private val top = TopSpeed()
    private val geoid by lazy { Geoid(try { assets.open("geoid.bin").use { it.readBytes() } } catch (e: Exception) { ByteArray(0) }) }

    // barometr běží jen během jízdy spolu s GPS
    private var baroOn = false
    private var baroAlt = Double.NaN
    private var baroAt = 0L
    private val baroListener = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(e: android.hardware.SensorEvent) {
            val p = e.values[0].toDouble()
            if (p < 300 || p > 1100) return
            val a = Gap.pressureAlt(p)
            val now = android.os.SystemClock.elapsedRealtime()
            baroAlt = if (baroAlt.isNaN() || now - baroAt > 10000) a else baroAlt + (a - baroAlt) * 0.2
            baroAt = now
        }
        override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
    }

    private fun updateBaro() {
        val want = gpsOn && Trip.active
        if (want == baroOn) return
        val sm = getSystemService(Context.SENSOR_SERVICE) as android.hardware.SensorManager
        if (want) {
            baroOn = true
            baroAlt = Double.NaN
            climb.skip()
            val s = sm.getDefaultSensor(android.hardware.Sensor.TYPE_PRESSURE)
            val ok = s != null && sm.registerListener(baroListener, s, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
            log(if (ok) "stoupání: barometr" else "stoupání: z GPS, zařízení nemá barometr")
        } else {
            baroOn = false
            sm.unregisterListener(baroListener)
            baroAlt = Double.NaN
        }
    }
    private var saveAt = 0L

    private val locListener = object : android.location.LocationListener {
        override fun onLocationChanged(l: android.location.Location) { onFix(l) }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    private fun hasLocPerm(): Boolean =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun wantGps(): Boolean =
        displayWanted || (Trip.active && (prefs.getBoolean("tripBg", true) || ui != null))

    fun updateGps() {
        val want = wantGps() && hasLocPerm()
        if (want && !gpsOn) startGps() else if (!want && gpsOn) stopGps()
        updateBaro()
    }

    private fun startGps() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, fgNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            }
        } catch (e: Exception) {
            log("GPS: služba v popředí selhala (${e.javaClass.simpleName})")
        }
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            lm.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 1000L, 0f, locListener, Looper.getMainLooper())
            gpsOn = true
            lastLoc = null
            log("GPS zapnuto")
        } catch (e: Exception) {
            log("GPS se nepodařilo zapnout: ${e.javaClass.simpleName}")
        }
    }

    private fun stopGps() {
        if (!gpsOn) return
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            lm.removeUpdates(locListener)
        } catch (e: Exception) {
        }
        gpsOn = false
        Trip.speed = -1f
        Trip.lat = Double.NaN
        Trip.lon = Double.NaN
        Trip.bearing = -1f
        Trip.alt = Double.NaN
        altF.reset()
        climb.skip()
        top.reset()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, fgNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            }
        } catch (e: Exception) {
        }
        log("GPS vypnuto")
        ui?.onGps()
    }

    private fun baroFresh(): Boolean = !baroAlt.isNaN() && android.os.SystemClock.elapsedRealtime() - baroAt < 10000

    private var posSaved = 0L

    private fun onFix(l: android.location.Location) {
        if (NavSim.on) return
        val now = System.currentTimeMillis()
        // stará poloha z paměti (hned po startu GPS) se zahodí
        // stáří se měří od startu zařízení, aby nevadily špatně nastavené hodiny
        if ((android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1000000 > 10000) return
        val acc = if (l.hasAccuracy()) l.accuracy else 99f
        val prev = lastLoc
        // rychlost: nejdřív od GPS, jinak dopočet z dvou přesných poloh s rozumným odstupem
        var v = if (l.hasSpeed()) l.speed * 3.6f else -1f
        if (v < 0f && prev != null && acc <= 50f && prev.accuracy <= 50f) {
            val dt = (l.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1e9f
            if (dt in 0.5f..5f) v = prev.distanceTo(l) / dt * 3.6f
        }
        if (v > 120f) v = -1f
        if (v in 0f..1f) v = 0f
        Trip.speed = v
        if (v >= 0f) Trip.lastFixMs = now
        if (acc <= 50f) {
            Trip.lat = l.latitude
            Trip.lon = l.longitude
            // pro otevření mapy dřív, než GPS chytne signál
            if (now - posSaved > 10000) {
                posSaved = now
                prefs.edit().putString("lastPos", "${l.latitude},${l.longitude}").apply()
            }
            if (Nav.active) {
                Nav.update(l.latitude, l.longitude)
                Compare.tick(prefs)
                if (prefs.getBoolean("navVoice", true)) navSpeech(now)
                navGlance()
            }
            if (l.hasBearing() && v >= 3f) Trip.bearing = l.bearing
            if (Trip.active && acc <= 25f) {
                val t = Trip.trail
                val last = if (t.isEmpty()) null else t[t.size - 1]
                var far = true
                if (last != null) {
                    val res = FloatArray(1)
                    android.location.Location.distanceBetween(last[0], last[1], l.latitude, l.longitude, res)
                    far = res[0] >= 4f
                }
                if (far && t.size < 20000) Trip.addPoint(l.latitude, l.longitude)
            }
        }
        if (l.hasAltitude() && acc < 40f && (!l.hasVerticalAccuracy() || l.verticalAccuracyMeters <= 20f)) {
            // Android udává výšku nad elipsoidem, převede se na metry nad mořem
            if (altF.add(l.altitude - geoid.sep(l.latitude, l.longitude)) && !baroFresh()) climb.skip()
            Trip.alt = altF.alt
            Trip.altAt = now
        }
        if (Trip.active && acc <= 25f) {
            if (prev != null) {
                val dt = (l.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1000000
                val d = prev.distanceTo(l)
                if (dt in 1..20000) {
                    val kmh = d / (dt / 1000.0) * 3.6
                    val auto = prefs.getBoolean("autoPause", true)
                    val mv = if (v >= 0f) v else kmh.toFloat()
                    if (kmh <= 120 && (!auto || mv >= 1.5f)) {
                        Trip.km += d / 1000.0
                        Trip.movingMs += dt
                    }
                } else if (dt > 20000) {
                    top.reset()
                    val mv = Gap.movingMs(d.toDouble(), dt, prefs.getBoolean("autoPause", true))
                    if (mv >= 0) {
                        Trip.km += d / 1000.0
                        Trip.movingMs += mv
                    }
                }
            }
            if (l.hasSpeed() && v >= 0f) Trip.maxKmh = maxOf(Trip.maxKmh, top.add(v.toDouble())) else top.reset()
            val fresh = baroFresh()
            if (v >= 0f && (fresh || !Trip.alt.isNaN())) Trip.ascent += climb.add(if (fresh) baroAlt else Trip.alt, fresh, v >= 1.5f)
        }
        if (acc <= 25f) lastLoc = l
        if (Trip.active && now - saveAt > 10000) {
            saveAt = now
            Trip.save(prefs)
            updateFg()
        }
        ui?.onGps()
    }

    private fun tripStart() {
        Trip.reset()
        Trip.active = true
        lastLoc = null
        climb.reset()
        top.reset()
        Trip.save(prefs)
        log("jízda: start")
        updateGps()
        updateFg()
        ui?.onGps()
    }

    private fun tripStop() {
        Trip.active = false
        Trip.trail.clear()
        Trip.save(prefs)
        log("jízda: konec, ${Trip.kmText()} km")
        updateGps()
        updateFg()
        ui?.onGps()
    }

    // ---------- helpers ----------
    private fun stamp(): String =
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())

    private fun log(s: String) {
        logLines.add(stamp() + "  " + s)
        if (logLines.size > 1500) {
            for (i in 0 until 300) logLines.removeAt(0)
        }
        ui?.onLog(logLines.takeLast(30))
    }

    private fun hex(b: ByteArray): String =
        b.joinToString(" ") { String.format("%02x", it.toInt() and 0xff) }

    private fun setStatus(s: String) {
        status = s
        updateFg()
        ui?.onStatus(s)
        // autoConnect čeká na radar donekonečna, proto se po 30 s mění jen text, pokus běží dál
        main.removeCallbacks(connectingTimeout)
        if (s == "Připojuji…") main.postDelayed(connectingTimeout, 30000)
    }

    private val connectingTimeout: Runnable = Runnable { setStatus(OUT_OF_RANGE) }

    private fun setAlert(a: Boolean) {
        alert = a
        ui?.onAlert(a)
    }

    private fun openIntent(fromAlert: Boolean = false, nav: Boolean = false): PendingIntent {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        i.putExtra("from_alert", fromAlert)
        i.putExtra("from_nav", nav)
        return PendingIntent.getActivity(
            this, if (nav) 2 else if (fromAlert) 1 else 0, i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createChannels() {
        val st = NotificationChannel(CH_STATUS, "Stav radaru", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(st)
        val al = NotificationChannel(CH_ALERT, "Upozornění", NotificationManager.IMPORTANCE_HIGH)
        al.setSound(null, null)
        al.enableVibration(false)
        nm.createNotificationChannel(al)
    }

    private fun fgNotification(): Notification =
        Notification.Builder(this, CH_STATUS)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Radar")
            .setContentText(if (Trip.active) "Jízda běží · ${Trip.kmText()} km" else status)
            .setContentIntent(openIntent())
            .setOngoing(true)
            .build()

    private fun startFg() {
        val n = fgNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(1, n)
        }
    }

    private fun updateFg() {
        try {
            nm.notify(1, fgNotification())
        } catch (e: Exception) {
        }
    }

    private fun notice(id: Int, title: String, body: String, fullScreen: Boolean, nav: Boolean = false) {
        try {
            val b = Notification.Builder(this, CH_ALERT)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(openIntent())
            if (fullScreen) b.setFullScreenIntent(openIntent(true, nav), true)
            nm.notify(id, b.build())
        } catch (e: Exception) {
            log("oznámení: " + e.message)
        }
    }

    // ---------- sound ----------
    private fun playTone(k: Int, vib: Boolean, vol: Float = 1f) {
        try {
            val body = pcmCache.getOrPut(k) { Tones.pcm(k) }
            // výstup se po pauze probouzí a spolkl by začátek tónu; 17 má ticho už v sobě
            val pcm = if (k != 17 && android.os.SystemClock.elapsedRealtime() - toneUntil > 1000) Tones.lead + body else body
            track?.release()
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(Tones.RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val t = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(pcm, 0, pcm.size)
            t.setVolume(vol)
            t.play()
            track = t
            toneUntil = android.os.SystemClock.elapsedRealtime() + pcm.size * 1000L / Tones.RATE
        } catch (e: Exception) {
            log("zvuk: " + e.message)
        }
        if (vib) vibrate()
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        try {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            v.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
        }
    }

    /** Podle rychlosti: do 10 km/h poloviční, od 25 km/h plná; bez GPS plná. */
    private fun alarmVolume(): Float =
        if (!prefs.getBoolean("speedVol", false) || !Trip.hasFix()) 1f
        else (0.5f + (Trip.speed - 10f) / 30f).coerceIn(0.5f, 1f)

    private fun toneDetect() = prefs.getInt("tone", 0)
    private fun toneConnect() = prefs.getInt("toneConnect", 5)
    private fun toneDisconnect() = prefs.getInt("toneDisconnect", 6)

    // ---------- scan ----------
    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name ?: return
            val mac = result.device.address
            main.post {
                if (!foundMap.containsKey(mac)) {
                    foundMap[mac] = name
                    publishFound()
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            main.post {
                log("scan selhal, kód $errorCode")
                setStatus("Hledání selhalo (kód $errorCode), zkus to znovu")
            }
        }
    }

    private fun publishFound() {
        val list = foundMap.entries.map { Pair(it.key, it.value) }
            .sortedBy { if (it.second.contains("39048")) 0 else 1 }
        found = list
        ui?.onFound(list)
    }

    private fun adapter() =
        (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private fun startScan() {
        if (linked && gatt != null) {
            log("hledání ignorováno, radar je připojen")
            return
        }
        linked = false
        stopScan()
        scanGen++
        val gen = scanGen
        val ad = adapter()
        if (ad == null || !ad.isEnabled) {
            setStatus("Zapni Bluetooth")
            return
        }
        foundMap.clear()
        publishFound()
        scanner = ad.bluetoothLeScanner
        if (scanner == null && scanRetry < 5) {
            // těsně po zapnutí Bluetooth ještě skener není připraven
            scanRetry++
            log("scan: skener není připraven, zkouším znovu")
            setStatus("Hledám…")
            main.postDelayed({ startScan() }, 1000)
            return
        }
        scanRetry = 0
        try {
            scanner?.startScan(scanCb)
        } catch (e: Exception) {
            log("scan: " + e.message)
        }
        setStatus("Hledám…")
        log("scan: start")
        main.postDelayed({
            if (gen != scanGen) return@postDelayed
            stopScan()
            if (gatt == null) setStatus(if (foundMap.isEmpty()) "Radar nenalezen" else "Vyber radar")
        }, 15000)
    }

    private fun stopScan() {
        try {
            scanner?.stopScan(scanCb)
        } catch (e: Exception) {
        }
    }

    // ---------- connection ----------
    private fun connect(mac: String) {
        if (gatt != null && System.currentTimeMillis() - lastConnectMs < 4000) return
        lastConnectMs = System.currentTimeMillis()
        stopScan()
        userDisconnected = false
        prefs.edit().putString("mac", mac).apply()
        val ad = adapter()
        if (ad == null || !ad.isEnabled) {
            setStatus("Zapni Bluetooth")
            return
        }
        gatt?.close()
        started = false
        streamSeen = 0
        linked = false
        foundMap.clear()
        publishFound()
        setStatus("Připojuji…")
        try {
            val dev = ad.getRemoteDevice(mac)
            gatt = dev.connectGatt(this, false, cb, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            setStatus("Chyba připojení")
            log("connect: " + e.message)
        }
    }

    private fun disconnectUser() {
        userDisconnected = true
        val g = gatt
        val a = c02
        if (g != null && a != null) {
            writeNoResp(g, a, byteArrayOf(0x57, 0x09, 0x00))
            main.postDelayed({ gatt?.disconnect() }, 300)
        } else {
            g?.disconnect()
            if (g == null) setStatus("Odpojeno")
        }
        setAlert(false)
        episode = false
    }

    private fun quitAll() {
        stopGps()
        userDisconnected = true
        cancelDisc()
        val g = gatt
        val a = c02
        if (g != null && a != null) writeNoResp(g, a, byteArrayOf(0x57, 0x09, 0x00))
        main.postDelayed({
            gatt?.disconnect()
            gatt?.close()
            gatt = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }, 300)
    }

    private fun reconnectLater(dev: BluetoothDevice, delay: Long) {
        main.postDelayed({
            if (!userDisconnected && adapter()?.isEnabled == true) {
                try {
                    gatt = dev.connectGatt(this, true, cb, BluetoothDevice.TRANSPORT_LE)
                } catch (e: Exception) {
                    log("reconnect: " + e.message)
                }
            }
        }, delay)
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, st: Int, newState: Int) {
            main.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    logLines.clear()
                    packets = 0
                    log("připojeno")
                    Radars.onConnected(prefs, g.device.address, try { g.device.name } catch (e: Exception) { null })
                    if (Radars.diff) {
                        log("jiný radar než pojmenovaný: " + Radars.hw(prefs))
                        if (ui == null) notice(14, "Připojen jiný radar", "Připojen " + Radars.hw(prefs) + ", ne " + Radars.custom(prefs), false)
                        ui?.onDiffRadar()
                    }
                    cancelDisc()
                    playTone(toneConnect(), true)
                    setStatus("Připojeno, zjišťuji služby…")
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    log("odpojeno (kód $st)")
                    Radars.onDisconnected()
                    nm.cancel(14)
                    main.removeCallbacks(batTick)
                    stopWatch()
                    battery = -1
                    ui?.onBattery(-1)
                    val wasLinked = linked
                    linked = false
                    started = false
                    streamSeen = 0
                    c02 = null
                    c03 = null
                    setAlert(false)
                    episode = false
                    val dev = g.device
                    g.close()
                    if (userDisconnected) {
                        gatt = null
                        setStatus("Odpojeno")
                        playTone(toneDisconnect(), true)
                    } else {
                        if (wasLinked) {
                            setStatus("Radar odpojen, nehlídá!")
                            warnDisconnected()
                        }
                        reconnectLater(dev, if (wasLinked) 1000 else 3000)
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
            main.post {
                val s = g.getService(SVC)
                if (s == null) {
                    setStatus("Služba radaru nenalezena")
                    log("služba 8CE5CC01 nenalezena")
                    return@post
                }
                c02 = s.getCharacteristic(U02)
                c03 = s.getCharacteristic(U03)
                val a = c02
                val b = c03
                if (a == null || b == null) {
                    setStatus("Služba radaru je neúplná")
                    return@post
                }
                linked = true
                pendingNotify = b
                setStatus("Spouštím radar…")
                enableNotify(g, a)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) {
            if (c.uuid == BAT_CH && st == 0) {
                val v = c.value
                main.post { gotBattery(v) }
            }
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, st: Int) {
            if (c.uuid == BAT_CH && st == 0) main.post { gotBattery(value) }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) {
            if (st != 0) main.post { log("zápis status " + st) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, st: Int) {
            main.post {
                val p = pendingNotify
                if (p != null) {
                    pendingNotify = null
                    enableNotify(g, p)
                } else if (!started) {
                    started = true
                    startRadar()
                }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val v = c.value ?: return
            val copy = v.copyOf()
            main.post { stopReplay(); handle(copy) }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray
        ) {
            val copy = value.copyOf()
            main.post { stopReplay(); handle(copy) }
        }
    }

    @Suppress("DEPRECATION")
    private fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD) ?: return
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(d)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeNoResp(g: BluetoothGatt, c: BluetoothGattCharacteristic, bytes: ByteArray, withResp: Boolean = false) {
        try {
            val t = if (withResp) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            val ok: Boolean
            if (Build.VERSION.SDK_INT >= 33) {
                ok = g.writeCharacteristic(c, bytes, t) == 0
            } else {
                c.writeType = t
                c.value = bytes
                ok = g.writeCharacteristic(c)
            }
            if (!ok) log("zápis selhal: " + hex(bytes))
        } catch (e: Exception) {
            log("zápis: " + e.message)
        }
    }

    private fun restartStream() {
        val g = gatt ?: return
        val a = c02 ?: return
        log("restart proudu")
        writeNoResp(g, a, byteArrayOf(0x57, 0x09, 0x00))
        main.postDelayed({
            writeNoResp(g, a, byteArrayOf(0x57, 0x09, 0x01), true)
            log(">> 57 09 01 (s potvrzením)")
        }, 400)
    }

    // ---------- start sequence captured from Magene Utility ----------
    private fun b(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }

    private val batTick = object : Runnable {
        override fun run() {
            readBattery()
            if (linked) main.postDelayed(this, 300000)
        }
    }

    private fun readBattery() {
        val g = gatt ?: return
        val c = g.getService(BAT_SVC)?.getCharacteristic(BAT_CH)
        if (c == null) {
            log("baterie: služba 180F není")
            return
        }
        try {
            g.readCharacteristic(c)
        } catch (e: Exception) {
            log("baterie: " + e.message)
        }
    }

    private fun gotBattery(v: ByteArray?) {
        if (v == null || v.isEmpty()) return
        battery = v[0].toInt() and 0xff
        log("baterie radaru $battery %")
        ui?.onBattery(battery)
    }

    // ---------- přepínání režimu světla ----------
    // Radar umí jen "další režim" (57 0a 01); konkrétní režim se nastavuje opakovaným krokem.
    private var modeTarget = -1
    private var learnStart = -1
    private var learnList = ArrayList<Int>()
    private val modeTimeout = Runnable {
        if (modeBusy.isNotEmpty()) {
            log("režim: radar neodpověděl")
            modeEnd()
        }
    }

    private fun modeEnd() {
        main.removeCallbacks(modeTimeout)
        modeTarget = -1
        learnStart = -1
        modeBusy = ""
        modeStep = 0
        modeSteps = 0
        ui?.onModeInfo()
    }

    private fun loadModes() {
        if (!::prefs.isInitialized) return
        val raw = prefs.getString("mode_list", "") ?: ""
        modeList = raw.split(",").mapNotNull { it.trim().toIntOrNull() }
    }

    fun modesKnown(): Boolean {
        loadModes()
        return modeList.size >= 2 && modeList.contains(lightMode)
    }

    private fun stepNext() {
        val g = gatt ?: return modeEnd()
        val a = c02 ?: return modeEnd()
        writeNoResp(g, a, b(0x57, 0x0a, 0x01))
        log(">> 57 0a 01 (další režim)")
        modeStep += 1
        main.removeCallbacks(modeTimeout)
        main.postDelayed(modeTimeout, 3000)
        ui?.onModeInfo()
    }

    fun selectMode(t: Int) {
        if (modeBusy.isNotEmpty() || gatt == null || lightMode < 0 || t == lightMode) return
        loadModes()
        val from = modeList.indexOf(lightMode)
        val to = modeList.indexOf(t)
        modeSteps = if (from >= 0 && to >= 0) (to - from + modeList.size) % modeList.size else 0
        modeTarget = t
        modeStep = 0
        modeBusy = "Přepínám na " + lightName(t)
        log("režim: přepínám na " + lightName(t))
        stepNext()
    }

    fun learnModes() {
        if (modeBusy.isNotEmpty() || gatt == null || lightMode < 0) return
        learnStart = lightMode
        learnList = arrayListOf(lightMode)
        modeStep = 0
        modeSteps = 0
        modeBusy = "Zjišťuji režimy…"
        log("režim: zjišťuji, které režimy radar má")
        stepNext()
    }

    private fun modeReply(m: Int) {
        if (modeBusy.isEmpty()) return
        main.removeCallbacks(modeTimeout)
        if (learnStart >= 0) {
            if (m == learnStart || learnList.contains(m) || modeStep >= 10) {
                modeList = learnList.toList()
                prefs.edit().putString("mode_list", modeList.joinToString(",")).apply()
                log("režim: nalezeno " + modeList.joinToString(", ") { lightName(it) })
                modeEnd()
            } else {
                learnList.add(m)
                main.postDelayed({ if (modeBusy.isNotEmpty()) stepNext() }, 150)
            }
            return
        }
        if (m == modeTarget) {
            log("režim: hotovo, " + lightName(m))
            modeEnd()
        } else if (modeStep >= 10) {
            log("režim: cíl nenalezen")
            modeEnd()
        } else {
            main.postDelayed({ if (modeBusy.isNotEmpty()) stepNext() }, 150)
        }
    }

    // radar drží seznam zapnutých režimů jako bitovou masku (57 0b 00 -> 57 0b 00 MM, bit n = režim n)
    fun requestModes() {
        val g = gatt ?: return
        val a = c02 ?: return
        writeNoResp(g, a, b(0x57, 0x0b, 0x00))
        log(">> 57 0b 00 (zapnuté režimy)")
    }

    private fun gotModeMask(mask: Int) {
        val list = (0..7).filter { (mask shr it) and 1 == 1 }
        if (list.isEmpty()) return
        modeList = list
        prefs.edit().putString("mode_list", list.joinToString(",")).apply()
        log("zapnuté režimy (maska " + Integer.toHexString(mask) + "): " + list.joinToString(", ") { lightName(it) })
        ui?.onModeInfo()
    }

    private var brakeReading = false
    private var brakeWant = 0
    private var brakeOld = 0
    private var brakeForm = 0
    private val brakeTimeout = Runnable { brakeDone("Radar neodpověděl, stav ověř v oficiální appce.") }

    /**
     * Zápis brzdového světla. Příkaz není zachycený z oficiální appky, je odhadnutý,
     * proto se po každém zápisu hodnota přečte zpátky.
     */
    fun setBrake(mask: Int) {
        if (gatt == null || c02 == null || brakeMask < 0 || brakeBusy || modeBusy.isNotEmpty() || mask == brakeMask) return
        brakeBusy = true
        brakeWant = mask
        brakeOld = brakeMask
        brakeForm = 0
        brakeSend()
    }

    private fun brakeSend() {
        val g = gatt ?: return brakeDone("Radar se odpojil.")
        val a = c02 ?: return brakeDone("Radar se odpojil.")
        brakeReading = false
        val cmd = if (brakeForm == 0) b(0x57, 0x0c, 0x01, brakeWant, 0, 0, 0) else b(0x57, 0x0c, 0x01, brakeWant)
        writeNoResp(g, a, cmd)
        log(">> " + hex(cmd) + " (brzdové světlo)")
        main.removeCallbacks(brakeTimeout)
        main.postDelayed(brakeTimeout, 4000)
        main.postDelayed({
            val g2 = gatt
            val a2 = c02
            if (brakeBusy && g2 != null && a2 != null) {
                brakeReading = true
                writeNoResp(g2, a2, b(0x57, 0x0c, 0x00))
                log(">> 57 0c 00")
            }
        }, 700)
    }

    private fun brakeCheck() {
        brakeReading = false
        main.removeCallbacks(brakeTimeout)
        when {
            brakeMask == brakeWant -> brakeDone("")
            brakeMask != brakeOld -> brakeDone("Radar nastavil něco jiného, stav zkontroluj v oficiální appce.")
            brakeForm == 0 -> { brakeForm = 1; brakeSend() }
            else -> brakeDone("Radar příkaz nepřijal, nic se nezměnilo.")
        }
    }

    private fun brakeDone(msg: String) {
        if (!brakeBusy) return
        brakeBusy = false
        brakeReading = false
        main.removeCallbacks(brakeTimeout)
        log("brzdové světlo: " + msg.ifEmpty { "nastaveno" } + " (maska " + Integer.toHexString(brakeMask) + ")")
        ui?.onBrake(msg)
    }

    private fun startRadar() {
        val a = c02 ?: return
        val c = c03 ?: return
        val steps = listOf(
            Pair(c, b(0x51, 0x2b, 0x03, 0x00, 0xff, 0xff, 0xff)),
            Pair(c, b(0x51, 0x21, 0x04, 0x00, 0xff, 0xff, 0xff, 0x00)),
            Pair(c, b(0x51, 0x22, 0x03, 0x00, 0x00, 0x01, 0xff)),
            Pair(c, b(0x51, 0x22, 0x03, 0x00, 0x01, 0x33, 0xff)),
            Pair(a, b(0x57, 0x0b, 0x00)),
            Pair(a, b(0x57, 0x02)),
            Pair(a, b(0x57, 0x0c, 0x00)),
            Pair(a, b(0x57, 0x0d, 0x00)),
            Pair(a, b(0x57, 0x44, 0x00)),
            Pair(a, b(0x57, 0x00)),
            Pair(a, b(0x57, 0x0a, 0x00)),
            Pair(a, b(0x57, 0x09, 0x01))
        )
        runSteps(steps, 0)
    }

    private fun runSteps(steps: List<Pair<BluetoothGattCharacteristic, ByteArray>>, i: Int) {
        val g = gatt ?: return
        if (i >= steps.size) {
            foundMap.clear()
            publishFound()
            main.removeCallbacks(batTick)
            main.postDelayed(batTick, 1000)
            setStatus("Radar běží")
            log("start odeslán")
            lastData = System.currentTimeMillis()
            main.removeCallbacks(watch)
            main.postDelayed(watch, 1000)
            main.postDelayed({ if (streamSeen == 0) restartStream() }, 3000)
            return
        }
        writeNoResp(g, steps[i].first, steps[i].second)
        log(">> " + hex(steps[i].second))
        main.postDelayed({ runSteps(steps, i + 1) }, 150)
    }

    // ---------- přehrání záznamu ----------
    private var replayTick: Runnable? = null

    /** Pošle rámce ze záznamu do stejného zpracování jako z radaru, se stejným časováním. */
    private fun replay(text: String) {
        fun toast(s: String) = android.widget.Toast.makeText(applicationContext, s, android.widget.Toast.LENGTH_LONG).show()
        if (linked) { toast("Nejdřív odpoj radar, pak záznam přehraju."); return }
        stopReplay()
        val hold = prefs.getInt("holdSec", 10) * 1000L
        val time = Regex("""(\d\d):(\d\d):(\d\d)\.(\d{3})""")
        val frame = Regex("""57 09 00 30(?: [0-9a-fA-F]{2}){7}""")
        val ev = ArrayList<Pair<Long, ByteArray?>>()
        var shift = 0L
        for (line in text.lines()) {
            val m = time.find(line) ?: continue
            val f = frame.find(line)?.value?.split(" ")?.map { it.toInt(16).toByte() }?.toByteArray()
            if (f == null && (ev.isEmpty() || !(line.contains("klid") || line.contains("konec detekce")))) continue
            val (h, mi, s, ms) = m.destructured
            var t = ((h.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000 + ms.toLong() - shift
            // dlouhé ticho mezi auty se zkrátí
            val last = ev.lastOrNull()?.first
            if (last != null && t - last > hold + 3000) { shift += t - last - hold - 3000; t = last + hold + 3000 }
            ev.add(t to f)
        }
        if (ev.isEmpty()) { toast("Ve schránce není žádný záznam z radaru."); return }
        val idle = byteArrayOf(0x57, 0x09, 0x00, 0x30, 0, 0, 0, 0, 0, 0, 0)
        val began = android.os.SystemClock.elapsedRealtime()
        var i = 0
        episode = false
        lastHex = ""
        replaying = true
        log("přehrávání záznamu")
        val r = object : Runnable {
            override fun run() {
                val t = ev[0].first + android.os.SystemClock.elapsedRealtime() - began
                while (i + 1 < ev.size && ev[i + 1].first <= t) i++
                val f = ev[i].second
                // za posledním rámcem před tichem auto nezůstává stát
                val keep = if (i + 1 < ev.size && ev[i + 1].first - ev[i].first <= 1000) 1000 else 300
                handle(if (f == null || t - ev[i].first > keep) idle else f)
                if (t > ev.last().first + hold + 2000) stopReplay() else main.postDelayed(this, 125)
            }
        }
        replayTick = r
        r.run()
    }

    private fun stopReplay() {
        val r = replayTick ?: return
        main.removeCallbacks(r)
        replayTick = null
        replaying = false
        clearCars()
        setAlert(false)
        episode = false
        lastHex = ""
        log("konec přehrávání")
    }

    // ---------- data ----------
    private fun handle(bytes: ByteArray) {
        val h = hex(bytes)
        packets += 1
        lastPacket = h
        ui?.onPackets(packets, h)
        lastData = System.currentTimeMillis()
        if (noData) {
            noData = false
            noDataWarned = false
            noDataDropped = false
            nm.cancel(13)
            setStatus("Radar běží")
            log("data zpět")
            ui?.onLink(false)
        }
        if (bytes.size >= 4 && bytes[0].toInt() == 0x57 && bytes[1].toInt() == 0x0a) {
            val m = bytes[3].toInt() and 0xff
            val changed = m != lightMode
            if (changed) {
                lightMode = m
                log("režim světla: " + lightName(m))
                ui?.onLight(m)
            }
            if (changed) modeReply(m)
        }

        if (bytes.size >= 4 && bytes[0].toInt() == 0x57 && bytes[1].toInt() == 0x0b) gotModeMask(bytes[3].toInt() and 0xff)

        // během zápisu platí jen odpověď na následné čtení, potvrzení zápisu by mohlo vypadat stejně
        if (bytes.size >= 4 && bytes[0].toInt() == 0x57 && bytes[1].toInt() == 0x0c && (!brakeBusy || brakeReading)) {
            brakeMask = bytes[3].toInt() and 0xff
            if (brakeReading) brakeCheck() else ui?.onModeInfo()
        }

        if (bytes.size >= 2 && bytes[0].toInt() == 0x57 && bytes[1].toInt() == 0x09) streamSeen += 1
        val isStatus = bytes.size == 11 && bytes[0].toInt() == 0x57 &&
            bytes[1].toInt() == 0x09 && bytes[3].toInt() == 0x30
        val prevN = carCount
        val prevU = lastUnits
        if (isStatus && bytes[4].toInt() != 0) ending = false
        if (isStatus) updateCars(bytes)
        if (isStatus && bytes[4].toInt() != 0) {
            val now = System.currentTimeMillis()
            lastHit = now
            closest = minOf(closest, carDists.firstOrNull() ?: 999)
            if (h != lastHex) {
                log((if (alert) "zmena    " else "DETEKCE  ") + h)
                lastHex = h
            }
            val first = !episode
            if (first && Trip.active && !replaying) Trip.warns += 1
            episode = true
            if (!alert) setAlert(true)
            val unitsNow = if (carCount == 1) bytes[6].toInt() and 0xff else -1
            val isNew = first || carCount > prevN || (carCount == 1 && prevU >= 0 && unitsNow > prevU + 3)
            val dur = (Tones.duration(toneDetect()) * 1000).toLong() + 400
            val rep = prefs.getInt("repeatMode", 1)
            val gap = if (first) dur else 4000L
            val allow = first || rep == 2 || (rep == 1 && isNew)
            val doBeep = if (rep == 2 && !first) true else isNew
            if (allow && doBeep && now - lastBeep > gap) {
                lastBeep = now
                playTone(toneDetect(), true, alarmVolume())
            }
            if (ui == null && isNew && now - lastNotif > 4000) {
                lastNotif = now
                notice(2, "Auto za tebou!", "Radar zachytil přijíždějící vozidlo.", true)
            }
            return
        }
        if (isStatus) {
            idleCount += 1
            if (idleCount % 80 == 1) log("klid (celkem $idleCount)")
            val quiet = System.currentTimeMillis() - lastHit
            if (alert && !ending && quiet > 600) { ending = true; ui?.onCars() }
            // 950 ms trvá animace odjezdu, klid se počítá až po ní
            if (alert && quiet > (if (passedNear) 950 + prefs.getInt("calmMs", 1500) else 800)) setAlert(false)
            if (closest <= 20 && quiet > 600) {
                closest = 999
                // po výpadku spojení už tón nedává smysl
                if (quiet < 10000L && prefs.getBoolean("clearTone", false)) playTone(prefs.getInt("clearToneKind", 17), false, prefs.getInt("clearVol", 50) / 100f)
            }
            if (episode && quiet > prefs.getInt("holdSec", 10) * 1000L) {
                episode = false
                lastHex = ""
                nm.cancel(2)
                log("konec detekce")
            }
            return
        }
        if (!(bytes.size >= 2 && bytes[0].toInt() == 0x57 && bytes[1].toInt() == 0x09)) {
            log(h)
        }
    }

    // ---------- disconnect warnings ----------
    private fun warnDisconnected() {
        playTone(toneDisconnect(), true)
        main.postDelayed({ playTone(toneDisconnect(), true) }, 800)
        notice(10, "Radar odpojen", "Radar tě teď nehlídá.", false)
        val r1 = Runnable { notice(11, "Radar odpojen", "Radar tě pořád nehlídá.", false) }
        val r2 = Runnable { notice(12, "Radar odpojen", "Radar tě pořád nehlídá.", false) }
        discRunnables.add(r1)
        discRunnables.add(r2)
        main.postDelayed(r1, 60000)
        main.postDelayed(r2, 180000)
    }

    private fun cancelDisc() {
        for (r in discRunnables) main.removeCallbacks(r)
        discRunnables.clear()
        nm.cancel(10)
        nm.cancel(11)
        nm.cancel(12)
    }
}
