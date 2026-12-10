package com.glassui.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioManager
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// =====================================================================================  BANNERS

class BannerController(private val s: GlassService) {
    private var win: GlassWindow? = null
    private var current: BannerData? = null
    private val hideRunnable = Runnable { hide() }
    private var restY = 0
    private var bannerH = 0

    private var showAnim: ValueAnimator? = null
    private var bx = 0
    private var bw = 0

    @SuppressLint("ClickableViewAccessibility")
    fun show(d: BannerData) {
        mainHandler.removeCallbacks(hideRunnable)
        showAnim?.cancel()
        win?.dismiss()
        current = d
        val size = Screen.size(s)
        val margin = s.dpi(8f)
        val width = (size.x - margin * 2).coerceAtMost(s.dpi(560f))
        val w = GlassWindow(s, s.dp(26f), s.dpi(36f), 0x3DFFFFFF, darkFallback = c(0xF0262628))
        val v = bannerView(d)
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        bannerH = v.measuredHeight
        w.content.addView(v, FrameLayout.LayoutParams(width, bannerH, Gravity.CENTER))
        restY = Screen.statusBar(s) + s.dpi(4f)
        val x = (size.x - width) / 2
        bx = x; bw = width
        val fx = Motion.fx(s)
        val slide = -(bannerH + restY + s.dpi(20f)).toFloat()
        w.fxFrame(x, restY, width, bannerH, 0f, fx, 0f, slide, v)
        w.show()
        win = w

        // appear with the selected preset (spring) and effect
        showAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.dur(s, 640)
            interpolator = Motion.spring(s)
            addUpdateListener { w.fxFrame(x, restY, width, bannerH, it.animatedValue as Float, fx, 0f, slide, v) }
            start()
        }

        var y0 = 0f
        var dy = 0f
        var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    showAnim?.cancel(); w.fxFrame(x, restY, width, bannerH, 1f, fx, 0f, slide, v)
                    y0 = e.rawY; moved = false; mainHandler.removeCallbacks(hideRunnable)
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    dy = e.rawY - y0
                    if (abs(dy) > s.dp(6f)) moved = true
                    w.move(x, restY + if (dy < 0) dy.toInt() else (dy * 0.25f).toInt())
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(Motion.dur(s, 300)).setInterpolator(Motion.spring(s)).start()
                    if (moved && dy < -s.dp(24f)) hide(slideUp = true)
                    else if (!moved && e.actionMasked == MotionEvent.ACTION_UP) {
                        hide(fast = true)
                        when {
                            d.action != null -> d.action.invoke()
                            d.sbn != null -> Hub.open(s, d.sbn)
                            else -> Hub.service?.panels?.open(PanelController.Kind.NC)
                        }
                    } else {
                        val from = w.y
                        ValueAnimator.ofFloat(0f, 1f).apply {
                            duration = Motion.dur(s, 420); interpolator = Motion.spring(s)
                            addUpdateListener { w.move(x, lerp(from.toFloat(), restY.toFloat(), it.animatedValue as Float).toInt()) }
                            start()
                        }
                        mainHandler.postDelayed(hideRunnable, 3500)
                    }
                }
                MotionEvent.ACTION_OUTSIDE -> {}
            }
            true
        }
        mainHandler.postDelayed(hideRunnable, 4800)
        v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    fun hide(fast: Boolean = false, slideUp: Boolean = false) {
        mainHandler.removeCallbacks(hideRunnable)
        showAnim?.cancel()
        val w = win ?: return
        win = null
        val v = w.content.getChildAt(0)
        val fx = if (slideUp) Motion.FX_SLIDE else Motion.fx(s)
        val startY = w.y
        val x = bx
        val width = bw
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = Motion.dur(s, if (fast) 170 else 320)
            interpolator = Motion.exit(s)
            addUpdateListener {
                val f = it.animatedValue as Float
                if (fx == Motion.FX_SLIDE) w.move(x, lerp((-bannerH - s.dpi(30f)).toFloat(), startY.toFloat(), f).toInt())
                else w.fxFrame(x, restY, width, bannerH, f, fx, 0f, -(bannerH + restY).toFloat(), v)
            }
            doOnEnd { w.dismiss() }
            start()
        }
    }

    private fun bannerView(d: BannerData): View {
        val root = LinearLayout(s).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(s.dpi(14f), s.dpi(12f), s.dpi(14f), s.dpi(12f))
        }
        val icon = ImageView(s).apply {
            setImageDrawable(d.icon)
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = roundOutline(s.dp(9f)); clipToOutline = true
        }
        root.addView(icon, LinearLayout.LayoutParams(s.dpi(38f), s.dpi(38f)).apply { rightMargin = s.dpi(12f) })
        val col = LinearLayout(s).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(s).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(s.text(15f, c(0xFFFFFFFF), Fonts.semibold, d.title.ifBlank { d.app }).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(s.dp(6f), 0f, 0f, 0x33000000)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(s.text(12f, c(0xB3FFFFFF), Fonts.regular, "maintenant").apply { setPadding(s.dpi(8f), 0, 0, 0) })
        col.addView(head)
        if (d.text.isNotBlank()) col.addView(s.text(14.5f, c(0xF2FFFFFF), Fonts.regular, d.text).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(s.dp(6f), 0f, 0f, 0x33000000)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = s.dpi(2f) })
        root.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        d.large?.let {
            val iv = ImageView(s).apply {
                setImageBitmap(it); scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = roundOutline(s.dp(8f)); clipToOutline = true
            }
            root.addView(iv, LinearLayout.LayoutParams(s.dpi(38f), s.dpi(38f)).apply { leftMargin = s.dpi(10f) })
        }
        return root
    }
}

