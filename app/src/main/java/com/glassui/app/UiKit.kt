package com.glassui.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Small glass UI kit shared by the settings screens. */
object Ui {
    fun section(ctx: Context, t: String) = ctx.text(13f, c(0x99FFFFFF), Fonts.semibold, t.uppercase()).apply {
        setPadding(ctx.dpi(14f), ctx.dpi(22f), 0, ctx.dpi(8f))
        letterSpacing = 0.04f
    }

    fun label(ctx: Context, t: String) = ctx.text(13f, c(0xB3FFFFFF), Fonts.semibold, t).apply {
        setPadding(0, ctx.dpi(12f), 0, ctx.dpi(6f))
    }

    fun card(ctx: Context, v: View): View {
        val f = FrameLayout(ctx)
        f.background = GlassDrawable(ctx.dp(26f), 0x33000000 or 0x1A202020, ctx.dp(1.1f), rimStrength = 0.8f)
        f.setPadding(ctx.dpi(16f), ctx.dpi(12f), ctx.dpi(16f), ctx.dpi(12f))
        f.addView(v, FrameLayout.LayoutParams(-1, -2))
        return f
    }

    fun toggle(ctx: Context, label: String, value: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.dpi(8f), 0, ctx.dpi(8f))
        }
        row.addView(ctx.text(15f, c(0xFFFFFFFF), Fonts.regular, label).apply { setLineSpacing(ctx.dp(1f), 1f) }, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(ctx)
        sw.isChecked = value
        sw.setOnCheckedChangeListener { _, b -> onChange(b) }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        return row
    }

    fun prefToggle(ctx: Context, label: String, key: String) = toggle(ctx, label, Prefs.on(ctx, key)) { Prefs.set(ctx, key, it) }

    fun button(ctx: Context, label: String, f: () -> Unit): TextView {
        val t = ctx.text(15.5f, c(0xFF0A84FF), Fonts.semibold, label)
        t.setPadding(0, ctx.dpi(12f), 0, ctx.dpi(12f))
        t.setOnClickListener { f() }
        return t
    }

    fun pill(ctx: Context, label: String, f: () -> Unit): TextView {
        val t = ctx.text(14.5f, c(0xFFFFFFFF), Fonts.semibold, label)
        t.gravity = Gravity.CENTER
        t.setPadding(ctx.dpi(16f), ctx.dpi(9f), ctx.dpi(16f), ctx.dpi(9f))
        t.background = GradientDrawable().apply { cornerRadius = ctx.dp(20f); setColor(c(0x33FFFFFF)) }
        t.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); f() }
        return t
    }
}

/** Horizontal row of selectable pills. */
@SuppressLint("ViewConstructor")
class ChipRow(
    ctx: Context,
    labels: List<String>,
    selected: Int,
    faces: List<Typeface?>? = null,
    private val onPick: (Int) -> Unit
) : HorizontalScrollView(ctx) {
    private val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ctx.dpi(2f), 0, ctx.dpi(2f)) }
    private val chips = ArrayList<TextView>()
    var selected = selected
        private set

    init {
        isHorizontalScrollBarEnabled = false
        addView(row)
        for ((i, l) in labels.withIndex()) {
            val t = ctx.text(14f, c(0xFFFFFFFF), faces?.getOrNull(i) ?: Fonts.medium, l)
            t.gravity = Gravity.CENTER
            t.setPadding(ctx.dpi(15f), ctx.dpi(9f), ctx.dpi(15f), ctx.dpi(9f))
            t.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                select(i); onPick(i)
            }
            chips.add(t)
            row.addView(t, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dpi(8f) })
        }
        select(selected)
    }

    fun add(v: View) = row.addView(v, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = context.dpi(8f) })

    fun select(i: Int) {
        selected = i
        for ((k, t) in chips.withIndex()) {
            t.background = GradientDrawable().apply {
                cornerRadius = context.dp(20f)
                if (k == i) {
                    setColor(c(0xF2FFFFFF)); t.setTextColor(c(0xFF000000))
                } else {
                    setColor(c(0x26FFFFFF)); t.setTextColor(c(0xFFFFFFFF))
                }
            }
            t.animate().scaleX(if (k == i) 1.04f else 1f).scaleY(if (k == i) 1.04f else 1f).setDuration(Motion.dur(context, 300)).setInterpolator(Motion.spring(context)).start()
        }
    }
}

/** Row of colour dots. */
@SuppressLint("ViewConstructor")
class ColorRow(ctx: Context, private val colors: List<Int>, selected: Int, private val onPick: (Int) -> Unit) : HorizontalScrollView(ctx) {
    private val dots = ArrayList<View>()

    init {
        isHorizontalScrollBarEnabled = false
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(ctx.dpi(2f), ctx.dpi(4f), 0, ctx.dpi(4f)) }
        addView(row)
        for ((i, col) in colors.withIndex()) {
            val d = View(ctx)
            d.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col or 0xFF000000.toInt()); setStroke(ctx.dpi(1f), c(0x55FFFFFF)) }
            d.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); mark(i); onPick(colors[i]) }
            dots.add(d)
            row.addView(d, LinearLayout.LayoutParams(ctx.dpi(34f), ctx.dpi(34f)).apply { rightMargin = ctx.dpi(10f) })
        }
        mark(selected)
    }

    fun mark(i: Int) {
        for ((k, d) in dots.withIndex()) {
            d.foreground = if (k == i) GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(context.dpi(3f), c(0xFFFFFFFF)) } else null
        }
    }
}

