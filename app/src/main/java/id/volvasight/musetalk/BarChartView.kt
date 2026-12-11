package id.volvasight.musetalk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** Simple 7-day bar chart (sessions per day), like Muse Multi's "Aktivitas Sesi 7 Hari". */
class BarChartView @JvmOverloads constructor(c: Context, attrs: AttributeSet? = null) : View(c, attrs) {
    var values: List<Int> = List(7) { 0 }
        set(v) { field = v; invalidate() }
    var labels: List<String> = List(7) { "" }
        set(v) { field = v; invalidate() }
    var barColor = 0xFF2C7465.toInt()
    var todayColor = 0xFFF07386.toInt()
    var emptyColor = 0x332C7465
    var textColor = 0xFF1D1D1B.toInt()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (150 * d).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val n = values.size.coerceAtLeast(1)
        val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
        val slot = width / n.toFloat()
        val top = 26 * d
        val bottom = height - 26 * d
        p.textAlign = Paint.Align.CENTER
        p.textSize = 12 * d
        for (i in 0 until n) {
            val cx = slot * i + slot / 2
            val v = values.getOrElse(i) { 0 }
            val h = if (v == 0) 6 * d else (bottom - top) * v / max
            p.color = if (v == 0) emptyColor else if (i == n - 1) barColor else todayColor
            canvas.drawRoundRect(RectF(cx - slot * 0.28f, bottom - h, cx + slot * 0.28f, bottom), 10 * d, 10 * d, p)
            p.color = textColor
            canvas.drawText(if (v == 0) "·" else v.toString(), cx, bottom - h - 6 * d, p)
            canvas.drawText(labels.getOrElse(i) { "" }, cx, height - 6 * d, p)
        }
    }
}
