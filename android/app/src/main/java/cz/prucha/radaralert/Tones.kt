package cz.prucha.radaralert

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object Tones {
    val names = listOf(
        "Dvojitý tón", "Siréna", "Ostré pípání", "Hluboký bzučák",
        "Krátké pípnutí", "Stoupající tón", "Klesající tón",
        "Mírné pípání", "Rychlá čtyři pípnutí", "Střídavé pípání",
        "Sonar", "Klakson", "Stoupající trojtón", "Zvonek",
        "Pulzující bzučák", "Couvání", "Kulatý bzučák", "Auto pryč"
    )
    const val RATE = 44100
    private val DUR = doubleArrayOf(
        0.45, 0.7, 0.44, 0.45, 0.15, 0.4, 0.4,
        0.44, 0.43, 0.44, 0.7, 0.5, 0.42, 0.9,
        0.6, 0.64, 0.45, 0.66
    )

    fun duration(k: Int): Double = if (k in DUR.indices) DUR[k] else 0.45

    private fun s(x: Double) = sin(2.0 * PI * x)

    private fun beeps(t: Double, f: (Int) -> Double, on: Double, off: Double, count: Int, fade: Double): Double {
        val k = (t / (on + off)).toInt()
        val g = t - k * (on + off)
        if (k >= count || g >= on) return 0.0
        val e = smooth(min(g, on - g) / (fade * 2))
        return e * s(f(k) * t)
    }

    private fun square(t: Double, h: Int): Double {
        var v = 0.0
        var k = 1
        while (k <= h) { v += s(400.0 * k * t) / k; k += 2 }
        return v * 0.85
    }

    private fun triangle(t: Double): Double {
        var v = 0.0
        var sg = 1.0
        var k = 1
        while (k <= 7) { v += sg * s(400.0 * k * t) / (k * k); sg = -sg; k += 2 }
        return v * 1.1
    }

    private fun sample(k: Int, t: Double, dur: Double): Double = when (k) {
        1 -> s(600.0 * t + 450.0 * t * t / dur)
        2 -> beeps(t, { 2500.0 }, 0.12, 0.04, 3, 0.006)
        3 -> square(t, 5)
        4 -> s(1200.0 * t)
        5 -> s(700.0 * t + 350.0 * t * t / dur)
        6 -> s(1400.0 * t - 350.0 * t * t / dur)
        7 -> beeps(t, { 2000.0 }, 0.12, 0.04, 3, 0.008)
        8 -> beeps(t, { 2800.0 }, 0.07, 0.05, 4, 0.005)
        9 -> beeps(t, { i -> if (i % 2 == 1) 2800.0 else 2200.0 }, 0.12, 0.04, 3, 0.006)
        10 -> {
            val g = t % 0.32
            if (t < 0.64) s(1800.0 * t) * exp(-g * 14.0) else 0.0
        }
        11 -> 0.5 * (s(400.0 * t) + s(500.0 * t))
        12 -> {
            val i = min((t / 0.14).toInt(), 2)
            val g = t % 0.14
            val on = 0.11
            val f = 0.012
            if (g >= on) 0.0
            else smooth(min(g, on - g) / f) * s(doubleArrayOf(1200.0, 1600.0, 2000.0)[i] * g)
        }
        13 -> exp(-t * 5.0) * (s(2400.0 * t) + 0.6 * s(3620.0 * t)) / 1.6
        14 -> s(800.0 * t) * (0.55 + 0.45 * s(12.0 * t))
        15 -> s((if ((t / 0.08).toInt() % 2 == 1) 2300.0 else 1500.0) * t)
        16 -> triangle(t)
        17 -> {
            // klesající dvojtón: poslední auto zmizelo z radaru
            // ticho na začátku: výstup se probouzí a začátek tónu by se zadrhl
            val x = t - 0.25
            val g = if (x < 0.18) x else x - 0.18
            val on = if (x < 0.18) 0.14 else 0.18
            if (x < 0 || g >= on) 0.0 else smooth(min(g, on - g) / 0.015) * s((if (x < 0.18) 1200.0 else 800.0) * g)
        }
        else -> {
            val ts = 0.22
            if (t < ts) s(1000.0 * t) else s(1000.0 * ts + 1500.0 * (t - ts))
        }
    }

    /** 0,2 s neslyšitelného šumu; úplné ticho by některé výstupy nechalo uspané. */
    val lead: ShortArray by lazy { val r = java.util.Random(1); ShortArray(RATE / 5) { (r.nextInt(7) - 3).toShort() } }

    /** Oblý náběh a doběh, lineární hrana lupne. */
    private fun smooth(x: Double): Double { val e = max(0.0, min(1.0, x)); return e * e * (3 - 2 * e) }

    fun pcm(k: Int): ShortArray {
        val dur = duration(k)
        val n = (RATE * dur).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val env = smooth(min(t, dur - t) / 0.015)
            val v = max(-1.0, min(1.0, 0.95 * env * sample(k, t, dur)))
            out[i] = (v * 32767.0).toInt().toShort()
        }
        return out
    }
}
