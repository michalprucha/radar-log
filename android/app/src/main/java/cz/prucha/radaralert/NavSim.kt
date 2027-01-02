package cz.prucha.radaralert

import android.os.Handler
import android.os.Looper

/** Zkušební jízda po naplánované trase: místo GPS posílá vymyšlené polohy. */
object NavSim {
    var on = false
        private set
    var away = false
        private set
    var kmh = 25.0
    /** Překreslení obrazovky; drží ho jen běžící aktivita. */
    var onTick: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var pos = doubleArrayOf(0.0, 0.0)
    private var idx = 0
    private var course = 0.0
    private var version = -1
    private val loop = object : Runnable {
        override fun run() {
            if (!on) return
            tick(1.0)
            if (on) main.postDelayed(this, 1000)
        }
    }

    fun start(r: BRouter.Result, name: String, prof: String, fb: String?) {
        if (r.pts.size < 2) return
        main.removeCallbacks(loop)
        Nav.start(r, name, prof, fb, true)
        on = true
        away = false
        pos = doubleArrayOf(r.pts[0][0], r.pts[0][1])
        idx = 0
        version = Nav.version
        tick(0.0)
        main.postDelayed(loop, 1000)
    }

    fun stop() {
        if (!on) return
        on = false
        away = false
        main.removeCallbacks(loop)
        Trip.lat = Double.NaN
        Trip.lon = Double.NaN
        Trip.speed = -1f
        Trip.bearing = -1f
        if (Nav.sim) Nav.stop()
        onTick?.invoke()
    }

    fun leave() {
        if (away) back() else {
            course = (course + 90) % 360
            away = true
        }
    }

    /** Zpět na trasu: nejbližší bod v jejím začátku nebo za místem, kde se sjelo. */
    private fun back(from: Int = idx) {
        val p = Nav.pts
        if (p.size < 2) return
        var best = minOf(from, p.size - 1)
        var bd = Double.MAX_VALUE
        var i = best
        var run = 0.0
        while (i < p.size && run < 1500.0) {
            val d = dist(pos, p[i])
            if (d < bd) { bd = d; best = i }
            if (i + 1 < p.size) run += dist(p[i], p[i + 1])
            i++
        }
        idx = best
        pos = doubleArrayOf(p[best][0], p[best][1])
        away = false
    }

    private fun dist(a: DoubleArray, b: DoubleArray): Double {
        val res = FloatArray(1)
        android.location.Location.distanceBetween(a[0], a[1], b[0], b[1], res)
        return res[0].toDouble()
    }

    private fun bearing(a: DoubleArray, b: DoubleArray): Double {
        val y = (b[1] - a[1]) * Math.cos(Math.toRadians(a[0]))
        return (Math.toDegrees(Math.atan2(y, b[0] - a[0])) + 360) % 360
    }

    private fun tick(dt: Double) {
        if (!Nav.active || !Nav.sim || Trip.active) { stop(); return }
        if (version != Nav.version) {
            version = Nav.version
            back(0)
        }
        var step = kmh / 3.6 * dt
        var v = kmh
        if (away) {
            val r = Math.toRadians(course)
            pos = doubleArrayOf(pos[0] + step * Math.cos(r) / 111320, pos[1] + step * Math.sin(r) / (111320 * Math.cos(Math.toRadians(pos[0]))))
        } else {
            val p = Nav.pts
            while (step > 0 && idx < p.size - 1) {
                val next = doubleArrayOf(p[idx + 1][0], p[idx + 1][1])
                val d = dist(pos, next)
                if (d > 0.5) course = bearing(pos, next)
                if (d <= step) {
                    pos = next
                    idx++
                    step -= d
                } else {
                    val f = step / d
                    pos = doubleArrayOf(pos[0] + (next[0] - pos[0]) * f, pos[1] + (next[1] - pos[1]) * f)
                    step = 0.0
                }
            }
            if (idx >= p.size - 1) v = 0.0
        }
        val now = System.currentTimeMillis()
        Trip.lat = pos[0]
        Trip.lon = pos[1]
        Trip.bearing = course.toFloat()
        Trip.speed = v.toFloat()
        Trip.lastFixMs = now
        Trip.alt = Double.NaN
        Nav.update(pos[0], pos[1])
        RadarService.instance?.let { Compare.tick(it.getSharedPreferences("radar", 0)) }
        val s = RadarService.instance
        if (s != null && s.getSharedPreferences("radar", 0).getBoolean("navVoice", true)) s.navSpeech(now)
        s?.navGlance()
        onTick?.invoke()
    }
}
