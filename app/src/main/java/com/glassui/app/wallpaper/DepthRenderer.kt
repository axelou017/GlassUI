package com.glassui.app.wallpaper

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.os.BatteryManager
import android.text.format.DateFormat
import com.glassui.app.Prefs
import com.glassui.app.clamp01
import com.glassui.app.dp
import com.glassui.app.lerp
import com.glassui.app.widgets.Widgets
import java.io.File
import java.util.Date
import java.util.Locale

/** Wallpaper + lock screen widget settings. */
object WallCfg {
    val DEPTH = "w_depth"
    val TILT = "w_tilt"
    val TILT_AMT = "w_tilt_amt"
    val SPATIAL = "w_spatial"
    val SCROLL = "w_scroll"
    val DIM = "w_dim"
    val HOME_BLUR = "w_home_blur"
    val FOCUS_Y = "w_focus_y"
    val VER = "w_ver"
    val UNLOCK_ZOOM = "w_unlock_zoom"

    val CLOCK = "c_on"
    val FONT = "c_font"
    val WEIGHT = "c_weight"
    val COLOR = "c_color"
    val SIZE = "c_size"
    val LOCK_Y = "c_lock_y"
    val GLASS = "c_glass"
    val DATE = "c_date"
    val W_BATTERY = "c_battery"
    val W_WEATHER = "c_weather"
    val W_ALARM = "c_alarm"
    val HOME = "c_home"
    val HOME_Y = "c_home_y"
    val HOME_SIZE = "c_home_size"
    val HOME_WIDGETS = "c_home_widgets"
    val ANIM = "c_anim"
    val ANIM_MS = "c_anim_ms"

    init {
        Prefs.register(
            mapOf(
                DEPTH to true, TILT to true, TILT_AMT to 55, SPATIAL to true, SCROLL to true, DIM to 6, HOME_BLUR to 0,
                FOCUS_Y to 50, VER to 0, UNLOCK_ZOOM to true,
                CLOCK to true, FONT to 0, WEIGHT to 600, COLOR to 0xF2FFFFFF.toInt(), SIZE to 100, LOCK_Y to 15, GLASS to false,
                DATE to true, W_BATTERY to true, W_WEATHER to true, W_ALARM to false,
                HOME to 1, HOME_Y to 7, HOME_SIZE to 42, HOME_WIDGETS to true, ANIM to 0, ANIM_MS to 750
            )
        )
    }

    val fonts = listOf("Défaut" to "sans-serif", "Condensée" to "sans-serif-condensed", "Serif" to "serif", "Mono" to "monospace", "Manuscrite" to "cursive", "Importée" to "")
    val homePos = listOf("Masquée", "En haut à gauche", "En haut au centre", "Au centre")
    val anims = listOf("Vers l'accueil", "Élastique", "Fondu", "Zoom", "Instantané")

    fun dir(ctx: Context) = File(ctx.filesDir, "wall").apply { mkdirs() }
    fun bgFile(ctx: Context) = File(dir(ctx), "bg.jpg")
    fun fillFile(ctx: Context) = File(dir(ctx), "fill.jpg")
    fun fgFile(ctx: Context) = File(dir(ctx), "fg.png")
    fun fontFile(ctx: Context) = File(dir(ctx), "font.ttf")

    fun typeface(ctx: Context): Typeface {
        val i = Prefs.int(ctx, FONT).coerceIn(0, fonts.size - 1)
        val base = if (fonts[i].second.isEmpty()) {
            try {
                Typeface.createFromFile(fontFile(ctx))
            } catch (_: Exception) {
                Typeface.DEFAULT
            }
        } else Typeface.create(fonts[i].second, Typeface.NORMAL)
        return Typeface.create(base, Prefs.int(ctx, WEIGHT).coerceIn(100, 900), false)
    }
}

/**
 * Draws the depth wallpaper: background photo, the clock and widgets, then the cut-out subject
 * on top (iOS depth effect). Layers move apart with the phone's tilt (iOS 26 spatial scene) and
 * with home-page swipes. [lock] goes from 1 (lock screen) to 0 (home) during the unlock animation.
 */
class DepthRenderer(private val ctx: Context) {
    private var bg: Bitmap? = null
    private var fill: Bitmap? = null
    private var fg: Bitmap? = null
    private var loadedVer = -1
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dim = Paint()
    private val clockP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val smallP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var face: Typeface = Typeface.DEFAULT
    private var faceKey = ""
    private val blurNode = RenderNode("bg")

    // state
    var lock = 1f
    var tiltX = 0f
    var tiltY = 0f
    var page = 0.5f
    /** Extra animation progress for the unlock (0 at start .. 1 done); used by fade / zoom styles. */
    var unlockT = 1f
    var battery = -1
    var charging = false

