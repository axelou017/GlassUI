package com.glassui.app

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.sqrt

/** System actions used by Back Tap and the sidebar. */
object Actions {
    val names = listOf(
        "Aucune", "Capture d'écran", "Lampe torche", "Verrouiller l'écran", "Notifications",
        "Réglages rapides", "Applis récentes", "Accueil", "Lecture / Pause", "Appareil photo",
        "Barre latérale", "Mode vibreur"
    )

    private var torchOn = false

    fun run(s: GlassService, a: Int) {
        when (a) {
            1 -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            2 -> torch(s)
            3 -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            4 -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            5 -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            6 -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            7 -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            8 -> {
                val am = s.getSystemService(AudioManager::class.java)
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            }
            9 -> startSafe(s, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            10 -> s.sidebar?.toggle() ?: Sidebar(s).openOnce()
            11 -> {
                val am = s.getSystemService(AudioManager::class.java)
                try {
                    am.ringerMode = if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
                } catch (_: Exception) {
                }
            }
        }
    }

    fun torch(ctx: Context) {
        try {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return
            torchOn = !torchOn
            cm.setTorchMode(id, torchOn)
        } catch (_: Exception) {
        }
    }

    fun buzz(ctx: Context, ms: Long = 30) {
        try {
            ctx.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }
}

/**
 * Accelerometer features:
 *  - Back Tap (iOS): two or three taps on the back of the phone run an action.
 *  - Flip to silence (ColorOS): face down = Do Not Disturb, face up = back to normal.
 *  - Shake for the torch.
 */
class MotionWatcher(private val s: GlassService) : SensorEventListener {
    private val sm = s.getSystemService(SensorManager::class.java)
    private var listening = false

    // back tap
    private var lz = 0f
    private var lx = 0f
    private var ly = 0f
    private val taps = ArrayList<Long>()
    private var lastPeak = 0L
    private var quietSince = 0L
    private val fire = Runnable { decide() }

    // flip
    private var downSince = 0L
    private var flipped = false

    // shake
    private val shakes = ArrayList<Long>()

    fun update() {
        val want = s.isScreenOn || (Prefs.on(s, Prefs.FLIP) && flipped)
        if (want && !listening) {
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
                listening = true
            }
        } else if (!want && listening) stop()
    }

    fun stop() {
        if (listening) sm.unregisterListener(this)
        listening = false
        mainHandler.removeCallbacks(fire)
    }

    override fun onSensorChanged(e: SensorEvent) = guard("Features.sensor") { sensorSafe(e) }
    private fun sensorSafe(e: SensorEvent) {
        val x = e.values[0]
        val y = e.values[1]
        val z = e.values[2]
        val now = SystemClock.elapsedRealtime()
        // high-pass
        lx = lx * 0.85f + x * 0.15f; ly = ly * 0.85f + y * 0.15f; lz = lz * 0.85f + z * 0.15f
        val hx = x - lx
        val hy = y - ly
        val hz = z - lz
        val side = sqrt(hx * hx + hy * hy)

        if (Prefs.on(s, Prefs.BACKTAP) && s.isScreenOn) backTap(hz, side, now)
        if (Prefs.on(s, Prefs.FLIP)) flip(z, x, y, now)
        if (Prefs.on(s, Prefs.SHAKE_TORCH) && s.isScreenOn) shake(sqrt(hx * hx + hy * hy + hz * hz), now)
    }

    private fun backTap(hz: Float, side: Float, now: Long) {
        // the phone must be fairly still between taps
        if (side > 6f) {
            taps.clear(); quietSince = now; return
        }
        val sens = Prefs.int(s, Prefs.BT_SENS).coerceIn(0, 100)
        val thr = 4.2f - sens * 0.03f // 4.2 .. 1.2 m/s²
        if (abs(hz) > thr && abs(hz) > side * 1.4f && now - lastPeak > 90 && now - quietSince > 250) {
            lastPeak = now
            if (taps.isNotEmpty() && now - taps.last() > 550) taps.clear()
            taps.add(now)
            mainHandler.removeCallbacks(fire)
            mainHandler.postDelayed(fire, 420)
        }
    }

    private fun decide() {
        val n = taps.size
        taps.clear()
        val a = when (n) {
            2 -> Prefs.int(s, Prefs.BT_DOUBLE)
            3 -> Prefs.int(s, Prefs.BT_TRIPLE)
            else -> 0
        }
        if (a > 0) {
            Actions.buzz(s, 25); s.runAction(a)
        }
    }

    private fun flip(z: Float, x: Float, y: Float, now: Long) {
        val faceDown = z < -8.6f && abs(x) < 2.5f && abs(y) < 2.5f
        val faceUp = z > 3f
        if (faceDown && !flipped) {
            if (downSince == 0L) downSince = now
            if (now - downSince > 1200) {
                flipped = true
                Hub.listener?.setSilent(true)
                Actions.buzz(s, 60)
            }
        } else if (!faceDown) downSince = 0L
        if (flipped && faceUp) {
            flipped = false
            Hub.listener?.setSilent(false)
        }
    }

    private fun shake(mag: Float, now: Long) {
        if (mag < 17f) return
        if (shakes.isNotEmpty() && now - shakes.last() < 120) return
        shakes.add(now)
        shakes.removeAll { now - it > 900 }
        if (shakes.size >= 3) {
            shakes.clear(); Actions.buzz(s, 40); Actions.torch(s)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

/**
 * ColorOS-style smart sidebar: a thin handle on the screen edge; swipe it inward to pull out
 * a liquid-glass shelf with your apps and a few tools.
 */
class Sidebar(private val s: GlassService) {
    private var handle: View? = null
    private var panel: GlassWindow? = null
    private var once = false

    private val onRight get() = Prefs.int(s, Prefs.SB_SIDE) == 0

    @SuppressLint("ClickableViewAccessibility")
    fun attach() {
        val size = Screen.size(s)
        val hw = s.dpi(14f)
        val hh = s.dpi(80f)
        val v = object : View(s) {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); setShadowLayer(dp(3f), 0f, 0f, 0x55000000) }
            override fun onDraw(c: android.graphics.Canvas) = guard("Features.draw") { drawSafe(c) }
            private fun drawSafe(c: android.graphics.Canvas) {
                val w = dp(4f)
                val cx = if (onRight) width - dp(4f) else dp(4f)
                c.drawRoundRect(cx - w / 2, dp(6f), cx + w / 2, height - dp(6f), w, w, p)
            }
        }
        val lp = overlayParams(hw, hh)
        lp.x = if (onRight) size.x - hw else 0
        lp.y = (size.y * Prefs.int(s, Prefs.SB_Y).coerceIn(10, 85) / 100f).toInt()
        var x0 = 0f
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> x0 = e.rawX
                MotionEvent.ACTION_MOVE -> if (abs(e.rawX - x0) > s.dp(18f) && panel == null) {
                    v.performHapticFeedback(HapticFeedbackConstants.CONFIRM); open()
                }
                MotionEvent.ACTION_UP -> if (abs(e.rawX - x0) < s.dp(6f) && panel == null) open()
            }
            true
        }
        try {
            s.wm.addView(v, lp); handle = v
        } catch (_: Exception) {
        }
    }

