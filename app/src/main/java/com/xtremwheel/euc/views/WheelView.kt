package com.xtremwheel.euc.views

import android.annotation.SuppressLint
import androidx.appcompat.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.SystemClock
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import androidx.core.math.MathUtils
import com.xtremwheel.euc.*
import com.xtremwheel.euc.DialogHelper.setBlackIcon
import com.xtremwheel.euc.utils.Alarms
import com.xtremwheel.euc.utils.Calculator
import com.xtremwheel.euc.utils.FrameStyle
import com.xtremwheel.euc.utils.GaugeStyle
import com.xtremwheel.euc.utils.MathsUtil.dpToPx
import com.xtremwheel.euc.utils.MathsUtil.kmToMiles
import com.xtremwheel.euc.utils.MathsUtil.kmToMilesMultiplier
import com.xtremwheel.euc.utils.ReflectUtil
import com.xtremwheel.euc.utils.SomeUtil
import com.xtremwheel.euc.utils.SomeUtil.getColorEx
import com.xtremwheel.euc.utils.StringUtil.toTempString
import com.xtremwheel.euc.utils.TapActions
import com.xtremwheel.euc.theme.ThemeBackgrounds
import com.xtremwheel.euc.theme.ThemeSkin
import com.xtremwheel.euc.weather.WeatherFormat
import com.xtremwheel.euc.weather.WeatherService
import com.xtremwheel.euc.utils.ThemeManager
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber
import java.util.*
import kotlin.math.*


@SuppressLint("ClickableViewAccessibility")
class WheelView(context: Context, attrs: AttributeSet?) : View(context, attrs), KoinComponent {
    private val appConfig: AppConfig by inject()
    private var currentTheme = R.style.OriginalTheme
    private var outerArcPaint = Paint()
    private var innerArcPaint = Paint()
    private var textPaint = Paint()
    private val outerArcRect = RectF()
    private val innerArcRect = RectF()
    private val middleArcRect = RectF()
    private val voltArcRect = RectF()
    private lateinit var mViewBlocks: Array<ViewBlockInfo>
    private var oaDiameter = 0f
    private val speedTextRect = RectF()
    private val batteryTextRect = RectF()
    private val temperatureTextRect = RectF()
    private var modelTextPath: Path? = null
    private var modelTextPaint = Paint()
    private var versionPaint = Paint()
    private var middleArcPaint = Paint()
    private var voltArcPaint = Paint()
    private var speedTextSize = 0f
    private var speedTextKPHSize = 0f
    private var speedTextKPHHeight = 0f
    private var innerArcTextSize = 0f
    private var boxTextSize = 0f
    private var boxTextHeight = 0f
    private var mSpeed = 0
    private var mBattery = 0
    private var mBatteryLowest = 101
    private var mTemperature = 0
    private var mMaxTemperature = 0
    private var mCurrentTime = "00:00:00"
    private var mDistance = 0.0
    private var mTotalDistance = 0.0
    private var mTopSpeed = 0.0
    private var mVoltage = 0.0
    private var mCurrent = 0.0
    private var mPhaseCurrent = 0.0
    private var mPwm = 0.0
    private var mMaxPwm = 0.0
    private var mAverageSpeed = 0.0
    private var useMph: Boolean
    private var mWheelModel = ""
    private val versionString = String.format("ver %s %s", BuildConfig.VERSION_NAME, BuildConfig.BUILD_DATE)
    private var outerStrokeWidth = 0f
    private var innerStrokeWidth = 0f
    private var middleStrokeWidth = 0f
    private var voltStrokeWidth = 0f
    private var mediumInnerPadding = 0f
    private var outerMediumPadding = 0f
    private var boxMiddlePadding = 0f
    private var innerOuterPadding = 0f
    private var innerTextPadding = 0f
    private var boxTopPadding = 0f
    private var boxOuterPadding = 0f
    private var boxInnerPadding = 0f
    private var centerX = 0f
    private var centerY = 0f
    private val boundaryOfText = Rect()
    var refreshDisplay = false
    private var targetSpeed = 0
    private var targetCurrent = 0
    private var targetPhaseCurrent = 0
    private var targetPwm = 0
    private var currentSpeed = 0
    private var currentCurrent = 0
    private var currentPhaseCurrent = 0
    private var currentPwm = 0
    private var targetTemperature = 112
    private var currentTemperature = 112
    private var targetBattery = 0
    private var targetBatteryLowest = 0
    private var currentBattery = 0
    private var mTextBoxesBitmap: Bitmap? = null
    private var mCanvas: Canvas? = null
    private val refreshHandler = Handler()
    private var boxRects = arrayOf<RectF?>()
    private val refreshRunner: Runnable = object : Runnable {
        override fun run() {
            if (refreshDisplay) {
                invalidate()
                refreshHandler.postDelayed(this, 30)
            }
        }
    }

