package cz.prucha.radaralert

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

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
    var lat = Double.NaN
    var lon = Double.NaN
    var bearing = -1f
    val trail = ArrayList<DoubleArray>()
    private var loaded = false

    fun hasFix(): Boolean = speed >= 0f && System.currentTimeMillis() - lastFixMs < 6000

    fun reset() {
        km = 0.0; movingMs = 0L; maxKmh = 0.0; ascent = 0.0; warns = 0
        startMs = System.currentTimeMillis()
        trail.clear()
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

    fun addHistory(p: SharedPreferences) {
        if (km < 0.05 && movingMs < 10000) return
        val old = JSONArray(p.getString("trip_hist", "[]"))
        val n = JSONArray()
        n.put(JSONObject().put("t", startMs).put("km", km).put("mov", movingMs)
            .put("max", maxKmh).put("up", ascent).put("w", warns))
        for (i in 0 until old.length()) n.put(old.get(i))
        p.edit().putString("trip_hist", n.toString()).apply()
    }

    fun history(p: SharedPreferences): List<JSONObject> {
        val a = JSONArray(p.getString("trip_hist", "[]"))
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    fun deleteHistory(p: SharedPreferences, t: Long) {
        val a = JSONArray(p.getString("trip_hist", "[]"))
        val n = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getLong("t") != t) n.put(a.get(i))
        p.edit().putString("trip_hist", n.toString()).apply()
    }

    private fun num(v: Double): String = String.format(java.util.Locale("cs"), "%.1f", v)

    fun avgOf(o: JSONObject): Double {
        val mov = o.getLong("mov")
        return if (mov > 0) o.getDouble("km") / (mov / 3600000.0) else 0.0
    }

    fun dateText(t: Long): String =
        java.text.SimpleDateFormat("d. M. yyyy HH:mm", java.util.Locale("cs")).format(java.util.Date(t))

    fun csv(p: SharedPreferences): String {
        val sb = StringBuilder("datum;km;cas v pohybu;prumer km/h;max km/h;nastoupano m;varovani\n")
        for (o in history(p)) {
            sb.append(dateText(o.getLong("t"))).append(';')
                .append(num(o.getDouble("km"))).append(';')
                .append(timeText(o.getLong("mov"))).append(';')
                .append(num(avgOf(o))).append(';')
                .append(num(o.getDouble("max"))).append(';')
                .append(Math.round(o.getDouble("up"))).append(';')
                .append(o.getInt("w")).append('\n')
        }
        return sb.toString()
    }
}
