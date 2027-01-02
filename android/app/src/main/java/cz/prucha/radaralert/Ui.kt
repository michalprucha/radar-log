package cz.prucha.radaralert

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Barvy podle Material 3, tmavá a světlá sada. */
class Pal(val dark: Boolean) {
    private fun c(l: Long, d: Long): Int = (if (dark) d else l).toInt()
    val bg = c(0xFFF8F9FF, 0xFF111418)
    val c = c(0xFFECEEF6, 0xFF1D2024)
    val h = c(0xFFE3E6EF, 0xFF2A2D33)
    val t = c(0xFF191C20, 0xFFE1E2E8)
    val s = c(0xFF43474E, 0xFFC3C7CF)
    val p = c(0xFF0B5FB0, 0xFFA0CAFD)
    val op = c(0xFFFFFFFF, 0xFF003258)
    val pc = c(0xFFD1E4FF, 0xFF194975)
    val opc = c(0xFF001D36, 0xFFD1E4FF)
    val sc = c(0xFFD3E2F8, 0xFF3B4858)
    val osc = c(0xFF101C2B, 0xFFD7E3F7)
    val e = c(0xFFBA1A1A, 0xFFFFB4AB)
    val oe = c(0xFFFFFFFF, 0xFF690005)
    val ec = c(0xFFFFDAD6, 0xFF93000A)
    val oec = c(0xFF410002, 0xFFFFDAD6)
    val g = c(0xFF1B6B36, 0xFF8FDB9C)
    val gc = c(0xFFC2F0CA, 0xFF14512A)
    val ogc = c(0xFF06260F, 0xFFB9F4C1)
    val o = c(0xFF8A4A00, 0xFFFFB877)
    val oc = c(0xFFFFDCC0, 0xFF693C00)
    val ooc = c(0xFF2D1600, 0xFFFFDCC0)
    val ol = c(0xFFC3C6CF, 0xFF43474E)
    val alert = 0xFFB3000F.toInt()
    val alertNav = 0xFF8C000B.toInt()
    val nav = 0xFF00468A.toInt()
}

fun Context.px(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** Zaoblená plocha, rohy v dp: levý horní, pravý horní, pravý dolní, levý dolní. */
fun Context.shape(color: Int, a: Int, b: Int = a, c: Int = a, d: Int = a, stroke: Int = 0): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    val r = floatArrayOf(px(a).toFloat(), px(a).toFloat(), px(b).toFloat(), px(b).toFloat(), px(c).toFloat(), px(c).toFloat(), px(d).toFloat(), px(d).toFloat())
    g.cornerRadii = r
    if (stroke != 0) g.setStroke(px(1), stroke)
    return g
}

fun ripple(d: GradientDrawable, fg: Int): RippleDrawable {
    val mask = GradientDrawable()
    mask.setColor(Color.WHITE)
    d.cornerRadii?.let { mask.cornerRadii = it }
    return RippleDrawable(ColorStateList.valueOf(Color.argb(40, Color.red(fg), Color.green(fg), Color.blue(fg))), d, mask)
}

fun Context.icon(res: Int, color: Int): ImageView {
    val v = ImageView(this)
    v.setImageResource(res)
    v.imageTintList = ColorStateList.valueOf(color)
    v.scaleType = ImageView.ScaleType.FIT_CENTER
    return v
}

/** Sloupec, který se na tabletu neroztáhne přes určenou šířku. */
class MaxCol(c: Context, private val maxDp: Int = 640) : LinearLayout(c) {
    init { orientation = VERTICAL }
    override fun onMeasure(w: Int, h: Int) {
        val mx = context.px(maxDp)
        val s = MeasureSpec.getSize(w)
        if (MeasureSpec.getMode(w) != MeasureSpec.UNSPECIFIED && s > mx) super.onMeasure(MeasureSpec.makeMeasureSpec(mx, MeasureSpec.EXACTLY), h)
        else super.onMeasure(w, h)
    }
}

