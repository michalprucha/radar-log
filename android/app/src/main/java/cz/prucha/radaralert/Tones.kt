package cz.prucha.radaralert

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object Tones {
    val names = listOf(
        "Dvojitý tón", "Siréna", "Ostré pípání", "Hluboký bzučák",
        "Krátké pípnutí", "Stoupající tón", "Klesající tón"
    )
    const val RATE = 44100

    fun duration(k: Int): Double = when (k) {
        1 -> 0.7
        2 -> 0.5
        4 -> 0.15
        5, 6 -> 0.4
        else -> 0.45
    }

    fun pcm(k: Int): ShortArray {
        val dur = duration(k)
        val n = (RATE * dur).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val v: Double = when (k) {
                1 -> sin(2.0 * PI * (600.0 * t + 450.0 * t * t / dur))
                2 -> {
                    val seg = t % 0.16
                    if (seg < 0.12) sin(2.0 * PI * 2500.0 * t) else 0.0
                }
                3 -> 0.7 * (if (sin(2.0 * PI * 400.0 * t) > 0) 1.0 else -1.0)
                4 -> sin(2.0 * PI * 1200.0 * t)
                5 -> sin(2.0 * PI * (700.0 * t + 350.0 * t * t / dur))
                6 -> sin(2.0 * PI * (1400.0 * t - 350.0 * t * t / dur))
                else -> {
                    val f = if (t < 0.22) 1000.0 else 1500.0
                    sin(2.0 * PI * f * t)
                }
            }
            val env = if (i < 200 || i > n - 200) 0.5 else 1.0
            val s = max(-1.0, min(1.0, 0.95 * env * v))
            out[i] = (s * 32767.0).toInt().toShort()
        }
        return out
    }
}
