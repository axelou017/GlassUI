package com.glassui.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.bluetooth.BluetoothManager
import android.net.wifi.WifiManager
import android.service.notification.NotificationListenerService
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

private const val BLUE = 0xFF0A84FF.toInt()
private const val GREEN = 0xFF30D158.toInt()
private const val ORANGE = 0xFFFF9F0A.toInt()
private const val RED = 0xFFFF453A.toInt()
private const val PURPLE = 0xFF5E5CE6.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

@SuppressLint("ViewConstructor")
class ControlCenterView(private val s: GlassService, private val ctrl: PanelController) : ViewGroup(s), PanelContent {
    private data class Cell(val c: Int, val r: Int, val cw: Int, val rh: Int)

    private val cells = LinkedHashMap<View, Cell>()
    private val gap = dp(14f)
    private var unit = 0f
    private var left0 = 0f
    private var top0 = 0f

    private val conn = ConnBlock(s)
    private val media = MediaTile(s) { ctrl.close() }
    private val rot = SquareTile(s, Ico.ROTLOCK, RED)
    private val torch = SquareTile(s, Ico.FLASH, ORANGE)
    private val focus = FocusTile(s)
    private val bright = VSlider(s, Ico.SUN)
    private val vol = VSlider(s, Ico.SPEAKER)
    private val timer = CircleButton(s, Ico.TIMER, ORANGE, true)
    private val calc = CircleButton(s, Ico.CALC, ORANGE, true)
    private val cam = CircleButton(s, Ico.CAMERA, WHITE, true)
    private val shot = CircleButton(s, Ico.SHOT, WHITE, true)
    private val standby = CircleButton(s, Ico.STANDBY, WHITE, true)
    private val lock = CircleButton(s, Ico.LOCK, WHITE, true)
    private val dark = CircleButton(s, Ico.MOON, PURPLE, true)
    private val oneui = CircleButton(s, Ico.GEAR, WHITE, true)

