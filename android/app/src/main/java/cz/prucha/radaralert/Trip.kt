package cz.prucha.radaralert

import android.content.SharedPreferences

object Trip {
    var active = false
    var startMs = 0L
    var km = 0.0
    var movingMs = 0L
    var maxKmh = 0.0
    var ascent = 0.0
    var warns = 0
    var speed = -1f
    var alt = Double.NaN
    var lastFixMs = 0L
    private var loaded = false

    fun hasFix(): Boolean = speed >= 0f && System.currentTimeMillis() - lastFixMs < 6000

    fun reset() {
        km = 0.0; movingMs = 0L; maxKmh = 0.0; ascent = 0.0; warns = 0
        startMs = System.currentTimeMillis()
    }

    fun load(p: SharedPreferences) {
        if (loaded) return
        loaded = true
        active = p.getBoolean("trip_active", false)
        startMs = p.getLong("trip_start", 0L)
        km = p.getFloat("trip_km", 0f).toDouble()
        movingMs = p.getLong("trip_moving", 0L)
        maxKmh = p.getFloat("trip_max", 0f).toDouble()
        ascent = p.getFloat("trip_ascent", 0f).toDouble()
        warns = p.getInt("trip_warns", 0)
    }

    fun save(p: SharedPreferences) {
        p.edit()
            .putBoolean("trip_active", active)
            .putLong("trip_start", startMs)
            .putFloat("trip_km", km.toFloat())
            .putLong("trip_moving", movingMs)
            .putFloat("trip_max", maxKmh.toFloat())
            .putFloat("trip_ascent", ascent.toFloat())
            .putInt("trip_warns", warns)
            .apply()
    }

    fun kmText(): String = String.format(java.util.Locale("cs"), "%.1f", km)

    fun timeText(ms: Long = movingMs): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%02d:%02d", m, sec)
    }

    fun avgKmh(): Double = if (movingMs > 0) km / (movingMs / 3600000.0) else 0.0
}
