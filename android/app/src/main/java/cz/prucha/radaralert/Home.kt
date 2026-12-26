package cz.prucha.radaralert

import android.content.SharedPreferences
import java.util.Locale

/** Domov: poloha uložená jen v telefonu, typ trasy domů a ukazatel směru bez internetu. */
object Home {
    const val NAME = "Domů"
    const val NEAR_M = 100.0
    val PROFS = listOf("gravel" to "trekking", "fastbike" to null, "trekking" to null,
        "fastbike-lowtraffic" to "trekking", "fastbike-verylowtraffic" to "trekking", "safety" to "trekking", "mtb" to "trekking")
    val PROF_NAMES = listOf("Gravel", "Silnice", "Trek", "Klidné", "Velmi klidné", "Bezpečné", "MTB")

    var pos: DoubleArray? = null
        private set
    var prof = 0
        private set

    /** Bez internetu: místo trasy se ukazuje směr a vzdálenost vzdušnou čarou. */
    var guide = false

    fun load(p: SharedPreferences) {
        val s = (p.getString("home", "") ?: "").split(',')
        val la = s.getOrNull(0)?.toDoubleOrNull()
        val lo = s.getOrNull(1)?.toDoubleOrNull()
        pos = if (la != null && lo != null) doubleArrayOf(la, lo) else null
        prof = p.getInt("homeProf", 0).coerceIn(0, PROFS.size - 1)
    }

    fun save(p: SharedPreferences, lat: Double, lon: Double) {
        pos = doubleArrayOf(lat, lon)
        p.edit().putString("home", String.format(Locale.US, "%.6f,%.6f", lat, lon)).apply()
    }

    fun saveProf(p: SharedPreferences, i: Int) {
        prof = i
        p.edit().putInt("homeProf", i).apply()
    }

    fun clear(p: SharedPreferences) {
        pos = null
        guide = false
        p.edit().remove("home").apply()
    }

    fun distM(lat: Double, lon: Double): Double = pos?.let { BRouter.distM(doubleArrayOf(lat, lon), it) } ?: 0.0

    /** Azimut k domovu, 0 = sever. */
    fun bearing(lat: Double, lon: Double): Double {
        val h = pos ?: return 0.0
        val dx = (h[1] - lon) * Math.cos(Math.toRadians((lat + h[0]) / 2))
        return Math.toDegrees(Math.atan2(dx, h[0] - lat))
    }

    /** Kam ukazuje šipka vůči směru jízdy, -180 až 180. */
    fun relative(lat: Double, lon: Double, course: Double): Double {
        var d = bearing(lat, lon) - course
        while (d > 180) d -= 360
        while (d < -180) d += 360
        return d
    }

    fun side(rel: Double): String {
        val a = Math.abs(rel)
        return when {
            a < 25 -> "rovně"
            a > 145 -> "za tebou"
            else -> (if (a < 65) "šikmo " else if (a > 115) "vzadu " else "") + (if (rel > 0) "vpravo" else "vlevo")
        }
    }

    /** Navigace domů běží: při sjetí z trasy se počítá znovu rovnou domů. */
    fun navigating(): Boolean = Nav.active && Nav.name == NAME && Nav.pts.isNotEmpty() && pos?.let { BRouter.distM(Nav.pts[Nav.pts.size - 1], it) < 1000 } == true

    fun route(me: DoubleArray, i: Int = prof): BRouter.Result {
        val h = pos ?: throw IllegalStateException("Domov není nastavený")
        return BRouter.route(listOf(me, h), PROFS[i].first, PROFS[i].second)
    }

    /** Chyba spojení (ne odpověď serveru, že trasa nejde). */
    fun offline(e: Exception): Boolean = e is java.io.IOException && e.message?.startsWith("HTTP") != true
}
