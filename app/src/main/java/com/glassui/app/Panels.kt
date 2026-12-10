package com.glassui.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs

interface PanelContent {
    fun dispose()
    fun refresh() {}
    /** Views revealed one after another while the panel opens (cascade preset). */
    fun cascadeTargets(): List<View> = emptyList()
}

/** Owns the full-screen Control Center / Notification Center window and its pull-down animation. */
class PanelController(val s: GlassService) {
    enum class Kind { CC, NC }

    var kind: Kind? = null
        private set
    private var root: PanelRoot? = null
    private var lp: WindowManager.LayoutParams? = null
    var progress = 0f
        private set
    private var anim: ValueAnimator? = null
    var busyAutomating = false
    val isOpen: Boolean get() = root != null
    private val blurOk: Boolean
        get() = try {
            s.wm.isCrossWindowBlurEnabled
        } catch (_: Exception) {
            false
        }
    val dist: Float get() = s.dp(280f)
    private var fx = 0
    private var cascadeOn = true
    private var targets: List<View> = emptyList()

    private fun ensure(k: Kind) {
        if (root != null && kind == k) return
        if (root != null) removeNow()
        kind = k
        val r = PanelRoot(s, this)
        val content: View = if (k == Kind.CC) ControlCenterView(s, this) else NotificationCenterView(s, this)
        r.setContent(content)
        fx = Motion.fx(s)
        cascadeOn = Motion.cascade(s)
        val size = Screen.size(s)
        val p = overlayParams(
            size.x, size.y,
            WindowManager.LayoutParams.FLAG_BLUR_BEHIND or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            focusable = true
        )
        @Suppress("DEPRECATION")
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        p.dimAmount = 0f
        p.blurBehindRadius = 0
        lp = p
        try {
            s.wm.addView(r, p)
            root = r
        } catch (e: Exception) {
            root = null; kind = null; return
        }
        apply(0f)
    }

    fun beginDrag(k: Kind) {
        anim?.cancel()
        Hub.service?.island?.collapse()
        ensure(k)
        targets = if (cascadeOn) (root?.content as? PanelContent)?.cascadeTargets() ?: emptyList() else emptyList()
    }

    fun drag(dy: Float) = apply(clamp01(dy / dist))
    fun dragTo(p: Float) {
        anim?.cancel(); apply(clamp01(p))
    }

    fun endDrag(vy: Float) {
        if (progress > 0.35f || vy > 900f) animateTo(1f) else animateTo(0f)
    }

    fun endCloseDrag(vy: Float) {
        if (progress < 0.75f || vy < -900f) animateTo(0f) else animateTo(1f)
    }

    fun open(k: Kind) {
        ensure(k); animateTo(1f)
    }

    fun close(immediate: Boolean = false) {
        if (root == null) return
        if (immediate) {
            anim?.cancel(); removeNow()
        } else animateTo(0f)
    }

    fun refreshStates() {
        (root?.content as? PanelContent)?.refresh()
    }

    private fun animateTo(target: Float) {
        anim?.cancel()
        val from = progress
        if (root == null) return
        val opening = target > from
        if (opening) targets = if (cascadeOn) (root?.content as? PanelContent)?.cascadeTargets() ?: emptyList() else emptyList()
        anim = ValueAnimator.ofFloat(from, target).apply {
            duration = if (opening) Motion.dur(s, 620) else Motion.dur(s, 280)
            interpolator = if (opening) Motion.spring(s) else Motion.exit(s)
            addUpdateListener { apply(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled && target == 0f) removeNow()
                    if (!cancelled && target == 1f) {
                        Motion.cascadeReset(targets); root?.content?.let { Motion.reset(it) }
                    }
                }
            })
            start()
        }
    }

    private fun apply(p: Float) {
        progress = p
        val r = root ?: return
        val content = r.content ?: return
        Motion.applyFx(content, p, fx, s.dp(60f))
        if (targets.isNotEmpty()) {
            if (p >= 0.999f && anim?.isRunning != true) Motion.cascadeReset(targets) else Motion.cascade(targets, p, s.dp(34f))
        }
        val l = lp ?: return
        val wp = clamp01(p)
        if (blurOk) {
            l.blurBehindRadius = (s.dp(34f) * wp).toInt()
            l.dimAmount = 0.22f * wp
        } else {
            l.dimAmount = 0.72f * wp
        }
        try {
            s.wm.updateViewLayout(r, l)
        } catch (_: Exception) {
        }
    }

    private fun removeNow() {
        val r = root ?: return
        (r.content as? PanelContent)?.dispose()
        try {
            s.wm.removeView(r)
        } catch (_: Exception) {
        }
        root = null; kind = null; progress = 0f
    }
}

@SuppressLint("ViewConstructor")
class PanelRoot(private val s: GlassService, private val ctrl: PanelController) : FrameLayout(s) {
    var content: View? = null
        private set
    private var y0 = 0f
    private var x0 = 0f
    private var allowed = false
    private var dragging = false
    private var tap = false
    private var vt: VelocityTracker? = null
    private val slop = s.dp(10f)
    private val backCb = OnBackInvokedCallback { ctrl.close() }

    fun setContent(v: View) {
        content = v
        addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        try {
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCb)
        } catch (_: Exception) {
        }
    }

    override fun onDetachedFromWindow() {
        try {
            findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(backCb)
        } catch (_: Exception) {
        }
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) ctrl.close()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                y0 = e.rawY; x0 = e.rawX; dragging = false
                allowed = ctrl.kind == PanelController.Kind.CC || e.y > height * 0.84f
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dy = e.rawY - y0
                if (allowed && dy < -slop && abs(dy) > abs(e.rawX - x0)) {
                    dragging = true
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (vt == null) vt = VelocityTracker.obtain()
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                y0 = e.rawY; x0 = e.rawX; tap = true; dragging = false
                allowed = true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - y0
                if (abs(dy) > slop || abs(e.rawX - x0) > slop) tap = false
                if (dy < -slop) dragging = true
                if (dragging) ctrl.dragTo(1f + dy / ctrl.dist)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.computeCurrentVelocity(1000)
                val vy = vt?.yVelocity ?: 0f
                vt?.recycle(); vt = null
                if (dragging) ctrl.endCloseDrag(vy) else if (tap && e.actionMasked == MotionEvent.ACTION_UP) ctrl.close()
                dragging = false
            }
        }
        return true
    }
}

/** Base for every pressable tile: iOS-like squish on touch plus a light haptic. */
open class Tile(ctx: Context) : FrameLayout(ctx) {
    init {
        setWillNotDraw(false)
        isHapticFeedbackEnabled = true
    }

    override fun setPressed(pressed: Boolean) {
        val was = isPressed
        super.setPressed(pressed)
        if (was == pressed) return
        val sc = Motion.press(context)
        animate().scaleX(if (pressed) sc else 1f).scaleY(if (pressed) sc else 1f)
            .setDuration(if (pressed) 90 else Motion.dur(context, 420))
            .setInterpolator(if (pressed) DecelerateInterpolator() else Motion.spring(context))
            .start()
    }

    fun onTap(f: () -> Unit) = setOnClickListener {
        performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        f()
    }

    fun onHold(f: () -> Unit) = setOnLongClickListener {
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        f(); true
    }
}

fun ViewGroup.forEachChild(f: (View) -> Unit) {
    for (i in 0 until childCount) f(getChildAt(i))
}
