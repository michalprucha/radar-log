package cz.prucha.radaralert

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Hledání míst přes Nominatim (OpenStreetMap). Jen na stisk tlačítka, ne při psaní. */
object Geocoder {
    class Hit(val label: String, val short: String, val lat: Double, val lon: Double)

    fun search(q: String, near: DoubleArray?): List<Hit> {
        var u = "https://nominatim.openstreetmap.org/search?format=json&limit=6&accept-language=cs&q=" + URLEncoder.encode(q, "UTF-8")
        if (near != null) {
            u += String.format(Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f&bounded=0", near[1] - 1.5, near[0] + 1.0, near[1] + 1.5, near[0] - 1.0)
        }
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("User-Agent", "RadarAlert/1.50 (osobni appka)")
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP " + c.responseCode)
            val a = JSONArray(c.inputStream.bufferedReader().readText())
            val out = ArrayList<Hit>()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val dn = o.optString("display_name")
                val parts = dn.split(", ")
                out.add(Hit(if (dn.length > 90) dn.take(88) + "…" else dn, parts.take(2).joinToString(", "), o.getString("lat").toDouble(), o.getString("lon").toDouble()))
            }
            return out
        } finally { c.disconnect() }
    }
}