fun ValueAnimator.doOnEnd(f: () -> Unit) {
    addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) = f()
    })
}

// =====================================================================================  VOLUME

/** Replaces the One UI volume popup with a slim liquid-glass slider next to the buttons. */
class VolumeHud(private val s: GlassService) {
    private val audio = s.getSystemService(AudioManager::class.java)
    private var win: GlassWindow? = null
    private var view: VolumeView? = null
    private val hideR = Runnable { hide() }
    private var lastStream = AudioManager.STREAM_MUSIC
    private var lastKeyAt = 0L
    private var lastDragAt = 0L

    /** Fallback when One UI does not route the volume keys to us: follow the volume itself. */
    fun onVolumeChanged() {
        val now = System.currentTimeMillis()
        if (now - lastKeyAt < 600 || now - lastDragAt < 600) {
            view?.setLevel(level()); return
        }
        lastStream = AudioManager.STREAM_MUSIC
        show()
    }

    fun handleKey(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_VOLUME_UP && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (!s.isScreenOn) return false
        if (audio.mode != AudioManager.MODE_NORMAL) return false // calls keep the system UI
        lastKeyAt = System.currentTimeMillis()
        if (e.action == KeyEvent.ACTION_DOWN) {
            val stream = AudioManager.STREAM_MUSIC
            lastStream = stream
            val dir = if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            try {
                audio.adjustStreamVolume(stream, dir, 0)
            } catch (_: Exception) {
            }
            show()
        }
        return true
    }

    private fun level(): Float {
        val max = audio.getStreamMaxVolume(lastStream).coerceAtLeast(1)
        return audio.getStreamVolume(lastStream) / max.toFloat()
    }

    fun show() {
        val size = Screen.size(s)
        val w = s.dpi(54f)
        val h = s.dpi(178f)
        if (win == null) {
            val gw = GlassWindow(s, w / 2f, s.dpi(30f), 0x30FFFFFF, darkFallback = c(0xE62C2C2E))
            val v = VolumeView(s) { lv ->
                val max = audio.getStreamMaxVolume(lastStream)
                try {
                    lastDragAt = System.currentTimeMillis()
                    audio.setStreamVolume(lastStream, (lv * max + 0.5f).toInt(), 0)
                } catch (_: Exception) {
                }
                mainHandler.removeCallbacks(hideR); mainHandler.postDelayed(hideR, 1800)
            }
            gw.content.addView(v, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
            val x = size.x - w - s.dpi(10f)
            val y = (size.y * 0.22f).toInt()
            val fx = Motion.fx(s)
            val slideX = (w + s.dpi(14f)).toFloat()
            gw.fxFrame(x, y, w, h, 0f, fx, slideX, 0f, v)
            gw.show()
            win = gw; view = v
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Motion.dur(s, 520); interpolator = Motion.spring(s)
                addUpdateListener { gw.fxFrame(x, y, w, h, it.animatedValue as Float, fx, slideX, 0f, v) }
                start()
            }
            hudX = x; hudY = y; hudW = w; hudH = h
        }
        view?.setLevel(level())
        mainHandler.removeCallbacks(hideR)
        mainHandler.postDelayed(hideR, 1800)
    }

