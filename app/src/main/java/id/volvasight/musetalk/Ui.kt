package id.volvasight.musetalk

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Ui {
    fun attr(c: Context, id: Int): Int {
        val tv = TypedValue()
        c.theme.resolveAttribute(id, tv, true)
        return if (tv.resourceId != 0) ContextCompat.getColor(c, tv.resourceId) else tv.data
    }

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun chip(c: Context, text: String, fg: Int, bg: Int): TextView = TextView(c).apply {
        this.text = text
        textSize = 11.5f
        setTextColor(fg)
        setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4))
        background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(c, 14).toFloat() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginEnd = dp(c, 6) }
    }

    /** A rounded stat card: small caps label, big value, small note. */
    fun statCard(c: Context, label: String, value: String, note: String, tint: Int): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
            background = GradientDrawable().apply {
                setColor(blend(tint, attr(c, R.attr.mtCard), 0.12f))
                setStroke(dp(c, 2), blend(tint, attr(c, R.attr.mtCard), 0.45f))
                cornerRadius = dp(c, 24).toFloat()
            }
            addView(TextView(c).apply { text = label.uppercase(Locale.ROOT); textSize = 12f; setTextColor(tint); letterSpacing = 0.06f; paint.isFakeBoldText = true })
            addView(TextView(c).apply { text = value; textSize = 24f; setTextColor(attr(c, R.attr.mtText)); paint.isFakeBoldText = true; setPadding(0, dp(c, 6), 0, dp(c, 2)) })
            addView(TextView(c).apply { text = note; textSize = 12.5f; setTextColor(attr(c, R.attr.mtTextMuted)) })
        }

    fun row(c: Context, vararg views: View): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        views.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(c, 10)
            })
        }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(c, 10) }
    }

    fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, s: Int) = (x shr s) and 0xFF
        val r = (ch(a, 16) * t + ch(b, 16) * (1 - t)).toInt()
        val g = (ch(a, 8) * t + ch(b, 8) * (1 - t)).toInt()
        val bl = (ch(a, 0) * t + ch(b, 0) * (1 - t)).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1048576.0)

    fun duration(ms: Long): String {
        val m = ms / 60000
        return if (m >= 60) "${m / 60}j ${m % 60}m" else "${m}m"
    }

    fun time(ms: Long): String =
        if (ms <= 0) "-" else SimpleDateFormat("d MMM, HH:mm", Locale("id", "ID")).format(Date(ms))
}
