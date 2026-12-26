package cz.prucha.radaralert

/** Po napojení přepočtu odřízne „ocásek“: konec nového úseku, po kterém se původní trasa hned vrací. */
object Spur {
    class Joined(val pts: List<DoubleArray>, val cls: IntArray, val cutM: Double)

    private const val M = 111320.0

    /** leg končí v bodě rest[0]; rest je zbytek původní trasy. */
    fun join(leg: List<DoubleArray>, legCls: IntArray, rest: List<DoubleArray>, restCls: IntArray): Joined {
        val plain = { Joined(leg + rest.drop(1), legCls + restCls.copyOfRange(1, restCls.size), 0.0) }
        if (leg.size < 2 || rest.size < 2) return plain()
        val cl = DoubleArray(leg.size)
        for (i in 1 until leg.size) cl[i] = cl[i - 1] + dist(leg[i - 1], leg[i])
        val cr = DoubleArray(rest.size)
        for (i in 1 until rest.size) cr[i] = cr[i - 1] + dist(rest[i - 1], rest[i])
        var a = cl[leg.size - 1]   // místo na novém úseku, kam až se zbytek vrátil
        var b = 0.0                // totéž na zbytku
        var k = 0
        var d = 5.0
        while (d <= minOf(cr[rest.size - 1], 1500.0)) {
            while (k < rest.size - 2 && cr[k + 1] < d) k++
            val q = at(rest, cr, k, d)
            var best = Double.MAX_VALUE
            var pos = a
            for (i in 0 until leg.size - 1) {
                if (cl[i] > a + 3.0 || cl[i + 1] < a - 60.0) continue
                val s = project(q, leg[i], leg[i + 1])
                val p = cl[i] + s.second * (cl[i + 1] - cl[i])
                if (p <= a + 3.0 && s.first < best) { best = s.first; pos = p }
            }
            if (best > 12.0) break
            a = minOf(a, pos)
            b = d
            d += 5.0
        }
        if (cl[leg.size - 1] - a < 30.0) return plain()
        var n = 0
        while (n < leg.size - 1 && cl[n] < a - 1.0) n++
        var m = 0
        while (m < rest.size - 1 && cr[m] <= b + 1.0) m++
        val cut = at(leg, cl, maxOf(0, n - 1), a)
        val out = ArrayList<DoubleArray>(leg.subList(0, n))
        val joint = leg[n].copyOf()
        joint[0] = cut[0]
        joint[1] = cut[1]
        // pokyn v místě řezu patřil k ocásku, nový se určí z úhlu
        if (joint.size > 3) {
            var t = 0
            if (n > 0) {
                var turn = bearing(joint, rest[m]) - bearing(leg[n - 1], joint)
                while (turn > 180) turn -= 360.0
                while (turn < -180) turn += 360.0
                val x = Math.abs(turn)
                if (x >= 45) t = (if (x < 75) 1 else if (x < 130) 2 else 3) * (if (turn > 0) 1 else -1)
            }
            joint[3] = t.toDouble()
        }
        out.add(joint)
        out.addAll(rest.subList(m, rest.size))
        val c = legCls.copyOfRange(0, n + 1) + restCls.copyOfRange(m, restCls.size)
        return Joined(out, c, cl[leg.size - 1] - a)
    }

    private fun dist(a: DoubleArray, b: DoubleArray): Double =
        Math.hypot((b[1] - a[1]) * M * Math.cos(Math.toRadians(a[0])), (b[0] - a[0]) * M)

    private fun bearing(a: DoubleArray, b: DoubleArray): Double =
        Math.toDegrees(Math.atan2((b[1] - a[1]) * Math.cos(Math.toRadians(a[0])), b[0] - a[0]))

    private fun at(p: List<DoubleArray>, cum: DoubleArray, i: Int, d: Double): DoubleArray {
        val len = cum[i + 1] - cum[i]
        val f = if (len < 0.01) 0.0 else ((d - cum[i]) / len).coerceIn(0.0, 1.0)
        return doubleArrayOf(p[i][0] + (p[i + 1][0] - p[i][0]) * f, p[i][1] + (p[i + 1][1] - p[i][1]) * f)
    }

    /** Vzdálenost bodu od úsečky a poměrné místo na ní. */
    private fun project(q: DoubleArray, a: DoubleArray, b: DoubleArray): Pair<Double, Double> {
        val cos = Math.cos(Math.toRadians(a[0]))
        val bx = (b[1] - a[1]) * M * cos
        val by = (b[0] - a[0]) * M
        val px = (q[1] - a[1]) * M * cos
        val py = (q[0] - a[0]) * M
        val l2 = bx * bx + by * by
        val t = if (l2 < 1e-6) 0.0 else ((px * bx + py * by) / l2).coerceIn(0.0, 1.0)
        return Pair(Math.hypot(px - t * bx, py - t * by), t)
    }
}
