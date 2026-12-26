package cz.prucha.radaralert

import java.io.File
import java.util.Locale

/** Navigace podle naplánované trasy: poloha na trase, zbývá, odbočky, mimo trasu. */
object Nav {
    var active = false
    var name = ""
    var profile = "gravel"
    var fallback: String? = "trekking"
    var pts: List<DoubleArray> = emptyList()   // lat, lon, ele
    var cls = IntArray(0)
    var version = 0                           // zvýší se, když se trasa změní (překreslení mapy)
    private var cum = DoubleArray(0)
    private class Turn(val idx: Int, val type: Int)
    private var turns: List<Turn> = emptyList()

    var idx = 0
    var progressM = 0.0
    var totalM = 0.0
    var offM = 0.0
    var off = false
    var nextTurnM = 0.0
    var nextTurnType = 0                      // 0 cíl, +1..+3 doprava, -1..-3 doleva
    var finished = false
    private var offCount = 0
    private var spKey = -1000
    private var spStage = 0
    private var offSpoken = 0L
    private var doneSpoken = false

    private fun file(): File? = Trip.dir?.let { File(it, "nav_route.csv") }

    private fun dist(a: DoubleArray, b: DoubleArray): Double {
        val dy = (a[0] - b[0]) * 111320.0
        val dx = (a[1] - b[1]) * 111320.0 * Math.cos(Math.toRadians((a[0] + b[0]) / 2))
        return Math.sqrt(dx * dx + dy * dy)
    }

    private fun bearing(a: DoubleArray, b: DoubleArray): Double {
        val dy = b[0] - a[0]
        val dx = (b[1] - a[1]) * Math.cos(Math.toRadians((a[0] + b[0]) / 2))
        return Math.toDegrees(Math.atan2(dx, dy))
    }

    private fun setRoute(p: List<DoubleArray>, c: IntArray) {
        pts = p
        cls = c
        cum = DoubleArray(p.size)
        for (i in 1 until p.size) cum[i] = cum[i - 1] + dist(p[i - 1], p[i])
        totalM = if (p.isEmpty()) 0.0 else cum[p.size - 1]
        turns = findTurns()
        idx = 0
        progressM = 0.0
        off = false
        offCount = 0
        offM = 0.0
        finished = false
        spKey = -1000
        spStage = 0
        offSpoken = 0L
        doneSpoken = false
        version++
        recalcTurn()
    }

    private fun findTurns(): List<Turn> {
        val n = pts.size
        val res = ArrayList<Turn>()
        if (n < 3) return res
        val L = 35.0
        var lastAt = -1000.0
        var i = 1
        var bi = -1
        var bd = 0.0
        val cand = ArrayList<Pair<Int, Double>>()
        // kandidáti: změna směru před a za bodem
        for (k in 1 until n - 1) {
            var a = k
            while (a > 0 && cum[k] - cum[a] < L) a--
            var b = k
            while (b < n - 1 && cum[b] - cum[k] < L) b++
            if (a == k || b == k || pts[k].size > 3) continue
            var d = bearing(pts[k], pts[b]) - bearing(pts[a], pts[k])
            while (d > 180) d -= 360
            while (d < -180) d += 360
            cand.add(Pair(k, d))
        }
        // vybrat lokální maxima nad prahem, s odstupem
        var j = 0
        while (j < cand.size) {
            val (k, d) = cand[j]
            if (Math.abs(d) >= 45) {
                bi = k; bd = d
                var e = j + 1
                while (e < cand.size && cum[cand[e].first] - cum[k] < 40.0) {
                    if (Math.abs(cand[e].second) > Math.abs(bd)) { bi = cand[e].first; bd = cand[e].second }
                    e++
                }
                if (cum[bi] - lastAt >= 40.0) {
                    val ad = Math.abs(bd)
                    val t = if (ad < 75) 1 else if (ad < 130) 2 else 3
                    res.add(Turn(bi, if (bd > 0) t else -t))
                    lastAt = cum[bi]
                }
                while (j < cand.size && cum[cand[j].first] - cum[k] < 40.0) j++
            } else j++
        }
        i = 0
        for (k in 0 until n) {
            val h = if (pts[k].size > 3) pts[k][3].toInt() else 0
            if (h != 0) res.add(Turn(k, h))
        }
        res.sortBy { it.idx }
        return res
    }

