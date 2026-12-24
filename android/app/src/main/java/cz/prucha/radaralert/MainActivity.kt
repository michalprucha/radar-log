package cz.prucha.radaralert

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class SpeedView(c: Context) : View(c) {
    private var shown = 0f
    private var anim: android.animation.ValueAnimator? = null
    var speed = 0f
        set(v) {
            if (v == field) return
            field = v
            anim?.cancel()
            val a = android.animation.ValueAnimator.ofFloat(shown, v)
            a.duration = 900
            a.interpolator = android.view.animation.DecelerateInterpolator()
            a.addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            anim = a
            a.start()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    companion object {
        private val STOPS = floatArrayOf(0f, 22f, 36f, 48f, 60f)
        private val COLS = intArrayOf(
            Color.rgb(61, 220, 151), Color.rgb(163, 230, 53), Color.rgb(255, 212, 59),
            Color.rgb(255, 159, 67), Color.rgb(255, 77, 77)
        )

        // barva zóny podle rychlosti: zelená, limetková, žlutá, oranžová, červená
        fun zone(v: Float): Int {
            val x = v.coerceIn(0f, 60f)
            for (i in 0 until STOPS.size - 1) {
                if (x <= STOPS[i + 1]) {
                    val t = (x - STOPS[i]) / (STOPS[i + 1] - STOPS[i])
                    val a = COLS[i]
                    val b = COLS[i + 1]
                    return Color.rgb(
                        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
                        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
                        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
                    )
                }
            }
            return COLS.last()
        }
    }

    override fun onDraw(cv: Canvas) {
        val size = minOf(width, height).toFloat()
        val k = size / 300f
        val cx = width / 2f
        val cy = height / 2f
        val r = 124f * k
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        val sp = shown.coerceIn(0f, 60f)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 12f * k
        p.color = Color.rgb(38, 51, 77)
        cv.drawArc(rect, 135f, 270f, false, p)
        if (sp > 0f) {
            // oblouk se vybarvuje po malých úsecích podle rychlosti
            p.strokeCap = Paint.Cap.BUTT
            var v = 0f
            while (v < sp) {
                val e = minOf(sp, v + 0.95f)
                p.color = zone((v + e) / 2f)
                cv.drawArc(rect, 135f + 270f * v / 60f, 270f * (e - v) / 60f, false, p)
                v += 0.8f
            }
            p.style = Paint.Style.FILL
            for (vv in floatArrayOf(0f, sp)) {
                val a0 = Math.toRadians(135.0 + 270.0 * vv / 60.0)
                p.color = zone(vv)
                cv.drawCircle((cx + r * Math.cos(a0)).toFloat(), (cy + r * Math.sin(a0)).toFloat(), 6f * k, p)
            }
        }
        p.strokeCap = Paint.Cap.ROUND
        p.textAlign = Paint.Align.CENTER
        for (i in 0..60 step 5) {
            val a = Math.toRadians(135.0 + 270.0 * i / 60.0)
            val big = i % 10 == 0
            val on = i <= sp
            val r0 = r - 12f * k
            val r1 = r - (if (big) 26f else 21f) * k
            p.style = Paint.Style.STROKE
            p.strokeWidth = (if (big) 2.5f else 1.2f) * k
            p.color = zone(i.toFloat())
            p.alpha = if (on) (if (big) 255 else 170) else (if (big) 115 else 60)
            cv.drawLine((cx + r0 * Math.cos(a)).toFloat(), (cy + r0 * Math.sin(a)).toFloat(),
                (cx + r1 * Math.cos(a)).toFloat(), (cy + r1 * Math.sin(a)).toFloat(), p)
            if (big) {
                val rt = r - 42f * k
                p.style = Paint.Style.FILL
                p.textSize = 12f * k * 1.1f
                p.isFakeBoldText = true
                p.color = zone(i.toFloat())
                p.alpha = if (on) 255 else 140
                cv.drawText(i.toString(), (cx + rt * Math.cos(a)).toFloat(), (cy + rt * Math.sin(a)).toFloat() + 4f * k, p)
                p.isFakeBoldText = false
            }
        }
        p.alpha = 255
        val a = Math.toRadians(135.0 + 270.0 * sp / 60.0)
        val rn = r - 6f * k
        val nx = (cx + rn * Math.cos(a)).toFloat()
        val ny = (cy + rn * Math.sin(a)).toFloat()
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        val zc = zone(sp)
        // záře kolem ručičky
        p.strokeWidth = 12f * k
        p.color = zc
        p.alpha = 60
        cv.drawLine(cx, cy, nx, ny, p)
        p.alpha = 255
        p.strokeWidth = 5f * k
        cv.drawLine(cx, cy, nx, ny, p)
        p.style = Paint.Style.FILL
        p.color = Color.rgb(14, 20, 32)
        cv.drawCircle(cx, cy, 64f * k, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * k
        p.color = Color.rgb(38, 51, 77)
        cv.drawCircle(cx, cy, 64f * k, p)
    }
}

class RadarView(c: Context) : View(c) {
    var mode = 0 // 0 nepřipojeno, 1 čisto, 2 poplach
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(cv: Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 4 * d
        val col = when (mode) { 1 -> Color.rgb(61, 220, 151); 2 -> Color.WHITE; else -> Color.rgb(90, 162, 255) }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2 * d
        p.color = col
        p.alpha = 40; cv.drawCircle(cx, cy, r, p)
        p.alpha = 80; cv.drawCircle(cx, cy, r * 0.74f, p)
        p.alpha = 130; cv.drawCircle(cx, cy, r * 0.5f, p)
        p.alpha = 255
        p.style = Paint.Style.FILL
        val u = r * 0.32f
        if (mode == 0) {
            cv.drawCircle(cx, cy, u * 0.4f, p)
            return
        }
        cv.drawCircle(cx, cy, u, p)
        val dark = if (mode == 1) Color.rgb(14, 20, 32) else Color.rgb(200, 32, 14)
        if (mode == 1) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = u * 0.16f
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = dark
            val path = Path()
            path.moveTo(cx - 0.4f * u, cy + 0.02f * u)
            path.lineTo(cx - 0.1f * u, cy + 0.32f * u)
            path.lineTo(cx + 0.45f * u, cy - 0.3f * u)
            cv.drawPath(path, p)
        } else {
            p.color = dark
            val cabin = Path()
            cabin.moveTo(cx - 0.62f * u, cy + 0.05f * u)
            cabin.lineTo(cx - 0.4f * u, cy - 0.45f * u)
            cabin.lineTo(cx + 0.4f * u, cy - 0.45f * u)
            cabin.lineTo(cx + 0.62f * u, cy + 0.05f * u)
            cabin.close()
            cv.drawPath(cabin, p)
            cv.drawRoundRect(RectF(cx - 0.8f * u, cy + 0.02f * u, cx + 0.8f * u, cy + 0.58f * u), u * 0.12f, u * 0.12f, p)
            p.color = Color.WHITE
            cv.drawCircle(cx - 0.45f * u, cy + 0.28f * u, u * 0.09f, p)
            cv.drawCircle(cx + 0.45f * u, cy + 0.28f * u, u * 0.09f, p)
        }
        p.strokeCap = Paint.Cap.BUTT
    }
}

class MainActivity : Activity(), UiListener {

    private val BG = Color.rgb(14, 20, 32)
    private val SURF = Color.rgb(23, 32, 51)
    private val TXT = Color.rgb(238, 242, 248)
    private val MUTED = Color.rgb(154, 167, 189)
    private val GREEN = Color.rgb(61, 220, 151)
    private val RED = Color.rgb(200, 32, 14)
    private val ORANGE = Color.rgb(255, 159, 67)
    private val BORDER = Color.rgb(51, 66, 95)

    private lateinit var prefs: SharedPreferences
    private lateinit var root: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var chipTv: TextView
    private lateinit var heroView: RadarView
    private lateinit var bigTv: TextView
    private lateinit var subTv: TextView
    private lateinit var carRow: LinearLayout
    private lateinit var carNote: TextView
    private val carLabels = ArrayList<TextView>()
    private val carVals = ArrayList<TextView>()
    private val carBoxes = ArrayList<LinearLayout>()
    private lateinit var packetsTv: TextView
    private lateinit var lightTv: TextView
    private lateinit var modeSubTv: TextView
    private lateinit var modeArrow: TextView
    private lateinit var modeWrap: LinearLayout
    private lateinit var modeCardV: LinearLayout
    private lateinit var scanBtn: Button
    private lateinit var reconnBtn: Button
    private lateinit var lastRadarTv: TextView
    private lateinit var radarTv: TextView
    private var radarRowTv: TextView? = null
    private var modePopup: android.widget.PopupWindow? = null
    private var modeOpen = false
    private var noData = false
    private lateinit var lastTv: TextView
    private lateinit var batteryTv: TextView
    private lateinit var versionTv: TextView
    private lateinit var logTv: TextView
    private lateinit var foundBox: LinearLayout
    private lateinit var updateBtn: Button
    private lateinit var fsBtn: Button
    private var updateChecked = false
    private var updateInfo: Updater.Info? = null
    private val cards = ArrayList<View>()
    private val outlineBtns = ArrayList<Button>()
    private val mutedTvs = ArrayList<TextView>()
    private val soundLabels = HashMap<String, TextView>()
    private var alertOn = false
    private var statusStr = "Nepřipojeno"

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(null, Typeface.BOLD)
        return t
    }

    private fun bg(color: Int, radius: Int, stroke: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(radius).toFloat()
        if (stroke != 0) g.setStroke(dp(1), stroke)
        return g
    }

    private fun btn(text: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.textSize = 15f
        b.setTypeface(null, Typeface.BOLD)
        b.setOnClickListener { onClick() }
        outlineBtns.add(b)
        return b
    }

    private fun lp(top: Int = 0): LinearLayout.LayoutParams {
        val l = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        l.topMargin = dp(top)
        return l
    }

    private fun send(action: String, extra: (Intent) -> Unit = {}) {
        val i = Intent(this, RadarService::class.java)
        i.action = action
        extra(i)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    }

    private fun neededPermissions(): List<String> {
        val l = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            l.add(Manifest.permission.BLUETOOTH_SCAN)
            l.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            l.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    private fun missingPermissions(): List<String> =
        neededPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun ensurePermissions(): Boolean {
        val m = missingPermissions()
        if (m.isEmpty()) return true
        requestPermissions(m.toTypedArray(), 1)
        return false
    }

    private fun versionText(): String {
        return try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            "Verze ${pi.versionName} (build ${buildCode(pi)})"
        } catch (e: Exception) {
            "Verze ?"
        }
    }

    @Suppress("DEPRECATION")
    private fun buildCode(pi: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.setPadding(dp(16), dp(12), dp(16), dp(12))
        cards.add(c)
        return c
    }

    private fun hasLocPerm(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun setMode(m: Int) {
        if ((m == 1 || m == 3) && !hasLocPerm()) {
            pendingMode = m
            AlertDialog.Builder(this)
                .setTitle(if (m == 3) "Zapnout mapu?" else "Zapnout rychloměr?")
                .setMessage("Rychloměr a mapa berou polohu, rychlost a nadmořskou výšku z GPS. Poloha se používá jen když je rychloměr nebo mapa zobrazená či běží jízda a nikam se neodesílá. Mapa si dlaždice stahuje z OpenStreetMap, odesílá se jen oblast, kterou zobrazuješ.\n\nGPS zvyšuje spotřebu baterie.")
                .setPositiveButton("Povolit polohu") { _, _ ->
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
                }
                .setNegativeButton("Zůstat u Radaru", null)
                .show()
            return
        }
        mode = m
        applyMode()
    }

    private fun applyMode() {
        RadarService.displayWanted = started && (mode == 1 || mode == 3)
        RadarService.instance?.updateGps()
        val on = Color.rgb(61, 220, 151)
        for ((t, m) in listOf(segRadar to 0, segSpeed to 1, segMap to 3, segTrips to 2)) {
            t.setTextColor(if (mode == m) on else MUTED)
            t.background = if (mode == m) bg(Color.rgb(19, 38, 31), 11, Color.rgb(30, 90, 67)) else bg(Color.TRANSPARENT, 11)
        }
        val showSpeed = mode == 1 && !alertOn
        val showTrips = mode == 2 && !alertOn
        val showMap = mode == 3
        val showHero = (alertOn && !showMap) || mode == 0
        heroBox.visibility = if (showHero) View.VISIBLE else View.GONE
        speedBox.visibility = if (showSpeed) View.VISIBLE else View.GONE
        tripsBox.visibility = if (showTrips) View.VISIBLE else View.GONE
        mapBox.visibility = if (showMap) View.VISIBLE else View.GONE
        if (showMap) { ensureMapWeb(); mapWeb?.onResume() } else mapWeb?.onPause()
        statsRow.visibility = if (showHero) View.VISIBLE else View.GONE
        modeWrap.visibility = statsRow.visibility
        if (showTrips) refreshTrips()
        segRow.visibility = if (alertOn && !showMap) View.GONE else View.VISIBLE
        tripBanner.visibility = if (mode != 1 && mode != 3 && Trip.active && !alertOn) View.VISIBLE else View.GONE
        updateSpeed()
        applyNavFull()
    }

    private fun updateSpeed() {
        if (!::speedTv.isInitialized) return
        val has = Trip.hasFix()
        speedTv.text = if (has) Math.round(Trip.speed).toString() else "–"
        speedTv.setTextColor(if (has) SpeedView.zone(Trip.speed) else TXT)
        speedView.speed = if (has) Trip.speed else 0f
        kmTv.text = Trip.kmText() + " km"
        kmTv.setTextColor(if (Trip.active) GREEN else TXT)
        altTv.text = if (Trip.alt.isNaN() || !has) "–" else Math.round(Trip.alt).toString() + " m"
        speedNote.text = when {
            Trip.active -> "Jízda běží · " + Trip.timeText() + (if (prefs.getBoolean("tripBg", true)) " · GPS běží i na pozadí" else "")
            has -> "Jízda neběží · GPS jen pro rychloměr"
            else -> "Hledám GPS signál…"
        }
        tripBtn.text = if (Trip.active) "Ukončit jízdu" else "Začít jízdu"
        tripBtn.setTextColor(if (Trip.active) Color.rgb(255, 143, 126) else BG)
        tripBtn.background = if (Trip.active) bg(Color.argb(20, 255, 143, 126), 16, Color.rgb(255, 143, 126)) else bg(GREEN, 16)
        bannerTv.text = Trip.kmText() + " km · " + Trip.timeText()
        if (mode != 1 && mode != 3 && Trip.active && !alertOn) tripBanner.visibility = View.VISIBLE else tripBanner.visibility = View.GONE
        updateMap()
    }

    inner class MapHost {
        @android.webkit.JavascriptInterface
        fun ready() { runOnUiThread { mapReady = true; mapSent = 0; navSent = -1; updateMap() } }
        @android.webkit.JavascriptInterface
        fun follow(v: Boolean) { runOnUiThread { mapFollow = v; mapCenter.alpha = if (v) 0.55f else 1f } }
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun ensureMapWeb() {
        if (mapWeb != null) return
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(Color.rgb(16, 24, 38))
        val st = w.settings
        st.javaScriptEnabled = true
        st.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        st.userAgentString = st.userAgentString + " RadarAlert/1.52"
        st.domStorageEnabled = true
        w.addJavascriptInterface(MapHost(), "Host")
        w.webViewClient = OfflineClient()
        w.loadUrl("file:///android_asset/map.html" + vq("?"))
        mapFrame.addView(w, 0, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        mapWeb = w
    }

    /** Při navigaci zabere mapa celou obrazovku, tlačítka zůstanou dole. */
    private fun applyNavFull() {
        if (!::mapBox.isInitialized) return
        if (Nav.active && !lastNavActive) navFull = true
        lastNavActive = Nav.active
        val full = mode == 3 && Nav.active && navFull
        val vis = if (full) View.GONE else View.VISIBLE
        headView?.visibility = vis
        statusTv.visibility = vis
        if (mode == 3) segRow.visibility = vis
        routesBtnV?.visibility = vis
        offBtnV?.visibility = vis
        navFullBtn.visibility = if (mode == 3 && Nav.active) View.VISIBLE else View.GONE
        navFullBtn.text = if (navFull) "Zmenšit" else "Celá obrazovka"
        mapRemBox.visibility = if (Nav.active) View.VISIBLE else View.GONE
        mapRemTv.text = Nav.distText(Math.max(0.0, Nav.totalM - Nav.progressM))
    }

    private fun updateMap() {
        if (!::mapBox.isInitialized) return
        applyNavFull()
        if (mode != 3) return
        val has = Trip.hasFix()
        val pos = !Trip.lat.isNaN()
        mapSpeedTv.text = if (has) Math.round(Trip.speed).toString() else "–"
        mapSpeedTv.setTextColor(if (has) SpeedView.zone(Trip.speed) else TXT)
        mapKmTv.text = Trip.kmText() + " km"
        mapNote.text = when {
            Trip.active -> "Jízda běží · " + Trip.timeText() + " · " + Trip.kmText() + " km"
            pos -> "Jízda neběží · GPS jen pro mapu"
            else -> "Hledám GPS signál…"
        }
        if (Nav.active) {
            mapNote.text = "Navigace · zbývá " + Nav.distText(Math.max(0.0, Nav.totalM - Nav.progressM)) + " · " + mapNote.text
            navBanner.visibility = View.VISIBLE
            navVoiceBtn.visibility = View.VISIBLE
            navVoiceBtn.text = if (prefs.getBoolean("navVoice", true)) "🔊" else "🔇"
            if (Nav.off) {
                navBanner.text = "⚠ Jsi mimo trasu · " + Math.round(Nav.offM) + " m\nKlepni pro přepočet z místa, kde jsi"
                navBanner.textSize = 16f
                navBanner.setTextColor(Color.rgb(14, 20, 32))
                navBanner.background = bg(Color.rgb(255, 176, 32), 16)
            } else {
                navBanner.text = Nav.turnArrow(Nav.nextTurnType) + "  " + Nav.distText(Nav.nextTurnM) + "\n" + (if (Nav.finished) "Jsi v cíli" else Nav.turnText(Nav.nextTurnType))
                navBanner.textSize = 22f
                navBanner.setTextColor(Color.rgb(14, 20, 32))
                navBanner.background = bg(GREEN, 16)
            }
            planBtn.text = "Ukončit navigaci"
            planBtn.setTextColor(Color.rgb(255, 143, 126))
            planBtn.background = bg(Color.TRANSPARENT, 16, Color.rgb(255, 143, 126))
        } else {
            navBanner.visibility = View.GONE
            navVoiceBtn.visibility = View.GONE
            planBtn.text = "Naplánovat trasu"
            planBtn.setTextColor(TXT)
            planBtn.background = bg(Color.TRANSPARENT, 16, Color.rgb(51, 66, 95))
        }
        mapNote.setTextColor(if (Trip.active) GREEN else MUTED)
        mapTripBtn.text = if (Trip.active) "Ukončit jízdu" else "Začít jízdu"
        mapTripBtn.setTextColor(if (Trip.active) Color.rgb(255, 143, 126) else BG)
        mapTripBtn.background = if (Trip.active) bg(Color.argb(20, 255, 143, 126), 16, Color.rgb(255, 143, 126)) else bg(GREEN, 16)
        val n = RadarService.carCount
        if (alertOn && n > 0) {
            mapBanner.visibility = View.VISIBLE
            mapBanner.text = if (n > 1) "Auta za tebou ($n)" else "Auto za tebou" + (if (RadarService.carDist >= 0) ", ${RadarService.carDist} m" else "")
        } else mapBanner.visibility = View.GONE
        val w = mapWeb
        if (w == null || !mapReady) return
        if (navSent != Nav.version) {
            navSent = Nav.version
            if (Nav.active) {
                val r = BRouter.Result(Nav.pts, 0.0, 0.0, 0.0, DoubleArray(4), "", false, -1.0, Nav.cls)
                w.evaluateJavascript("ZS(" + BRouter.runsJs(r) + ",true)", null)
            } else w.evaluateJavascript("Y()", null)
        }
        if (pos) w.evaluateJavascript("P(${Trip.lat},${Trip.lon},${Trip.bearing})", null)
        val t = Trip.trail
        if (t.size < mapSent) { w.evaluateJavascript("TC()", null); mapSent = 0 }
        if (t.size > mapSent) {
            val sb = StringBuilder("T([")
            for (i in mapSent until t.size) { if (i > mapSent) sb.append(','); sb.append(t[i][0]).append(',').append(t[i][1]) }
            sb.append("])")
            w.evaluateJavascript(sb.toString(), null)
            mapSent = t.size
        }
        if (alertOn && n == 1 && RadarService.carDist >= 0 && pos && Trip.bearing >= 0f) {
            val br = Math.toRadians(Trip.bearing + 180.0)
            val d = RadarService.carDist.toDouble()
            val la = Trip.lat + d * Math.cos(br) / 111320.0
            val lo = Trip.lon + d * Math.sin(br) / (111320.0 * Math.cos(Math.toRadians(Trip.lat)))
            w.evaluateJavascript("C($la,$lo)", null)
        } else w.evaluateJavascript("C()", null)
    }

    private fun refreshTrips() {
        tripsBox.removeAllViews()
        val list = Trip.history(prefs)
        if (list.isEmpty()) {
            val e = tv("Zatím žádné jízdy.\nPo ukončení jízdy se tu objeví souhrn.", 14f, MUTED)
            e.gravity = Gravity.CENTER
            tripsBox.addView(e, lp(40))
            return
        }
        val total = list.sumOf { it.getDouble("km") }
        tripsBox.addView(tv(list.size.toString() + " jízd · " + String.format(java.util.Locale("cs"), "%.1f", total) + " km celkem", 13f, MUTED), lp())
        for (o in list) {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.setPadding(dp(16), dp(12), dp(16), dp(12))
            c.background = bg(SURF, 16)
            c.addView(tv(Trip.dateText(o.getLong("t")), 12f, MUTED))
            val km = String.format(java.util.Locale("cs"), "%.1f", o.getDouble("km"))
            c.addView(tv("$km km", 24f, GREEN, true))
            val avg = String.format(java.util.Locale("cs"), "%.1f", Trip.avgOf(o))
            c.addView(tv(Trip.timeText(o.getLong("mov")) + " · Ø $avg km/h · max " + Math.round(o.getDouble("max")) + " km/h", 13f, TXT))
            c.addView(tv("Nastoupáno " + Math.round(o.getDouble("up")) + " m · varování " + o.getInt("w") + "×", 13f, MUTED))
            val acts = LinearLayout(this)
            acts.orientation = LinearLayout.HORIZONTAL
            if (Trip.hasRoute(o.getLong("t"))) {
                val rt = tv("Zobrazit trasu", 13f, GREEN, true)
                rt.setPadding(0, dp(6), dp(24), 0)
                rt.setOnClickListener { showRoute(o.getLong("t")) }
                acts.addView(rt)
            }
            val del = tv("Smazat", 13f, Color.rgb(255, 143, 126), true)
            del.setPadding(0, dp(6), 0, 0)
            del.setOnClickListener {
                AlertDialog.Builder(this).setTitle("Smazat jízdu?")
                    .setPositiveButton("Smazat") { _, _ -> Trip.deleteHistory(prefs, o.getLong("t")); refreshTrips() }
                    .setNegativeButton("Zrušit", null).show()
            }
            acts.addView(del)
            c.addView(acts)
            tripsBox.addView(c, lp(8))
        }
        val ex = btn("Exportovat (CSV)") {
            val i = Intent(Intent.ACTION_SEND)
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_SUBJECT, "Jízdy z radaru")
            i.putExtra(Intent.EXTRA_TEXT, Trip.csv(prefs))
            startActivity(Intent.createChooser(i, "Exportovat jízdy"))
        }
        tripsBox.addView(ex, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(12) })
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun showRoute(t: Long) {
        val pts = Trip.readRoute(Trip.routeFile(t))
        if (pts.size < 2) return
        val dlg = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(Color.rgb(16, 24, 38))
        val st = w.settings
        st.javaScriptEnabled = true
        st.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        st.userAgentString = st.userAgentString + " RadarAlert/1.33"
        val sb = StringBuilder("R([")
        for ((i, p) in pts.withIndex()) { if (i > 0) sb.append(','); sb.append(p[0]).append(',').append(p[1]) }
        sb.append("])")
        class RH {
            @android.webkit.JavascriptInterface fun routeReady() { runOnUiThread { w.evaluateJavascript(sb.toString(), null) } }
            @android.webkit.JavascriptInterface fun ready() {}
            @android.webkit.JavascriptInterface fun follow(v: Boolean) {}
        }
        w.addJavascriptInterface(RH(), "Host")
        w.webViewClient = OfflineClient()
        w.loadUrl("file:///android_asset/map.html?route" + vq("&"))
        fl.addView(w, android.widget.FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setPadding(dp(12), dp(36), dp(12), 0)
        fun pillBtn(txt: String, col: Int, fn: () -> Unit): TextView {
            val b = tv(txt, 14f, col, true)
            b.setPadding(dp(16), dp(10), dp(16), dp(10))
            b.background = bg(Color.argb(230, 14, 20, 32), 14, BORDER)
            b.setOnClickListener { fn() }
            return b
        }
        bar.addView(pillBtn("Zavřít", TXT) { dlg.dismiss() })
        val sp = android.view.View(this)
        bar.addView(sp, LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(pillBtn("Uložit GPX", GREEN) { saveGpx(t) })
        fl.addView(bar, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val info = tv(Trip.dateText(t) + " · " + String.format(java.util.Locale("cs"), "%.1f", Trip.history(prefs).firstOrNull { it.getLong("t") == t }?.getDouble("km") ?: 0.0) + " km", 13f, TXT, true)
        info.setPadding(dp(14), dp(10), dp(14), dp(10))
        info.background = bg(Color.argb(230, 14, 20, 32), 14, BORDER)
        fl.addView(info, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).also { it.leftMargin = dp(12); it.bottomMargin = dp(28) })
        dlg.setContentView(fl)
        dlg.setOnDismissListener { w.destroy() }
        dlg.show()
    }

    private fun reroute() {
        if (rerouting || !Nav.active || Trip.lat.isNaN()) return
        rerouting = true
        android.widget.Toast.makeText(this, "Přepočítávám trasu…", android.widget.Toast.LENGTH_SHORT).show()
        val t = Nav.rejoinIndex(Trip.lat, Trip.lon)
        val target = Nav.pts[t]
        val rest = Nav.cutFrom(t)
        val me = doubleArrayOf(Trip.lat, Trip.lon)
        val prof = Nav.profile
        val fb = Nav.fallback
        Thread {
            try {
                val r = BRouter.route(listOf(me, doubleArrayOf(target[0], target[1])), prof, fb)
                val pts = ArrayList<DoubleArray>(r.pts)
                pts.addAll(rest.first.drop(1))
                val c = if (r.cls.size == r.pts.size) r.cls else IntArray(r.pts.size) { 3 }
                val cl = c + rest.second.copyOfRange(1, rest.second.size)
                val all = BRouter.Result(pts, r.lengthM, r.ascentM, r.timeS, r.surface, r.profile, r.fellBack, -1.0, cl)
                runOnUiThread { rerouting = false; Nav.replace(all); updateMap() }
            } catch (e: Exception) {
                runOnUiThread {
                    rerouting = false
                    android.widget.Toast.makeText(this, "Přepočet se nepovedl: " + (e.message ?: e.javaClass.simpleName), android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private var routesRefresh: (() -> Unit)? = null

    private fun startRoute(r: BRouter.Result, name: String, prof: String, fb: String?) {
        Nav.start(r, name, prof, fb)
        if (!Trip.lat.isNaN()) Nav.update(Trip.lat, Trip.lon)
        if (prefs.getBoolean("navVoice", true)) RadarService.instance?.speak("Navigace spuštěna")
        updateMap()
        android.widget.Toast.makeText(this, "Navigace spuštěna. Záznam jízdy začni tlačítkem Začít jízdu.", android.widget.Toast.LENGTH_LONG).show()
    }

    private fun vecOn(): Boolean = getSharedPreferences("radar", 0).getBoolean("vecMap", true)
    private fun vq(sep: String): String = if (vecOn()) sep + "vec" else ""

    private fun mb(b: Long): String = String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)

    private fun showOffline() {
        val dlg = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(36), dp(14), dp(20))
        fun pillBtn(txt: String, c: Int, fn: () -> Unit): TextView {
            val b = tv(txt, 14f, c, true)
            b.setPadding(dp(16), dp(10), dp(16), dp(10))
            b.background = bg(Color.argb(230, 14, 20, 32), 14, BORDER)
            b.setOnClickListener { fn() }
            return b
        }
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.addView(pillBtn("Zavřít", TXT) { dlg.dismiss() })
        head.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(pillBtn("Stáhnout další oblast", GREEN) { dlg.dismiss(); showPicker() })
        col.addView(head)
        col.addView(tv("Offline mapy", 24f, TXT, true), lp(14))
        val sum = tv("", 14f, Color.rgb(150, 165, 190))
        col.addView(sum, lp(4))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val sc = android.widget.ScrollView(this)
        sc.addView(list)
        col.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f).also { it.topMargin = dp(10) })
        val vecBtn = pillBtn("", TXT) {}
        val clrBtn = pillBtn("", Color.rgb(255, 143, 126)) {}
        fun fill() {
            list.removeAllViews()
            val a = OfflineMaps.areas()
            var tot = 0L
            for (x in a) tot += x.bytes
            sum.text = if (a.isEmpty()) "Zatím nemáš stažené žádné oblasti. Mapa běží online a jen si pamatuje, co jsi prohlížel." else a.size.toString() + " oblastí · " + mb(tot)
            for (x in a) {
                val card = LinearLayout(this)
                card.orientation = LinearLayout.VERTICAL
                card.setPadding(dp(14), dp(12), dp(14), dp(12))
                card.background = bg(Color.rgb(22, 31, 48), 16, BORDER)
                card.addView(tv(x.name, 17f, TXT, true))
                card.addView(tv(x.tiles.toString() + " dlaždic · " + mb(x.bytes) + " · detail do přiblížení " + x.maxZ, 13f, Color.rgb(150, 165, 190)), lp(2))
                val del = pillBtn("Smazat", Color.rgb(255, 143, 126)) {
                    AlertDialog.Builder(this).setTitle("Smazat oblast?").setMessage(x.name)
                        .setPositiveButton("Smazat") { _, _ ->
                            Thread { OfflineMaps.delete(x); runOnUiThread { fill() } }.start()
                        }.setNegativeButton("Zrušit", null).show()
                }
                card.addView(del, lp(8))
                list.addView(card, lp(10))
            }
            vecBtn.text = if (vecOn()) "Vektorová mapa: zapnuto" else "Vektorová mapa: vypnuto (běžná online mapa)"
            clrBtn.text = "Smazat mapy z prohlížení (" + mb(OfflineMaps.viewedBytes()) + ")"
        }
        vecBtn.setOnClickListener {
            val p = getSharedPreferences("radar", 0)
            p.edit().putBoolean("vecMap", !vecOn()).apply()
            mapWeb?.let { mapReady = false; it.loadUrl("file:///android_asset/map.html" + vq("?")) }
            fill()
        }
        clrBtn.setOnClickListener { OfflineMaps.clearViewed(); fill() }
        col.addView(vecBtn, lp(10))
        col.addView(clrBtn, lp(8))
        fill()
        fl.addView(col, android.widget.FrameLayout.LayoutParams(-1, -1))
        dlg.setContentView(fl)
        dlg.show()
    }

    private fun showPicker() {
        val dlg = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        dlg.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val dens = resources.displayMetrics.density
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(Color.rgb(16, 24, 38))
        val st = w.settings
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.userAgentString = st.userAgentString + " RadarAlert/1.52"
        var selW = 0.0; var selS = 0.0; var selE = 0.0; var selN = 0.0
        var selZ = -1
        var busy = false
        val info = tv("Posuň a přibliž mapu tak, aby oblast byla v rámečku.", 14f, TXT)
        val goBtn = tv("Stáhnout", 16f, BG, true)
        val routeBtn = tv("Kolem trasy", 14f, TXT, true)
        val padL = 24; val padT = 110; val padB = 230
        fun rect(): String {
            val r = w.width / dens - padL
            val b = w.height / dens - padB
            return padL.toString() + "," + padT + "," + r + "," + b
        }
        fun refresh() {
            if (busy) return
            w.evaluateJavascript("RB(" + rect() + ")") { res ->
                try {
                    val p = res.replace("\"", "").split(",")
                    selW = p[0].toDouble(); selS = p[1].toDouble(); selE = p[2].toDouble(); selN = p[3].toDouble()
                    selZ = OfflineMaps.bestMaxZ(selW, selS, selE, selN)
                    if (selZ < 0) {
                        info.text = "Oblast je moc velká. Přibliž mapu."
                        goBtn.alpha = 0.4f
                    } else {
                        val n = OfflineMaps.count(selW, selS, selE, selN, selZ)
                        var t = n.toString() + " dlaždic · ≈ " + Math.max(1, Math.round(n * 0.03)).toInt() + " MB · detail do přiblížení " + selZ
                        if (selZ < 14) t += "\nOblast je velká, nejvyšší detail se do limitu nevejde."
                        info.text = t
                        goBtn.alpha = 1f
                    }
                } catch (e: Exception) {}
            }
        }
        class PK {
            @android.webkit.JavascriptInterface fun pickReady() {
                runOnUiThread {
                    val la = if (Trip.hasFix()) Trip.lat else 50.08
                    val lo = if (Trip.hasFix()) Trip.lon else 14.42
                    w.evaluateJavascript("GO(" + la + "," + lo + ",11)", null)
                    w.postDelayed({ refresh() }, 500)
                }
            }
            @android.webkit.JavascriptInterface fun moved() { runOnUiThread { refresh() } }
            @android.webkit.JavascriptInterface fun ready() {}
            @android.webkit.JavascriptInterface fun follow(v: Boolean) {}
        }
        w.addJavascriptInterface(PK(), "Host")
        w.webViewClient = OfflineClient()
        w.loadUrl("file:///android_asset/map.html?pick&vec")
        fl.addView(w, android.widget.FrameLayout.LayoutParams(-1, -1))

        val frame = android.view.View(this)
        val gd = GradientDrawable()
        gd.setColor(Color.TRANSPARENT)
        gd.cornerRadius = dp(8).toFloat()
        gd.setStroke(dp(3), GREEN, dp(10).toFloat(), dp(6).toFloat())
        frame.background = gd
        frame.isClickable = false
        fl.addView(frame, android.widget.FrameLayout.LayoutParams(-1, -1).also {
            it.leftMargin = dp(padL); it.rightMargin = dp(padL); it.topMargin = dp(padT); it.bottomMargin = dp(padB)
        })

        val top = tv("Zavřít", 14f, TXT, true)
        top.setPadding(dp(16), dp(10), dp(16), dp(10))
        top.background = bg(Color.argb(230, 14, 20, 32), 14, BORDER)
        fl.addView(top, android.widget.FrameLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(14); it.topMargin = dp(40) })
        top.setOnClickListener { dlg.dismiss() }

        val sheet = LinearLayout(this)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.setPadding(dp(14), dp(12), dp(14), dp(16))
        sheet.background = bg(Color.argb(240, 14, 20, 32), 18, BORDER)
        sheet.addView(info)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        goBtn.gravity = android.view.Gravity.CENTER
        goBtn.background = bg(GREEN, 14)
        routeBtn.gravity = android.view.Gravity.CENTER
        routeBtn.background = bg(Color.TRANSPARENT, 14, BORDER)
        row.addView(goBtn, LinearLayout.LayoutParams(0, dp(50), 1.5f))
        if (Nav.active && Nav.pts.size > 1) row.addView(routeBtn, LinearLayout.LayoutParams(0, dp(50), 1f).also { it.leftMargin = dp(8) })
        sheet.addView(row, lp(10))
        fl.addView(sheet, android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM).also {
            it.leftMargin = dp(10); it.rightMargin = dp(10); it.bottomMargin = dp(10)
        })

        routeBtn.setOnClickListener {
            if (busy) return@setOnClickListener
            var s0 = 90.0; var w0 = 180.0; var e0 = -180.0; var n0 = -90.0
            for (p in Nav.pts) {
                if (p[0] < s0) s0 = p[0]; if (p[0] > n0) n0 = p[0]
                if (p[1] < w0) w0 = p[1]; if (p[1] > e0) e0 = p[1]
            }
            val dl = 0.01
            w.evaluateJavascript("FB(" + (w0 - dl) + "," + (s0 - dl) + "," + (e0 + dl) + "," + (n0 + dl) + "," + rect() + ")", null)
        }
        goBtn.setOnClickListener {
            if (busy) {
                OfflineMaps.cancel = true
                return@setOnClickListener
            }
            if (selZ < 0) return@setOnClickListener
            busy = true
            goBtn.text = "Zrušit"
            top.visibility = View.GONE
            routeBtn.visibility = View.GONE
            info.text = "Připravuji stahování…"
            val nm = "Oblast " + (OfflineMaps.areas().size + 1) + " · " + java.text.SimpleDateFormat("d. M.", java.util.Locale.getDefault()).format(java.util.Date())
            val zW = selW; val zS = selS; val zE = selE; val zN = selN; val zZ = selZ
            Thread {
                val err = OfflineMaps.download(nm, zW, zS, zE, zN, zZ) { d, t, b ->
                    if (d % 10 == 0 || d == t) runOnUiThread { info.text = "Stahuji… " + d + " / " + t + " · " + mb(b) }
                }
                runOnUiThread {
                    if (err == null) {
                        getSharedPreferences("radar", 0).edit().putBoolean("vecMap", true).apply()
                        mapWeb?.let { mapReady = false; it.loadUrl("file:///android_asset/map.html" + vq("?")) }
                        android.widget.Toast.makeText(this, "Oblast stažena", android.widget.Toast.LENGTH_LONG).show()
                        dlg.dismiss()
                        showOffline()
                    } else {
                        busy = false
                        goBtn.text = "Stáhnout"
                        top.visibility = View.VISIBLE
                        if (Nav.active && Nav.pts.size > 1) routeBtn.visibility = View.VISIBLE
                        info.text = err
                        OfflineMaps.cancel = false
                    }
                }
            }.start()
        }
        dlg.setOnDismissListener { OfflineMaps.cancel = true; w.destroy() }
        dlg.setContentView(fl)
        dlg.show()
    }

    private fun showRoutes() {
        val dlg = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(36), dp(14), dp(20))
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        fun pillBtn(txt: String, c: Int, fn: () -> Unit): TextView {
            val b = tv(txt, 14f, c, true)
            b.setPadding(dp(16), dp(10), dp(16), dp(10))
            b.background = bg(Color.argb(230, 14, 20, 32), 14, BORDER)
            b.setOnClickListener { fn() }
            return b
        }
        head.addView(pillBtn("Zavřít", TXT) { dlg.dismiss() })
        head.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(pillBtn("Importovat GPX", GREEN) {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            try { startActivityForResult(i, 9) } catch (e: Exception) {
                android.widget.Toast.makeText(this, "Výběr souboru není k dispozici", android.widget.Toast.LENGTH_LONG).show()
            }
        })
        col.addView(head)
        col.addView(tv("Moje trasy", 22f, TXT, true), lp(14))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val sv = android.widget.ScrollView(this)
        sv.addView(list)
        col.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f).also { it.topMargin = dp(8) })
        fun fill() {
            list.removeAllViews()
            val ps = Plans.list()
            if (ps.isEmpty()) {
                list.addView(tv("Zatím žádná uložená trasa. Naplánuj trasu a klepni na Uložit, nebo importuj GPX.", 14f, MUTED), lp(16))
                return
            }
            val df = java.text.SimpleDateFormat("d. M. yyyy", java.util.Locale("cs"))
            for (p in ps) {
                val card = LinearLayout(this)
                card.orientation = LinearLayout.VERTICAL
                card.setPadding(dp(14), dp(12), dp(14), dp(12))
                card.background = bg(Color.rgb(23, 32, 51), 16, BORDER)
                card.addView(tv(p.name, 16f, TXT, true))
                card.addView(tv(String.format(java.util.Locale("cs"), "%.1f km · ↑ %d m · %s", p.lengthM / 1000.0, Math.round(p.ascentM), df.format(java.util.Date(p.ts))), 13f, MUTED))
                val br = LinearLayout(this)
                br.orientation = LinearLayout.HORIZONTAL
                fun small(t: String, c: Int, filled: Boolean, fn: () -> Unit): TextView {
                    val b = tv(t, 14f, if (filled) BG else c, true)
                    b.gravity = Gravity.CENTER
                    b.setPadding(dp(12), dp(10), dp(12), dp(10))
                    b.background = if (filled) bg(GREEN, 12) else bg(Color.TRANSPARENT, 12, Color.rgb(51, 66, 95))
                    b.setOnClickListener { fn() }
                    return b
                }
                val br2 = LinearLayout(this)
                br2.orientation = LinearLayout.HORIZONTAL
                br.addView(small("Navigovat", BG, true) {
                    val r = Plans.load(p)
                    if (r == null) android.widget.Toast.makeText(this, "Trasu se nepodařilo načíst", android.widget.Toast.LENGTH_SHORT).show()
                    else { dlg.dismiss(); startRoute(r, p.name, p.profile, p.fallback) }
                }, LinearLayout.LayoutParams(0, -2, 1f).also { it.rightMargin = dp(8) })
                br.addView(small("Upravit", TXT, false) {
                    dlg.dismiss()
                    showPlanner(p)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                br2.addView(small("GPX", TXT, false) {
                    val r = Plans.load(p)
                    if (r != null) saveGpxData(p.name.replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().replace(' ', '_').ifEmpty { "trasa" } + ".gpx", BRouter.gpx(p.name, r.pts))
                }, LinearLayout.LayoutParams(0, -2, 1f).also { it.rightMargin = dp(8) })
                br2.addView(small("Smazat", Color.rgb(255, 143, 126), false) {
                    AlertDialog.Builder(this).setTitle("Smazat trasu?").setMessage(p.name)
                        .setPositiveButton("Smazat") { _, _ -> Plans.delete(p); fill() }
                        .setNegativeButton("Zrušit", null).show()
                }, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(br, lp(10))
                card.addView(br2, lp(8))
                list.addView(card, lp(10))
            }
        }
        routesRefresh = { fill() }
        fill()
        fl.addView(col, android.widget.FrameLayout.LayoutParams(-1, -1))
        dlg.setContentView(fl)
        dlg.setOnDismissListener { routesRefresh = null }
        dlg.show()
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun showPlanner(edit: Plans.Plan? = null) {
        val ed = edit?.let { Plans.waypoints(it) }
        val dlg = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(Color.rgb(16, 24, 38))
        val st = w.settings
        st.javaScriptEnabled = true
        st.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        st.userAgentString = st.userAgentString + " RadarAlert/1.44"
        val profs = listOf("gravel" to "trekking", "fastbike" to null, "trekking" to null,
            "fastbike-lowtraffic" to "trekking", "fastbike-verylowtraffic" to "trekking", "safety" to "trekking")
        val names = listOf("Gravel", "Silnice", "Trek", "Klidné", "Velmi klidné", "Bezpečné")
        var prof = Math.max(0, profs.indexOfFirst { it.first == edit?.profile })
        var base: List<DoubleArray>? = null
        var loop = ed?.second ?: false
        var rev = false
        var destName = ""
        var res: BRouter.Result? = null
        var seq = 0
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(16), dp(14), dp(16), dp(16))
        panel.background = bg(Color.rgb(23, 32, 51), 20, BORDER)
        val pills = LinearLayout(this)
        pills.orientation = LinearLayout.HORIZONTAL
        val pillViews = ArrayList<TextView>()
        val status = tv("Klepni do mapy: start, cíl, další klepnutí přidá průjezdní bod. Body jde přetáhnout, průjezdní bod smažeš klepnutím. Okruh vede zpět do startu jinou cestou, kde to jde.", 13f, MUTED)
        val stats = tv("", 18f, TXT, true)
        val surfBar = LinearLayout(this)
        surfBar.orientation = LinearLayout.HORIZONTAL
        surfBar.background = bg(Color.rgb(14, 20, 32), 5)
        val surfTxt = tv("", 12f, MUTED)
        val saveBtn = tv("Uložit GPX", 15f, BG, true)
        saveBtn.gravity = Gravity.CENTER
        fun styleSave() {}
        fun stylePills() {
            for ((i, p) in pillViews.withIndex()) {
                p.setTextColor(if (i == prof) GREEN else MUTED)
                p.background = if (i == prof) bg(Color.rgb(19, 38, 31), 17, Color.rgb(30, 90, 67)) else bg(Color.rgb(14, 20, 32), 17, BORDER)
            }
        }
        fun show(r: BRouter.Result) {
            res = r
            w.evaluateJavascript("ZS(" + BRouter.runsJs(r) + ")", null)
            val loc = java.util.Locale("cs")
            val min = Math.round(r.timeS / 60.0).toInt()
            stats.text = String.format(loc, "%.1f km · ↑ %d m · %d:%02d", r.lengthM / 1000.0, Math.round(r.ascentM), min / 60, min % 60)
            status.text = (if (r.fellBack) "Profil gravel na serveru není, použit Trek." else "Profil: " + names[prof]) + (if (loop) " · okruh" + (if (r.overlap >= 0) ", zpět se shoduje z " + Math.round(r.overlap * 100) + " %" else "") else "") + (if ((base?.size ?: 0) > 2) " · průjezdních bodů: " + ((base?.size ?: 2) - 2) else "")
            val tot = r.surface.sum().coerceAtLeast(1.0)
            val cols = BRouter.COLORS
            val lab = BRouter.NAMES
            surfBar.removeAllViews()
            val sp = android.text.SpannableStringBuilder()
            for (i in 0..3) {
                val f = r.surface[i] / tot
                if (f > 0.004) surfBar.addView(android.view.View(this).also { it.setBackgroundColor(cols[i]) }, LinearLayout.LayoutParams(0, -1, f.toFloat()))
                if (f >= 0.01) {
                    if (sp.isNotEmpty()) sp.append("   ")
                    val a = sp.length
                    sp.append("● ")
                    sp.setSpan(android.text.style.ForegroundColorSpan(cols[i]), a, a + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.append(lab[i] + " " + Math.round(f * 100) + " %")
                }
            }
            if (loop && r.overlap >= 0) {
                if (sp.isNotEmpty()) sp.append("   ")
                val a = sp.length
                sp.append("● ")
                sp.setSpan(android.text.style.ForegroundColorSpan(Color.rgb(255, 92, 168)), a, a + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sp.append("cesta zpět")
            }
            surfTxt.text = sp
            styleSave()
        }
        fun compute() {
            val b0 = base ?: return
            val my = ++seq
            status.text = "Počítám trasu…"
            Thread {
                try {
                    val r0 = if (loop) BRouter.loop(b0, profs[prof].first, profs[prof].second) else BRouter.route(b0, profs[prof].first, profs[prof].second)
                    val r = if (loop && rev) BRouter.reversed(r0) else r0
                    runOnUiThread { if (my == seq && dlg.isShowing) show(r) }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (my == seq && dlg.isShowing) {
                            res = null
                            styleSave()
                            stats.text = ""
                            surfBar.removeAllViews()
                            surfTxt.text = ""
                            w.evaluateJavascript("Y()", null)
                            status.text = "Trasu se nepodařilo spočítat: " + (e.message ?: e.javaClass.simpleName)
                        }
                    }
                }
            }.start()
        }
        for (i in names.indices) {
            val p = tv(names[i], 14f, MUTED, true)
            p.setPadding(dp(16), dp(8), dp(16), dp(8))
            p.setOnClickListener { prof = i; stylePills(); if (base != null) compute() }
            pillViews.add(p)
            pills.addView(p, LinearLayout.LayoutParams(-2, -2).also { it.rightMargin = dp(8) })
        }
        val loopPill = tv("↺ Okruh", 14f, MUTED, true)
        loopPill.setPadding(dp(16), dp(8), dp(16), dp(8))
        fun styleLoop() {
            loopPill.setTextColor(if (loop) GREEN else MUTED)
            loopPill.background = if (loop) bg(Color.rgb(19, 38, 31), 17, Color.rgb(30, 90, 67)) else bg(Color.rgb(14, 20, 32), 17, BORDER)
        }
        val revPill = tv("⇄ Otočit", 14f, MUTED, true)
        revPill.setPadding(dp(16), dp(8), dp(16), dp(8))
        fun styleRev() {
            revPill.setTextColor(if (loop && rev) GREEN else MUTED)
            revPill.background = if (loop && rev) bg(Color.rgb(19, 38, 31), 17, Color.rgb(30, 90, 67)) else bg(Color.rgb(14, 20, 32), 17, BORDER)
        }
        loopPill.setOnClickListener { loop = !loop; if (!loop) rev = false; styleLoop(); styleRev(); if (base != null) compute() }
        revPill.setOnClickListener {
            if (loop) { rev = !rev; styleRev(); if (base != null) compute() }
            else w.evaluateJavascript("RV()", null)
        }
        pills.addView(loopPill, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(8) })
        pills.addView(revPill, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(8) })
        styleLoop()
        styleRev()
        stylePills()
        styleSave()
        class PH {
            @android.webkit.JavascriptInterface fun ready() {}
            @android.webkit.JavascriptInterface fun follow(v: Boolean) {}
            @android.webkit.JavascriptInterface fun manual() { runOnUiThread { destName = "" } }
            @android.webkit.JavascriptInterface fun planReady() {
                runOnUiThread {
                    if (ed != null) {
                        val sb = StringBuilder("E([")
                        for ((i, q) in ed.first.withIndex()) { if (i > 0) sb.append(','); sb.append(q[0]).append(',').append(q[1]) }
                        sb.append("])")
                        w.evaluateJavascript(sb.toString(), null)
                    } else if (!Trip.lat.isNaN()) {
                        w.evaluateJavascript("V(${Trip.lat},${Trip.lon},14);S(${Trip.lat},${Trip.lon})", null)
                    }
                }
            }
            @android.webkit.JavascriptInterface fun plan(s: String) {
                runOnUiThread {
                    try {
                        val a = org.json.JSONArray(s)
                        val l = ArrayList<DoubleArray>()
                        var i = 0
                        while (i + 1 < a.length()) { l.add(doubleArrayOf(a.getDouble(i), a.getDouble(i + 1))); i += 2 }
                        base = l
                        compute()
                    } catch (e: Exception) { status.text = "Špatné body trasy" }
                }
            }
        }
        w.addJavascriptInterface(PH(), "Host")
        w.webViewClient = OfflineClient()
        w.loadUrl("file:///android_asset/map.html?plan" + vq("&"))
        fl.addView(w, android.widget.FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setPadding(dp(12), dp(36), dp(12), 0)
        fun pillBtn(txt: String, col: Int, fn: () -> Unit): TextView {
            val b = tv(txt, 14f, col, true)
            b.setPadding(dp(16), dp(10), dp(16), dp(10))
            b.background = bg(Color.argb(230, 14, 20, 32), 14, BORDER)
            b.setOnClickListener { fn() }
            return b
        }
        bar.addView(pillBtn("Zavřít", TXT) { dlg.dismiss() })
        bar.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(pillBtn("Smazat body", MUTED) {
            seq++
            base = null
            res = null
            w.evaluateJavascript("X()", null)
            stats.text = ""
            surfBar.removeAllViews()
            surfTxt.text = ""
            status.text = "Klepni do mapy: start, cíl, další klepnutí přidá průjezdní bod. Body jde přetáhnout, průjezdní bod smažeš klepnutím. Okruh vrátí trasu do startu."
            styleSave()
        })
        val top = LinearLayout(this)
        top.orientation = LinearLayout.VERTICAL
        top.addView(bar)
        val sRow = LinearLayout(this)
        sRow.orientation = LinearLayout.HORIZONTAL
        sRow.setPadding(dp(12), dp(8), dp(12), 0)
        val sEdit = android.widget.EditText(this)
        sEdit.hint = "Hledat cíl (místo, město, adresa)"
        sEdit.setHintTextColor(MUTED)
        sEdit.setTextColor(TXT)
        sEdit.textSize = 15f
        sEdit.isSingleLine = true
        sEdit.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        sEdit.setPadding(dp(14), dp(10), dp(14), dp(10))
        sEdit.background = bg(Color.argb(235, 14, 20, 32), 14, BORDER)
        fun doSearch() {
            val q = sEdit.text.toString().trim()
            if (q.isEmpty()) return
            (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(sEdit.windowToken, 0)
            status.text = "Hledám „" + q + "“…"
            val near = if (!Trip.lat.isNaN()) doubleArrayOf(Trip.lat, Trip.lon) else null
            Thread {
                try {
                    val r = Geocoder.search(q, near)
                    runOnUiThread {
                        if (!dlg.isShowing) return@runOnUiThread
                        if (r.isEmpty()) { status.text = "Nic jsem nenašel. Zkus jiný název."; return@runOnUiThread }
                        status.text = "Vyber cíl ze seznamu."
                        AlertDialog.Builder(this)
                            .setTitle("Vyber cíl")
                            .setItems(r.map { it.label }.toTypedArray()) { _, i ->
                                destName = r[i].short
                                w.evaluateJavascript("D(${r[i].lat},${r[i].lon})", null)
                            }
                            .setNegativeButton("Zrušit", null)
                            .show()
                    }
                } catch (e: Exception) {
                    runOnUiThread { status.text = "Hledání se nepovedlo: " + (e.message ?: e.javaClass.simpleName) }
                }
            }.start()
        }
        sEdit.setOnEditorActionListener { _, a, _ -> if (a == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) { doSearch(); true } else false }
        val sBtn = tv("Hledat", 14f, BG, true)
        sBtn.gravity = Gravity.CENTER
        sBtn.setPadding(dp(16), 0, dp(16), 0)
        sBtn.background = bg(GREEN, 14)
        sBtn.setOnClickListener { doSearch() }
        sRow.addView(sEdit, LinearLayout.LayoutParams(0, -2, 1f))
        sRow.addView(sBtn, LinearLayout.LayoutParams(-2, -1).also { it.leftMargin = dp(8) })
        top.addView(sRow)
        fl.addView(top, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val pillsScroll = android.widget.HorizontalScrollView(this)
        pillsScroll.isHorizontalScrollBarEnabled = false
        pillsScroll.addView(pills)
        panel.addView(pillsScroll)
        panel.addView(stats, lp(10))
        panel.addView(surfBar, LinearLayout.LayoutParams(-1, dp(10)).also { it.topMargin = dp(8) })
        panel.addView(surfTxt, lp(6))
        panel.addView(status, lp(8))
        saveBtn.setOnClickListener {
            val r = res
            if (r == null) {
                android.widget.Toast.makeText(this, "Nejdřív naplánuj trasu", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US).format(java.util.Date())
                val nm = "trasa_" + names[prof].lowercase() + "_" + Math.round(r.lengthM / 1000.0) + "km_" + stamp
                saveGpxData(nm + ".gpx", BRouter.gpx("Trasa " + names[prof] + " " + Math.round(r.lengthM / 1000.0) + " km", r.pts))
            }
        }
        val goBtn = tv("Jet podle trasy", 15f, BG, true)
        goBtn.gravity = Gravity.CENTER
        goBtn.background = bg(GREEN, 14)
        goBtn.setOnClickListener {
            val r = res
            if (r == null) {
                android.widget.Toast.makeText(this, "Nejdřív naplánuj trasu", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                Nav.start(r, "Trasa " + names[prof] + " " + Math.round(r.lengthM / 1000.0) + " km", r.profile, profs[prof].second)
                if (!Trip.lat.isNaN()) Nav.update(Trip.lat, Trip.lon)
                if (prefs.getBoolean("navVoice", true)) RadarService.instance?.speak("Navigace spuštěna")
                dlg.dismiss()
                updateMap()
                android.widget.Toast.makeText(this, "Navigace spuštěna. Záznam jízdy začni tlačítkem Začít jízdu.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        saveBtn.background = bg(Color.TRANSPARENT, 14, Color.rgb(51, 66, 95))
        saveBtn.setTextColor(TXT)
        saveBtn.alpha = 1f
        val keepBtn = tv("Uložit", 15f, TXT, true)
        keepBtn.gravity = Gravity.CENTER
        keepBtn.background = bg(Color.TRANSPARENT, 14, Color.rgb(51, 66, 95))
        keepBtn.setOnClickListener {
            val r = res
            if (r == null) {
                android.widget.Toast.makeText(this, "Nejdřív naplánuj trasu", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                var nm = names[prof] + " " + Math.round(r.lengthM / 1000.0) + " km" + (if (loop) " okruh" else "")
                if (destName.isNotEmpty()) nm += " → " + destName
                if (edit != null) nm = edit.name
                Plans.save(nm, r.pts, r.cls, r.profile, profs[prof].second, r.lengthM, r.ascentM, base, loop)
                if (edit != null) Plans.delete(edit)
                android.widget.Toast.makeText(this, (if (edit != null) "Trasa upravena: " else "Uloženo do Moje trasy: ") + nm, android.widget.Toast.LENGTH_LONG).show()
            }
        }
        saveBtn.text = "GPX"
        row.addView(keepBtn, LinearLayout.LayoutParams(0, dp(50), 1f).also { it.rightMargin = dp(8) })
        row.addView(saveBtn, LinearLayout.LayoutParams(0, dp(50), 0.7f).also { it.rightMargin = dp(8) })
        row.addView(goBtn, LinearLayout.LayoutParams(0, dp(50), 1.6f))
        panel.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
        fl.addView(panel, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        dlg.setContentView(fl)
        dlg.setOnDismissListener { seq++; w.destroy() }
        dlg.show()
    }

    private fun saveGpxData(name: String, data: String) {
        try {
            val cv = android.content.ContentValues()
            cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/gpx+xml")
            cv.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download")
            val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
            if (uri == null) throw Exception("uri")
            contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray()) }
            android.widget.Toast.makeText(this, "Uloženo do Stažené: $name", android.widget.Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            val i = Intent(Intent.ACTION_SEND)
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_SUBJECT, name)
            i.putExtra(Intent.EXTRA_TEXT, data)
            startActivity(Intent.createChooser(i, "Exportovat trasu (GPX)"))
        }
    }

    private fun saveGpx(t: Long) {
        val name = "jizda_" + java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US).format(java.util.Date(t)) + ".gpx"
        val data = Trip.gpx(t)
        try {
            val cv = android.content.ContentValues()
            cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/gpx+xml")
            cv.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download")
            val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
            if (uri == null) throw Exception("uri")
            contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray()) }
            android.widget.Toast.makeText(this, "Uloženo do Stažené: $name", android.widget.Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            val i = Intent(Intent.ACTION_SEND)
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_SUBJECT, name)
            i.putExtra(Intent.EXTRA_TEXT, data)
            startActivity(Intent.createChooser(i, "Exportovat trasu (GPX)"))
        }
    }

    private fun onTripButton() {
        if (Trip.active) {
            Trip.addHistory(prefs)
            val km = Trip.kmText()
            val mov = Trip.timeText()
            val avg = String.format(java.util.Locale("cs"), "%.1f", Trip.avgKmh())
            val mx = Math.round(Trip.maxKmh)
            val up = Math.round(Trip.ascent)
            val w = Trip.warns
            send("tripStop")
            AlertDialog.Builder(this)
                .setTitle("Souhrn jízdy")
                .setMessage("Ujeto: $km km\nČas v pohybu: $mov\nPrůměrná rychlost: $avg km/h\nMaximální rychlost: $mx km/h\nNastoupáno: $up m\nVarování před autem: ${w}×")
                .setPositiveButton("Hotovo", null)
                .show()
            Trip.active = false
            Trip.trail.clear()
            updateSpeed()
            applyMode()
        } else {
            val go = {
                send("tripStart")
                Trip.reset()
                Trip.active = true
                updateSpeed()
                applyMode()
            }
            if (prefs.getBoolean("tripInfoShown", false)) go() else {
                AlertDialog.Builder(this)
                    .setTitle("Počítat jízdu na pozadí?")
                    .setMessage("Po stisku Začít jízdu používá aplikace GPS i při zhasnutém displeji, dokud jízdu neukončíš. Poloha se nikam neodesílá.\n\nGPS na pozadí zvyšuje spotřebu baterie. Po dobu jízdy bude vidět oznámení „Jízda běží“.")
                    .setPositiveButton("Začít jízdu") { _, _ -> prefs.edit().putBoolean("tripInfoShown", true).apply(); go() }
                    .setNegativeButton("Zrušit", null)
                    .show()
            }
        }
    }

    private fun toneRow(label: String, key: String, def: Int): LinearLayout {
        val row = card()
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val l = tv(label, 11f, MUTED, true)
        mutedTvs.add(l)
        col.addView(l)
        val name = tv(Tones.names[prefs.getInt(key, def)], 16f, TXT, true)
        soundLabels[key] = name
        col.addView(name)
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(btn("Vyzkoušet") {
            send("test") { it.putExtra("tone", prefs.getInt(key, def)) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))
        row.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(label)
                .setSingleChoiceItems(Tones.names.toTypedArray(), prefs.getInt(key, def)) { d, w ->
                    prefs.edit().putInt(key, w).apply()
                    name.text = Tones.names[w]
                    d.dismiss()
                    send("test") { it.putExtra("tone", w) }
                }
                .setNegativeButton("Zavřít", null)
                .show()
        }
        return row
    }

    private lateinit var gearTv: TextView
    private lateinit var heroBox: LinearLayout
    private lateinit var statsRow: LinearLayout
    private lateinit var segRow: LinearLayout
    private lateinit var segRadar: TextView
    private lateinit var segSpeed: TextView
    private lateinit var segTrips: TextView
    private lateinit var segMap: TextView
    private lateinit var mapBox: LinearLayout
    private lateinit var mapFrame: android.widget.FrameLayout
    private var mapWeb: android.webkit.WebView? = null
    private var mapReady = false
    private var mapSent = 0
    private var mapFollow = true
    private lateinit var mapSpeedTv: TextView
    private lateinit var mapKmTv: TextView
    private lateinit var mapNote: TextView
    private lateinit var mapBanner: TextView
    private lateinit var planBtn: Button
    private lateinit var navBanner: TextView
    private lateinit var navVoiceBtn: TextView
    private lateinit var navFullBtn: TextView
    private lateinit var mapRemBox: LinearLayout
    private lateinit var mapRemTv: TextView
    private var headView: View? = null
    private var routesBtnV: View? = null
    private var offBtnV: View? = null
    private var navFull = true
    private var lastNavActive = false
    private var navSent = -1
    private var rerouting = false
    private lateinit var mapCenter: TextView
    private lateinit var mapTripBtn: Button
    private var pendingMode = -1
    private var pendingScan = false
    private lateinit var btBtn: Button
    private lateinit var btHint: TextView
    private val btReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { refresh() }
    }
    private var btAfter: (() -> Unit)? = null

    private fun btOn(): Boolean =
        try {
            val a = (getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
            // blokuje jen jistě vypnutý Bluetooth, při nejistotě se tlačítka nechají fungovat
            a == null || a.state != android.bluetooth.BluetoothAdapter.STATE_OFF
        } catch (e: Exception) { true }

    /** Bluetooth je vypnutý: srozumitelně to řekne a nabídne zapnutí. */
    private fun askEnableBt(after: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Bluetooth je vypnutý")
            .setMessage("Radar se připojuje přes Bluetooth, bez něj ho aplikace nenajde. Zapnout ho teď?")
            .setPositiveButton("Zapnout Bluetooth") { _, _ ->
                btAfter = after
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), 7)
                } catch (e: Exception) {
                    startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                }
            }
            .setNegativeButton("Zrušit", null)
            .show()
    }

    /** Po zapnutí se Bluetooth chvíli rozbíhá, akce se spustí až když je opravdu zapnutý. */
    private fun runWhenBtOn(after: () -> Unit, tries: Int) {
        val st = try { (getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter?.state } catch (e: Exception) { null }
        if (st == android.bluetooth.BluetoothAdapter.STATE_ON) {
            statusTv.text = "Bluetooth zapnut, připojuji…"
            tickHandler.postDelayed({ after() }, 1500)
            return
        }
        if (tries > 24) { statusTv.text = "Bluetooth se nezapnul"; return }
        tickHandler.postDelayed({ runWhenBtOn(after, tries + 1) }, 500)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 9 && resultCode == Activity.RESULT_OK && data?.data != null) {
            try {
                val txt = contentResolver.openInputStream(data.data!!)?.bufferedReader()?.use { it.readText() } ?: ""
                val g = Plans.parseGpx(txt)
                if (g == null) android.widget.Toast.makeText(this, "V souboru jsem nenašel trasu (trkpt/rtept)", android.widget.Toast.LENGTH_LONG).show()
                else {
                    Plans.save(g.first, g.second, IntArray(g.second.size) { 3 }, "gravel", "trekking")
                    android.widget.Toast.makeText(this, "Importováno: " + g.first, android.widget.Toast.LENGTH_LONG).show()
                    routesRefresh?.invoke()
                }
            } catch (e: Exception) {
                android.widget.Toast.makeText(this, "Import se nepovedl: " + (e.message ?: e.javaClass.simpleName), android.widget.Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode == 7) {
            val a = btAfter
            btAfter = null
            if (resultCode == Activity.RESULT_OK && a != null) runWhenBtOn(a, 0)
            refresh()
        }
    }
    private lateinit var tripsBox: LinearLayout
    private lateinit var tripBanner: LinearLayout
    private lateinit var bannerTv: TextView
    private lateinit var speedBox: LinearLayout
    private lateinit var speedView: SpeedView
    private lateinit var speedTv: TextView
    private lateinit var speedNote: TextView
    private lateinit var kmTv: TextView
    private lateinit var altTv: TextView
    private lateinit var tripBtn: Button
    private var mode = 0
    private var started = false
    private val tick = object : Runnable {
        override fun run() {
            updateSpeed()
            if (started) tickHandler.postDelayed(this, 1000)
        }
    }
    private val tickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var tripStartRow: TextView
    private lateinit var unlockBtn: Button
    private lateinit var mainSv: ScrollView
    private lateinit var settingsSv: ScrollView
    private lateinit var logSv: ScrollView
    private lateinit var frame: android.widget.FrameLayout
    private lateinit var logCountTv: TextView
    private lateinit var updRowTv: TextView
    private var screen = 0

    private fun showScreen(n: Int) {
        screen = n
        mainSv.visibility = if (n == 0) View.VISIBLE else View.GONE
        settingsSv.visibility = if (n == 1) View.VISIBLE else View.GONE
        logSv.visibility = if (n == 2) View.VISIBLE else View.GONE
        if (n == 2) onLog(RadarService.logLines.takeLast(30))
        if (n == 1) logCountTv.text = "${RadarService.logLines.size} řádků"
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (screen == 2) showScreen(1)
        else if (screen == 1) showScreen(0)
        else super.onBackPressed()
    }

    private fun copyLog() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("log", RadarService.logLines.joinToString("\n")))
        statusTv.text = "Záznam zkopírován"
        android.widget.Toast.makeText(this, "Záznam zkopírován", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun openFsSettings() {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                android.net.Uri.parse("package:$packageName")))
        }
    }

    private fun section(t: String): TextView = tv(t, 12f, MUTED, true)

    private fun subHeader(title: String, back: () -> Unit): LinearLayout {
        val h = LinearLayout(this)
        h.orientation = LinearLayout.HORIZONTAL
        h.gravity = Gravity.CENTER_VERTICAL
        val b = tv("←", 24f, TXT)
        b.gravity = Gravity.CENTER
        b.background = bg(SURF, 23, BORDER)
        b.setOnClickListener { back() }
        h.addView(b, LinearLayout.LayoutParams(dp(46), dp(46)))
        h.addView(tv(title, 22f, TXT, true), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(14) })
        return h
    }

    private fun setRow(label: String, value: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(14), dp(16), dp(14))
        row.background = bg(SURF, 16)
        row.addView(tv(label, 16f, TXT, true), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val v = tv(value, 14f, MUTED)
        row.addView(v)
        row.addView(tv("  ›", 18f, MUTED))
        return Pair(row, v)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("radar", Context.MODE_PRIVATE)
        Trip.dir = filesDir
        OfflineMaps.dir = java.io.File(filesDir, "offline")
        Nav.load()
        Trip.load(prefs)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyLockMode(intent)

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(24), dp(20), dp(20))
        titleTv = tv("Radar", 26f, TXT, true)

        // horní řádek: stav + ozubené kolo
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        chipTv = tv("Nepřipojeno", 14f, MUTED, true)
        chipTv.setPadding(dp(16), dp(9), dp(16), dp(9))
        head.addView(chipTv)
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        gearTv = tv("⚙", 22f, TXT)
        gearTv.gravity = Gravity.CENTER
        gearTv.setOnClickListener { showScreen(1) }
        head.addView(gearTv, LinearLayout.LayoutParams(dp(46), dp(46)))
        headView = head
        root.addView(head, lp())
        statusTv = tv("Nepřipojeno", 12f, MUTED)
        statusTv.gravity = Gravity.CENTER
        mutedTvs.add(statusTv)
        root.addView(statusTv, lp(6))
        radarTv = tv("", 13f, MUTED)
        radarTv.gravity = Gravity.CENTER
        mutedTvs.add(radarTv)
        root.addView(radarTv, lp(2))
        mode = prefs.getInt("startView", 0)
        if (mode == 1 && !hasLocPerm()) mode = 0
        segRow = LinearLayout(this)
        segRow.orientation = LinearLayout.HORIZONTAL
        segRow.setPadding(dp(4), dp(4), dp(4), dp(4))
        segRow.background = bg(SURF, 15, BORDER)
        segRadar = tv("Radar", 14f, MUTED, true)
        segSpeed = tv("Tacho", 14f, MUTED, true)
        segMap = tv("Mapa", 14f, MUTED, true)
        segTrips = tv("Jízdy", 14f, MUTED, true)
        for (t in listOf(segRadar, segSpeed, segMap, segTrips)) {
            t.gravity = Gravity.CENTER
            segRow.addView(t, LinearLayout.LayoutParams(0, dp(40), 1f).also { it.leftMargin = dp(2); it.rightMargin = dp(2) })
        }
        segRadar.setOnClickListener { setMode(0) }
        segSpeed.setOnClickListener { setMode(1) }
        segMap.setOnClickListener { setMode(3) }
        segTrips.setOnClickListener { setMode(2) }
        root.addView(segRow, lp(12))

        tripBanner = LinearLayout(this)
        tripBanner.orientation = LinearLayout.HORIZONTAL
        tripBanner.gravity = Gravity.CENTER_VERTICAL
        tripBanner.setPadding(dp(16), dp(12), dp(16), dp(12))
        tripBanner.background = bg(Color.rgb(19, 38, 31), 16, Color.rgb(30, 90, 67))
        tripBanner.addView(tv("Jízda běží", 14f, GREEN, true), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bannerTv = tv("", 14f, TXT, true)
        tripBanner.addView(bannerTv)
        tripBanner.setOnClickListener { setMode(1) }
        tripBanner.visibility = View.GONE
        root.addView(tripBanner, lp(10))


        // střed
        heroBox = LinearLayout(this)
        val hero = heroBox
        hero.orientation = LinearLayout.VERTICAL
        hero.gravity = Gravity.CENTER
        heroView = RadarView(this)
        hero.addView(heroView, LinearLayout.LayoutParams(dp(280), dp(280)))
        bigTv = tv("Nehlídá", 56f, MUTED, true)
        bigTv.gravity = Gravity.CENTER
        hero.addView(bigTv)
        subTv = tv("Radar není připojen", 16f, MUTED)
        subTv.gravity = Gravity.CENTER
        hero.addView(subTv)
        carRow = LinearLayout(this)
        carRow.orientation = LinearLayout.HORIZONTAL
        carRow.visibility = View.GONE
        for (i in 0..2) {
            val c = card()
            c.orientation = LinearLayout.VERTICAL
            c.gravity = Gravity.CENTER_HORIZONTAL
            val l = tv("", 12f, Color.WHITE)
            val v = tv("–", 22f, Color.WHITE, true)
            v.setSingleLine(true)
            c.addView(l)
            c.addView(v)
            carLabels.add(l)
            carVals.add(v)
            carBoxes.add(c)
            carRow.addView(c, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also {
                it.leftMargin = dp(5)
                it.rightMargin = dp(5)
            })
        }
        hero.addView(carRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(14) })
        carNote = tv("Vzdálenost se u více aut nezobrazuje", 12f, Color.WHITE)
        carNote.gravity = Gravity.CENTER
        carNote.visibility = View.GONE
        hero.addView(carNote, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(8) })
        root.addView(hero, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).also { it.topMargin = dp(8) })

        // rychloměr
        speedBox = LinearLayout(this)
        speedBox.orientation = LinearLayout.VERTICAL
        speedBox.gravity = Gravity.CENTER
        val gf = android.widget.FrameLayout(this)
        speedView = SpeedView(this)
        gf.addView(speedView, android.widget.FrameLayout.LayoutParams(dp(300), dp(300)))
        val nb = LinearLayout(this)
        nb.orientation = LinearLayout.VERTICAL
        nb.gravity = Gravity.CENTER
        speedTv = tv("–", 76f, TXT, true)
        speedTv.gravity = Gravity.CENTER
        nb.addView(speedTv, LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT))
        val kmhTv = tv("km/h", 14f, MUTED)
        kmhTv.gravity = Gravity.CENTER
        nb.addView(kmhTv, LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT))
        gf.addView(nb, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        speedBox.addView(gf, LinearLayout.LayoutParams(dp(300), dp(300)).also { it.gravity = Gravity.CENTER_HORIZONTAL })
        speedNote = tv("", 13f, MUTED)
        speedNote.gravity = Gravity.CENTER
        speedBox.addView(speedNote, lp(10))
        val cr = LinearLayout(this)
        cr.orientation = LinearLayout.HORIZONTAL
        for (i in 0..1) {
            val c = card()
            c.orientation = LinearLayout.VERTICAL
            val l = tv(if (i == 0) "Ujeto" else "Nadmořská výška", 12f, MUTED)
            mutedTvs.add(l)
            c.addView(l)
            val v = tv("–", 26f, TXT, true)
            c.addView(v)
            if (i == 0) kmTv = v else altTv = v
            cr.addView(c, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also {
                it.leftMargin = dp(6); it.rightMargin = dp(6)
            })
        }
        speedBox.addView(cr, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12) })
        tripBtn = Button(this)
        tripBtn.isAllCaps = false
        tripBtn.textSize = 16f
        tripBtn.setTypeface(null, Typeface.BOLD)
        tripBtn.setOnClickListener { onTripButton() }
        speedBox.addView(tripBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).also { it.topMargin = dp(12) })
        root.addView(speedBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).also { it.topMargin = dp(8) })

        // mapa
        mapBox = LinearLayout(this)
        mapBox.orientation = LinearLayout.VERTICAL
        mapBox.visibility = View.GONE
        mapFrame = android.widget.FrameLayout(this)
        mapFrame.background = bg(Color.rgb(16, 24, 38), 20, BORDER)
        mapFrame.clipToOutline = true
        mapFrame.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        fun chip(big: TextView, sub: String): LinearLayout {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.setPadding(dp(12), dp(7), dp(12), dp(7))
            c.background = bg(Color.argb(224, 14, 20, 32), 14, BORDER)
            c.addView(big)
            c.addView(tv(sub, 11f, MUTED))
            return c
        }
        mapSpeedTv = tv("–", 24f, TXT, true)
        mapKmTv = tv("0,0 km", 24f, TXT, true)
        chips.addView(chip(mapSpeedTv, "km/h"))
        chips.addView(chip(mapKmTv, "ujeto"), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(8) })
        mapRemTv = tv("–", 24f, TXT, true)
        mapRemBox = chip(mapRemTv, "zbývá")
        mapRemBox.visibility = View.GONE
        chips.addView(mapRemBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(8) })
        mapFrame.addView(chips, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT).also {
            it.leftMargin = dp(10); it.topMargin = dp(10) })
        mapCenter = tv("◎", 22f, TXT, true)
        mapCenter.gravity = Gravity.CENTER
        mapCenter.background = bg(Color.argb(230, 14, 20, 32), 22, BORDER)
        mapCenter.alpha = 0.55f
        mapCenter.setOnClickListener {
            mapFollow = true
            mapCenter.alpha = 0.55f
            mapWeb?.evaluateJavascript("F()", null)
        }
        mapFrame.addView(mapCenter, android.widget.FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).also {
            it.rightMargin = dp(10); it.topMargin = dp(10) })
        mapBanner = tv("", 15f, Color.WHITE, true)
        mapBanner.setPadding(dp(14), dp(12), dp(14), dp(12))
        mapBanner.background = bg(RED, 14)
        mapBanner.visibility = View.GONE
        mapFrame.addView(mapBanner, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).also {
            it.leftMargin = dp(10); it.bottomMargin = dp(26) })
        mapBox.addView(mapFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        navBanner = tv("", 22f, BG, true)
        navBanner.setPadding(dp(16), dp(12), dp(16), dp(12))
        navBanner.background = bg(GREEN, 16)
        navBanner.visibility = View.GONE
        navBanner.setOnClickListener { if (Nav.active && Nav.off) reroute() }
        mapFrame.addView(navBanner, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).also {
            it.leftMargin = dp(10); it.rightMargin = dp(10); it.topMargin = dp(80) })
        navVoiceBtn = tv("🔊", 18f, TXT, true)
        navVoiceBtn.gravity = Gravity.CENTER
        navVoiceBtn.background = bg(Color.argb(230, 14, 20, 32), 22, BORDER)
        navVoiceBtn.visibility = View.GONE
        navVoiceBtn.setOnClickListener {
            val on = !prefs.getBoolean("navVoice", true)
            prefs.edit().putBoolean("navVoice", on).apply()
            navVoiceBtn.text = if (on) "🔊" else "🔇"
            if (on) RadarService.instance?.speak("Hlasové pokyny zapnuty")
        }
        mapFrame.addView(navVoiceBtn, android.widget.FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).also {
            it.rightMargin = dp(10); it.topMargin = dp(164) })
        navFullBtn = tv("Zmenšit", 13f, TXT, true)
        navFullBtn.gravity = Gravity.CENTER
        navFullBtn.setPadding(dp(14), 0, dp(14), 0)
        navFullBtn.background = bg(Color.argb(230, 14, 20, 32), 22, BORDER)
        navFullBtn.visibility = View.GONE
        navFullBtn.setOnClickListener { navFull = !navFull; applyNavFull(); updateMap() }
        mapFrame.addView(navFullBtn, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, dp(44), Gravity.TOP or Gravity.END).also {
            it.rightMargin = dp(10); it.topMargin = dp(216) })
        mapNote = tv("", 13f, MUTED)
        mapNote.gravity = Gravity.CENTER
        mapBox.addView(mapNote, lp(10))
        mapTripBtn = Button(this)
        mapTripBtn.isAllCaps = false
        mapTripBtn.textSize = 16f
        mapTripBtn.setTypeface(null, Typeface.BOLD)
        mapTripBtn.setOnClickListener { onTripButton() }
        mapBox.addView(mapTripBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).also { it.topMargin = dp(10) })
        planBtn = Button(this)
        planBtn.isAllCaps = false
        planBtn.textSize = 15f
        planBtn.setTypeface(null, Typeface.BOLD)
        planBtn.text = "Naplánovat trasu"
        planBtn.setTextColor(TXT)
        planBtn.background = bg(Color.TRANSPARENT, 16, Color.rgb(51, 66, 95))
        planBtn.setOnClickListener {
            if (Nav.active) { Nav.stop(); updateMap() } else showPlanner()
        }
        val routesBtn = Button(this)
        routesBtn.isAllCaps = false
        routesBtn.textSize = 15f
        routesBtn.setTypeface(null, Typeface.BOLD)
        routesBtn.text = "Moje trasy"
        routesBtn.setTextColor(TXT)
        routesBtn.background = bg(Color.TRANSPARENT, 16, Color.rgb(51, 66, 95))
        routesBtn.setOnClickListener { showRoutes() }
        routesBtnV = routesBtn
        val planRow = LinearLayout(this)
        planRow.orientation = LinearLayout.HORIZONTAL
        planRow.addView(planBtn, LinearLayout.LayoutParams(0, dp(50), 1.3f).also { it.rightMargin = dp(8) })
        planRow.addView(routesBtn, LinearLayout.LayoutParams(0, dp(50), 1f))
        mapBox.addView(planRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(8) })
        val offBtn = Button(this)
        offBtn.isAllCaps = false
        offBtn.textSize = 15f
        offBtn.setTypeface(null, Typeface.BOLD)
        offBtn.text = "Offline mapy"
        offBtn.setTextColor(TXT)
        offBtn.background = bg(Color.TRANSPARENT, 16, Color.rgb(51, 66, 95))
        offBtn.setOnClickListener { showOffline() }
        offBtnV = offBtn
        mapBox.addView(offBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).also { it.topMargin = dp(8) })
        root.addView(mapBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).also { it.topMargin = dp(8) })

        tripsBox = LinearLayout(this)
        tripsBox.orientation = LinearLayout.VERTICAL
        tripsBox.visibility = View.GONE
        root.addView(tripsBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).also { it.topMargin = dp(12) })

        // aktualizace
        updateBtn = Button(this)
        updateBtn.isAllCaps = false
        updateBtn.textSize = 15f
        updateBtn.setTypeface(null, Typeface.BOLD)
        updateBtn.setTextColor(BG)
        updateBtn.background = bg(GREEN, 14)
        updateBtn.visibility = View.GONE
        updateBtn.setOnClickListener { doUpdate() }
        root.addView(updateBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(8) })

        // oprávnění pro poplach přes celou obrazovku
        fsBtn = Button(this)
        fsBtn.isAllCaps = false
        fsBtn.textSize = 14f
        fsBtn.setTypeface(null, Typeface.BOLD)
        fsBtn.text = "Povolit poplach přes celou obrazovku"
        fsBtn.setTextColor(Color.rgb(255, 143, 126))
        fsBtn.background = bg(Color.TRANSPARENT, 14, Color.rgb(255, 143, 126))
        fsBtn.visibility = View.GONE
        fsBtn.setOnClickListener { openFsSettings() }
        root.addView(fsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(8) })

        // nalezená zařízení
        foundBox = LinearLayout(this)
        foundBox.orientation = LinearLayout.VERTICAL
        root.addView(foundBox, lp(8))

        // pilulky: baterie, spojení, světlo
        val stats = LinearLayout(this)
        statsRow = stats
        stats.orientation = LinearLayout.HORIZONTAL
        fun pill(label: String, w: Float): TextView {
            val c = card()
            c.orientation = LinearLayout.VERTICAL
            c.gravity = Gravity.CENTER_HORIZONTAL
            val l = tv(label, 11f, MUTED)
            mutedTvs.add(l)
            c.addView(l)
            val v = tv("–", 15f, TXT, true)
            v.setSingleLine(true)
            v.gravity = Gravity.CENTER
            c.addView(v)
            stats.addView(c, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w).also {
                it.leftMargin = dp(3); it.rightMargin = dp(3)
            })
            return v
        }
        batteryTv = pill("Baterie", 0.8f)
        packetsTv = pill("Spojení", 1f)
        lastTv = tv("–", 11f, MUTED)
        root.addView(stats, lp(12))

        // karta Režim radaru s výklopkou
        modeWrap = LinearLayout(this)
        modeWrap.orientation = LinearLayout.VERTICAL
        val mc = card()
        mc.orientation = LinearLayout.HORIZONTAL
        mc.gravity = Gravity.CENTER_VERTICAL
        val mcl = LinearLayout(this)
        mcl.orientation = LinearLayout.VERTICAL
        val mcLabel = tv("Režim radaru", 12f, MUTED)
        mutedTvs.add(mcLabel)
        mcl.addView(mcLabel)
        lightTv = tv("–", 19f, TXT, true)
        mcl.addView(lightTv)
        modeSubTv = tv("", 12f, MUTED)
        mutedTvs.add(modeSubTv)
        mcl.addView(modeSubTv)
        mc.addView(mcl, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        modeArrow = tv("▾", 22f, GREEN, true)
        mc.addView(modeArrow)
        modeCardV = mc
        mc.setOnClickListener { onModeCard() }
        modeWrap.addView(mc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        lastRadarTv = tv("", 13f, MUTED)
        lastRadarTv.gravity = Gravity.CENTER
        mutedTvs.add(lastRadarTv)
        modeWrap.addView(lastRadarTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(8) })
        reconnBtn = Button(this)
        reconnBtn.isAllCaps = false
        reconnBtn.textSize = 17f
        reconnBtn.setTypeface(null, Typeface.BOLD)
        reconnBtn.setTextColor(BG)
        reconnBtn.background = bg(GREEN, 16)
        reconnBtn.setOnClickListener {
            val mac = Radars.mac(prefs)
            if (mac.isNotEmpty() && ensurePermissions()) {
                if (btOn()) send("connect") { it.putExtra("mac", mac) }
                else askEnableBt { send("connect") { it.putExtra("mac", mac) } }
            }
        }
        btHint = tv("Bluetooth je vypnutý, radar se bez něj nepřipojí.", 14f, ORANGE, true)
        btHint.gravity = Gravity.CENTER
        btHint.visibility = View.GONE
        modeWrap.addView(btHint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(10) })
        btBtn = Button(this)
        btBtn.isAllCaps = false
        btBtn.textSize = 17f
        btBtn.setTypeface(null, Typeface.BOLD)
        btBtn.text = "Zapnout Bluetooth"
        btBtn.setTextColor(BG)
        btBtn.background = bg(ORANGE, 16)
        btBtn.visibility = View.GONE
        btBtn.setOnClickListener { if (ensurePermissions()) askEnableBt { } }
        modeWrap.addView(btBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).also { it.bottomMargin = dp(10) })
        modeWrap.addView(reconnBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).also { it.bottomMargin = dp(10) })
        scanBtn = Button(this)
        scanBtn.isAllCaps = false
        scanBtn.textSize = 17f
        scanBtn.setTypeface(null, Typeface.BOLD)
        scanBtn.text = "Hledat radar"
        scanBtn.setTextColor(BG)
        scanBtn.background = bg(GREEN, 16)
        scanBtn.setOnClickListener {
            pendingScan = true
            if (ensurePermissions()) {
                pendingScan = false
                if (btOn()) send("scan") else askEnableBt { send("scan") }
            }
        }
        modeWrap.addView(scanBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))
        modeCardV = mc
        root.addView(modeWrap, lp(8))

        // tlačítka
        val r1 = LinearLayout(this)
        r1.orientation = LinearLayout.HORIZONTAL
        r1.addView(btn("Odpojit") { send("disconnect") },
            LinearLayout.LayoutParams(0, dp(52), 1f).also { it.rightMargin = dp(6) })
        val quit = btn("Ukončit aplikaci") {
            send("quit")
            finishAndRemoveTask()
        }
        outlineBtns.remove(quit)
        quit.setTextColor(Color.rgb(255, 143, 126))
        quit.background = bg(Color.TRANSPARENT, 14, Color.rgb(255, 143, 126))
        r1.addView(quit, LinearLayout.LayoutParams(0, dp(52), 1f).also { it.leftMargin = dp(6) })
        root.addView(r1, lp(12))

        unlockBtn = btn("Odemknout telefon") { unlock() }
        unlockBtn.visibility = View.GONE
        root.addView(unlockBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(8) })

        root.setOnClickListener {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (km.isKeyguardLocked) unlock()
        }
        mainSv = ScrollView(this)
        mainSv.isFillViewport = true
        mainSv.addView(root)

        // ---------- Nastavení ----------
        val sl = LinearLayout(this)
        sl.orientation = LinearLayout.VERTICAL
        sl.setPadding(dp(20), dp(24), dp(20), dp(24))
        sl.addView(subHeader("Nastavení") { showScreen(0) }, lp())
        sl.addView(section("ZVUKY"), lp(20))
        sl.addView(toneRow("Auto za tebou", "tone", 0), lp(8))
        sl.addView(toneRow("Připojení radaru", "toneConnect", 5), lp(8))
        sl.addView(toneRow("Odpojení radaru", "toneDisconnect", 6), lp(8))
        sl.addView(section("CHOVÁNÍ POPLACHU"), lp(20))
        val repeatNames = arrayOf("Jen první auto", "Jen nové auto", "Průběžně")
        val repeatRow = setRow("Opakování zvuku", repeatNames[prefs.getInt("repeatMode", 1)])
        repeatRow.first.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Opakování zvuku")
                .setSingleChoiceItems(repeatNames, prefs.getInt("repeatMode", 1)) { d, w ->
                    prefs.edit().putInt("repeatMode", w).apply()
                    repeatRow.second.text = repeatNames[w]
                    d.dismiss()
                }.setNegativeButton("Zavřít", null).show()
        }
        sl.addView(repeatRow.first, lp(8))
        val holdVals = intArrayOf(5, 10, 20, 30)
        val holdNames = Array(4) { "${holdVals[it]} s" }
        fun holdIdx(): Int = holdVals.indexOf(prefs.getInt("holdSec", 10)).let { if (it < 0) 1 else it }
        val holdRow = setRow("Délka poplachu", holdNames[holdIdx()])
        holdRow.first.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Délka poplachu")
                .setSingleChoiceItems(holdNames, holdIdx()) { d, w ->
                    prefs.edit().putInt("holdSec", holdVals[w]).apply()
                    holdRow.second.text = holdNames[w]
                    d.dismiss()
                }.setNegativeButton("Zavřít", null).show()
        }
        sl.addView(holdRow.first, lp(8))
        sl.addView(section("JÍZDA"), lp(20))
        val viewNames = arrayOf("Radar", "Rychloměr")
        val viewRow = setRow("Po spuštění zobrazit", viewNames[prefs.getInt("startView", 0)])
        viewRow.first.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Po spuštění zobrazit")
                .setSingleChoiceItems(viewNames, prefs.getInt("startView", 0)) { d, w ->
                    prefs.edit().putInt("startView", w).apply()
                    viewRow.second.text = viewNames[w]
                    d.dismiss()
                }.setNegativeButton("Zavřít", null).show()
        }
        sl.addView(viewRow.first, lp(8))
        fun onOff(key: String, def: Boolean) = if (prefs.getBoolean(key, def)) "Zapnuto" else "Vypnuto"
        val bgRow = setRow("Počítat trasu na pozadí", onOff("tripBg", true))
        bgRow.first.setOnClickListener {
            prefs.edit().putBoolean("tripBg", !prefs.getBoolean("tripBg", true)).apply()
            bgRow.second.text = onOff("tripBg", true)
            RadarService.instance?.updateGps()
        }
        sl.addView(bgRow.first, lp(8))
        val apRow = setRow("Automatická pauza při stání", onOff("autoPause", true))
        apRow.first.setOnClickListener {
            prefs.edit().putBoolean("autoPause", !prefs.getBoolean("autoPause", true)).apply()
            apRow.second.text = onOff("autoPause", true)
        }
        sl.addView(apRow.first, lp(8))
        sl.addView(section("RADAR"), lp(20))
        val nameRow = setRow("Název radaru", Radars.ownName(prefs).ifEmpty { "Magene L508" })
        radarRowTv = nameRow.second
        nameRow.first.setOnClickListener { editRadarName() }
        sl.addView(nameRow.first, lp(8))
        sl.addView(setRow("Hledat radar", "").also { it.first.setOnClickListener { if (ensurePermissions()) { send("scan"); showScreen(0) } } }.first, lp(8))
        sl.addView(setRow("Spustit radar znovu", "").also { it.first.setOnClickListener { send("restart"); showScreen(0) } }.first, lp(8))
        sl.addView(setRow("Načíst režimy z radaru", "").also { it.first.setOnClickListener {
            if (RadarService.lightMode >= 0) { showScreen(0); RadarService.instance?.requestModes() }
            else android.widget.Toast.makeText(this, "Nejdřív připoj radar", android.widget.Toast.LENGTH_SHORT).show()
        } }.first, lp(8))
        sl.addView(section("NÁSTROJE"), lp(20))
        logCountTv = TextView(this)
        val logRow = setRow("Záznam z radaru", "")
        logCountTv = logRow.second
        logRow.first.setOnClickListener { showScreen(2) }
        sl.addView(logRow.first, lp(8))
        sl.addView(setRow("Kopírovat záznam", "").also { it.first.setOnClickListener { copyLog() } }.first, lp(8))
        sl.addView(section("APLIKACE"), lp(20))
        updRowTv = setRow("Aktualizace", "Kontroluji…").also {
            it.first.setOnClickListener { if (updateInfo != null) doUpdate() }
        }.second
        sl.addView((updRowTv.parent as View), lp(8))
        sl.addView(setRow("Poplach přes celou obrazovku", "").also { it.first.setOnClickListener { openFsSettings() } }.first, lp(8))
        versionTv = tv(versionText(), 12f, MUTED)
        versionTv.gravity = Gravity.CENTER
        sl.addView(versionTv, lp(20))
        settingsSv = ScrollView(this)
        settingsSv.setBackgroundColor(BG)
        settingsSv.addView(sl)

        // ---------- Záznam ----------
        val ll = LinearLayout(this)
        ll.orientation = LinearLayout.VERTICAL
        ll.setPadding(dp(20), dp(24), dp(20), dp(24))
        ll.addView(subHeader("Záznam z radaru") { showScreen(1) }, lp())
        ll.addView(tv("Čistí se při každém novém připojení.", 12f, MUTED), lp(8))
        logTv = tv("", 11f, MUTED)
        logTv.typeface = Typeface.MONOSPACE
        logTv.setTextIsSelectable(true)
        logTv.setPadding(dp(12), dp(12), dp(12), dp(12))
        logTv.background = bg(SURF, 12, BORDER)
        ll.addView(logTv, lp(12))
        val cp = Button(this)
        cp.text = "Kopírovat záznam"
        cp.isAllCaps = false
        cp.textSize = 15f
        cp.setTypeface(null, Typeface.BOLD)
        cp.setTextColor(BG)
        cp.background = bg(GREEN, 14)
        cp.setOnClickListener { copyLog() }
        ll.addView(cp, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(16) })
        ll.addView(tv("Pošli ho po jízdě, ať ho můžu rozebrat", 12f, MUTED).also { it.gravity = Gravity.CENTER }, lp(8))
        logSv = ScrollView(this)
        logSv.setBackgroundColor(BG)
        logSv.addView(ll)

        frame = android.widget.FrameLayout(this)
        frame.addView(mainSv)
        frame.addView(settingsSv)
        frame.addView(logSv)
        settingsSv.visibility = View.GONE
        logSv.visibility = View.GONE
        setContentView(frame)
        refresh()

        if (missingPermissions().isEmpty()) {
            send("auto")
        } else {
            requestPermissions(missingPermissions().toTypedArray(), 1)
        }
    }

    private fun currentBuild(): Long =
        try { buildCode(packageManager.getPackageInfo(packageName, 0)) } catch (e: Exception) { 0L }

    private fun checkUpdate() {
        if (updateChecked) return
        updateChecked = true
        Updater.check { info ->
            if (info != null && info.build > currentBuild()) {
                updateInfo = info
                updateBtn.text = "Aktualizovat na build ${info.build}"
                updateBtn.visibility = View.VISIBLE
                updRowTv.text = "Build ${info.build} k dispozici"
            } else {
                updRowTv.text = "Máš nejnovější"
            }
        }
    }

    private fun doUpdate() {
        val info = updateInfo ?: return
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            statusTv.text = "Povol instalaci z této aplikace a klepni znovu"
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:$packageName")))
            return
        }
        statusTv.text = "Stahuji aktualizaci…"
        Updater.install(this, info.url) { statusTv.text = it }
    }

    private fun isConnected(s: String): Boolean =
        s == "Radar běží" || s == "Spouštím radar…" || s.startsWith("Připojeno")

    private fun mutedNow(): Int = if (alertOn) Color.WHITE else MUTED

    private fun refresh() {
        val conn = isConnected(statusStr)
        val warn = statusStr.startsWith("Radar odpojen")
        foundBox.visibility = if (conn) View.GONE else View.VISIBLE
        val known = Radars.mac(prefs).isNotEmpty()
        val btOff = !conn && !btOn()
        btBtn.visibility = if (btOff) View.VISIBLE else View.GONE
        btHint.visibility = btOff.let { if (it) View.VISIBLE else View.GONE }
        scanBtn.visibility = if (conn || btOff) View.GONE else View.VISIBLE
        reconnBtn.visibility = if (!conn && !btOff && known) View.VISIBLE else View.GONE
        lastRadarTv.visibility = reconnBtn.visibility
        if (known) {
            lastRadarTv.text = "Naposledy připojený radar: " + Radars.line(prefs)
            reconnBtn.text = if (statusStr.startsWith("Připojuji")) "Připojuji…" else "Připojit " + Radars.shortName(prefs)
            scanBtn.setTextColor(if (alertOn) Color.WHITE else TXT)
            scanBtn.background = bg(Color.TRANSPARENT, 16, BORDER)
            scanBtn.text = if (statusStr.startsWith("Hledám")) "Hledám radar…" else "Hledat jiný radar"
        } else {
            scanBtn.setTextColor(BG)
            scanBtn.background = bg(GREEN, 16)
            scanBtn.text = if (statusStr.startsWith("Hledám")) "Hledám radar…" else "Hledat radar"
        }
        modeCardV.visibility = if (conn) View.VISIBLE else View.GONE
        radarTv.visibility = if (conn) View.VISIBLE else View.GONE
        radarTv.text = Radars.line(prefs) + if (Radars.diff) " · není „" + Radars.custom(prefs) + "“" else ""
        radarTv.setTextColor(if (Radars.diff) ORANGE else mutedNow())
        val fg = if (alertOn) Color.WHITE else TXT
        val mut = if (alertOn) Color.WHITE else MUTED
        root.setBackgroundColor(if (alertOn) RED else BG)
        titleTv.setTextColor(fg)
        gearTv.setTextColor(fg)
        gearTv.background = if (alertOn) bg(Color.argb(46, 255, 255, 255), 23) else bg(SURF, 23, BORDER)
        if (alertOn && screen != 0) showScreen(0)
        if (alertOn) modePopup?.dismiss()
        lightTv.setTextColor(fg)
        batteryTv.setTextColor(fg)
        for (t in mutedTvs) t.setTextColor(mut)
        for (c in cards) c.background = if (alertOn) bg(Color.argb(46, 255, 255, 255), 16) else bg(SURF, 16)
        for (b in outlineBtns) {
            b.background = bg(Color.TRANSPARENT, 14, if (alertOn) Color.WHITE else BORDER)
            b.setTextColor(fg)
        }
        for (e in soundLabels.values) e.setTextColor(fg)
        when {
            alertOn -> {
                chipTv.text = "Připojeno"
                chipTv.setTextColor(Color.WHITE)
                chipTv.background = bg(Color.argb(46, 255, 255, 255), 24)
                heroView.mode = 2
                bigTv.text = "AUTO!"
                bigTv.setTextColor(Color.WHITE)
                subTv.text = if (RadarService.carCount > 1) "Vzadu se blíží vozidla" else "Vzadu se blíží vozidlo"
            }
            conn && noData -> {
                chipTv.text = "Bez dat"
                chipTv.setTextColor(ORANGE)
                chipTv.background = bg(Color.rgb(42, 31, 16), 24, Color.rgb(107, 74, 30))
                heroView.mode = 0
                bigTv.text = "Bez spojení"
                bigTv.textSize = 40f
                bigTv.setTextColor(ORANGE)
                subTv.text = "Radar nehlídá, zkouším obnovit"
            }
            conn -> {
                if (Radars.diff) {
                    chipTv.text = "Jiný radar"
                    chipTv.setTextColor(ORANGE)
                    chipTv.background = bg(Color.rgb(42, 31, 16), 24, Color.rgb(107, 74, 30))
                } else {
                    chipTv.text = "Připojeno"
                    chipTv.setTextColor(GREEN)
                    chipTv.background = bg(Color.rgb(19, 38, 31), 24, Color.rgb(30, 90, 67))
                }
                heroView.mode = 1
                bigTv.text = "OK"
                bigTv.setTextColor(GREEN)
                subTv.text = "Za tebou nic nejede"
            }
            else -> {
                chipTv.text = if (warn) "Nehlídá!" else "Nepřipojeno"
                chipTv.setTextColor(if (warn) Color.rgb(255, 143, 126) else MUTED)
                chipTv.background = bg(SURF, 24, BORDER)
                heroView.mode = 0
                bigTv.text = "Nehlídá"
                bigTv.setTextColor(if (warn) Color.rgb(255, 143, 126) else MUTED)
                subTv.text = if (warn) "Radar se odpojil" else "Radar není připojen"
            }
        }
        subTv.setTextColor(mut)
        updateCars()
        if (::mapBox.isInitialized && ::tripsBox.isInitialized) applyMode()
        if (!(conn && noData)) bigTv.textSize = 56f
        if (alertOn) {
            packetsTv.setTextColor(fg)
        } else if (conn) {
            packetsTv.text = if (noData) "Bez dat" else "OK"
            packetsTv.setTextColor(if (noData) ORANGE else GREEN)
        } else {
            packetsTv.text = "–"
            packetsTv.setTextColor(fg)
        }
        if (conn && alertOn) packetsTv.text = "OK"
    }

    private var shownFromAlert = false

    private fun applyLockMode(i: Intent?) {
        val fromAlert = i?.getBooleanExtra("from_alert", false) ?: false
        if (fromAlert) shownFromAlert = true
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(fromAlert)
            setTurnScreenOn(fromAlert)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyLockMode(intent)
    }

    private fun unlock() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (Build.VERSION.SDK_INT >= 26) {
            km.requestDismissKeyguard(this, null)
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 2) {
            if (hasLocPerm()) setMode(if (pendingMode > 0) pendingMode else 1) else statusTv.text = "Rychloměr a mapa potřebují polohu"
            return
        }
        val bt = if (Build.VERSION.SDK_INT >= 31) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
        if (bt) { if (pendingScan) { pendingScan = false; send("scan") } else send("auto") } else statusTv.text = "Povol Bluetooth v nastavení aplikace"
    }

    override fun onStart() {
        super.onStart()
        RadarService.ui = this
        started = true
        try { registerReceiver(btReceiver, android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)) } catch (e: Exception) {}
        applyMode()
        tickHandler.post(tick)
        statusStr = RadarService.status
        alertOn = RadarService.alert
        statusTv.text = statusStr
        refresh()
        onFound(RadarService.found)
        noData = RadarService.noData
        onLight(RadarService.lightMode)
        refresh()
        onBattery(RadarService.battery)
        onLog(RadarService.logLines.takeLast(30))
        checkUpdate()
        if (Radars.prompt) showDiffDialog()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        fsBtn.visibility = if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) View.VISIBLE else View.GONE
        val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        unlockBtn.visibility = if (km.isKeyguardLocked) View.VISIBLE else View.GONE
    }

    override fun onStop() {
        if (RadarService.ui === this) RadarService.ui = null
        started = false
        tickHandler.removeCallbacks(tick)
        RadarService.displayWanted = false
        RadarService.instance?.updateGps()
        try { unregisterReceiver(btReceiver) } catch (e: Exception) {}
        mapWeb?.onPause()
        super.onStop()
    }

    override fun onStatus(s: String) {
        statusStr = s
        statusTv.text = s
        refresh()
    }

    override fun onAlert(a: Boolean) {
        alertOn = a
        refresh()
        if (!a && shownFromAlert) {
            shownFromAlert = false
            val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(false)
                setTurnScreenOn(false)
            }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (km.isKeyguardLocked) finish()
        }
    }

    private fun updateCars() {
        val n = RadarService.carCount
        val show = alertOn && n > 0
        carRow.visibility = if (show) View.VISIBLE else View.GONE
        carNote.visibility = if (show && n > 1) View.VISIBLE else View.GONE
        if (!show) return
        val sp = if (RadarService.carSpeed < 0) "–" else RadarService.carSpeed.toString() + " km/h"
        if (n == 1) {
            carLabels[0].text = "Vzdálenost"
            carVals[0].text = if (RadarService.carDist < 0) "–" else RadarService.carDist.toString() + " m"
            carLabels[1].text = "Rychlost"
            carVals[1].text = sp
            carLabels[2].text = "Dorazí za"
            carVals[2].text = if (RadarService.carEta < 0) "–" else RadarService.carEta.toString() + " s"
            carBoxes[2].visibility = View.VISIBLE
        } else {
            carLabels[0].text = "Aut v dohledu"
            carVals[0].text = n.toString()
            carLabels[1].text = "Nejbližší jede"
            carVals[1].text = sp
            carBoxes[2].visibility = View.GONE
        }
    }

    override fun onGps() {
        updateSpeed()
    }

    override fun onCars() {
        updateCars()
        updateMap()
        val t = if (RadarService.carCount > 1) "Vzadu se blíží vozidla" else "Vzadu se blíží vozidlo"
        if (alertOn) subTv.text = t
    }

    override fun onFound(list: List<Pair<String, String>>) {
        foundBox.removeAllViews()
        for (p in list) {
            val b = btn(p.second) { send("connect") { it.putExtra("mac", p.first) } }
            foundBox.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(6) })
        }
        refresh()
    }

    override fun onPackets(count: Int, last: String) {}

    override fun onLight(m: Int) {
        lightTv.text = RadarService.lightName(m)
        updateModeCard()
    }

    override fun onDiffRadar() {
        showDiffDialog()
    }

    private fun showDiffDialog() {
        if (!Radars.prompt) return
        Radars.prompt = false
        AlertDialog.Builder(this).setTitle("Připojen jiný radar")
            .setMessage("Právě jsi připojen k radaru " + Radars.hw(prefs) + ". Pojmenovaný radar „" + Radars.custom(prefs) + "“ je jiný.")
            .setPositiveButton("Je to v pořádku") { _, _ -> refresh() }
            .setNeutralButton("Pojmenovat jako nový") { _, _ -> editRadarName() }
            .setNegativeButton("Odpojit") { _, _ -> send("disconnect") }
            .show()
        refresh()
    }

    private fun editRadarName() {
        val mac = Radars.mac(prefs)
        if (mac.isEmpty()) {
            android.widget.Toast.makeText(this, "Nejdřív se připoj k radaru", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val et = android.widget.EditText(this)
        et.setText(Radars.ownName(prefs))
        et.hint = "Např. Moje kolo"
        et.setSingleLine(true)
        val hw = Radars.hw(prefs)
        AlertDialog.Builder(this).setTitle("Název radaru")
            .setMessage("Jméno se ukazuje na hlavní obrazovce." + if (hw.isNotEmpty()) " Radar se hlásí jako " + hw + "." else "")
            .setView(et)
            .setPositiveButton("Uložit") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isEmpty()) Radars.clearCustom(prefs) else Radars.setCustom(prefs, n, mac)
                radarRowTv?.text = Radars.ownName(prefs).ifEmpty { "Magene L508" }
                refresh()
            }
            .setNeutralButton("Původní název") { _, _ ->
                Radars.clearCustom(prefs)
                radarRowTv?.text = "Magene L508"
                refresh()
            }
            .setNegativeButton("Zrušit", null)
            .show()
    }

    override fun onModeInfo() {
        updateModeCard()
    }

    private fun modeConnected(): Boolean = RadarService.lightMode >= 0 && isConnected(statusStr)

    private fun updateModeCard() {
        val busy = RadarService.modeBusy
        val st = RadarService.modeSteps
        modeSubTv.text = when {
            busy.isNotEmpty() && st > 0 -> busy + ", krok " + RadarService.modeStep + " z " + st
            busy.isNotEmpty() -> busy
            !modeConnected() -> "Radar není připojen"
            modeOpen -> "Vyber režim"
            else -> "Klepnutím vybereš režim"
        }
        modeArrow.text = if (busy.isNotEmpty()) "…" else if (modeOpen) "▾" else "▴"
        if ((busy.isNotEmpty() || !modeConnected()) && modeOpen) closeModeMenu()
    }

    private fun closeModeMenu() {
        modeOpen = false
        modePopup?.dismiss()
        modePopup = null
    }

    private fun onModeCard() {
        if (!modeConnected() || RadarService.modeBusy.isNotEmpty()) return
        val svc = RadarService.instance ?: return
        if (modeOpen) { closeModeMenu(); updateModeCard(); return }
        if (!svc.modesKnown()) {
            svc.requestModes()
            android.widget.Toast.makeText(this, "Načítám režimy z radaru, zkus to za chvíli", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        showModeMenu()
    }

    // výklopka se otevírá nad kartou, aby nebylo nutné rolovat dolů
    private fun showModeMenu() {
        val menu = LinearLayout(this)
        menu.orientation = LinearLayout.VERTICAL
        menu.setPadding(dp(6), dp(6), dp(6), dp(6))
        menu.background = bg(BG, 18, BORDER)
        for (m in RadarService.modeList) {
            val on = m == RadarService.lightMode
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(16), dp(14), dp(16), dp(14))
            row.background = bg(if (on) Color.rgb(19, 38, 31) else SURF, 14, if (on) GREEN else BORDER)
            row.addView(tv(RadarService.lightName(m), 16f, if (on) GREEN else TXT, true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (on) row.addView(tv("✓", 18f, GREEN, true))
            row.setOnClickListener {
                closeModeMenu()
                if (!on) RadarService.instance?.selectMode(m)
                updateModeCard()
            }
            menu.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(4) })
        }
        val w = modeCardV.width
        menu.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val pw = android.widget.PopupWindow(menu, w, LinearLayout.LayoutParams.WRAP_CONTENT, true)
        pw.isOutsideTouchable = true
        pw.setOnDismissListener { modeOpen = false; modePopup = null; updateModeCard() }
        modePopup = pw
        modeOpen = true
        pw.showAsDropDown(modeCardV, 0, -(modeCardV.height + menu.measuredHeight + dp(6)))
        updateModeCard()
    }

    override fun onLink(noData: Boolean) {
        this.noData = noData
        refresh()
    }

    override fun onBattery(p: Int) {
        batteryTv.text = if (p < 0) "–" else "$p %"
    }

    override fun onLog(lines: List<String>) {
        logTv.text = lines.joinToString("\n")
    }
}