    private val audio = s.getSystemService(AudioManager::class.java)
    private val camMgr = s.getSystemService(CameraManager::class.java)
    private var torchId: String? = null
    private var torchOn = false
    private val torchCb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) {
                torchOn = enabled; torch.active = enabled
            }
        }
    }

    init {
        clipChildren = false
        add(conn, 0, 0, 2, 2)
        add(media, 2, 0, 2, 2)
        add(rot, 0, 2, 1, 1)
        add(torch, 1, 2, 1, 1)
        add(focus, 0, 3, 2, 1)
        add(bright, 2, 2, 1, 2)
        add(vol, 3, 2, 1, 2)
        add(timer, 0, 4, 1, 1)
        add(calc, 1, 4, 1, 1)
        add(cam, 2, 4, 1, 1)
        add(shot, 3, 4, 1, 1)
        add(standby, 0, 5, 1, 1)
        add(lock, 1, 5, 1, 1)
        add(dark, 2, 5, 1, 1)
        add(oneui, 3, 5, 1, 1)

        try {
            torchId = camMgr.cameraIdList.firstOrNull {
                camMgr.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            camMgr.registerTorchCallback(torchCb, mainHandler)
        } catch (_: Exception) {
        }

        wire()
        refresh()
    }

    override fun cascadeTargets(): List<View> = cells.keys.toList()

    private fun add(v: View, c: Int, r: Int, cw: Int, rh: Int) {
        cells[v] = Cell(c, r, cw, rh); addView(v)
    }

    private fun closeThen(delay: Long = 0, f: () -> Unit) {
        ctrl.close(true)
        if (delay > 0) later(delay, f) else f()
    }

    private fun needWriteSettings(): Boolean {
        if (Settings.System.canWrite(s)) return false
        closeThen {
            startSafe(s, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + s.packageName)))
        }
        return true
    }

    private fun wire() {
        // connectivity (pressed in the One UI panel behind our blur)
        conn.wire(s) { later(700) { refresh() } }

        rot.onTap {
            if (needWriteSettings()) return@onTap
            val locked = Settings.System.getInt(s.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0
            Settings.System.putInt(s.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (locked) 1 else 0)
            refresh()
        }
        torch.onTap {
            val id = torchId ?: return@onTap
            try {
                camMgr.setTorchMode(id, !torchOn)
            } catch (_: Exception) {
            }
        }
        focus.onTap {
            val l = Hub.listener
            if (l == null) {
                closeThen { startSafe(s, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                return@onTap
            }
            val on = l.currentInterruptionFilter > NotificationListenerService.INTERRUPTION_FILTER_ALL
            try {
                l.requestInterruptionFilter(if (on) NotificationListenerService.INTERRUPTION_FILTER_ALL else NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)
            } catch (_: Exception) {
            }
            focus.active = !on
            later(400) { refresh() }
        }
        focus.onHold { closeThen { startSafe(s, Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS)) } }

        bright.getter = {
            val b = Settings.System.getInt(s.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            ((b - 1).coerceAtLeast(0) / 254f).pow(1f / 2.2f)
        }
        bright.setter = { v ->
            if (Settings.System.canWrite(s)) {
                Settings.System.putInt(s.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(s.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (1 + 254f * v.pow(2.2f)).toInt().coerceIn(1, 255))
            }
        }
        bright.onStart = { !needWriteSettings() }

        vol.getter = {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
        }
        vol.setter = { v ->
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max + 0.5f).toInt(), 0)
            } catch (_: Exception) {
            }
        }

        timer.onTap {
            closeThen {
                startSafe(s, Intent(AlarmClock.ACTION_SHOW_TIMERS), Intent(AlarmClock.ACTION_SET_TIMER), Intent(AlarmClock.ACTION_SHOW_ALARMS))
            }
        }
        calc.onTap {
            closeThen {
                val sel = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
                val sam = s.packageManager.getLaunchIntentForPackage("com.sec.android.app.popupcalculator")
                if (sam != null) startSafe(s, sam, sel) else startSafe(s, sel)
            }
        }
        cam.onTap { closeThen { startSafe(s, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) } }
        shot.onTap { closeThen(500) { s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) } }
        standby.onTap { closeThen { StandbyActivity.launch(s) } }
        lock.onTap { closeThen(250) { s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) } }
        dark.onTap {
            dark.active = !dark.active
            s.toggleSystemTile(listOf("mode sombre", "mode nuit", "dark mode", "thème sombre"), Intent(Settings.ACTION_DISPLAY_SETTINGS)) {
                later(600) { refresh() }
            }
        }
        oneui.onTap { closeThen(200) { s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS) } }
    }

    override fun refresh() {
        conn.refresh(s)
        rot.active = Settings.System.getInt(s.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0
        torch.active = torchOn
        focus.active = (Hub.listener?.currentInterruptionFilter ?: 1) > NotificationListenerService.INTERRUPTION_FILTER_ALL
        dark.active = (s.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        bright.sync(); vol.sync()
        media.invalidate()
    }

    override fun dispose() {
        try {
            camMgr.unregisterTorchCallback(torchCb)
        } catch (_: Exception) {
        }
        media.dispose()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val margin = dp(22f)
        unit = min((w - 2 * margin - 3 * gap) / 4f, dp(86f))
        val gridW = unit * 4 + gap * 3
        left0 = (w - gridW) / 2f
        val gridH = unit * 6 + gap * 5
        top0 = maxOf(Screen.statusBar(s) + dp(40f), (h - gridH) * 0.38f)
        for ((v, c) in cells) {
            val cw = (c.cw * unit + (c.cw - 1) * gap).toInt()
            val ch = (c.rh * unit + (c.rh - 1) * gap).toInt()
            v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for ((v, c) in cells) {
            val x = (left0 + c.c * (unit + gap)).toInt()
            val y = (top0 + c.r * (unit + gap)).toInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
    }
}

// ------------------------------------------------------------------------------------ tiles

@SuppressLint("ViewConstructor")
class CircleButton(ctx: Context, var ico: Ico, private val activeColor: Int, private val glass: Boolean) : Tile(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var active = false
        set(v) {
            field = v; invalidate()
        }

    init {
        if (glass) background = GlassDrawable(0f, 0x30FFFFFF, ctx.dp(1.1f), circle = true)
    }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        val iconColor: Int
        if (glass) {
            if (active) {
                paint.color = WHITE; canvas.drawCircle(cx, cy, r - dp(1f), paint)
                iconColor = if (activeColor == WHITE) 0xFF1C1C1E.toInt() else activeColor
            } else iconColor = WHITE
        } else {
            paint.color = if (active) activeColor else 0x40FFFFFF
            canvas.drawCircle(cx, cy, r, paint)
            iconColor = WHITE
        }
        Icons.draw(canvas, ico, cx, cy, r * 0.95f, iconColor)
    }
}

@SuppressLint("ViewConstructor")
class SquareTile(ctx: Context, private val ico: Ico, private val activeColor: Int) : Tile(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE }
    private val rect = RectF()
    private val bg = GlassDrawable(ctx.dp(22f), 0x30FFFFFF, ctx.dp(1.1f))
    var active = false
        set(v) {
            field = v; invalidate()
        }

    init {
        background = bg
    }

    override fun onDraw(canvas: Canvas) {
        bg.radius = width * 0.28f
        if (active) {
            rect.set(dp(1f), dp(1f), width - dp(1f), height - dp(1f))
            canvas.drawRoundRect(rect, bg.radius, bg.radius, paint)
        }
        Icons.draw(canvas, ico, width / 2f, height / 2f, width * 0.42f, if (active) activeColor else WHITE)
    }
}

@SuppressLint("ViewConstructor")
class FocusTile(ctx: Context) : Tile(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold; textSize = ctx.dp(15f) }
    private val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; textSize = ctx.dp(12f) }
    private val rect = RectF()
    private val bg = GlassDrawable(ctx.dp(22f), 0x30FFFFFF, ctx.dp(1.1f))
    var active = false
        set(v) {
            field = v; invalidate()
        }

    init {
        background = bg
    }

    override fun onDraw(canvas: Canvas) {
        bg.radius = height * 0.28f
        if (active) {
            paint.color = WHITE
            rect.set(dp(1f), dp(1f), width - dp(1f), height - dp(1f))
            canvas.drawRoundRect(rect, bg.radius, bg.radius, paint)
        }
        val cr = height * 0.27f
        val cx = height * 0.5f
        paint.color = if (active) PURPLE else 0x40FFFFFF
        canvas.drawCircle(cx, height / 2f, cr, paint)
        Icons.draw(canvas, Ico.MOON, cx, height / 2f, cr * 1.0f, WHITE)
        val tx = cx + cr + dp(10f)
        tp.color = if (active) 0xFF1C1C1E.toInt() else WHITE
        sub.color = if (active) 0x991C1C1E.toInt() else 0xB3FFFFFF.toInt()
        val avail = width - tx - dp(8f)
        canvas.drawText(TextUtils.ellipsize("Concentration", tp, avail, TextUtils.TruncateAt.END).toString(), tx, height / 2f - dp(2f), tp)
        canvas.drawText(TextUtils.ellipsize(if (active) "Ne pas déranger" else "Désactivé", sub, avail, TextUtils.TruncateAt.END).toString(), tx, height / 2f + dp(14f), sub)
    }
}

