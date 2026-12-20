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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("radar", Context.MODE_PRIVATE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyLockMode(intent)

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(28), dp(20), dp(20))

        // hlavička
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val hc = LinearLayout(this)
        hc.orientation = LinearLayout.VERTICAL
        titleTv = tv("Radar", 26f, TXT, true)
        hc.addView(titleTv)
        statusTv = tv("Nepřipojeno", 13f, MUTED)
        mutedTvs.add(statusTv)
        hc.addView(statusTv)
        head.addView(hc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        chipTv = tv("Nepřipojeno", 13f, MUTED, true)
        chipTv.setPadding(dp(14), dp(8), dp(14), dp(8))
        head.addView(chipTv)
        root.addView(head, lp())

        // střed
        val hero = LinearLayout(this)
        hero.orientation = LinearLayout.VERTICAL
        hero.gravity = Gravity.CENTER
        heroView = RadarView(this)
        hero.addView(heroView, LinearLayout.LayoutParams(dp(230), dp(230)))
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
        fsBtn.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    android.net.Uri.parse("package:$packageName")))
            }
        }
        root.addView(fsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(8) })

        // nalezená zařízení
        foundBox = LinearLayout(this)
        foundBox.orientation = LinearLayout.VERTICAL
        root.addView(foundBox, lp(8))

        // statistiky
        val stats = LinearLayout(this)
        stats.orientation = LinearLayout.HORIZONTAL
        val c1 = card()
        c1.orientation = LinearLayout.VERTICAL
        val l1 = tv("Spojení", 12f, MUTED)
        mutedTvs.add(l1)
        c1.addView(l1)
        packetsTv = tv("–", 22f, TXT, true)
        c1.addView(packetsTv)
        val c2 = card()
        c2.orientation = LinearLayout.VERTICAL
        val l2 = tv("Baterie radaru", 12f, MUTED)
        mutedTvs.add(l2)
        c2.addView(l2)
        batteryTv = tv("–", 22f, TXT, true)
        c2.addView(batteryTv)
        lastTv = tv("–", 11f, MUTED)
        lastTv.typeface = Typeface.MONOSPACE
        mutedTvs.add(lastTv)
        stats.addView(c2, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { it.rightMargin = dp(6) })
        stats.addView(c1, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = dp(6) })
        root.addView(stats, lp(12))

        // režim světla
        val lc = card()
        lc.orientation = LinearLayout.VERTICAL
        val ll = tv("Režim světla na radaru", 12f, MUTED)
        mutedTvs.add(ll)
        lc.addView(ll)
        lightTv = tv("–", 20f, TXT, true)
        lc.addView(lightTv)
        root.addView(lc, lp(12))

        // ukončení
        val quit = btn("Ukončit aplikaci") {
            send("quit")
            finishAndRemoveTask()
        }
        outlineBtns.remove(quit)
        quit.setTextColor(Color.rgb(255, 143, 126))
        quit.background = bg(Color.TRANSPARENT, 14, Color.rgb(255, 143, 126))
        root.addView(quit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(12) })

        // tlačítka
        val r1 = LinearLayout(this)
        r1.orientation = LinearLayout.HORIZONTAL
        r1.addView(btn("Hledat radar") { if (ensurePermissions()) send("scan") },
            LinearLayout.LayoutParams(0, dp(52), 1f).also { it.rightMargin = dp(6) })
        r1.addView(btn("Odpojit") { send("disconnect") },
            LinearLayout.LayoutParams(0, dp(52), 1f).also { it.leftMargin = dp(6) })
        root.addView(r1, lp(12))
        val r2 = LinearLayout(this)
        r2.orientation = LinearLayout.HORIZONTAL
        r2.addView(btn("Spustit znovu") { send("restart") },
            LinearLayout.LayoutParams(0, dp(52), 1f).also { it.rightMargin = dp(6) })
        r2.addView(btn("Kopírovat záznam") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("log", RadarService.logLines.joinToString("\n")))
            statusTv.text = "Záznam zkopírován"
        }, LinearLayout.LayoutParams(0, dp(52), 1f).also { it.leftMargin = dp(6) })
        root.addView(r2, lp(8))

        // zvuky
        val sh = tv("ZVUKY", 12f, MUTED, true)
        mutedTvs.add(sh)
        root.addView(sh, lp(20))
        root.addView(toneRow("AUTO ZA TEBOU", "tone", 0), lp(8))
        root.addView(toneRow("PŘIPOJENÍ RADARU", "toneConnect", 5), lp(8))
        root.addView(toneRow("ODPOJENÍ RADARU", "toneDisconnect", 6), lp(8))

        // záznam
        logTv = tv("", 11f, MUTED)
        mutedTvs.add(logTv)
        logTv.typeface = Typeface.MONOSPACE
        logTv.visibility = View.GONE
        var logBtn: Button? = null
        logBtn = btn("Zobrazit záznam") {
            val show = logTv.visibility != View.VISIBLE
            logTv.visibility = if (show) View.VISIBLE else View.GONE
            logBtn?.text = if (show) "Skrýt záznam" else "Zobrazit záznam"
        }
        root.addView(logBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(16) })
        root.addView(logTv, lp(8))

        root.addView(btn("Odemknout telefon") { unlock() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).also { it.topMargin = dp(8) })

        // verze
        versionTv = tv(versionText(), 12f, MUTED)
        mutedTvs.add(versionTv)
        versionTv.gravity = Gravity.CENTER
        root.addView(versionTv, lp(12))

        root.setOnClickListener {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (km.isKeyguardLocked) unlock()
        }
        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.addView(root)
        setContentView(sv)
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

    private fun refresh() {
        val conn = isConnected(statusStr)
        val warn = statusStr.startsWith("Radar odpojen")
        foundBox.visibility = if (conn) View.GONE else View.VISIBLE
        val fg = if (alertOn) Color.WHITE else TXT
        val mut = if (alertOn) Color.WHITE else MUTED
        root.setBackgroundColor(if (alertOn) RED else BG)
        titleTv.setTextColor(fg)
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
                chipTv.text = "Připojeno"
                chipTv.setTextColor(GREEN)
                chipTv.background = bg(Color.rgb(19, 38, 31), 24, Color.rgb(30, 90, 67))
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
        val bt = if (Build.VERSION.SDK_INT >= 31) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
        if (bt) send("auto") else statusTv.text = "Povol Bluetooth v nastavení aplikace"
    }

    override fun onStart() {
        super.onStart()
        RadarService.ui = this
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
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        fsBtn.visibility = if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) View.VISIBLE else View.GONE
    }

    override fun onStop() {
        if (RadarService.ui === this) RadarService.ui = null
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

    override fun onCars() {
        updateCars()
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
