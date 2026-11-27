package com.prothoughts.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

val Number.dp: Int get() = (toFloat() * Resources.getSystem().displayMetrics.density).roundToInt()
val Number.dpf: Float get() = toFloat() * Resources.getSystem().displayMetrics.density
val Number.spf: Float
    get() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, toFloat(), Resources.getSystem().displayMetrics)

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

object Palette {
    const val BG = 0xFF0B0C0E.toInt()
    const val RAIL = 0xFF0E0F12.toInt()
    const val SURFACE = 0xFF14161A.toInt()
    const val SURFACE_2 = 0xFF1B1E23.toInt()
    const val LINE = 0xFF23272D.toInt()
    const val LINE_STRONG = 0xFF343941.toInt()
    const val TEXT = 0xFFE9EBEE.toInt()
    const val TEXT_2 = 0xFF9BA1A9.toInt()
    const val TEXT_3 = 0xFF656B74.toInt()
    const val ACCENT = 0xFFE9B44C.toInt()
    const val ACCENT_SOFT = 0x1FE9B44C
    const val ACCENT_LINE = 0x66E9B44C
    const val ON_ACCENT = 0xFF17130A.toInt()
    const val GOOD = 0xFF5FBF8F.toInt()
    const val WARN = 0xFFE08A3C.toInt()
    const val BAD = 0xFFE0564F.toInt()
    const val HOVER = 0x0FFFFFFF
}

object Type {
    val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val light: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    val condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    val mono: Typeface = Typeface.MONOSPACE
}

fun mix(a: Int, b: Int, t: Float): Int {
    val u = t.coerceIn(0f, 1f)
    fun ch(shift: Int) = (((a shr shift) and 0xFF) + (((b shr shift) and 0xFF) - ((a shr shift) and 0xFF)) * u).roundToInt()
    return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

fun box(fill: Int, stroke: Int = 0, radius: Float = 6.dpf): GradientDrawable = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = radius
    if (stroke != 0) setStroke(1.dp.coerceAtLeast(1), stroke)
}

fun lp(
    w: Int = MATCH,
    h: Int = WRAP,
    weight: Float = 0f,
    l: Int = 0,
    t: Int = 0,
    r: Int = 0,
    b: Int = 0,
): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h, weight).apply { setMargins(l, t, r, b) }

fun Context.text(
    s: CharSequence,
    size: Float = 14f,
    color: Int = Palette.TEXT,
    face: Typeface = Type.regular,
): TextView = TextView(this).apply {
    text = s
    setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    setTextColor(color)
    typeface = face
    setLineSpacing(0f, 1.15f)
}

fun Context.caption(s: String): TextView =
    text(s.uppercase(), 11f, Palette.TEXT_3, Type.medium).apply { letterSpacing = 0.1f }

fun Context.vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.line(): View = View(this).apply {
    setBackgroundColor(Palette.LINE)
    layoutParams = lp(MATCH, 1)
}

/** Equal-width columns with a fixed gap. */
fun Context.columns(gap: Int, vararg views: View): LinearLayout = hbox().apply {
    gravity = Gravity.TOP
    views.forEachIndexed { i, v -> addView(v, lp(0, WRAP, 1f, l = if (i == 0) 0 else gap)) }
}

/** A titled settings card. */
class Card(ctx: Context, title: String? = null, desc: String? = null, trailing: View? = null) : LinearLayout(ctx) {
    val body: LinearLayout = ctx.vbox()
    private val headerless = title == null

    init {
        orientation = VERTICAL
        background = box(Palette.SURFACE, Palette.LINE)
        setPadding(22.dp, 20.dp, 22.dp, 20.dp)
        if (title != null) {
            val head = ctx.hbox().apply { gravity = Gravity.TOP }
            val col = ctx.vbox()
            col.addView(ctx.text(title, 16f, Palette.TEXT, Type.medium))
            if (desc != null) col.addView(ctx.text(desc, 13f, Palette.TEXT_2), lp(t = 4.dp))
            head.addView(col, lp(0, WRAP, 1f))
            if (trailing != null) head.addView(trailing, lp(WRAP, WRAP, l = 16.dp))
            addView(head, lp())
        }
        addView(body, lp())
    }

    fun add(v: View, top: Int = 16.dp): Card {
        body.addView(v, lp(t = if (headerless && body.childCount == 0) 0 else top))
        return this
    }
}

/** Title and description on the left, a control on the right, a hairline above. */
fun Context.settingRow(title: String, desc: String?, control: View?, withLine: Boolean = true): LinearLayout {
    val wrap = vbox()
    if (withLine) wrap.addView(line())
    val row = hbox().apply { setPadding(0, 14.dp, 0, 14.dp) }
    val col = vbox()
    col.addView(text(title, 14f, Palette.TEXT, Type.medium))
    if (desc != null) col.addView(text(desc, 12.5f, Palette.TEXT_2), lp(t = 3.dp))
    row.addView(col, lp(0, WRAP, 1f))
    if (control != null) row.addView(control, lp(WRAP, WRAP, l = 24.dp))
    wrap.addView(row, lp())
    return wrap
}

