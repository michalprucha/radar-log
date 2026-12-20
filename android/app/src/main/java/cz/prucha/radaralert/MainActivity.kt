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

    private lateinit var gearTv: TextView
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
        root.addView(head, lp())
        statusTv = tv("Nepřipojeno", 12f, MUTED)
        statusTv.gravity = Gravity.CENTER
        mutedTvs.add(statusTv)
        root.addView(statusTv, lp(6))

        // střed
        val hero = LinearLayout(this)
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
        lightTv = pill("Režim radaru", 1.5f)
        lastTv = tv("–", 11f, MUTED)
        root.addView(stats, lp(12))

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
        sl.addView(section("RADAR"), lp(20))
        sl.addView(setRow("Hledat radar", "").also { it.first.setOnClickListener { if (ensurePermissions()) { send("scan"); showScreen(0) } } }.first, lp(8))
        sl.addView(setRow("Spustit radar znovu", "").also { it.first.setOnClickListener { send("restart"); showScreen(0) } }.first, lp(8))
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

    private fun refresh() {
        val conn = isConnected(statusStr)
        val warn = statusStr.startsWith("Radar odpojen")
        foundBox.visibility = if (conn) View.GONE else View.VISIBLE
        val fg = if (alertOn) Color.WHITE else TXT
        val mut = if (alertOn) Color.WHITE else MUTED
        root.setBackgroundColor(if (alertOn) RED else BG)
        titleTv.setTextColor(fg)
        gearTv.setTextColor(fg)
        gearTv.background = if (alertOn) bg(Color.argb(46, 255, 255, 255), 23) else bg(SURF, 23, BORDER)
        if (alertOn && screen != 0) showScreen(0)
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
        val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        unlockBtn.visibility = if (km.isKeyguardLocked) View.VISIBLE else View.GONE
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
