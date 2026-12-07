package com.xtremwheel.euc.rides

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.abs

/**
 * Courbe d'une grandeur du parcours (vitesse, PWM, batterie, altitude) selon la distance.
 * Toucher / glisser sélectionne un point : [onSelect] reçoit son indice (le point est alors
 * situé sur la carte). Les valeurs NaN (donnée absente) coupent la courbe.
 */
class RideChartView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val d = resources.displayMetrics.density
    private var xs = DoubleArray(0)
    private var ys = FloatArray(0)
    private var minY = 0f
    private var maxY = 1f
    private var color = Color.CYAN
    private var format: (Float) -> String = { String.format(java.util.Locale.getDefault(), "%.0f", it) }
    private var formatX: (Double) -> String = { String.format(java.util.Locale.getDefault(), "%.1f km", it / 1000) }
    var selected = -1
        private set
    var onSelect: ((Int) -> Unit)? = null

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.2f * d; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val grid = Paint().apply { color = 0x26FFFFFF; strokeWidth = 1f }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB0FFFFFF.toInt(); textSize = 10 * d }
    private val cursor = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 1.2f * d }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val area = Path()

    private val padL get() = 34 * d
    private val padR get() = 6 * d
    private val padT get() = 6 * d
    private val padB get() = 16 * d

    fun setData(
        distances: DoubleArray, values: FloatArray, color: Int,
        format: (Float) -> String, formatX: (Double) -> String,
    ) {
        xs = distances
        ys = values
        this.color = color
        this.format = format
        this.formatX = formatX
        val valid = values.filter { !it.isNaN() }
        minY = valid.minOrNull() ?: 0f
        maxY = valid.maxOrNull() ?: 1f
        if (maxY - minY < 1f) { minY -= 0.5f; maxY += 0.5f }
        // Un peu d'air au-dessus et en dessous de la courbe.
        val pad = (maxY - minY) * 0.08f
        minY -= pad; maxY += pad
        line.color = color
        dot.color = color
        fill.shader = null
        if (selected >= xs.size) selected = -1
        invalidate()
    }

    fun select(index: Int) {
        selected = if (index in xs.indices) index else -1
        invalidate()
    }

    private fun x(i: Int): Float {
        val span = (xs.lastOrNull() ?: 0.0).coerceAtLeast(1.0)
        return padL + ((xs[i] / span) * (width - padL - padR)).toFloat()
    }

    private fun y(v: Float): Float = padT + (1 - (v - minY) / (maxY - minY)) * (height - padT - padB)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        fill.shader = null
    }

    override fun onDraw(canvas: Canvas) {
        if (xs.size < 2) return
        val bottom = height - padB
        // Grille : 3 lignes avec min / milieu / max.
        for (k in 0..2) {
            val v = minY + (maxY - minY) * (1 - k / 2f)
            val yy = y(v)
            canvas.drawLine(padL, yy, width - padR, yy, grid)
            canvas.drawText(format(v), 2 * d, yy + 4 * d, label)
        }
        label.textAlign = Paint.Align.LEFT
        canvas.drawText(formatX(0.0), padL, height - 3 * d, label)
        label.textAlign = Paint.Align.RIGHT
        canvas.drawText(formatX(xs.last()), width - padR, height - 3 * d, label)
        label.textAlign = Paint.Align.LEFT

        if (fill.shader == null) {
            fill.shader = LinearGradient(0f, padT, 0f, bottom,
                ColorUtils.setAlphaComponent(color, 0x70), ColorUtils.setAlphaComponent(color, 0x05), Shader.TileMode.CLAMP)
        }
        path.reset(); area.reset()
        var open = false
        var startX = 0f
        var lastX = 0f
        for (i in ys.indices) {
            val v = ys[i]
            if (v.isNaN()) {
                if (open) { area.lineTo(lastX, bottom); area.lineTo(startX, bottom); area.close() }
                open = false
                continue
            }
            val px = x(i); val py = y(v)
            if (!open) {
                path.moveTo(px, py); area.moveTo(px, bottom); area.lineTo(px, py); startX = px; open = true
            } else {
                path.lineTo(px, py); area.lineTo(px, py)
            }
            lastX = px
        }
        if (open) { area.lineTo(lastX, bottom); area.lineTo(startX, bottom); area.close() }
        canvas.drawPath(area, fill)
        canvas.drawPath(path, line)

        if (selected in ys.indices) {
            val px = x(selected)
            canvas.drawLine(px, padT, px, bottom, cursor)
            val v = ys[selected]
            if (!v.isNaN()) {
                val py = y(v)
                canvas.drawCircle(px, py, 5 * d, cursor)
                canvas.drawCircle(px, py, 3.5f * d, dot)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (xs.size < 2) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = nearest(event.x)
                if (i != selected) {
                    selected = i
                    invalidate()
                    onSelect?.invoke(i)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun nearest(px: Float): Int {
        val span = (xs.last()).coerceAtLeast(1.0)
        val target = ((px - padL) / (width - padL - padR)).coerceIn(0f, 1f) * span
        // Recherche dichotomique : les distances cumulées sont croissantes.
        var lo = 0
        var hi = xs.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (xs[mid] < target) lo = mid else hi = mid
        }
        return if (abs(xs[lo] - target) <= abs(xs[hi] - target)) lo else hi
    }
}
