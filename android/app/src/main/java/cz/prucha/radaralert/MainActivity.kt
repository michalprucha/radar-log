package cz.prucha.radaralert

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity(), UiListener {

    private lateinit var prefs: SharedPreferences
    private lateinit var root: LinearLayout
    private lateinit var statusTv: TextView
    private lateinit var bigTv: TextView
    private lateinit var packetsTv: TextView
    private lateinit var lastTv: TextView
    private lateinit var logTv: TextView
    private lateinit var foundBox: LinearLayout

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(null, Typeface.BOLD)
        return t
    }

    private fun btn(text: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.setOnClickListener { onClick() }
        return b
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

    private fun toneRow(label: String, key: String, def: Int): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val l = tv(label, 14f, Color.WHITE)
        row.addView(l, LinearLayout.LayoutParams(dp(90), LinearLayout.LayoutParams.WRAP_CONTENT))
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Tones.names)
        sp.setSelection(prefs.getInt(key, def))
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.edit().putInt(key, pos).apply()
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        row.addView(sp, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(btn("Vyzkoušet") {
            val k = sp.selectedItemPosition
            send("test") { it.putExtra("tone", k) }
        })
        return row
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("radar", Context.MODE_PRIVATE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyLockMode(intent)

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(24), dp(16), dp(16))

        statusTv = tv("Nepřipojeno", 15f, Color.WHITE)
        root.addView(statusTv)
        root.addView(tv(versionText(), 12f, Color.argb(160, 255, 255, 255)))

        bigTv = tv("Čisto", 54f, Color.WHITE, true)
        bigTv.gravity = Gravity.CENTER
        root.addView(bigTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(170)))

        packetsTv = tv("Pakety z radaru: 0", 13f, Color.WHITE)
        packetsTv.typeface = Typeface.MONOSPACE
        root.addView(packetsTv)
        lastTv = tv("", 11f, Color.argb(160, 255, 255, 255))
        lastTv.typeface = Typeface.MONOSPACE
        root.addView(lastTv)

        foundBox = LinearLayout(this)
        foundBox.orientation = LinearLayout.VERTICAL
        root.addView(foundBox)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(btn("Hledat radar") {
            if (ensurePermissions()) send("scan")
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(btn("Odpojit") { send("disconnect") },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)

        root.addView(btn("Spustit radar znovu") { send("restart") })
        root.addView(btn("Odemknout telefon") { unlock() })
        root.addView(btn("Ukončit aplikaci") {
            send("quit")
            finishAndRemoveTask()
        })
        root.addView(btn("Kopírovat záznam") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("log", RadarService.logLines.joinToString("\n")))
            statusTv.text = "Záznam zkopírován"
        })

        root.addView(tv("Zvuky", 14f, Color.WHITE, true))
        root.addView(toneRow("Auto", "tone", 0))
        root.addView(toneRow("Připojení", "toneConnect", 5))
        root.addView(toneRow("Odpojení", "toneDisconnect", 6))

        logTv = tv("", 11f, Color.argb(200, 255, 255, 255))
        logTv.typeface = Typeface.MONOSPACE
        logTv.visibility = View.GONE
        var logBtn: Button? = null
        logBtn = btn("Zobrazit záznam") {
            val show = logTv.visibility != View.VISIBLE
            logTv.visibility = if (show) View.VISIBLE else View.GONE
            logBtn?.text = if (show) "Skrýt záznam" else "Zobrazit záznam"
        }
        root.addView(logBtn)
        root.addView(logTv)

        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.addView(root)
        setContentView(sv)
        applyAlert(false)

        if (missingPermissions().isEmpty()) {
            send("auto")
        } else {
            requestPermissions(missingPermissions().toTypedArray(), 1)
        }
    }

    private fun applyLockMode(i: Intent?) {
        val fromAlert = i?.getBooleanExtra("from_alert", false) ?: false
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
        onStatus(RadarService.status)
        onAlert(RadarService.alert)
        onFound(RadarService.found)
        onPackets(RadarService.packets, RadarService.lastPacket)
        onLog(RadarService.logLines.takeLast(30))
    }

    override fun onStop() {
        if (RadarService.ui === this) RadarService.ui = null
        super.onStop()
    }

    private fun applyAlert(a: Boolean) {
        root.setBackgroundColor(if (a) Color.rgb(220, 30, 30) else Color.rgb(15, 23, 28))
        bigTv.text = if (a) "AUTO!" else "Čisto"
    }

    override fun onStatus(s: String) {
        statusTv.text = s
    }

    override fun onAlert(a: Boolean) {
        applyAlert(a)
    }

    override fun onFound(list: List<Pair<String, String>>) {
        foundBox.removeAllViews()
        for (p in list) {
            foundBox.addView(btn(p.second) { send("connect") { it.putExtra("mac", p.first) } })
        }
    }

    override fun onPackets(count: Int, last: String) {
        packetsTv.text = "Pakety z radaru: $count"
        lastTv.text = last
    }

    override fun onLog(lines: List<String>) {
        logTv.text = lines.joinToString("\n")
    }
}
