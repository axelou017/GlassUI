package com.glassui.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import com.glassui.app.wallpaper.Palettes
import com.glassui.app.wallpaper.WallpaperRenderer
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** iOS StandBy: landscape, charging, locked. Swipe left/right between three faces. */
class StandbyActivity : Activity() {
    companion object {
        @Volatile
        var visible = false
        fun launch(ctx: Context) {
            startSafe(ctx, Intent(ctx, StandbyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    private val unplug = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(StandbyView(this))
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        registerReceiver(unplug, IntentFilter(Intent.ACTION_POWER_DISCONNECTED), Context.RECEIVER_EXPORTED)
    }

    override fun onResume() {
        super.onResume(); visible = true
    }

    override fun onPause() {
        visible = false; super.onPause()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(unplug)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class StandbyView(ctx: Context) : View(ctx) {
    private var page = 0
    private var dragX = 0f
    private var x0 = 0f
    private val renderer = WallpaperRenderer(ctx).also { it.palette = Palettes.all[Prefs.style(ctx).coerceIn(0, Palettes.all.size - 1)] }
    private val t0 = SystemClock.elapsedRealtime()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private val night: Boolean
        get() {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            return h >= 22 || h < 7
        }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> x0 = e.x
            MotionEvent.ACTION_MOVE -> {
                dragX = e.x - x0; invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (abs(dragX) > width * 0.15f) page = (page + if (dragX < 0) 1 else 2) % 3
                dragX = 0f; invalidate()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF000000.toInt())
        canvas.save()
        canvas.translate(dragX * 0.35f, 0f)
        when (page) {
            0 -> widgetsFace(canvas)
            1 -> bigDigits(canvas)
            else -> liquidFace(canvas)
        }
        canvas.restore()
        // page dots
        for (i in 0..2) {
            p.color = if (i == page) 0xCCFFFFFF.toInt() else 0x40FFFFFF
            canvas.drawCircle(width / 2f + (i - 1) * dp(12f), height - dp(12f), dp(3f), p)
        }
        if (night) canvas.drawColor(0x66200000)
        postInvalidateDelayed(if (page == 2) 33 else 250)
    }

    private val accent: Int get() = if (night) 0xFFFF3B30.toInt() else 0xFFFFFFFF.toInt()

    private fun widgetsFace(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val m = dp(16f)
        val half = (w - m * 3) / 2
        // left: analog clock on a glass card
        rect.set(m, m, m + half, h - m * 1.6f)
        p.color = 0xFF1C1C1E.toInt(); c.drawRoundRect(rect, dp(36f), dp(36f), p)
        val cx = rect.centerX()
        val cy = rect.centerY()
        val r = min(rect.width(), rect.height()) * 0.42f
        val cal = Calendar.getInstance()
        p.color = if (night) 0xFF5A0A0A.toInt() else 0xFFF2F2F7.toInt(); c.drawCircle(cx, cy, r, p)
        tp.color = if (night) 0xFFFF3B30.toInt() else 0xFF1C1C1E.toInt(); tp.typeface = Fonts.semibold; tp.textAlign = Paint.Align.CENTER
        tp.textSize = r * 0.17f
        for (i in 1..12) {
            val a = Math.toRadians(i * 30.0 - 90)
            c.drawText("$i", cx + (cos(a) * r * 0.78).toFloat(), cy + (sin(a) * r * 0.78).toFloat() + tp.textSize * 0.35f, tp)
        }
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        val min = cal.get(Calendar.MINUTE) + sec / 60f
        val hr = (cal.get(Calendar.HOUR) + min / 60f)
        fun hand(angleDeg: Float, len: Float, width: Float, col: Int) {
            val a = Math.toRadians(angleDeg - 90.0)
            p.color = col; p.strokeWidth = width; p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
            c.drawLine(cx, cy, cx + (cos(a) * len).toFloat(), cy + (sin(a) * len).toFloat(), p)
            p.style = Paint.Style.FILL
        }
        val dark = if (night) 0xFFFF3B30.toInt() else 0xFF1C1C1E.toInt()
        hand(hr * 30f, r * 0.5f, r * 0.07f, dark)
        hand(min * 6f, r * 0.75f, r * 0.05f, dark)
        hand(sec * 6f, r * 0.85f, r * 0.02f, 0xFFFF9500.toInt())
        p.color = 0xFFFF9500.toInt(); c.drawCircle(cx, cy, r * 0.04f, p)

        // right: calendar card
        rect.set(m * 2 + half, m, w - m, h - m * 1.6f)
        p.color = 0xFF1C1C1E.toInt(); c.drawRoundRect(rect, dp(36f), dp(36f), p)
        tp.textAlign = Paint.Align.LEFT
        tp.color = if (night) 0xFFFF3B30.toInt() else 0xFFFF453A.toInt(); tp.typeface = Fonts.bold
        tp.textSize = rect.height() * 0.09f
        val month = DateFormat.format("MMMM", cal).toString().uppercase(Locale.getDefault())
        c.drawText(month, rect.left + dp(24f), rect.top + dp(24f) + tp.textSize, tp)
        // mini month grid
        val first = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        val offset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val gx = rect.left + dp(24f)
        val gy = rect.top + dp(24f) + tp.textSize * 2.2f
        val cw = (rect.width() - dp(48f)) / 7f
        val chh = (rect.bottom - dp(18f) - gy) / 7f
        tp.textAlign = Paint.Align.CENTER; tp.typeface = Fonts.semibold; tp.textSize = chh * 0.48f
        val names = listOf("L", "M", "M", "J", "V", "S", "D")
        tp.color = 0xFF8E8E93.toInt()
        for (i in 0..6) c.drawText(names[i], gx + cw * (i + 0.5f), gy + chh * 0.6f, tp)
        val today = cal.get(Calendar.DAY_OF_MONTH)
        for (d in 1..days) {
            val idx = offset + d - 1
            val col = idx % 7
            val row = idx / 7 + 1
            val x = gx + cw * (col + 0.5f)
            val y = gy + chh * (row + 0.6f)
            if (d == today) {
                p.color = if (night) 0xFF8B0000.toInt() else 0xFFFF453A.toInt(); c.drawCircle(x, y - tp.textSize * 0.35f, chh * 0.45f, p)
                tp.color = 0xFFFFFFFF.toInt()
            } else tp.color = accent
            c.drawText("$d", x, y, tp)
        }
    }

    private fun bigDigits(c: Canvas) {
        val t = DateFormat.format(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", Calendar.getInstance()).toString()
        tp.typeface = Fonts.heavy; tp.textAlign = Paint.Align.CENTER
        tp.textSize = 100f
        tp.textSize = min(100f * width * 0.9f / tp.measureText(t), height * 0.8f)
        tp.shader = if (night) null else android.graphics.LinearGradient(0f, height * 0.1f, 0f, height * 0.9f,
            0xFFFFD60A.toInt(), 0xFFFF9F0A.toInt(), android.graphics.Shader.TileMode.CLAMP)
        tp.color = if (night) 0xFFFF3B30.toInt() else 0xFFFFFFFF.toInt()
        val fm = tp.fontMetrics
        c.drawText(t, width / 2f, height / 2f - (fm.ascent + fm.descent) / 2f, tp)
        tp.shader = null
    }

    private fun liquidFace(c: Canvas) {
        val time = (SystemClock.elapsedRealtime() - t0) / 1000f
        renderer.render(c, width, height, time, 1f, 0f, 0f, 0f, 99f, 0f, depth = true, showClock = true)
    }
}