    fun detach() {
        close()
        handle?.let { try { s.wm.removeView(it) } catch (_: Exception) {} }
        handle = null
    }

    fun toggle() = if (panel != null) close() else open()

    fun openOnce() {
        once = true; open()
    }

    private fun apps(): List<ComponentName> {
        val list = Prefs.list(s, Prefs.SB_APPS).mapNotNull { ComponentName.unflattenFromString(it) }
        return list.ifEmpty { Apps.defaults(s, 6) }
    }

    fun open() {
        if (panel != null) return
        val size = Screen.size(s)
        val w = s.dpi(76f)
        val col = LinearLayout(s).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, s.dpi(12f), 0, s.dpi(12f)) }
        val items = ArrayList<View>()
        for (cn in apps()) {
            val iv = ImageView(s).apply {
                setImageDrawable(Apps.icon(s, cn))
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    close(); Apps.launch(s, cn, it)
                }
            }
            col.addView(iv, LinearLayout.LayoutParams(s.dpi(48f), s.dpi(48f)).apply { bottomMargin = s.dpi(12f) })
            items.add(iv)
        }
        // tools
        val sep = View(s).apply { background = GradientDrawable().apply { setColor(0x40FFFFFF); cornerRadius = s.dp(1f) } }
        col.addView(sep, LinearLayout.LayoutParams(s.dpi(32f), s.dpi(2f)).apply { bottomMargin = s.dpi(12f) })
        for ((ico, act) in listOf(Ico.SHOT to 1, Ico.FLASH to 2, Ico.CAMERA to 9, Ico.LOCK to 3)) {
            val t = object : View(s) {
                override fun onDraw(c: android.graphics.Canvas) = Icons.draw(c, ico, width / 2f, height / 2f, width * 0.5f, 0xFFFFFFFF.toInt())
            }
            t.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
            t.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                close(); later(250) { s.runAction(act) }
            }
            col.addView(t, LinearLayout.LayoutParams(s.dpi(44f), s.dpi(44f)).apply { bottomMargin = s.dpi(10f) })
            items.add(t)
        }
        val scroll = ScrollView(s).apply { isVerticalScrollBarEnabled = false; addView(col) }
        col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val h = col.measuredHeight.coerceAtMost((size.y * 0.7f).toInt())
        val gw = GlassWindow(s, s.dp(30f), s.dpi(36f), 0x30FFFFFF)
        gw.content.addView(scroll, FrameLayout.LayoutParams(w, h))
        val x = if (onRight) size.x - w - s.dpi(8f) else s.dpi(8f)
        val y = ((size.y - h) / 2).coerceAtLeast(Screen.statusBar(s))
        val slide = (w + s.dpi(20f)).toFloat() * if (onRight) 1 else -1
        val fx = Motion.fx(s)
        gw.fxFrame(x, y, w, h, 0f, fx, slide, 0f, scroll)
        // tap outside closes
        gw.dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        gw.dialog.window?.decorView?.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) close(); false }
        gw.show()
        panel = gw
        handle?.visibility = View.INVISIBLE
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.dur(s, 520); interpolator = Motion.spring(s)
            addUpdateListener {
                val f = it.animatedValue as Float
                gw.fxFrame(x, y, w, h, f, fx, slide, 0f, scroll)
                Motion.cascade(items, f, s.dp(20f))
            }
            start()
        }
        frame = intArrayOf(x, y, w, h); slideX = slide; inner = scroll
    }

    private var frame = intArrayOf(0, 0, 1, 1)
    private var slideX = 0f
    private var inner: View? = null

    fun close() {
        val gw = panel ?: return
        panel = null
        val fx = Motion.fx(s)
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = Motion.dur(s, 260); interpolator = Motion.exit(s)
            addUpdateListener { gw.fxFrame(frame[0], frame[1], frame[2], frame[3], it.animatedValue as Float, fx, slideX, 0f, inner) }
            doOnEnd {
                gw.dismiss(); handle?.visibility = View.VISIBLE
            }
            start()
        }
        once = false
    }
}
