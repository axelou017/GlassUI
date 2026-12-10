package com.glassui.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** Dock settings. */
object DockCfg {
    val ON = "d_on"
    val APPS = "d_apps"
    val ICON = "d_icon"
    val GAP = "d_gap"
    val PAD = "d_pad"
    val RADIUS = "d_radius"
    val COLOR = "d_color"
    val BLUR = "d_blur"
    val RIM = "d_rim"
    val BOTTOM = "d_bottom"
    val FULL = "d_full"
    val MAG = "d_mag"
    val LAUNCH = "d_launch"
    val APPEAR = "d_appear"
    val LABELS = "d_labels"
    val SHAPE = "d_shape"
    val FLOAT = "d_float"
    val HAPTIC = "d_haptic"
    val SPREAD = "d_spread"

    init {
        Prefs.register(
            mapOf(
                ON to false, ICON to 58, GAP to 16, PAD to 14, RADIUS to 34, COLOR to 0x26FFFFFF, BLUR to 34,
                RIM to true, BOTTOM to 14, FULL to false, MAG to 45, LAUNCH to 0, APPEAR to 2, LABELS to false,
                SHAPE to 0, FLOAT to false, HAPTIC to true, SPREAD to true
            )
        )
    }

    val launchAnims = listOf("Rebond", "Pulsation", "Gelée", "Tremblement", "Aucune")
    val shapes = listOf("Original", "Squircle", "Rond", "Carré arrondi")

    class Style(val name: String, val color: Int, val blur: Int, val rim: Boolean, val radius: Int)

    val styles = listOf(
        Style("Verre iOS 26", 0x26FFFFFF, 34, true, 34),
        Style("Verre sombre", 0x59101012, 40, true, 30),
        Style("Givré clair", 0x66FFFFFF, 50, false, 28),
        Style("Transparent", 0x00FFFFFF, 0, false, 34),
        Style("Noir OLED", 0xE6000000.toInt(), 0, false, 26)
    )

    fun apps(ctx: android.content.Context): List<ComponentName> {
        val l = Prefs.list(ctx, APPS).mapNotNull { ComponentName.unflattenFromString(it) }
        return l.ifEmpty { Apps.defaults(ctx, 4) }
    }
}

/**
 * A liquid-glass dock drawn over the One UI home screen (empty your Samsung dock).
 * Shown only while the launcher's home pages are on screen; swiping up on it still opens
 * the app drawer (the swipe is replayed underneath).
 */
interface DockHost {
    val dx: Int
    fun expand(on: Boolean)
    fun openDrawer(rawX: Float, rawY: Float)
    fun openShade()
}

class DockController(private val s: GlassService) : DockHost {
    private var bg: GlassWindow? = null
    private var fg: DockView? = null
    private var fgLp: WindowManager.LayoutParams? = null
    private var visible = false
    private var drawerOpen = false
    private var scheduled = false
    private val launchers: Set<String> by lazy {
        val pm = s.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        pm.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.filter { it != "com.android.settings" }.toSet()
    }

    // geometry
    override var dx = 0
    var dy = 0; var dw = 0; var dh = 0
    var head = 0

    private val evalR = Runnable { scheduled = false; guard("dock.evaluate") { evaluate() } }

