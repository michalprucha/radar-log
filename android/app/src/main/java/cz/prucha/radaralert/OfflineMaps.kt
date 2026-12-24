package cz.prucha.radaralert

import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Vektorové dlaždice OpenFreeMap s offline úložištěm.
 * Podmínky OpenFreeMap pro stahování v appce: jedna oblast max 3000 dlaždic a 50 MB,
 * nejvýš 4 souběžné požadavky, vlastní User-Agent.
 */
object OfflineMaps {
    const val STYLE = "https://tiles.openfreemap.org/styles/liberty"
    const val UA = "RadarAlert/1.52 (osobni appka; offline mapy)"
    const val MAX_TILES = 3000
    private const val HOST = "https://tiles.openfreemap.org/"
    private const val VIEWED_CAP = 150L * 1024 * 1024

    var dir: File? = null

    class Area(val id: Long, val name: String, val w: Double, val s: Double, val e: Double, val n: Double, val maxZ: Int, val tiles: Int, val bytes: Long)

    private val tileRe = Regex("^https://tiles\\.openfreemap\\.org/planet/[^/]+/(\\d+)/(\\d+)/(\\d+)\\.pbf")

    private fun sub(n: String): File? = dir?.let { File(it, n).also { d -> d.mkdirs() } }
    private fun tileFile(z: Int, x: Int, y: Int): File? = sub("tiles")?.let { File(it, "${z}_${x}_${y}.pbf") }
    private fun viewedFile(z: Int, x: Int, y: Int): File? = sub("viewed")?.let { File(it, "${z}_${x}_${y}.pbf") }
    private fun miscFile(url: String): File? {
        val h = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return sub("misc")?.let { File(it, h) }
    }

