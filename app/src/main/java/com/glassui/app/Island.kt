package com.glassui.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.service.notification.StatusBarNotification
import android.text.TextPaint
import android.text.TextUtils
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val I_GREEN = 0xFF30D158.toInt()
private const val I_ORANGE = 0xFFFF9F0A.toInt()
private const val I_RED = 0xFFFF453A.toInt()
private const val I_WHITE = 0xFFFFFFFF.toInt()
private const val I_GREY = 0xFF8E8E93.toInt()

/**
 * Dynamic Island around the punch-hole camera: music, calls, timers, charging, ringer, unlock,
 * notifications. Spring morphs, drag down to expand, swipe up to close, swipe sideways to change
 * track, scrub the progress bar.
 */
class IslandController(val s: GlassService) {
    enum class Mode { IDLE, MUSIC, CHARGING, RINGER, UNLOCK, CALL, TIMER, PROGRESS, NOTIF }

    val view = IslandView(s, this)
    private var lp: WindowManager.LayoutParams? = null
    private var attached = false

    var mode = Mode.IDLE
        private set
    var expanded = false
        private set
    private var transient: Mode? = null
    var transientStart = 0L
        private set
    var callSbn: StatusBarNotification? = null
        private set
    var timerSbn: StatusBarNotification? = null
        private set
    var progressSbn: StatusBarNotification? = null
        private set
    var notif: BannerData? = null
        private set

    var curW = 0f
        private set
    var curH = 0f
        private set
    var contentAlpha = 1f
    var contentScale = 1f
        private set
    var contentDx = 0f
        private set
    private var anim: ValueAnimator? = null
    private var contentAnim: ValueAnimator? = null
    private var dxAnim: ValueAnimator? = null

    // drag-to-expand
    var dragging = false
        private set
    var dragF = 0f
        private set
    private var dragFromExpanded = false

    private var cx = 0f
    private var baseTop = 0f
    private var maxUp = 0f
    private var top = 0f
    var compactH = 0f
        private set
    private val screenW get() = Screen.size(s).x

    private val clearTransient = Runnable { transient = null; notif = null; refresh() }
    private val autoCollapse = Runnable { collapse() }
    private val mediaObs: () -> Unit = { refresh(); view.invalidate() }

    private fun geometry() {
        val size = Screen.size(s)
        val cut = Screen.cutout(s)
        if (cut != null) {
            cx = cut.exactCenterX()
            compactH = max(s.dp(34f), cut.height() + s.dp(12f))
            baseTop = cut.exactCenterY() - compactH / 2f
            // the pill may rise while it still covers the camera hole
            maxUp = min(((compactH - cut.height()) / 2f - s.dp(1.5f)).coerceAtLeast(0f), baseTop.coerceAtLeast(0f))
        } else {
            cx = size.x / 2f
            compactH = s.dp(34f)
            baseTop = s.dp(8f)
            maxUp = baseTop
        }
        val off = s.dp(Prefs.int(s, Prefs.ISLAND_Y).toFloat()).coerceIn(-maxUp, s.dp(12f))
        top = baseTop + off
    }

    fun attach() {
        geometry()
        val p = overlayParams(1, 1, WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        p.x = cx.toInt(); p.y = top.toInt()
        lp = p
        try {
            s.wm.addView(view, p); attached = true
        } catch (_: Exception) {
        }
        Hub.observeMedia(mediaObs)
        refresh()
    }

    fun detach() {
        Hub.unobserveMedia(mediaObs)
        mainHandler.removeCallbacks(clearTransient)
        mainHandler.removeCallbacks(autoCollapse)
        anim?.cancel(); contentAnim?.cancel(); dxAnim?.cancel()
        if (attached) try {
            s.wm.removeView(view)
        } catch (_: Exception) {
        }
        attached = false
    }

    fun onNotificationsChanged(all: List<StatusBarNotification>) {
        callSbn = all.firstOrNull { it.notification.category == Notification.CATEGORY_CALL && it.isOngoing }
        timerSbn = all.firstOrNull {
            it.isOngoing && it.notification.category != Notification.CATEGORY_CALL &&
                    (it.notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) ||
                            it.notification.category == Notification.CATEGORY_STOPWATCH)
        }
        progressSbn = all.firstOrNull {
            it.isOngoing && it.notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 &&
                    !it.notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        }
        refresh()
    }

    private fun persistentMode(): Mode {
        if (callSbn != null) return Mode.CALL
        if (timerSbn != null) return Mode.TIMER
        if (Hub.media != null && (Hub.isPlaying || System.currentTimeMillis() - Hub.lastPlayingAt < 4 * 60_000L) && Hub.mediaTitle().isNotBlank()) return Mode.MUSIC
        if (progressSbn != null) return Mode.PROGRESS
        return Mode.IDLE
    }

