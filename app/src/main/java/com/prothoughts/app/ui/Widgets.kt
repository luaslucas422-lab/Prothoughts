package com.prothoughts.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Square-cornered switch. */
class ToggleView(ctx: Context, initial: Boolean = false) : View(ctx) {

    var onChange: ((Boolean) -> Unit)? = null
    var checked: Boolean = initial
        private set

    private var t = if (initial) 1f else 0f
    private var anim: ValueAnimator? = null
    private var hover = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    fun setChecked(v: Boolean, animate: Boolean = true) {
        if (v == checked) return
        checked = v
        anim?.cancel()
        if (!animate || !isAttachedToWindow) {
            t = if (v) 1f else 0f
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(t, if (v) 1f else 0f).apply {
            duration = 140
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(44.dp, 24.dp)

    override fun onDraw(canvas: Canvas) {
        val a = if (isEnabled) 255 else 100
        r.set(0.5f, 0.5f, width - 0.5f, height - 0.5f)
        p.style = Paint.Style.FILL
        p.color = mix(Palette.SURFACE_2, Palette.ACCENT, t)
        p.alpha = a
        canvas.drawRoundRect(r, 5.dpf, 5.dpf, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = if (hover && isEnabled) mix(Palette.TEXT_3, Palette.ACCENT, t) else mix(Palette.LINE_STRONG, Palette.ACCENT, t)
        p.alpha = a
        canvas.drawRoundRect(r, 5.dpf, 5.dpf, p)

        val s = 16.dpf
        val pad = 4.dpf
        val x = pad + t * (width - 2 * pad - s)
        r.set(x, (height - s) / 2f, x + s, (height + s) / 2f)
        p.style = Paint.Style.FILL
        p.color = mix(Palette.TEXT_2, Palette.ON_ACCENT, t)
        p.alpha = a
        canvas.drawRoundRect(r, 3.dpf, 3.dpf, p)
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (!isEnabled) return true
        setChecked(!checked)
        onChange?.invoke(checked)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (event.actionMasked == MotionEvent.ACTION_UP &&
            event.x in 0f..width.toFloat() && event.y in 0f..height.toFloat()
        ) {
            performClick()
        }
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                hover = true
                invalidate()
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                hover = false
                invalidate()
            }
        }
        return super.onHoverEvent(event)
    }
}

/** Slider with optional tick marks and labels for preset values. */
class SliderView(
    ctx: Context,
    private val min: Float,
    private val max: Float,
    private val step: Float,
    initial: Float,
    private val ticks: List<Float> = emptyList(),
    private val tickText: ((Float) -> String)? = null,
) : View(ctx) {

    /** Called while dragging (done = false) and once on release (done = true). */
    var onChange: ((value: Float, done: Boolean) -> Unit)? = null
    var value: Float = snap(initial)
        private set

    private var dragging = false
    private var hover = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.spf
        typeface = Type.medium
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
    }
    private val inset = 14.dpf
    private val trackY = 14.dpf

    init {
        isClickable = true
    }

    fun setValue(v: Float) {
        value = snap(v)
        invalidate()
    }

    private fun snap(v: Float): Float {
        val c = v.coerceIn(min, max)
        if (step <= 0f) return c
        return (min + ((c - min) / step).roundToInt() * step).coerceIn(min, max)
    }

    private fun xOf(v: Float) = inset + (v - min) / (max - min) * (width - 2 * inset)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = if (tickText != null && ticks.isNotEmpty()) 46.dp else 28.dp
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onDraw(canvas: Canvas) {
        val a = if (isEnabled) 255 else 110
        val half = 2.dpf
        p.color = Palette.LINE_STRONG
        p.alpha = a
        canvas.drawRoundRect(inset, trackY - half, width - inset, trackY + half, half, half, p)
        p.color = Palette.ACCENT
        p.alpha = a
        canvas.drawRoundRect(inset, trackY - half, xOf(value), trackY + half, half, half, p)

        for (t in ticks) {
            val x = xOf(t)
            p.color = if (t <= value + 1e-4f) Palette.ACCENT else Palette.LINE_STRONG
            p.alpha = a
            canvas.drawRect(x - 0.75.dpf, trackY + 7.dpf, x + 0.75.dpf, trackY + 12.dpf, p)
            val label = tickText?.invoke(t) ?: continue
            tp.color = if (abs(t - value) < step / 2f + 1e-4f) Palette.TEXT else Palette.TEXT_3
            tp.alpha = a
            canvas.drawText(label, x, trackY + 27.dpf, tp)
        }

        val x = xOf(value)
        if ((dragging || hover) && isEnabled) {
            p.color = 0x33E9B44C
            canvas.drawCircle(x, trackY, 14.dpf, p)
        }
        p.color = Palette.ACCENT
        p.alpha = a
        canvas.drawCircle(x, trackY, 8.dpf, p)
        p.color = Palette.TEXT
        p.alpha = a
        canvas.drawCircle(x, trackY, 5.5.dpf, p)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                update(event.x, false)
            }
            MotionEvent.ACTION_MOVE -> update(event.x, false)
            MotionEvent.ACTION_UP -> {
                dragging = false
                update(event.x, true)
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                invalidate()
                onChange?.invoke(value, true)
            }
        }
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                hover = true
                invalidate()
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                hover = false
                invalidate()
            }
        }
        return super.onHoverEvent(event)
    }

    private fun update(x: Float, done: Boolean) {
        val frac = ((x - inset) / (width - 2 * inset)).coerceIn(0f, 1f)
        val v = snap(min + frac * (max - min))
        val changed = v != value
        value = v
        invalidate()
        if (changed || done) onChange?.invoke(v, done)
    }
}