/** iOS-style vertical slider: drag anywhere, fill from the bottom, rubber-band at the ends. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class VSlider(ctx: Context, private val ico: Ico) : View(ctx) {
    var getter: () -> Float = { 0.5f }
    var setter: (Float) -> Unit = {}
    var onStart: () -> Boolean = { true }
    var value = 0.5f
        private set
    private val bg = GlassDrawable(ctx.dp(24f), 0x30FFFFFF, ctx.dp(1.1f))
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2FFFFFF.toInt() }
    private val clip = Path()
    private val rect = RectF()
    private var startV = 0f
    private var y0 = 0f
    private var lastTick = -1
    private var enabledTouch = true

    init {
        background = bg
    }

    fun sync() {
        value = clamp01(try {
            getter()
        } catch (_: Exception) {
            0.5f
        })
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = width * 0.30f
        bg.radius = r
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        clip.reset(); clip.addRoundRect(rect, r, r, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(0f, height * (1f - value), width.toFloat(), height.toFloat(), fill)
        canvas.restore()
        val iy = height - width * 0.5f
        val covered = height * (1f - value) < iy - width * 0.15f
        val lvl = if (ico == Ico.SPEAKER) value else 1f
        Icons.draw(canvas, if (ico == Ico.SPEAKER && value < 0.01f) Ico.SPEAKER_OFF else ico, width / 2f, iy, width * 0.4f,
            if (covered) 0xFF3A3A3C.toInt() else WHITE, lvl)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                enabledTouch = onStart()
                if (!enabledTouch) return false
                sync(); startV = value; y0 = e.y
                animate().scaleX(1.04f).scaleY(1.02f).setDuration(120).start()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!enabledTouch) return false
                val raw = startV + (y0 - e.y) / height
                val v = clamp01(raw)
                val over = raw - v
                pivotY = if (over > 0) height.toFloat() else 0f
                scaleY = 1.02f + min(abs(over), 0.4f) * 0.12f
                if (v != value) {
                    value = v
                    setter(v)
                    val tick = (v * 16).toInt()
                    if (tick != lastTick && (v == 0f || v == 1f)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    lastTick = tick
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(OvershootInterpolator(2.5f)).start()
            }
        }
        return true
    }
}

/** 2×2 connectivity block: airplane, mobile data, Wi-Fi, Bluetooth. */
@SuppressLint("ViewConstructor")
class ConnBlock(ctx: Context) : ViewGroup(ctx) {
    val plane = CircleButton(ctx, Ico.PLANE, ORANGE, false)
    val data = CircleButton(ctx, Ico.CELL, GREEN, false)
    val wifi = CircleButton(ctx, Ico.WIFI, BLUE, false)
    val bt = CircleButton(ctx, Ico.BT, BLUE, false)
    private val bg = GlassDrawable(ctx.dp(30f), 0x30FFFFFF, ctx.dp(1.1f))