    fun canExpand() = mode == Mode.MUSIC || mode == Mode.CALL || mode == Mode.TIMER

    fun refresh() {
        if (!attached) return
        val oldTop = top
        geometry()
        val m = transient ?: persistentMode()
        if (m != mode) {
            if (expanded && transient == null) expanded = false
            mode = m
            animateContent()
        }
        if (!canExpand()) expanded = false
        if (dragging) return
        val (w, h) = sizeFor(mode, expanded)
        if (oldTop != top) setSize(curW, curH)
        animateTo(w, h)
        view.invalidate()
    }

    fun sizeFor(m: Mode, exp: Boolean): Pair<Float, Float> {
        val ch = compactH
        val full = screenW - s.dp(16f)
        return when (m) {
            Mode.IDLE -> if (Prefs.on(s, Prefs.ISLAND_ALWAYS)) s.dp(118f) to ch else 0f to 0f
            Mode.MUSIC -> if (exp) full to s.dp(206f) else s.dp(230f) to ch
            Mode.CALL -> if (exp) full to s.dp(96f) else s.dp(224f) to ch
            Mode.TIMER -> if (exp) full to s.dp(96f) else s.dp(206f) to ch
            Mode.CHARGING -> s.dp(262f) to ch
            Mode.RINGER -> s.dp(236f) to ch
            Mode.UNLOCK -> s.dp(118f) to ch
            Mode.PROGRESS -> s.dp(206f) to ch
            Mode.NOTIF -> full to s.dp(82f)
        }
    }