/** Tlačítko s ikonou a textem uprostřed. */
class MBtn(c: Context) : LinearLayout(c) {
    private val iv = ImageView(c)
    private val tx = TextView(c)
    private var key = ""
    var text: CharSequence
        get() = tx.text
        set(v) { if (tx.text.toString() != v.toString()) tx.text = v }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(c.px(12), 0, c.px(12), 0)
        minimumHeight = c.px(48)
        tx.textSize = 16f
        tx.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        tx.maxLines = 1
        tx.ellipsize = android.text.TextUtils.TruncateAt.END
        iv.visibility = GONE
        addView(iv, LayoutParams(c.px(22), c.px(22)).also { it.rightMargin = c.px(8) })
        addView(tx)
    }

    fun style(bg: Int, fg: Int, icon: Int = 0, radius: Int = 28, stroke: Int = 0): MBtn {
        val k = "$bg,$fg,$icon,$radius,$stroke"
        if (k == key) return this
        key = k
        background = ripple(context.shape(bg, radius, stroke = stroke), fg)
        tx.setTextColor(fg)
        if (icon != 0) {
            iv.setImageResource(icon)
            iv.imageTintList = ColorStateList.valueOf(fg)
            iv.visibility = VISIBLE
        } else iv.visibility = GONE
        return this
    }
}

/** Přepínač podle Material 3. */
class MSwitch(c: Context, private val pal: Pal) : View(c) {
    var on = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.px(52), context.px(32))
    override fun onDraw(cv: Canvas) {
        val d = resources.displayMetrics.density
        val r = RectF(d, d, width - d, height - d)
        p.style = Paint.Style.FILL
        p.color = if (on) pal.p else pal.h
        cv.drawRoundRect(r, 15 * d, 15 * d, p)
        if (!on) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2 * d
            p.color = pal.s
            cv.drawRoundRect(r, 15 * d, 15 * d, p)
            p.style = Paint.Style.FILL
            cv.drawCircle(16 * d, 16 * d, 8 * d, p)
        } else {
            p.color = pal.op
            cv.drawCircle(36 * d, 16 * d, 12 * d, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2 * d
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = pal.p
            val a = Path()
            a.moveTo(31.5f * d, 16.5f * d); a.lineTo(34.7f * d, 19.5f * d); a.lineTo(40.5f * d, 12.8f * d)
            cv.drawPath(a, p)
        }
    }
}

/** Kolo a oblouky radaru za ním. */
class HeroView(c: Context) : View(c) {
    private var disc = Color.GRAY
    private var arrow = Color.WHITE
    private var on = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun set(d: Int, a: Int, o: Boolean) { disc = d; arrow = a; on = o; invalidate() }
    override fun onDraw(cv: Canvas) {
        val k = minOf(width / 220f, height / 150f)
        val cx = width / 2f
        val cy = 32 * k
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 6 * k
        p.color = disc
        val al = if (on) intArrayOf(242, 153, 89) else intArrayOf(80, 55, 35)
        for (i in 0..2) {
            val r = (46 + 23 * i) * k
            p.alpha = al[i]
            cv.drawArc(RectF(cx - r, cy + 4 * k - r, cx + r, cy + 4 * k + r), 47f, 86f, false, p)
        }
        p.alpha = 255
        p.style = Paint.Style.FILL
        cv.drawCircle(cx, cy, 28 * k, p)
        drawArrow(cv, p, cx, cy, k, arrow)
    }

    companion object {
        fun drawArrow(cv: Canvas, p: Paint, cx: Float, cy: Float, k: Float, col: Int) {
            val a = Path()
            a.moveTo(cx, cy - 16 * k); a.lineTo(cx + 13 * k, cy + 13 * k); a.lineTo(cx, cy + 6 * k); a.lineTo(cx - 13 * k, cy + 13 * k)
            a.close()
            p.style = Paint.Style.FILL
            p.color = col
            cv.drawPath(a, p)
        }
    }
}

