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
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity(), UiListener {

    private lateinit var P: Pal
    private val BG get() = P.bg
    private val TXT get() = P.t
    private val MUTED get() = P.s
    private val GREEN get() = P.p
    private val BORDER get() = P.ol

    private lateinit var prefs: SharedPreferences
    private lateinit var frame: android.widget.FrameLayout
    private lateinit var shell: LinearLayout
    private lateinit var navBar: LinearLayout
    private class Tab(val m: Int, val box: LinearLayout, val pill: android.widget.FrameLayout, val iv: android.widget.ImageView, val tx: TextView)
    private val tabs = ArrayList<Tab>()

    // Radar
    private lateinit var radarSv: ScrollView
    private lateinit var heroCard: LinearLayout
    private lateinit var heroView: HeroView
    private lateinit var bigTv: TextView
    private lateinit var subTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var radarGroup: LinearLayout
    private lateinit var nameTv: TextView
    private lateinit var linkTv: TextView
    private lateinit var lightTv: TextView
    private lateinit var modeSubTv: TextView
    private lateinit var brakeChip: TextView
    private lateinit var batteryTv: TextView
    private lateinit var btHint: TextView
    private lateinit var btBtn: MBtn
    private lateinit var reconnBtn: MBtn
    private lateinit var lastRadarTv: TextView
    private lateinit var scanBtn: MBtn
    private lateinit var foundBox: LinearLayout
    private lateinit var updateBtn: MBtn
    private lateinit var fsBtn: MBtn
    private val unlockBtns = ArrayList<MBtn>()
    private val banners = ArrayList<Pair<LinearLayout, TextView>>()
    private var modeDlg: AlertDialog? = null

    // Auto za tebou
    private lateinit var alertPage: LinearLayout
    private lateinit var alertSub: TextView
    private lateinit var alertTitle: TextView
    private var endT = 0f            // čas závěru v sekundách, 0 = auto je vidět
    private var endNear = false
    private var leaving = false
    private var endAnim: android.animation.ValueAnimator? = null
    private lateinit var strip: LaneStrip
    private lateinit var road: RoadView
    private lateinit var carRow: LinearLayout
    private val carLabels = ArrayList<TextView>()
    private val carVals = ArrayList<TextView>()
    private val carBoxes = ArrayList<LinearLayout>()

    // Tacho
    private lateinit var tachoSv: ScrollView
    private lateinit var speedView: SpeedView
    private lateinit var speedNote: TextView
    private lateinit var kmTv: TextView
    private lateinit var timeTv: TextView
    private lateinit var avgTv: TextView
    private lateinit var altTv: TextView
    private lateinit var maxTv: TextView
    private lateinit var upTv: TextView
    private lateinit var tripBtn: MBtn

    // Mapa
    private lateinit var mapPage: android.widget.FrameLayout
    private var mapWeb: android.webkit.WebView? = null
    private var mapReady = false
    private var mapSent = 0
    private var mapFollow = true
    private var navSent = -1
    private lateinit var navSpin: android.widget.ProgressBar
    private var lastNavActive = false
    private lateinit var navCard: LinearLayout
    private lateinit var navIv: android.widget.ImageView
    private lateinit var navBig: TextView
    private lateinit var navSub: TextView
    private lateinit var homeBtn: android.widget.ImageView
    private var homeSent = ""
    private var homeOpen = false
    private var homeBusy = false
    private var homeRetryAt = 0L
    private var homeGps: (() -> Unit)? = null      // okno domova čeká na polohu
    private var homeCar: ((String) -> Unit)? = null // pruh s autem v náhledu trasy domů
    private var homeRows: (() -> Unit)? = null
    private lateinit var offMapBtn: android.widget.ImageView
    private lateinit var mapCenter: android.widget.ImageView
    private lateinit var navVoiceBtn: android.widget.ImageView
    private lateinit var navAllBtn: android.widget.ImageView
    private lateinit var fab: MBtn
    private lateinit var sheet: LinearLayout
    private lateinit var freeBox: LinearLayout
    private lateinit var navBox: LinearLayout
    private lateinit var mapTitle: TextView
    private lateinit var mapSpeedTv: TextView
    private lateinit var mapNote: TextView
    private lateinit var navNote: TextView
    private lateinit var etaNote: TextView
    private lateinit var etaBar: android.widget.ProgressBar
    private lateinit var etaLabel: TextView
    private lateinit var etaBox: View
    private lateinit var cmpBox: LinearLayout
    private var cmpShown = ""
    private val navStats = ArrayList<TextView>()
    private lateinit var simRow: LinearLayout
    private lateinit var simReplay: TextView
    private lateinit var simTest: TextView
    private lateinit var simAway: TextView
    private val simChips = ArrayList<TextView>()
    private lateinit var mapTripBtn: MBtn
    private lateinit var planBtn: MBtn

    // Jízdy
    private lateinit var tripsSv: ScrollView
    private lateinit var tripsBox: LinearLayout
    private var tripsKey = ""

    // Nastavení a záznam
    private lateinit var settingsSv: ScrollView
    private lateinit var logSv: ScrollView
    private lateinit var logTv: TextView
    private lateinit var logCountTv: TextView
    private lateinit var updRowTv: TextView
    private var radarRowTv: TextView? = null

    private var updateChecked = false
    private var updateInfo: Updater.Info? = null
    private var updReady = false
    private val windows = ArrayList<java.lang.ref.WeakReference<android.app.Dialog>>()
    private var awaitingResult = false
    private var noData = false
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


    private fun lp(top: Int = 0): LinearLayout.LayoutParams {
        val l = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        l.topMargin = dp(top)
        return l
    }

    private fun replayTest() {
        send("replay") { it.putExtra("log", assets.open("test-radar.txt").bufferedReader().use { r -> r.readText() }) }
    }

    private fun replayClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val txt = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        send("replay") { it.putExtra("log", txt) }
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









    private fun reroute() {
        if (Nav.rerouting || !Nav.active || Trip.lat.isNaN()) return
        Nav.reroute(Trip.lat, Trip.lon) { err ->
            if (err != null) android.widget.Toast.makeText(this, "Přepočet se nepovedl: $err", android.widget.Toast.LENGTH_LONG).show()
            updateMap()
        }
        navCard.postDelayed({ if (Nav.rerouting) updateMap() }, CalcCard.SLOW_MS)
    }

    private var routesRefresh: (() -> Unit)? = null

    /** Uložená trasa začíná jinde, než stojíš: nabídne napojení. Uložená trasa se nemění. */
    private fun askStart(r: BRouter.Result, name: String, prof: String, fb: String?) {
        if (Trip.lat.isNaN() || r.pts.size < 2) { startRoute(r, name, prof, fb); return }
        val me = doubleArrayOf(Trip.lat, Trip.lon)
        val far = BRouter.distM(me, r.pts[0])
        if (far < 100) { startRoute(r, name, prof, fb); return }
        val j = BRouter.join(me, r.pts)
        val a = (if (j.distM > 40) "Napojit odsud (k trase " + Nav.distText(j.distM) + ")" else "Napojit odsud") + "\n" +
            (if (j.loop) "Objede celý okruh a vrátí tě sem" else if (j.skipM > 50) "Přeskočí prvních " + Nav.distText(j.skipM) else "Pojedeš celou trasu")
        AlertDialog.Builder(this).setTitle("Od začátku trasy jsi " + Nav.distText(far))
            .setItems(arrayOf(a, "Dojet na začátek\nPak celá trasa jako v originále", "Nechat původní\nBez napojení")) { _, w ->
                if (w == 2) startRoute(r, name, prof, fb) else connectRoute(me, r, w == 1, name, prof, fb)
            }
            .setNegativeButton("Zrušit", null).show()
    }

    private fun connectRoute(me: DoubleArray, r: BRouter.Result, toStart: Boolean, name: String, prof: String, fb: String?) {
        val root = findViewById<android.widget.FrameLayout>(android.R.id.content)
        val calc = CalcCard(this)
        root.addView(calc, android.widget.FrameLayout.LayoutParams(MW, WC, Gravity.TOP).also { it.setMargins(dp(12), dp(12), dp(12), 0) })
        calc.start()
        fun done() { calc.stop(); root.removeView(calc) }
        Thread {
            try {
                val x = BRouter.fromHere(me, r, toStart, prof, fb)
                x.stops = r.stops
                runOnUiThread { done(); if (!isDestroyed) startRoute(x, name, prof, fb) }
            } catch (e: Exception) {
                val msg = if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException) "Bez připojení k serveru tras." else (e.message ?: e.javaClass.simpleName)
                runOnUiThread {
                    done()
                    if (!isDestroyed) AlertDialog.Builder(this).setTitle("Napojení se nepovedlo").setMessage(msg)
                        .setPositiveButton("Jet původní trasu") { _, _ -> startRoute(r, name, prof, fb) }
                        .setNegativeButton("Zrušit", null).show()
                }
            }
        }.start()
    }

    private fun startRoute(r: BRouter.Result, name: String, prof: String, fb: String?) {
        Home.guide = false
        Nav.start(r, name, prof, fb)
        if (!Trip.lat.isNaN()) Nav.update(Trip.lat, Trip.lon)
        if (prefs.getBoolean("navVoice", true)) RadarService.instance?.speak("Navigace spuštěna")
        updateMap()
        navStarted()
    }

    private fun vecOn(): Boolean = getSharedPreferences("radar", 0).getBoolean("vecMap", true)
    private fun vq(sep: String): String {
        val v = if (vecOn()) "vec" else ""
        val l = if (!P.dark) "light" else ""
        val j = listOf(v, l).filter { it.isNotEmpty() }.joinToString("&")
        return if (j.isEmpty()) "" else sep + j
    }

    private fun mb(b: Long): String = String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)

    private fun showOffline() {
        val dlg = fullDialog()
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(12), dp(14), dp(20))
        fun pillBtn(txt: String, c: Int, fn: () -> Unit): TextView {
            val b = tv(txt, 14f, c, true)
            b.setPadding(dp(16), dp(10), dp(16), dp(10))
            b.background = bg(P.bg, 20, BORDER)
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
        val sum = tv("", 14f, MUTED)
        col.addView(sum, lp(4))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val sc = android.widget.ScrollView(this)
        sc.addView(list)
        col.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f).also { it.topMargin = dp(10) })
        val vecBtn = pillBtn("", TXT) {}
        val clrBtn = pillBtn("", P.e) {}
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
                card.background = bg(P.c, 20)
                card.addView(tv(x.name, 17f, TXT, true))
                card.addView(tv(x.tiles.toString() + " dlaždic · " + mb(x.bytes) + " · detail do přiblížení " + x.maxZ, 13f, MUTED), lp(2))
                val del = pillBtn("Smazat", P.e) {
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
        val dlg = fullDialog()
        dlg.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val dens = resources.displayMetrics.density
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(P.bg)
        val st = w.settings
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.userAgentString = st.userAgentString + " RadarAlert/1.52"
        var selW = 0.0; var selS = 0.0; var selE = 0.0; var selN = 0.0
        var selZ = -1
        var busy = false
        val info = tv("Posuň a přibliž mapu tak, aby oblast byla v rámečku.", 14f, TXT)
        val goBtn = tv("Stáhnout", 16f, P.op, true)
        val routeBtn = tv("Kolem trasy", 14f, TXT, true)
        val padL = 24; val padT = 72; val padB = 230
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
                    w.evaluateJavascript("PB(118);GO(" + la + "," + lo + ",11)", null)
                    w.postDelayed({ refresh() }, 500)
                }
            }
            @android.webkit.JavascriptInterface fun moved() { runOnUiThread { refresh() } }
            @android.webkit.JavascriptInterface fun ready() {}
            @android.webkit.JavascriptInterface fun follow(v: Boolean) {}
        }
        w.addJavascriptInterface(PK(), "Host")
        w.webViewClient = OfflineClient()
        w.loadUrl("file:///android_asset/map.html?pick&vec" + (if (P.dark) "" else "&light"))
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
        top.background = bg(P.bg, 20, BORDER)
        fl.addView(top, android.widget.FrameLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(14); it.topMargin = dp(12) })
        top.setOnClickListener { dlg.dismiss() }

        val sheet = LinearLayout(this)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.setPadding(dp(14), dp(12), dp(14), dp(16))
        sheet.background = bg(P.bg, 28)
        sheet.addView(info)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        goBtn.gravity = android.view.Gravity.CENTER
        goBtn.background = bg(P.p, 25)
        routeBtn.gravity = android.view.Gravity.CENTER
        routeBtn.background = bg(P.sc, 25)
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
        val dlg = fullDialog()
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(12), dp(14), dp(20))
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        fun pillBtn(txt: String, c: Int, fn: () -> Unit): TextView {
            val b = tv(txt, 14f, c, true)
            b.setPadding(dp(16), dp(10), dp(16), dp(10))
            b.background = bg(P.bg, 20, BORDER)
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
                card.background = bg(P.c, 20)
                card.addView(tv(p.name, 16f, TXT, true))
                card.addView(tv(String.format(java.util.Locale("cs"), "%.1f km · ↑ %d m · %s", p.lengthM / 1000.0, Math.round(p.ascentM), df.format(java.util.Date(p.ts))), 13f, MUTED))
                val br = LinearLayout(this)
                br.orientation = LinearLayout.HORIZONTAL
                fun small(t: String, c: Int, filled: Boolean, fn: () -> Unit): TextView {
                    val b = tv(t, 14f, if (filled) P.op else c, true)
                    b.gravity = Gravity.CENTER
                    b.setPadding(dp(12), dp(10), dp(12), dp(10))
                    b.background = if (filled) bg(P.p, 20) else bg(P.sc, 20)
                    b.setOnClickListener { fn() }
                    return b
                }
                val br2 = LinearLayout(this)
                br2.orientation = LinearLayout.HORIZONTAL
                br.addView(small("Navigovat", P.op, true) {
                    val r = Plans.load(p)
                    if (r == null) android.widget.Toast.makeText(this, "Trasu se nepodařilo načíst", android.widget.Toast.LENGTH_SHORT).show()
                    else {
                        val flag = Plans.wpFlag(p)
                        if (flag != null) Plans.waypoints(p)?.let { r.stops = Plans.stops(it.first, it.second, flag == "2") }
                        dlg.dismiss()
                        askStart(r, p.name, p.profile, p.fallback)
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f).also { it.rightMargin = dp(8) })
                br.addView(small("Upravit", TXT, false) {
                    dlg.dismiss()
                    showPlanner(p)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                br2.addView(small("GPX", TXT, false) {
                    val r = Plans.load(p)
                    if (r != null) saveGpxData(p.name.replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().replace(' ', '_').ifEmpty { "trasa" } + ".gpx", BRouter.gpx(p.name, r.pts))
                }, LinearLayout.LayoutParams(0, -2, 1f).also { it.rightMargin = dp(8) })
                br2.addView(small("Smazat", P.e, false) {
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

    /** Hledání místa podle textu, výsledky v seznamu. */
    private fun findPlace(ed: android.widget.EditText, title: String, say: (String) -> Unit, open: () -> Boolean, pick: (Geocoder.Hit) -> Unit) {
        val q = ed.text.toString().trim()
        if (q.isEmpty()) return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(ed.windowToken, 0)
        say("Hledám „$q“…")
        val near = if (!Trip.lat.isNaN()) doubleArrayOf(Trip.lat, Trip.lon) else null
        Thread {
            try {
                val r = Geocoder.search(q, near)
                runOnUiThread {
                    if (!open()) return@runOnUiThread
                    if (r.isEmpty()) { say("Nic jsem nenašel. Zkus jiný název."); return@runOnUiThread }
                    say(title + " ze seznamu.")
                    AlertDialog.Builder(this).setTitle(title)
                        .setItems(r.map { it.label }.toTypedArray()) { _, i -> pick(r[i]) }
                        .setNegativeButton("Zrušit", null).show()
                }
            } catch (e: Exception) {
                runOnUiThread { say("Hledání se nepovedlo: " + (if (Home.offline(e)) "bez internetu" else e.message ?: e.javaClass.simpleName)) }
            }
        }.start()
    }

    private fun homeWeb(host: Any): android.webkit.WebView {
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(P.bg)
        val st = w.settings
        @Suppress("SetJavaScriptEnabled")
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        st.userAgentString = st.userAgentString + " RadarAlert/1.65"
        w.addJavascriptInterface(host, "Host")
        w.webViewClient = OfflineClient()
        w.loadUrl("file:///android_asset/map.html?pick" + vq("&"))
        return w
    }

    /** Okno: mapa nahoře, panel dole přes její spodní okraj. */
    private fun homeWindow(dlg: android.app.Dialog, mapBox: View, panel: LinearLayout) {
        val col = vbox()
        col.setBackgroundColor(P.bg)
        col.addView(mapBox, LinearLayout.LayoutParams(MW, 0, 1f))
        val sh = vbox()
        sh.background = shape(P.bg, 28, 28, 0, 0)
        sh.gravity = Gravity.CENTER_HORIZONTAL
        sh.elevation = dp(6).toFloat()
        sh.isClickable = true
        panel.setPadding(dp(16), dp(22), dp(16), dp(20))
        sh.addView(panel, lp())
        col.addView(sh, LinearLayout.LayoutParams(MW, WC).also { it.topMargin = -dp(28) })
        dlg.setContentView(col)
        dlg.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
    }

    private fun toast(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()

    /** Tlačítko Domů na mapě. */
    private fun goHome() {
        if (Home.pos == null) { showHomeSetup { if (mode == 3 && !Trip.lat.isNaN() && Home.distM(Trip.lat, Trip.lon) >= Home.NEAR_M) showHomePreview() }; return }
        if (Trip.lat.isNaN()) { toast("Ještě nemám polohu z GPS. Zkus to za chvíli."); return }
        if (Home.distM(Trip.lat, Trip.lon) < Home.NEAR_M) { toast("Už jsi doma."); return }
        showHomePreview()
    }

    private fun showHomeSetup(done: () -> Unit = {}) {
        val dlg = fullDialog()
        var ready = false
        val box = android.widget.FrameLayout(this)
        lateinit var w: android.webkit.WebView
        class H {
            @android.webkit.JavascriptInterface fun pickReady() {
                runOnUiThread {
                    ready = true
                    val h = Home.pos
                    val js = if (h != null) "GO(${h[0]},${h[1]},17)" else if (!Trip.lat.isNaN()) "GO(${Trip.lat},${Trip.lon},17)" else "GO(49.8,15.5,7)"
                    w.evaluateJavascript("PB(28);$js;RD()", null)
                }
            }
            @android.webkit.JavascriptInterface fun moved() {}
            @android.webkit.JavascriptInterface fun ready() {}
            @android.webkit.JavascriptInterface fun follow(v: Boolean) {}
        }
        w = homeWeb(H())
        box.addView(w, android.widget.FrameLayout.LayoutParams(MW, MW))
        val pin = android.widget.ImageView(this)
        pin.setImageResource(R.drawable.home_pin)
        // špička špendlíku je přesně uprostřed mapy
        pin.translationY = -dp(66) * (49f / 51f - 0.5f)
        box.addView(pin, android.widget.FrameLayout.LayoutParams(dp(52), dp(66), Gravity.CENTER))

        val top = MaxCol(this)
        val bar = hbox()
        bar.setPadding(dp(12), dp(12), dp(12), 0)
        bar.addView(mapBtn(R.drawable.i_back, "Zpět", TXT) { dlg.dismiss() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val ed = android.widget.EditText(this)
        ed.hint = "Hledat adresu"
        ed.setHintTextColor(MUTED)
        ed.setTextColor(TXT)
        ed.textSize = 16f
        ed.isSingleLine = true
        ed.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        ed.setPadding(dp(18), 0, dp(18), 0)
        ed.background = bg(P.bg, 24)
        ed.elevation = dp(4).toFloat()
        bar.addView(ed, LinearLayout.LayoutParams(0, dp(48), 1f).also { it.leftMargin = dp(8) })
        top.addView(bar)
        box.addView(top, android.widget.FrameLayout.LayoutParams(MW, WC, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        val panel = MaxCol(this)
        panel.addView(med("Kde je domov?", 24f, TXT))
        val base = "Posuň mapu tak, aby špendlík ukazoval na tvůj dům. Poloha se uloží jen v tomhle telefonu."
        val st = tv(base, 15f, MUTED)
        panel.addView(st, lp(4))
        fun search() = findPlace(ed, "Vyber adresu", { if (dlg.isShowing) st.text = it }, { dlg.isShowing }) { h ->
            st.text = "Zkontroluj, že špendlík míří na tvůj dům, a ulož."
            w.evaluateJavascript("GO(${h.lat},${h.lon},18)", null)
        }
        ed.setOnEditorActionListener { _, a, _ -> if (a == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) { search(); true } else false }
        val sb = mapBtn(R.drawable.i_search, "Hledat", TXT) { search() }
        bar.addView(sb, LinearLayout.LayoutParams(dp(48), dp(48)).also { it.leftMargin = dp(8) })
        val here = MBtn(this).style(P.sc, P.osc, R.drawable.i_loc)
        here.text = "Použít moji polohu"
        fun useHere() {
            if (Trip.lat.isNaN()) { st.text = "Hledám GPS signál…"; homeGps = { useHere() }; return }
            homeGps = null
            st.text = "Špendlík je na tvojí poloze. Zkontroluj ho a ulož."
            w.evaluateJavascript("GO(${Trip.lat},${Trip.lon},18)", null)
        }
        here.setOnClickListener {
            if (hasLocPerm()) { homeOpen = true; applyMode(); useHere() }
            else {
                homeGps = { useHere() }
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 4)
            }
        }
        panel.addView(here, LinearLayout.LayoutParams(MW, dp(56)).also { it.topMargin = dp(16) })
        val save = MBtn(this).style(P.p, P.op, R.drawable.i_house)
        save.text = "Uložit domov"
        save.setOnClickListener {
            if (!ready) return@setOnClickListener
            w.evaluateJavascript("map.getZoom()+','+map.getCenter().lat+','+map.getCenter().lng") { res ->
                val p = res.replace("\"", "").split(",")
                val la = p.getOrNull(1)?.toDoubleOrNull()
                val lo = p.getOrNull(2)?.toDoubleOrNull()
                if (la == null || lo == null) return@evaluateJavascript
                // z dálky by se domov uložil o stovky metrů vedle
                if ((p[0].toDoubleOrNull() ?: 0.0) < 14.0) { st.text = "Přibliž mapu, ať je vidět tvoje ulice."; return@evaluateJavascript }
                Home.save(prefs, la, lo)
                homeRows?.invoke()
                dlg.dismiss()
                updateMap()
                android.widget.Toast.makeText(this, "Domov uložen", android.widget.Toast.LENGTH_SHORT).show()
                done()
            }
        }
        panel.addView(save, LinearLayout.LayoutParams(MW, dp(60)).also { it.topMargin = dp(8) })
        homeWindow(dlg, box, panel)
        dlg.setOnDismissListener { homeGps = null; homeOpen = false; applyMode(); w.destroy() }
        dlg.show()
    }

    /** Náhled trasy domů z aktuální polohy. */
    private fun showHomePreview() {
        val home = Home.pos ?: return
        val me = doubleArrayOf(Trip.lat, Trip.lon)
        val other = Nav.active
        val dlg = fullDialog()
        var seq = 0
        var ready = false
        var res: BRouter.Result? = null
        val box = android.widget.FrameLayout(this)
        lateinit var w: android.webkit.WebView
        fun draw() {
            val r = res ?: return
            if (ready) w.evaluateJavascript("ZH(" + BRouter.runsJs(r) + ")", null)
        }
        class H {
            @android.webkit.JavascriptInterface fun pickReady() {
                runOnUiThread {
                    ready = true
                    w.evaluateJavascript("PB(28);follow=false;P(${me[0]},${me[1]},-1);H(${home[0]},${home[1]});FH()", null)
                    draw()
                }
            }
            @android.webkit.JavascriptInterface fun moved() {}
            @android.webkit.JavascriptInterface fun ready() {}
            @android.webkit.JavascriptInterface fun follow(v: Boolean) {}
        }
        w = homeWeb(H())
        box.addView(w, android.widget.FrameLayout.LayoutParams(MW, MW))
        val top = MaxCol(this)
        top.setPadding(dp(12), dp(12), dp(12), 0)
        top.addView(mapBtn(R.drawable.i_back, "Zpět", TXT) { dlg.dismiss() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val car = tv("", 20f, Color.WHITE, true)
        car.setPadding(dp(18), dp(14), dp(18), dp(14))
        car.background = bg(P.alert, 24)
        car.visibility = View.GONE
        top.addView(car, lp(10))
        val calc = CalcCard(this)
        top.addView(calc, lp(10))
        box.addView(top, android.widget.FrameLayout.LayoutParams(MW, WC, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        homeCar = { t -> car.text = t; car.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE }

        val panel = MaxCol(this)
        val hd = hbox()
        hd.addView(dot(R.drawable.i_house), LinearLayout.LayoutParams(dp(44), dp(44)).also { it.rightMargin = dp(14) })
        val ht = vbox()
        ht.addView(med(if (other) "Jet rovnou domů?" else "Domů", 24f, TXT))
        val st = tv("", 14f, MUTED)
        ht.addView(st)
        hd.addView(ht, LinearLayout.LayoutParams(0, WC, 1f))
        panel.addView(hd)
        val sr = LinearLayout(this)
        val vals = ArrayList<TextView>()
        for ((i, n) in listOf("délka", "odhad", "stoupání").withIndex()) {
            val b = vbox()
            b.setPadding(dp(14), dp(10), dp(8), dp(10))
            b.background = bg(P.c, 18)
            val v = tv("–", 24f, TXT, true)
            v.maxLines = 1
            vals.add(v)
            b.addView(v)
            b.addView(tv(n, 14f, MUTED))
            sr.addView(b, LinearLayout.LayoutParams(0, WC, 1f).also { if (i > 0) it.leftMargin = dp(8) })
        }
        panel.addView(sr, lp(16))
        val go = MBtn(this)
        go.text = "Jet domů"
        val pills = LinearLayout(this)
        val pv = ArrayList<TextView>()
        fun style() {
            for ((i, p) in pv.withIndex()) {
                val on = i == Home.prof
                p.setTextColor(if (on) P.osc else MUTED)
                p.background = if (on) bg(P.sc, 12) else bg(P.bg, 12, BORDER)
            }
            go.style(if (res != null) P.p else P.h, if (res != null) P.op else MUTED, R.drawable.i_house)
        }
        fun compute() {
            val my = ++seq
            val i = Home.prof
            res = null
            for (v in vals) v.text = "–"
            st.text = ""
            calc.start()
            style()
            Thread {
                try {
                    val r = Home.route(me, i)
                    runOnUiThread {
                        if (my != seq || !dlg.isShowing) return@runOnUiThread
                        calc.stop()
                        res = r
                        vals[0].text = num1(r.lengthM / 1000.0) + " km"
                        vals[1].text = Eta.plan(getSharedPreferences("radar", 0), r.pts)?.first ?: hms(Math.round(r.timeS / 60.0).toInt())
                        vals[2].text = "↑ " + Math.round(r.ascentM) + " m"
                        st.text = "Z tvé aktuální polohy" + (if (r.fellBack) ", tenhle typ server nemá, použit Trek" else "")
                        style()
                        draw()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (my != seq || !dlg.isShowing) return@runOnUiThread
                        calc.stop()
                        if (!Home.offline(e)) { st.text = "Trasu se nepodařilo spočítat. Zkus jiný typ. " + (e.message ?: ""); return@runOnUiThread }
                        if (!other) { dlg.dismiss(); startGuide(); return@runOnUiThread }
                        st.text = "Bez internetu trasu spočítat nejde."
                        AlertDialog.Builder(this).setTitle("Bez internetu").setMessage("Trasu domů teď spočítat nejde. Můžu ukazovat směr a vzdálenost vzdušnou čarou. Navigace po trase „${Nav.name}“ tím skončí.")
                            .setPositiveButton("Ukázat směr domů") { _, _ -> dlg.dismiss(); Nav.stop(); startGuide() }
                            .setNegativeButton("Pokračovat v trase") { _, _ -> dlg.dismiss() }.show()
                    }
                }
            }.start()
        }
        for (i in Home.PROF_NAMES.indices) {
            val p = tv(Home.PROF_NAMES[i], 15f, MUTED, true)
            p.setPadding(dp(16), dp(11), dp(16), dp(11))
            p.setOnClickListener { if (i != Home.prof || res == null) { Home.saveProf(prefs, i); homeRows?.invoke(); compute() } }
            pv.add(p)
            pills.addView(p, LinearLayout.LayoutParams(WC, WC).also { it.rightMargin = dp(8) })
        }
        val ps = android.widget.HorizontalScrollView(this)
        ps.isHorizontalScrollBarEnabled = false
        ps.addView(pills)
        panel.addView(ps, lp(14))
        if (other) panel.addView(tv("Navigace po trase „${Nav.name}“ skončí. " + (if (Trip.active) "Jízda se počítá dál." else "Uložené trasy zůstanou v Moje trasy."), 14f, MUTED), lp(12))
        go.setOnClickListener {
            val r = res ?: return@setOnClickListener
            dlg.dismiss()
            startRoute(r, Home.NAME, r.profile, Home.PROFS[Home.prof].second)
        }
        panel.addView(go, LinearLayout.LayoutParams(MW, dp(64)).also { it.topMargin = dp(16) })
        if (other) {
            val keep = MBtn(this).style(P.sc, P.osc)
            keep.text = "Pokračovat v trase"
            keep.setOnClickListener { dlg.dismiss() }
            panel.addView(keep, LinearLayout.LayoutParams(MW, dp(56)).also { it.topMargin = dp(8) })
        }
        homeWindow(dlg, box, panel)
        dlg.setOnDismissListener { seq++; calc.stop(); homeCar = null; w.destroy() }
        dlg.show()
        compute()
        updateMap()
    }

    private fun startGuide() {
        if (Trip.lat.isNaN() || Home.pos == null) return
        Home.guide = true
        homeRetryAt = System.currentTimeMillis()
        if (prefs.getBoolean("navVoice", true)) RadarService.instance?.speak("Bez internetu, ukazuju směr domů")
        updateMap()
        mapWeb?.evaluateJavascript("FH(170)", null)
    }

    /** Ukazatel směru běží: zkusí znovu spočítat trasu a rovnou ji spustí. */
    private fun retryHome(manual: Boolean) {
        if (homeBusy || !Home.guide || Trip.lat.isNaN()) return
        homeBusy = true
        homeRetryAt = System.currentTimeMillis()
        val me = doubleArrayOf(Trip.lat, Trip.lon)
        val i = Home.prof
        if (manual) updateMap()
        Thread {
            var r: BRouter.Result? = null
            var err = ""
            try { r = Home.route(me, i) } catch (e: Exception) { err = if (Home.offline(e)) "Pořád bez internetu." else "Trasu se nepodařilo spočítat." }
            runOnUiThread {
                homeBusy = false
                val x = r
                if (!Home.guide || isDestroyed) return@runOnUiThread
                if (x != null) startRoute(x, Home.NAME, x.profile, Home.PROFS[i].second)
                else { if (manual) toast(err); updateMap() }
            }
        }.start()
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun showPlanner(edit: Plans.Plan? = null) {
        val ed = edit?.let { Plans.waypoints(it) }
        val dlg = fullDialog()
        val fl = android.widget.FrameLayout(this)
        fl.setBackgroundColor(BG)
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(P.bg)
        val st = w.settings
        st.javaScriptEnabled = true
        st.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        st.userAgentString = st.userAgentString + " RadarAlert/1.44"
        val profs = Home.PROFS
        val names = Home.PROF_NAMES
        var prof = Math.max(0, profs.indexOfFirst { it.first == edit?.profile })
        var base: List<DoubleArray>? = null
        var loop = ed?.second ?: false
        val flag = edit?.let { Plans.wpFlag(it) }
        var rev = flag == "2"
        // trasa bez průjezdních bodů (GPX, starší): přepočet by změnil její tvar
        var ownShape = edit != null && flag == null
        var stored: BRouter.Result? = edit?.let { Plans.load(it) }?.let {
            BRouter.Result(it.pts, it.lengthM, it.ascentM, 0.0, it.surface, it.profile, false, if (loop) 0.0 else -1.0, it.cls)
        }
        var destName = ""
        var res: BRouter.Result? = null
        var seq = 0
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(16), dp(14), dp(16), dp(16))
        panel.background = shape(P.bg, 28, 28, 0, 0)
        val pills = LinearLayout(this)
        pills.orientation = LinearLayout.HORIZONTAL
        val pillViews = ArrayList<TextView>()
        val status = tv("Klepni do mapy: start, cíl, další klepnutí přidá průjezdní bod. Body jde přetáhnout, průjezdní bod smažeš klepnutím. Okruh vede zpět do startu jinou cestou, kde to jde.", 13f, MUTED)
        val stats = tv("", 18f, TXT, true)
        val surfBar = LinearLayout(this)
        surfBar.orientation = LinearLayout.HORIZONTAL
        surfBar.background = bg(P.h, 5)
        val surfTxt = tv("", 12f, MUTED)
        val saveBtn = tv("Uložit GPX", 15f, P.op, true)
        saveBtn.gravity = Gravity.CENTER
        fun styleSave() {}
        fun stylePills() {
            for ((i, p) in pillViews.withIndex()) {
                p.setTextColor(if (i == prof) P.opc else MUTED)
                p.background = if (i == prof) bg(P.pc, 18) else bg(P.bg, 18, BORDER)
            }
        }
        fun show(r: BRouter.Result) {
            res = r
            w.evaluateJavascript("ZS(" + BRouter.runsJs(r) + ")", null)
            val loc = java.util.Locale("cs")
            val min = Math.round(r.timeS / 60.0).toInt()
            val own = Eta.plan(getSharedPreferences("radar", 0), r.pts)
            stats.text = if (own == null) String.format(loc, "%.1f km · ↑ %d m · %d:%02d", r.lengthM / 1000.0, Math.round(r.ascentM), min / 60, min % 60)
                else String.format(loc, "%.1f km · ↑ %d m · ≈ %s\npři tvém tempu %d km/h", r.lengthM / 1000.0, Math.round(r.ascentM), own.first, own.second)
            status.text = (if (r.fellBack) "Profil " + names[prof] + " na serveru není, použit Trek." else "Profil: " + names[prof]) + (if (loop) " · okruh" + (if (r.overlap >= 0) ", zpět se shoduje z " + Math.round(r.overlap * 100) + " %" else "") else "") + (if ((base?.size ?: 0) > 2) " · průjezdních bodů: " + ((base?.size ?: 2) - 2) else "")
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
        val calc = CalcCard(this)
        var setBusy: (Boolean) -> Unit = {}
        fun showStored() {
            val r = stored ?: return
            val q = ed ?: return
            val pins = q.first.joinToString(",") { "${it[0]},${it[1]}" }
            w.evaluateJavascript("EK([$pins])", null)
            base = q.first
            show(r)
            stats.text = String.format(java.util.Locale("cs"), "%.1f km · ↑ %d m", r.lengthM / 1000.0, Math.round(r.ascentM))
            status.text = "Uložená trasa. Přepočítá se, až v ní něco změníš."
        }
        fun change(revert: () -> Unit, apply: () -> Unit) {
            if (!ownShape || stored == null || res !== stored) { apply(); return }
            AlertDialog.Builder(this).setTitle("Přepočítat trasu?")
                .setMessage("Trasa nemá průjezdní body. Spočítá se nově jen mezi startem a cílem a původní tvar se ztratí.")
                .setPositiveButton("Přepočítat") { _, _ -> ownShape = false; apply() }
                .setNegativeButton("Zrušit") { _, _ -> revert() }
                .setOnCancelListener { revert() }
                .show()
        }
        fun compute() {
            val b0 = base ?: return
            val my = ++seq
            status.text = ""
            calc.start()
            setBusy(true)
            Thread {
                try {
                    val r0 = if (loop) BRouter.loop(b0, profs[prof].first, profs[prof].second) else BRouter.route(b0, profs[prof].first, profs[prof].second)
                    val r = if (loop && rev) BRouter.reversed(r0) else r0
                    runOnUiThread { if (my == seq && dlg.isShowing) { calc.stop(); setBusy(false); show(r) } }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (my == seq && dlg.isShowing) {
                            calc.stop()
                            setBusy(false)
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
            p.setOnClickListener { if (i != prof || stored == null || res !== stored) change({}) { prof = i; stylePills(); if (base != null) compute() } }
            pillViews.add(p)
            pills.addView(p, LinearLayout.LayoutParams(-2, -2).also { it.rightMargin = dp(8) })
        }
        val loopPill = tv("↺ Okruh", 14f, MUTED, true)
        loopPill.setPadding(dp(16), dp(8), dp(16), dp(8))
        fun styleLoop() {
            loopPill.setTextColor(if (loop) P.opc else MUTED)
            loopPill.background = if (loop) bg(P.pc, 18) else bg(P.bg, 18, BORDER)
        }
        val revPill = tv("⇄ Otočit", 14f, MUTED, true)
        revPill.setPadding(dp(16), dp(8), dp(16), dp(8))
        fun styleRev() {
            revPill.setTextColor(if (loop && rev) P.opc else MUTED)
            revPill.background = if (loop && rev) bg(P.pc, 18) else bg(P.bg, 18, BORDER)
        }
        loopPill.setOnClickListener { change({}) { loop = !loop; if (!loop) rev = false; styleLoop(); styleRev(); if (base != null) compute() } }
        revPill.setOnClickListener {
            if (loop) change({}) { rev = !rev; styleRev(); if (base != null) compute() }
            else w.evaluateJavascript("RV()", null)
        }
        pills.addView(loopPill, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(8) })
        pills.addView(revPill, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(8) })
        styleLoop()
        styleRev()
        stylePills()
        styleSave()
        class PH {
            @Volatile var kbAtTouch = false
            @android.webkit.JavascriptInterface fun ready() {}
            @android.webkit.JavascriptInterface fun follow(v: Boolean) {}
            @android.webkit.JavascriptInterface fun manual() { runOnUiThread { destName = "" } }
            @android.webkit.JavascriptInterface fun closeKb(): Boolean {
                if (!kbAtTouch) return false
                kbAtTouch = false
                runOnUiThread {
                    (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(w.windowToken, 0)
                    w.requestFocus()
                }
                return true
            }
            @android.webkit.JavascriptInterface fun planReady() {
                runOnUiThread {
                    w.evaluateJavascript("PB(" + (panel.height / resources.displayMetrics.density).toInt() + ")", null)
                    if (stored != null && ed != null) showStored()
                    else if (ed != null) {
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
                        change({ showStored() }) { base = l; compute() }
                    } catch (e: Exception) { status.text = "Špatné body trasy" }
                }
            }
        }
        val host = PH()
        w.addJavascriptInterface(host, "Host")
        w.webViewClient = OfflineClient()
        panel.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> w.evaluateJavascript("if(window.PB)PB(" + (v.height / resources.displayMetrics.density).toInt() + ")", null) }
        w.loadUrl("file:///android_asset/map.html?plan" + vq("&"))
        fl.addView(w, android.widget.FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setPadding(dp(12), dp(12), dp(12), 0)
        fun pillBtn(txt: String, col: Int, fn: () -> Unit): TextView {
            val b = tv(txt, 14f, col, true)
            b.setPadding(dp(16), dp(10), dp(16), dp(10))
            b.background = bg(P.bg, 20, BORDER)
            b.setOnClickListener { fn() }
            return b
        }
        bar.addView(pillBtn("Zavřít", TXT) { dlg.dismiss() })
        bar.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(pillBtn("Smazat body", MUTED) {
            seq++
            calc.stop()
            setBusy(false)
            ownShape = false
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
        sEdit.hint = "Hledat cíl"
        sEdit.setHintTextColor(MUTED)
        sEdit.setTextColor(TXT)
        sEdit.textSize = 15f
        sEdit.isSingleLine = true
        sEdit.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        sEdit.setPadding(dp(14), dp(10), dp(14), dp(10))
        sEdit.background = bg(P.bg, 24, BORDER)
        fun doSearch() {
            findPlace(sEdit, "Vyber cíl", { if (dlg.isShowing) status.text = it }, { dlg.isShowing }) { h ->
                destName = h.short
                w.evaluateJavascript("D(${h.lat},${h.lon})", null)
            }
        }
        sEdit.setOnEditorActionListener { _, a, _ -> if (a == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) { doSearch(); true } else false }
        val sBtn = tv("Hledat", 14f, P.op, true)
        sBtn.gravity = Gravity.CENTER
        sBtn.setPadding(dp(16), 0, dp(16), 0)
        sBtn.background = bg(P.p, 25)
        sBtn.setOnClickListener { doSearch() }
        sRow.addView(sEdit, LinearLayout.LayoutParams(0, -2, 1f))
        sRow.addView(sBtn, LinearLayout.LayoutParams(-2, -1).also { it.leftMargin = dp(8) })
        top.addView(sRow)
        // mezery kolem pole nesmí propustit klepnutí do mapy, jinak vznikne bod
        top.isClickable = true
        // stav se bere v okamžiku dotyku, než se klávesnice stihne sama zavřít
        w.setOnTouchListener { v, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                host.kbAtTouch = if (android.os.Build.VERSION.SDK_INT >= 30) v.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
                    else sEdit.hasFocus()
            }
            false
        }
        top.addView(calc, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(dp(12), dp(10), dp(12), 0) })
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
        val goBtn = tv("Jet podle trasy", 15f, P.op, true)
        goBtn.gravity = Gravity.CENTER
        goBtn.background = bg(P.p, 25)
        goBtn.setOnClickListener {
            val r = res
            if (r == null) {
                android.widget.Toast.makeText(this, "Nejdřív naplánuj trasu", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                if (!ownShape) r.stops = Plans.stops(base ?: ed?.first ?: emptyList(), loop, rev)
                Nav.start(r, "Trasa " + names[prof] + " " + Math.round(r.lengthM / 1000.0) + " km", r.profile, profs[prof].second)
                if (!Trip.lat.isNaN()) Nav.update(Trip.lat, Trip.lon)
                if (prefs.getBoolean("navVoice", true)) RadarService.instance?.speak("Navigace spuštěna")
                dlg.dismiss()
                updateMap()
                navStarted()
            }
        }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        saveBtn.background = bg(P.sc, 25)
        saveBtn.setTextColor(TXT)
        saveBtn.alpha = 1f
        val keepBtn = tv("Uložit", 15f, TXT, true)
        keepBtn.gravity = Gravity.CENTER
        keepBtn.background = bg(P.sc, 25)
        keepBtn.setOnClickListener {
            val r = res
            if (r == null) {
                android.widget.Toast.makeText(this, "Nejdřív naplánuj trasu", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                var nm = names[prof] + " " + Math.round(r.lengthM / 1000.0) + " km" + (if (loop) " okruh" else "")
                if (destName.isNotEmpty()) nm += " → " + destName
                if (edit != null) nm = edit.name
                // hodnoty se zapamatují hned, pod otevřeným oknem se trasa může přepočítat
                val pf = profs[prof].second
                val wp = if (ownShape) null else base?.map { it.copyOf() }
                val lp = loop
                val rv = rev
                askRouteName(nm) { n ->
                    val ok = Plans.save(n, r.pts, r.cls, r.profile, pf, r.lengthM, r.ascentM, wp, lp, rv) != null
                    if (ok && edit != null) Plans.delete(edit)
                    android.widget.Toast.makeText(this, if (!ok) "Trasu se nepodařilo uložit" else (if (edit != null) "Trasa upravena: " else "Uloženo do Moje trasy: ") + n, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        saveBtn.text = "GPX"
        row.addView(keepBtn, LinearLayout.LayoutParams(0, dp(50), 1f).also { it.rightMargin = dp(8) })
        row.addView(saveBtn, LinearLayout.LayoutParams(0, dp(50), 0.7f).also { it.rightMargin = dp(8) })
        row.addView(goBtn, LinearLayout.LayoutParams(0, dp(50), 1.6f))
        setBusy = { on ->
            for (b in listOf(keepBtn, saveBtn, goBtn)) { b.isEnabled = !on; b.alpha = if (on) 0.4f else 1f }
        }
        panel.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
        val simBtn = tv("Simulovat jízdu (zkouška)", 15f, TXT, true)
        simBtn.gravity = Gravity.CENTER
        simBtn.background = bg(P.sc, 25)
        simBtn.setOnClickListener {
            val r = res
            if (r == null) toast("Nejdřív naplánuj trasu")
            else if (Trip.active) toast("Nejdřív ukonči jízdu")
            else {
                Home.guide = false
                if (!ownShape) r.stops = Plans.stops(base ?: ed?.first ?: emptyList(), loop, rev)
                NavSim.start(r, "Trasa " + names[prof] + " " + Math.round(r.lengthM / 1000.0) + " km", r.profile, profs[prof].second)
                if (prefs.getBoolean("navVoice", true)) RadarService.instance?.speak("Navigace spuštěna")
                dlg.dismiss()
                updateMap()
            }
        }
        panel.addView(simBtn, LinearLayout.LayoutParams(-1, dp(46)).also { it.topMargin = dp(8) })
        fl.addView(panel, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        dlg.setContentView(fl)
        dlg.setOnDismissListener { seq++; calc.stop(); w.destroy() }
        dlg.show()
    }

    /** Název trasy před uložením. Předvyplněný návrh je označený, psaním se rovnou přepíše. */
    private fun askRouteName(def: String, save: (String) -> Unit) {
        val et = android.widget.EditText(this)
        et.setText(def)
        et.hint = def
        et.setSingleLine(true)
        et.filters = arrayOf(android.text.InputFilter.LengthFilter(80))
        et.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        et.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        et.selectAll()
        val box = android.widget.FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        val d = AlertDialog.Builder(this).setTitle("Název trasy")
            .setView(box)
            .setPositiveButton("Uložit") { _, _ -> save(et.text.toString().trim().ifEmpty { def }) }
            .setNegativeButton("Zrušit", null)
            .create()
        et.setOnEditorActionListener { _, a, _ ->
            if (a == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { d.getButton(AlertDialog.BUTTON_POSITIVE)?.performClick(); true } else false
        }
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        d.show()
        et.requestFocus()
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
            startTrip()
        }
    }

    private fun startTrip(started: () -> Unit = {}) {
        val go = {
            send("tripStart")
            Trip.reset()
            Trip.active = true
            updateSpeed()
            applyMode()
            started()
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

    private fun navStarted() {
        android.widget.Toast.makeText(this, "Navigace spuštěna", android.widget.Toast.LENGTH_SHORT).show()
        if (!Trip.active) startTrip { android.widget.Toast.makeText(this, "Jízda spuštěna", android.widget.Toast.LENGTH_SHORT).show() }
    }


    private var pendingMode = -1
    private var pendingScan = false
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
        awaitingResult = false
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
    private var mode = 0
    private var started = false
    private val tick = object : Runnable {
        override fun run() {
            updateSpeed()
            navTick()
            if (started) tickHandler.postDelayed(this, 1000)
        }
    }
    private val tickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var screen = 0

    private val MW = LinearLayout.LayoutParams.MATCH_PARENT
    private val WC = LinearLayout.LayoutParams.WRAP_CONTENT
    private val MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private var sbar = 0

    /** Okno přes celou obrazovku v barvách aplikace. */
    private fun fullDialog() = android.app.Dialog(this, if (P.dark) R.style.RadarDark else R.style.RadarLight).also { windows.add(java.lang.ref.WeakReference(it)) }

    private fun med(text: String, size: Float, color: Int): TextView = tv(text, size, color).also { it.typeface = MEDIUM }

    private fun wantDark(): Boolean = when (prefs.getInt("look", 0)) {
        0 -> true
        1 -> false
        else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun vbox(): LinearLayout = LinearLayout(this).also { it.orientation = LinearLayout.VERTICAL }
    private fun hbox(): LinearLayout = LinearLayout(this).also { it.orientation = LinearLayout.HORIZONTAL; it.gravity = Gravity.CENTER_VERTICAL }

    /** Kulatá ikona na barevném podkladu. */
    private fun dot(res: Int): View {
        val v = icon(res, P.opc)
        v.setPadding(dp(9), dp(9), dp(9), dp(9))
        v.background = bg(P.pc, 20)
        return v
    }

    private class Row(val box: LinearLayout, val title: TextView, val sub: TextView)

    /** Řádek seznamu: ikona, nadpis, popis a něco vpravo. */
    private fun row(ic: Int, title: String, sub: String, right: View? = null, click: (() -> Unit)? = null): Row {
        val b = hbox()
        b.minimumHeight = dp(68)
        b.setPadding(dp(16), dp(10), dp(16), dp(10))
        if (ic != 0) b.addView(dot(ic), LinearLayout.LayoutParams(dp(40), dp(40)).also { it.rightMargin = dp(16) })
        val c = vbox()
        val t = med(title, 16f, TXT)
        val s = tv(sub, 14f, MUTED)
        s.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
        c.addView(t)
        c.addView(s)
        b.addView(c, LinearLayout.LayoutParams(0, WC, 1f))
        if (right != null) b.addView(right, LinearLayout.LayoutParams(WC, WC).also { it.leftMargin = dp(12) })
        if (click != null) b.setOnClickListener { click() }
        return Row(b, t, s)
    }

    /** Skupina řádků s velkými rohy jen na okrajích. */
    private fun group(vararg rows: Row): LinearLayout {
        val g = vbox()
        for ((i, r) in rows.withIndex()) {
            val a = if (i == 0) 20 else 4
            val z = if (i == rows.size - 1) 20 else 4
            r.box.background = if (r.box.isClickable) ripple(shape(P.c, a, a, z, z), TXT) else shape(P.c, a, a, z, z)
            g.addView(r.box, LinearLayout.LayoutParams(MW, WC).also { if (i > 0) it.topMargin = dp(2) })
        }
        return g
    }

    private fun iconBtn(res: Int, desc: String, color: Int, click: () -> Unit): android.widget.ImageView {
        val v = icon(res, color)
        v.setPadding(dp(12), dp(12), dp(12), dp(12))
        v.contentDescription = desc
        v.background = ripple(shape(Color.TRANSPARENT, 24), TXT)
        v.setOnClickListener { click() }
        return v
    }

    private fun mapBtn(res: Int, desc: String, color: Int, click: () -> Unit): android.widget.ImageView {
        val v = iconBtn(res, desc, color, click)
        v.background = ripple(shape(P.bg, 16), TXT)
        v.elevation = dp(4).toFloat()
        return v
    }

    private fun head(title: String, ic: Int, desc: String, click: () -> Unit): LinearLayout {
        val h = hbox()
        h.setPadding(dp(4), 0, 0, 0)
        h.addView(med(title, 28f, TXT), LinearLayout.LayoutParams(0, WC, 1f))
        if (ic != 0) h.addView(iconBtn(ic, desc, MUTED, click), LinearLayout.LayoutParams(dp(48), dp(48)))
        return h
    }

    private fun subHeader(title: String, back: () -> Unit): LinearLayout {
        val h = hbox()
        h.addView(iconBtn(R.drawable.i_back, "Zpět", TXT, back), LinearLayout.LayoutParams(dp(48), dp(48)).also { it.leftMargin = -dp(10) })
        h.addView(med(title, 24f, TXT), LinearLayout.LayoutParams(0, WC, 1f).also { it.leftMargin = dp(8) })
        return h
    }

    /** Rolovací stránka, obsah má na tabletu omezenou šířku. */
    private fun page(col: LinearLayout): ScrollView {
        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.setBackgroundColor(BG)
        sv.setPadding(0, sbar, 0, 0)
        col.setPadding(dp(16), dp(8), dp(16), dp(20))
        sv.addView(col, android.widget.FrameLayout.LayoutParams(MW, WC, Gravity.CENTER_HORIZONTAL))
        return sv
    }

    private fun banner(): LinearLayout {
        val b = hbox()
        b.setPadding(dp(20), dp(14), dp(20), dp(14))
        b.background = ripple(shape(P.pc, 20), P.opc)
        b.addView(med("Jízda běží", 16f, P.opc), LinearLayout.LayoutParams(0, WC, 1f))
        val t = med("", 16f, P.opc)
        b.addView(t)
        b.setOnClickListener { setMode(1) }
        b.visibility = View.GONE
        banners.add(Pair(b, t))
        return b
    }

    private fun section(t: String): TextView = med(t, 14f, P.p).also { it.setPadding(dp(16), dp(18), dp(16), dp(8)) }

    private fun hms(min: Int): String = String.format("%d:%02d", min / 60, min % 60)
    private fun num1(v: Double): String = String.format(java.util.Locale("cs"), "%.1f", v)

    private fun showScreen(n: Int) {
        screen = n
        shell.visibility = if (n == 0) View.VISIBLE else View.GONE
        settingsSv.visibility = if (n == 1) View.VISIBLE else View.GONE
        logSv.visibility = if (n == 2) View.VISIBLE else View.GONE
        if (n == 2) onLog(RadarService.logLines.takeLast(30))
        if (n == 1) logCountTv.text = "${RadarService.logLines.size} řádků"
        applyBars()
    }

    /** Barvy systémových lišt. */
    @Suppress("DEPRECATION")
    private fun applyBars() {
        if (black != null) return
        val red = alertOn && fullAlert() && screen == 0
        val tabsOn = screen == 0 && navBar.visibility == View.VISIBLE
        val light = !P.dark && !red
        var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (light) f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        // nad mapou je světlý podklad i v tmavém vzhledu (vektorová mapa je světlá)
        else if (mode == 3 && screen == 0 && vecOn()) f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (window.decorView.systemUiVisibility != f) window.decorView.systemUiVisibility = f
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = if (red) P.alertNav else if (tabsOn) P.c else P.bg
    }

    private var alertShown = false

    /** Tacho a mapa mají jen boční pruh, nad zámkem je ale vždy celá červená obrazovka. */
    private fun fullAlert() = mode == 0 || mode == 2 || shownFromAlert

    /** Červená obrazovka se postupně rozsvítí a postupně ztmavne. */
    private fun fadeAlert(show: Boolean) {
        if (show == alertShown) return
        alertShown = show
        alertPage.animate().cancel()
        if (show) {
            if (alertPage.visibility != View.VISIBLE) { alertPage.alpha = 0f; alertPage.visibility = View.VISIBLE }
            // nad zámkem nesmí pod náběhem prosvítat záložka, ze které se telefon zamkl
            if (shownFromAlert) alertPage.alpha = 1f
            else alertPage.animate().alpha(1f).setDuration(350).start()
        } else alertPage.animate().alpha(0f).setDuration(600).withEndAction { alertPage.visibility = View.GONE }.start()
    }

    private fun applyMode() {
        RadarService.displayWanted = started && (mode == 1 || mode == 3 || homeOpen)
        RadarService.instance?.updateGps()
        lastNavActive = Nav.active
        val red = alertOn && fullAlert()
        radarSv.visibility = if (mode == 0 && !red) View.VISIBLE else View.GONE
        tachoSv.visibility = if (mode == 1 && !red) View.VISIBLE else View.GONE
        tripsSv.visibility = if (mode == 2 && !red) View.VISIBLE else View.GONE
        mapPage.visibility = if (mode == 3) View.VISIBLE else View.GONE
        fadeAlert(red)
        if (mode == 3) { ensureMapWeb(); mapWeb?.onResume() } else mapWeb?.onPause()
        navBar.setBackgroundColor(if (red) P.alertNav else P.c)
        if (red) paintAlert()
        for (t in tabs) {
            val on = t.m == mode
            val c = if (red) Color.WHITE else if (on) P.osc else P.s
            t.iv.imageTintList = android.content.res.ColorStateList.valueOf(c)
            t.tx.setTextColor(c)
            t.tx.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            t.pill.background = if (!on) null else bg(if (red) Color.argb(64, 255, 255, 255) else P.sc, 16)
            t.box.isSelected = on
        }
        if (mode == 2) refreshTrips()
        updateStrip()
        applyBars()
        updateSpeed()
    }

    private fun updateSpeed() {
        if (!::speedView.isInitialized) return
        val has = Trip.hasFix()
        speedView.speed = if (has) Trip.speed else 0f
        speedView.label = if (has) Math.round(Trip.speed).toString() else "–"
        kmTv.text = Trip.kmText() + " km"
        timeTv.text = Trip.timeText()
        avgTv.text = if (Trip.avgKmh() > 0) num1(Trip.avgKmh()) + " km/h" else "–"
        maxTv.text = if (Trip.maxKmh > 0) Math.round(Trip.maxKmh).toString() + " km/h" else "–"
        upTv.text = Math.round(Trip.ascent).toString() + " m"
        altTv.text = Trip.altText().let { if (it == "–") it else "$it m" }
        speedNote.text = when {
            Trip.active -> "Jízda běží" + (if (prefs.getBoolean("tripBg", true)) " · GPS běží i na pozadí" else "")
            has -> "Jízda neběží · GPS jen pro rychloměr"
            else -> "Hledám GPS signál…"
        }
        speedNote.setTextColor(if (Trip.active) P.g else MUTED)
        styleTrip(tripBtn, false)
        for ((b, t) in banners) {
            b.visibility = if (Trip.active) View.VISIBLE else View.GONE
            t.text = Trip.kmText() + " km · " + Trip.timeText()
        }
        updateMap()
    }

    private fun styleTrip(b: MBtn, quiet: Boolean) {
        b.text = if (Trip.active) "Ukončit jízdu" else "Začít jízdu"
        if (quiet) b.style(P.sc, P.osc, if (Trip.active) R.drawable.i_stop else R.drawable.i_play)
        else if (Trip.active) b.style(P.e, P.oe, R.drawable.i_stop)
        else b.style(P.p, P.op, R.drawable.i_play)
    }

    inner class MapHost {
        @android.webkit.JavascriptInterface
        fun ready() { runOnUiThread { mapReady = true; mapSent = 0; navSent = -1; homeSent = ""; mapWeb?.evaluateJavascript("PB(28)", null); showLastPos(); updateMap() } }
        @android.webkit.JavascriptInterface
        fun follow(v: Boolean) { runOnUiThread { setFollow(v) } }
    }

    private fun showLastPos() {
        if (!Trip.lat.isNaN()) return
        val p = prefs.getString("lastPos", null)?.split(",")?.mapNotNull { it.toDoubleOrNull() } ?: return
        if (p.size != 2) return
        val z = prefs.getFloat("lastZoom", 17f).coerceIn(13f, 18f)
        mapWeb?.evaluateJavascript("LP(${p[0]},${p[1]},$z)", null)
    }

    /** Čas do cíle: žlutě odhad z minulých jízd, zeleně už podle dnešní. */
    private fun showEta() {
        val (v, ride) = Eta.speed(getSharedPreferences("radar", 0))
        val col = if (v == null) MUTED else if (ride) P.g else 0xFFC7851A.toInt()
        navStats[2].text = if (v == null) "–" else (if (ride) "" else "≈ ") + Eta.text(Nav.flatLeftM(), v)
        navStats[2].setTextColor(col)
        etaLabel.text = if (v != null && !ride) "odhad" else "do cíle"
        etaLabel.setTextColor(col)
        etaBox.background = bg((col and 0x00FFFFFF) or 0x29000000, 10)
        val measuring = v == null && Trip.active && !NavSim.on && Trip.movingMs < 300000
        etaBar.visibility = if (measuring) View.VISIBLE else View.GONE
        etaBar.progress = (Trip.movingMs / 1000).toInt()
        etaNote.text = if (v != null) (if (ride) "Podle dnešní jízdy, upřesňuje se plynule" else "Podle tvých posledních jízd, tempo " + Math.round(v) + " km/h")
            else if (measuring) "Měřím tvoje tempo, čas ukážu za " + Math.ceil((300000 - Trip.movingMs) / 60000.0).toInt() + " min"
            else "Čas ukážu, až změřím tvoje tempo při jízdě"
    }

    private val amber = 0xFFC7851A.toInt()

    /** Čárkovaný rámeček, ať je vidět, že jde o zkoušku. */
    private fun experimental(): LinearLayout {
        val b = vbox()
        b.setPadding(dp(8), dp(8), dp(8), dp(8))
        b.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setStroke(dp(2), 0x99878787.toInt(), dp(5).toFloat(), dp(4).toFloat())
        }
        b.addView(tv("⚗ Zkušební funkce", 12f, MUTED))
        return b
    }

    private fun summaryBox(plan: Double, real: Double, data: List<Double>): LinearLayout {
        val b = experimental()
        val r = hbox()
        for ((v, n) in listOf(Compare.hm(plan) to "odhad na startu", Compare.hm(real) to "skutečnost")) {
            val c = vbox()
            c.addView(tv(v, 22f, if (n == "skutečnost") (if (real <= plan) P.g else amber) else TXT, true).also { it.gravity = Gravity.CENTER }, lp())
            c.addView(tv(n, 12f, MUTED).also { it.gravity = Gravity.CENTER }, lp())
            r.addView(c, LinearLayout.LayoutParams(0, WC, 1f))
        }
        b.addView(r, lp(4))
        b.addView(DiffView(this, data), lp(6).also { it.height = dp(64) })
        b.addView(tv("Nahoře náskok, dole ztráta", 11f, MUTED), lp(2))
        return b
    }

    /** Proužek s náskokem od minuty rozdílu, po dojezdu shrnutí. */
    private fun showCompare() {
        val p = getSharedPreferences("radar", 0)
        Compare.load(p)
        val on = p.getBoolean("planCmp", true) && !Compare.plan.isNaN()
        val mins = Math.round(Math.abs(Compare.diff) / 60).toInt()
        val show = on && (Compare.done || Math.abs(Compare.diff) >= 60)
        val key = if (!show) "" else if (Compare.done) "done" else "$mins ${Compare.diff > 0} ${Compare.hm(Compare.plan - Compare.diff)} ${P.g}"
        if (key == cmpShown) return
        cmpShown = key
        cmpBox.removeAllViews()
        if (!show) return
        if (Compare.done) { cmpBox.addView(summaryBox(Compare.plan, Compare.moved, Compare.samples.toList()), lp()); return }
        val ahead = Compare.diff > 0
        val col = if (ahead) P.g else amber
        val b = experimental()
        val r = hbox()
        r.setPadding(dp(10), dp(8), dp(10), dp(8))
        r.background = bg((col and 0x00FFFFFF) or 0x29000000, 8)
        r.addView(tv((if (ahead) "↑ Náskok " else "↓ Ztráta ") + mins + " min", 15f, col, true), LinearLayout.LayoutParams(0, WC, 1f))
        r.addView(tv("plán " + Compare.hm(Compare.plan) + " → " + Compare.hm(Compare.plan - Compare.diff), 15f, col, true))
        b.addView(r, lp(4))
        cmpBox.addView(b, lp())
    }

    /** Kolik mapy nahoře zakrývá pokyn navigace. */
    private fun navTopDp(): Int = ((navCard.bottom.takeIf { it > 0 } ?: dp(140)) / resources.displayMetrics.density).toInt() + 8

    private fun setFollow(v: Boolean) {
        mapFollow = v
        mapCenter.imageTintList = android.content.res.ColorStateList.valueOf(if (v) P.p else P.t)
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun ensureMapWeb() {
        if (mapWeb != null) return
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(BG)
        val st = w.settings
        st.javaScriptEnabled = true
        st.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        st.userAgentString = st.userAgentString + " RadarAlert/1.61"
        st.domStorageEnabled = true
        w.addJavascriptInterface(MapHost(), "Host")
        w.webViewClient = OfflineClient()
        w.loadUrl("file:///android_asset/map.html" + vq("?"))
        mapPage.addView(w, 0, android.widget.FrameLayout.LayoutParams(MW, MW).also { it.bottomMargin = maxOf(0, sheet.height - dp(28)) })
        mapWeb = w
    }

    private fun updateMap() {
        if (!::sheet.isInitialized) return
        if (Nav.active != lastNavActive) { applyMode(); return }
        if (mode != 3) return
        val has = Trip.hasFix()
        val pos = !Trip.lat.isNaN()
        val sp = if (has) Math.round(Trip.speed).toString() else "–"
        val note = when {
            Trip.active -> "Jízda běží · " + Trip.timeText() + " · " + Trip.kmText() + " km"
            pos -> "Jízda neběží, GPS jen pro mapu"
            else -> "Hledám GPS signál…"
        }
        val nv = Nav.active
        if (nv) Home.guide = false
        if (Home.guide && pos && Home.distM(Trip.lat, Trip.lon) < Home.NEAR_M) {
            Home.guide = false
            toast("Jsi doma.")
            if (prefs.getBoolean("navVoice", true)) RadarService.instance?.speak("Jsi doma")
        }
        val gd = Home.guide
        if (gd && pos && System.currentTimeMillis() - homeRetryAt > 20000) retryHome(false)
        homeBtn.visibility = if (gd || Home.navigating()) View.GONE else View.VISIBLE
        freeBox.visibility = if (nv) View.GONE else View.VISIBLE
        navBox.visibility = if (nv) View.VISIBLE else View.GONE
        fab.visibility = if (nv || gd) View.GONE else View.VISIBLE
        offMapBtn.visibility = if (nv) View.GONE else View.VISIBLE
        navCard.visibility = if (nv || gd) View.VISIBLE else View.GONE
        navVoiceBtn.visibility = if (nv) View.VISIBLE else View.GONE
        navAllBtn.visibility = navVoiceBtn.visibility
        navIv.rotation = 0f
        val calcNav = nv && Nav.rerouting
        navIv.visibility = if (calcNav) View.GONE else View.VISIBLE
        navSpin.visibility = if (calcNav) View.VISIBLE else View.GONE
        navBig.textSize = if (calcNav) 24f else 34f
        val col = if (Trip.active) P.g else MUTED
        mapNote.text = note
        mapNote.setTextColor(col)
        navNote.text = note
        navNote.setTextColor(col)
        mapSpeedTv.text = sp
        mapTitle.text = if (Trip.active) Trip.kmText() + " km" else "Volná jízda"
        if (!nv) mapTripBtn.visibility = View.VISIBLE
        if (!gd) styleTrip(mapTripBtn, nv)
        if (nv) {
            planBtn.text = "Ukončit navigaci"
            planBtn.style(P.e, P.oe, R.drawable.i_x)
            navVoiceBtn.setImageResource(if (prefs.getBoolean("navVoice", true)) R.drawable.i_vol else R.drawable.i_mute)
            val left = Math.max(0.0, Nav.totalM - Nav.progressM)
            navStats[0].text = sp
            navStats[1].text = num1(left / 1000.0)
            showEta()
            showCompare()
            navStats[3].text = Trip.altText()
            simRow.visibility = if (NavSim.on) View.VISIBLE else View.GONE
            simReplay.visibility = simRow.visibility
            simTest.visibility = if (NavSim.on && !RadarService.replaying) View.VISIBLE else View.GONE
            mapTripBtn.visibility = if (NavSim.on) View.GONE else View.VISIBLE
            if (NavSim.on) {
                planBtn.text = "Ukončit simulaci"
                navNote.text = "SIMULACE · jízda se neukládá"
                for ((i, b) in simChips.withIndex()) b.background = bg(if (NavSim.kmh == listOf(15.0, 25.0, 50.0, 100.0)[i]) P.pc else P.sc, 20)
                simAway.text = if (NavSim.away) "Zpět na trasu" else "Sjet z trasy"
                simAway.background = bg(P.sc, 20)
                simReplay.text = if (RadarService.replaying) "Zastavit přehrávání radaru" else "Přehrát radar ze schránky"
                simReplay.background = bg(P.sc, 20)
                simTest.background = bg(P.sc, 20)
            }
            navIv.scaleX = 1f
            if (Nav.rerouting) {
                val long = System.currentTimeMillis() - Nav.rerouteAt >= CalcCard.SLOW_MS
                navCard.background = shape(0xFF8A4A00.toInt(), 28)
                navBig.text = if (long) CalcCard.SLOW_TITLE else CalcCard.TITLE
                navSub.text = if (long) CalcCard.SLOW_SUB else "Jsi " + Math.round(Nav.offM) + " m od původní trasy"
            } else if (Nav.off) {
                navCard.background = shape(0xFF8A4A00.toInt(), 28)
                navIv.setImageResource(R.drawable.i_warn)
                navBig.text = "Mimo trasu"
                navSub.text = Math.round(Nav.offM).toString() + " m od trasy. Klepni pro přepočet."
            } else if (Nav.finished) {
                navCard.background = shape(0xFF1B6B36.toInt(), 28)
                navIv.setImageResource(R.drawable.i_flag)
                navBig.text = "Jsi v cíli"
                navSub.text = "Navigaci ukončíš dole"
            } else {
                navCard.background = shape(P.nav, 28)
                val t = Nav.nextTurnType
                navIv.setImageResource(if (t == 0) R.drawable.i_flag else if (t >= 100) R.drawable.i_rep else if (t == 4) R.drawable.i_straight else if (t == 1) R.drawable.i_slight_right else if (t == -1) R.drawable.i_slight_left else if (t > 0) R.drawable.i_right else R.drawable.i_left)
                navBig.text = if (Nav.onRing) Nav.exitText(t) else Nav.distText(Nav.nextTurnM)
                navSub.text = if (!Nav.onRing) Nav.turnText(t) else if (t > 100) "Kruhový objezd" else ""
            }
        } else if (gd) {
            mapTitle.text = "Bez internetu"
            mapNote.text = "Trasu teď spočítat nejde. Šipka ukazuje směr k domovu. Až bude signál, trasa se dopočítá sama."
            mapNote.setTextColor(MUTED)
            mapTripBtn.text = if (homeBusy) "Zkouším…" else "Zkusit znovu"
            mapTripBtn.style(P.sc, P.osc, R.drawable.i_rep)
            planBtn.text = "Ukončit"
            planBtn.style(P.e, P.oe, R.drawable.i_x)
            navCard.background = shape(0xFF5B2A99.toInt(), 28)
            navBig.text = if (pos) Nav.distText(Home.distM(Trip.lat, Trip.lon)) else "–"
            if (pos && Trip.bearing >= 0f) {
                val rel = Home.relative(Trip.lat, Trip.lon, Trip.bearing.toDouble())
                navIv.setImageResource(R.drawable.i_dir)
                navIv.rotation = rel.toFloat()
                navSub.text = "Vzdušnou čarou domů, " + Home.side(rel)
            } else {
                navIv.setImageResource(R.drawable.i_house)
                navSub.text = if (pos) "Rozjeď se, ať poznám směr" else "Hledám GPS signál…"
            }
        } else {
            planBtn.text = "Moje trasy"
            planBtn.style(P.sc, P.osc, R.drawable.i_book)
        }
        val n = RadarService.carCount
        homeCar?.invoke(if (alertOn && n > 0) (if (n > 1) "Auta za tebou ($n)" else "Auto za tebou") +
            (if (n == 1 && RadarService.carDist >= 0) "  " + RadarService.carDist + " m" else "") else "")
        updateStrip()
        val w = mapWeb
        if (w == null || !mapReady) return
        val hp = Home.pos
        val hk = if (hp == null) "H()" else "H(${hp[0]},${hp[1]},$gd)"
        if (hk != homeSent) { homeSent = hk; w.evaluateJavascript(hk, null) }
        if (navSent != Nav.version) {
            navSent = Nav.version
            if (Nav.active) {
                val r = BRouter.Result(Nav.pts, 0.0, 0.0, 0.0, DoubleArray(4), "", false, -1.0, Nav.cls)
                val past = Nav.done.joinToString(",", "[", "]") { BRouter.runsJs(BRouter.Result(it.pts, 0.0, 0.0, 0.0, DoubleArray(4), "", false, -1.0, it.cls)) }
                w.evaluateJavascript("ZS(" + BRouter.runsJs(r) + ",true," + past + ")", null)
            } else w.evaluateJavascript("Y()", null)
        }
        if (pos) {
            if (nv) {
                val turn = if (Nav.off) -1 else Math.round(Nav.nextTurnM).toInt()
                w.evaluateJavascript("P(${Trip.lat},${Trip.lon},${Trip.bearing},${if (has) Trip.speed else 0f},$turn,${navTopDp()})", null)
            } else w.evaluateJavascript("V=${if (has) Trip.speed else 0f};P(${Trip.lat},${Trip.lon},${Trip.bearing})", null)
        }
        val t = Trip.trail
        if (t.size < mapSent) { w.evaluateJavascript("TC()", null); mapSent = 0 }
        if (t.size > mapSent) {
            val sb = StringBuilder("T([")
            for (i in mapSent until t.size) { if (i > mapSent) sb.append(','); sb.append(t[i][0]).append(',').append(t[i][1]) }
            sb.append("])")
            w.evaluateJavascript(sb.toString(), null)
            mapSent = t.size
        }
        val cars = RadarService.carDists
        if (alertOn && cars.isNotEmpty() && pos && Trip.bearing >= 0f) {
            val br = Math.toRadians(Trip.bearing + 180.0)
            val all = cars.joinToString(",") { d ->
                val la = Trip.lat + d * Math.cos(br) / 111320.0
                val lo = Trip.lon + d * Math.sin(br) / (111320.0 * Math.cos(Math.toRadians(Trip.lat)))
                "$la,$lo"
            }
            w.evaluateJavascript("C([$all])", null)
        } else w.evaluateJavascript("C()", null)
    }

    private fun cz(f: String, t: Long): String =
        java.text.SimpleDateFormat(f, java.util.Locale("cs")).format(java.util.Date(t)).replaceFirstChar { it.uppercase() }

    private fun dayText(t: Long): String {
        val a = java.util.Calendar.getInstance()
        val b = java.util.Calendar.getInstance().also { it.timeInMillis = t }
        fun same() = a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
        if (same()) return "Dnes, " + cz("H:mm", t)
        a.add(java.util.Calendar.DAY_OF_YEAR, -1)
        if (same()) return "Včera, " + cz("H:mm", t)
        return cz("EEEE d. M., H:mm", t)
    }

    private fun refreshTrips() {
        val key = prefs.getString("trip_hist", "") + cz("d.M.", System.currentTimeMillis())
        if (key == tripsKey && tripsBox.childCount > 0) return
        tripsKey = key
        tripsBox.removeAllViews()
        val list = Trip.history(prefs)
        if (list.isEmpty()) {
            val e = tv("Zatím žádné jízdy.\nPo ukončení jízdy se tu objeví souhrn.", 16f, MUTED)
            e.gravity = Gravity.CENTER
            tripsBox.addView(e, lp(60))
            return
        }
        val sum = hbox()
        sum.background = bg(P.pc, 28)
        sum.setPadding(dp(8), dp(18), dp(8), dp(18))
        for ((v, n) in listOf(list.size.toString() to "jízd", num1(list.sumOf { it.getDouble("km") }) to "km celkem", list.sumOf { it.getInt("w") }.toString() to "varování")) {
            val c = vbox()
            c.addView(tv(v, 28f, P.opc, true).also { it.gravity = Gravity.CENTER }, lp())
            c.addView(tv(n, 14f, P.opc).also { it.gravity = Gravity.CENTER }, lp())
            sum.addView(c, LinearLayout.LayoutParams(0, WC, 1f))
        }
        tripsBox.addView(sum, lp(8))
        val year = cz("yyyy", System.currentTimeMillis())
        val groups = LinkedHashMap<String, ArrayList<org.json.JSONObject>>()
        for (o in list) {
            val t = o.getLong("t")
            val k = if (cz("yyyy", t) == year) cz("LLLL", t) else cz("LLLL yyyy", t)
            groups.getOrPut(k) { ArrayList() }.add(o)
        }
        for ((k, l) in groups) {
            tripsBox.addView(section(k))
            val rows = l.map { o ->
                val t = o.getLong("t")
                val r = row(0, num1(o.getDouble("km")) + " km",
                    dayText(t) + "\n" + Trip.timeText(o.getLong("mov")) + " · Ø " + num1(Trip.avgOf(o)) + " km/h · " + o.getInt("w") + "× varování") { showTrip(o) }
                r.title.textSize = 18f
                r.box.addView(ThumbView(this, P, t), 0, LinearLayout.LayoutParams(dp(56), dp(56)).also { it.rightMargin = dp(16) })
                r
            }
            tripsBox.addView(group(*rows.toTypedArray()), lp())
        }
    }

    private fun shareTrips() {
        if (Trip.history(prefs).isEmpty()) {
            android.widget.Toast.makeText(this, "Zatím žádné jízdy", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_SUBJECT, "Jízdy z radaru")
        i.putExtra(Intent.EXTRA_TEXT, Trip.csv(prefs))
        startActivity(Intent.createChooser(i, "Exportovat jízdy"))
    }

    private fun askDeleteTrip(t: Long, after: () -> Unit) {
        AlertDialog.Builder(this).setTitle("Smazat jízdu?").setMessage(dayText(t))
            .setPositiveButton("Smazat") { _, _ -> Trip.deleteHistory(prefs, t); refreshTrips(); after() }
            .setNegativeButton("Zrušit", null).show()
    }

    /** Podrobnosti jízdy, s mapou pokud je uložená trasa. */
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun showTrip(o: org.json.JSONObject) {
        val t = o.getLong("t")
        val txt = "Čas v pohybu: " + Trip.timeText(o.getLong("mov")) + "\nPrůměrná rychlost: " + num1(Trip.avgOf(o)) + " km/h\nMaximální rychlost: " + Math.round(o.getDouble("max")) +
            " km/h\nNastoupáno: " + Math.round(o.getDouble("up")) + " m\nVarování před autem: " + o.getInt("w") + "×"
        val pts = if (Trip.hasRoute(t)) Trip.readRoute(Trip.routeFile(t)) else emptyList()
        if (pts.size < 2) {
            AlertDialog.Builder(this).setTitle(num1(o.getDouble("km")) + " km").setMessage(dayText(t) + "\n\n" + txt)
                .setPositiveButton("Zavřít", null)
                .setNegativeButton("Smazat") { _, _ -> askDeleteTrip(t) {} }.show()
            return
        }
        val dlg = fullDialog()
        val col = vbox()
        col.setBackgroundColor(BG)
        val fl = android.widget.FrameLayout(this)
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(BG)
        val st = w.settings
        st.javaScriptEnabled = true
        st.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        st.userAgentString = st.userAgentString + " RadarAlert/1.61"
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
        fl.addView(w, android.widget.FrameLayout.LayoutParams(MW, MW))
        fl.addView(mapBtn(R.drawable.i_back, "Zavřít", TXT) { dlg.dismiss() }, android.widget.FrameLayout.LayoutParams(dp(48), dp(48)).also { it.leftMargin = dp(16); it.topMargin = dp(12) })
        col.addView(fl, LinearLayout.LayoutParams(MW, 0, 1f))
        val inf = MaxCol(this)
        inf.setPadding(dp(20), dp(18), dp(20), dp(20))
        inf.addView(tv(num1(o.getDouble("km")) + " km", 28f, TXT, true))
        inf.addView(tv(dayText(t), 16f, MUTED), lp(2))
        inf.addView(tv(txt, 16f, TXT).also { it.setLineSpacing(dp(4).toFloat(), 1f) }, lp(12))
        Compare.saved(prefs, t)?.let { c ->
            if (prefs.getBoolean("planCmp", true) && c.has("plan")) {
                val a = c.getJSONArray("samples")
                inf.addView(summaryBox(c.getDouble("plan"), c.getDouble("moved"), (0 until a.length()).map { a.getDouble(it) }), lp(12))
            }
        }
        val r = hbox()
        r.addView(MBtn(this).style(P.p, P.op, R.drawable.i_down).also { it.text = "Uložit GPX"; it.setOnClickListener { saveGpx(t) } }, LinearLayout.LayoutParams(0, dp(56), 1f))
        r.addView(MBtn(this).style(P.ec, P.oec, R.drawable.i_trash).also { it.text = "Smazat"; it.setOnClickListener { askDeleteTrip(t) { dlg.dismiss() } } }, LinearLayout.LayoutParams(0, dp(56), 1f).also { it.leftMargin = dp(8) })
        inf.addView(r, lp(16))
        col.addView(inf, LinearLayout.LayoutParams(MW, WC).also { it.gravity = Gravity.CENTER_HORIZONTAL })
        dlg.setContentView(col)
        dlg.setOnDismissListener { w.destroy() }
        dlg.show()
    }

    private fun heroSize() {
        val h = resources.configuration.screenHeightDp
        heroCard.layoutParams = heroCard.layoutParams.also { it.height = dp((h * 0.34).toInt().coerceIn(260, 460)) }
    }

    private fun quit() {
        send("quit")
        finishAndRemoveTask()
    }

    private fun buildRadar(): ScrollView {
        val c = MaxCol(this)
        val sv = page(c)
        c.addView(head("Radar", R.drawable.i_gear, "Nastavení") { showScreen(1) }, LinearLayout.LayoutParams(MW, dp(56)))
        c.addView(banner(), lp(8))
        heroCard = vbox()
        heroCard.gravity = Gravity.CENTER
        heroCard.setPadding(dp(16), dp(30), dp(16), dp(22))
        heroView = HeroView(this)
        heroCard.addView(heroView, LinearLayout.LayoutParams(MW, 0, 1f))
        bigTv = tv("Nehlídá", 56f, TXT, true)
        bigTv.gravity = Gravity.CENTER
        bigTv.maxLines = 1
        heroCard.addView(bigTv, lp())
        subTv = tv("", 16f, TXT)
        subTv.gravity = Gravity.CENTER
        heroCard.addView(subTv, lp())
        c.addView(heroCard, LinearLayout.LayoutParams(MW, dp(300)).also { it.topMargin = dp(8) })
        statusTv = tv("Nepřipojeno", 14f, MUTED)
        statusTv.gravity = Gravity.CENTER
        c.addView(statusTv, lp(8))

        val off = MBtn(this).style(Color.TRANSPARENT, P.p, 0, 20, P.ol)
        off.text = "Odpojit"
        off.minimumHeight = dp(44)
        off.setOnClickListener { send("disconnect") }
        val nr = row(R.drawable.i_radar, "Magene L508", "Připojeno", off)
        nameTv = nr.title
        linkTv = nr.sub
        brakeChip = med("Brzda", 14f, TXT)
        brakeChip.gravity = Gravity.CENTER
        brakeChip.minWidth = dp(76)
        brakeChip.setPadding(dp(14), 0, dp(14), 0)
        brakeChip.setOnClickListener { onBrakeChip() }
        val right = hbox()
        right.addView(brakeChip, LinearLayout.LayoutParams(WC, dp(40)).also { it.rightMargin = dp(8) })
        right.addView(icon(R.drawable.i_drop, MUTED))
        val mr = row(R.drawable.i_light, "Režim světla", "–", right) { onModeCard() }
        lightTv = mr.title
        modeSubTv = mr.sub
        batteryTv = med("–", 16f, MUTED)
        radarGroup = group(nr, mr, row(R.drawable.i_bat, "Baterie radaru", "", batteryTv))
        c.addView(radarGroup, lp(12))

        btHint = med("Bluetooth je vypnutý, radar se bez něj nepřipojí.", 15f, P.o)
        btHint.gravity = Gravity.CENTER
        c.addView(btHint, lp(12))
        fun big(t: String, top: Int, click: () -> Unit): MBtn {
            val b = MBtn(this)
            b.text = t
            b.setOnClickListener { click() }
            c.addView(b, LinearLayout.LayoutParams(MW, dp(56)).also { it.topMargin = dp(top) })
            return b
        }
        btBtn = big("Zapnout Bluetooth", 10) { if (ensurePermissions()) askEnableBt { } }.style(P.o, P.bg)
        reconnBtn = big("Připojit radar", 12) {
            val mac = Radars.mac(prefs)
            if (mac.isNotEmpty() && ensurePermissions()) {
                if (btOn()) send("connect") { it.putExtra("mac", mac) }
                else askEnableBt { send("connect") { it.putExtra("mac", mac) } }
            }
        }.style(P.p, P.op, R.drawable.i_link)
        scanBtn = big("Hledat radar", 8) {
            pendingScan = true
            if (ensurePermissions()) {
                pendingScan = false
                if (btOn()) send("scan") else askEnableBt { send("scan") }
            }
        }
        lastRadarTv = tv("", 14f, MUTED)
        lastRadarTv.gravity = Gravity.CENTER
        c.addView(lastRadarTv, lp(8))
        foundBox = vbox()
        c.addView(foundBox, lp(8))

        updateBtn = big("Aktualizovat", 12) { doUpdate() }.style(P.gc, P.ogc, R.drawable.i_down)
        updateBtn.visibility = View.GONE
        fsBtn = big("Povolit poplach přes celou obrazovku", 8) { openFsSettings() }.style(P.ec, P.oec, R.drawable.i_bell)
        fsBtn.visibility = View.GONE
        unlockBtns.add(big("Odemknout telefon", 8) { unlock() }.style(P.sc, P.osc))
        big("Ukončit aplikaci", 12) { quit() }.style(Color.TRANSPARENT, P.e, R.drawable.i_off, 28, P.ol)
        return sv
    }

    private fun buildAlert(): LinearLayout {
        val a = vbox()
        a.setBackgroundColor(P.alert)
        a.gravity = Gravity.CENTER_HORIZONTAL
        a.setPadding(dp(16), sbar + dp(12), dp(16), dp(16))
        val t = tv("AUTO!", 76f, Color.WHITE)
        t.typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        t.gravity = Gravity.CENTER
        t.includeFontPadding = false
        alertTitle = t
        // pevná výška, aby se silnice při změně nadpisu neposunula
        a.addView(t, LinearLayout.LayoutParams(MW, dp(92)))
        alertSub = med("Vzadu se blíží vozidlo", 20f, Color.WHITE)
        alertSub.gravity = Gravity.CENTER
        a.addView(alertSub, lp(6))
        road = RoadView(this, P.alert)
        a.addView(road, LinearLayout.LayoutParams(MW, 0, 1f).also { it.topMargin = dp(14); it.bottomMargin = dp(14) })
        val m = MaxCol(this)
        carRow = LinearLayout(this)
        for (i in 0..2) {
            val b = vbox()
            b.setPadding(dp(4), dp(14), dp(4), dp(14))
            val l = med("", 14f, Color.WHITE)
            l.gravity = Gravity.CENTER
            val v = tv("–", 30f, Color.WHITE, true)
            v.gravity = Gravity.CENTER
            v.maxLines = 1
            v.setAutoSizeTextTypeUniformWithConfiguration(16, 34, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            b.addView(l, lp())
            b.addView(v, LinearLayout.LayoutParams(MW, dp(44)))
            carLabels.add(l)
            carVals.add(v)
            carBoxes.add(b)
            carRow.addView(b, LinearLayout.LayoutParams(0, WC, 1f).also { if (i > 0) it.leftMargin = dp(4) })
        }
        m.addView(carRow, lp())
        val u = MBtn(this).style(Color.argb(56, 255, 255, 255), Color.WHITE)
        u.text = "Odemknout telefon"
        u.visibility = View.GONE
        u.setOnClickListener { unlock() }
        unlockBtns.add(u)
        m.addView(u, LinearLayout.LayoutParams(MW, dp(56)).also { it.topMargin = dp(12) })
        a.addView(m, lp())
        a.setOnClickListener {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (km.isKeyguardLocked) unlock()
        }
        return a
    }

    private fun buildTacho(): ScrollView {
        val c = MaxCol(this)
        val sv = page(c)
        c.addView(head("Tacho", R.drawable.i_gear, "Nastavení") { showScreen(1) }, LinearLayout.LayoutParams(MW, dp(56)))
        val g = vbox()
        g.background = bg(P.c, 28)
        g.setPadding(dp(8), dp(12), dp(8), dp(14))
        speedView = SpeedView(this, P)
        g.addView(speedView, LinearLayout.LayoutParams(MW, dp((resources.configuration.screenHeightDp * 0.27).toInt().coerceIn(210, 360))))
        speedNote = med("", 14f, MUTED)
        speedNote.gravity = Gravity.CENTER
        g.addView(speedNote, lp(4))
        c.addView(g, lp(8))
        fun tile(ic: Int, n: String): Pair<LinearLayout, TextView> {
            val b = vbox()
            b.background = bg(P.c, 20)
            b.setPadding(dp(16), dp(12), dp(16), dp(12))
            val h = hbox()
            h.addView(icon(ic, MUTED), LinearLayout.LayoutParams(dp(20), dp(20)).also { it.rightMargin = dp(8) })
            h.addView(med(n, 14f, MUTED))
            b.addView(h)
            val v = tv("–", 28f, TXT, true)
            v.maxLines = 1
            v.setAutoSizeTextTypeUniformWithConfiguration(14, 28, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            b.addView(v, LinearLayout.LayoutParams(MW, dp(40)))
            return Pair(b, v)
        }
        val t = listOf(tile(R.drawable.i_list, "Vzdálenost"), tile(R.drawable.i_clock, "Čas jízdy"), tile(R.drawable.i_tacho, "Průměr"), tile(R.drawable.i_max, "Maximálka"),
            tile(R.drawable.i_up, "Výška"), tile(R.drawable.i_climb, "Nastoupáno"))
        kmTv = t[0].second; timeTv = t[1].second; avgTv = t[2].second; maxTv = t[3].second; altTv = t[4].second; upTv = t[5].second
        for (i in 0..2) {
            val r = LinearLayout(this)
            r.addView(t[2 * i].first, LinearLayout.LayoutParams(0, WC, 1f))
            r.addView(t[2 * i + 1].first, LinearLayout.LayoutParams(0, WC, 1f).also { it.leftMargin = dp(8) })
            c.addView(r, lp(8))
        }
        tripBtn = MBtn(this)
        tripBtn.setOnClickListener { onTripButton() }
        c.addView(tripBtn, LinearLayout.LayoutParams(MW, dp(64)).also { it.topMargin = dp(16) })
        return sv
    }

    private fun buildMap(): android.widget.FrameLayout {
        val m = android.widget.FrameLayout(this)
        // nahoře: pokyn a tlačítka vpravo
        val top = MaxCol(this)
        top.setPadding(dp(12), sbar + dp(8), dp(12), 0)
        navCard = hbox()
        navCard.setPadding(dp(18), dp(14), dp(18), dp(14))
        navCard.elevation = dp(4).toFloat()
        navIv = icon(R.drawable.i_right, Color.WHITE)
        navCard.addView(navIv, LinearLayout.LayoutParams(dp(52), dp(52)).also { it.rightMargin = dp(18) })
        navSpin = android.widget.ProgressBar(this)
        navSpin.indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        navSpin.visibility = View.GONE
        navCard.addView(navSpin, LinearLayout.LayoutParams(dp(44), dp(44)).also { it.rightMargin = dp(18) })
        val nt = vbox()
        navBig = tv("", 34f, Color.WHITE, true)
        navBig.includeFontPadding = false
        nt.addView(navBig)
        navSub = tv("", 17f, Color.WHITE)
        nt.addView(navSub, lp(2))
        navCard.addView(nt, LinearLayout.LayoutParams(0, WC, 1f))
        navCard.setOnClickListener { if (Nav.active && Nav.off) { reroute(); updateMap() } }
        top.addView(navCard, lp())
        m.addView(top, android.widget.FrameLayout.LayoutParams(MW, WC, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        // dole: tlačítko plánování, auto za tebou, panel
        val bot = vbox()
        val side = vbox()
        homeBtn = mapBtn(R.drawable.i_house, "Domů", P.opc) { goHome() }
        homeBtn.background = ripple(shape(P.pc, 16), P.opc)
        offMapBtn = mapBtn(R.drawable.i_down, "Offline mapy", TXT) { showOffline() }
        navVoiceBtn = mapBtn(R.drawable.i_vol, "Hlasové pokyny", TXT) {
            val on = !prefs.getBoolean("navVoice", true)
            prefs.edit().putBoolean("navVoice", on).apply()
            if (on) RadarService.instance?.speak("Hlasové pokyny zapnuty")
            updateMap()
        }
        mapCenter = mapBtn(R.drawable.i_loc, "Moje poloha", P.p) {
            setFollow(true)
            mapWeb?.evaluateJavascript("F()", null)
            updateMap()
        }
        navAllBtn = mapBtn(R.drawable.i_list, "Celá trasa", TXT) { mapWeb?.evaluateJavascript("OV(${navTopDp()})", null) }
        for (b in listOf(homeBtn, offMapBtn, navVoiceBtn, navAllBtn, mapCenter))
            side.addView(b, LinearLayout.LayoutParams(dp(48), dp(48)).also { it.topMargin = dp(10) })
        bot.addView(side, LinearLayout.LayoutParams(WC, WC).also { it.gravity = Gravity.END; it.rightMargin = dp(16) })
        fab = MBtn(this).style(P.pc, P.opc, R.drawable.i_plan, 18)
        fab.text = "Naplánovat"
        fab.elevation = dp(4).toFloat()
        fab.setPadding(dp(16), 0, dp(20), 0)
        fab.setOnClickListener { showPlanner() }
        bot.addView(fab, LinearLayout.LayoutParams(WC, dp(56)).also { it.gravity = Gravity.END; it.rightMargin = dp(16); it.topMargin = dp(12) })

        sheet = vbox()
        sheet.background = shape(P.bg, 28, 28, 0, 0)
        sheet.isClickable = true
        sheet.elevation = dp(6).toFloat()
        sheet.gravity = Gravity.CENTER_HORIZONTAL
        val inn = MaxCol(this)
        inn.setPadding(dp(16), dp(20), dp(16), dp(16))
        freeBox = hbox()
        val ft = vbox()
        mapTitle = med("Volná jízda", 22f, TXT)
        mapNote = tv("", 14f, MUTED)
        ft.addView(mapTitle)
        ft.addView(mapNote, lp(2))
        freeBox.addView(ft, LinearLayout.LayoutParams(0, WC, 1f).also { it.leftMargin = dp(4) })
        mapSpeedTv = tv("–", 32f, TXT, true)
        freeBox.addView(mapSpeedTv)
        freeBox.addView(med(" km/h", 14f, MUTED), LinearLayout.LayoutParams(WC, WC).also { it.topMargin = dp(10) })
        inn.addView(freeBox, lp())
        navBox = vbox()
        val sr = LinearLayout(this)
        for (n in listOf("km/h", "km zbývá", "do cíle", "m n. m.")) {
            val b = vbox()
            val v = tv("–", 26f, TXT, true)
            v.gravity = Gravity.CENTER
            v.maxLines = 1
            navStats.add(v)
            b.addView(v, lp())
            val l = tv(n, 14f, MUTED).also { it.gravity = Gravity.CENTER; it.maxLines = 1 }
            b.addView(l, lp())
            if (n == "do cíle") { etaLabel = l; etaBox = b }
            sr.addView(b, LinearLayout.LayoutParams(0, WC, 1f))
        }
        navBox.addView(sr, lp())
        etaBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        etaBar.max = 300
        navBox.addView(etaBar, lp(6))
        etaNote = tv("", 13f, MUTED)
        etaNote.gravity = Gravity.CENTER
        navBox.addView(etaNote, lp(4))
        cmpBox = vbox()
        navBox.addView(cmpBox, lp(8))
        cmpShown = ""
        navNote = tv("", 14f, MUTED)
        navNote.gravity = Gravity.CENTER
        navBox.addView(navNote, lp(8))
        simRow = hbox()
        fun chip(t: String, fn: () -> Unit): TextView {
            val b = tv(t, 14f, TXT, true)
            b.gravity = Gravity.CENTER
            b.setPadding(0, dp(12), 0, dp(12))
            b.setOnClickListener { fn(); updateMap() }
            return b
        }
        simChips.clear()
        for (k in listOf(15, 25, 50, 100)) {
            val b = chip(k.toString()) { NavSim.kmh = k.toDouble() }
            simChips.add(b)
            simRow.addView(b, LinearLayout.LayoutParams(0, WC, 1f).also { it.rightMargin = dp(8) })
        }
        simAway = chip("Sjet z trasy") { NavSim.leave() }
        simRow.addView(simAway, LinearLayout.LayoutParams(0, WC, 2f))
        navBox.addView(simRow, lp(8))
        simTest = chip("Přehrát testovací záznam") {
            if (RadarService.replaying) send("replayStop")
            else replayTest()
        }
        navBox.addView(simTest, lp(8))
        simReplay = chip("Přehrát radar ze schránky") { if (RadarService.replaying) send("replayStop") else replayClipboard() }
        navBox.addView(simReplay, lp(8))
        inn.addView(navBox, lp())
        val br = LinearLayout(this)
        mapTripBtn = MBtn(this)
        mapTripBtn.setOnClickListener { if (Home.guide) retryHome(true) else onTripButton() }
        planBtn = MBtn(this)
        planBtn.setOnClickListener { if (Home.guide) { Home.guide = false; updateMap(); mapWeb?.evaluateJavascript("F()", null) } else if (Nav.active) { Nav.stop(); updateMap() } else showRoutes() }
        br.addView(mapTripBtn, LinearLayout.LayoutParams(0, dp(56), 1f))
        br.addView(planBtn, LinearLayout.LayoutParams(0, dp(56), 1.15f).also { it.leftMargin = dp(8) })
        inn.addView(br, lp(16))
        sheet.addView(inn, lp())
        // mapa končí pod horním okrajem panelu, ať je vidět poloha i zdroj mapy
        sheet.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val w = mapWeb ?: return@addOnLayoutChangeListener
            val l = w.layoutParams as android.widget.FrameLayout.LayoutParams
            val b = maxOf(0, v.height - dp(28))
            if (l.bottomMargin != b) { l.bottomMargin = b; w.post { w.requestLayout() } }
        }
        bot.addView(sheet, LinearLayout.LayoutParams(MW, WC).also { it.topMargin = dp(44) })
        m.addView(bot, android.widget.FrameLayout.LayoutParams(MW, WC, Gravity.BOTTOM))
        return m
    }

    private fun buildTrips(): ScrollView {
        val c = MaxCol(this)
        val sv = page(c)
        c.addView(head("Jízdy", R.drawable.i_share, "Exportovat jízdy (CSV)") { shareTrips() }, LinearLayout.LayoutParams(MW, dp(56)))
        c.addView(banner(), lp(8))
        tripsBox = vbox()
        c.addView(tripsBox, lp())
        return sv
    }

    private fun choice(title: String, items: Array<String>, cur: () -> Int, set: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(items, cur()) { d, w -> d.dismiss(); set(w) }
            .setNegativeButton("Zavřít", null).show()
    }

    private fun pickRow(ic: Int, title: String, items: Array<String>, cur: () -> Int, set: (Int) -> Unit, right: View? = null): Row {
        lateinit var r: Row
        r = row(ic, title, items[cur()], right) { choice(title, items, cur) { set(it); r.sub.text = items[cur()] } }
        return r
    }

    private fun toneRow(ic: Int, label: String, key: String, def: Int, vol: () -> Float = { 1f }): Row {
        val names = Tones.names.toTypedArray()
        val cur = { prefs.getInt(key, def).coerceIn(0, names.size - 1) }
        val play = { send("test") { it.putExtra("tone", cur()); it.putExtra("vol", vol()) } }
        return pickRow(ic, label, names, cur, { prefs.edit().putInt(key, it).apply(); play() }, iconBtn(R.drawable.i_play, "Vyzkoušet zvuk $label", P.p) { play() })
    }

    private fun switchRow(ic: Int, title: String, sub: String, key: String, def: Boolean = true, after: () -> Unit = {}): Row {
        val s = MSwitch(this, P)
        s.on = prefs.getBoolean(key, def)
        val r = row(ic, title, sub, s) {}
        fun say() { r.box.contentDescription = title + ", " + if (s.on) "zapnuto" else "vypnuto" }
        say()
        r.box.setOnClickListener {
            s.on = !s.on
            prefs.edit().putBoolean(key, s.on).apply()
            say()
            after()
        }
        return r
    }

    private fun buildSettings(): ScrollView {
        val c = MaxCol(this)
        val sv = page(c)
        c.addView(subHeader("Nastavení") { showScreen(0) }, LinearLayout.LayoutParams(MW, dp(56)))
        val holdVals = intArrayOf(5, 10, 20, 30)
        c.addView(section("Poplach"))
        c.addView(group(
            toneRow(R.drawable.i_bell, "Auto za tebou", "tone", 0),
            switchRow(R.drawable.i_bell, "Hlasitost podle rychlosti", "Pomalu tišeji, od 25 km/h naplno", "speedVol", false),
            pickRow(R.drawable.i_rep, "Opakování zvuku", arrayOf("Jen první auto", "Jen nové auto", "Průběžně"), { prefs.getInt("repeatMode", 1).coerceIn(0, 2) }, { prefs.edit().putInt("repeatMode", it).apply() }),
            pickRow(R.drawable.i_clock, "Obrazovka Projelo", arrayOf("1 s", "1,5 s", "2 s"), { listOf(1000, 1500, 2000).indexOf(prefs.getInt("calmMs", 1500)).let { if (it < 0) 1 else it } }, { prefs.edit().putInt("calmMs", listOf(1000, 1500, 2000)[it]).apply() }),
            pickRow(R.drawable.i_clock, "Pauza před novým zvukem", Array(4) { "${holdVals[it]} s" }, { holdVals.indexOf(prefs.getInt("holdSec", 10)).let { if (it < 0) 1 else it } }, { prefs.edit().putInt("holdSec", holdVals[it]).apply() }),
            toneRow(R.drawable.i_link, "Připojení radaru", "toneConnect", 5),
            toneRow(R.drawable.i_x, "Odpojení radaru", "toneDisconnect", 6),
            switchRow(R.drawable.i_bell, "Tón po projetí", "Když auto zmizí z radaru. Neznamená volno.", "clearTone", false),
            toneRow(R.drawable.i_bell, "Zvuk po projetí", "clearToneKind", 17) { prefs.getInt("clearVol", 50) / 100f },
            pickRow(R.drawable.i_bell, "Hlasitost po projetí", arrayOf("25 %", "50 %", "75 %", "100 %"), { (prefs.getInt("clearVol", 50) / 25 - 1).coerceIn(0, 3) }, {
                prefs.edit().putInt("clearVol", (it + 1) * 25).apply()
                send("test") { i -> i.putExtra("tone", prefs.getInt("clearToneKind", 17)); i.putExtra("vol", (it + 1) / 4f) }
            }),
            row(R.drawable.i_bell, "Poplach přes celou obrazovku", "Oprávnění v systému") { openFsSettings() }
        ), lp())
        c.addView(section("Jízda"))
        c.addView(group(
            switchRow(R.drawable.i_loc, "Trasa na pozadí", "Počítá i při zhasnutém displeji", "tripBg") { RadarService.instance?.updateGps() },
            switchRow(R.drawable.i_pause, "Automatická pauza", "Zastaví čas, když stojíš", "autoPause"),
            switchRow(R.drawable.i_sun, "Rozsvítit mapu před odbočkou", "Navigace na zamčené obrazovce", "navWake", false),
            switchRow(R.drawable.i_clock, "Porovnání s plánem", "Zkušební, čísla nemusí sedět", "planCmp"),
            pickRow(R.drawable.i_home, "Po spuštění zobrazit", arrayOf("Radar", "Tacho"), { prefs.getInt("startView", 0).coerceIn(0, 1) }, { prefs.edit().putInt("startView", it).apply() })
        ), lp())
        c.addView(section("Domov"))
        val hb = vbox()
        fun fillHome() {
            hb.removeAllViews()
            val set = Home.pos != null
            val rs = arrayListOf(
                row(R.drawable.i_house, "Domov", if (set) "Nastaveno, klepnutím změníš" else "Nenastaveno, klepnutím nastavíš") { showHomeSetup() },
                pickRow(R.drawable.i_plan, "Trasa domů", Home.PROF_NAMES.toTypedArray(), { Home.prof }, { Home.saveProf(prefs, it) }))
            if (set) rs.add(row(R.drawable.i_trash, "Smazat domov", "") {
                AlertDialog.Builder(this).setTitle("Smazat domov?").setMessage("Poloha domova se z telefonu smaže.")
                    .setPositiveButton("Smazat") { _, _ -> Home.clear(prefs); fillHome(); updateMap() }
                    .setNegativeButton("Zrušit", null).show()
            })
            hb.addView(group(*rs.toTypedArray()), lp())
        }
        homeRows = { fillHome() }
        fillHome()
        c.addView(hb, lp())
        c.addView(section("Zobrazení a mapa"))
        c.addView(group(
            pickRow(R.drawable.i_sun, "Vzhled", arrayOf("Tmavý", "Světlý", "Podle telefonu"), { prefs.getInt("look", 0).coerceIn(0, 2) }, {
                prefs.edit().putInt("look", it).apply()
                if (wantDark() != P.dark) recreate()
            }),
            row(R.drawable.i_down, "Offline mapy", "Stažené oblasti") { showOffline() }
        ), lp())
        c.addView(section("Radar"))
        val nameRow = row(R.drawable.i_radar, "Název radaru", Radars.ownName(prefs).ifEmpty { "Magene L508" }) { editRadarName() }
        radarRowTv = nameRow.sub
        c.addView(group(
            nameRow,
            row(R.drawable.i_link, "Hledat radar", "") { if (ensurePermissions()) { send("scan"); setMode(0); showScreen(0) } },
            row(R.drawable.i_rep, "Spustit radar znovu", "") { send("restart"); setMode(0); showScreen(0) },
            row(R.drawable.i_light, "Načíst režimy z radaru", "") {
                if (RadarService.lightMode >= 0) { setMode(0); showScreen(0); RadarService.instance?.requestModes() }
                else android.widget.Toast.makeText(this, "Nejdřív připoj radar", android.widget.Toast.LENGTH_SHORT).show()
            }
        ), lp())
        c.addView(section("Aplikace"))
        val upd = row(R.drawable.i_down, "Aktualizace", "Kontroluji…") { if (updateInfo != null) doUpdate() }
        updRowTv = upd.sub
        val log = row(R.drawable.i_doc, "Záznam z radaru", "0 řádků") { showScreen(2) }
        logCountTv = log.sub
        val auto = switchRow(R.drawable.i_rep, "Aktualizovat automaticky",
            if (Build.VERSION.SDK_INT >= 31) "Nainstaluje se, když appku opustíš" else "Stáhne se sama, instalaci potvrdíš", "autoUpd") {
            if (prefs.getBoolean("autoUpd", true)) { updateChecked = false; checkUpdate() }
        }
        c.addView(group(upd, auto, log, row(R.drawable.i_copy, "Kopírovat záznam", "") { copyLog() }), lp())
        c.addView(tv(versionText(), 14f, MUTED).also { it.gravity = Gravity.CENTER }, lp(20))
        return sv
    }

    private fun buildLog(): ScrollView {
        val c = MaxCol(this)
        val sv = page(c)
        c.addView(subHeader("Záznam z radaru") { showScreen(1) }, LinearLayout.LayoutParams(MW, dp(56)))
        c.addView(tv("Čistí se při každém novém připojení. Pošli ho po jízdě, ať ho můžu rozebrat.", 14f, MUTED), lp(8))
        val cp = MBtn(this).style(P.p, P.op, R.drawable.i_copy)
        cp.text = "Kopírovat záznam"
        cp.setOnClickListener { copyLog() }
        c.addView(cp, LinearLayout.LayoutParams(MW, dp(56)).also { it.topMargin = dp(12) })
        val rp = MBtn(this).style(P.p, P.op, R.drawable.i_rep)
        rp.text = "Přehrát záznam ze schránky"
        rp.setOnClickListener {
            if (RadarService.replaying) { send("replayStop"); rp.text = "Přehrát záznam ze schránky" }
            else {
                replayClipboard()
                rp.postDelayed({ if (RadarService.replaying) { setMode(0); showScreen(0) } }, 300)
            }
        }
        rp.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { rp.text = if (RadarService.replaying) "Zastavit přehrávání" else "Přehrát záznam ze schránky" }
            override fun onViewDetachedFromWindow(v: View) {}
        })
        val rt = MBtn(this).style(P.sc, P.osc, R.drawable.i_rep)
        rt.text = "Přehrát testovací záznam"
        rt.setOnClickListener {
            replayTest()
            rt.postDelayed({ if (RadarService.replaying) { setMode(0); showScreen(0) } }, 300)
        }
        c.addView(rt, LinearLayout.LayoutParams(MW, dp(56)).also { it.topMargin = dp(8) })
        c.addView(rp, LinearLayout.LayoutParams(MW, dp(56)).also { it.topMargin = dp(8) })
        logTv = tv("", 11f, MUTED)
        logTv.typeface = Typeface.MONOSPACE
        logTv.setTextIsSelectable(true)
        logTv.setPadding(dp(16), dp(14), dp(16), dp(14))
        logTv.background = bg(P.c, 20)
        c.addView(logTv, lp(12))
        return sv
    }

    private fun buildNav(): LinearLayout {
        val n = LinearLayout(this)
        n.gravity = Gravity.CENTER_HORIZONTAL
        n.setPadding(0, dp(10), 0, dp(10))
        for ((m, ic, t) in listOf(Triple(0, R.drawable.i_radar, "Radar"), Triple(1, R.drawable.i_tacho, "Tacho"), Triple(3, R.drawable.i_map, "Mapa"), Triple(2, R.drawable.i_list, "Jízdy"))) {
            val b = vbox()
            b.gravity = Gravity.CENTER_HORIZONTAL
            val pill = android.widget.FrameLayout(this)
            val iv = icon(ic, MUTED)
            pill.addView(iv, android.widget.FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            b.addView(pill, LinearLayout.LayoutParams(dp(64), dp(32)))
            val tx = tv(t, 13f, MUTED)
            tx.gravity = Gravity.CENTER
            b.addView(tx, lp(3))
            b.setOnClickListener { setMode(m) }
            n.addView(b, LinearLayout.LayoutParams(0, WC, 1f))
            tabs.add(Tab(m, b, pill, iv, tx))
        }
        return n
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("radar", Context.MODE_PRIVATE)
        P = Pal(wantDark())
        setTheme(if (P.dark) R.style.RadarDark else R.style.RadarLight)
        super.onCreate(savedInstanceState)
        Trip.dir = filesDir
        OfflineMaps.dir = java.io.File(filesDir, "offline")
        Nav.load()
        Home.load(prefs)
        Trip.load(prefs)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        applyLockMode(intent)
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        sbar = if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
        mode = savedInstanceState?.getInt("mode") ?: prefs.getInt("startView", 0)
        if (navOpen) mode = 3
        if ((mode == 1 || mode == 3) && !hasLocPerm()) mode = 0

        radarSv = buildRadar()
        tachoSv = buildTacho()
        tripsSv = buildTrips()
        mapPage = buildMap()
        alertPage = buildAlert()
        alertPage.visibility = View.GONE
        alertShown = false
        navBar = buildNav()
        settingsSv = buildSettings()
        logSv = buildLog()
        val content = android.widget.FrameLayout(this)
        for (v in listOf(radarSv, tachoSv, tripsSv, mapPage, alertPage)) content.addView(v, android.widget.FrameLayout.LayoutParams(MW, MW))
        strip = LaneStrip(this, P.alert)
        strip.visibility = View.GONE
        strip.elevation = dp(8).toFloat()
        content.addView(strip, android.widget.FrameLayout.LayoutParams(dp(64), MW, Gravity.START).also { it.leftMargin = dp(8) })
        shell = vbox()
        shell.addView(content, LinearLayout.LayoutParams(MW, 0, 1f))
        shell.addView(navBar, LinearLayout.LayoutParams(MW, WC))
        frame = android.widget.FrameLayout(this)
        frame.setBackgroundColor(BG)
        frame.addView(shell)
        frame.addView(settingsSv)
        frame.addView(logSv)
        setContentView(frame)
        heroSize()
        showScreen(savedInstanceState?.getInt("screen") ?: 0)
        refresh()

        if (missingPermissions().isEmpty()) {
            send("auto")
        } else {
            requestPermissions(missingPermissions().toTypedArray(), 1)
        }
    }

    private fun updSay(s: String) { statusTv.text = s; updRowTv.text = s }

    private fun doUpdate() {
        val info = updateInfo ?: return
        updReady = false
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            updSay("Povol instalaci z této aplikace a klepni znovu")
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:$packageName")))
            return
        }
        updSay("Stahuji aktualizaci…")
        Updater.download(applicationContext, info) { err ->
            if (err != null) updSay("Aktualizace selhala: $err")
            else Updater.install(applicationContext, info.build, false) { updSay(it) }
        }
    }

    /** Smí se nainstalovat sama bez potvrzení. */
    private fun silentUpdate(build: Int): Boolean =
        Build.VERSION.SDK_INT >= 31 && packageManager.canRequestPackageInstalls() && prefs.getBoolean("autoUpd", true) && prefs.getInt("updManual", 0) != build

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (requestCode >= 0) awaitingResult = true
        super.startActivityForResult(intent, requestCode, options)
    }

    private fun refresh() {
        val conn = isConnected(statusStr)
        val warn = statusStr.startsWith("Radar odpojen")
        fun vis(v: View, on: Boolean) { v.visibility = if (on) View.VISIBLE else View.GONE }
        val known = Radars.mac(prefs).isNotEmpty()
        val btOff = !conn && !btOn()
        vis(foundBox, !conn)
        vis(btBtn, btOff)
        vis(btHint, btOff)
        vis(scanBtn, !conn && !btOff)
        vis(reconnBtn, !conn && !btOff && known)
        vis(lastRadarTv, !conn && !btOff && known)
        vis(radarGroup, conn)
        vis(statusTv, !conn || statusStr != "Radar běží")
        scanBtn.text = if (statusStr.startsWith("Hledám")) "Hledám radar…" else if (known) "Hledat jiný radar" else "Hledat radar"
        if (known) {
            lastRadarTv.text = "Naposledy připojený radar: " + Radars.line(prefs)
            reconnBtn.text = if (statusStr.startsWith("Připojuji")) "Připojuji…" else "Připojit " + Radars.shortName(prefs)
            scanBtn.style(P.sc, P.osc, R.drawable.i_radar)
        } else scanBtn.style(P.p, P.op, R.drawable.i_radar)
        nameTv.text = Radars.line(prefs)
        linkTv.text = if (noData) "Bez dat" else if (Radars.diff) "Jiný radar, není „" + Radars.custom(prefs) + "“" else "Připojeno"
        linkTv.setTextColor(if (noData || Radars.diff) P.o else P.g)
        if (alertOn && screen != 0) showScreen(0)
        if (alertOn) modeDlg?.dismiss()
        val lost = conn && noData
        val cont = if (lost) P.oc else if (conn) P.gc else if (warn) P.ec else P.c
        val fg = if (lost) P.ooc else if (conn) P.ogc else if (warn) P.oec else P.t
        heroCard.background = bg(cont, 28)
        heroView.set(if (lost) P.o else if (conn) P.g else if (warn) P.e else P.s, cont, conn && !lost)
        bigTv.text = if (lost) "Bez spojení" else if (conn) "OK" else "Nehlídá"
        bigTv.textSize = if (lost) 42f else 56f
        subTv.text = if (lost) "Radar nehlídá, zkouším obnovit" else if (conn) "Za tebou nic nejede" else if (warn) "Radar se odpojil" else "Radar není připojen"
        bigTv.setTextColor(fg)
        subTv.setTextColor(fg)
        updateCars()
        updateModeCard()
        showUpdReady()
        applyMode()
    }

    private fun updateStrip() {
        if (!::strip.isInitialized) return
        val n = RadarService.carCount
        if (n > 0) strip.set(n, RadarService.carDist, RadarService.carDists)
        val show = alertOn && !RadarService.ending && !fullAlert()
        strip.visibility = if (show) View.VISIBLE else View.GONE
        val left = if (show && mode == 1) dp(72) else 0
        if (tachoSv.paddingLeft != left) tachoSv.setPadding(left, sbar, 0, 0)
        if (!show) return
        val top = if (mode == 3 && navCard.visibility == View.VISIBLE && navCard.bottom > 0) navCard.bottom else sbar
        val bottom = if (mode == 3) sheet.height else 0
        val l = strip.layoutParams as android.widget.FrameLayout.LayoutParams
        if (l.topMargin != top + dp(16) || l.bottomMargin != bottom + dp(12)) {
            l.topMargin = top + dp(16)
            l.bottomMargin = bottom + dp(12)
            strip.layoutParams = l
        }
    }

    /** Posune závěr výstrahy do času t; zpátky do červené rychle. */
    private fun endTo(t: Float) {
        endAnim?.cancel()
        if (!alertShown && t == 0f) { endT = 0f; paintAlert(); return }
        if (endT == t) return
        endAnim = android.animation.ValueAnimator.ofFloat(endT, t).also {
            it.duration = if (t > endT) ((t - endT) * 1000).toLong() else 250L
            it.interpolator = android.view.animation.LinearInterpolator()
            it.addUpdateListener { x -> endT = x.animatedValue as Float; paintAlert() }
            it.start()
        }
    }

    private fun paintAlert() {
        val g = if (endNear) ramp(endT, 0.15f, 0.75f) else 0f
        val ev = android.animation.ArgbEvaluator()
        val color = ev.evaluate(g, P.alert, 0xFF1B5E20.toInt()) as Int
        alertPage.setBackgroundColor(color)
        road.red = color
        road.end(endT, endNear)
        val text = 1 - ramp(endT, 0f, 0.35f)
        alertTitle.alpha = if (endNear) text else 1f
        alertSub.alpha = alertTitle.alpha
        carRow.alpha = text
        if (black == null && alertOn && screen == 0 && fullAlert()) {
            val nav = ev.evaluate(g, P.alertNav, 0xFF123F15.toInt()) as Int
            window.navigationBarColor = nav
            navBar.setBackgroundColor(nav)
        }
    }

    private fun updateCars() {
        val n = RadarService.carCount
        if (n > 0) {
            leaving = false
            alertSub.text = if (n > 1) "Vzadu se blíží vozidla" else "Vzadu se blíží vozidlo"
            endTo(0f)
            road.dist(RadarService.carDists)
        } else if (alertOn && !leaving) {
            leaving = true
            endNear = RadarService.passedNear
            endTo(0.95f)
        }
        updateStrip()
        val show = alertOn && n > 0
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
            carLabels[1].text = "Nejbližší"
            carVals[1].text = RadarService.carDists.firstOrNull()?.let { "$it m" } ?: "–"
            carLabels[2].text = "Nejbližší jede"
            carVals[2].text = sp
            carBoxes[2].visibility = View.VISIBLE
        }
        val w = Color.argb(44, 255, 255, 255)
        carBoxes[0].background = shape(w, 24, 6, 6, 24)
        carBoxes[1].background = shape(w, 6)
        carBoxes[2].background = shape(w, 6, 24, 24, 6)
    }

    override fun onCars() {
        updateCars()
        updateMap()
    }

    override fun onFound(list: List<Pair<String, String>>) {
        foundBox.removeAllViews()
        if (list.isNotEmpty()) {
            val rows = list.map { p -> row(R.drawable.i_radar, p.second, "Klepnutím připojíš") { send("connect") { it.putExtra("mac", p.first) } } }
            foundBox.addView(group(*rows.toTypedArray()), lp())
        }
        refresh()
    }

    override fun onLight(m: Int) {
        updateModeCard()
    }

    private fun updateModeCard() {
        val busy = RadarService.modeBusy
        val st = RadarService.modeSteps
        lightTv.text = "Režim světla"
        modeSubTv.text = when {
            busy.isNotEmpty() && st > 0 -> busy + ", krok " + RadarService.modeStep + " z " + st
            busy.isNotEmpty() -> busy
            !modeConnected() -> "–"
            else -> RadarService.lightName(RadarService.lightMode)
        }
        if (busy.isNotEmpty() || !modeConnected()) modeDlg?.dismiss()
        updateBrakeRow()
    }

    private fun updateBrakeRow() {
        val m = RadarService.lightMode
        val mask = RadarService.brakeMask
        brakeChip.visibility = if (modeConnected() && m <= 6 && mask >= 0) View.VISIBLE else View.GONE
        if (brakeChip.visibility == View.GONE) return
        val saving = RadarService.brakeBusy
        val free = !saving && RadarService.modeBusy.isEmpty()
        val on = (mask shr m) and 1 == 1
        brakeChip.text = if (saving) "Ukládám…" else if (on) "Brzda ✓" else "Brzda"
        brakeChip.setTextColor(if (on && !saving) P.opc else MUTED)
        brakeChip.background = if (on && !saving) ripple(bg(P.pc, 20), TXT) else ripple(bg(Color.TRANSPARENT, 20, P.ol), TXT)
        brakeChip.isEnabled = free
        brakeChip.alpha = if (free) 1f else 0.5f
        brakeChip.contentDescription = "Brzdové světlo, " + if (on) "zapnuto" else "vypnuto"
    }

    private fun onBrakeChip() {
        val m = RadarService.lightMode
        val mask = RadarService.brakeMask
        if (!modeConnected() || m > 6 || mask < 0) return
        RadarService.instance?.setBrake(mask xor (1 shl m))
        updateBrakeRow()
    }

    private fun onModeCard() {
        if (!modeConnected() || RadarService.modeBusy.isNotEmpty()) return
        val svc = RadarService.instance ?: return
        if (!svc.modesKnown()) {
            svc.requestModes()
            android.widget.Toast.makeText(this, "Načítám režimy z radaru, zkus to za chvíli", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val l = RadarService.modeList.toList()
        modeDlg = AlertDialog.Builder(this).setTitle("Režim světla")
            .setSingleChoiceItems(l.map { RadarService.lightName(it) }.toTypedArray(), l.indexOf(RadarService.lightMode)) { d, w ->
                d.dismiss()
                if (l[w] != RadarService.lightMode) RadarService.instance?.selectMode(l[w])
                updateModeCard()
            }
            .setNegativeButton("Zavřít", null)
            .setOnDismissListener { modeDlg = null }
            .show()
    }

    override fun onBattery(p: Int) {
        batteryTv.text = if (p < 0) "–" else "$p %"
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





    private fun currentBuild(): Long =
        try { buildCode(packageManager.getPackageInfo(packageName, 0)) } catch (e: Exception) { 0L }

    private fun showUpdReady() {
        val info = updateInfo ?: return
        if (!updReady || !::updRowTv.isInitialized) return
        // s připojeným radarem se sama neinstaluje
        val how = if (!silentUpdate(info.build)) "Klepni pro instalaci"
            else if (Updater.idle()) "Nainstaluje se po opuštění appky"
            else "Klepni pro instalaci, nebo se nainstaluje po ukončení appky"
        updRowTv.text = "Máš ${currentBuild()}, staženo ${info.build}\n$how"
    }

    private fun checkUpdate() {
        if (updateChecked) return
        updateChecked = true
        Updater.check { info ->
            if (info != null && info.build > currentBuild()) {
                updateInfo = info
                updateBtn.text = "Aktualizovat na build ${info.build}"
                updateBtn.visibility = View.VISIBLE
                updRowTv.text = "Máš ${currentBuild()}, k dispozici ${info.build}"
                if (prefs.getBoolean("autoUpd", true)) Updater.download(applicationContext, info) { err ->
                    if (err == null) {
                        updateBtn.text = "Nainstalovat build ${info.build}"
                        updReady = true
                        showUpdReady()
                    }
                }
            } else {
                if (info != null) Updater.cleanup(this)
                updRowTv.text = "Máš nejnovější"
            }
        }
    }


    private fun isConnected(s: String): Boolean =
        s == "Radar běží" || s == "Spouštím radar…" || s == "Z radaru nechodí data" || s.startsWith("Připojeno")



    private var shownFromAlert = false       // otevřeno nad zámkem kvůli autu nebo odbočce
    private var navOpen = false              // nad zámkem svítí mapa
    private var navOpenAt = 0L
    private var shield: View? = null

    private fun applyLockMode(i: Intent?) {
        val fromAlert = i?.getBooleanExtra("from_alert", false) ?: false
        if (fromAlert) shownFromAlert = true
        if (i?.getBooleanExtra("from_nav", false) == true) navOpen = true
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(fromAlert)
            setTurnScreenOn(fromAlert)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyLockMode(intent)
        if (navOpen) showNavMap()
        else if (shownFromAlert && started) { alertOn = RadarService.alert; refresh() }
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
            if (hasLocPerm()) setMode(if (pendingMode > 0) pendingMode else 1) else android.widget.Toast.makeText(this, "Tacho a mapa potřebují polohu", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (code == 4) {
            if (hasLocPerm()) { homeOpen = true; applyMode(); homeGps?.invoke() }
            else { homeGps = null; toast("Bez povolení polohy najdi domov na mapě nebo přes adresu.") }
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
        NavSim.onTick = { updateMap() }
        Updater.foreground = true
        Updater.cancel()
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
        for (b in unlockBtns) b.visibility = if (km.isKeyguardLocked) View.VISIBLE else View.GONE
        if (navOpen) showNavMap()
    }

    override fun onStop() {
        NavSim.onTick = null
        Updater.foreground = false
        val up = updateInfo
        // ne při otevřeném okně (rozdělaná trasa, stahování map) ani při výběru souboru
        if (up != null && !isChangingConfigurations && !awaitingResult && silentUpdate(up.build) && Updater.file(this, up.build).exists() &&
            windows.none { it.get()?.isShowing == true }) Updater.schedule(this, up.build)
        if (RadarService.ui === this) RadarService.ui = null
        started = false
        // displej zhasl, po rozsvícení má být vidět zámek; krátké zastavení hned po otevření dělá samo rozsvícení
        if (black != null || (navOpen && android.os.SystemClock.elapsedRealtime() - navOpenAt > 3000 &&
            !(getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive)) closeFromAlert()
        tickHandler.removeCallbacks(tick)
        RadarService.displayWanted = false
        RadarService.instance?.updateGps()
        try { unregisterReceiver(btReceiver) } catch (e: Exception) {}
        if (mapReady && !Trip.lat.isNaN()) mapWeb?.evaluateJavascript("map.getZoom()") { r ->
            r.toFloatOrNull()?.let { prefs.edit().putFloat("lastZoom", it).apply() }
        }
        mapWeb?.onPause()
        super.onStop()
    }

    override fun onDestroy() {
        tickHandler.removeCallbacks(blackTick)
        modeDlg?.dismiss()
        mapWeb?.destroy()
        mapWeb = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(o: Bundle) {
        super.onSaveInstanceState(o)
        o.putInt("screen", screen)
        o.putInt("mode", mode)
    }

    override fun onConfigurationChanged(n: android.content.res.Configuration) {
        super.onConfigurationChanged(n)
        if (wantDark() != P.dark) recreate() else heroSize()
    }

    override fun onStatus(s: String) {
        // výpadek radaru nesmí zůstat schovaný pod černou
        if (black != null && !s.startsWith("Radar běží")) closeFromAlert()
        statusStr = s
        statusTv.text = s
        refresh()
    }

    override fun onAlert(a: Boolean) {
        val locked = (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        if (!a && shownFromAlert && locked && started) {
            if (RadarService.mapLit) showNavMap() else darken()
            return
        }
        if (a && black != null) lighten()
        alertOn = a
        refresh()
        if (!a && shownFromAlert) closeFromAlert()
    }

    private fun locked() = (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked

    override fun onNavGlance() {
        if (shownFromAlert && started && locked()) showNavMap()
    }

    /** Mapa s pokynem nad zámkem. Auto za zády má přednost, mapa pak zůstane pod výstrahou. */
    private fun showNavMap() {
        if (!navOpen || navOpenAt == 0L) navOpenAt = android.os.SystemClock.elapsedRealtime()
        navOpen = true
        alertOn = RadarService.alert
        if (black != null && !alertOn) {
            // zelené „Projelo“ pod černou už nemá probliknout
            alertPage.animate().cancel()
            alertPage.visibility = View.GONE
            alertShown = false
        }
        lighten()
        mode = 3
        if (screen != 0) showScreen(0)
        refresh()
        (getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(15)
        if (shield == null) {
            // přes zámek se aplikace nesmí ovládat, dotyk nabídne odemčení
            val v = View(this)
            v.setOnClickListener { unlock() }
            (window.decorView as android.view.ViewGroup).addView(v, android.widget.FrameLayout.LayoutParams(MW, MW))
            shield = v
        }
    }

    private fun endNavMap() {
        navOpen = false
        navOpenAt = 0L
        shield?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        shield = null
    }

    private fun navTick() {
        if (!navOpen || black != null) return
        if (!locked()) { endNavMap(); closeFromAlert(); refresh() }
        else if (!alertOn && !RadarService.mapLit) darken()
    }

    private var black: View? = null
    private val blackTick = object : Runnable {
        override fun run() {
            if (black == null) return
            // odemčení otiskem: pod černou už má být normální aplikace
            if (!(getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked) {
                lighten()
                alertOn = RadarService.alert
                closeFromAlert()
                refresh()
            } else tickHandler.postDelayed(this, 300)
        }
    }

    /** Nad zámkem se po výstraze setmí do černé a displej vypne systém; dotyk ukáže zámek. */
    @Suppress("DEPRECATION")
    private fun darken() {
        if (black != null) return
        endNavMap()
        val v = View(this)
        v.setBackgroundColor(Color.BLACK)
        v.alpha = 0f
        v.isClickable = true
        v.setOnTouchListener { _, e -> if (e.action == android.view.MotionEvent.ACTION_DOWN) closeFromAlert(); true }
        black = v
        (window.decorView as android.view.ViewGroup).addView(v, android.widget.FrameLayout.LayoutParams(MW, MW))
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 27) setTurnScreenOn(false)
        v.animate().alpha(1f).setDuration(600).withEndAction {
            if (black === v) {
                window.navigationBarColor = Color.BLACK
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_FULLSCREEN
                window.attributes = window.attributes.also { it.screenBrightness = 0f }
            }
        }.start()
        tickHandler.postDelayed(blackTick, 300)
    }

    /** Přijelo další auto nebo se telefon odemkl: černá pryč, jas zpátky. */
    private fun lighten() {
        val v = black ?: return
        black = null
        tickHandler.removeCallbacks(blackTick)
        window.attributes = window.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        v.animate().cancel()
        v.animate().alpha(0f).setDuration(250).withEndAction { (v.parent as? android.view.ViewGroup)?.removeView(v) }.start()
        applyBars()
    }

    private fun closeFromAlert() {
        if (shownFromAlert) {
            shownFromAlert = false
            val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(false)
                setTurnScreenOn(false)
            }
            if (km.isKeyguardLocked) finish()
        }
    }


    override fun onGps() {
        updateSpeed()
        if (!Trip.lat.isNaN()) homeGps?.invoke()
    }



    override fun onPackets(count: Int, last: String) {}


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

    override fun onBrake(msg: String) {
        updateModeCard()
        if (msg.isNotEmpty()) toast(msg)
    }

    private fun modeConnected(): Boolean = RadarService.lightMode >= 0 && isConnected(statusStr)





    override fun onLink(noData: Boolean) {
        this.noData = noData
        refresh()
    }


    override fun onLog(lines: List<String>) {
        logTv.text = lines.joinToString("\n")
    }
}
