package com.glassui.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.MotionEvent
import android.widget.FrameLayout
import com.glassui.app.wallpaper.DepthRenderer
import com.glassui.app.wallpaper.WallCfg

/** Live, tiltable phone-shaped preview of the depth wallpaper. Tap it to play the unlock animation. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class DepthPreview(ctx: Context) : android.view.View(ctx), SensorEventListener {
    val renderer = DepthRenderer(ctx)
    private val sm = ctx.getSystemService(SensorManager::class.java)
    private var anim: ValueAnimator? = null
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val clip = android.graphics.Path()
    private val pref = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> invalidate() }
    var onState: ((Boolean) -> Unit)? = null

    init {
        renderer.lock = 1f
        setOnClickListener { toggle() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = Screen.size(context)
        val h = dpi(430f)
        val w = (h * size.x / size.y.toFloat()).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(w), h)
    }

    fun toggle() {
        anim?.cancel()
        val toHome = renderer.lock > 0.5f
        val from = renderer.lock
        onState?.invoke(!toHome)
        val style = Prefs.int(context, WallCfg.ANIM)
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Prefs.int(context, WallCfg.ANIM_MS).toLong().coerceIn(250, 2000)
            interpolator = when (style) {
                1 -> SpringInterpolator(0.45f)
                2, 3 -> android.view.animation.PathInterpolator(0.3f, 0f, 0.2f, 1f)
                4 -> android.view.animation.LinearInterpolator()
                else -> SpringInterpolator(0.82f)
            }
            if (style == 4) duration = 1
            addUpdateListener {
                val t = it.animatedValue as Float
                renderer.lock = if (toHome) from * (1f - t) else from + (1f - from) * t
                renderer.unlockT = if (toHome) t else 1f
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Prefs.sp(context).registerOnSharedPreferenceChangeListener(pref)
        sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    override fun onDetachedFromWindow() {
        Prefs.sp(context).unregisterOnSharedPreferenceChangeListener(pref)
        sm.unregisterListener(this)
        super.onDetachedFromWindow()
    }

    private val rot = FloatArray(9)
    private val ori = FloatArray(3)
    private var bx = Float.NaN
    private var by = 0f

    override fun onSensorChanged(e: SensorEvent) = guard("Previews.sensor") { sensorSafe(e) }
    private fun sensorSafe(e: SensorEvent) {
        if (!Prefs.on(context, WallCfg.TILT)) {
            renderer.tiltX = 0f; renderer.tiltY = 0f; return
        }
        SensorManager.getRotationMatrixFromVector(rot, e.values)
        SensorManager.getOrientation(rot, ori)
        if (bx.isNaN()) { bx = ori[2]; by = ori[1] }
        bx += (ori[2] - bx) * 0.012f; by += (ori[1] - by) * 0.012f
        val tx = ((ori[2] - bx) / 0.35f).coerceIn(-1f, 1f)
        val ty = ((ori[1] - by) / 0.35f).coerceIn(-1f, 1f)
        val nx = renderer.tiltX + (-tx - renderer.tiltX) * 0.2f
        val ny = renderer.tiltY + (ty - renderer.tiltY) * 0.2f
        if (kotlin.math.abs(nx - renderer.tiltX) + kotlin.math.abs(ny - renderer.tiltY) < 0.004f) return
        renderer.tiltX = nx; renderer.tiltY = ny
        invalidate()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDraw(c: Canvas) = guard("Previews.draw") { drawSafe(c) }
    private fun drawSafe(c: Canvas) {
        val size = Screen.size(context)
        val h = height.toFloat()
        val w = h * size.x / size.y
        val left = (width - w) / 2
        val r = dp(26f)
        clip.reset(); clip.addRoundRect(left, 0f, left + w, h, r, r, android.graphics.Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        c.translate(left, 0f)
        // render at full screen size, scaled down, so text sizes match the phone
        val k = w / size.x
        c.scale(k, k)
        renderer.draw(c, size.x, size.y)
        c.restore()
        frame.strokeWidth = dp(3f); frame.color = T.divider
        c.drawRoundRect(left, 0f, left + w, h, r, r, frame)
    }
}

/** Interactive preview of the dock, over a soft gradient. */
@SuppressLint("ViewConstructor")
class DockPreview(ctx: Context) : FrameLayout(ctx), DockHost {
    private val loc = IntArray(2)
    override val dx: Int get() { dockView?.getLocationOnScreen(loc); return loc[0] }
    private var dockView: DockView? = null
    private val bgPaint = Paint()

    init {
        setWillNotDraw(false)
        rebuild()
    }

    fun rebuild() {
        removeAllViews()
        val icon = dp(Prefs.int(context, DockCfg.ICON).toFloat())
        val pad = dp(Prefs.int(context, DockCfg.PAD).toFloat())
        val labels = if (Prefs.on(context, DockCfg.LABELS)) dp(16f) else 0f
        val dh = (icon + pad * 2 + labels).toInt()
        val head = (icon * (Prefs.int(context, DockCfg.MAG) / 100f) * 1.1f + icon / 2).toInt()
        val n = DockCfg.apps(context).size.coerceAtLeast(1)
        val gap = dp(Prefs.int(context, DockCfg.GAP).toFloat())
        val full = Prefs.on(context, DockCfg.FULL)
        val maxW = resources.displayMetrics.widthPixels - dpi(72f)
        val dw = if (full) maxW else (n * icon + (n - 1) * gap + pad * 2).toInt().coerceAtMost(maxW)
        val bg = android.view.View(context).apply {
            background = GlassDrawable(dp(Prefs.int(context, DockCfg.RADIUS).toFloat()).coerceAtMost(dh / 2f), Prefs.int(context, DockCfg.COLOR), dp(1.2f),
                rimStrength = if (Prefs.on(context, DockCfg.RIM)) 0.9f else 0f)
        }
        addView(bg, LayoutParams(dw, dh, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dpi(18f) })
        val v = DockView(context, this, preview = true)
        v.top0 = head; v.appear = 1f
        dockView = v
        addView(v, LayoutParams(dw, dh + head, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dpi(18f) })
        layoutParams = (layoutParams ?: android.widget.LinearLayout.LayoutParams(-1, -2)).apply { height = dh + head + dpi(40f) }
        requestLayout()
    }

    override fun onDraw(c: Canvas) = guard("Previews.draw") { drawSafe(c) }
    private fun drawSafe(c: Canvas) {
        bgPaint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), intArrayOf(0xFF3B1D6E.toInt(), 0xFF0E5E6F.toInt(), 0xFFFF6FB5.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
    }

    override fun expand(on: Boolean) {}
    override fun openDrawer(rawX: Float, rawY: Float) {}
    override fun openShade() {}
    @Suppress("unused") private fun keep(e: MotionEvent) = e
}