    init {
        background = bg
        addView(plane); addView(data); addView(wifi); addView(bt)
    }

    fun wire(s: GlassService, after: () -> Unit) {
        fun hook(b: CircleButton, keys: List<String>, fallback: Intent) {
            b.onTap {
                b.active = !b.active
                s.toggleSystemTile(keys, fallback, after)
            }
            b.onHold {
                s.panels.close(true); startSafe(s, fallback)
            }
        }
        hook(plane, listOf("mode avion", "mode hors-ligne", "mode hors ligne", "airplane", "flight mode"), Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
        hook(data, listOf("données mobiles", "données", "mobile data"), Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
        hook(wifi, listOf("wi-fi", "wifi", "wlan"), Intent(Settings.Panel.ACTION_WIFI))
        hook(bt, listOf("bluetooth"), Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    fun refresh(ctx: Context) {
        plane.active = Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        data.active = try {
            Settings.Global.getInt(ctx.contentResolver, "mobile_data", 1) == 1
        } catch (_: Exception) {
            false
        }
        wifi.active = try {
            ctx.getSystemService(WifiManager::class.java).isWifiEnabled
        } catch (_: Exception) {
            false
        }
        bt.active = try {
            ctx.getSystemService(BluetoothManager::class.java).adapter?.isEnabled == true
        } catch (_: Exception) {
            false
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        bg.radius = w * 0.2f
        val d = (min(w, h) * 0.36f).toInt()
        forEachChild { it.measure(MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY)) }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val d = plane.measuredWidth
        val gx = (w - 2 * d) / 3
        val gy = (h - 2 * d) / 3
        val kids = listOf(plane, data, wifi, bt)
        for ((i, v) in kids.withIndex()) {
            val x = gx + (i % 2) * (d + gx)
            val y = gy + (i / 2) * (d + gy)
            v.layout(x, y, x + d, y + d)
        }
    }
}

/** Now-playing module, used in the Control Center (square) and Notification Center (wide). */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class MediaTile(private val ctx: Context, private val onOpen: () -> Unit) : Tile(ctx) {
    private val bg = GlassDrawable(ctx.dp(30f), 0x30FFFFFF, ctx.dp(1.1f))
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold; color = WHITE; textSize = ctx.dp(15f) }
    private val artist = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; color = 0xB3FFFFFF.toInt(); textSize = ctx.dp(13f) }
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ph = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val m = Matrix()
    private var lastArt: Bitmap? = null
    private var downX = 0f
    private var downY = 0f
    private val observer: () -> Unit = { invalidate() }
    private val ticker = object : Runnable {
        override fun run() {
            if (isAttachedToWindow) {
                invalidate(); mainHandler.postDelayed(this, 1000)
            }
        }
    }

    init {
        background = bg
        Hub.observeMedia(observer)
        setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = e.x; downY = e.y
            }
            false
        }
        onTap { handleTap(downX, downY) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); mainHandler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(ticker); super.onDetachedFromWindow()
    }