/** Row of mutually exclusive options. selectedIndex may be -1 when nothing matches. */
class SegmentedView(ctx: Context, options: List<String>, selected: Int, equal: Boolean = true) : LinearLayout(ctx) {

    var onSelect: ((Int) -> Unit)? = null
    var selectedIndex = selected
        private set
    private val items = ArrayList<TextView>()

    init {
        orientation = HORIZONTAL
        background = box(Palette.SURFACE_2, Palette.LINE, 6.dpf)
        setPadding(3.dp, 3.dp, 3.dp, 3.dp)
        options.forEachIndexed { i, s ->
            val tv = TextView(ctx).apply {
                text = s
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Type.medium
                fontFeatureSettings = "tnum"
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(14.dp, 0, 14.dp, 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (this@SegmentedView.isEnabled) {
                        select(i)
                        onSelect?.invoke(i)
                    }
                }
            }
            items += tv
            val params = if (equal) LayoutParams(0, 30.dp, 1f) else LayoutParams(LayoutParams.WRAP_CONTENT, 30.dp)
            if (i > 0) params.leftMargin = 2.dp
            addView(tv, params)
        }
        restyle()
    }

    fun select(i: Int) {
        selectedIndex = i
        restyle()
    }

    private fun restyle() {
        items.forEachIndexed { i, tv ->
            val on = i == selectedIndex
            tv.setTextColor(if (on) Palette.ACCENT else Palette.TEXT_2)
            tv.background = StateListDrawable().apply {
                if (on) {
                    addState(intArrayOf(), box(Palette.ACCENT_SOFT, Palette.ACCENT_LINE, 4.dpf))
                } else {
                    addState(intArrayOf(android.R.attr.state_hovered), box(Palette.HOVER, 0, 4.dpf))
                    addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
                }
            }
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.45f
        items.forEach { it.isEnabled = enabled }
    }
}

/** Readout tile: caption, large value with unit, a sub line and an optional sparkline. */
class StatTile(ctx: Context, private val label: String) : View(ctx) {

    private var value = "--"
    private var unit = ""
    private var sub = ""
    private var subColor = Palette.TEXT_2
    private var spark: FloatArray? = null
    private var sparkMin = Float.NaN
    private var sparkMax = Float.NaN

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.spf
        typeface = Type.medium
        letterSpacing = 0.1f
        color = Palette.TEXT_3
    }
    private val valueP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 30.spf
        typeface = Type.light
        color = Palette.TEXT
        fontFeatureSettings = "tnum"
    }
    private val unitP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13.spf
        typeface = Type.medium
        color = Palette.TEXT_2
    }
    private val subP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12.spf
        typeface = Type.regular
        fontFeatureSettings = "tnum"
    }
    private val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5.dpf
        strokeJoin = Paint.Join.ROUND
        color = Palette.ACCENT
    }
    private val areaP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AE9B44C }
    private val rect = RectF()
    private val path = Path()

    fun set(
        value: String,
        unit: String = this.unit,
        sub: String = this.sub,
        subColor: Int = Palette.TEXT_2,
        spark: FloatArray? = null,
        min: Float = Float.NaN,
        max: Float = Float.NaN,
    ) {
        this.value = value
        this.unit = unit
        this.sub = sub
        this.subColor = subColor
        this.spark = spark
        sparkMin = min
        sparkMax = max
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 108.dp)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        fill.style = Paint.Style.FILL
        fill.color = Palette.SURFACE
        canvas.drawRoundRect(rect, 6.dpf, 6.dpf, fill)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 1f
        fill.color = Palette.LINE
        canvas.drawRoundRect(rect, 6.dpf, 6.dpf, fill)

        val pad = 16.dpf
        canvas.drawText(label.uppercase(), pad, pad + 10.spf, labelP)
        val vy = 66.dpf
        canvas.drawText(value, pad, vy, valueP)
        if (unit.isNotEmpty()) canvas.drawText(unit, pad + valueP.measureText(value) + 6.dpf, vy, unitP)
        subP.color = subColor
        val subText = TextUtils.ellipsize(sub, android.text.TextPaint(subP), w - 2 * pad, TextUtils.TruncateAt.END)
        canvas.drawText(subText.toString(), pad, h - 15.dpf, subP)

        val data = spark ?: return
        if (data.size < 2) return
        var lo = if (sparkMin.isNaN()) data.minOrNull() ?: 0f else sparkMin
        var hi = if (sparkMax.isNaN()) data.maxOrNull() ?: 1f else sparkMax
        if (hi - lo < 1e-3f) {
            hi += 1f
            lo -= 1f
        }
        val left = w * 0.56f
        val right = w - pad
        val top = 30.dpf
        val bottom = 70.dpf
        path.reset()
        for (i in data.indices) {
            val x = left + (right - left) * i / (data.size - 1)
            val y = bottom - (bottom - top) * ((data[i] - lo) / (hi - lo)).coerceIn(0f, 1f)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, lineP)
        path.lineTo(right, bottom)
        path.lineTo(left, bottom)
        path.close()
        canvas.drawPath(path, areaP)
    }
}