    private var hudX = 0
    private var hudY = 0
    private var hudW = 1
    private var hudH = 1

    fun hide() {
        mainHandler.removeCallbacks(hideR)
        val gw = win ?: return
        val v = view
        win = null; view = null
        val fx = Motion.fx(s)
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = Motion.dur(s, 260); interpolator = Motion.exit(s)
            addUpdateListener { gw.fxFrame(hudX, hudY, hudW, hudH, it.animatedValue as Float, fx, (hudW + s.dpi(14f)).toFloat(), 0f, v) }
            doOnEnd { gw.dismiss() }
            start()
        }
    }
}

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class VolumeView(ctx: Context, private val onChange: (Float) -> Unit) : View(ctx) {
    private var level = 0.5f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2FFFFFF.toInt() }
    private val clip = Path()
    private val rect = RectF()
    private var startL = 0f
    private var y0 = 0f

    fun setLevel(l: Float) {
        level = clamp01(l); invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = width / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        clip.reset(); clip.addRoundRect(rect, r, r, Path.Direction.CW)
        canvas.save(); canvas.clipPath(clip)
        canvas.drawRect(0f, height * (1 - level), width.toFloat(), height.toFloat(), fill)
        canvas.restore()
        val iy = height - width * 0.55f
        val covered = height * (1 - level) < iy - width * 0.2f
        Icons.draw(canvas, if (level < 0.01f) Ico.SPEAKER_OFF else Ico.SPEAKER, width / 2f, iy, width * 0.42f,
            if (covered) 0xFF3A3A3C.toInt() else 0xFFFFFFFF.toInt(), level)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startL = level; y0 = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                val l = clamp01(startL + (y0 - e.y) / height)
                if (l != level) {
                    level = l; onChange(l); invalidate()
                }
            }
        }
        return true
    }
}

// =====================================================================================  LOCK CLOCK

/**
 * Optional: a liquid-glass clock drawn on top of the One UI lock screen (useful when the
 * live wallpaper is only applied to the home screen). Touches pass straight through.
 */
class LockClockOverlay(private val s: GlassService) {
    private var view: LockTextView? = null
    private var foregroundOk = true

    fun onForeground(pkg: String) {
        foregroundOk = pkg == "com.android.systemui" || pkg.contains("launcher") || pkg.contains("lockscreen")
        update()
    }

    fun invalidate() {
        view?.invalidate()
    }

    fun update() {
        val want = s.isScreenOn && s.isLocked && foregroundOk
        if (want && view == null) {
            val size = Screen.size(s)
            val v = LockTextView(s)
            val lp = overlayParams(size.x, size.y, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            try {
                s.wm.addView(v, lp); view = v
                v.alpha = 0f; v.animate().alpha(1f).setDuration(Motion.dur(s, 350)).start()
            } catch (_: Exception) {
            }
        } else if (!want && view != null) hide()
        if (!s.isLocked) foregroundOk = true
    }

    fun hide() {
        val v = view ?: return
        view = null
        try {
            s.wm.removeView(v)
        } catch (_: Exception) {
        }
    }
}

/** Every custom lock-screen text drawn over the One UI lock screen (touches pass through). */
class LockTextView(ctx: Context) : View(ctx) {
    private val painter = LockPainter(ctx)
    private val r = RectF()
    private val tick = object : Runnable {
        override fun run() {
            invalidate(); postDelayed(this, 1000L * (60 - (System.currentTimeMillis() / 1000) % 60))
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick); super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        for (id in LockConfig.ids) {
            val el = LockConfig.el(context, id)
            if (!el.visible) continue
            val text = LockConfig.textFor(context, id)
            val look = if (id == LockConfig.CLOCK) when (el.look) {
                2 -> 0
                3 -> 4
                else -> 1
            } else el.look
            painter.draw(canvas, el, text, look, painter.sizeFor(el, text, w, h), w, h, 1f, 0f, r)
        }
    }
}

@Suppress("unused")
private fun keepAbs() = abs(0)