    fun dispose() {
        Hub.unobserveMedia(observer)
    }

    private val wide get() = width > height * 1.6f

    private fun controlsTop(): Float = if (wide) height * 0.58f else height * 0.70f
    private fun controlsLeft(): Float = if (wide) height * 0.86f else 0f

    private fun handleTap(x: Float, y: Float) {
        if (Hub.media == null) return
        if (y > controlsTop() && x > controlsLeft()) {
            val span = (width - controlsLeft()) / 3f
            when (((x - controlsLeft()) / span).toInt().coerceIn(0, 2)) {
                0 -> Hub.prev()
                1 -> Hub.togglePlay()
                2 -> Hub.next()
            }
            postDelayed({ invalidate() }, 250)
        } else {
            onOpen()
            Hub.openMediaApp(ctx)
        }
    }

    override fun onDraw(canvas: Canvas) {
        bg.radius = if (wide) dp(26f) else width * 0.2f
        val pad = if (wide) dp(14f) else width * 0.12f
        val artSize = if (wide) height * 0.58f - pad else width * 0.30f
        rect.set(pad, pad, pad + artSize, pad + artSize)
        val art = Hub.mediaArt()
        if (art != null && !art.isRecycled) {
            if (art !== lastArt) {
                artPaint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); lastArt = art
            }
            val sc = maxOf(artSize / art.width, artSize / art.height)
            m.setScale(sc, sc); m.postTranslate(pad, pad)
            artPaint.shader?.setLocalMatrix(m)
            canvas.drawRoundRect(rect, dp(10f), dp(10f), artPaint)
        } else {
            canvas.drawRoundRect(rect, dp(10f), dp(10f), ph)
            Icons.draw(canvas, Ico.PLAY, rect.centerX(), rect.centerY(), artSize * 0.4f, 0x80FFFFFF.toInt())
        }
        val has = Hub.media != null
        val t = if (has) Hub.mediaTitle().ifBlank { "Lecture" } else "Aucune lecture"
        val a = if (has) Hub.mediaArtist() else ""
        val tx: Float
        val ty: Float
        val avail: Float
        if (wide) {
            tx = pad + artSize + dp(12f); ty = pad + dp(18f); avail = width - tx - pad
        } else {
            tx = pad; ty = pad + artSize + dp(22f); avail = width - 2 * pad
        }
        canvas.drawText(TextUtils.ellipsize(t, title, avail, TextUtils.TruncateAt.END).toString(), tx, ty, title)
        if (a.isNotBlank()) canvas.drawText(TextUtils.ellipsize(a, artist, avail, TextUtils.TruncateAt.END).toString(), tx, ty + dp(18f), artist)

        // progress (wide only)
        if (wide && has) {
            val dur = Hub.mediaDuration()
            if (dur > 0) {
                val p = (Hub.mediaPosition().toFloat() / dur).coerceIn(0f, 1f)
                val by = ty + dp(32f)
                bar.color = 0x40FFFFFF; canvas.drawRoundRect(tx, by, width - pad, by + dp(4f), dp(2f), dp(2f), bar)
                bar.color = WHITE; canvas.drawRoundRect(tx, by, tx + (width - pad - tx) * p, by + dp(4f), dp(2f), dp(2f), bar)
            }
        }
        // controls
        val cl = controlsLeft()
        val span = (width - cl) / 3f
        val cy = (controlsTop() + height) / 2f - if (wide) dp(4f) else 0f
        val ic = if (has) WHITE else 0x66FFFFFF
        val sz = if (wide) dp(30f) else width * 0.17f
        Icons.draw(canvas, Ico.PREV, cl + span * 0.5f, cy, sz, ic)
        Icons.draw(canvas, if (Hub.isPlaying) Ico.PAUSE else Ico.PLAY, cl + span * 1.5f, cy, sz * 1.15f, ic)
        Icons.draw(canvas, Ico.NEXT, cl + span * 2.5f, cy, sz, ic)
    }
}

fun roundedBitmapPaint(b: Bitmap, size: Float): Paint {
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val m = Matrix()
    val sc = maxOf(size / b.width, size / b.height)
    m.setScale(sc, sc)
    sh.setLocalMatrix(m)
    p.shader = sh
    return p
}
