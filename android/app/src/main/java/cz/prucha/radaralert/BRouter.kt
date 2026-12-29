package cz.prucha.radaralert

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Klient pro BRouter (veřejný server brouter.de). Jen sítě a parsování, bez UI. */
object BRouter {
    const val SERVER = "https://brouter.de/brouter"

    class Result(
        val pts: List<DoubleArray>,      // lat, lon, ele
        val lengthM: Double,
        val ascentM: Double,
        val timeS: Double,
        val surface: DoubleArray,        // metry: asfalt, štěrk, terén, neznámé
        val profile: String,
        val fellBack: Boolean,
        val overlap: Double = -1.0,      // podíl cesty zpět, který kopíruje cestu tam (jen okruh)
        val cls: IntArray = IntArray(0)  // třída povrchu úseku, který končí v daném bodě
    ) {
        var stops: List<DoubleArray> = emptyList()   // průjezdní body a cíl v pořadí jízdy, jen pro navigaci
    }

    /** Stejná trasa v opačném směru (pro okruh: objede se na druhou stranu). */
    fun reversed(r: Result): Result {
        val n = r.pts.size
        val p = r.pts.reversed().map { if (it.size > 3) it.copyOf(3) else it }
        val c = if (r.cls.size == n && n > 1) IntArray(n) { i -> if (i == 0) r.cls[n - 1] else r.cls[n - i] } else r.cls
        return Result(p, r.lengthM, r.ascentM, r.timeS, r.surface, r.profile, r.fellBack, r.overlap, c)
    }

    /** Kde se na trasu napojit: bod, vzdálenost k němu vzduchem, jestli je to okruh a kolik metrů se přeskočí. */
    class Join(val idx: Int, val distM: Double, val loop: Boolean, val skipM: Double)

    fun join(me: DoubleArray, pts: List<DoubleArray>): Join {
        var bd = Double.MAX_VALUE
        for (p in pts) bd = Math.min(bd, distM(me, p))
        // když trasa vede stejným místem dvakrát, bere se dřívější průjezd
        val i = pts.indexOfFirst { distM(me, it) <= bd + 30 }
        val loop = distM(pts[0], pts[pts.size - 1]) < 150
        var sk = 0.0
        for (k in 1..i) sk += distM(pts[k - 1], pts[k])
        return Join(i, distM(me, pts[i]), loop, if (loop) 0.0 else sk)
    }

    /** Trasa z aktuální polohy: napojení v bodě j.idx (nebo na začátku), okruh se objede celý a vrátí se zpět. */
    fun fromHere(me: DoubleArray, r: Result, toStart: Boolean, profile: String, fallback: String?): Result {
        val n = r.pts.size
        val oc = if (r.cls.size == n) r.cls else IntArray(n) { 3 }
        val j = join(me, r.pts)
        val i = if (toStart) 0 else j.idx
        val pts = ArrayList<DoubleArray>(r.pts.subList(i, n))
        val cls = ArrayList<Int>(oc.toList().subList(i, n))
        if (!toStart && j.loop && i > 0) {
            pts.addAll(r.pts.subList(1, i + 1))
            cls.addAll(oc.toList().subList(1, i + 1))
        }
        var asc = r.ascentM
        val at = r.pts[i]
        if (distM(me, at) > 40) {
            val a = route(listOf(me, at), profile, fallback)
            val ac = if (a.cls.size == a.pts.size) a.cls.toList() else List(a.pts.size) { 3 }
            pts.addAll(0, a.pts)
            cls.addAll(0, ac)
            asc += a.ascentM
            if (!toStart && j.loop) {
                val b = route(listOf(at, me), profile, fallback)
                val bc = if (b.cls.size == b.pts.size) b.cls.toList() else List(b.pts.size) { 3 }
                pts.addAll(b.pts)
                cls.addAll(bc)
                asc += b.ascentM
            }
        }
        // zdvojené body na spojích
        val op = ArrayList<DoubleArray>(pts.size)
        val ocl = ArrayList<Int>(pts.size)
        var len = 0.0
        for (k in pts.indices) {
            if (op.isNotEmpty()) {
                val d = distM(op[op.size - 1], pts[k])
                if (d < 0.5) continue
                len += d
            }
            op.add(pts[k])
            ocl.add(cls[k])
        }
        return Result(op, len, asc, r.timeS, r.surface, r.profile, r.fellBack, -1.0, ocl.toIntArray())
    }

    /** wp: lat, lon dvojice (start, případně body mezi, cíl). */
    fun route(wp: List<DoubleArray>, profile: String, fallback: String?, heading: Int? = null): Result {
        try {
            return call(wp, profile, false, null, heading)
        } catch (e: java.io.IOException) {
            if (fallback == null || e is java.net.UnknownHostException || e is java.net.SocketTimeoutException) throw e
            return call(wp, fallback, true, null, heading)
        }
    }

