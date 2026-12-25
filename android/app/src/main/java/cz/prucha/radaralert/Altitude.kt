package cz.prucha.radaralert

/** Rozdíl mezi elipsoidem GPS a hladinou moře (EGM96, síť po 1°, int16 v decimetrech). V Česku asi 45 m. */
class Geoid(private val b: ByteArray) {
    private fun at(r: Int, c: Int): Double {
        val i = (r * 361 + c) * 2
        return ((b[i].toInt() shl 8) or (b[i + 1].toInt() and 0xff)) / 10.0
    }

    fun sep(lat: Double, lon: Double): Double {
        if (b.size != 181 * 361 * 2) return 0.0
        val y = (90 - lat).coerceIn(0.0, 180.0)
        val x = (lon + 180).coerceIn(0.0, 360.0)
        val r = minOf(179, y.toInt())
        val c = minOf(359, x.toInt())
        val q = y - r
        val p = x - c
        return (at(r, c) * (1 - p) + at(r, c + 1) * p) * (1 - q) + (at(r + 1, c) * (1 - p) + at(r + 1, c + 1) * p) * q
    }
}

/** Vyhlazená výška z GPS. Skok o víc než 40 m se bere, až když ho potvrdí několik měření po sobě. */
class AltFilter {
    var alt = Double.NaN
        private set
    private var jump = 0

    /** Vrací true, když výška právě skočila a rozdíl se nemá počítat do stoupání. */
    fun add(a: Double): Boolean {
        if (alt.isNaN()) { alt = a; return true }
        if (Math.abs(a - alt) > 40) {
            jump++
            if (jump < 6) return false
            alt = a
            jump = 0
            return true
        }
        jump = 0
        alt = alt * 0.7 + a * 0.3
        return false
    }

    fun reset() { alt = Double.NaN; jump = 0 }
}

/**
 * Nastoupané metry. S barometrem stačí malý práh, výška z GPS kolísá,
 * proto se víc vyhlazuje a počítá se až od většího rozdílu.
 */
class Climb {
    private var baro = false
    private var last = Double.NaN
    private var smooth = Double.NaN
    private var ext = 0.0
    private var up = false
    private var n = 0

    fun reset() { last = Double.NaN; smooth = Double.NaN; up = false; n = 0 }

    /** Další rozdíl výšky se přeskočí (výpadek, skok, jiný zdroj). */
    fun skip() { last = Double.NaN; smooth = Double.NaN; n = 0 }

    /** Vrací metry, které se mají přičíst. Ve stoje se kolísání nepočítá. */
    fun add(alt: Double, isBaro: Boolean, moving: Boolean): Double {
        if (isBaro != baro) { skip(); baro = isBaro }
        smooth = if (smooth.isNaN()) alt else smooth + (alt - smooth) * (if (baro) 0.4 else 0.1)
        n++
        val a = smooth
        val step = if (last.isNaN()) Double.NaN else a - last
        // co se změnilo ve stoje, posune i srovnávací výšku; GPS se navíc na začátku teprve ustaluje
        if (step.isNaN()) { ext = a; up = false }
        else if (!moving || (!baro && n <= 15)) ext += step
        last = a
        val t = if (baro) 3.0 else 6.0
        if (up) {
            if (a > ext) { val d = a - ext; ext = a; return d }
            if (a <= ext - t) { up = false; ext = a }
        } else {
            if (a < ext) ext = a
            else if (a - ext >= t) { val d = a - ext; ext = a; up = true; return d }
        }
        return 0.0
    }
}

/** Nejvyšší rychlost: prostřední ze tří měření po sobě, takže ji jedna chyba GPS nezkazí. */
class TopSpeed {
    private val v = ArrayList<Double>()
    fun reset() = v.clear()
    fun add(s: Double): Double {
        v.add(s)
        if (v.size > 3) v.removeAt(0)
        return if (v.size < 3) 0.0 else v.sorted()[1]
    }
}

object Gap {
    /** Výpadek GPS nad 20 s: započte se vzdušná čára. Vrací čas v pohybu v ms, nebo -1, když se nemá počítat nic. */
    fun movingMs(distM: Double, dtMs: Long, autoPause: Boolean): Long {
        if (dtMs > 1800000L || distM < 50) return -1
        val kmh = distM / (dtMs / 1000.0) * 3.6
        if (kmh > 120) return -1
        if (!autoPause || kmh >= 8) return dtMs
        // část výpadku se nejspíš stálo, čas se odhadne z 12 km/h
        return minOf(dtMs, (distM / (12 / 3.6) * 1000).toLong())
    }

    /** Výška v metrech z tlaku v hPa (standardní atmosféra). Zajímají nás jen rozdíly. */
    fun pressureAlt(hPa: Double): Double = 44330.0 * (1 - Math.pow(hPa / 1013.25, 0.190295))
}