    /** Content pops in with a small scale + fade after each morph. */
    fun animateContent() {
        contentAnim?.cancel()
        contentAlpha = 0f; contentScale = 0.86f
        contentAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = Motion.dur(s, 120)
            duration = Motion.dur(s, 380)
            interpolator = Motion.springAtMost(s, 0.7f)
            addUpdateListener {
                val f = it.animatedValue as Float
                contentAlpha = clamp01(f * 1.4f); contentScale = 0.86f + 0.14f * f
                view.invalidate()
            }
            start()
        }
    }

    private fun animateTo(w: Float, h: Float) {
        if (abs(w - curW) < 0.5f && abs(h - curH) < 0.5f) return
        anim?.cancel()
        val w0 = curW
        val h0 = curH
        val hiding = w < 1f
        val startW = if (w0 < 1f) min(h, compactH) * 0.9f else w0
        val startH = if (h0 < 1f) min(h, compactH) * 0.9f else h0
        val growing = h >= startH
        val spring = Motion.springAtMost(s, 0.62f)
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (hiding) Motion.dur(s, 280) else Motion.dur(s, 680)
            interpolator = if (hiding) Motion.exit(s) else android.view.animation.LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                if (hiding) {
                    // shrink back into the camera hole
                    setSize(lerp(w0, compactH * 0.6f, t).coerceAtLeast(0f), lerp(h0, compactH * 0.6f, t).coerceAtLeast(0f))
                } else {
                    // gooey morph: one axis leads, the other follows a few frames later
                    val lag = ((t - 0.08f) / 0.92f).coerceAtLeast(0f)
                    val fw = spring.getInterpolation(if (growing) t else lag)
                    val fh = spring.getInterpolation(if (growing) lag else t)
                    setSize(lerp(startW, w, fw), lerp(startH, h, fh))
                }
            }
            doOnEnd { if (hiding && anim === this) setSize(0f, 0f) }
            start()
        }
    }

    private fun setSize(w: Float, h: Float) {
        curW = w; curH = h
        val p = lp ?: return
        val hidden = w < 1f || h < 1f
        val ww = min(w, screenW - s.dp(4f))
        p.width = if (hidden) 1 else ww.toInt()
        p.height = if (hidden) 1 else h.toInt()
        p.x = (cx - ww / 2f).toInt()
        p.y = top.toInt()
        p.flags = if (hidden) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        view.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        try {
            s.wm.updateViewLayout(view, p)
        } catch (_: Exception) {
        }
        view.invalidate()
    }

    private fun flash(m: Mode, ms: Long) {
        if (!attached) return
        transient = m
        transientStart = System.currentTimeMillis()
        expanded = false
        mainHandler.removeCallbacks(clearTransient)
        mainHandler.postDelayed(clearTransient, ms)
        refresh()
        view.invalidate()
    }

    fun flashCharging() = flash(Mode.CHARGING, 2800)
    fun flashRinger() = flash(Mode.RINGER, 2200)
    fun flashUnlock() = flash(Mode.UNLOCK, 1300)
    fun flashNotif(d: BannerData) {
        notif = d
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        flash(Mode.NOTIF, 4500)
    }

    fun dismissTransient() {
        mainHandler.removeCallbacks(clearTransient)
        clearTransient.run()
    }

    fun collapse() {
        mainHandler.removeCallbacks(autoCollapse)
        if (!expanded) return
        expanded = false
        refresh()
    }

    fun expand() {
        if (!canExpand()) return
        expanded = true
        refresh()
        mainHandler.removeCallbacks(autoCollapse)
        mainHandler.postDelayed(autoCollapse, 8000)
    }

    fun keepOpen() {
        if (!expanded) return
        mainHandler.removeCallbacks(autoCollapse)
        mainHandler.postDelayed(autoCollapse, 8000)
    }

    /** Whether the expanded layout is drawn for a given window height. */
    fun expandedLayout(h: Float): Boolean =
        if (dragging) dragF > 0.5f else expanded && h > compactH * 1.5f

    // ------------------------------------------------------------------ gestures

    fun dragVertical(dy: Float) {
        if (!canExpand()) return
        if (!dragging) {
            dragging = true
            dragFromExpanded = expanded
            anim?.cancel(); contentAnim?.cancel()
            mainHandler.removeCallbacks(autoCollapse)
        }
        val span = s.dp(150f)
        val raw = (if (dragFromExpanded) 1f else 0f) + dy / span
        dragF = when {
            raw < 0f -> raw * 0.15f
            raw > 1f -> 1f + (raw - 1f) * 0.22f
            else -> raw
        }
        val (cw, chh) = sizeFor(mode, false)
        val (ew, eh) = sizeFor(mode, true)
        contentAlpha = clamp01(abs(dragF - 0.5f) * 3f); contentScale = 0.9f + 0.1f * contentAlpha
        setSize(lerp(cw, ew, dragF), lerp(chh, eh, dragF).coerceAtLeast(chh * 0.85f))
    }

    fun endVertical(vy: Float) {
        if (!dragging) return
        dragging = false
        val open = when {
            vy > 900f -> true
            vy < -900f -> false
            else -> dragF > 0.42f
        }
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if (open) {
            expanded = true
            mainHandler.removeCallbacks(autoCollapse)
            mainHandler.postDelayed(autoCollapse, 8000)
        } else expanded = false
        contentAlpha = 1f; contentScale = 1f
        animateContent()
        refresh()
    }

    fun dragHorizontal(dx: Float) {
        dxAnim?.cancel()
        contentDx = dx * 0.55f
        view.invalidate()
    }

    fun endHorizontal(dx: Float) {
        val w = max(curW, 1f)
        if (mode == Mode.MUSIC && abs(dx) > s.dp(46f)) {
            val next = dx < 0
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            if (next) Hub.next() else Hub.prev()
            keepOpen()
            // slide out, then the new track slides in from the other side
            val out = if (next) -w * 0.6f else w * 0.6f
            dxAnim?.cancel()
            dxAnim = ValueAnimator.ofFloat(contentDx, out).apply {
                duration = Motion.dur(s, 150)
                addUpdateListener { contentDx = it.animatedValue as Float; contentAlpha = 1f - abs(contentDx) / (w * 0.6f); view.invalidate() }
                doOnEnd {
                    if (dxAnim !== this) return@doOnEnd
                    dxAnim = ValueAnimator.ofFloat(-out * 0.7f, 0f).apply {
                        duration = Motion.dur(s, 520); interpolator = Motion.springAtMost(s, 0.7f)
                        addUpdateListener { contentDx = it.animatedValue as Float; contentAlpha = clamp01(1f - abs(contentDx) / (w * 0.5f)); view.invalidate() }
                        start()
                    }
                }
                start()
            }
        } else {
            dxAnim?.cancel()
            dxAnim = ValueAnimator.ofFloat(contentDx, 0f).apply {
                duration = Motion.dur(s, 420); interpolator = Motion.springAtMost(s, 0.6f)
                addUpdateListener { contentDx = it.animatedValue as Float; view.invalidate() }
                start()
            }
        }
    }

    fun swipeUp() {
        when {
            mode == Mode.NOTIF -> dismissTransient()
            expanded -> collapse()
            transient != null -> dismissTransient()
        }
    }

    fun press(down: Boolean) {
        val sc = if (down) 0.955f else 1f
        view.animate().scaleX(sc).scaleY(sc)
            .setDuration(if (down) 110 else Motion.dur(s, 460))
            .setInterpolator(if (down) android.view.animation.DecelerateInterpolator() else Motion.springAtMost(s, 0.5f))
            .start()
    }

    fun tap(x: Float, y: Float) {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        when (mode) {
            Mode.MUSIC -> if (!expanded) expand() else {
                if (y > curH * 0.68f) {
                    val third = curW / 3f
                    when ((x / third).toInt()) {
                        0 -> Hub.prev()
                        1 -> Hub.togglePlay()
                        else -> Hub.next()
                    }
                    keepOpen()
                    view.postDelayed({ view.invalidate() }, 250)
                } else {
                    collapse(); Hub.openMediaApp(s)
                }
            }
            Mode.CALL -> if (!expanded) expand() else {
                val hang = hangupAction()
                if (hang != null && x > curW - curH) {
                    sendPending(s, hang.actionIntent); collapse()
                } else {
                    collapse(); callSbn?.let { sendPending(s, it.notification.contentIntent) }
                }
            }
            Mode.TIMER -> if (!expanded) expand() else {
                collapse(); timerSbn?.let { sendPending(s, it.notification.contentIntent) }
            }
            Mode.PROGRESS -> progressSbn?.let { sendPending(s, it.notification.contentIntent) }
            Mode.NOTIF -> {
                val d = notif
                dismissTransient()
                when {
                    d?.action != null -> d.action.invoke()
                    d?.sbn != null -> Hub.open(s, d.sbn)
                    else -> s.panels.open(PanelController.Kind.NC)
                }
            }
            else -> bounce()
        }
    }

    /** Little "boing" when there is nothing to open. */
    private fun bounce() {
        val w0 = curW
        val h0 = curH
        if (w0 < 1f) return
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.dur(s, 520)
            addUpdateListener {
                val t = it.animatedValue as Float
                val k = sin(t * Math.PI.toFloat()) * (1f - t)
                setSize(w0 + s.dp(22f) * k, h0 + s.dp(3f) * k)
            }
            doOnEnd { setSize(w0, h0) }
            start()
        }
    }

    fun longPress() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        when (mode) {
            Mode.MUSIC -> if (!expanded) expand() else {
                collapse(); Hub.openMediaApp(s)
            }
            Mode.CALL -> if (!expanded) expand() else callSbn?.let { collapse(); sendPending(s, it.notification.contentIntent) }
            Mode.TIMER -> if (!expanded) expand() else timerSbn?.let { collapse(); sendPending(s, it.notification.contentIntent) }
            Mode.NOTIF -> tap(0f, 0f)
            else -> bounce()
        }
    }

    fun hangupAction(): Notification.Action? {
        val acts = callSbn?.notification?.actions ?: return null
        return acts.firstOrNull { a ->
            val t = a.title?.toString()?.lowercase() ?: ""
            listOf("raccroch", "terminer", "refuser", "hang", "decline", "end").any { t.contains(it) }
        }
    }

    fun ringerMode(): Int = s.getSystemService(AudioManager::class.java).ringerMode
}

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class IslandView(ctx: Context, private val c: IslandController) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold }
    private val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var artColor = I_WHITE
    private var artRef: Bitmap? = null
    private var artPaint: Paint? = null
    private var artPaintSize = 0f
    private var tintKey = ""
    private var rimKey = ""
    private var lastLayout = false
    private var notifIconFor: BannerData? = null
    private var notifIcon: Drawable? = null

    // progress bar hit area (expanded music)
    private var barL = 0f
    private var barR = 0f
    private var barY = -1000f
    private var scrubbing = false
    private var scrubF = 0f

    // gesture state
    private var x0 = 0f
    private var y0 = 0f
    private var axis = 0 // 0 undecided, 1 vertical, 2 horizontal
    private var vt: VelocityTracker? = null
    private val slop = dp(8f)

    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            c.tap(e.x, e.y); return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (axis == 0 && !scrubbing) c.longPress()
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                c.collapse(); return false
            }
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; axis = 0
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
                scrubbing = c.mode == IslandController.Mode.MUSIC && c.expandedLayout(height.toFloat()) &&
                        abs(e.y - barY) < dp(18f) && e.x > barL - dp(12f) && e.x < barR + dp(12f) && Hub.mediaDuration() > 0
                if (scrubbing) {
                    scrubF = clamp01((e.x - barL) / (barR - barL).coerceAtLeast(1f))
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    c.keepOpen(); invalidate()
                    return true
                }
                c.press(true)
                gd.onTouchEvent(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (scrubbing) {
                    scrubF = clamp01((e.x - barL) / (barR - barL).coerceAtLeast(1f)); invalidate(); return true
                }
                val dx = e.x - x0
                val dy = e.y - y0
                if (axis == 0 && hypot(dx, dy) > slop) {
                    axis = if (abs(dy) >= abs(dx)) 1 else 2
                    c.press(false)
                    val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                    gd.onTouchEvent(cancel); cancel.recycle()
                }
                when (axis) {
                    0 -> gd.onTouchEvent(e)
                    1 -> if (c.canExpand()) c.dragVertical(dy)
                    2 -> if (c.mode == IslandController.Mode.MUSIC) c.dragHorizontal(dx)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.addMovement(e)
                vt?.computeCurrentVelocity(1000)
                val vy = vt?.yVelocity ?: 0f
                vt?.recycle(); vt = null
                if (scrubbing) {
                    scrubbing = false
                    if (e.actionMasked == MotionEvent.ACTION_UP) Hub.seekTo((scrubF * Hub.mediaDuration()).toLong())
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate(); return true
                }
                c.press(false)
                val dx = e.x - x0
                val dy = e.y - y0
                when (axis) {
                    0 -> gd.onTouchEvent(e)
                    1 -> if (c.dragging) c.endVertical(vy) else if (dy < -dp(18f)) c.swipeUp()
                    2 -> if (c.mode == IslandController.Mode.MUSIC) c.endHorizontal(dx)
                }
                axis = 0
            }
        }
        return true
    }

    private fun fmt(ms: Long): String {
        val t = abs(ms) / 1000
        val h = t / 3600
        val m = (t % 3600) / 60
        val sec = t % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%d:%02d", m, sec)
    }

    private fun chrono(sbn: StatusBarNotification?): String {
        val n = sbn?.notification ?: return ""
        if (!n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && n.category != Notification.CATEGORY_STOPWATCH) {
            return (n.extras.getCharSequence(Notification.EXTRA_TEXT) ?: "").toString().take(10)
        }
        val down = n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        val now = System.currentTimeMillis()
        return fmt(if (down) n.`when` - now else now - n.`when`)
    }

    private fun art(size: Float): Paint? {
        val a = Hub.mediaArt() ?: return null
        if (a !== artRef) {
            artRef = a; artColor = brighten(averageColor(a)); artPaint = null
        }
        if (artPaint == null || artPaintSize != size) {
            artPaint = roundedBitmapPaint(a, size); artPaintSize = size
        }
        return artPaint
    }

    /** Waveform colour taken from the artwork, lifted so it reads on black. */
    private fun brighten(col: Int): Int {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(col, hsv)
        hsv[1] = (hsv[1] * 1.15f).coerceAtMost(1f)
        hsv[2] = hsv[2].coerceAtLeast(0.78f)
        return android.graphics.Color.HSVToColor(hsv)
    }

    private fun drawArt(canvas: Canvas, l: Float, t: Float, size: Float, r: Float) {
        val ap = art(size)
        canvas.save()
        canvas.translate(l, t)
        rect.set(0f, 0f, size, size)
        if (ap != null) {
            canvas.drawRoundRect(rect, r, r, ap)
        } else {
            p.color = 0x33FFFFFF; canvas.drawRoundRect(rect, r, r, p)
            Icons.draw(canvas, Ico.PLAY, size / 2, size / 2, size * 0.45f, 0x99FFFFFF.toInt())
        }
        canvas.restore()
    }

    private fun bars(canvas: Canvas, right: Float, cy: Float, h: Float, alpha: Float) {
        val t = System.currentTimeMillis() / 1000f
        val bw = h * 0.11f
        val gap = h * 0.08f
        p.color = if (Hub.mediaArt() != null) artColor else I_WHITE
        p.alpha = (255 * alpha).toInt()
        for (i in 0 until 5) {
            val amp = if (Hub.isPlaying) 0.25f + 0.75f * abs(sin(t * (5.3f + i * 1.7f) + i * 1.3f)) * (0.6f + 0.4f * abs(sin(t * 2.1f + i))) else 0.18f
            val bh = h * 0.62f * amp
            val x = right - (5 - i) * (bw + gap)
            rect.set(x, cy - bh / 2, x + bw, cy + bh / 2)
            canvas.drawRoundRect(rect, bw / 2, bw / 2, p)
        }
        p.alpha = 255
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 2 || h < 2) return
        val ch = c.compactH
        val r = min(h / 2f, dp(44f))
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, bg)

        val big = h > ch * 1.45f
        val expanded = c.expandedLayout(h)
        if (expanded != lastLayout) {
            lastLayout = expanded
            if (!c.dragging) c.animateContent()
        }

        // colour glow from the artwork on the expanded player
        if (big && c.mode == IslandController.Mode.MUSIC && Prefs.on(context, Prefs.ISLAND_TINT) && Hub.mediaArt() != null) {
            art(dp(62f))
            val key = "$w:$h:$artColor"
            if (key != tintKey) {
                tintKey = key
                tint.shader = RadialGradient(dp(40f), dp(40f), max(w, h) * 0.9f,
                    intArrayOf((artColor and 0x00FFFFFF) or 0x66000000, (artColor and 0x00FFFFFF) or 0x1A000000, 0x00000000),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            }
            val ga = clamp01((h - ch * 1.45f) / dp(60f))
            tint.alpha = (255 * ga).toInt()
            canvas.drawRoundRect(rect, r, r, tint)
        }
        // thin liquid-glass rim once the island is open
        if (big) {
            val key = "$h"
            if (key != rimKey) {
                rimKey = key
                rim.shader = LinearGradient(0f, 0f, 0f, h, 0x38FFFFFF, 0x08FFFFFF, Shader.TileMode.CLAMP)
            }
            rim.strokeWidth = dp(1f)
            rim.alpha = (255 * clamp01((h - ch * 1.45f) / dp(40f))).toInt()
            rect.set(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f))
            canvas.drawRoundRect(rect, r, r, rim)
        }

        val a = c.contentAlpha * clamp01((w - ch * 1.2f) / dp(40f) + if (c.mode == IslandController.Mode.UNLOCK) 1f else 0f)
        if (a <= 0.01f) return
        val pad = ch * 0.22f
        val cy = h / 2
        var animating = false
        tp.alpha = 255; sub.alpha = 255
        canvas.save()
        canvas.translate(c.contentDx, 0f)
        canvas.scale(c.contentScale, c.contentScale, w / 2f, h / 2f)
        val alphaLayer = a < 0.99f
        if (alphaLayer) canvas.saveLayerAlpha(0f, 0f, w, h, (255 * a).toInt())

        when (c.mode) {
            IslandController.Mode.MUSIC -> {
                if (!expanded) {
                    val sz = ch - pad * 2
                    drawArt(canvas, pad * 1.4f, pad, sz, sz * 0.28f)
                    bars(canvas, w - pad * 1.4f, cy, ch, 1f)
                    barY = -1000f
                } else drawPlayer(canvas, w, h)
                animating = Hub.isPlaying || scrubbing
            }
            IslandController.Mode.CHARGING -> {
                val lvl = Hub.service?.batteryLevel ?: 0
                val t = ((System.currentTimeMillis() - c.transientStart) / 900f).coerceIn(0f, 1f)
                val e = 1f - (1f - t) * (1f - t) * (1f - t)
                val shown = (lvl * e).toInt()
                Icons.draw(canvas, Ico.BOLT, pad + ch * 0.35f, cy, ch * (0.56f + 0.08f * sin(t * Math.PI.toFloat())), I_GREEN)
                tp.color = I_GREEN; tp.textSize = ch * 0.40f
                val txt = "$shown %"
                val bx = w - pad - ch * 0.75f
                Icons.draw(canvas, Ico.BATTERY, bx, cy, ch * 0.9f, I_GREEN, shown / 100f)
                canvas.drawText(txt, bx - ch * 0.5f - tp.measureText(txt), cy + tp.textSize * 0.36f, tp)
                sub.color = I_WHITE; sub.textSize = ch * 0.36f
                canvas.drawText("Recharge", pad + ch * 0.8f, cy + sub.textSize * 0.36f, sub)
                animating = t < 1f
            }
            IslandController.Mode.RINGER -> {
                val rm = c.ringerMode()
                val (ico, col, label) = when (rm) {
                    AudioManager.RINGER_MODE_SILENT -> Triple(Ico.BELL_OFF, I_RED, "Silencieux")
                    AudioManager.RINGER_MODE_VIBRATE -> Triple(Ico.VIBRATE, I_WHITE, "Vibreur")
                    else -> Triple(Ico.BELL, I_WHITE, "Sonnerie")
                }
                val t = ((System.currentTimeMillis() - c.transientStart) / 800f).coerceIn(0f, 1f)
                p.color = if (rm == AudioManager.RINGER_MODE_SILENT) 0x40FF453A else 0x33FFFFFF
                val ix = pad + ch * 0.32f
                canvas.drawCircle(ix, cy, ch * 0.34f, p)
                canvas.save()
                canvas.rotate(sin(t * 28f) * 22f * (1f - t), ix, cy - ch * 0.2f)
                Icons.draw(canvas, ico, ix, cy, ch * 0.5f, col)
                canvas.restore()
                tp.color = col; tp.textSize = ch * 0.40f
                canvas.drawText(label, w - pad * 1.5f - tp.measureText(label), cy + tp.textSize * 0.36f, tp)
                animating = t < 1f
            }
            IslandController.Mode.UNLOCK -> {
                val t = ((System.currentTimeMillis() - c.transientStart) / 450f).coerceIn(0f, 1f)
                Icons.draw(canvas, Ico.LOCK_OPEN, w / 2f, cy, ch * 0.62f, I_WHITE, t)
                animating = t < 1f
            }
            IslandController.Mode.CALL -> {
                val chr = chrono(c.callSbn)
                if (!expanded) {
                    Icons.draw(canvas, Ico.PHONE, pad + ch * 0.35f, cy, ch * 0.55f, I_GREEN)
                    tp.color = I_GREEN; tp.textSize = ch * 0.42f
                    canvas.drawText(chr, w - pad * 1.5f - tp.measureText(chr), cy + tp.textSize * 0.36f, tp)
                } else {
                    val m = dp(18f)
                    p.color = 0xFF2C2C2E.toInt(); canvas.drawCircle(m + dp(26f), h / 2, dp(26f), p)
                    Icons.draw(canvas, Ico.PHONE, m + dp(26f), h / 2, dp(28f), I_GREEN)
                    sub.color = I_GREY; sub.textSize = dp(13f)
                    tp.color = I_WHITE; tp.textSize = dp(17f)
                    val tx = m + dp(64f)
                    canvas.drawText(chr, tx, h / 2 - dp(4f), sub)
                    val name = c.callSbn?.let { Hub.title(it) } ?: ""
                    canvas.drawText(TextUtils.ellipsize(name, tp, w - tx - h, TextUtils.TruncateAt.END).toString(), tx, h / 2 + dp(16f), tp)
                    if (c.hangupAction() != null) {
                        p.color = I_RED; canvas.drawCircle(w - h / 2, h / 2, dp(26f), p)
                        canvas.save(); canvas.rotate(135f, w - h / 2, h / 2)
                        Icons.draw(canvas, Ico.PHONE, w - h / 2, h / 2, dp(26f), I_WHITE)
                        canvas.restore()
                    }
                }
                postInvalidateDelayed(1000)
            }
            IslandController.Mode.TIMER -> {
                val chr = chrono(c.timerSbn)
                if (!expanded) {
                    Icons.draw(canvas, Ico.TIMER, pad + ch * 0.35f, cy, ch * 0.58f, I_ORANGE)
                    tp.color = I_ORANGE; tp.textSize = ch * 0.42f
                    canvas.drawText(chr, w - pad * 1.5f - tp.measureText(chr), cy + tp.textSize * 0.36f, tp)
                } else {
                    val m = dp(18f)
                    p.color = 0x40FF9F0A; canvas.drawCircle(m + dp(26f), h / 2, dp(26f), p)
                    Icons.draw(canvas, Ico.TIMER, m + dp(26f), h / 2, dp(30f), I_ORANGE)
                    sub.color = I_GREY; sub.textSize = dp(13f)
                    val label = c.timerSbn?.let { Hub.title(it) }?.ifBlank { "Minuteur" } ?: "Minuteur"
                    canvas.drawText(TextUtils.ellipsize(label, sub, w / 2, TextUtils.TruncateAt.END).toString(), m + dp(64f), h / 2 + dp(5f), sub)
                    tp.color = I_ORANGE; tp.textSize = dp(34f)
                    canvas.drawText(chr, w - m - tp.measureText(chr), h / 2 + dp(12f), tp)
                }
                postInvalidateDelayed(1000)
            }
            IslandController.Mode.PROGRESS -> {
                val sbn = c.progressSbn
                val e = sbn?.notification?.extras
                val max = e?.getInt(Notification.EXTRA_PROGRESS_MAX, 1) ?: 1
                val pr = e?.getInt(Notification.EXTRA_PROGRESS, 0) ?: 0
                val f = (pr.toFloat() / max.coerceAtLeast(1)).coerceIn(0f, 1f)
                sbn?.let { Hub.appIcon(context, it.packageName) }?.let { d ->
                    val sz = (ch - pad * 2).toInt()
                    d.setBounds((pad * 1.4f).toInt(), pad.toInt(), (pad * 1.4f).toInt() + sz, pad.toInt() + sz)
                    d.draw(canvas)
                }
                val rx = w - pad * 1.4f - ch * 0.3f
                p.style = Paint.Style.STROKE; p.strokeWidth = ch * 0.1f; p.strokeCap = Paint.Cap.ROUND
                p.color = 0x40FFFFFF; canvas.drawCircle(rx, cy, ch * 0.27f, p)
                p.color = 0xFF0A84FF.toInt()
                rect.set(rx - ch * 0.27f, cy - ch * 0.27f, rx + ch * 0.27f, cy + ch * 0.27f)
                canvas.drawArc(rect, -90f, 360f * f, false, p)
                p.style = Paint.Style.FILL
                tp.color = I_WHITE; tp.textSize = ch * 0.36f
                val pct = "${(f * 100).toInt()} %"
                canvas.drawText(pct, rx - ch * 0.45f - tp.measureText(pct), cy + tp.textSize * 0.36f, tp)
            }
            IslandController.Mode.NOTIF -> drawNotif(canvas, w, h)
            IslandController.Mode.IDLE -> {}
        }
        if (alphaLayer) canvas.restore()
        canvas.restore()
        if (animating) postInvalidateDelayed(33)
    }

    private fun drawPlayer(canvas: Canvas, w: Float, h: Float) {
        val m = dp(20f)
        val asz = dp(62f)
        drawArt(canvas, m, m, asz, dp(13f))
        tp.color = I_WHITE; tp.textSize = dp(16f)
        sub.color = 0xB3FFFFFF.toInt(); sub.textSize = dp(14f)
        val tx = m + asz + dp(14f)
        val avail = w - tx - dp(70f)
        canvas.drawText(TextUtils.ellipsize(Hub.mediaTitle(), tp, avail, TextUtils.TruncateAt.END).toString(), tx, m + dp(26f), tp)
        canvas.drawText(TextUtils.ellipsize(Hub.mediaArtist(), sub, avail, TextUtils.TruncateAt.END).toString(), tx, m + dp(48f), sub)
        bars(canvas, w - m, m + asz / 2, dp(34f), 1f)
        // progress, scrubbable
        val dur = Hub.mediaDuration()
        val py = m + asz + dp(24f)
        if (dur > 0) {
            val pos = if (scrubbing) (scrubF * dur).toLong() else Hub.mediaPosition()
            val f = (pos.toFloat() / dur).coerceIn(0f, 1f)
            sub.textSize = dp(11f); sub.color = 0x99FFFFFF.toInt()
            val t1 = fmt(pos)
            val t2 = "-" + fmt(dur - pos)
            val tw1 = sub.measureText("00:00") + dp(10f)
            canvas.drawText(t1, m, py + dp(4f), sub)
            canvas.drawText(t2, w - m - sub.measureText(t2), py + dp(4f), sub)
            val bl = m + tw1
            val br = w - m - tw1
            barL = bl; barR = br; barY = py
            val th = if (scrubbing) dp(5f) else dp(3f)
            p.color = 0x40FFFFFF; rect.set(bl, py - th, br, py + th); canvas.drawRoundRect(rect, th, th, p)
            p.color = I_WHITE; rect.set(bl, py - th, bl + (br - bl) * f, py + th); canvas.drawRoundRect(rect, th, th, p)
        } else barY = -1000f
        val by = h - dp(40f)
        Icons.draw(canvas, Ico.PREV, w / 6f, by, dp(30f), I_WHITE)
        Icons.draw(canvas, if (Hub.isPlaying) Ico.PAUSE else Ico.PLAY, w / 2f, by, dp(38f), I_WHITE)
        Icons.draw(canvas, Ico.NEXT, w * 5f / 6f, by, dp(30f), I_WHITE)
    }

    private fun drawNotif(canvas: Canvas, w: Float, h: Float) {
        val d = c.notif ?: return
        if (d !== notifIconFor) {
            notifIconFor = d
            notifIcon = d.large?.let { android.graphics.drawable.BitmapDrawable(resources, it) } ?: d.icon
        }
        val m = dp(16f)
        val isz = h - m * 2
        notifIcon?.let { ic ->
            canvas.save()
            rect.set(m, m, m + isz, m + isz)
            val path = android.graphics.Path().apply { addRoundRect(rect, isz * 0.26f, isz * 0.26f, android.graphics.Path.Direction.CW) }
            canvas.clipPath(path)
            ic.setBounds(m.toInt(), m.toInt(), (m + isz).toInt(), (m + isz).toInt())
            ic.draw(canvas)
            canvas.restore()
        }
        val tx = m + isz + dp(12f)
        val now = "maintenant"
        sub.textSize = dp(12f); sub.color = I_GREY
        val nw = sub.measureText(now)
        canvas.drawText(now, w - m - dp(6f) - nw, h / 2 - dp(6f), sub)
        tp.color = I_WHITE; tp.textSize = dp(15f)
        val title = d.title.ifBlank { d.app }
        canvas.drawText(TextUtils.ellipsize(title, tp, w - tx - nw - m - dp(14f), TextUtils.TruncateAt.END).toString(), tx, h / 2 - dp(5f), tp)
        sub.textSize = dp(14f); sub.color = 0xCCFFFFFF.toInt()
        canvas.drawText(TextUtils.ellipsize(d.text.ifBlank { d.app }, sub, w - tx - m - dp(8f), TextUtils.TruncateAt.END).toString(), tx, h / 2 + dp(15f), sub)
    }
}