/** A slider with its title and live value above it. */
class SliderRow(ctx: Context, title: String, desc: String?, val slider: SliderView, withLine: Boolean = true) :
    LinearLayout(ctx) {
    val valueText: TextView = ctx.text("", 14f, Palette.TEXT, Type.medium).apply { fontFeatureSettings = "tnum" }

    init {
        orientation = VERTICAL
        if (withLine) addView(ctx.line())
        val head = ctx.hbox().apply { setPadding(0, 14.dp, 0, 6.dp) }
        val col = ctx.vbox()
        col.addView(ctx.text(title, 14f, Palette.TEXT, Type.medium))
        if (desc != null) col.addView(ctx.text(desc, 12.5f, Palette.TEXT_2), lp(t = 3.dp))
        head.addView(col, lp(0, WRAP, 1f))
        head.addView(valueText, lp(WRAP, WRAP, l = 16.dp))
        addView(head, lp())
        addView(slider, lp(b = 8.dp))
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        slider.isEnabled = enabled
        alpha = if (enabled) 1f else 0.45f
    }
}

class PtButton(ctx: Context, label: String, kind: Kind = Kind.SECONDARY, onClick: (() -> Unit)? = null) :
    TextView(ctx) {

    enum class Kind { PRIMARY, SECONDARY, DANGER }

    init {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Type.medium
        gravity = Gravity.CENTER
        minHeight = 36.dp
        minimumHeight = 36.dp
        setPadding(16.dp, 0, 16.dp, 0)
        isClickable = true
        isFocusable = true
        val fill: Int
        val stroke: Int
        val fg: Int
        when (kind) {
            Kind.PRIMARY -> { fill = Palette.ACCENT; stroke = 0; fg = Palette.ON_ACCENT }
            Kind.SECONDARY -> { fill = Palette.SURFACE_2; stroke = Palette.LINE_STRONG; fg = Palette.TEXT }
            Kind.DANGER -> { fill = Palette.SURFACE_2; stroke = 0x66E0564F; fg = Palette.BAD }
        }
        val hover = mix(fill, Color.WHITE, if (kind == Kind.PRIMARY) 0.12f else 0.05f)
        val press = if (kind == Kind.PRIMARY) mix(fill, Color.BLACK, 0.12f) else mix(fill, Color.WHITE, 0.09f)
        background = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), box(Palette.SURFACE_2, Palette.LINE, 5.dpf))
            addState(intArrayOf(android.R.attr.state_pressed), box(press, stroke, 5.dpf))
            addState(intArrayOf(android.R.attr.state_hovered), box(hover, stroke, 5.dpf))
            addState(intArrayOf(), box(fill, stroke, 5.dpf))
        }
        setTextColor(
            ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(Palette.TEXT_3, fg),
            ),
        )
        if (onClick != null) setOnClickListener { onClick() }
    }
}

/** Small colored status dot. */
class Dot(ctx: Context) : View(ctx) {
    var color: Int = Palette.TEXT_3
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(8.dp, 8.dp)

    override fun onDraw(canvas: Canvas) {
        p.color = color
        canvas.drawCircle(width / 2f, height / 2f, width / 2f, p)
    }
}

/** Thin progress bar. */
class ProgressLine(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) {
            field = v.coerceIn(0f, 1f)
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 4.dp)

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        p.color = Palette.LINE_STRONG
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
        p.color = Palette.ACCENT
        canvas.drawRoundRect(0f, 0f, width * progress, height.toFloat(), r, r, p)
    }
}

/** Status line used in the status strip: caption, dot, value. */
class StatusCell(ctx: Context, caption: String) : LinearLayout(ctx) {
    private val dot = Dot(ctx)
    private val value = ctx.text("--", 14f, Palette.TEXT, Type.medium)

    init {
        orientation = VERTICAL
        addView(ctx.caption(caption))
        val row = ctx.hbox()
        row.addView(dot, lp(WRAP, WRAP, r = 8.dp))
        row.addView(value, lp(WRAP, WRAP))
        addView(row, lp(t = 8.dp))
    }

    fun set(text: String, color: Int) {
        value.text = text
        dot.color = color
    }
}

fun Context.field(hint: String, numeric: Boolean = false): EditText = EditText(this).apply {
    this.hint = hint
    setHintTextColor(Palette.TEXT_3)
    setTextColor(Palette.TEXT)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    typeface = Type.regular
    setSingleLine(true)
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), box(Palette.SURFACE_2, Palette.ACCENT_LINE, 5.dpf))
        addState(intArrayOf(), box(Palette.SURFACE_2, Palette.LINE_STRONG, 5.dpf))
    }
    setPadding(12.dp, 0, 12.dp, 0)
    minHeight = 36.dp
    if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
}

/** Inline code chip, for commands the user types on a PC. */
fun Context.code(s: String): TextView = text(s, 13f, Palette.TEXT, Type.mono).apply {
    background = box(Palette.BG, Palette.LINE, 4.dpf)
    setPadding(10.dp, 6.dp, 10.dp, 6.dp)
    setTextIsSelectable(true)
}

/** A one-line notice with an optional action, used for "bridge not connected" and similar. */
class Banner(ctx: Context, tone: Int, message: String, action: PtButton? = null) : LinearLayout(ctx) {
    val textView: TextView = ctx.text(message, 13f, Palette.TEXT)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = box(mix(Palette.SURFACE, tone, 0.08f), mix(Palette.LINE, tone, 0.45f))
        setPadding(16.dp, 12.dp, 12.dp, 12.dp)
        val bar = View(ctx).apply { background = box(tone, 0, 2.dpf) }
        addView(bar, lp(3.dp, 18.dp, r = 12.dp))
        addView(textView, lp(0, WRAP, 1f))
        if (action != null) addView(action, lp(WRAP, WRAP, l = 12.dp))
    }
}
