package cz.prucha.radaralert

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import org.json.JSONArray
import org.json.JSONObject

/** Zkušební porovnání: plán zamčený na startu navigace proti tomu, jak jízda opravdu jde. */
object Compare {
    var plan = Double.NaN          // s v pohybu
    private var v0 = 0.0           // tempo, ze kterého plán vznikl (km/h po rovině)
    var moved = 0.0
    private var left = 0.0         // zbytek po rovině při poslední poloze
    val samples = ArrayList<Double>()   // náskok v minutách po 30 s jízdy
    var diff = 0.0                 // náskok v s, záporný = ztráta
    var done = false
    private var lastAt = 0L
    private var version = -1
    private var nextSample = 0.0
    private var step = 30.0
    private var loaded = false

    fun reset(p: SharedPreferences?) {
        plan = Double.NaN; v0 = 0.0; moved = 0.0; left = 0.0; samples.clear(); diff = 0.0; done = false
        lastAt = 0L; version = -1; nextSample = 0.0; step = 30.0
        loaded = true
        p?.edit()?.remove("cmp_state")?.apply()
    }

    fun load(p: SharedPreferences) {
        if (loaded) return
        loaded = true
        val o = try { JSONObject(p.getString("cmp_state", null) ?: return) } catch (e: Exception) { return }
        plan = o.optDouble("plan", Double.NaN); v0 = o.optDouble("v0", 0.0); moved = o.optDouble("moved", 0.0)
        left = o.optDouble("left", 0.0); diff = o.optDouble("diff", 0.0); done = o.optBoolean("done")
        val a = o.optJSONArray("samples") ?: return
        for (i in 0 until a.length()) samples.add(a.getDouble(i))
    }

    private fun json(): JSONObject {
        val o = JSONObject().put("v0", v0).put("moved", moved).put("left", left).put("diff", diff).put("done", done)
            .put("samples", JSONArray(samples))
        if (!plan.isNaN()) o.put("plan", plan)
        return o
    }

    /** Po každé poloze, až po Nav.update. */
    fun tick(p: SharedPreferences) {
        load(p)
        if (!Nav.active || done) return
        val now = android.os.SystemClock.elapsedRealtime()
        val dt = (now - lastAt) / 1000.0
        lastAt = now
        if (dt < 30 && Trip.speed >= 3f) moved += dt
        val changed = version >= 0 && version != Nav.version
        version = Nav.version
        val v = Eta.speed(p).first ?: return
        if (v <= 0) return
        val l = Nav.flatLeftM()
        // po přepočtu se plán posune o rozdíl trasy, objížďka není ztráta
        if (changed && !plan.isNaN() && v0 > 0) plan += (l - left) / (v0 / 3.6)
        left = l
        if (plan.isNaN()) { v0 = v; plan = moved + l / (v / 3.6) }
        diff = plan - (moved + if (Nav.finished) 0.0 else l / (v / 3.6))
        if (moved >= nextSample) {
            samples.add(diff / 60)
            if (samples.size > 240) {
                val half = samples.filterIndexed { i, _ -> i % 2 == 0 }
                samples.clear(); samples.addAll(half); step *= 2
            }
            nextSample = moved + step
        }
        if (Nav.finished && moved > 60) {
            done = true
            samples.add(diff / 60)
            // výsledek patří k běžící jízdě; simulace se neukládá
            if (Trip.active && !NavSim.on) {
                val all = try { JSONObject(p.getString("cmp_hist", "{}")!!) } catch (e: Exception) { JSONObject() }
                all.put(Trip.startMs.toString(), json())
                p.edit().putString("cmp_hist", all.toString()).apply()
            }
        }
        p.edit().putString("cmp_state", json().toString()).apply()
    }

    fun saved(p: SharedPreferences, t: Long): JSONObject? =
        try { JSONObject(p.getString("cmp_hist", "{}")!!).optJSONObject(t.toString()) } catch (e: Exception) { null }

    fun hm(sec: Double): String {
        val m = Math.round(sec / 60).toInt()
        return String.format(java.util.Locale.US, "%d:%02d", m / 60, m % 60)
    }
}

/** Průběh náskoku: nahoře náskok, dole ztráta. */
class DiffView(c: Context, private val data: List<Double>) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(cv: Canvas) {
        val d = resources.displayMetrics.density
        val mid = height / 2f
        val top = Math.max(1.0, data.maxOfOrNull { Math.abs(it) } ?: 1.0)
        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        p.color = 0xFF878787.toInt()
        p.pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f)
        cv.drawPath(Path().apply { moveTo(0f, mid); lineTo(width.toFloat(), mid) }, p)
        p.pathEffect = null
        p.strokeWidth = 2.5f * d
        p.color = 0xFF1D9E75.toInt()
        val path = Path()
        for ((i, v) in data.withIndex()) {
            val x = width * i / Math.max(1, data.size - 1).toFloat()
            val y = mid - (v / top).toFloat() * (mid - 3 * d)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        cv.drawPath(path, p)
    }
}