    private val viewBlockInfo: Array<ViewBlockInfo>
        get() = arrayOf(
                ViewBlockInfo(resources.getString(R.string.pwm)) { String.format(Locale.US, "%.2f%%", mPwm) },
                ViewBlockInfo(resources.getString(R.string.max_pwm)) { String.format(Locale.US, "%.2f%%", mMaxPwm) },
                ViewBlockInfo(resources.getString(R.string.voltage)) { String.format(Locale.US, "%.2f " + resources.getString(R.string.volt), mVoltage) },
                ViewBlockInfo(resources.getString(R.string.average_riding_speed)) {
                    if (useMph) {
                        String.format(Locale.US, "%.1f " + resources.getString(R.string.mph), kmToMiles(mAverageSpeed))
                    } else {
                        String.format(Locale.US, "%.1f " + resources.getString(R.string.kmh), mAverageSpeed)
                    }
                },
                ViewBlockInfo(resources.getString(R.string.riding_time)) { mCurrentTime },
                ViewBlockInfo(resources.getString(R.string.speed)) {
                    if (useMph) {
                        String.format(Locale.US, "%.1f " + resources.getString(R.string.mph), kmToMiles(mSpeed.toFloat() / 10))
                    } else {
                        String.format(Locale.US, "%.1f " + resources.getString(R.string.kmh), mSpeed.toFloat() / 10)
                    }
                },
                ViewBlockInfo(resources.getString(R.string.top_speed)) {
                    if (useMph) {
                        String.format(Locale.US, "%.1f " + resources.getString(R.string.mph), kmToMiles(mTopSpeed))
                    } else {
                        String.format(Locale.US, "%.1f " + resources.getString(R.string.kmh), mTopSpeed)
                    }
                },
                ViewBlockInfo(resources.getString(R.string.distance)) {
                    if (useMph) {
                        String.format(Locale.US, "%.2f " + resources.getString(R.string.miles), kmToMiles(mDistance))
                    } else {
                        if (mDistance < 1) {
                            String.format(Locale.US, "%.0f " + resources.getString(R.string.metre), mDistance * 1000)
                        } else {
                            String.format(Locale.US, "%.2f " + resources.getString(R.string.km), mDistance)
                        }
                    }
                },
                ViewBlockInfo(resources.getString(R.string.total)) {
                    if (useMph) {
                        String.format(Locale.US, "%.0f " + resources.getString(R.string.miles), kmToMiles(mTotalDistance))
                    } else {
                        String.format(Locale.US, "%.0f " + resources.getString(R.string.km), mTotalDistance)
                    }
                },
                ViewBlockInfo(resources.getString(R.string.battery)) { String.format(Locale.US, "%d %%", mBattery) },
                ViewBlockInfo(resources.getString(R.string.current)) { String.format(Locale.US, "%.1f " + resources.getString(R.string.amp), mCurrent) },
                ViewBlockInfo(resources.getString(R.string.phase_current)) { String.format(Locale.US, "%.1f " + resources.getString(R.string.amp), mPhaseCurrent) },
                ViewBlockInfo(resources.getString(R.string.maxcurrent)) { String.format(Locale.US, "%.1f " + resources.getString(R.string.amp), WheelData.getInstance().maxCurrentDouble) },
                ViewBlockInfo(resources.getString(R.string.maxphasecurrent)) { String.format(Locale.US, "%.1f " + resources.getString(R.string.amp), WheelData.getInstance().maxPhaseCurrentDouble) },
                ViewBlockInfo(
                    resources.getString(R.string.power),
                    {
                        String.format(
                            Locale.US,
                            "%.0f " + resources.getString(R.string.watt),
                            WheelData.getInstance().powerDouble
                        )
                    },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.maxpower),
                    {
                        String.format(
                            Locale.US,
                            "%.0f " + resources.getString(R.string.watt),
                            WheelData.getInstance().maxPowerDouble
                        )
                    },
                    false
                ),
                ViewBlockInfo(resources.getString(R.string.temperature), {
                    mTemperature.toTempString()
                },
                false),
                ViewBlockInfo(resources.getString(R.string.temperature2), {
                    WheelData.getInstance().temperature2.toTempString()
                }, false),
                ViewBlockInfo(resources.getString(R.string.maxtemperature), {
                    mMaxTemperature.toTempString()
                }, false),
                ViewBlockInfo(resources.getString(R.string.average_speed), {
                        if (useMph) {
                            String.format(
                                Locale.US,
                                "%.1f " + resources.getString(R.string.mph),
                                kmToMiles(WheelData.getInstance().averageSpeedDouble)
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "%.1f " + resources.getString(R.string.kmh),
                                WheelData.getInstance().averageSpeedDouble
                            )
                        }
                    },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.ride_time),
                    { WheelData.getInstance().rideTimeString },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.wheel_distance),
                    {
                        if (useMph) {
                            String.format(
                                Locale.US,
                                "%.2f " + resources.getString(R.string.miles),
                                kmToMiles(WheelData.getInstance().wheelDistanceDouble)
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "%.3f " + resources.getString(R.string.km),
                                WheelData.getInstance().wheelDistanceDouble
                            )
                        }
                    },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.remaining_distance),
                    {
                        if (useMph) {
                            String.format(
                                Locale.US,
                                "%.2f " + resources.getString(R.string.miles),
                                kmToMiles(WheelData.getInstance().remainingDistance)
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "%.3f " + resources.getString(R.string.km),
                                WheelData.getInstance().remainingDistance
                            )
                        }
                    },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.battery_per_km),
                    {
                        String.format(Locale.US, "%.2f %%", WheelData.getInstance().batteryPerKm)
                    },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.avg_cell_volt),
                    {
                        String.format(Locale.US, "%.2f " + resources.getString(R.string.volt), WheelData.getInstance().avgVoltagePerCell)
                    },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.user_distance),
                    {
                        String.format(
                            Locale.US,
                            "%.3f " + resources.getString(R.string.km),
                            WheelData.getInstance().userDistanceDouble)
                    },
                    false
                ),
                ViewBlockInfo(
                    resources.getString(R.string.consumption),
                    {
                        if (appConfig.useMph) {
                            String.format(
                                Locale.US,
                                "%.1f " + resources.getString(R.string.whmi),
                                Calculator.whByKm / kmToMilesMultiplier)
                        } else {
                            String.format(
                                Locale.US,
                                "%.1f " + resources.getString(R.string.whkm),
                                Calculator.whByKm
                            )
                        }
                    },
                    false
                )
        )

    fun setWheelModel(mWheelModel: String) {
        if (this.mWheelModel != mWheelModel) {
            this.mWheelModel = mWheelModel
            calcModelTextSize()
        }
    }

    fun updateViewBlocksVisibility() {
        for (block in mViewBlocks) {
            block.enabled = false
            block.index = -1
        }
        var index = 0
        for (title in appConfig.viewBlocks) {
            for (block in mViewBlocks) {
                if (block.title == title) {
                    block.index = index++
                    block.enabled = true
                    break
                }
            }
        }
        useMph = appConfig.useMph
        Arrays.sort(mViewBlocks)
    }

    fun resetBatteryLowest() {
        mBatteryLowest = 101
        refresh()
    }

    fun setSpeed(value: Int) {
        var speed = value
        if (mSpeed == speed) return
        mSpeed = speed
        val maxSpeed = appConfig.maxSpeed * 10
        speed = if (speed > maxSpeed) maxSpeed else speed
        targetSpeed = (abs(speed).toFloat() / maxSpeed * 112).roundToInt()
        refresh()
    }

    fun setBattery(battery: Int) {
        if (mBattery == battery) return
        mBattery = MathUtils.clamp(battery, 0, 100)
        targetBattery = (40f / 100f * mBattery).roundToInt()
        targetBatteryLowest = (40f / 100f * mBatteryLowest).roundToInt()
        refresh()
    }

    fun setBatteryLowest(battery: Int) {
        if (mBatteryLowest == battery) return
        mBatteryLowest = min(MathUtils.clamp(mBatteryLowest, 0, 100), battery)
        refresh()
    }

    fun setTemperature(temperature: Int) {
        if (mTemperature == temperature) return
        mTemperature = MathUtils.clamp(temperature, -100, 100)
        targetTemperature = 112 - (40f / 80f * MathUtils.clamp(mTemperature, 0, 80)).roundToInt()
        refresh()
    }

    fun setMaxTemperature(temperature: Int) {
        if (mMaxTemperature == temperature) return
        mMaxTemperature = temperature
        refresh()
    }

    fun setMaxPwm(pwm: Double) {
        if (mMaxPwm == pwm) return
        mMaxPwm = pwm
        refresh()
    }

    fun setPwm(value: Double) {
        var pwm = value
        if (pwm.isNaN()) { // fix crash
            pwm = 0.0
        }

        if (mPwm == pwm) return
        mPwm = pwm
        val maxSpeed = appConfig.maxSpeed
        pwm = if (abs(pwm) > maxSpeed) maxSpeed.toDouble() else pwm
        targetPwm = (pwm / maxSpeed.toDouble() * 112).roundToInt()
        refresh()
    }

    fun setRideTime(currentTime: String) {
        if (mCurrentTime == currentTime) return
        mCurrentTime = currentTime
        refresh()
    }

    fun setDistance(distance: Double) {
        if (mDistance == distance) return
        mDistance = distance
        refresh()
    }

    fun setTotalDistance(totalDistance: Double) {
        if (mTotalDistance == totalDistance) return
        mTotalDistance = totalDistance
        refresh()
    }

    fun setTopSpeed(topSpeed: Double) {
        if (mTopSpeed == topSpeed) return
        mTopSpeed = topSpeed
        refresh()
    }

    fun setVoltage(voltage: Double) {
        if (mVoltage == voltage) return
        mVoltage = voltage
        refresh()
    }

    fun setAverageSpeed(avg_speed: Double) {
        if (mAverageSpeed == avg_speed) return
        mAverageSpeed = avg_speed
        refresh()
    }

    fun setCurrent(value: Double) {
        var current = value
        if (mCurrent == current) return
        mCurrent = current
        val maxSpeed = appConfig.maxSpeed
        current = if (abs(current) > maxSpeed) maxSpeed.toDouble() else current
        targetCurrent = (current / maxSpeed.toDouble() * 112).roundToInt()
        refresh()
    }

    fun setPhaseCurrent(value: Double) {
        var current = value
        if (mPhaseCurrent == current) return
        mPhaseCurrent = current
        val maxSpeed = appConfig.maxSpeed
        current = if (abs(current) > maxSpeed) maxSpeed.toDouble() else current
        targetPhaseCurrent = (current / maxSpeed.toDouble() * 112).roundToInt()
        refresh()
    }

    private fun refresh() {
        if (!refreshDisplay) {
            refreshDisplay = true
            refreshHandler.postDelayed(refreshRunner, 30)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) {
            return
        }
        val landscape = w > h

        // Account for padding
        val xPad = (paddingLeft + paddingRight).toFloat()
        val ww = if (landscape) {
            // Horizontal : la place du compteur est la hauteur (marges du haut et du bas).
            h.toFloat() - (paddingTop + paddingBottom).toFloat()
        } else {
            w.toFloat() - xPad
        }
        outerStrokeWidth = ww / 8
        innerStrokeWidth = (outerStrokeWidth * 0.6).roundToInt().toFloat()
        oaDiameter = ww - outerStrokeWidth
        val oaRadius = oaDiameter / 2
        centerX = w / 2f
        centerY = if (landscape) h / 2f else ww / 2 + paddingTop
        val orLeft = centerX - oaRadius
        val orTop = centerY - oaRadius
        val orRight = centerX + oaRadius
        val orBottom = centerY + oaRadius
        outerArcRect[orLeft, orTop, orRight] = orBottom
        outerArcPaint.strokeWidth = outerStrokeWidth

        val imDiameter = oaDiameter - outerStrokeWidth - middleStrokeWidth - outerMediumPadding * 2
        var iaDiameter = 0f
        when (currentTheme) {
            R.style.OriginalTheme -> {
                iaDiameter = oaDiameter - outerStrokeWidth - innerStrokeWidth - innerOuterPadding * 2
            }
        }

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
                resources.getString(R.string.kmh),
                textPaint)
        speedTextKPHHeight = boundaryOfText.height().toFloat()
        val innerTextRectWidth = innerStrokeWidth.roundToInt()
        batteryTextRect[centerX - iaDiameter / 2 - innerTextRectWidth / 2f, centerY - innerTextRectWidth / 2f, centerX - iaDiameter / 2 + innerTextRectWidth / 2f] = centerY + innerTextRectWidth / 2f
        temperatureTextRect[centerX + iaDiameter / 2 - innerTextRectWidth / 2f, centerY - innerTextRectWidth / 2f, centerX + iaDiameter / 2 + innerTextRectWidth / 2f] = centerY + innerTextRectWidth / 2f
        innerArcTextSize = calculateFontSize(boundaryOfText, batteryTextRect, "88%", textPaint)
        innerArcPaint.strokeWidth = innerStrokeWidth
        calcModelTextSize()
        mTextBoxesBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        mCanvas = Canvas(mTextBoxesBitmap!!)
        if (landscape && w.toFloat() / h > 1.4 || !landscape && h.toFloat() / w > 1.1) {
            redrawTextBoxes()
        }
        versionPaint.textSize = (height / 50.0).roundToInt().toFloat()
        refresh()
    }

    private fun calcModelTextSize() {
        val modelTextRect = RectF(
                innerArcRect.left + innerOuterPadding * 2,
                innerArcRect.top + innerOuterPadding * 2,
                innerArcRect.right - innerOuterPadding * 2,
                innerArcRect.bottom - innerOuterPadding * 2)
        modelTextPath = Path()
        modelTextPath!!.addArc(modelTextRect, 190f, 160f)
        modelTextRect.bottom = modelTextRect.top + innerStrokeWidth * 1.2f
        modelTextPaint.textSize = calculateFontSize(boundaryOfText, modelTextRect, mWheelModel, modelTextPaint) / 2
    }

    private fun drawTextBox(header: String, value: String, canvas: Canvas, rect: RectF, paint: Paint, paintDescription: Paint) {
        var x = rect.centerX()
        var y = rect.centerY() - boxInnerPadding
        // Horizontal : blocs plats ; valeur et libellé ramenés à la hauteur du bloc et centrés
        // ensemble (en vertical, disposition inchangée).
        var labelY = y + boxTextSize * 0.7f
        val valueSize0 = paint.textSize
        val labelSize0 = paintDescription.textSize
        if (width > height) {
            val valueH = paint.textSize * 0.74f
            val labelH = paintDescription.textSize * 0.74f
            val gap = valueH * 0.22f
            val total = valueH + gap + labelH
            val room = rect.height() * 0.62f
            val k = if (total > room) room / total else 1f
            paint.textSize = valueSize0 * k
            paintDescription.textSize = labelSize0 * k
            y = rect.centerY() - total * k / 2f + valueH * k
            labelY = y + (gap + labelH) * k
        }
        var maxW = rect.width() * 0.9f
        // Thèmes animés avec icône : le texte se centre dans la place restant à droite de l'icône.
        if (skin != null && blockIcons.containsKey(header)) {
            val (ix, s) = iconGeometry(rect)
            val textLeft = ix + s * 0.5f + rect.width() * 0.03f
            val textRight = rect.right - (skin?.textRightInset(frameStyle, rect) ?: rect.width() * 0.06f)
            x = (textLeft + textRight) / 2f
            maxW = textRight - textLeft
        }
        // Thèmes animés : valeur en métal chromé (dégradé calé sur la hauteur du texte).
        skin?.let { paint.shader = it.metal(y - paint.textSize * 0.75f, y) }
        val valueSize = paint.textSize
        val wValue = paint.measureText(value)
        if (wValue > maxW) paint.textSize = valueSize * maxW / wValue
        canvas.drawText(value, x, y, paint)
        paint.textSize = valueSize0
        paint.shader = null
        // Libellé trop long : réduit pour rester dans son bloc.
        val size = paintDescription.textSize
        val wLabel = paintDescription.measureText(header)
        if (wLabel > maxW) paintDescription.textSize = size * maxW / wLabel
        canvas.drawText(header, x, labelY, paintDescription)
        paintDescription.textSize = labelSize0
    }

    /** Position (centre x) et taille de l'icône d'un bloc, à gauche, après le coin biseauté. */
    /** Style des cadres utilisé pour le dernier rendu des blocs (décalage des icônes). */
    private var frameStyle = FrameStyle.Neon

    private fun iconGeometry(rect: RectF): Pair<Float, Float> {
        val s = min(rect.height() * 0.36f, rect.width() * 0.17f)
        val shift = skin?.iconShift(frameStyle, rect) ?: 0f
        return Pair(rect.left + rect.width() * 0.07f + s / 2f + shift, s)
    }

    /** Icône de chaque bloc d'info (par libellé) ; le booléen ajoute le repère « maximum ». */
    private val blockIcons: Map<String, Pair<ThemeSkin.BlockIcon, Boolean>> by lazy {
        fun s(id: Int) = resources.getString(id)
        mapOf(
            s(R.string.pwm) to (ThemeSkin.BlockIcon.PULSE to false),
            s(R.string.max_pwm) to (ThemeSkin.BlockIcon.PULSE to true),
            s(R.string.voltage) to (ThemeSkin.BlockIcon.BOLT to false),
            s(R.string.average_riding_speed) to (ThemeSkin.BlockIcon.GAUGE to false),
            s(R.string.average_speed) to (ThemeSkin.BlockIcon.GAUGE to false),
            s(R.string.speed) to (ThemeSkin.BlockIcon.GAUGE to false),
            s(R.string.riding_time) to (ThemeSkin.BlockIcon.CLOCK to false),
            s(R.string.ride_time) to (ThemeSkin.BlockIcon.CLOCK to false),
            s(R.string.top_speed) to (ThemeSkin.BlockIcon.FLAG to false),
            s(R.string.distance) to (ThemeSkin.BlockIcon.PIN to false),
            s(R.string.total) to (ThemeSkin.BlockIcon.ROAD to false),
            s(R.string.wheel_distance) to (ThemeSkin.BlockIcon.ROAD to false),
            s(R.string.battery) to (ThemeSkin.BlockIcon.BATTERY to false),
            s(R.string.current) to (ThemeSkin.BlockIcon.SINE to false),
            s(R.string.phase_current) to (ThemeSkin.BlockIcon.SINE to false),
            s(R.string.maxcurrent) to (ThemeSkin.BlockIcon.SINE to true),
            s(R.string.maxphasecurrent) to (ThemeSkin.BlockIcon.SINE to true),
            s(R.string.power) to (ThemeSkin.BlockIcon.POWER to false),
            s(R.string.maxpower) to (ThemeSkin.BlockIcon.POWER to true),
            s(R.string.temperature) to (ThemeSkin.BlockIcon.THERMO to false),
            s(R.string.temperature2) to (ThemeSkin.BlockIcon.THERMO to false),
            s(R.string.maxtemperature) to (ThemeSkin.BlockIcon.THERMO to true),
        )
    }

    fun redrawTextBoxes() {
        // Vue masquée (réglages ouverts par-dessus) : taille nulle, rien à dessiner. Elle sera
        // redessinée par onSizeChanged dès qu'elle réapparaît.
        if (mTextBoxesBitmap == null || mCanvas == null || width <= 0 || height <= 0) {
            return
        }
        mTextBoxesBitmap!!.eraseColor(Color.TRANSPARENT)
        val w = width
        val h = height
        val landscape = w > h
        var countBlocks = 0
        for (block in mViewBlocks) {
            if (block.enabled) {
                countBlocks++
            }
        }
        if (countBlocks == 0) {
            return
        }
        var cols = 2
        var rows = (countBlocks / cols.toFloat() + 0.499f).roundToInt()
        boxRects = arrayOfNulls((cols + 1) * rows)
        if (landscape) {
            // Horizontal : deux colonnes de même largeur, à égale distance du compteur centré, et
            // calées sur sa hauteur (de son bord haut à son bord bas).
            var boxTop = paddingTop.toFloat()
            val boxH = (h - boxTop - paddingBottom - boxInnerPadding * (rows - 1)) / rows.toFloat()
            val gaugeOuter = oaDiameter + outerStrokeWidth
            val side = minOf(paddingLeft, paddingRight).toFloat()
            val boxW = ((w - gaugeOuter - side * 2) / cols.toFloat() - boxInnerPadding).coerceAtLeast(1f)
            var i = 0
            val boxLeft = side
            val boxLeft2 = w - boxW - side
            for (row in 0 until rows) {
                boxRects[i++] = RectF(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH)
                boxRects[i++] = RectF(boxLeft2, boxTop, boxLeft2 + boxW, boxTop + boxH)
                boxTop += boxH + boxInnerPadding
            }
        } else {
            var boxTop = boxTopPadding + outerArcRect.top + oaDiameter / 2 + (cos(Math.toRadians(54.0)) * (oaDiameter + outerStrokeWidth) / 2).toFloat()
            if (countBlocks == 1) {
                cols = 1
            } else {
                val hh = h - boxTop - paddingBottom - boxInnerPadding
                val ratio = w / hh
                rows = sqrt((countBlocks.toFloat() / ratio * 3).toDouble()).toInt()
                cols = (countBlocks / rows.toFloat() + 0.499f).roundToInt()
                // packing
                if (countBlocks != cols * rows) {
                    while (true) {
                        if (countBlocks / rows.toFloat() <= cols) {
                            rows--
                        } else {
                            rows++
                            break
                        }
                    }
                }
            }
            val boxH = (h - boxTop - paddingBottom) / rows.toFloat() - boxInnerPadding
            val boxW = (w - paddingRight) / cols.toFloat() - boxInnerPadding
            var i = 0
            for (row in 0 until rows) {
                var boxLeft = paddingLeft.toFloat()
                var col = 0
                while (col < cols && i < countBlocks) {
                    boxRects[i++] = RectF(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH)
                    boxLeft += boxW + boxInnerPadding
                    col++
                }
                boxTop += boxH + boxInnerPadding
            }
        }
        boxTextSize = calculateFontSize(boundaryOfText, boxRects[0]!!, "10000 km/h", textPaint, 2) * 1.2f
        boxTextHeight = boundaryOfText.height().toFloat()
        val paint = Paint(textPaint)
        paint.textSize = boxTextSize * 0.8f
        paint.color = getColorEx(R.color.wheelview_text)
        val paintDescription = Paint(paint)
        paintDescription.textSize = boxTextSize / 2f
        paintDescription.alpha = 150
        val skin = this.skin
        if (skin != null) {
            // Thèmes animés : cadres biseautés lumineux derrière le texte (mêmes emplacements),
            // rendus une seule fois puis réutilisés tant que la disposition ne change pas.
            val titles = mViewBlocks.filter { it.enabled }.map { it.title }
            // Même taille que le bitmap des blocs (toujours > 0), pas la taille courante de la vue.
            val fw = mTextBoxesBitmap!!.width
            val fh = mTextBoxesBitmap!!.height
            val frame = FrameStyle.fromInt(appConfig.frameStyleInt)
            frameStyle = frame
            val key = "${fw}x$fh-${skin.spec}-$frame-${titles.joinToString("|")}"
            if (skinFrames == null || skinFramesKey != key) {
                skinFrames?.recycle()
                skinFrames = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888).also { bmp ->
                    val c = Canvas(bmp)
                    for (k in 0 until countBlocks) boxRects[k]?.let { r ->
                        skin.drawBox(c, r, k, frame)
                        // Icône du bloc (même cache que les cadres : aucun coût par mise à jour).
                        blockIcons[titles.getOrNull(k)]?.let { (icon, max) ->
                            val (ix, s) = iconGeometry(r)
                            skin.drawIcon(c, icon, max, ix, r.centerY(), s, skin.boxColor(k))
                        }
                    }
                }
                skinFramesKey = key
            }
            mCanvas!!.drawBitmap(skinFrames!!, 0f, 0f, null)
            skin.styleBoxText(paint, paintDescription, frame)
        }
        try {
            var i = 0
            for (block in mViewBlocks) {
                if (block.enabled) {
                    drawTextBox(block.title, block.getValue(), mCanvas!!, boxRects[i++]!!, paint, paintDescription)
                }
            }
        } catch (e: Exception) {
            Timber.i("Draw exception: %s", e.message)
            e.printStackTrace()
        }
    }

    private fun getBlockIndexBy(x: Float, y: Float): Int {
        for ((i, box) in boxRects.withIndex()) {
            if (box != null && box.contains(x, y))
                return i
        }
        return -1
    }

    private fun interpolateColor(startColor: Int, endColor: Int, fraction: Float): Int {
        val startA = (startColor shr 24) and 0xFF
        val startR = (startColor shr 16) and 0xFF
        val startG = (startColor shr 8) and 0xFF
        val startB = startColor and 0xFF

        val endA = (endColor shr 24) and 0xFF
        val endR = (endColor shr 16) and 0xFF
        val endG = (endColor shr 8) and 0xFF
        val endB = endColor and 0xFF

        val a = (startA + fraction * (endA - startA)).toInt()
        val r = (startR + fraction * (endR - startR)).toInt()
        val g = (startG + fraction * (endG - startG)).toInt()
        val b = (startB + fraction * (endB - startB)).toInt()

        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun getPwmColor(value: Int): Int {
        if (value < appConfig.colorPwmStart) {
            return 0xAAFFFFFF.toInt()
        }

        if (value >= appConfig.colorPwmEnd) {
            return 0xFFFF0000.toInt()
        }

        val startColor = 0xAAFFFFAA.toInt()
        val endColor = 0xFFFF0000.toInt()

        val diff = appConfig.colorPwmEnd - appConfig.colorPwmStart
        val fraction = (value - appConfig.colorPwmStart) / diff.toFloat()

        return interpolateColor(startColor, endColor, fraction)
    }

    private fun drawOriginal(canvas: Canvas) {
        var currentDial: Int
        var pwmOnDial = false
        if (appConfig.valueOnDial == "2") {
            currentPwm = updateCurrentValue(targetPwm, currentPwm)
            currentDial = currentPwm
            pwmOnDial = true
        }
        else if (appConfig.valueOnDial == "1") {
            currentCurrent = updateCurrentValue2(targetCurrent, currentCurrent)
            currentDial = currentCurrent
        } else if (appConfig.valueOnDial == "3") {
            currentPhaseCurrent = updateCurrentValue2(targetPhaseCurrent, currentPhaseCurrent)
            currentDial = currentPhaseCurrent
        } else {
            currentSpeed = updateCurrentValue(targetSpeed, currentSpeed)
            currentDial = currentSpeed
        }
        currentTemperature = updateCurrentValue(targetTemperature, currentTemperature)
        currentBattery = updateCurrentValue(targetBattery, currentBattery)
        val pwmColor = getPwmColor(WheelData.getInstance().calculatedPwm.toInt())

        //####################################################
        //################# DRAW OUTER ARC ###################
        //####################################################
        val skin = ensureSkin()
        val style = if (isInEditMode) GaugeStyle.Round else GaugeStyle.fromInt(appConfig.gaugeStyleInt)
        val pwmNow = WheelData.getInstance().calculatedPwm
        if (style != GaugeStyle.Digital) skin?.drawRingFrame(canvas, outerArcRect, outerStrokeWidth)
        outerArcPaint.color = skin?.dimArcColor ?: getColorEx(R.color.wheelview_arc_dim)
        // Digital : pas d'arc ; LED : le fond est dessiné segment par segment (drawLedArc).
        if (style == GaugeStyle.Round || style == GaugeStyle.DualRing) {
            canvas.drawArc(outerArcRect, 144f, 252f, false, outerArcPaint)
        }
        // Thèmes animés : segments en dégradé d'accent (null), sauf PWM / valeur négative (couleur d'origine).
        var skinArcColor: Int? = null
        if (pwmOnDial) {
            outerArcPaint.color = pwmColor
            skinArcColor = pwmColor
        } else {
            if (currentDial >= 0) {
                outerArcPaint.color = getColorEx(R.color.wheelview_main_positive_dial)
            } else {
                outerArcPaint.color = getColorEx(R.color.wheelview_main_negative_dial)
                skinArcColor = outerArcPaint.color
            }
        }
        currentDial = abs(currentDial)
        if (style == GaugeStyle.Led) {
            drawLedArc(canvas, skin, skinArcColor, currentDial)
        } else if (style != GaugeStyle.Digital) {
            if (skin != null) {
                skin.drawArcGlow(canvas, outerArcRect, outerStrokeWidth, currentDial * 2.25f, skinArcColor)
                if (skinArcColor == null) outerArcPaint.shader = skin.arcShader(outerArcRect)
            }
            //###########TEST purp
            //currentSpeed = (int) Math.round(( mCurrent /(10*mMaxSpeed)) * 112);
            //########### <<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<,
            for (i in 0 until currentDial) {
                val value = (144 + i * 2.25).toFloat()
                canvas.drawArc(outerArcRect, value, 1.5f, false, outerArcPaint)
            }
        }
        outerArcPaint.shader = null

        //####################################################
        //################# DRAW INNER ARC ###################
        //####################################################
        if (style == GaugeStyle.DualRing) {
            drawPwmRing(canvas, skin, pwmNow, pwmColor)
        } else if (style != GaugeStyle.Digital) {
            innerArcPaint.color = getColorEx(R.color.wheelview_arc_dim)
            canvas.drawArc(innerArcRect, 144f, 90f, false, innerArcPaint)
            canvas.drawArc(innerArcRect, 306f, 90f, false, innerArcPaint)
            innerArcPaint.color = getColorEx(R.color.wheelview_battery_dial)
            for (i in 0..111) {
                if (i == targetBatteryLowest) innerArcPaint.color = getColorEx(R.color.wheelview_battery_low_dial)
                if (i == currentTemperature) innerArcPaint.color = getColorEx(R.color.wheelview_temperature_dial)
                if (i < currentBattery || i >= currentTemperature) {
                    val value = 144 + i * 2.25f
                    canvas.drawArc(innerArcRect, value, 1.5f, false, innerArcPaint)
                }
            }
        }

        //####################################################
        //################# DRAW SPEED TEXT ##################
        //####################################################
        val speed = if (appConfig.useMph) kmToMiles(mSpeed.toFloat()).roundToInt() else mSpeed
        val speedString: String = if (speed < 100) String.format(Locale.US, "%.1f", speed / 10.0) else String.format(Locale.US, "%02d", (speed / 10.0).roundToInt())
        val alarm1Speed = appConfig.alarm1Speed.toDouble()
        var normalSpeedColor = false
        if (appConfig.swapSpeedPwm) textPaint.color = pwmColor
        else if (!appConfig.pwmBasedAlarms && alarm1Speed * 10 > 0 && mSpeed >= alarm1Speed * 10) textPaint.color = getColorEx(R.color.accent)
        else { textPaint.color = getColorEx(R.color.wheelview_speed_text); normalSpeedColor = true }
        // Digital : chiffre agrandi (aucun arc autour), même centre que le style rond.
        val speedScale = if (style == GaugeStyle.Digital) DIGITAL_SPEED_SCALE else 1f
        textPaint.textSize = speedTextSize * speedScale
        val speedHeight = speedTextRect.height() * speedScale
        val speedBottom = speedTextRect.centerY() + speedHeight / 2f
        val mainText: String = if (appConfig.swapSpeedPwm) WheelData.getInstance().calculatedPwm.roundToInt().toString() else speedString
        // Thèmes animés : chiffres effet métal + halo (la couleur d'alerte reste prioritaire).
        if (skin != null && normalSpeedColor) skin.styleSpeedText(textPaint, speedBottom - speedHeight, speedBottom)
        canvas.drawText(mainText, outerArcRect.centerX(), speedBottom, textPaint)
        skin?.resetText(textPaint)
        textPaint.textSize = speedTextKPHSize
        val metric = if (appConfig.useMph) resources.getString(R.string.mph) else resources.getString(R.string.kmh)

        if (style == GaugeStyle.Digital && !appConfig.swapSpeedPwm) {
            drawDigitalFooter(canvas, skin, metric, speedBottom, speedHeight, pwmNow, pwmColor)
        } else if (appConfig.useShortPwm || isInEditMode || style == GaugeStyle.DualRing) {
            textPaint.textSize = speedTextKPHSize * 1.2f
            if (!appConfig.swapSpeedPwm) {
                val pwm = String.format("%02.0f%% / %02.0f%%", WheelData.getInstance().calculatedPwm, WheelData.getInstance().maxPwm)
                textPaint.color = if (style == GaugeStyle.DualRing) pwmAccent(skin, pwmNow, pwmColor) else pwmColor
                canvas.drawText(pwm, outerArcRect.centerX(), speedBottom + speedTextKPHHeight * 3.3f, textPaint)
                textPaint.color = getColorEx(R.color.wheelview_text)
            } else {
                val spd = speedString + metric
                textPaint.color = getColorEx(R.color.wheelview_text)
                canvas.drawText(spd, outerArcRect.centerX(), speedBottom + speedTextKPHHeight * 3.3f, textPaint)
            }
        } else {
            textPaint.color = getColorEx(R.color.wheelview_text)
            canvas.drawText(metric, outerArcRect.centerX(), speedTextRect.bottom + speedTextKPHHeight * 1.7f, textPaint)
        }

        //####################################################
        //######## DRAW BATTERY AND TEMPERATURE TEXT #########
        //####################################################
        // Seulement quand l'anneau intérieur batterie / température est affiché.
        if (WheelData.getInstance().isConnected && (style == GaugeStyle.Round || style == GaugeStyle.Led)) {
            textPaint.textSize = innerArcTextSize
            canvas.save()
            if (width > height) canvas.rotate(144 + currentBattery * 2.25f - 180, innerArcRect.centerX(), innerArcRect.centerY()) else canvas.rotate(144 + currentBattery * 2.25f - 180, innerArcRect.centerY(), innerArcRect.centerX())
            val bestBatteryString = String.format(Locale.US, "%02d%%", mBattery)
            canvas.drawText(bestBatteryString, batteryTextRect.centerX(), batteryTextRect.centerY(), textPaint)
            canvas.restore()
            canvas.save()
            /// true battery
            val customPercents = appConfig.customPercents
            if (appConfig.useBetterPercents || customPercents) {
                if (width > height) canvas.rotate(144 + -3.3f * 2.25f - 180, innerArcRect.centerX(), innerArcRect.centerY()) else canvas.rotate(144 + -2 * 2.25f - 180, innerArcRect.centerY(), innerArcRect.centerX())
                var batteryCalculateType = "true"
                if (customPercents && !WheelData.getInstance().isVoltageTiltbackUnsupported) batteryCalculateType = "custom"
                val batteryString = String.format(Locale.US, "%s", batteryCalculateType)
                canvas.drawText(batteryString, batteryTextRect.centerX(), batteryTextRect.centerY(), textPaint)
                canvas.restore()
                canvas.save()
            }
            if (width > height) canvas.rotate(143.5f + currentTemperature * 2.25f, innerArcRect.centerX(), innerArcRect.centerY()) else canvas.rotate(143.5f + currentTemperature * 2.25f, innerArcRect.centerY(), innerArcRect.centerX())
            canvas.drawText(mTemperature.toTempString(), temperatureTextRect.centerX(), temperatureTextRect.centerY(), textPaint)
            canvas.restore()
            canvas.save()

            // Max temperature
            if (width > height) canvas.rotate(-50f, innerArcRect.centerX(), innerArcRect.centerY()) else canvas.rotate(-50f, innerArcRect.centerY(), innerArcRect.centerX())
            canvas.drawText(mMaxTemperature.toTempString(), temperatureTextRect.centerX(), temperatureTextRect.centerY(), textPaint)
            canvas.restore()
            canvas.save()
        }

        // Wheel name
        if (style == GaugeStyle.Digital) {
            // Digital : le haut de l'écran porte la ligne PWM ; le nom passe en ligne droite au-dessus.
            val bottom = if (!appConfig.swapSpeedPwm) digitalNameBottom
                else speedBottom - speedHeight - speedTextKPHHeight * 0.8f
            drawDigitalWheelName(canvas, bottom)
        } else {
            canvas.drawTextOnPath(mWheelModel, modelTextPath!!, 0f, 0f, modelTextPaint)
        }

        // Draw text blocks bitmap
        drawTextBlocksBitmap(canvas)
    }

    private fun drawTextBlocksBitmap(canvas: Canvas) {
        canvas.drawBitmap(mTextBoxesBitmap!!, 0f, 0f, textPaint)
        refreshDisplay = currentSpeed != targetSpeed || currentCurrent != targetCurrent || currentPhaseCurrent != targetPhaseCurrent || currentBattery != targetBattery || currentTemperature != targetTemperature
        if (width * 1.2 < height) {
            canvas.drawText(versionString, (
                    width - paddingRight).toFloat(), (
                    height - paddingBottom).toFloat(),
                versionPaint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        when (currentTheme) {
            R.style.OriginalTheme -> drawOriginal(canvas)
        }
        if (!isInEditMode) drawWeather(canvas)
    }

    // region Styles de compteur (Paramètres › Application › Style du compteur)
    private val gaugeBarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gaugeBarRect = RectF()

    /** Couleur du PWM : 2e couleur du thème tant qu'il est bas, puis la couleur d'alerte PWM. */
    private fun pwmAccent(skin: ThemeSkin?, pwm: Double, pwmColor: Int): Int =
        if (skin != null && pwm < appConfig.colorPwmStart) skin.secondary else pwmColor

    /** LED : gros segments couleur du thème, orange puis rouge près du maximum du cadran. */
    private fun drawLedArc(canvas: Canvas, skin: ThemeSkin?, skinArcColor: Int?, dial: Int) {
        val lit = dial / 112f
        val step = 252f / LED_SEGMENTS
        val baseColor = outerArcPaint.color
        val dimColor = skin?.dimArcColor ?: getColorEx(R.color.wheelview_arc_dim)
        skin?.drawArcGlow(canvas, outerArcRect, outerStrokeWidth, dial * 2.25f, skinArcColor)
        for (k in 0 until LED_SEGMENTS) {
            val t = (k + 0.5f) / LED_SEGMENTS
            outerArcPaint.shader = null
            when {
                t > lit -> outerArcPaint.color = dimColor
                t >= LED_RED_FROM -> outerArcPaint.color = LED_RED
                t >= LED_ORANGE_FROM -> outerArcPaint.color = LED_ORANGE
                skin != null && skinArcColor == null -> outerArcPaint.shader = skin.arcShader(outerArcRect)
                else -> outerArcPaint.color = baseColor
            }
            canvas.drawArc(outerArcRect, 144f + k * step, step * 0.72f, false, outerArcPaint)
        }
        outerArcPaint.shader = null
    }

    /** Double anneau : l'anneau intérieur montre le PWM (0 à 100 %) au lieu de batterie / température. */
    private fun drawPwmRing(canvas: Canvas, skin: ThemeSkin?, pwm: Double, pwmColor: Int) {
        innerArcPaint.color = skin?.dimArcColor ?: getColorEx(R.color.wheelview_arc_dim)
        canvas.drawArc(innerArcRect, 144f, 252f, false, innerArcPaint)
        val ticks = (pwm.coerceIn(0.0, 100.0) * 1.12).roundToInt()
        innerArcPaint.color = pwmAccent(skin, pwm, pwmColor)
        for (i in 0 until ticks) {
            canvas.drawArc(innerArcRect, 144 + i * 2.25f, 1.5f, false, innerArcPaint)
        }
    }

    /**
     * Digital : unité sous le chiffre géant ; valeur et barre de PWM au-dessus (le haut de l'anneau
     * est libre, le bas touche les blocs d'infos).
     */
    private fun drawDigitalFooter(canvas: Canvas, skin: ThemeSkin?, metric: String, speedBottom: Float, speedHeight: Float, pwm: Double, pwmColor: Int) {
        val cx = outerArcRect.centerX()
        textPaint.color = getColorEx(R.color.wheelview_text)
        textPaint.textSize = speedTextKPHSize
        canvas.drawText(metric, cx, speedBottom + speedTextKPHHeight * 1.7f, textPaint)

        val barW = oaDiameter * 0.5f
        val barH = speedTextKPHHeight * 0.55f
        val top = speedBottom - speedHeight - speedTextKPHHeight * 1.8f
        val radius = barH / 2f
        gaugeBarRect.set(cx - barW / 2f, top, cx + barW / 2f, top + barH)
        gaugeBarPaint.color = skin?.dimArcColor ?: getColorEx(R.color.wheelview_arc_dim)
        canvas.drawRoundRect(gaugeBarRect, radius, radius, gaugeBarPaint)
        val color = pwmAccent(skin, pwm, pwmColor)
        val fill = (pwm / 100.0).coerceIn(0.0, 1.0).toFloat()
        if (fill > 0f) {
            gaugeBarRect.right = gaugeBarRect.left + max(barH, barW * fill)
            gaugeBarPaint.color = color
            canvas.drawRoundRect(gaugeBarRect, radius, radius, gaugeBarPaint)
        }
        textPaint.color = color
        textPaint.textSize = speedTextKPHSize * 1.1f
        val text = String.format(Locale.US, "PWM %02.0f%% / %02.0f%%", pwm, WheelData.getInstance().maxPwm)
        val pwmBaseline = top - speedTextKPHHeight * 0.6f
        canvas.drawText(text, cx, pwmBaseline, textPaint)
        textPaint.color = getColorEx(R.color.wheelview_text)
        // Bas de la zone libre au-dessus de la ligne PWM (pour le nom de la roue).
        digitalNameBottom = pwmBaseline - speedTextKPHHeight * 1.1f - speedTextKPHHeight * 0.5f
    }

    /** Bas de la zone réservée au nom de la roue en style Digital (calculé par drawDigitalFooter). */
    private var digitalNameBottom = 0f

    /**
     * Style Digital : nom de la roue en ligne droite, centré, dont la base est à [bottom]. Taille
     * réduite si le nom est long ou si la place manque sous le haut du compteur ; rien n'est
     * dessiné s'il ne reste pas de place lisible.
     */
    private fun drawDigitalWheelName(canvas: Canvas, bottom: Float) {
        if (mWheelModel.isBlank()) return
        val size0 = modelTextPaint.textSize
        val maxW = oaDiameter * 0.6f
        var size = speedTextKPHSize
        val w = modelTextPaint.apply { textSize = size }.measureText(mWheelModel)
        if (w > maxW) size *= maxW / w
        val room = bottom - outerArcRect.top
        if (size > room) size = room
        if (size >= speedTextKPHSize * 0.45f) {
            modelTextPaint.textSize = size
            canvas.drawText(mWheelModel, outerArcRect.centerX(), bottom, modelTextPaint)
        }
        modelTextPaint.textSize = size0
    }
    // endregion

    // region Habillage des thèmes animés (Xtremwheel)
    private var skin: ThemeSkin? = null
    private var skinFrames: Bitmap? = null
    private var skinFramesKey = ""
    private val skinListener: () -> Unit = { post { ensureSkin(); invalidate() } }

    /** Met l'habillage en phase avec le thème choisi ; redessine les blocs s'il a changé. */
    private fun ensureSkin(): ThemeSkin? {
        if (isInEditMode) return null
        val spec = ThemeBackgrounds.currentSpec
        if (skin?.spec != spec) {
            skin = spec?.let { ThemeSkin(it, resources.displayMetrics.density) }
            redrawTextBoxes()
        }
        return skin
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!isInEditMode) ThemeBackgrounds.listeners.add(skinListener)
    }

    override fun onDetachedFromWindow() {
        ThemeBackgrounds.listeners.remove(skinListener)
        super.onDetachedFromWindow()
    }
    // endregion

    // region Météo (Xtremwheel)
    private val weatherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }

    /**
     * Météo compacte dans le coin supérieur gauche du carré qui entoure le cadran : zone vide en
     * portrait comme en paysage (les blocs d'infos sont dessous ou sur les côtés). Rien n'est
     * décalé ; la taille du texte s'adapte à la place libre entre le coin et l'arc.
     */
    private fun drawWeather(canvas: Canvas) {
        val w = WeatherService.current ?: return
        if (outerStrokeWidth <= 0f) return
        val outerR = (oaDiameter + outerStrokeWidth) / 2f
        val left = centerX - outerR + outerStrokeWidth * 0.08f
        val top = centerY - outerR
        weatherPaint.typeface = textPaint.typeface
        weatherPaint.color = getColorEx(R.color.wheelview_text)
        weatherPaint.alpha = if (w.isStale) 130 else 230

        fun fit(text: String, baseline: Float, maxSize: Float): Float {
            // Largeur libre à cette hauteur : du bord gauche du carré jusqu'à l'arc extérieur.
            val dy = centerY - baseline
            if (dy >= outerR) return maxSize
            val free = outerR - sqrt(outerR * outerR - dy * dy) - outerStrokeWidth * 0.12f
            weatherPaint.textSize = maxSize
            val width = weatherPaint.measureText(text)
            return if (width <= free) maxSize else maxSize * free / width
        }

        val mainText = WeatherFormat.main(w, appConfig.useFahrenheit)
        val mainMax = outerStrokeWidth * 0.42f
        val y1 = top + mainMax * 1.05f
        val mainSize = fit(mainText, y1, mainMax)
        if (mainSize < outerStrokeWidth * 0.18f) return // vraiment pas la place : on n'affiche rien
        weatherPaint.textSize = mainSize
        canvas.drawText(mainText, left, y1, weatherPaint)

        // Vent (ou âge de la donnée hors-ligne), seulement s'il reste assez de place.
        val subText = WeatherFormat.secondary(w, appConfig.useMph)
        val subMax = mainSize * 0.62f
        val y2 = y1 + subMax * 1.35f
        val subSize = fit(subText, y2, subMax)
        if (subSize >= mainSize * 0.45f) {
            weatherPaint.textSize = subSize
            canvas.drawText(subText, left, y2, weatherPaint)
        }
    }
    // endregion

    private fun updateCurrentValue(target: Int, current: Int): Int {
        return if (target > current) current + 1 else if (current > target) current - 1 else target
    }

    private fun updateCurrentValue2(target: Int, current: Int): Int {
        return if (target > 0) {
            if (target > current) target else if (current > target) current - 1 else target
        } else {
            if (target < current) target else if (current > target) current + 1 else target
        }
    }

    private fun calculateFontSize(textBounds: Rect, textContainer: RectF, text: String, textPaint: Paint, lines: Int = 1): Float {
        textPaint.textSize = 100f
        textPaint.getTextBounds(text, 0, text.length, textBounds)
        val h = textBounds.height()
        val w = textPaint.measureText(text)
        var targetH = textContainer.height()
        if (lines != 1) {
            targetH /= (lines.toFloat() * 1.2).toFloat()
        }
        val targetW = textContainer.width()
        val sizeH = targetH / h * 100f
        val sizeW = targetW / w * 100f
        val result = min(sizeH, sizeW)
        textPaint.textSize = result
        textPaint.getTextBounds(text, 0, text.length, textBounds)
        return result
    }

    private fun onChangeTheme() {
        val tfTest = if (isInEditMode) null else ThemeManager.getTypeface(context)
        when (currentTheme) {
            R.style.OriginalTheme -> {
                outerStrokeWidth = dpToPx(context, 40).toFloat()
                innerStrokeWidth = dpToPx(context, 25).toFloat()
                innerOuterPadding = dpToPx(context, 5).toFloat()
                innerTextPadding = 0f
                boxTopPadding = dpToPx(context, 10).toFloat()
                boxOuterPadding = dpToPx(context, 10).toFloat()
                boxInnerPadding = dpToPx(context, 10).toFloat()
                outerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                outerArcPaint.isAntiAlias = true
                outerArcPaint.strokeWidth = outerStrokeWidth
                outerArcPaint.style = Paint.Style.STROKE
                innerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                innerArcPaint.isAntiAlias = true
                innerArcPaint.strokeWidth = innerStrokeWidth
                innerArcPaint.style = Paint.Style.STROKE
                textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = tfTest
                modelTextPaint = Paint(textPaint)
                modelTextPaint.color = getColorEx(R.color.wheelview_text)
                versionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                versionPaint.textAlign = Paint.Align.RIGHT
                versionPaint.color = getColorEx(R.color.wheelview_versiontext)
                versionPaint.typeface = tfTest
            }
        }
    }

    private val gestureDetector = GestureDetector(
        context, object : GestureDetector.SimpleOnGestureListener() {
            // Actions tactiles configurables (Paramètres > Actions tactiles).
            // - Simple tap : onSingleTapConfirmed attend la fin du délai de double tap, donc un
            //   double tap ne le déclenche jamais. Si aucune action n'est réglée sur le double tap,
            //   le simple tap part dès le relâchement (pas d'attente inutile).
            // - Appui long : ignoré juste après un double tap (second toucher maintenu).
            private var lastDoubleTapAt = 0L

            private fun doubleTapUsed() =
                TapActions.actionFor(TapActions.Gesture.DOUBLE) != TapActions.Action.NONE

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isInEditMode) return true
                lastDoubleTapAt = SystemClock.uptimeMillis()
                TapActions.perform(context, TapActions.Gesture.DOUBLE)
                return true
            }

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (!isInEditMode && !doubleTapUsed()) {
                    return TapActions.perform(context, TapActions.Gesture.SINGLE) != null
                }
                return super.onSingleTapUp(e)
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!isInEditMode && doubleTapUsed()) {
                    return TapActions.perform(context, TapActions.Gesture.SINGLE) != null
                }
                return super.onSingleTapConfirmed(e)
            }

            override fun onLongPress(e: MotionEvent) {
                super.onLongPress(e)
                if (isInEditMode || SystemClock.uptimeMillis() - lastDoubleTapAt < 1000) {
                    return
                }
                if (TapActions.perform(context, TapActions.Gesture.LONG) != null) {
                    return
                }
                // Aucune action configurée : comportement d'origine (remplacer un bloc d'info).
                val i = getBlockIndexBy(e.x, e.y)
                if (i == -1) {
                    return
                }
                Alarms.vibrate(context, longArrayOf(0, 50, 50))
                val currentTitle = mViewBlocks.filter { it.enabled }[i].title
                val items = mViewBlocks.filter { !it.enabled }.map { block -> block.title }
                AlertDialog.Builder(context, R.style.OriginalTheme_Dialog_Alert)
                    .setIcon(R.drawable.ic_baseline_dashboard_customize_24)
                    .setTitle(
                        String.format(
                            context.getString(R.string.replace_info_block),
                            currentTitle
                        )
                    )
                    .setItems(items.toTypedArray()) { _, which ->
                        val title = items[which]
                        val newBlocks = appConfig.viewBlocks
                        newBlocks[newBlocks.indexOf(currentTitle)] = title
                        appConfig.viewBlocks = newBlocks
                        updateViewBlocksVisibility()
                        redrawTextBoxes()
                    }
                    .setCancelable(true)
                    .show()
                    .setBlackIcon()
                // Toast.makeText(context, "long press: " + e.x + " " + e.y + " | " + i, Toast.LENGTH_SHORT).show()
            }
        })

    init {
        if (isInEditMode) {
            currentTheme = R.style.OriginalTheme
            mSpeed = 380
            targetSpeed = (mSpeed.toFloat() / 500 * 112).roundToInt()
            currentSpeed = targetSpeed
            mCurrent = 15.0
            mPhaseCurrent = 15.0
            targetCurrent = (mSpeed.toFloat() / 500 * 112).roundToInt()
            currentCurrent = 15
            currentPhaseCurrent = 15
            targetPhaseCurrent = (mSpeed.toFloat() / 500 * 112).roundToInt()
            mTemperature = 35
            mMaxTemperature = 70
            targetTemperature = 112 - (40f / 80f * MathUtils.clamp(mTemperature, 0, 80)).roundToInt()
            currentTemperature = targetTemperature
            mBattery = 50
            mBatteryLowest = 30
            targetBatteryLowest = 10
            targetBattery = (40f / 100f * MathUtils.clamp(mBattery, 0, 100)).roundToInt()
            currentBattery = targetBattery
            mWheelModel = "GotInSong Z10"
            try {
                val wd = WheelData()
                val wdField = WheelData::class.java.getDeclaredField("mInstance")
                wdField.isAccessible = true
                wdField[null] = wd
                ReflectUtil.SetPrivateField(wd, "mCalculatedPwm", 0.05)
                ReflectUtil.SetPrivateField(wd, "mMaxPwm", 0.97)
                ReflectUtil.SetPrivateField(wd, "mConnectionState", true)
            } catch (ignored: Exception) {
            }
        } else {
            currentTheme = appConfig.appTheme
        }

        useMph = appConfig.useMph
        mViewBlocks = viewBlockInfo
        updateViewBlocksVisibility()
        onChangeTheme()
        setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            true
        }
    }

    private companion object {
        /** Taille du chiffre en style Digital (par rapport au style rond). */
        const val DIGITAL_SPEED_SCALE = 1.4f
        const val LED_SEGMENTS = 28
        const val LED_ORANGE_FROM = 0.62f
        const val LED_RED_FROM = 0.82f
        const val LED_ORANGE = 0xFFFF9D2E.toInt()
        const val LED_RED = 0xFFFF3B30.toInt()
    }
}