    private fun call(wp: List<DoubleArray>, profile: String, fb: Boolean, nogos: String?, heading: Int? = null): Result {
        val ll = wp.joinToString("|") { String.format(Locale.US, "%.6f,%.6f", it[1], it[0]) }
        val url = URL("$SERVER?lonlats=$ll&profile=$profile&alternativeidx=0&format=geojson&timode=2" + (if (nogos != null) "&nogos=$nogos" else "") + (if (heading != null) "&direction=$heading" else ""))
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 45000
        c.setRequestProperty("User-Agent", "RadarAlert/1.44 (osobni appka)")
        try {
            val code = c.responseCode
            if (code != 200) {
                val msg = try { c.errorStream?.bufferedReader()?.readText()?.take(160) } catch (e: Exception) { null }
                throw java.io.IOException("HTTP $code ${msg ?: ""}".trim())
            }
            val txt = c.inputStream.bufferedReader().readText()
            return parse(txt, profile, fb)
        } finally { c.disconnect() }
    }

    fun parse(txt: String, profile: String, fb: Boolean): Result {
        val f = JSONObject(txt).getJSONArray("features").getJSONObject(0)
        val pr = f.getJSONObject("properties")
        val co = f.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = ArrayList<DoubleArray>(co.length())
        for (i in 0 until co.length()) {
            val p = co.getJSONArray(i)
            pts.add(doubleArrayOf(p.getDouble(1), p.getDouble(0), if (p.length() > 2) p.getDouble(2) else 0.0))
        }
        addHints(pts, pr.optJSONArray("voicehints"))
        fun num(k: String): Double = pr.optString(k, "0").toDoubleOrNull() ?: 0.0
        val sf = DoubleArray(4)
        val cls = IntArray(pts.size) { 3 }
        val ring = BooleanArray(pts.size)
        val m = pr.optJSONArray("messages")
        if (m != null) {
            var last = 0
            for (i in 1 until m.length()) {
                val r = m.getJSONArray(i)
                if (r.length() < 10) continue
                val d = r.optString(3).toDoubleOrNull() ?: continue
                val c = classify(r.optString(9))
                sf[c] += d
                var lo = r.optString(0).toDoubleOrNull()
                var la = r.optString(1).toDoubleOrNull()
                if (lo != null && la != null) {
                    if (Math.abs(lo) > 180) lo /= 1e6
                    if (Math.abs(la) > 90) la /= 1e6
                    var best = last
                    var bd = Double.MAX_VALUE
                    val end = Math.min(pts.size - 1, last + 600)
                    for (j in last..end) {
                        val dy = pts[j][0] - la
                        val dx = pts[j][1] - lo
                        val dd = dx * dx + dy * dy
                        if (dd < bd) { bd = dd; best = j }
                    }
                    for (k in last + 1..best) { cls[k] = c; ring[k] = r.optString(9).contains("junction=roundabout") }
                    last = best
                }
            }
        }
        // 5 = bod výjezdu z kruháku, sám se nehlásí
        for (i in pts.indices) if (ring[i] && (i + 1 >= pts.size || !ring[i + 1]) && pts[i].size > 3 && pts[i][3] < 100) pts[i][3] = 5.0
        return Result(pts, num("track-length"), num("filtered ascend"), num("total-time"), sf, profile, fb, -1.0, cls)
    }

    /**
     * Pokyny z mapy se ukládají jako 4. prvek bodu (0 nic, ±1..±3 odbočka, 100+n kruhový objezd),
     * takže s body projdou skládáním i ukládáním trasy. Body bez 4. prvku odbočky odhadnou z tvaru.
     */
    private fun addHints(pts: ArrayList<DoubleArray>, hints: org.json.JSONArray?) {
        if (hints == null) return
        val code = IntArray(pts.size)
        for (i in 0 until hints.length()) {
            val h = hints.getJSONArray(i)
            val at = h.getInt(0)
            if (at in pts.indices) code[at] = hintCode(h.getInt(1), Math.abs(h.getInt(2)), h.getDouble(4))
        }
        for (i in pts.indices) pts[i] = pts[i] + code[i].toDouble()
    }

    /** Čísla příkazů podle VoiceHint.java v BRouteru. */
    private fun hintCode(cmd: Int, exit: Int, angle: Double): Int {
        val a = Math.abs(angle)
        val t = if (cmd == 3 || cmd == 6 || cmd == 8 || cmd == 9) 1 else if (a >= 130) 3 else 2
        return when (cmd) {
            1 -> 4
            2, 3, 4, 8 -> -t
            5, 6, 7, 9 -> t
            10, 11, 15 -> if (angle > 0) 3 else -3
            13, 14 -> 100 + exit
            else -> 0
        }
    }