/** iOS style slider with a label and a value. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class GSlider(
    private val ctx: Context,
    private val title: String,
    private val min: Int,
    private val max: Int,
    value: Int,
    private val fmt: (Int) -> String = { "$it" },
    private val step: Int = 1,
    private val gradient: IntArray? = null,
    private val onChange: (Int) -> Unit
) : View(ctx) {
    var value = value.coerceIn(min, max)
        private set
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(0xE6FFFFFF); textSize = ctx.dp(14f); typeface = Fonts.medium }
    private val vp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(0x99FFFFFF); textSize = ctx.dp(13f); typeface = Fonts.regular; textAlign = Paint.Align.RIGHT }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(0xFFFFFFFF) }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(0xFFFFFFFF); setShadowLayer(ctx.dp(4f), 0f, ctx.dp(1f), 0x55000000) }
    private val r = RectF()
    private var grabbed = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.dpi(58f))
    }

    fun set(v: Int) {
        value = v.coerceIn(min, max); invalidate()
    }

    private fun f() = (value - min).toFloat() / (max - min).coerceAtLeast(1)

    override fun onDraw(canvas: Canvas) {
        val pad = dp(12f)
        canvas.drawText(title, 0f, dp(16f), tp)
        canvas.drawText(fmt(value), width.toFloat(), dp(16f), vp)
        val ty = dp(38f)
        val th = if (grabbed) dp(5f) else dp(3.5f)
        r.set(pad, ty - th, width - pad, ty + th)
        if (gradient != null) {
            track.shader = LinearGradient(r.left, 0f, r.right, 0f, gradient, null, Shader.TileMode.CLAMP)
            track.alpha = 255
        } else {
            track.shader = null; track.color = c(0x33FFFFFF)
        }
        canvas.drawRoundRect(r, th, th, track)
        val x = pad + (width - pad * 2) * f()
        if (gradient == null) {
            r.set(pad, ty - th, x, ty + th); canvas.drawRoundRect(r, th, th, fill)
        }
        canvas.drawCircle(x, ty, if (grabbed) dp(12f) else dp(10f), knob)
    }

    private var x0 = 0f
    private var y0 = 0f
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    /** Grabs only on a horizontal drag, so the sheet can still scroll over the sliders. */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; grabbed = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!grabbed) {
                    val dx = kotlin.math.abs(e.x - x0)
                    val dy = kotlin.math.abs(e.y - y0)
                    if (dx > slop && dx > dy) {
                        grabbed = true; parent?.requestDisallowInterceptTouchEvent(true); invalidate()
                    } else return true
                }
                setFrom(e.x)
            }
            MotionEvent.ACTION_UP -> {
                if (!grabbed && kotlin.math.abs(e.x - x0) < slop && kotlin.math.abs(e.y - y0) < slop) setFrom(e.x)
                grabbed = false; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                grabbed = false; invalidate()
            }
        }
        return true
    }

    private fun setFrom(x: Float) {
        val pad = dp(12f)
        val fr = ((x - pad) / (width - pad * 2)).coerceIn(0f, 1f)
        val v = (min + Math.round(fr * (max - min) / step) * step).coerceIn(min, max)
        if (v != value) {
            value = v
            if (step > 1 || (max - min) <= 20) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onChange(v)
        }
        invalidate()
    }
}

/** Hue / saturation / brightness / opacity editor for one ARGB colour. */
@SuppressLint("ViewConstructor")
class ColorEditor(ctx: Context, initial: Int, private val onChange: (Int) -> Unit) : LinearLayout(ctx) {
    private val hsv = FloatArray(3)
    private var alpha = Color.alpha(initial)
    private val hue: GSlider
    private val sat: GSlider
    private val bri: GSlider
    private val op: GSlider

    init {
        orientation = VERTICAL
        Color.colorToHSV(initial, hsv)
        val rainbow = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
        hue = GSlider(ctx, "Teinte", 0, 360, hsv[0].toInt(), { "$it°" }, gradient = rainbow) { hsv[0] = it.toFloat(); emit() }
        sat = GSlider(ctx, "Saturation", 0, 100, (hsv[1] * 100).toInt(), { "$it %" }) { hsv[1] = it / 100f; emit() }
        bri = GSlider(ctx, "Luminosité", 0, 100, (hsv[2] * 100).toInt(), { "$it %" }) { hsv[2] = it / 100f; emit() }
        op = GSlider(ctx, "Opacité", 5, 100, alpha * 100 / 255, { "$it %" }) { alpha = it * 255 / 100; emit() }
        addView(hue); addView(sat); addView(bri); addView(op)
    }

    fun setColor(col: Int) {
        Color.colorToHSV(col, hsv)
        hue.set(hsv[0].toInt()); sat.set((hsv[1] * 100).toInt()); bri.set((hsv[2] * 100).toInt())
    }

    val color: Int get() = (Color.HSVToColor(hsv) and 0x00FFFFFF) or (alpha shl 24)

    private fun emit() = onChange(color)
}
