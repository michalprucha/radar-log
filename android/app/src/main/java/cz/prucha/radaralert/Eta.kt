package cz.prucha.radaralert

import android.content.SharedPreferences

/** Odhad času z vlastního tempa. Tempo i trasa se přepočítávají na „kilometry po rovině“. */
object Eta {
    /** 1 m nahoru se počítá jako 10 m po rovině navíc; z kopce se 2 m ubírají. */
    private const val UP = 10.0
    private const val DOWN = 2.0

    /** Délka trasy po rovině ke každému bodu. Výška se bere až od rozdílu 5 m, jinak by šum přidával kopce. */
    fun flat(pts: List<DoubleArray>, cum: DoubleArray): DoubleArray {
        val out = cum.copyOf()
        var ref = pts.firstOrNull()?.let { if (it.size > 2) it[2] else 0.0 } ?: 0.0
        var extra = 0.0
        for (i in pts.indices) {
            if (i >= cum.size) break
            val e = if (pts[i].size > 2) pts[i][2] else 0.0
            val dz = e - ref
            if (Math.abs(dz) >= 5.0) { extra += if (dz > 0) dz * UP else dz * DOWN; ref = e }
            out[i] = cum[i] + extra
        }
        return out
    }

    /** Uložená jízda má jen nastoupáno; jezdí se hlavně okruhy, takže se klesání bere stejné jako stoupání. */
    private fun flatKm(km: Double, ascent: Double) = km + ascent * (UP - DOWN) / 1000.0

    /** Tempo z posledních 10 jízd; krátké a podezřele rychlé (autem) se nepočítají. */
    fun history(p: SharedPreferences): Double? {
        val a = try { Trip.history(p) } catch (e: Exception) { return null }
            .filter { it.getLong("mov") >= 600000L && Trip.avgOf(it) > 3 && Trip.avgOf(it) <= 35 }.take(10)
        val h = a.sumOf { it.getLong("mov") / 3600000.0 }
        return if (h > 0) a.sumOf { flatKm(it.getDouble("km"), it.optDouble("up", 0.0)) } / h else null
    }

    /** first = tempo po rovině (null = zatím nevíme), second = už v něm je dnešní jízda. */
    fun speed(p: SharedPreferences): Pair<Double?, Boolean> {
        val old = history(p)
        val moving = Trip.movingMs / 1000.0
        val avg = Trip.avgKmh()
        // autem: tempo z kola nedává smysl, platí jen to dnešní
        if (Trip.active && moving >= 60 && (avg > 35 || Trip.maxKmh > 65)) return flatKm(Trip.km, Trip.ascent) / (moving / 3600.0) to true
        if (!Trip.active || moving < 300 || avg <= 3 || avg > 35) return old to false
        val now = flatKm(Trip.km, Trip.ascent) / (moving / 3600.0)
        if (old == null) return now to true
        val w = moving / (moving + 1200.0)     // 5 min pětina, 20 min polovina
        return (old * (1 - w) + now * w) to true
    }

    fun text(meters: Double, kmh: Double): String {
        val min = Math.round(meters / 1000.0 / kmh * 60).toInt()
        return String.format(java.util.Locale.US, "%d:%02d", min / 60, min % 60)
    }

    /** Celý čas trasy a tempo pro plánovač; bez historie null. */
    fun plan(p: SharedPreferences, pts: List<DoubleArray>): Pair<String, Int>? {
        val v = history(p) ?: return null
        if (pts.size < 2) return null
        val cum = DoubleArray(pts.size)
        for (i in 1 until pts.size) cum[i] = cum[i - 1] + BRouter.distM(pts[i - 1], pts[i])
        return text(flat(pts, cum).last(), v) to Math.round(v).toInt()
    }
}
