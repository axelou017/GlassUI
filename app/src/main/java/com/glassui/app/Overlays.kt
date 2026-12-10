package com.glassui.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.abs

fun ValueAnimator.doOnEnd(f: () -> Unit) {
    addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) = f()
    })
}

// =====================================================================================  VOLUME

/**
 * Replaces the One UI volume popup with a liquid-glass slider next to the buttons.
 * Side, height, size, style, colour, blur and timeout come from the settings.
 */
class VolumeHud(private val s: GlassService) {
    private val audio = s.getSystemService(AudioManager::class.java)
    private var win: GlassWindow? = null
    private var view: VolumeView? = null
    private val hideR = Runnable { hide() }
    private val stream = AudioManager.STREAM_MUSIC
    private var lastKeyAt = 0L
    private var lastDragAt = 0L

    private fun timeout() = Prefs.int(s, Prefs.V_TIMEOUT).coerceIn(8, 60) * 100L

    /** Fallback when One UI does not route the volume keys to us: follow the volume itself. */
    fun onVolumeChanged() {
        val now = System.currentTimeMillis()
        if (now - lastKeyAt < 600 || now - lastDragAt < 600) {
            view?.setLevel(level(), animate = true); return
        }
        show()
    }

    fun handleKey(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_VOLUME_UP && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (!s.isScreenOn) return false
        if (audio.mode != AudioManager.MODE_NORMAL) return false // calls keep the system UI
        lastKeyAt = System.currentTimeMillis()
        if (e.action == KeyEvent.ACTION_DOWN) {
            val up = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP
            val before = audio.getStreamVolume(stream)
            try {
                audio.adjustStreamVolume(stream, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
            } catch (_: Exception) {
            }
            show()
            // at a limit: iOS-like rubber band
            if (audio.getStreamVolume(stream) == before) view?.bump(if (up) 1 else -1)
        }
        return true
    }

    private fun level(): Float {
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        return audio.getStreamVolume(stream) / max.toFloat()
    }

    private var hx = 0
    private var hy = 0
    private var hw = 1
    private var hh = 1
    private var slideX = 0f

    fun show() {
        val size = Screen.size(s)
        if (win == null) {
            val w = s.dpi(Prefs.int(s, Prefs.V_WIDTH).coerceIn(30, 80).toFloat())
            val h = s.dpi(Prefs.int(s, Prefs.V_LEN).coerceIn(120, 300).toFloat())
            val left = Prefs.int(s, Prefs.V_SIDE) == 1
            val thin = Prefs.int(s, Prefs.V_STYLE) == 1
            val gw = GlassWindow(s, w / 2f, s.dpi(Prefs.int(s, Prefs.V_BLUR).coerceIn(0, 60).toFloat()),
                if (thin) 0x1AFFFFFF else 0x30FFFFFF, darkFallback = c(0xE62C2C2E))
            val v = VolumeView(s, thin) { lv ->
                val max = audio.getStreamMaxVolume(stream)
                try {
                    lastDragAt = System.currentTimeMillis()
                    audio.setStreamVolume(stream, (lv * max + 0.5f).toInt(), 0)
                } catch (_: Exception) {
                }
                mainHandler.removeCallbacks(hideR); mainHandler.postDelayed(hideR, timeout())
            }
            gw.content.addView(v, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
            val x = if (left) s.dpi(10f) else size.x - w - s.dpi(10f)
            val y = (size.y * Prefs.int(s, Prefs.V_Y).coerceIn(5, 70) / 100f).toInt()
            val fx = Motion.fx(s)
            slideX = (w + s.dpi(14f)).toFloat() * if (left) -1 else 1
            gw.fxFrame(x, y, w, h, 0f, fx, slideX, 0f, v)
            gw.show()
            win = gw; view = v
            hx = x; hy = y; hw = w; hh = h
            v.setLevel(level(), animate = false)
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Motion.dur(s, 520); interpolator = Motion.spring(s)
                addUpdateListener { gw.fxFrame(x, y, w, h, it.animatedValue as Float, fx, slideX, 0f, v) }
                start()
            }
        } else view?.setLevel(level(), animate = true)
        mainHandler.removeCallbacks(hideR)
        mainHandler.postDelayed(hideR, timeout())
    }

    fun hide() {
        mainHandler.removeCallbacks(hideR)
        val gw = win ?: return
        val v = view
        win = null; view = null
        val fx = Motion.fx(s)
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = Motion.dur(s, 260); interpolator = Motion.exit(s)
            addUpdateListener { gw.fxFrame(hx, hy, hw, hh, it.animatedValue as Float, fx, slideX, 0f, v) }
            doOnEnd { gw.dismiss() }
            start()
        }
    }
}