    fun reload() {
        val v = Prefs.int(ctx, WallCfg.VER)
        if (v == loadedVer) return
        loadedVer = v
        bg = decode(WallCfg.bgFile(ctx)); fill = decode(WallCfg.fillFile(ctx)); fg = decode(WallCfg.fgFile(ctx))
    }

    private fun decode(f: File): Bitmap? = try {
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    } catch (_: Throwable) {
        null
    }

    fun readBattery() {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
    }

    /** Centre-crop rect for a bitmap filling w x h, grown by [grow] and shifted by (sx, sy). */
    private fun place(b: Bitmap, w: Int, h: Int, grow: Float, sx: Float, sy: Float, out: RectF) {
        val sc = maxOf(w / b.width.toFloat(), h / b.height.toFloat()) * grow
        val bw = b.width * sc
        val bh = b.height * sc
        val fy = Prefs.int(ctx, WallCfg.FOCUS_Y) / 100f
        val left = (w - bw) / 2f + sx
        val top = (h - bh) * fy + sy
        out.set(left, top, left + bw, top + bh)
    }

    fun draw(c: Canvas, w: Int, h: Int) {
        reload()
        val amt = if (Prefs.on(ctx, WallCfg.TILT)) Prefs.int(ctx, WallCfg.TILT_AMT) / 100f else 0f
        val spatial = Prefs.on(ctx, WallCfg.SPATIAL)
        val scrollOn = Prefs.on(ctx, WallCfg.SCROLL)
        val margin = 0.03f + 0.09f * amt
        val unlockZoom = if (Prefs.on(ctx, WallCfg.UNLOCK_ZOOM)) 0.06f * (1f - easeOut(unlockT)) * (1f - lock) else 0f
        val grow = 1f + margin * 2 + unlockZoom
        val maxShift = w * margin
        val scroll = if (scrollOn) (0.5f - page) * maxShift * 1.2f * (1f - lock) else 0f
        val bx = tiltX * maxShift + scroll
        val by = tiltY * maxShift
        val depthK = if (spatial) 1.45f else 1f

        // ---- background
        val src = if (fg != null && spatial) fill ?: bg else bg
        if (src != null) {
            place(src, w, h, grow, bx, by, r)
            val blur = Prefs.int(ctx, WallCfg.HOME_BLUR) * (1f - lock)
            if (blur > 0.5f && c.isHardwareAccelerated) {
                blurNode.setPosition(0, 0, w, h)
                val rc = blurNode.beginRecording(w, h)
                rc.drawBitmap(src, null, r, bp)
                blurNode.endRecording()
                val rad = ctx.dp(blur)
                blurNode.setRenderEffect(RenderEffect.createBlurEffect(rad, rad, Shader.TileMode.CLAMP))
                c.drawRenderNode(blurNode)
            } else c.drawBitmap(src, null, r, bp)
        } else defaultBg(c, w, h, bx, by)
        val d = Prefs.int(ctx, WallCfg.DIM)
        if (d > 0) {
            dim.color = (d * 255 / 100) shl 24; c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), dim)
        }

        val depth = Prefs.on(ctx, WallCfg.DEPTH) && fg != null
        // ---- clock & widgets (behind the subject when depth is on)
        if (Prefs.on(ctx, WallCfg.CLOCK)) drawClock(c, w, h, bx * 1.15f, by * 1.15f, layer = if (depth) 0 else 2)

        // ---- subject
        val f = fg
        if (f != null) {
            place(f, w, h, grow, (bx - scroll) * depthK + scroll, by * depthK, r)
            c.drawBitmap(f, null, r, bp)
        }
        // widgets always stay readable over the subject
        if (Prefs.on(ctx, WallCfg.CLOCK) && depth) drawClock(c, w, h, bx * 1.15f, by * 1.15f, layer = 1)
    }

    private fun easeOut(t: Float) = 1f - (1f - clamp01(t)).let { it * it * it }

    private fun defaultBg(c: Canvas, w: Int, h: Int, sx: Float, sy: Float) {
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, w * 0.4f, h.toFloat(), intArrayOf(0xFF0B1A3A.toInt(), 0xFF3B1D6E.toInt(), 0xFF0E5E6F.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = RadialGradient(w * 0.75f + sx * 2, h * 0.3f + sy * 2, w * 0.7f, 0x66FF6FB5, 0x00FF6FB5, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = RadialGradient(w * 0.2f - sx * 2, h * 0.75f - sy * 2, w * 0.8f, 0x5530D5FF, 0x0030D5FF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    /**
     * layer 0: clock only (behind subject), 1: date + widgets only (in front), 2: everything.
     */
    private fun drawClock(c: Canvas, w: Int, h: Int, sx: Float, sy: Float, layer: Int) {
        val key = "${Prefs.int(ctx, WallCfg.FONT)}/${Prefs.int(ctx, WallCfg.WEIGHT)}/${Prefs.int(ctx, WallCfg.VER)}"
        if (key != faceKey) {
            face = WallCfg.typeface(ctx); faceKey = key
        }
        val anim = Prefs.int(ctx, WallCfg.ANIM)
        val homePos = Prefs.int(ctx, WallCfg.HOME)
        val color = Prefs.int(ctx, WallCfg.COLOR)
        val time = DateFormat.getTimeFormat(ctx).format(Date()).replace(" ", "").let {
            if (DateFormat.is24HourFormat(ctx)) it else it.replace(Regex("[aApP][mM]"), "")
        }
        val dateTxt = DateFormat.format("EEEE d MMMM", Date()).toString().replaceFirstChar { it.titlecase(Locale.getDefault()) }

        // lock layout: centred, big
        val lockSize = w * 0.25f * Prefs.int(ctx, WallCfg.SIZE) / 100f
        val lockTop = h * Prefs.int(ctx, WallCfg.LOCK_Y) / 100f
        // home layout
        val homeSize = lockSize * Prefs.int(ctx, WallCfg.HOME_SIZE) / 100f
        val homeTop = h * Prefs.int(ctx, WallCfg.HOME_Y) / 100f + ctx.dp(24f)

        // progress & visibility of each state
        val p = lock // 1 lock .. 0 home
        val lockAlpha: Float
        val homeAlpha: Float
        var move = true
        var zoom = 1f
        when {
            homePos == 0 -> { lockAlpha = p; homeAlpha = 0f; move = false }
            anim == 2 -> { lockAlpha = p; homeAlpha = 1f - p; move = false }
            anim == 3 -> { lockAlpha = p; homeAlpha = 1f - p; move = false; zoom = 1f + (1f - p) * 0.6f }
            else -> { lockAlpha = 1f; homeAlpha = 1f }
        }

        fun drawState(isLock: Boolean, t: Float, alpha: Float) {
            if (alpha <= 0.01f) return
            // t: 1 = lock geometry, 0 = home geometry
            val size = lerp(homeSize, lockSize, t) * (if (isLock) zoom else 1f)
            clockP.typeface = face
            clockP.textSize = size
            val tw = clockP.measureText(time)
            val homeLeft = when (homePos) {
                1 -> ctx.dp(26f)
                else -> (w - clockP.measureText(time) * homeSize / size) / 2f
            }
            val hTop = if (homePos == 3) h * 0.36f else homeTop
            val lockCx = w / 2f
            val homeCx = homeLeft + clockP.measureText(time) * homeSize / size / 2f
            val cx = lerp(homeCx, lockCx, t) + sx
            val top = lerp(hTop, lockTop + ctx.dp(30f), t) + sy
            val baseline = top + size * 0.86f
            val leftAligned = homePos == 1 && t < 0.5f
            if (layer != 1) drawTime(c, time, cx - tw / 2, baseline, size, color, alpha)
            if (layer != 0) {
                smallP.typeface = Typeface.create(face, 600, false)
                val ds = lerp(ctx.dp(15f), ctx.dp(19f), t)
                smallP.textSize = ds
                smallP.color = color; smallP.alpha = (alpha * 235).toInt()
                smallP.setShadowLayer(ctx.dp(4f), 0f, ctx.dp(1f), 0x40000000)
                if (Prefs.on(ctx, WallCfg.DATE)) {
                    // lock: date above the clock (iOS), home: below it
                    val dy = lerp(baseline + ds * 1.5f, top - ds * 0.4f, t)
                    smallP.textAlign = if (leftAligned) Paint.Align.LEFT else Paint.Align.CENTER
                    c.drawText(dateTxt, if (leftAligned) cx - tw / 2 + ctx.dp(2f) else cx, dy, smallP)
                }
                val showW = t > 0.5f || Prefs.on(ctx, WallCfg.HOME_WIDGETS)
                if (showW) drawWidgets(c, if (leftAligned) cx - tw / 2 else cx, lerp(baseline + ds * 2.6f, baseline + ctx.dp(22f), t), t, alpha, leftAligned)
            }
        }

        if (move) {
            // one clock travelling from the lock position to the home slot
            val t = if (anim == 4) (if (p > 0.5f) 1f else 0f) else p
            drawState(true, t, 1f)
        } else {
            drawState(true, 1f, lockAlpha)
            drawState(false, 0f, homeAlpha)
        }
    }

    private fun drawTime(c: Canvas, time: String, x: Float, baseline: Float, size: Float, color: Int, alpha: Float) {
        if (Prefs.on(ctx, WallCfg.GLASS)) {
            // liquid glass text: frosted fill, bright rim, soft shadow
            clockP.style = Paint.Style.FILL
            clockP.shader = LinearGradient(0f, baseline - size, 0f, baseline, 0x80FFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
            clockP.alpha = (alpha * 255).toInt()
            clockP.setShadowLayer(size * 0.06f, 0f, size * 0.02f, 0x33000000)
            c.drawText(time, x, baseline, clockP)
            clockP.shader = null; clockP.clearShadowLayer()
            rimP.typeface = clockP.typeface; rimP.textSize = size
            rimP.strokeWidth = size * 0.012f
            rimP.shader = LinearGradient(x, baseline - size, x + size * 2, baseline, 0xE6FFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
            rimP.alpha = (alpha * 255).toInt()
            c.drawText(time, x, baseline, rimP)
        } else {
            clockP.style = Paint.Style.FILL
            clockP.shader = null
            clockP.color = color
            clockP.alpha = (alpha * android.graphics.Color.alpha(color)).toInt()
            clockP.setShadowLayer(size * 0.05f, 0f, size * 0.015f, 0x30000000)
            c.drawText(time, x, baseline, clockP)
            clockP.clearShadowLayer()
        }
    }

    /** iOS-style round lock screen widgets: battery ring, weather, next alarm. */
    private fun drawWidgets(c: Canvas, x: Float, y: Float, t: Float, alpha: Float, left: Boolean) {
        val items = ArrayList<Int>()
        if (Prefs.on(ctx, WallCfg.W_BATTERY)) items.add(0)
        val wsp = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE)
        if (Prefs.on(ctx, WallCfg.W_WEATHER) && wsp.getInt("code", -1) >= 0) items.add(1)
        val alarm = (ctx.getSystemService(AlarmManager::class.java))?.nextAlarmClock
        if (Prefs.on(ctx, WallCfg.W_ALARM) && alarm != null) items.add(2)
        if (items.isEmpty()) return
        if (battery < 0) readBattery()
        val rad = lerp(ctx.dp(17f), ctx.dp(27f), t)
        val gap = rad * 0.6f
        val total = items.size * rad * 2 + (items.size - 1) * gap
        var cx = (if (left) x else x - total / 2) + rad
        val cy = y + rad
        for (it in items) {
            wP.style = Paint.Style.FILL; wP.shader = null
            wP.color = 0x33FFFFFF; wP.alpha = (alpha * 0x40).toInt()
            c.drawCircle(cx, cy, rad, wP)
            wP.style = Paint.Style.STROKE; wP.strokeWidth = rad * 0.06f; wP.color = 0x55FFFFFF; wP.alpha = (alpha * 0x60).toInt()
            c.drawCircle(cx, cy, rad, wP)
            smallP.textAlign = Paint.Align.CENTER
            smallP.alpha = (alpha * 255).toInt()
            when (it) {
                0 -> {
                    wP.style = Paint.Style.STROKE; wP.strokeWidth = rad * 0.16f; wP.strokeCap = Paint.Cap.ROUND
                    wP.color = if (charging) 0xFF30D158.toInt() else if (battery <= 20) 0xFFFF453A.toInt() else 0xFFFFFFFF.toInt()
                    wP.alpha = (alpha * 255).toInt()
                    r.set(cx - rad * 0.74f, cy - rad * 0.74f, cx + rad * 0.74f, cy + rad * 0.74f)
                    c.drawArc(r, -90f, 360f * battery / 100f, false, wP)
                    smallP.textSize = rad * 0.62f
                    c.drawText("$battery", cx, cy + rad * 0.22f, smallP)
                }
                1 -> {
                    smallP.textSize = rad * 0.6f
                    c.drawText(Widgets.emoji(wsp.getInt("code", 0), wsp.getBoolean("day", true)), cx, cy - rad * 0.05f, smallP)
                    smallP.textSize = rad * 0.5f
                    c.drawText("${wsp.getInt("t", 0)}°", cx, cy + rad * 0.62f, smallP)
                }
                2 -> {
                    smallP.textSize = rad * 0.42f
                    c.drawText("⏰", cx, cy - rad * 0.1f, smallP)
                    smallP.textSize = rad * 0.44f
                    c.drawText(DateFormat.getTimeFormat(ctx).format(Date(alarm!!.triggerTime)), cx, cy + rad * 0.55f, smallP)
                }
            }
            cx += rad * 2 + gap
        }
    }
}