    private fun fetch(url: String): ByteArray? {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", UA)
            try {
                if (c.responseCode != 200) return null
                return c.inputStream.readBytes()
            } finally { c.disconnect() }
        } catch (e: Exception) { return null }
    }

    private fun mime(url: String): String = when {
        url.endsWith(".pbf") -> "application/x-protobuf"
        url.endsWith(".png") -> "image/png"
        else -> "application/json"
    }

    private fun resp(url: String, data: ByteArray): WebResourceResponse =
        WebResourceResponse(mime(url), null, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(data))

    private fun fail(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 504, "Offline", mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(ByteArray(0)))

    /** Vrátí odpověď pro požadavky na OpenFreeMap, jinak null (necháme WebView). */
    fun intercept(url: String): WebResourceResponse? {
        if (!url.startsWith(HOST) || dir == null) return null
        try {
            val m = tileRe.find(url)
            if (m != null) {
                val z = m.groupValues[1].toInt()
                val x = m.groupValues[2].toInt()
                val y = m.groupValues[3].toInt()
                val a = tileFile(z, x, y)
                if (a != null && a.exists()) return resp(url, a.readBytes())
                val v = viewedFile(z, x, y)
                if (v != null && v.exists()) return resp(url, v.readBytes())
                val d = fetch(url) ?: return fail()
                if (v != null) { try { v.writeBytes(d) } catch (e: Exception) {}; trimViewed() }
                return resp(url, d)
            }
            val f = miscFile(url) ?: return null
            val staticRes = url.contains("/fonts/") || url.contains("/sprites/")
            if (staticRes && f.exists()) return resp(url, f.readBytes())
            val d = fetch(url)
            if (d != null) { try { f.writeBytes(d) } catch (e: Exception) {}; return resp(url, d) }
            if (f.exists()) return resp(url, f.readBytes())
            return fail()
        } catch (e: Exception) { return null }
    }

    private var trimTick = 0
    private fun trimViewed() {
        if (++trimTick % 50 != 0) return
        val d = sub("viewed") ?: return
        val fs = d.listFiles() ?: return
        var total = 0L
        for (f in fs) total += f.length()
        if (total <= VIEWED_CAP) return
        for (f in fs.sortedBy { it.lastModified() }) {
            total -= f.length()
            f.delete()
            if (total <= VIEWED_CAP * 0.8) break
        }
    }

    fun viewedBytes(): Long {
        var t = 0L
        for (f in sub("viewed")?.listFiles() ?: emptyArray()) t += f.length()
        return t
    }

    fun clearViewed() { for (f in sub("viewed")?.listFiles() ?: emptyArray()) f.delete() }

    // ---- dlaždice v oblasti ----
    fun tx(lon: Double, z: Int): Int = Math.floor((lon + 180.0) / 360.0 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    fun ty(lat: Double, z: Int): Int {
        val la = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        return Math.floor((1.0 - Math.log(Math.tan(la) + 1.0 / Math.cos(la)) / Math.PI) / 2.0 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    }

    fun count(w: Double, s: Double, e: Double, n: Double, maxZ: Int): Int {
        var t = 0
        for (z in 0..maxZ) t += (tx(e, z) - tx(w, z) + 1) * (ty(s, z) - ty(n, z) + 1)
        return t
    }

    /** Nejvyšší přiblížení (nejvýš 14), pro které se oblast vejde do limitu dlaždic. -1 = moc velká. */
    fun bestMaxZ(w: Double, s: Double, e: Double, n: Double): Int {
        for (z in 14 downTo 10) if (count(w, s, e, n, z) <= MAX_TILES) return z
        return -1
    }

    // ---- oblasti ----
    private fun areasFile(): File? = dir?.let { it.mkdirs(); File(it, "areas.json") }

    fun areas(): List<Area> {
        val f = areasFile() ?: return emptyList()
        if (!f.exists()) return emptyList()
        try {
            val a = JSONArray(f.readText())
            val out = ArrayList<Area>()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Area(o.getLong("id"), o.getString("name"), o.getDouble("w"), o.getDouble("s"), o.getDouble("e"), o.getDouble("n"),
                    o.getInt("maxZ"), o.getInt("tiles"), o.getLong("bytes")))
            }
            return out
        } catch (e: Exception) { return emptyList() }
    }

    private fun saveAreas(l: List<Area>) {
        val a = JSONArray()
        for (x in l) a.put(JSONObject().put("id", x.id).put("name", x.name).put("w", x.w).put("s", x.s).put("e", x.e).put("n", x.n)
            .put("maxZ", x.maxZ).put("tiles", x.tiles).put("bytes", x.bytes))
        areasFile()?.writeText(a.toString())
    }

    fun delete(area: Area) {
        val rest = areas().filter { it.id != area.id }
        val keep = HashSet<String>()
        for (r in rest) forEachTile(r.w, r.s, r.e, r.n, r.maxZ) { z, x, y -> keep.add("${z}_${x}_${y}") }
        forEachTile(area.w, area.s, area.e, area.n, area.maxZ) { z, x, y ->
            if (!keep.contains("${z}_${x}_${y}")) tileFile(z, x, y)?.delete()
        }
        saveAreas(rest)
    }

    private fun forEachTile(w: Double, s: Double, e: Double, n: Double, maxZ: Int, fn: (Int, Int, Int) -> Unit) {
        for (z in 0..maxZ) {
            for (x in tx(w, z)..tx(e, z)) for (y in ty(n, z)..ty(s, z)) fn(z, x, y)
        }
    }

    @Volatile var cancel = false

    /** Stažení oblasti. Volat mimo hlavní vlákno. Vrací null při úspěchu, jinak text chyby. */
    fun download(name: String, w: Double, s: Double, e: Double, n: Double, maxZ: Int, progress: (Int, Int, Long) -> Unit): String? {
        cancel = false
        // 1) styl, sprity, písma, tilejson, aby šla mapa i bez signálu
        val styleTxt = fetch(STYLE) ?: return "Nepodařilo se stáhnout styl mapy (internet?)"
        miscFile(STYLE)?.writeBytes(styleTxt)
        val st = JSONObject(String(styleTxt))
        val extra = ArrayList<String>()
        val sp = st.optString("sprite")
        if (sp.isNotEmpty()) for (suf in listOf(".json", ".png", "@2x.json", "@2x.png")) extra.add(sp + suf)
        val glyphs = st.optString("glyphs")
        val fonts = LinkedHashSet<String>()
        val layers = st.optJSONArray("layers")
        if (layers != null) for (i in 0 until layers.length()) {
            val tf = layers.getJSONObject(i).optJSONObject("layout")?.optJSONArray("text-font") ?: continue
            val l = ArrayList<String>()
            for (j in 0 until tf.length()) l.add(tf.getString(j))
            fonts.add(l.joinToString(","))
        }
        if (glyphs.isNotEmpty()) for (f in fonts) for (r in listOf("0-255", "256-511", "8192-8447")) {
            extra.add(glyphs.replace("{fontstack}", android.net.Uri.encode(f)).replace("{range}", r))
        }
        var tileUrl: String? = null
        val srcs = st.optJSONObject("sources")
        var vsrc: JSONObject? = null
        if (srcs != null) {
            val it = srcs.keys()
            while (it.hasNext()) {
                val o = srcs.optJSONObject(it.next()) ?: continue
                if (o.optString("type") == "vector") { vsrc = o; break }
            }
        }
        val tj = vsrc?.optString("url").orEmpty()
        if (tj.isNotEmpty()) {
            val b = fetch(tj) ?: return "Nepodařilo se stáhnout popis dlaždic"
            miscFile(tj)?.writeBytes(b)
            tileUrl = JSONObject(String(b)).optJSONArray("tiles")?.optString(0)
        }
        if (tileUrl.isNullOrEmpty()) return "Styl mapy nemá zdroj dlaždic"
        for (u in extra) {
            if (cancel) return "Zrušeno"
            val b = fetch(u)
            if (b != null) miscFile(u)?.writeBytes(b)
        }
        // 2) dlaždice
        val list = ArrayList<IntArray>()
        forEachTile(w, s, e, n, maxZ) { z, x, y -> list.add(intArrayOf(z, x, y)) }
        val total = list.size
        val done = AtomicInteger(0)
        val bytes = AtomicLong(0)
        val failed = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(4)
        for (t in list) {
            pool.execute {
                if (cancel) return@execute
                val f = tileFile(t[0], t[1], t[2])
                if (f != null && f.exists()) {
                    bytes.addAndGet(f.length())
                } else {
                    val url = tileUrl.replace("{z}", t[0].toString()).replace("{x}", t[1].toString()).replace("{y}", t[2].toString())
                    var d = fetch(url)
                    if (d == null && !cancel) d = fetch(url)
                    if (d != null && f != null) { f.writeBytes(d); bytes.addAndGet(d.size.toLong()) } else failed.incrementAndGet()
                }
                progress(done.incrementAndGet(), total, bytes.get())
            }
        }
        pool.shutdown()
        pool.awaitTermination(2, TimeUnit.HOURS)
        if (cancel) return "Zrušeno"
        if (failed.get() > total / 10) return "Nepodařilo se stáhnout ${failed.get()} dlaždic z $total. Zkus to znovu s lepším signálem."
        val all = areas().toMutableList()
        all.add(Area(System.currentTimeMillis(), name, w, s, e, n, maxZ, total, bytes.get()))
        saveAreas(all)
        return null
    }
}

class OfflineClient : android.webkit.WebViewClient() {
    override fun shouldInterceptRequest(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): WebResourceResponse? {
        val u = request?.url?.toString() ?: return null
        return OfflineMaps.intercept(u)
    }
}