/** The slider itself: a filled capsule (iOS) or a thin track with a knob. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class VolumeView(ctx: Context, private val thin: Boolean, private val onChange: (Float) -> Unit) : View(ctx) {
    private var level = 0.5f
    private var shown = 0.5f
    private var stretch = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Prefs.int(ctx, Prefs.V_COLOR) }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); setShadowLayer(ctx.dp(4f), 0f, ctx.dp(1f), 0x55000000) }
    private val pct = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.semibold; textSize = ctx.dp(12f) }
    private val percent = Prefs.on(ctx, Prefs.V_PERCENT)
    private val ticks = Prefs.on(ctx, Prefs.V_TICKS)
    private val clip = Path()
    private val rect = RectF()
    private var startL = 0f
    private var y0 = 0f
    private var anim: ValueAnimator? = null
    private var lastStep = -1

    fun setLevel(l: Float, animate: Boolean) {
        level = clamp01(l)
        anim?.cancel()
        if (!animate) {
            shown = level; invalidate(); return
        }
        val from = shown
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.dur(context, 260); interpolator = Motion.springAtMost(context, 0.85f)
            addUpdateListener { shown = lerp(from, level, it.animatedValue as Float); invalidate() }
            start()
        }
    }

    /** Pressing past the end stretches the slider a little, then it springs back. */
    fun bump(dir: Int) {
        ValueAnimator.ofFloat(0f, 1f, 0f).apply {
            duration = Motion.dur(context, 420); interpolator = Motion.spring(context)
            addUpdateListener { stretch = dir * 0.06f * (it.animatedValue as Float); invalidate() }
            start()
        }
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    override fun onDraw(canvas: Canvas) = guard("Overlays.draw") { drawSafe(canvas) }
    private fun drawSafe(canvas: Canvas) {
        canvas.save()
        // rubber band: scale along the long axis from the opposite end
        if (stretch != 0f) canvas.scale(1f - abs(stretch) * 0.35f, 1f + abs(stretch), width / 2f, if (stretch > 0) height.toFloat() else 0f)
        val l = clamp01(shown)
        if (thin) {
            val tw = width * 0.22f
            val cx = width / 2f
            rect.set(cx - tw / 2, width * 0.3f, cx + tw / 2, height - width * 0.3f)
            canvas.drawRoundRect(rect, tw, tw, track)
            val top = rect.bottom - rect.height() * l
            rect.set(cx - tw / 2, top, cx + tw / 2, height - width * 0.3f)
            canvas.drawRoundRect(rect, tw, tw, fill)
            canvas.drawCircle(cx, top, width * 0.3f, knob)
        } else {
            val r = width / 2f
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            clip.reset(); clip.addRoundRect(rect, r, r, Path.Direction.CW)
            canvas.clipPath(clip)
            canvas.drawRect(0f, height * (1 - l), width.toFloat(), height.toFloat(), fill)
            val iy = height - width * 0.55f
            val covered = height * (1 - l) < iy - width * 0.2f
            Icons.draw(canvas, if (l < 0.01f) Ico.SPEAKER_OFF else Ico.SPEAKER, width / 2f, iy, width * 0.42f,
                if (covered) 0xFF3A3A3C.toInt() else 0xFFFFFFFF.toInt(), l)
        }
        if (percent) {
            val inFill = !thin && height * (1 - l) < width * 0.6f
            pct.color = if (inFill) 0xFF3A3A3C.toInt() else 0xFFFFFFFF.toInt()
            canvas.drawText("${(l * 100).toInt()}", width / 2f, width * 0.45f, pct)
        }
        canvas.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean = guard("Overlays.touch", true) { touchSafe(e) }
    private fun touchSafe(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anim?.cancel(); startL = level; y0 = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                val raw = startL + (y0 - e.y) / height
                val l = clamp01(raw)
                stretch = when {
                    raw > 1f -> ((raw - 1f) * 0.25f).coerceAtMost(0.08f)
                    raw < 0f -> (raw * 0.25f).coerceAtLeast(-0.08f)
                    else -> 0f
                }
                if (l != level) {
                    level = l; shown = l; onChange(l)
                    val step = (l * 15).toInt()
                    if (ticks && step != lastStep) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    lastStep = step
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (stretch != 0f) {
                val from = stretch
                ValueAnimator.ofFloat(1f, 0f).apply {
                    duration = Motion.dur(context, 380); interpolator = Motion.spring(context)
                    addUpdateListener { stretch = from * (it.animatedValue as Float); invalidate() }
                    start()
                }
            }
        }
        return true
    }
}
