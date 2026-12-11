package id.dstech.hintcatur

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** Layar penuh semi-transparan: seret dari sudut kiri-atas ke kanan-bawah papan. */
@SuppressLint("ViewConstructor")
class AreaSelectView(ctx: Context, val onDone: (Rect) -> Unit) : View(ctx) {
    private var sx = 0f; private var sy = 0f; private var ex = 0f; private var ey = 0f
    private val stroke = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 6f }
    private val text = Paint().apply { color = Color.WHITE; textSize = 48f; isAntiAlias = true }

    init { setBackgroundColor(0x55000000) }

    override fun onDraw(c: Canvas) {
        c.drawText("Seret dari sudut kiri-atas ke kanan-bawah papan", 30f, 160f, text)
        c.drawRect(minOf(sx, ex), minOf(sy, ey), maxOf(sx, ex), maxOf(sy, ey), stroke)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y; ex = e.x; ey = e.y }
            MotionEvent.ACTION_MOVE -> { ex = e.x; ey = e.y }
            MotionEvent.ACTION_UP -> {
                val loc = IntArray(2); getLocationOnScreen(loc)
                // Papan catur persegi: pakai sisi terpanjang
                val side = maxOf(kotlin.math.abs(ex - sx), kotlin.math.abs(ey - sy)).toInt()
                val l = minOf(sx, ex).toInt() + loc[0]; val t = minOf(sy, ey).toInt() + loc[1]
                if (side > 100) onDone(Rect(l, t, l + side, t + side))
            }
        }
        invalidate(); return true
    }
}

/** Menyorot kotak asal & tujuan langkah terbaik, digambar tepat di atas papan. */
class HintView(ctx: Context) : View(ctx) {
    var from: Pair<Int, Int>? = null
    var to: Pair<Int, Int>? = null
    private val fill = Paint().apply { color = 0x6600C853; style = Paint.Style.FILL }
    private val line = Paint().apply { color = 0xCC00C853.toInt(); strokeWidth = 14f; strokeCap = Paint.Cap.ROUND; isAntiAlias = true }

    override fun onDraw(c: Canvas) {
        val f = from ?: return; val t = to ?: return
        val s = width / 8f
        fun r(p: Pair<Int, Int>) = RectF(p.second * s, p.first * s, (p.second + 1) * s, (p.first + 1) * s)
        c.drawRect(r(f), fill); c.drawRect(r(t), fill)
        c.drawLine(r(f).centerX(), r(f).centerY(), r(t).centerX(), r(t).centerY(), line)
    }
}
