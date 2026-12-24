package cz.prucha.radaralert

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Klient pro BRouter (veřejný server brouter.de). Jen sítě a parsování, bez UI. */
object BRouter {
    const val SERVER = "https://brouter.de/brouter"

    class Result(
        val pts: List<DoubleArray>,      // lat, lon, ele
        val lengthM: Double,
        val ascentM: Double,
        val timeS: Double,
        val surface: DoubleArray,        // metry: asfalt, štěrk, terén, neznámé
        val profile: String,
        val fellBack: Boolean
    )

    /** wp: lat, lon dvojice (start, případně body mezi, cíl). */
    fun route(wp: List<DoubleArray>, profile: String, fallback: String?): Result {
        try {
            return call(wp, profile, false)
        } catch (e: java.io.IOException) {
            if (fallback == null || e is java.net.UnknownHostException || e is java.net.SocketTimeoutException) throw e
            return call(wp, fallback, true)
        }
    }

    private fun call(wp: List<DoubleArray>, profile: String, fb: Boolean): Result {
        val ll = wp.joinToString("|") { String.format(Locale.US, "%.6f,%.6f", it[1], it[0]) }
        val url = URL("$SERVER?lonlats=$ll&profile=$profile&alternativeidx=0&format=geojson")
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 45000
        c.setRequestProperty("User-Agent", "RadarAlert/1.44 (osobni appka)")
        try {
            val code = c.responseCode
            if (code != 200) {
                val msg = try { c.errorStream?.bufferedReader()?.readText()?.take(160) } catch (e: Exception) { null }
                throw java.io.IOException("HTTP $code ${msg ?: ""}".trim())
            }
            val txt = c.inputStream.bufferedReader().readText()
            return parse(txt, profile, fb)
        } finally { c.disconnect() }
    }

    fun parse(txt: String, profile: String, fb: Boolean): Result {
        val f = JSONObject(txt).getJSONArray("features").getJSONObject(0)
        val pr = f.getJSONObject("properties")
        val co = f.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = ArrayList<DoubleArray>(co.length())
        for (i in 0 until co.length()) {
            val p = co.getJSONArray(i)
            pts.add(doubleArrayOf(p.getDouble(1), p.getDouble(0), if (p.length() > 2) p.getDouble(2) else 0.0))
        }
        fun num(k: String): Double = pr.optString(k, "0").toDoubleOrNull() ?: 0.0
        val sf = DoubleArray(4)
        val m = pr.optJSONArray("messages")
        if (m != null) {
            for (i in 1 until m.length()) {
                val r = m.getJSONArray(i)
                if (r.length() < 10) continue
                val d = r.optString(3).toDoubleOrNull() ?: continue
                sf[classify(r.optString(9))] += d
            }
        }
        return Result(pts, num("track-length"), num("filtered ascend"), num("total-time"), sf, profile, fb)
    }

    /** 0 asfalt, 1 štěrk, 2 terén, 3 neznámé */
    fun classify(tags: String): Int {
        val t = HashMap<String, String>()
        for (p in tags.split(' ')) { val i = p.indexOf('='); if (i > 0) t[p.substring(0, i)] = p.substring(i + 1) }
        val s = t["surface"]
        if (s != null) {
            return when (s) {
                "asphalt", "paved", "concrete", "concrete:plates", "concrete:lanes", "paving_stones", "sett", "cobblestone", "metal", "wood" -> 0
                "gravel", "fine_gravel", "compacted", "unpaved", "pebblestone", "rock" -> 1
                "dirt", "ground", "grass", "sand", "earth", "mud", "grass_paver", "woodchips" -> 2
                else -> 3
            }
        }
        return when (t["highway"]) {
            "motorway", "trunk", "primary", "secondary", "tertiary", "residential", "unclassified", "living_street", "service", "cycleway", "primary_link", "secondary_link", "tertiary_link" -> 0
            "track" -> when (t["tracktype"]) { "grade1" -> 0; "grade2" -> 1; "grade3", "grade4", "grade5" -> 2; else -> 3 }
            "path", "bridleway", "footway", "pedestrian", "steps" -> 2
            else -> 3
        }
    }

    fun gpx(name: String, pts: List<DoubleArray>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Radar na kolo\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("<trk><name>").append(name).append("</name><trkseg>\n")
        for (p in pts) sb.append(String.format(Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.0f</ele></trkpt>\n", p[0], p[1], p[2]))
        sb.append("</trkseg></trk></gpx>\n")
        return sb.toString()
    }
}