    private fun recalcTurn() {
        for (t in turns) {
            if (cum[t.idx] > progressM + 8.0) {
                nextTurnM = cum[t.idx] - progressM
                nextTurnType = t.type
                return
            }
        }
        nextTurnM = Math.max(0.0, totalM - progressM)
        nextTurnType = 0
    }

    fun update(lat: Double, lon: Double) {
        val n = pts.size
        if (!active || n < 2) return
        val me = doubleArrayOf(lat, lon)
        fun scan(from: Int, to: Int): Triple<Int, Double, Double> {
            var bi = from
            var bd = Double.MAX_VALUE
            var bt = 0.0
            for (i in from..to) {
                val a = pts[i]
                val b = pts[i + 1]
                val ay = 0.0
                val cosl = Math.cos(Math.toRadians(a[0]))
                val bx = (b[1] - a[1]) * 111320.0 * cosl
                val by = (b[0] - a[0]) * 111320.0
                val px = (me[1] - a[1]) * 111320.0 * cosl
                val py = (me[0] - a[0]) * 111320.0
                val l2 = bx * bx + by * by
                var t = if (l2 < 1e-6) 0.0 else (px * bx + py * by) / l2
                t = Math.max(0.0, Math.min(1.0, t))
                val dx = px - t * bx
                val dy = py - t * by
                val d = Math.sqrt(dx * dx + dy * dy + ay)
                if (d < bd) { bd = d; bi = i; bt = t }
            }
            return Triple(bi, bd, bt)
        }
        var r = scan(Math.max(0, idx - 30), Math.min(n - 2, idx + 300))
        if (r.second > 150.0) {
            val g = scan(0, n - 2)
            if (g.second < r.second) r = g
        }
        idx = r.first
        offM = r.second
        progressM = cum[idx] + r.third * (cum[idx + 1] - cum[idx])
        if (offM > 60.0) { offCount++; if (offCount >= 3) off = true }
        else if (offM < 40.0) { offCount = 0; off = false }
        finished = totalM - progressM < 25.0
        recalcTurn()
    }

    fun start(r: BRouter.Result, nm: String, prof: String, fb: String?) {
        profile = prof
        fallback = fb
        name = nm
        active = true
        setRoute(r.pts, if (r.cls.size == r.pts.size) r.cls else IntArray(r.pts.size) { 3 })
        save()
    }

    /** Nová trasa po přepočtu, zachová jméno a profil. */
    /** Index bodu původní trasy, kam se má vrátit (cca 400 m za nejbližším bodem před námi). */
    fun rejoinIndex(lat: Double, lon: Double): Int {
        if (pts.size < 2) return 0
        val me = doubleArrayOf(lat, lon)
        val from = Math.max(0, idx - 5)
        var best = from
        var bd = Double.MAX_VALUE
        var j = from
        while (j < pts.size && cum[j] - cum[from] < 6000.0) {
            val d = dist(me, pts[j])
            if (d < bd) { bd = d; best = j }
            j++
        }
        var t = best
        while (t < pts.size - 1 && cum[t] - cum[best] < 400.0) t++
        return t
    }

    fun cutFrom(t: Int): Pair<List<DoubleArray>, IntArray> {
        val p = pts.subList(t, pts.size)
        val c = if (cls.size == pts.size) cls.copyOfRange(t, pts.size) else IntArray(p.size) { 3 }
        return Pair(p, c)
    }

