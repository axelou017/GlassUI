package com.glassui.app

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.min

/**
 * Liquid-glass surface: translucent fill, top sheen and a light rim that is bright
 * on the top-left edge and fades toward the bottom-right, like iOS 26 materials.
 * Its outline is a rounded rect so window blur and view clipping follow the corners.
 */
class GlassDrawable(
    var radius: Float,
    fill: Int = 0x2EFFFFFF,
    private val rimWidth: Float = 2.5f,
    var circle: Boolean = false,
    var rimStrength: Float = 1f
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private var alphaMul = 255

    var fill: Int = fill
        set(v) {
            field = v; invalidateSelf()
        }

    private fun r(): Float = if (circle) min(rect.width(), rect.height()) / 2f else radius

    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        rect.inset(rimWidth / 2f, rimWidth / 2f)
        sheenPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.top + rect.height() * 0.55f,
            0x26FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        val a = rimStrength
        fun w(alpha: Float) = ((alpha * a).coerceIn(0f, 1f) * 255).toInt() shl 24 or 0xFFFFFF
        rimPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(w(0.85f), w(0.18f), w(0.06f), w(0.45f)),
            floatArrayOf(0f, 0.3f, 0.65f, 1f), Shader.TileMode.CLAMP
        )
        rimPaint.strokeWidth = rimWidth
    }

    override fun draw(canvas: Canvas) {
        val rr = r()
        fillPaint.color = fill
        fillPaint.alpha = (android.graphics.Color.alpha(fill) * alphaMul) / 255
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        sheenPaint.alpha = alphaMul
        canvas.drawRoundRect(rect, rr, rr, sheenPaint)
        rimPaint.alpha = alphaMul
        canvas.drawRoundRect(rect, rr, rr, rimPaint)
    }

    override fun getOutline(outline: Outline) {
        val b = bounds
        val rr = if (circle) min(b.width(), b.height()) / 2f else radius
        outline.setRoundRect(b, rr)
    }

    override fun setAlpha(alpha: Int) {
        alphaMul = alpha; invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * A small floating window whose background really blurs what is behind it
 * (Android 12+ cross-window blur), clipped to rounded glass corners.
 * If the system refuses the blurred window, it falls back to a plain overlay
 * with a darker glass so the feature keeps working.
 */
class GlassWindow(
    private val ctx: Context,
    radiusPx: Float,
    private val blurPx: Int,
    fill: Int = 0x33FFFFFF,
    private val touchable: Boolean = true,
    private val darkFallback: Int = c(0xE62C2C2E)
) {
    val dialog = Dialog(ctx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
    val content = FrameLayout(dialog.context)
    val bg = GlassDrawable(radiusPx, fill, ctx.dp(1.2f))
    var showing = false
        private set
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var fx = 0
    private var fy = 0
    private var fw = 1
    private var fh = 1
    private var fa = 1f
    private var fallback: FrameLayout? = null
    private var fallbackLp: WindowManager.LayoutParams? = null

    private fun flags(): Int {
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if (!touchable) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return f
    }

    init {
        dialog.setContentView(content)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        val w = dialog.window!!
        w.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        val blurOk = try { wm.isCrossWindowBlurEnabled } catch (e: Exception) { false }
        if (!blurOk) bg.fill = darkFallback
        w.setBackgroundDrawable(bg)
        w.setDimAmount(0f)
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.addFlags(flags())
        w.setWindowAnimations(0)
        w.setElevation(0f)
        if (blurPx > 0 && blurOk) w.setBackgroundBlurRadius(blurPx)
        val lp = w.attributes
        lp.gravity = Gravity.TOP or Gravity.START
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.setFitInsetsTypes(0)
        // overlay windows need the accessibility service's window token
        Hub.service?.overlayToken?.let { lp.token = it }
        w.attributes = lp
        w.decorView.setPadding(0, 0, 0, 0)
    }

    private fun push() {
        val fb = fallback
        if (fb != null) {
            val lp = fallbackLp ?: return
            lp.x = fx; lp.y = fy; lp.width = fw; lp.height = fh; lp.alpha = fa
            try { wm.updateViewLayout(fb, lp) } catch (_: Exception) {}
            return
        }
        val w = dialog.window ?: return
        val lp = w.attributes
        lp.x = fx; lp.y = fy; lp.width = fw; lp.height = fh; lp.alpha = fa
        w.attributes = lp
    }

    fun frame(x: Int, y: Int, width: Int, height: Int) {
        fx = x; fy = y; fw = width; fh = height; push()
    }

    fun move(x: Int, y: Int) {
        fx = x; fy = y; push()
    }

    fun alpha(a: Float) {
        fa = a.coerceIn(0f, 1f); push()
    }

    val y: Int get() = fy
    val x: Int get() = fx

    fun show() {
        try {
            dialog.show(); showing = true
            android.util.Log.d("GlassUI", "GlassWindow dialog shown")
            return
        } catch (e: Exception) {
            android.util.Log.w("GlassUI", "GlassWindow dialog failed: $e")
        }
        // fallback: plain overlay, no live blur
        try {
            (content.parent as? android.view.ViewGroup)?.removeView(content)
            val holder = FrameLayout(ctx)
            bg.fill = darkFallback
            holder.background = bg
            holder.clipToOutline = true
            holder.addView(content, FrameLayout.LayoutParams(-1, -1))
            val lp = overlayParams(fw, fh, flags() and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv())
            lp.x = fx; lp.y = fy; lp.alpha = fa
            val swm = Hub.service?.wm ?: wm
            swm.addView(holder, lp)
            fallback = holder; fallbackLp = lp; showing = true
            android.util.Log.d("GlassUI", "GlassWindow fallback shown")
        } catch (e: Exception) {
            android.util.Log.w("GlassUI", "GlassWindow fallback failed: $e")
        }
    }

    fun dismiss() {
        showing = false
        val fb = fallback
        if (fb != null) {
            try { (Hub.service?.wm ?: wm).removeView(fb) } catch (_: Exception) {}
            fallback = null
            return
        }
        try {
            dialog.dismiss()
        } catch (_: Exception) {
        }
    }
}

/**
 * Places a glass window for an appearance effect at progress [f] (0 hidden .. 1 shown).
 * The rest frame is (x, y, w, h); [slideX]/[slideY] say where it slides in from.
 * [inner] is the fixed-size centred content, scaled / blurred for some effects.
 */
fun GlassWindow.fxFrame(x: Int, y: Int, w: Int, h: Int, f: Float, fx: Int, slideX: Float, slideY: Float, inner: View?) {
    val a = clamp01(f)
    fun blur(r: Float) {
        inner ?: return
        if (r > 0.6f) inner.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.DECAL))
        else inner.setRenderEffect(null)
    }
    when (fx) {
        Motion.FX_ZOOM -> {
            val sc = 0.5f + 0.5f * f
            val ww = (w * sc).toInt().coerceAtLeast(1)
            val hh = (h * sc).toInt().coerceAtLeast(1)
            frame(x + (w - ww) / 2, y + (h - hh) / 2, ww, hh)
            inner?.let { it.scaleX = sc; it.scaleY = sc }
            alpha(clamp01(f * 2f)); blur(0f)
        }
        Motion.FX_LIQUID -> {
            val sy = 0.22f + 0.78f * f
            val sx = 0.55f + 0.45f * f + 0.07f * kotlin.math.sin((a * Math.PI).toFloat())
            val ww = (w * sx).toInt().coerceAtLeast(1)
            val hh = (h * sy).toInt().coerceAtLeast(1)
            val top = when {
                slideY < 0f -> y
                slideY > 0f -> y + h - hh
                else -> y + (h - hh) / 2
            }
            frame(x + (w - ww) / 2, top, ww, hh)
            inner?.let { it.scaleX = 1f; it.scaleY = 1f }
            alpha(clamp01(f * 3f)); blur(0f)
        }
        Motion.FX_FADE -> {
            frame(x, y, w, h); inner?.let { it.scaleX = 1f; it.scaleY = 1f }
            alpha(a); blur(0f)
        }
        Motion.FX_BLUR -> {
            frame((x + slideX * 0.12f * (1f - f)).toInt(), (y + slideY * 0.12f * (1f - f)).toInt(), w, h)
            inner?.let { it.scaleX = 1f; it.scaleY = 1f }
            alpha(a); blur((1f - a) * ctxDensity() * 22f)
        }
        else -> {
            frame((x + slideX * (1f - f)).toInt(), (y + slideY * (1f - f)).toInt(), w, h)
            inner?.let { it.scaleX = 1f; it.scaleY = 1f }
            alpha(1f); blur(0f)
        }
    }
}

private fun GlassWindow.ctxDensity(): Float = content.resources.displayMetrics.density