    fun onEvent(e: AccessibilityEvent) {
        if (!Prefs.on(s, DockCfg.ON)) return
        val pkg = e.packageName?.toString()
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg != null && pkg in launchers) drawerOpen = false
            if (pkg != null && pkg != s.packageName && pkg !in launchers && pkg != "com.android.systemui") drawerOpen = false
            evaluateSoon(60)
        } else evaluateSoon()
    }

    fun evaluateSoon(ms: Long = 160) {
        if (scheduled) return
        scheduled = true
        mainHandler.postDelayed(evalR, ms)
    }

    fun rebuild() {
        hide(true)
        if (Prefs.on(s, DockCfg.ON)) evaluateSoon(50)
    }

    private fun evaluate() {
        if (!Prefs.on(s, DockCfg.ON) || !s.isScreenOn || s.isLocked || Screen.isLandscape(s)) {
            hide(); return
        }
        val ws = try {
            s.windows.sortedByDescending { it.layer }
        } catch (_: Exception) {
            return
        }
        val screenH = Screen.size(s).y
        var home = false
        for (w in ws) {
            when (w.type) {
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> continue
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> break
                AccessibilityWindowInfo.TYPE_SYSTEM -> {
                    val r = android.graphics.Rect(); w.getBoundsInScreen(r)
                    if (r.height() > screenH * 0.4f) break else continue
                }
                AccessibilityWindowInfo.TYPE_APPLICATION -> {
                    val root = w.root ?: break
                    val pkg = root.packageName?.toString()
                    if (pkg != null && pkg in launchers) {
                        home = true
                        try {
                            val hs = root.findAccessibilityNodeInfosByViewId("$pkg:id/hotseat")
                            if (hs.isNotEmpty()) home = hs.any { it.isVisibleToUser }
                        } catch (_: Exception) {
                        }
                    }
                    break
                }
                else -> continue
            }
        }
        if (home && !drawerOpen) show() else hide()
    }

    private fun geometry() {
        val size = Screen.size(s)
        val n = DockCfg.apps(s).size.coerceAtLeast(1)
        val icon = s.dpi(Prefs.int(s, DockCfg.ICON).toFloat())
        val gap = s.dpi(Prefs.int(s, DockCfg.GAP).toFloat())
        val pad = s.dpi(Prefs.int(s, DockCfg.PAD).toFloat())
        val labels = if (Prefs.on(s, DockCfg.LABELS)) s.dpi(16f) else 0
        dh = icon + pad * 2 + labels
        val margin = s.dpi(10f)
        dw = if (Prefs.on(s, DockCfg.FULL)) size.x - margin * 2 else (n * icon + (n - 1) * gap + pad * 2).coerceAtMost(size.x - margin * 2)
        dx = (size.x - dw) / 2
        val navH = s.resources.getIdentifier("navigation_bar_height", "dimen", "android").let { if (it > 0) s.resources.getDimensionPixelSize(it) else 0 }
        dy = size.y - navH - dh - s.dpi(Prefs.int(s, DockCfg.BOTTOM).toFloat())
        head = (icon * (Prefs.int(s, DockCfg.MAG) / 100f) * 1.1f).toInt() + icon / 2
    }

    fun show() {
        if (visible) return
        visible = true
        geometry()
        val radius = s.dp(Prefs.int(s, DockCfg.RADIUS).toFloat()).coerceAtMost(dh / 2f)
        val gw = GlassWindow(s, radius, s.dpi(Prefs.int(s, DockCfg.BLUR).toFloat()), Prefs.int(s, DockCfg.COLOR), touchable = false,
            darkFallback = (Prefs.int(s, DockCfg.COLOR) and 0x00FFFFFF) or 0xB0000000.toInt())
        gw.bg.rimStrength = if (Prefs.on(s, DockCfg.RIM)) 0.9f else 0f
        val fx = Prefs.int(s, DockCfg.APPEAR)
        val slideY = (dh + s.dpi(40f)).toFloat()
        gw.fxFrame(dx, dy, dw, dh, 0f, fx, 0f, slideY, null)
        gw.show()
        bg = gw

        val v = DockView(s, this, preview = false)
        val lp = overlayParams(dw, dh)
        lp.x = dx; lp.y = dy
        try {
            s.wm.addView(v, lp); fg = v; fgLp = lp
        } catch (_: Exception) {
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.dur(s, 620); interpolator = Motion.spring(s)
            addUpdateListener {
                val f = it.animatedValue as Float
                if (bg === gw) gw.fxFrame(dx, dy, dw, dh, f, fx, 0f, slideY, null)
                v.appear = f; v.invalidate()
            }
            start()
        }
    }

    fun hide(immediate: Boolean = false) {
        if (!visible) return
        visible = false
        val gw = bg
        val v = fg
        bg = null; fg = null; fgLp = null
        fun remove() {
            gw?.dismiss()
            v?.let { try { s.wm.removeView(it) } catch (_: Exception) {} }
        }
        if (immediate || gw == null) {
            remove(); return
        }
        val fx = Prefs.int(s, DockCfg.APPEAR)
        val slideY = (dh + s.dpi(40f)).toFloat()
        val x = dx; val y = dy; val w = dw; val h = dh
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = Motion.dur(s, 240); interpolator = Motion.exit(s)
            addUpdateListener {
                val f = it.animatedValue as Float
                gw.fxFrame(x, y, w, h, f, fx, 0f, slideY, null)
                v?.appear = f; v?.invalidate()
            }
            doOnEnd { remove() }
            start()
        }
    }

    /** Grows the touch window upward while a finger is down so magnified icons are not clipped. */
    override fun expand(on: Boolean) {
        val v = fg ?: return
        val lp = fgLp ?: return
        val top = if (on) head else 0
        if (v.top0 == top) return
        v.top0 = top
        lp.y = dy - top; lp.height = dh + top
        try { s.wm.updateViewLayout(v, lp) } catch (_: Exception) {}
        v.invalidate()
    }

    override fun openDrawer(rawX: Float, rawY: Float) {
        drawerOpen = true
        hide(true)
        s.swipe(rawX, rawY, rawY - Screen.size(s).y * 0.45f)
    }

    override fun openShade() {
        s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
    }
}

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class DockView(private val s: android.content.Context, private val ctrl: DockHost, private val preview: Boolean) : View(s) {
    private val apps = DockCfg.apps(s)
    private val n = apps.size
    private val icon = s.dp(Prefs.int(s, DockCfg.ICON).toFloat())
    private val pad = s.dp(Prefs.int(s, DockCfg.PAD).toFloat())
    private val magAmt = Prefs.int(s, DockCfg.MAG) / 100f
    private val spread = Prefs.on(s, DockCfg.SPREAD)
    private val labels = Prefs.on(s, DockCfg.LABELS)
    private val float = Prefs.on(s, DockCfg.FLOAT)
    private val haptic = Prefs.on(s, DockCfg.HAPTIC)
    private val launchAnim = Prefs.int(s, DockCfg.LAUNCH)
    private val shape = Prefs.int(s, DockCfg.SHAPE)
    private val bitmaps = apps.map { cn -> Apps.icon(s, cn)?.let { drawableToBitmap(it, icon.toInt().coerceAtLeast(8) * 2) } }
    private val names = apps.map { Apps.label(s, it) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textSize = s.dp(11f); textAlign = Paint.Align.CENTER; typeface = Fonts.medium
        setShadowLayer(s.dp(3f), 0f, s.dp(1f), 0x80000000.toInt())
    }
    private val clip = Path()
    private val rect = RectF()
    private val m = Matrix()

    var appear = 0f
    var top0 = 0

    private var fingerX = -1f
    private var mag = 0f
    private var magAnim: ValueAnimator? = null
    private var hot = -1
    private var launching = -1
    private var launchT = 0f
    private val t0 = SystemClock.uptimeMillis()

    private fun baseX(i: Int): Float {
        val w = width.toFloat()
        if (n <= 1) return w / 2
        val inner = w - pad * 2 - icon
        return pad + icon / 2 + inner * i / (n - 1)
    }

    private fun scaleAt(i: Int): Float {
        if (mag <= 0f || fingerX < 0) return 1f
        val unit = icon * 1.15f
        val d = (fingerX - baseX(i)) / unit
        return 1f + magAmt * mag * exp(-d * d / 1.6f)
    }

    override fun onDraw(c: Canvas) = guard("Dock.draw") { drawSafe(c) }
    private fun drawSafe(c: Canvas) {
        val cy0 = top0 + pad + icon / 2
        val scales = FloatArray(n) { scaleAt(it) }
        // spread: neighbours move away from the finger so big icons do not overlap
        val shift = FloatArray(n)
        if (spread && mag > 0f && fingerX >= 0) {
            for (i in 0 until n) {
                val grow = (scales[i] - 1f) * icon / 2
                for (j in 0 until n) if (j != i) shift[j] += if (j > i) grow * 0.5f else -grow * 0.5f
            }
        }
        val now = SystemClock.uptimeMillis()
        for (i in 0 until n) {
            val b = bitmaps[i] ?: continue
            // per-icon cascade on appear
            val d = i * 0.07f
            val local = if (appear >= 1f) appear else ((appear - d) / (1f - d)).coerceAtLeast(0f)
            if (local <= 0f) continue
            var sc = scales[i] * (0.6f + 0.4f * local.coerceAtMost(1.2f))
            var sx = 1f
            var sy = 1f
            var rot = 0f
            var lift = (scales[i] - 1f) * icon * 0.25f
            if (float && mag == 0f) lift += s.dp(1.6f) * sin((now - t0) / 520f + i * 0.9f).toFloat()
            if (i == launching) {
                val t = launchT
                when (launchAnim) {
                    0 -> lift += abs(sin(t * Math.PI * 2).toFloat()) * (1f - t) * icon * 0.55f
                    1 -> sc *= 1f + 0.18f * sin(t * Math.PI * 3).toFloat() * (1f - t)
                    2 -> {
                        val k = sin(t * Math.PI * 4).toFloat() * (1f - t) * 0.22f
                        sx = 1f + k; sy = 1f - k
                    }
                    3 -> rot = 14f * sin(t * Math.PI * 6).toFloat() * (1f - t)
                }
            }
            val cx = baseX(i) + shift[i]
            val cy = cy0 - lift + (1f - local.coerceAtMost(1f)) * icon * 0.6f
            val half = icon / 2 * sc
            c.save()
            c.translate(cx, cy + icon / 2 - half) // scale from the bottom edge
            c.rotate(rot)
            c.scale(sx, sy)
            paint.alpha = (clamp01(local * 1.6f) * 255).toInt()
            rect.set(-half, -half, half, half)
            drawIcon(c, b, rect)
            c.restore()
            if (labels) {
                label.alpha = (clamp01(local) * 230).toInt()
                c.drawText(names[i].take(10), cx, top0 + pad + icon + s.dp(13f), label)
            }
        }
        if (float || launching >= 0) postInvalidateOnAnimation()
    }

    private fun drawIcon(c: Canvas, b: Bitmap, r: RectF) {
        if (shape == 0) {
            c.drawBitmap(b, null, r, paint); return
        }
        clip.reset()
        when (shape) {
            1 -> squircle(clip, r)
            2 -> clip.addOval(r, Path.Direction.CW)
            else -> clip.addRoundRect(r, r.width() * 0.22f, r.width() * 0.22f, Path.Direction.CW)
        }
        val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        m.reset(); m.setRectToRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), r, Matrix.ScaleToFit.FILL)
        sh.setLocalMatrix(m)
        paint.shader = sh
        c.drawPath(clip, paint)
        paint.shader = null
    }

    private fun squircle(p: Path, r: RectF) {
        val cx = r.centerX(); val cy = r.centerY(); val a = r.width() / 2
        val steps = 48
        for (k in 0..steps) {
            val t = k * 2 * Math.PI / steps
            val ct = Math.cos(t); val st = Math.sin(t)
            val x = cx + a * Math.signum(ct) * Math.pow(abs(ct), 0.5)
            val y = cy + a * Math.signum(st) * Math.pow(abs(st), 0.5)
            if (k == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
        }
        p.close()
    }

    private fun animateMag(to: Float) {
        magAnim?.cancel()
        val from = mag
        magAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.dur(s, if (to > 0) 180 else 380)
            interpolator = if (to > 0) android.view.animation.DecelerateInterpolator() else Motion.spring(s)
            addUpdateListener { mag = lerp(from, to, it.animatedValue as Float); invalidate() }
            doOnEnd { if (to == 0f && launching < 0) ctrl.expand(false) }
            start()
        }
    }

    private fun nearest(x: Float): Int {
        var best = -1
        var bd = Float.MAX_VALUE
        for (i in 0 until n) {
            val d = abs(x - baseX(i))
            if (d < bd) { bd = d; best = i }
        }
        return if (bd < icon * 0.9f) best else -1
    }

    private var x0 = 0f
    private var y0 = 0f
    private var gesture = 0 // 0 none, 1 magnify, 2 consumed
    private val longR = Runnable {
        val i = hot
        if (i >= 0 && gesture != 2) {
            gesture = 2
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            animateMag(0f)
            if (!preview) startSafe(s, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + apps[i].packageName)))
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean = guard("Dock.touch", true) { touchSafe(e) }
    private fun touchSafe(e: MotionEvent): Boolean {
        val slop = s.dp(10f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX; y0 = e.rawY; gesture = 0
                ctrl.expand(true)
                fingerX = e.rawX - ctrl.dx
                hot = nearest(fingerX)
                animateMag(1f)
                postDelayed(longR, 550)
            }
            MotionEvent.ACTION_MOVE -> {
                if (gesture == 2) return true
                val ddx = e.rawX - x0
                val ddy = e.rawY - y0
                if (gesture == 0 && abs(ddy) > slop * 2 && abs(ddy) > abs(ddx) * 1.3f) {
                    gesture = 2; removeCallbacks(longR)
                    if (ddy < 0) ctrl.openDrawer(e.rawX, e.rawY) else {
                        animateMag(0f); ctrl.openShade()
                    }
                    return true
                }
                if (abs(ddx) > slop) {
                    gesture = 1; removeCallbacks(longR)
                }
                fingerX = e.rawX - ctrl.dx
                val h = nearest(fingerX)
                if (h != hot && h >= 0 && haptic) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                hot = h
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longR)
                if (gesture != 2) {
                    val i = nearest(e.rawX - ctrl.dx)
                    if (i >= 0) launch(i)
                }
                animateMag(0f)
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longR); animateMag(0f)
            }
        }
        return true
    }

    private fun launch(i: Int) {
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        launching = i
        launchT = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (launchAnim == 4) 1 else 900
            addUpdateListener { launchT = it.animatedValue as Float; invalidate() }
            doOnEnd { launching = -1; ctrl.expand(false); invalidate() }
            start()
        }
        val delay = if (launchAnim == 4) 0L else 160L
        if (!preview) postDelayed({ Apps.launch(s, apps[i], this) }, delay)
    }
}
