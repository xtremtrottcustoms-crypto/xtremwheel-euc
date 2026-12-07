package com.xtremwheel.euc.views

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.Build
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.res.ResourcesCompat
import androidx.core.math.MathUtils
import com.xtremwheel.euc.R
import com.xtremwheel.euc.WearData
import com.xtremwheel.euc.shared.Constants
import com.xtremwheel.euc.utils.CommonUtils.Companion.sendMessage
import java.util.*
import kotlin.math.*

@SuppressLint("ClickableViewAccessibility")
class MainView(context: Context, attrs: AttributeSet?, var wd: WearData) : View(context, attrs) {

    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, WearData()) {
        if (isInEditMode) {
            wd.apply {
                timeString = "15:50"
                currentOnDial = false
                speed.apply {
                    value = 2.5
                    max = 50.0
                }
                temperature.apply {
                    value = 33.0
                    max = 80.0
                }
                pwm.apply {
                    value = 5.2
                    max = 100.1
                }
                battery = 90
                batteryLowest = 50
            }
        }
    }

    private var tfFont: Typeface =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.resources.getFont(R.font.prime)
        else ResourcesCompat.getFont(context, R.font.prime)!!
    private var outerArcPaint: Paint
    private var innerArcPaint: Paint
    private var textPaint = Paint().apply {
        textAlign = Paint.Align.CENTER
        typeface = tfFont
    }
    private val outerArcRect = RectF()
    private val innerArcRect = RectF()
    private var oaDiameter = 0f
    private val speedTextRect = RectF()
    private val batteryTextRect = RectF()
    private val temperatureTextRect = RectF()
    private var speedTextSize = 0f
    private var speedTextKPHSize = 0f
    private var speedTextKPHHeight = 0f
    private var innerArcTextSize = 0f
    private var outerStrokeWidth = 0f
    private var innerStrokeWidth = 0f
    private var innerOuterPadding = 0f
    private var innerTextPadding = 0f
    private var centerX = 0f
    private var centerY = 0f
    private val boundaryOfText = Rect()

    // region Thème (synchronisé depuis le téléphone)
    /** Thème actif ; null = thème d'origine (couleurs d'origine). */
    var theme: com.xtremwheel.euc.shared.theme.ThemeSpec? = null
        set(value) { field = value; arcShader = null; invalidate() }
    private var arcShader: Shader? = null
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    private fun lighten(c: Int) = Color.rgb(Color.red(c) + (255 - Color.red(c)) / 3,
        Color.green(c) + (255 - Color.green(c)) / 3, Color.blue(c) + (255 - Color.blue(c)) / 3)

    /** Fond des arcs : voile clair très transparent (le fond du thème reste visible), opaque sinon. */
    private fun dimColor() = if (theme != null) 0x2EFFFFFF else context.getColor(R.color.arc_dim)

    /** Dégradé de l'arc de vitesse aux couleurs du thème (comme le compteur du téléphone). */
    private fun themeArcShader(spec: com.xtremwheel.euc.shared.theme.ThemeSpec): Shader {
        arcShader?.let { return it }
        val a = withAlpha(spec.accent, 0xE6)
        val c2 = withAlpha(if (spec.dualColor) spec.accent2 else lighten(spec.accent), 0xE6)
        return SweepGradient(outerArcRect.centerX(), outerArcRect.centerY(),
            intArrayOf(c2, a, a, c2, c2), floatArrayOf(0f, 0.40f, 0.62f, 0.9f, 1f)).also {
            val m = Matrix(); m.setRotate(144f, outerArcRect.centerX(), outerArcRect.centerY())
            it.setLocalMatrix(m); arcShader = it
        }
    }
    // endregion

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        keepScreenOn = true
        outerArcPaint = Paint().apply {
            isAntiAlias = true
            strokeWidth = outerStrokeWidth
            style = Paint.Style.STROKE
        }
        innerArcPaint = Paint().apply {
            isAntiAlias = true
            strokeWidth = outerStrokeWidth
            style = Paint.Style.STROKE
        }
        setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            true
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)

        // Account for padding
        val xPad = (paddingLeft + paddingRight).toFloat()
        val ww = w.toFloat() - xPad
        outerStrokeWidth = ww / 8
        innerOuterPadding = ww / 50
        innerStrokeWidth = (outerStrokeWidth * 0.4).roundToInt().toFloat()
        oaDiameter = ww - outerStrokeWidth
        val oaRadius = oaDiameter / 2
        centerX = w / 2f
        centerY = ww / 2 + paddingTop
        val orLeft = centerX - oaRadius
        val orTop = centerY - oaRadius
        val orRight = centerX + oaRadius
        val orBottom = centerY + oaRadius
        outerArcRect[orLeft, orTop, orRight] = orBottom
        outerArcPaint.strokeWidth = outerStrokeWidth

        val iaDiameter = oaDiameter - outerStrokeWidth - innerStrokeWidth - innerOuterPadding * 2

        val iaRadius = iaDiameter / 2
        val left = centerX - iaRadius
        val top = centerY - iaRadius
        val right = centerX + iaRadius
        val bottom = centerY + iaRadius
        innerArcRect[left, top, right] = bottom
        val innerArcHypot = (innerArcRect.right - innerArcRect.left - innerStrokeWidth - innerTextPadding).roundToInt()
        val speedTextRectSize = sqrt(2 * (innerArcHypot / 2f).toDouble().pow(2.0)).roundToInt()
        speedTextRect[centerX - speedTextRectSize / 2f, centerY - speedTextRectSize / 2f, centerX + speedTextRectSize / 2f] = centerY + speedTextRectSize / 2f
        speedTextSize = calculateFontSize(boundaryOfText, speedTextRect, "00", textPaint)
        speedTextRect.set(boundaryOfText)
        speedTextRect.top = (centerY - boundaryOfText.height() / 2f - boundaryOfText.height() / 10f).roundToInt().toFloat()
        speedTextRect.bottom = (speedTextRect.top + boundaryOfText.height()).roundToInt().toFloat()
        val speedTextKPHRectSize = speedTextRectSize / 3
        val speedTextKPHRect = RectF(
            centerX - speedTextKPHRectSize / 2f,
            centerY - speedTextKPHRectSize / 2f,
            centerX + speedTextKPHRectSize / 2f,
            centerY + speedTextKPHRectSize / 2f)
        speedTextKPHSize = calculateFontSize(
            boundaryOfText,
            speedTextKPHRect,
            wd.mainUnit,
            textPaint)
        speedTextKPHHeight = boundaryOfText.height().toFloat()
        batteryTextRect[
                centerX / 2f,
                speedTextRect.bottom + innerStrokeWidth,
                centerX] = speedTextRect.bottom + innerStrokeWidth * 3
        temperatureTextRect[
                centerX,
                batteryTextRect.top,
                centerX + centerX / 2f] =
            batteryTextRect.bottom
        innerArcTextSize = ww / 18f
        innerArcPaint.strokeWidth = innerStrokeWidth
        arcShader = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        var currentDial: Int = if (wd.currentOnDial) {
            (112 * wd.current.value / MathUtils.clamp(wd.current.max, 1.0, 100.0)).roundToInt()
        } else {
            (112 * wd.speed.value / MathUtils.clamp(wd.speed.max, 1.0, 100.0)).roundToInt()
        }

        //####################################################
        //################# DRAW OUTER ARC ###################
        //####################################################
        val spec = theme
        outerArcPaint.shader = null
        outerArcPaint.color = dimColor()
        canvas.drawArc(outerArcRect, 144f, 252f, false, outerArcPaint)
        val negative = currentDial < 0
        currentDial = abs(currentDial)
        if (spec != null && !negative) {
            // Arc actif en dégradé du thème, avec un halo large et transparent dessous.
            outerArcPaint.shader = themeArcShader(spec)
            outerArcPaint.color = Color.WHITE
            canvas.drawArc(outerArcRect, 144f, currentDial * 2.25f, false, outerArcPaint)
            outerArcPaint.shader = null
        } else {
            outerArcPaint.color = if (!negative) context.getColor(R.color.positive_dial)
                else context.getColor(R.color.negative_dial)
            canvas.drawArc(outerArcRect, 144f, currentDial * 2.25f, false, outerArcPaint)
        }
        if (spec != null) {
            // Cerclages fins (bord du cadran) : le fond du thème reste visible entre les deux.
            val half = outerArcPaint.strokeWidth / 2f
            val r = outerArcRect.width() / 2f
            ringPaint.strokeWidth = 1.5f * resources.displayMetrics.density
            ringPaint.color = withAlpha(spec.accent, 0x99)
            val cx = outerArcRect.centerX(); val cy = outerArcRect.centerY()
            canvas.drawArc(cx - r - half, cy - r - half, cx + r + half, cy + r + half, 144f, 252f, false, ringPaint)
            ringPaint.color = 0x40FFFFFF
            canvas.drawArc(cx - r + half, cy - r + half, cx + r - half, cy + r - half, 144f, 252f, false, ringPaint)
        }

        //####################################################
        //################# DRAW INNER ARC ###################
        //####################################################
        innerArcPaint.color = dimColor()
        canvas.drawArc(innerArcRect, 144f, 90f, false, innerArcPaint)
        canvas.drawArc(innerArcRect, 306f, 90f, false, innerArcPaint)

        val batteryValue = MathUtils.clamp(wd.battery, 0, 100) * 90f / 100f
        val batteryLowestValue = MathUtils.clamp(wd.batteryLowest, 0, wd.battery) * 90f / 100f
        innerArcPaint.color = context.getColor(R.color.battery_dial)
        canvas.drawArc(innerArcRect, 144f, batteryValue, false, innerArcPaint)
        innerArcPaint.color = context.getColor(R.color.battery_low_dial)
        canvas.drawArc(
            innerArcRect,
            144f + batteryValue,
            batteryLowestValue - batteryValue,
            false,
            innerArcPaint
        )

        // 0 - max | -90 - min
        val value = MathUtils.clamp(wd.temperature.value, 0.0, 80.0).toFloat() / 2f * 2.25f - 90f
        if (wd.temperature.value > 0) {
            innerArcPaint.color = if (spec != null) withAlpha(lighten(spec.accent), 0xD9) else context.getColor(R.color.temperature_dial)
            canvas.drawArc(innerArcRect, 306 - value, 90 + value, false, innerArcPaint)
        } else {
            innerArcPaint.color = dimColor()
            canvas.drawArc(innerArcRect, 306f, 90f, false, innerArcPaint)
        }

        //####################################################
        //################# DRAW SPEED TEXT ##################
        //####################################################
        val speed = wd.speed.value
        val speedString: String =
            if (speed < 10) String.format(Locale.US, "%.1f", speed)
            else String.format(Locale.US, "%02d", speed.toInt())
        textPaint.color = context.getColor(
            if (wd.alarmCurrent || wd.alarmSpeed || wd.alarmTemp) {
                R.color.accent
            } else {
                R.color.speed_text
            }
        )
        textPaint.textSize = speedTextSize
        val alarm = wd.alarmCurrent || wd.alarmSpeed || wd.alarmTemp
        if (spec != null && !alarm) {
            // Chiffres métal brossé, inclinés, halo d'accent (comme le compteur du téléphone).
            textPaint.shader = LinearGradient(0f, speedTextRect.top, 0f, speedTextRect.bottom,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFD9DCE1.toInt(), 0xFF8E939B.toInt(), 0xFFE8EAED.toInt(), 0xFFB5B9C0.toInt()),
                floatArrayOf(0f, 0.35f, 0.55f, 0.75f, 1f), Shader.TileMode.CLAMP)
            textPaint.textSkewX = -0.12f
            textPaint.setShadowLayer(8f * resources.displayMetrics.density, 0f, 0f, withAlpha(spec.accent, 200))
        }
        canvas.drawText(
            speedString,
            outerArcRect.centerX(),
            speedTextRect.centerY() + speedTextRect.height() / 2,
            textPaint
        )

        textPaint.shader = null
        textPaint.textSkewX = 0f
        if (spec != null) textPaint.setShadowLayer(3f * resources.displayMetrics.density, 0f, 0f, 0xCC000000.toInt())
        else textPaint.clearShadowLayer()
        textPaint.textSize = speedTextKPHSize
        textPaint.color = if (spec != null) lighten(spec.accent) else context.getColor(R.color.teal_200)
        // Météo (Xtremwheel) : ajoutée à la ligne de l'heure, réduite si elle ne tient pas.
        val timeLine = if (wd.weather.isEmpty()) wd.timeString else "${wd.timeString} · ${wd.weather}"
        val maxTimeWidth = outerArcRect.width() * 0.62f
        val timeWidth = textPaint.measureText(timeLine)
        if (timeWidth > maxTimeWidth) textPaint.textSize = speedTextKPHSize * maxTimeWidth / timeWidth
        canvas.drawText(
            timeLine,
            outerArcRect.centerX(),
            speedTextRect.top - speedTextRect.height() / 3f,
            textPaint
        )

        //####################################################
        //######## DRAW BATTERY AND TEMPERATURE TEXT #########
        //####################################################
        if (wd.battery > -1) {
            textPaint.textSize = innerArcTextSize
            val bestBatteryString = java.lang.String.format(Locale.US, "%02d%%", wd.battery)
            canvas.drawText(
                bestBatteryString,
                batteryTextRect.centerX(),
                batteryTextRect.centerY(),
                textPaint
            )
            val temperatureString =
                java.lang.String.format(Locale.US, "%02d℃", wd.temperature.value.toInt())
            canvas.drawText(
                temperatureString,
                temperatureTextRect.centerX(),
                temperatureTextRect.centerY(),
                textPaint
            )
        }

        // PWM
        val pwm = wd.pwm.value.toInt()
        textPaint.color = if (spec != null && pwm in 0..10) lighten(spec.accent) else context.getColor(
            when (pwm) {
                in 0..10 -> R.color.teal_200
                in wd.alarmFactor1..wd.alarmFactor2 -> R.color.speed_text
                in wd.alarmFactor2..Int.MAX_VALUE -> R.color.accent
                else -> R.color.green
            }
        )
        canvas.drawText("pwm", centerX, centerY + centerY / 1.15f, textPaint)
        textPaint.textSize *= 2.8f
        canvas.drawText(
            String.format(Locale.US, "%02d", pwm),
            centerX,
            centerY + centerY / 1.3f,
            textPaint
        )
    }

    private fun calculateFontSize(textBounds: Rect, textContainer: RectF, text: String, textPaint: Paint): Float {
        textPaint.textSize = 100f
        textPaint.getTextBounds(text, 0, text.length, textBounds)
        val h = textBounds.height()
        val w = textPaint.measureText(text)
        val targetH = textContainer.height()
        val targetW = textContainer.width()
        val sizeH = targetH / h * 100f
        val sizeW = targetW / w * 100f
        val result = min(sizeH, sizeW)
        textPaint.textSize = result
        textPaint.getTextBounds(text, 0, text.length, textBounds)
        return result
    }

    private val gestureDetector = GestureDetector(
        context, object : GestureDetector.SimpleOnGestureListener() {
            // Actions tactiles : la montre envoie le geste, le téléphone exécute l'action réglée
            // dans Paramètres > Actions tactiles. onSingleTapConfirmed attend le délai du double
            // tap : un double tap ne déclenche jamais l'action du simple tap.
            private var lastDoubleTapAt = 0L

            override fun onDoubleTap(e: MotionEvent): Boolean {
                lastDoubleTapAt = android.os.SystemClock.uptimeMillis()
                sendMessage(context, Constants.wearOsGestureDoubleMessage)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                sendMessage(context, Constants.wearOsGestureSingleMessage)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                // Ignoré si c'est le second toucher d'un double tap maintenu.
                if (android.os.SystemClock.uptimeMillis() - lastDoubleTapAt < 1000) return
                sendMessage(context, Constants.wearOsGestureLongMessage)
            }
        })
}