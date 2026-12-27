package cz.prucha.radaralert

import java.io.File
import java.util.Locale

/** Uložené trasy v appce (filesDir/plans/<čas>.csv). */
object Plans {
    class Plan(val file: File, val name: String, val lengthM: Double, val ascentM: Double, val ts: Long, val profile: String, val fallback: String?)

    private fun dir(): File? = Trip.dir?.let { File(it, "plans").also { d -> d.mkdirs() } }

    private fun len(p: List<DoubleArray>): Double {
        var s = 0.0
        for (i in 1 until p.size) {
            val dy = (p[i][0] - p[i - 1][0]) * 111320.0
            val dx = (p[i][1] - p[i - 1][1]) * 111320.0 * Math.cos(Math.toRadians(p[i][0]))
            s += Math.sqrt(dx * dx + dy * dy)
        }
        return s
    }

    private fun ascent(p: List<DoubleArray>): Double {
        var up = 0.0
        var ref = if (p.isEmpty()) 0.0 else p[0][2]
        for (q in p) {
            if (q[2] - ref >= 3.0) { up += q[2] - ref; ref = q[2] }
            else if (ref - q[2] >= 3.0) ref = q[2]
        }
        return up
    }

    fun save(name: String, pts: List<DoubleArray>, cls: IntArray, profile: String, fallback: String?, lengthM: Double = -1.0, ascentM: Double = -1.0, wp: List<DoubleArray>? = null, loop: Boolean = false, rev: Boolean = false): File? {
        val d = dir() ?: return null
        val ts = System.currentTimeMillis()
        val f = File(d, "$ts.csv")
        val L = if (lengthM >= 0) lengthM else len(pts)
        val A = if (ascentM >= 0) ascentM else ascent(pts)
        val sb = StringBuilder()
        sb.append("#").append(profile).append(',').append(fallback ?: "").append(',').append(name.replace(',', ' ').replace('\n', ' '))
            .append(',').append(Math.round(L)).append(',').append(Math.round(A)).append(',').append(ts).append('\n')
        if (wp != null && wp.size >= 2) {
            sb.append("#wp,").append(if (loop) (if (rev) "2" else "1") else "0").append(',')
            sb.append(wp.joinToString("|") { String.format(Locale.US, "%.6f;%.6f", it[0], it[1]) }).append('\n')
        }
        for (i in pts.indices) {
            val p = pts[i]
            sb.append(String.format(Locale.US, "%.6f,%.6f,%.0f,%d", p[0], p[1], p[2], if (i < cls.size) cls[i] else 3))
            if (p.size > 3) sb.append(',').append(p[3].toInt())
            sb.append('\n')
        }
        f.writeText(sb.toString())
        return f
    }

    fun list(): List<Plan> {
        val d = dir() ?: return emptyList()
        val out = ArrayList<Plan>()
        for (f in d.listFiles() ?: emptyArray()) {
            if (!f.name.endsWith(".csv")) continue
            try {
                val h = f.bufferedReader().use { it.readLine() } ?: continue
                if (!h.startsWith("#")) continue
                val s = h.substring(1).split(',')
                out.add(Plan(f, s.getOrElse(2) { f.name }, s.getOrElse(3) { "0" }.toDoubleOrNull() ?: 0.0,
                    s.getOrElse(4) { "0" }.toDoubleOrNull() ?: 0.0, s.getOrElse(5) { "0" }.toLongOrNull() ?: f.lastModified(),
                    s.getOrElse(0) { "gravel" }, s.getOrNull(1)?.ifEmpty { null }))
            } catch (e: Exception) {}
        }
        return out.sortedByDescending { it.ts }
    }

    fun load(p: Plan): BRouter.Result? {
        try {
            val pts = ArrayList<DoubleArray>()
            val c = ArrayList<Int>()
            for (ln in p.file.readLines()) {
                if (ln.startsWith("#") || ln.isBlank()) continue
                val s = ln.split(',')
                if (s.size < 4) continue
                val q = doubleArrayOf(s[0].toDouble(), s[1].toDouble(), s[2].toDouble())
                pts.add(if (s.size > 4) q + s[4].toDouble() else q)
                c.add(s[3].toInt())
            }
            if (pts.size < 2) return null
            val sf = DoubleArray(4)
            for (i in 1 until pts.size) sf[c[i].coerceIn(0, 3)] += BRouter.distM(pts[i - 1], pts[i])
            return BRouter.Result(pts, p.lengthM, p.ascentM, 0.0, sf, p.profile, false, -1.0, c.toIntArray())
        } catch (e: Exception) { return null }
    }

    /** Body trasy pro úpravu (start, průjezdní, cíl) a příznak okruhu. U starších tras jen začátek a konec. */
    fun waypoints(p: Plan): Pair<List<DoubleArray>, Boolean>? {
        try {
            for (ln in p.file.readLines()) {
                if (!ln.startsWith("#wp,")) continue
                val s = ln.split(',')
                val lp = s.getOrElse(1) { "0" } != "0"
                val w = s.getOrElse(2) { "" }.split('|').mapNotNull {
                    val q = it.split(';')
                    if (q.size == 2) doubleArrayOf(q[0].toDouble(), q[1].toDouble()) else null
                }
                if (w.size >= 2) return Pair(w, lp)
            }
        } catch (e: Exception) {}
        val r = load(p) ?: return null
        val a = r.pts[0]
        val b = r.pts[r.pts.size - 1]
        return Pair(listOf(doubleArrayOf(a[0], a[1]), doubleArrayOf(b[0], b[1])), false)
    }

    /** Body, přes které se má po přepočtu ještě jet: bez startu, u okruhu s návratem na start. */
    fun stops(wp: List<DoubleArray>, loop: Boolean, rev: Boolean): List<DoubleArray> {
        if (wp.size < 2) return emptyList()
        val mid = wp.drop(1)
        return if (loop) (if (rev) mid.reversed() else mid) + listOf(wp[0]) else mid
    }

    /** Příznak z řádku #wp: "0" bez okruhu, "1" okruh, "2" otočený okruh. Null, když trasa body nemá (GPX, starší). */
    fun wpFlag(p: Plan): String? = try {
        p.file.useLines { l -> l.firstOrNull { it.startsWith("#wp,") }?.split(',')?.getOrNull(1) }
    } catch (e: Exception) { null }

    fun delete(p: Plan) { try { p.file.delete() } catch (e: Exception) {} }

    /** Import GPX: trkpt / rtept, volitelně <ele>. Vrací jméno a body. */
    fun parseGpx(txt: String): Pair<String, List<DoubleArray>>? {
        val pts = ArrayList<DoubleArray>()
        val tag = Regex("<(?:trkpt|rtept)\\b([^>]*?)(?:/>|>(.*?)</(?:trkpt|rtept)>)", RegexOption.DOT_MATCHES_ALL)
        val la = Regex("lat\\s*=\\s*\"([^\"]+)\"")
        val lo = Regex("lon\\s*=\\s*\"([^\"]+)\"")
        val el = Regex("<ele>([^<]+)</ele>")
        for (m in tag.findAll(txt)) {
            val a = m.groupValues[1]
            val lat = la.find(a)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = lo.find(a)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val ele = el.find(m.groupValues[2])?.groupValues?.get(1)?.trim()?.toDoubleOrNull() ?: 0.0
            pts.add(doubleArrayOf(lat, lon, ele))
        }
        if (pts.size < 2) return null
        val nm = Regex("<name>([^<]*)</name>").find(txt)?.groupValues?.get(1)?.trim().orEmpty()
        return Pair(if (nm.isEmpty()) "Importovaná trasa" else nm, pts)
    }
}
