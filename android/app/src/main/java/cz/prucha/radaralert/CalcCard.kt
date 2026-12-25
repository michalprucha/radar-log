package cz.prucha.radaralert

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Hláška o počítání trasy nahoře nad mapou. Ukáže se až po chvíli, ať u rychlého výpočtu neproblikne. */
class CalcCard(c: Context) : LinearLayout(c) {
    private val title = TextView(c)
    private val sub = TextView(c)
    private val appear = Runnable { visibility = View.VISIBLE }
    private val slow = Runnable {
        title.text = SLOW_TITLE
        sub.text = SLOW_SUB
        sub.visibility = View.VISIBLE
    }

    init {
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().also { it.setColor(0xFF00468A.toInt()); it.cornerRadius = 28 * d }
        elevation = 6 * d
        val spin = ProgressBar(c)
        spin.indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
        addView(spin, LayoutParams(dp(36), dp(36)).also { it.rightMargin = dp(16) })
        val col = LinearLayout(c)
        col.orientation = VERTICAL
        title.textSize = 22f
        title.typeface = Typeface.DEFAULT_BOLD
        title.setTextColor(Color.WHITE)
        sub.textSize = 15f
        sub.setTextColor(Color.WHITE)
        col.addView(title)
        col.addView(sub)
        addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        visibility = View.GONE
    }

    fun start() {
        stop()
        title.text = TITLE
        sub.visibility = View.GONE
        postDelayed(appear, 500)
        postDelayed(slow, SLOW_MS)
    }

    fun stop() {
        removeCallbacks(appear)
        removeCallbacks(slow)
        visibility = View.GONE
    }

    companion object {
        const val TITLE = "Počítám trasu…"
        const val SLOW_TITLE = "Pořád počítám…"
        const val SLOW_SUB = "Slabý signál, chvíli to potrvá"
        const val SLOW_MS = 10_000L
    }
}
