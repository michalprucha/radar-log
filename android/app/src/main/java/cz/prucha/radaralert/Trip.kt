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
    var altAt = 0L
    var lastFixMs = 0L
    var lat = Double.NaN
    var lon = Double.NaN
    var bearing = -1f
    val trail = ArrayList<DoubleArray>()
    private var loaded = false
    var dir: java.io.File? = null

    private fun cur(): java.io.File? = dir?.let { java.io.File(it, "trail_cur.csv") }
    fun routeFile(t: Long): java.io.File? = dir?.let { java.io.File(java.io.File(it, "trips"), "$t.csv") }

    /** Bod trasy se hned zapisuje na disk, aby přežil restart aplikace. */
    fun addPoint(lat: Double, lon: Double) {
        trail.add(doubleArrayOf(lat, lon))
        try { cur()?.appendText(String.format(java.util.Locale.US, "%.6f,%.6f\n", lat, lon)) } catch (e: Exception) {}
    }

    fun readRoute(f: java.io.File?): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        try {
            if (f != null && f.exists()) f.forEachLine { l ->
                val p = l.split(',')
                if (p.size == 2) out.add(doubleArrayOf(p[0].toDouble(), p[1].toDouble()))
            }
        } catch (e: Exception) {}
        return out
    }

    fun hasRoute(t: Long): Boolean = routeFile(t)?.let { it.exists() && it.length() > 20 } ?: false

    fun gpx(t: Long): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Radar na kolo\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>Jízda ")
        sb.append(dateText(t)).append("</name><trkseg>\n")
        for (p in readRoute(routeFile(t))) sb.append(String.format(java.util.Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"/>\n", p[0], p[1]))
        return sb.append("</trkseg></trk>\n</gpx>\n").toString()
    }

    fun hasFix(): Boolean = speed >= 0f && System.currentTimeMillis() - lastFixMs < 6000

    /** Výška jen když je čerstvá, stará hodnota by mátla. */
    fun altText(): String = if (alt.isNaN() || !hasFix() || System.currentTimeMillis() - altAt > 30000) "–" else Math.round(alt).toString()

    fun reset() {
        km = 0.0; movingMs = 0L; maxKmh = 0.0; ascent = 0.0; warns = 0
        startMs = System.currentTimeMillis()
        trail.clear()
        try { cur()?.delete() } catch (e: Exception) {}
    }

    fun load(p: SharedPreferences) {
        if (loaded) return
        loaded = true
        active = p.getBoolean("trip_active", false)
        if (active && trail.isEmpty()) trail.addAll(readRoute(cur()))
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
        if (km < 0.05 && movingMs < 10000) { try { cur()?.delete() } catch (e: Exception) {}; return }
        try {
            val d = routeFile(startMs)
            val c = cur()
            if (d != null && c != null && c.exists()) { d.parentFile?.mkdirs(); c.renameTo(d) }
        } catch (e: Exception) {}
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
        try { routeFile(t)?.delete() } catch (e: Exception) {}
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
