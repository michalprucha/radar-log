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
    private var flatCum = DoubleArray(0)

    /** Zbytek trasy v metrech po rovině. */
    fun flatLeftM(): Double {
        val left = Math.max(0.0, totalM - progressM)
        if (flatCum.size != cum.size || cum.size < 2) return left
        var i = idx.coerceIn(0, cum.size - 2)
        while (i < cum.size - 2 && cum[i + 1] <= progressM) i++
        val seg = cum[i + 1] - cum[i]
        val f = if (seg > 0) ((progressM - cum[i]) / seg).coerceIn(0.0, 1.0) else 0.0
        return Math.max(left * 0.6, flatCum.last() - (flatCum[i] + (flatCum[i + 1] - flatCum[i]) * f))
    }
    class Part(val pts: List<DoubleArray>, val cls: IntArray)
    /** Projeté úseky z doby před přepočtem, jen pro zobrazení. */
    var done: List<Part> = emptyList()
        private set
    private class Turn(val idx: Int, val type: Int, val until: Int = idx)
    private var nextAt = 0.0
    private var turns: List<Turn> = emptyList()

    var idx = 0
    var progressM = 0.0
    var totalM = 0.0
    var offM = 0.0
    var off = false
    var nextTurnM = 0.0
    var onRing = false       // jsi na kruháku, metry se neukazují
    var nextTurnType = 0                      // 0 cíl, +1..+3 doprava, -1..-3 doleva, 4 rovně
    var finished = false
    private var offCount = 0
    private var spKey = -1000
    private var spStage = 0
    private var offSpoken = 0L
    private var matched = false        // od nastavení trasy už jsme na ní byli
    private var jumps = 0
    private var offSince = 0L
    private var autoAt = 0L
    private var autoFrom: DoubleArray? = null
    private var lastPos: DoubleArray? = null
    private var heading = 0.0
    private var headingAt = 0L
    var rerouting = false
    var rerouteAt = 0L
    private var doneSpoken = false
    private var stops: List<DoubleArray> = emptyList()   // zbývající průjezdní body a cíl
    private var stopM = DoubleArray(0)                   // kde na trase leží
    private var tried: Pair<DoubleArray, Double>? = null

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
        flatCum = Eta.flat(p, cum)
        turns = findTurns()
        idx = 0
        progressM = 0.0
        off = false
        offCount = 0
        matched = false
        jumps = 0
        offSince = 0L
        offM = 0.0
        finished = false
        spKey = -1000
        spStage = 0
        offSpoken = 0L
        doneSpoken = false
        version++
        placeStops()
        recalcTurn()
    }

    private fun placeStops() {
        var from = 0
        stopM = DoubleArray(stops.size) { k ->
            val s = stops[k]
            if (pts.isEmpty()) return@DoubleArray 0.0
            var near = Double.MAX_VALUE
            for (j in from until pts.size) near = minOf(near, dist(s, pts[j]))
            var i = from
            while (i < pts.size - 1 && dist(s, pts[i]) > near + 30) i++
            while (i < pts.size - 1 && dist(s, pts[i + 1]) < dist(s, pts[i])) i++
            from = i
            cum[i]
        }
    }

    private fun passStops(me: DoubleArray) {
        while (stops.size > 1 && ((matched && progressM >= stopM[0] - 30) || dist(me, stops[0]) < 60)) {
            stops = stops.drop(1)
            stopM = stopM.copyOfRange(1, stopM.size)
        }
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
            if (h == 0 || h == 5) continue
            var until = k
            if (h >= 100) {
                var e = k + 1
                while (e < n && cum[e] - cum[k] <= 400) {
                    val c = if (pts[e].size > 3) pts[e][3].toInt() else 0
                    if (c == 5) { until = e; break }
                    if (c >= 100) break
                    e++
                }
            }
            res.add(Turn(k, h, until))
        }
        res.sortBy { it.idx }
        // „mírně“ nebo „rovně“ těsně před kruhákem by ho jinak schovalo až k nájezdu
        // totéž do 50 m za výjezdem: bývá to jen zatáčka u dělicího ostrůvku
        return res.filter { t ->
            !((Math.abs(t.type) == 1 || t.type == 4) && res.any {
                it.type >= 100 && ((it.idx > t.idx && cum[it.idx] - cum[t.idx] <= 60) ||
                    (it.until > it.idx && t.idx > it.idx && cum[t.idx] - cum[it.until] <= 50))
            })
        }
    }

    private fun recalcTurn() {
        for (t in turns) {
            // kruhák zůstává na kartě až do výjezdu, na něm se ukazuje vzdálenost k výjezdu
            // bez značky výjezdu (starší uložené trasy) aspoň 40 m za nájezd
            val end = if (t.type < 100) cum[t.idx] - 8.0 else if (t.until > t.idx) cum[t.until] + 15.0 else cum[t.idx] + 40.0
            if (end > progressM) {
                nextAt = cum[t.idx]
                nextTurnM = if (cum[t.idx] > progressM) cum[t.idx] - progressM else end - progressM
                onRing = t.type >= 100 && cum[t.idx] <= progressM
                nextTurnType = t.type
                return
            }
        }
        nextAt = totalM
        nextTurnM = Math.max(0.0, totalM - progressM)
        onRing = false
        nextTurnType = 0
    }

    fun update(lat: Double, lon: Double) {
        val n = pts.size
        if (!active || n < 2) return
        val now = System.currentTimeMillis()
        val me = doubleArrayOf(lat, lon)
        val last = lastPos
        if (last == null) lastPos = me
        else if (dist(last, me) >= 10.0) {
            heading = (bearing(last, me) + 360) % 360
            headingAt = now
            lastPos = me
        }
        // penalizace za vzdálenost od dosavadního postupu, aby se u okruhu a cesty tam a zpět nepřeskakovalo
        fun scan(from: Int, to: Int, hold: Double): Triple<Int, Double, Double> {
            var bi = from
            var bd = Double.MAX_VALUE
            var bt = 0.0
            var best = Double.MAX_VALUE
            for (i in from..to) {
                val a = pts[i]
                val b = pts[i + 1]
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
                val d = Math.sqrt(dx * dx + dy * dy)
                val score = d + hold * Math.abs(cum[i] - progressM)
                if (score < best) { best = score; bd = d; bi = i; bt = t }
            }
            return Triple(bi, bd, bt)
        }
        var lo = Math.min(idx, n - 2)
        while (lo > 0 && progressM - cum[lo] < 200.0) lo--
        var hi = lo
        while (hi < n - 2 && cum[hi] - progressM < 1000.0) hi++
        var r = scan(lo, hi, 0.01)
        if (r.second > 60.0) {
            // dál na trase chytit až po třech polohách za sebou; na začátku hned
            val g = scan(0, n - 2, 0.0)
            jumps = if (g.second < 40.0) jumps + 1 else 0
            if ((!matched && g.second < r.second) || jumps >= 3) r = g
        } else jumps = 0
        offM = r.second
        // mimo trasu se postup nehýbe, jinak by přepočet navazoval na jiný úsek
        if (r.second <= 60.0) {
            matched = true
            idx = r.first
            progressM = cum[idx] + r.third * (cum[idx + 1] - cum[idx])
        }
        if (offM > 60.0) { offCount++; if (offCount >= 3 && !off) { off = true; offSince = now } }
        else if (offM < 40.0) { offCount = 0; off = false }
        passStops(me)
        finished = totalM - progressM < 25.0
        recalcTurn()
        // sám se přepočítá po 10 s mimo trasu; bez pohybu aspoň 50 m se pokus neopakuje
        val from = autoFrom
        if (off && matched && !finished && !rerouting && now - offSince >= 10000L && now - autoAt >= 30000L &&
            (from == null || dist(from, me) >= 50.0)) {
            autoAt = now
            autoFrom = me
            val s = RadarService.instance
            if (s != null && s.getSharedPreferences("radar", android.content.Context.MODE_PRIVATE).getBoolean("navVoice", true) && RadarService.carCount == 0) s.speak("Přepočítávám")
            reroute(lat, lon) {}
        }
    }

    /** Body původní trasy, kam se dá vrátit: cca 200 m, 1 a 4 km za nejbližším bodem před námi. */
    private fun rejoinIndexes(lat: Double, lon: Double): List<Int> {
        val me = doubleArrayOf(lat, lon)
        val from = Math.max(0, idx - 5)
        var best = from
        var bd = Double.MAX_VALUE
        var j = from
        while (j < pts.size && cum[j] - cum[from] < 3000.0) {
            val d = dist(me, pts[j])
            if (d < bd) { bd = d; best = j }
            j++
        }
        return listOf(200.0, 1000.0, 4000.0).map { ahead ->
            var t = best
            while (t < pts.size - 1 && cum[t] - cum[best] < ahead) t++
            t
        }.distinct()
    }

    /** Přepočet po sjetí z trasy: přes zbývající body do cíle. Trasa bez bodů (GPX) se napojí na původní. */
    fun reroute(lat: Double, lon: Double, done: (String?) -> Unit) {
        if (rerouting || !active || pts.size < 2) return
        rerouting = true
        rerouteAt = System.currentTimeMillis()
        val me = doubleArrayOf(lat, lon)
        val prof = profile
        val fb = fallback
        val dir = if (rerouteAt - headingAt < 15000L) Math.round(heading).toInt() else null
        val ver = version
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val home = if (Home.navigating()) Home.pos ?: pts.last() else null
        var list = stops
        // od bodu, ke kterému vedl minulý přepočet, se jede pryč: jezdec ho vynechává
        val t0 = tried
        if (list.size > 1 && t0 != null && t0.first === list[0] && dist(me, t0.first) > t0.second) list = list.drop(1)
        val targets = if (home == null && list.isEmpty()) rejoinIndexes(lat, lon) else emptyList()
        val old = pts
        val oldCls = if (cls.size == pts.size) cls else IntArray(pts.size) { 3 }
        val remaining = targets.map { totalM - cum[it] }
        Thread {
            try {
                val all = if (home != null) BRouter.route(listOf(me, home), prof, fb, dir) else if (list.isNotEmpty()) BRouter.route(listOf(me) + list, prof, fb, dir) else {
                    var pick: BRouter.Result? = null
                    var pickJ: Spur.Joined? = null
                    var pickM = Double.MAX_VALUE
                    var err: Exception? = null
                    // veřejný server souběžné dotazy zabíjí, proto po řadě; když je pomalý, stačí první nalezená
                    val began = System.currentTimeMillis()
                    for ((i, t) in targets.withIndex()) {
                        if (pick != null && System.currentTimeMillis() - began > 6000) break
                        try {
                            val r = BRouter.route(listOf(me, doubleArrayOf(old[t][0], old[t][1])), prof, fb, dir)
                            val c = if (r.cls.size == r.pts.size) r.cls else IntArray(r.pts.size) { 3 }
                            val j = Spur.join(r.pts, c, old.subList(t, old.size), oldCls.copyOfRange(t, old.size))
                            val m = r.lengthM + remaining[i] - 2 * j.cutM
                            // vzdálenější bod jen když ušetří znatelný kus
                            if (m < pickM - 100.0) { pick = r; pickJ = j; pickM = m }
                        } catch (e: Exception) { err = e }
                    }
                    val r = pick ?: throw err ?: java.io.IOException("trasa nenalezena")
                    val j = pickJ!!
                    BRouter.Result(j.pts, r.lengthM, r.ascentM, r.timeS, r.surface, r.profile, r.fellBack, -1.0, j.cls)
                }
                main.post {
                    rerouting = false
                    if (active && version == ver) {
                        if (home == null) {
                            stops = list
                            tried = list.firstOrNull()?.let { Pair(it, dist(me, it)) }
                        }
                        replace(all)
                    }
                    done(null)
                }
            } catch (e: Exception) {
                main.post {
                    rerouting = false
                    done(if (Home.offline(e)) "bez internetu" else e.message ?: e.javaClass.simpleName)
                }
            }
        }.start()
    }

    /** Zkušební jízda: neukládá se a nespouští záznam jízdy. */
    var sim = false
        private set

    private fun keepRidden() {
        if (!matched || progressM < 20 || idx > pts.size - 2) return
        val part = ArrayList<DoubleArray>(pts.subList(0, idx + 1))
        val len = cum[idx + 1] - cum[idx]
        val f = if (len < 0.01) 0.0 else ((progressM - cum[idx]) / len).coerceIn(0.0, 1.0)
        val a = pts[idx]
        val b = pts[idx + 1]
        part.add(doubleArrayOf(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2]))
        done = done + Part(part, IntArray(part.size) { if (it < cls.size) cls[it] else 3 })
    }

    fun start(r: BRouter.Result, nm: String, prof: String, fb: String?, simulate: Boolean = false) {
        done = emptyList()
        sim = simulate
        profile = prof
        fallback = fb
        name = nm
        active = true
        stops = r.stops
        tried = null
        setRoute(r.pts, if (r.cls.size == r.pts.size) r.cls else IntArray(r.pts.size) { 3 })
        save()
        Compare.reset(RadarService.instance?.getSharedPreferences("radar", 0))
    }

    /** Nová trasa po přepočtu, zachová jméno a profil. */
    fun replace(r: BRouter.Result) {
        keepRidden()
        setRoute(r.pts, if (r.cls.size == r.pts.size) r.cls else IntArray(r.pts.size) { 3 })
        save()
    }

    fun stop() {
        Compare.reset(RadarService.instance?.getSharedPreferences("radar", 0))
        done = emptyList()
        stops = emptyList()
        tried = null
        sim = false
        active = false
        pts = emptyList()
        cls = IntArray(0)
        file()?.delete()
        version++
    }

    private fun save() {
        if (sim) return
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
            for (p in stops) sb.append(String.format(Locale.US, "*%.6f,%.6f\n", p[0], p[1]))
            // projeté úseky: ^ začíná úsek, ~ pokračuje
            for (part in done) for (i in part.pts.indices)
                sb.append(if (i == 0) '^' else '~').append(String.format(Locale.US, "%.6f,%.6f,%d\n", part.pts[i][0], part.pts[i][1], part.cls[i]))
            f.writeText(sb.toString())
        } catch (e: Exception) {}
    }

    fun load() {
        val f = file() ?: return
        if (active || !f.exists()) return
        try {
            val p = ArrayList<DoubleArray>()
            val c = ArrayList<Int>()
            val old = ArrayList<Pair<ArrayList<DoubleArray>, ArrayList<Int>>>()
            val st = ArrayList<DoubleArray>()
            for (ln in f.readLines()) {
                if (ln.startsWith("*")) {
                    val s = ln.substring(1).split(',')
                    st.add(doubleArrayOf(s[0].toDouble(), s[1].toDouble()))
                    continue
                }
                if (ln.startsWith("^") || ln.startsWith("~")) {
                    if (ln[0] == '^') old.add(Pair(ArrayList(), ArrayList()))
                    val s = ln.substring(1).split(',')
                    old.lastOrNull()?.let { it.first.add(doubleArrayOf(s[0].toDouble(), s[1].toDouble(), 0.0)); it.second.add(s[2].toInt()) }
                    continue
                }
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
            if (p.size >= 2) { active = true; done = old.map { Part(it.first, it.second.toIntArray()) }; stops = st; setRoute(p, c.toIntArray()) }
        } catch (e: Exception) {}
    }

    private val ordinals = arrayOf("první", "druhý", "třetí", "čtvrtý", "pátý", "šestý", "sedmý", "osmý", "devátý", "desátý")

    /** „třetí výjezd“ slovy, ať hlas nečte číslici jako „tři“. */
    private fun exitWords(t: Int): String = (ordinals.getOrNull(t - 101) ?: "${t - 100}.") + " výjezd"

    private fun dirPhrase(t: Int): String = if (t > 100) "kruhový objezd, " + exitWords(t) else turnText(t).lowercase()

    private fun atEntry(): Boolean {
        val v = Trip.speed / 3.6
        return onRing || nextTurnM <= (if (v < 0) 15.0 else (v * 3.0).coerceIn(10.0, 20.0))
    }

    private fun syncStage() {
        val key = nextAt.toInt()
        if (Math.abs(key - spKey) > 25) { spKey = key; spStage = 0 }
    }

    /** Číslo výjezdu na vjezdu do kruháku. Zazní i s autem za zády. */
    fun exitSpeech(): String? {
        if (!active || pts.size < 2 || off || finished || nextTurnType <= 100) return null
        syncStage()
        if (spStage >= 3 || !atEntry()) return null
        spStage = 3
        return exitWords(nextTurnType).replaceFirstChar { it.uppercase() }
    }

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
        syncStage()
        val d = nextTurnM
        if (nextTurnType == 0) {
            if (spStage < 1 && d <= 200.0) { spStage = 1; return "Za " + (Math.round(d / 50.0) * 50) + " metrů cíl" }
            return null
        }
        // poslední pokyn podle rychlosti; hláška ke kruháku je delší, proto dřív
        val ring = nextTurnType >= 100
        val v = Trip.speed / 3.6
        val lead = if (v < 0) (if (ring) 55.0 else 40.0) else if (ring) (v * 7.0).coerceIn(35.0, 70.0) else (v * 5.0).coerceIn(20.0, 50.0)
        if (d <= lead && spStage < 2) { spStage = if (ring && atEntry()) 3 else 2; return dirPhrase(nextTurnType) }
        exitSpeech()?.let { return it }
        if (d <= 320.0 && d > 120.0 && spStage < 1) {
            spStage = 1
            return "Za " + (Math.round(d / 50.0) * 50) + " metrů, " + dirPhrase(nextTurnType)
        }
        return null
    }

    fun exitText(t: Int): String = if (t > 100) "${t - 100}. výjezd" else "Kruhový objezd"

    fun distText(m: Double): String =
        if (m >= 1000.0) String.format(Locale("cs"), "%.1f km", m / 1000.0)
        else if (m >= 100.0) "${Math.round(m / 10.0) * 10} m" else "${Math.round(m / 5.0) * 5} m"

    fun turnText(t: Int): String = if (t > 100) "Kruhový objezd, ${t - 100}. výjezd" else when (t) {
        100 -> "Kruhový objezd"
        0 -> "Cíl"
        1 -> "Mírně doprava"
        2 -> "Doprava"
        3 -> "Ostře doprava"
        4 -> "Rovně"
        -1 -> "Mírně doleva"
        -2 -> "Doleva"
        else -> "Ostře doleva"
    }

    fun turnArrow(t: Int): String = if (t == 0) "⚑" else if (t == 4) "↑" else if (t > 0) "↱" else "↰"
}
