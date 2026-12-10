package com.glassui.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.glassui.app.wallpaper.Palettes
import com.glassui.app.wallpaper.WallpaperRenderer
import kotlin.math.abs

/**
 * Live preview of the wallpaper + lock screen. In editor mode the texts can be dragged
 * around (they snap to the centre), and the unlock animation can be played.
 */
@SuppressLint("ClickableViewAccessibility")
class PreviewView(ctx: Context) : View(ctx) {
    val renderer = WallpaperRenderer(ctx)
    private val t0 = SystemClock.elapsedRealtime()
    private var running = false
    private val fadeP = Paint()
    private var touchX = 0f
    private var touchY = 0f
    private var touchAt = -100000L

    var fade = true
    var locked = true
        set(v) {
            field = v; clock = if (v) 1f else 0f; invalidate()
        }
    var editable = false
    var onSelect: ((String) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null
    var selected: String? = null

    private var clock = 1f
    private var unlockStart = -1L

    // drag state
    private var dragId: String? = null
    private var sx = 0
    private var sy = 0
    private var x0 = 0f
    private var y0 = 0f
    private var moved = false
    private var snapped = false
    private val selP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = ctx.dp(1.5f); color = 0xCCFFFFFF.toInt()
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(ctx.dp(6f), ctx.dp(5f)), 0f)
    }
    private val guideP = Paint().apply { color = 0x66FFD60A; strokeWidth = ctx.dp(1f) }

    fun setStyle(i: Int) {
        renderer.palette = Palettes.all[i.coerceIn(0, Palettes.all.size - 1)]; invalidate()
    }

    fun start() {
        running = true; invalidate()
    }

    fun stop() {
        running = false
    }

    fun playUnlock() {
        clock = 1f
        unlockStart = SystemClock.elapsedRealtime()
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = e.x; touchY = e.y; touchAt = SystemClock.elapsedRealtime()
                moved = false; snapped = false
                if (!editable) return false
                dragId = if (locked) renderer.hit(e.x, e.y, dp(14f)) else null
                x0 = e.x; y0 = e.y
                dragId?.let {
                    sx = LockConfig.int(context, "${it}_x"); sy = LockConfig.int(context, "${it}_y")
                    selected = it
                    parent?.requestDisallowInterceptTouchEvent(true)
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val id = dragId ?: return true
                val dx = e.x - x0
                val dy = e.y - y0
                if (!moved && abs(dx) + abs(dy) > dp(6f)) moved = true
                if (!moved) return true
                var nx = (sx + dx / width * 1000f).toInt().coerceIn(0, 1000)
                val ny = (sy + dy / height * 1000f).toInt().coerceIn(-50, 980)
                if (abs(nx - 500) < 14) {
                    nx = 500
                    if (!snapped) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    snapped = true
                } else snapped = false
                Prefs.sp(context).edit().putInt("${id}_x", nx).putInt("${id}_y", ny).apply()
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val id = dragId
                dragId = null
                if (id != null) onSelect?.invoke(id)
                else if (editable) onEmptyTap?.invoke()
                snapped = false
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragId = null; snapped = false
            }
        }
        return editable
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.elapsedRealtime()
        val time = (now - t0) / 1000f
        renderer.palette = Palettes.all[Prefs.style(context).coerceIn(0, Palettes.all.size - 1)]
        var unlock = 0f
        if (unlockStart >= 0) {
            val t = (now - unlockStart) / 1150f
            when {
                t < 1f -> unlock = t
                t < 2f -> clock = 0f
                else -> {
                    clock = ((t - 2f) / 0.5f).coerceAtMost(1f)
                    if (clock >= 1f) unlockStart = -1
                }
            }
        }
        val c = if (locked) clock else 0f
        renderer.render(canvas, width, height, time, c, unlock, touchX, touchY, (now - touchAt) / 1000f, 0f,
            Prefs.on(context, Prefs.WALL_DEPTH), Prefs.on(context, Prefs.WALL_CLOCK))
        if (editable && locked && unlockStart < 0) {
            selected?.let { renderer.bounds[it] }?.let { r ->
                if (!r.isEmpty) canvas.drawRoundRect(r.left - dp(6f), r.top - dp(4f), r.right + dp(6f), r.bottom + dp(4f), dp(12f), dp(12f), selP)
            }
            if (dragId != null && snapped) canvas.drawLine(width / 2f, 0f, width / 2f, height.toFloat(), guideP)
        }
        if (fade) {
            fadeP.shader = LinearGradient(0f, height * 0.38f, 0f, height * 0.62f, 0x00000000, 0xE6000000.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, height * 0.38f, width.toFloat(), height.toFloat(), fadeP)
        }
        if (running) postInvalidateOnAnimation()
    }
}
