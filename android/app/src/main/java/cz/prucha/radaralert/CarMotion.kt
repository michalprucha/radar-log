package cz.prucha.radaralert

/** Plynulý pohyb aut: každé se sleduje zvlášť, mezi skoky radaru (3 m) pokračuje svou rychlostí. Stejný výpočet je v map.html a na iPhonu. */
class CarMotion {
    /** m poloha v metrech, label poslední údaj radaru, age a gone sekundy od objevení a zmizení (gone 0 = je vidět). */
    class Shown(val m: Float, val label: Int, val age: Float, val gone: Float, val near: Boolean)
    private class Car(var m: Double, var t: Long) {
        var v = 0.0; var e = 0.0; var ev = 0.0
        val hist = ArrayDeque<Pair<Long, Double>>().also { it.add(Pair(t, m)) }
        val born = t; var seen = t; var out = 0L; var near = false
    }
    private var cars = ArrayList<Car>()
    private var last = Long.MIN_VALUE / 2

    /** Poloha a rychlost: údaj radaru, posun rychlostí nejvýš o 5 m a tlumené vyrovnání odchylky. */
    private fun at(c: Car, t: Long): Pair<Double, Double> {
        val d = (t - c.t) / 1000.0
        val k = c.ev + 3 * c.e
        val x = Math.exp(-3 * d)
        val s = c.v * d
        val lim = Math.abs(s) > 5
        return Pair(c.m + s.coerceIn(-5.0, 5.0) + (c.e + k * d) * x, (if (lim) 0.0 else c.v) + (c.ev - 3 * k * d) * x)
    }

    fun set(a: IntArray, t: Long) {
        if (t - last > 1500) cars.clear()
        last = t
        val pairs = ArrayList<Triple<Double, Car, Int>>()
        for (c in cars) if (c.out == 0L) {
            val m = at(c, t).first
            for (j in a.indices) { val d = Math.abs(a[j] - m); if (d <= 15) pairs.add(Triple(d, c, j)) }
        }
        val usedC = HashSet<Car>()
        val usedA = HashSet<Int>()
        for ((_, c, j) in pairs.sortedBy { it.first }) {
            if (c in usedC || j in usedA) continue
            usedC.add(c); usedA.add(j)
            c.seen = t
            val x = a[j].toDouble()
            if (x == c.m) continue
            val (pm, pv) = at(c, t)
            // rychlost z posledních 7 skoků, jeden skok je moc hrubý
            c.hist.add(Pair(t, x))
            if (c.hist.size > 7) c.hist.removeFirst()
            val h = c.hist.first()
            c.v = ((x - h.second) / Math.max(0.1, (t - h.first) / 1000.0)).coerceIn(-45.0, 15.0)
            c.e = pm - x; c.ev = pv - c.v; c.m = x; c.t = t
        }
        // auto u kola projelo hned, vzdálenému se odpustí krátký výpadek
        for (c in cars) if (c.out == 0L && c !in usedC && (c.m <= 10 || t - c.seen > 300)) { c.out = t; c.near = c.m <= 20 }
        for (j in a.indices) if (j !in usedA) cars.add(Car(a[j].toDouble(), t))
        cars.removeAll { it.out != 0L && t - it.out >= 600 }
    }

    /** Nejbližší první. */
    fun shown(t: Long): List<Shown> = cars.map { c ->
        Shown(at(c, t).first.toFloat(), c.m.toInt(), (t - c.born) / 1000f, if (c.out == 0L) 0f else Math.max(1L, t - c.out) / 1000f, c.near)
    }.sortedBy { it.m }
}