    fun replace(r: BRouter.Result) {
        setRoute(r.pts, if (r.cls.size == r.pts.size) r.cls else IntArray(r.pts.size) { 3 })
        save()
    }

    fun stop() {
        active = false
        pts = emptyList()
        cls = IntArray(0)
        file()?.delete()
        version++
    }

    private fun save() {
        val f = file() ?: return
        try {
            val sb = StringBuilder()
            sb.append("#").append(profile).append(',').append(fallback ?: "").append(',').append(name.replace(',', ' ')).append('\n')
            for (i in pts.indices) {
                val p = pts[i]
                sb.append(String.format(Locale.US, "%.6f,%.6f,%.0f,%d", p[0], p[1], p[2], if (i < cls.size) cls[i] else 3))
            if (p.size > 3) sb.append(',').append(p[3].toInt())
            sb.append('\n')
            }
            f.writeText(sb.toString())
        } catch (e: Exception) {}
    }

    fun load() {
        val f = file() ?: return
        if (active || !f.exists()) return
        try {
            val p = ArrayList<DoubleArray>()
            val c = ArrayList<Int>()
            for (ln in f.readLines()) {
                if (ln.startsWith("#")) {
                    val h = ln.substring(1).split(',')
                    profile = h.getOrElse(0) { "gravel" }
                    fallback = h.getOrNull(1)?.ifEmpty { null }
                    name = h.getOrElse(2) { "" }
                    continue
                }
                val s = ln.split(',')
                if (s.size < 4) continue
                val q = doubleArrayOf(s[0].toDouble(), s[1].toDouble(), s[2].toDouble())
                p.add(if (s.size > 4) q + s[4].toDouble() else q)
                c.add(s[3].toInt())
            }
            if (p.size >= 2) { active = true; setRoute(p, c.toIntArray()) }
        } catch (e: Exception) {}
    }

    private fun dirPhrase(t: Int): String = turnText(t).lowercase()

    /** Další hlasový pokyn, nebo null. Volá se po každé poloze. */
    fun nextSpeech(now: Long): String? {
        if (!active || pts.size < 2) return null
        if (off) {
            if (now - offSpoken > 30000L) { offSpoken = now; return "Jsi mimo trasu" }
            return null
        }
        offSpoken = 0L
        if (finished) {
            if (!doneSpoken) { doneSpoken = true; return "Jsi v cíli" }
            return null
        }
        val key = (progressM + nextTurnM).toInt()
        if (Math.abs(key - spKey) > 25) { spKey = key; spStage = 0 }
        val d = nextTurnM
        if (nextTurnType == 0) {
            if (spStage < 1 && d <= 200.0) { spStage = 1; return "Za " + (Math.round(d / 50.0) * 50) + " metrů cíl" }
            return null
        }
        if (d <= 70.0 && spStage < 2) { spStage = 2; return dirPhrase(nextTurnType) }
        if (d <= 320.0 && d > 120.0 && spStage < 1) {
            spStage = 1
            return "Za " + (Math.round(d / 50.0) * 50) + " metrů, " + dirPhrase(nextTurnType)
        }
        return null
    }

    fun distText(m: Double): String =
        if (m >= 1000.0) String.format(Locale("cs"), "%.1f km", m / 1000.0)
        else if (m >= 100.0) "${Math.round(m / 10.0) * 10} m" else "${Math.round(m / 5.0) * 5} m"

    fun turnText(t: Int): String = if (t > 100) "Kruhový objezd, ${t - 100}. výjezd" else when (t) {
        100 -> "Kruhový objezd"
        0 -> "Cíl"
        1 -> "Mírně doprava"
        2 -> "Doprava"
        3 -> "Ostře doprava"
        -1 -> "Mírně doleva"
        -2 -> "Doleva"
        else -> "Ostře doleva"
    }

    fun turnArrow(t: Int): String = if (t == 0) "⚑" else if (t > 0) "↱" else "↰"
}