/** Plynulý náběh 0 až 1 mezi časy a a b. */
fun ramp(t: Float, a: Float, b: Float): Float { val x = ((t - a) / (b - a)).coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

/** Silnice s kolem a autem, auto se posouvá podle vzdálenosti (0 až 140 m). */
class RoadView(c: Context, var red: Int) : View(c) {
    private var end = 0f            // čas závěru v sekundách, 0 = auto je vidět
    private var passed = false
    fun end(t: Float, near: Boolean) { end = t; passed = near; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cars = CarMotion()
    fun dist(m: IntArray) { cars.set(m, android.os.SystemClock.uptimeMillis()); invalidate() }
    override fun onDraw(cv: Canvas) {
        val h = height.toFloat()
        // na velkém tabletu roste silnice i auta s obrazovkou
        val k = (h / 300f).coerceIn(0.5f, maxOf(2f, minOf(h / 480f, width / 400f)))
        val cx = width / 2f
        val far = 70 * k
        val near = minOf(170 * k, cx - 4 * k)
        fun half(y: Float) = far + (near - far) * y / h
        val all = cv.saveLayerAlpha(0f, 0f, width.toFloat(), h, (255 * (if (passed) 1 - ramp(end, 0.45f, 0.8f) else 1f)).toInt())
        p.style = Paint.Style.FILL
        p.color = Color.argb(36, 255, 255, 255)
        val r = Path()
        r.moveTo(cx - far, 0f); r.lineTo(cx + far, 0f); r.lineTo(cx + near, h); r.lineTo(cx - near, h); r.close()
        cv.drawPath(r, p)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 5 * k
        p.color = Color.argb(150, 255, 255, 255)
        var y = 8 * k
        while (y < h - 16 * k) { cv.drawLine(cx, y, cx, minOf(y + 20 * k, h - 8 * k), p); y += 42 * k }
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        val me = cx + half(38 * k) / 2
        cv.drawCircle(me, 38 * k, 28 * k, p)
        HeroView.drawArrow(cv, p, me, 38 * k, k, red)
        // auto jede v levém pruhu a s přiblížením se zmenšuje podle perspektivy
        val seen = cars.shown(android.os.SystemClock.uptimeMillis())
        val room = (h - 152 * k).coerceAtLeast(0f)
        // nejbližší se kreslí poslední, ať je navrchu
        val layer = if (end > 0f && !passed) cv.saveLayerAlpha(0f, 0f, width.toFloat(), h, (255 * (1 - ramp(end, 0f, 0.5f))).toInt()) else -1
        for (i in seen.indices.reversed()) {
            val s = seen[i]
            val at = 60 * k + room * (s.m / 140f).coerceIn(0f, 1f)
            // projeté auto odjede nahoru za jezdce, ztracené v dálce vybledne
            val away = if (passed) ramp(end, 0f, 0.6f) else if (s.near) ramp(s.gone, 0f, 0.6f) else 0f
            val top = at - (at + 100 * k) * away
            val a = ramp(s.age, 0f, 0.25f) * (if (s.near) 1f else 1 - ramp(s.gone, 0f, 0.5f))
            val own = if (a < 1f) cv.saveLayerAlpha(0f, 0f, width.toFloat(), h, (255 * a).toInt()) else -1
            val hw = half(top + 41 * k)
            val c = minOf(k, hw * 0.86f / 88)
            p.style = Paint.Style.FILL
            p.color = red
            cv.drawRoundRect(RectF(cx - hw / 2 - 47 * c, top - 3 * c, cx - hw / 2 + 47 * c, top + 85 * c), 24 * c, 24 * c, p)
            drawCar(cv, p, cx - hw / 2, top, c, Color.WHITE, red)
            // popisky, které by se překrývaly, se vynechají
            val next = seen.subList(0, i).lastOrNull { it.gone == 0f }
            if (s.gone == 0f && (next == null || room * (s.m - next.m) / 140f >= 24 * k)) {
                p.color = Color.argb((255 * (1 - ramp(end, 0f, 0.35f))).toInt(), 255, 255, 255)
                p.textAlign = Paint.Align.CENTER
                p.typeface = android.graphics.Typeface.DEFAULT_BOLD
                p.textSize = 22 * k
                cv.drawText("${s.label} m", cx + half(top + 41 * k) / 2, maxOf(94 * k, top + 49 * k), p)
            }
            if (own >= 0) cv.restoreToCount(own)
        }
        if (layer >= 0) cv.restoreToCount(layer)
        cv.restoreToCount(all)
        if (passed) drawPassed(cv, h)
        // závěr překresluje end()
        if (end == 0f && seen.isNotEmpty()) postInvalidateOnAnimation()
    }

    private fun drawPassed(cv: Canvas, h: Float) {
        val a = ramp(end, 0.6f, 0.95f)
        if (a <= 0f) return
        val u = minOf(h / 200f, width / 220f, 2.2f * resources.displayMetrics.density) * (0.85f + 0.15f * a)
        val cx = width / 2f
        val cy = h / 2f
        val al = (255 * a).toInt()
        p.style = Paint.Style.FILL
        p.color = Color.argb(al, 255, 255, 255)
        cv.drawCircle(cx, cy - 26 * u, 50 * u, p)
        p.textAlign = Paint.Align.CENTER
        p.typeface = android.graphics.Typeface.DEFAULT_BOLD
        p.textSize = 34 * u
        cv.drawText("Projelo", cx, cy + 66 * u, p)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = 10 * u
        p.color = Color.argb(al, Color.red(red), Color.green(red), Color.blue(red))
        val c = Path()
        c.moveTo(cx - 23 * u, cy - 25 * u); c.lineTo(cx - 7 * u, cy - 9 * u); c.lineTo(cx + 24 * u, cy - 42 * u)
        cv.drawPath(c, p)
    }
}

/** Dlaždice s autem zepředu, široká 88 a vysoká 82 jednotek k. */
fun drawCar(cv: Canvas, p: Paint, x: Float, top: Float, k: Float, body: Int, glass: Int) {
    p.style = Paint.Style.FILL
    p.color = body
    cv.drawRoundRect(RectF(x - 44 * k, top, x + 44 * k, top + 82 * k), 24 * k, 24 * k, p)
    val u = 1.9f * k
    val y = top + 41 * k
    fun Path.m(a: Float, b: Float) = moveTo(x + a * u, y + b * u)
    fun Path.l(a: Float, b: Float) = lineTo(x + a * u, y + b * u)
    fun Path.q(a: Float, b: Float, c: Float, d: Float) = quadTo(x + a * u, y + b * u, x + c * u, y + d * u)
    fun box(l: Float, t: Float, r: Float, b: Float, c: Float) = cv.drawRoundRect(RectF(x + l * u, y + t * u, x + r * u, y + b * u), c * u, c * u, p)
    p.color = glass
    // střecha se sloupky, karoserie a kola
    val w = Path()
    w.m(-15f, 0f); w.l(-11f, -11f); w.q(-10f, -14f, -7f, -14f); w.l(7f, -14f); w.q(10f, -14f, 11f, -11f); w.l(15f, 0f); w.close()
    cv.drawPath(w, p)
    box(-18f, -2f, 18f, 11f, 4f)
    box(-18f, 5f, -11f, 15f, 2f)
    box(11f, 5f, 18f, 15f, 2f)
    // okno a světla
    p.color = body
    val g = Path()
    g.m(-11f, -2f); g.l(-8f, -10f); g.l(8f, -10f); g.l(11f, -2f); g.close()
    cv.drawPath(g, p)
    cv.drawCircle(x - 12 * u, y + 4.5f * u, 2.5f * u, p)
    cv.drawCircle(x + 12 * u, y + 4.5f * u, 2.5f * u, p)
}

/** Svislý pruh na mapě a tachu: nahoře jezdec, zdola se blíží auto (0 až 140 m). */
class LaneStrip(c: Context, private val red: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var n = 1
    private var m = -1
    private val cars = CarMotion()
    fun set(count: Int, meters: Int, each: IntArray) {
        cars.set(each, android.os.SystemClock.uptimeMillis())
        n = count
        m = meters
        contentDescription = if (n == 1) "Auto za tebou" + (if (m >= 0) " $m metrů" else "") else "Auta za tebou: $n"
        invalidate()
    }
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = w / 64f
        val cx = w / 2
        p.style = Paint.Style.FILL
        p.color = red
        cv.drawRoundRect(RectF(0f, 0f, w, h), cx, cx, p)
        p.color = Color.WHITE
        cv.drawCircle(cx, 30 * d, 20 * d, p)
        HeroView.drawArrow(cv, p, cx, 30 * d, 0.72f * d, red)
        val label = when {
            n > 4 -> "$n aut"
            n > 1 -> "$n auta"
            m >= 0 -> "$m m"
            else -> ""
        }
        p.textAlign = Paint.Align.CENTER
        p.typeface = android.graphics.Typeface.DEFAULT_BOLD
        p.textSize = 17 * d
        cv.drawText(label, cx, h - 22 * d, p)
        val from = 58 * d
        val room = (h - from - 90 * d).coerceAtLeast(0f)
        val k = 0.5f * d
        val seen = cars.shown(android.os.SystemClock.uptimeMillis())
        for (s in seen.reversed()) {
            val y = from + room * (s.m / 140f).coerceIn(0f, 1f)
            val own = cv.saveLayerAlpha(0f, 0f, w, h, (255 * ramp(s.age, 0f, 0.25f) * (1 - ramp(s.gone, 0f, 0.35f))).toInt())
            p.color = red
            cv.drawRoundRect(RectF(cx - 46 * k, y - 2 * k, cx + 46 * k, y + 84 * k), 24 * k, 24 * k, p)
            drawCar(cv, p, cx, y, k, Color.WHITE, red)
            cv.restoreToCount(own)
        }
        if (seen.isNotEmpty()) postInvalidateOnAnimation()
    }
}

/** Tachometr 0 až 60 km/h. */
class SpeedView(c: Context, private val pal: Pal) : View(c) {
    private var shown = 0f
    private var anim: android.animation.ValueAnimator? = null
    var label = "–"
        set(v) { if (v != field) { field = v; contentDescription = "$v km/h"; invalidate() } }
    var speed = 0f
        set(v) {
            if (v == field) return
            field = v
            anim?.cancel()
            anim = android.animation.ValueAnimator.ofFloat(shown, v).also {
                it.duration = 900
                it.interpolator = android.view.animation.DecelerateInterpolator()
                it.addUpdateListener { x -> shown = x.animatedValue as Float; invalidate() }
                it.start()
            }
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val num = Typeface.create("sans-serif", Typeface.BOLD)
    override fun onDraw(cv: Canvas) {
        val k = minOf(width / 280f, height / 264f)
        val cx = width / 2f
        val cy = 144 * k
        val r = 120 * k
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        val sw = 270f * shown.coerceIn(0f, 60f) / 60f
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 20 * k
        p.color = pal.pc
        val gap = if (sw > 0.5f) 13f else 0f
        if (sw + gap < 270f) cv.drawArc(rect, 135f + sw + gap, 270f - sw - gap, false, p)
        p.color = pal.p
        if (sw > 0.5f) cv.drawArc(rect, 135f, sw, false, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT
        p.color = pal.s
        p.textSize = 13 * k
        for (i in 0..60 step 10) {
            val a = Math.toRadians(135 + 4.5 * i)
            cv.drawText(i.toString(), (cx + 94 * k * Math.cos(a)).toFloat(), (cy + 94 * k * Math.sin(a)).toFloat() + 4.5f * k, p)
        }
        p.textSize = 16 * k
        cv.drawText("km/h", cx, cy + 58 * k, p)
        p.typeface = num
        p.textSize = 88 * k
        p.color = pal.t
        cv.drawText(label, cx, cy + 30 * k, p)
    }
}

/** Malý náčrt trasy, body se načtou jednou na pozadí. */
class ThumbView(c: Context, private val pal: Pal, private val id: Long) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pts: FloatArray? = cache[id]

    init {
        if (pts == null) Thread {
            val r = try { load(id) } catch (e: Exception) { FloatArray(0) }
            post { cache[id] = r; pts = r; invalidate() }
        }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        cache[id]?.let { pts = it; invalidate() }
    }

    override fun onDraw(cv: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        p.style = Paint.Style.FILL
        p.color = pal.gc
        cv.drawRoundRect(RectF(0f, 0f, w, height.toFloat()), 16 * d, 16 * d, p)
        val a = pts ?: return
        if (a.size < 4) return
        val m = 10 * d
        val s = w - 2 * m
        val q = Path()
        q.moveTo(m + a[0] * s, m + a[1] * s)
        for (i in 2 until a.size step 2) q.lineTo(m + a[i] * s, m + a[i + 1] * s)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3 * d
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = pal.p
        cv.drawPath(q, p)
    }

    companion object {
        private val cache = java.util.concurrent.ConcurrentHashMap<Long, FloatArray>()
        private fun load(id: Long): FloatArray {
            val r = Trip.readRoute(Trip.routeFile(id))
            if (r.size < 2) return FloatArray(0)
            val k = Math.cos(Math.toRadians(r[0][0]))
            val st = maxOf(1, r.size / 60)
            val x = ArrayList<Double>()
            val y = ArrayList<Double>()
            for (i in r.indices step st) { x.add(r[i][1] * k); y.add(-r[i][0]) }
            x.add(r[r.size - 1][1] * k); y.add(-r[r.size - 1][0])
            var x0 = x[0]; var x1 = x[0]; var y0 = y[0]; var y1 = y[0]
            for (i in x.indices) { x0 = minOf(x0, x[i]); x1 = maxOf(x1, x[i]); y0 = minOf(y0, y[i]); y1 = maxOf(y1, y[i]) }
            val s = maxOf(x1 - x0, y1 - y0, 1e-6)
            val o = FloatArray(x.size * 2)
            for (i in x.indices) {
                o[2 * i] = (0.5 + (x[i] - (x0 + x1) / 2) / s).toFloat()
                o[2 * i + 1] = (0.5 + (y[i] - (y0 + y1) / 2) / s).toFloat()
            }
            return o
        }
    }
}