    /** 0 asfalt, 1 štěrk, 2 terén, 3 neznámé */
    fun classify(tags: String): Int {
        val t = HashMap<String, String>()
        for (p in tags.split(' ')) { val i = p.indexOf('='); if (i > 0) t[p.substring(0, i)] = p.substring(i + 1) }
        val s = t["surface"]
        if (s != null) {
            return when (s) {
                "asphalt", "paved", "concrete", "concrete:plates", "concrete:lanes", "paving_stones", "sett", "cobblestone", "metal", "wood" -> 0
                "gravel", "fine_gravel", "compacted", "unpaved", "pebblestone", "rock" -> 1
                "dirt", "ground", "grass", "sand", "earth", "mud", "grass_paver", "woodchips" -> 2
                else -> 3
            }
        }
        return when (t["highway"]) {
            "motorway", "trunk", "primary", "secondary", "tertiary", "residential", "unclassified", "living_street", "service", "cycleway", "primary_link", "secondary_link", "tertiary_link" -> 0
            "track" -> when (t["tracktype"]) { "grade1" -> 0; "grade2" -> 1; "grade3", "grade4", "grade5" -> 2; else -> 3 }
            "path", "bridleway", "footway", "pedestrian", "steps" -> 2
            else -> 3
        }
    }

    val COLORS = intArrayOf(0xFF4DA3FF.toInt(), 0xFFFFC53D.toInt(), 0xFFA97BFF.toInt(), 0xFF8B97AD.toInt())
    val NAMES = arrayOf("Asfalt", "Štěrk", "Terén", "Neznámé")

    /** JSON pro mapu: úseky stejného povrchu [[třída, lat, lon, lat, lon, ...], ...] */
    fun runsJs(r: Result): String {
        val sb = StringBuilder("[")
        val n = r.pts.size
        var k = 1
        var first = true
        while (k < n) {
            val c = if (k < r.cls.size) r.cls[k] else 3
            var e = k
            while (e + 1 < n && (if (e + 1 < r.cls.size) r.cls[e + 1] else 3) == c) e++
            if (!first) sb.append(',')
            first = false
            sb.append('[').append(c)
            for (j in (k - 1)..e) sb.append(',').append(r.pts[j][0]).append(',').append(r.pts[j][1])
            sb.append(']')
            k = e + 1
        }
        return sb.append(']').toString()
    }

    fun gpx(name: String, pts: List<DoubleArray>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Radar na kolo\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("<trk><name>").append(name).append("</name><trkseg>\n")
        for (p in pts) sb.append(String.format(Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.0f</ele></trkpt>\n", p[0], p[1], p[2]))
        sb.append("</trkseg></trk></gpx>\n")
        return sb.toString()
    }

    fun distM(a: DoubleArray, b: DoubleArray): Double {
        val dy = (a[0] - b[0]) * 111320.0
        val dx = (a[1] - b[1]) * 111320.0 * Math.cos(Math.toRadians((a[0] + b[0]) / 2))
        return Math.sqrt(dx * dx + dy * dy)
    }

    /** Kruhy kolem cesty tam, aby cesta zpět šla jinudy. Okolí startu a cíle se vynechává. */
    private fun nogosAlong(pts: List<DoubleArray>): String? {
        if (pts.size < 4) return null
        var total = 0.0
        for (i in 1 until pts.size) total += distM(pts[i - 1], pts[i])
        val step = Math.max(150.0, total / 120.0)
        val sb = StringBuilder()
        var acc = step
        for (i in 1 until pts.size) {
            acc += distM(pts[i - 1], pts[i])
            if (acc < step) continue
            acc = 0.0
            val p = pts[i]
            if (distM(p, pts[0]) < 350 || distM(p, pts[pts.size - 1]) < 350) continue
            if (sb.isNotEmpty()) sb.append('|')
            sb.append(String.format(Locale.US, "%.6f,%.6f,30", p[1], p[0]))
        }
        return if (sb.isEmpty()) null else sb.toString()
    }

    private fun overlapShare(back: List<DoubleArray>, out: List<DoubleArray>): Double {
        if (back.isEmpty()) return 0.0
        val o = ArrayList<DoubleArray>()
        var i = 0
        while (i < out.size) { o.add(out[i]); i += 2 }
        var near = 0
        for (b in back) {
            for (q in o) { if (distM(b, q) < 30.0) { near++; break } }
        }
        return near.toDouble() / back.size
    }

    /** Cesta tam podle bodů a zpět do startu jinudy (kde to jde). */
    fun loop(base: List<DoubleArray>, profile: String, fallback: String?): Result {
        val a = route(base, profile, fallback)
        val back = listOf(base[base.size - 1], base[0])
        var b: Result? = null
        val ng = nogosAlong(a.pts)
        if (ng != null) {
            try { b = call(back, a.profile, a.fellBack, ng) } catch (e: java.io.IOException) { b = null }
            if (b != null && b.lengthM > a.lengthM * 2.5 + 3000) b = null
        }
        if (b == null) b = call(back, a.profile, a.fellBack, null)
        val sf = DoubleArray(4) { a.surface[it] + b.surface[it] }
        val pts = ArrayList<DoubleArray>(a.pts)
        pts.addAll(b.pts.drop(1))
        val cl = IntArray(pts.size) { 3 }
        for (k in a.cls.indices) cl[k] = a.cls[k]
        for (k in 1 until b.cls.size) if (a.pts.size + k - 1 < cl.size) cl[a.pts.size + k - 1] = b.cls[k]
        return Result(pts, a.lengthM + b.lengthM, a.ascentM + b.ascentM, a.timeS + b.timeS, sf, a.profile, a.fellBack, overlapShare(b.pts, a.pts), cl)
    }
}
