package com.glassui.app

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun View.dp(v: Float): Float = context.dp(v)
fun View.dpi(v: Float): Int = context.dpi(v)

fun c(hex: Long): Int = hex.toInt()

val mainHandler = Handler(Looper.getMainLooper())

fun later(ms: Long, r: () -> Unit) {
    mainHandler.postDelayed({ guard("later") { r() } }, ms)
}

object Screen {
    fun display(ctx: Context): Display =
        ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)

    fun size(ctx: Context): Point {
        val p = Point()
        @Suppress("DEPRECATION")
        display(ctx).getRealSize(p)
        return p
    }

    fun isLandscape(ctx: Context): Boolean {
        val s = size(ctx)
        return s.x > s.y
    }

    fun statusBar(ctx: Context): Int {
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        val v = if (id > 0) ctx.resources.getDimensionPixelSize(id) else 0
        return if (v > 0) v else ctx.dpi(28f)
    }

    /** Bounding box of the front camera punch-hole, in screen pixels. */
    fun cutout(ctx: Context): Rect? {
        return try {
            val r = display(ctx).cutout?.boundingRectTop
            if (r == null || r.isEmpty) null else r
        } catch (e: Exception) {
            null
        }
    }
}

object Fonts {
    fun w(weight: Int): Typeface = Typeface.create(Typeface.DEFAULT, weight, false)
    val regular: Typeface by lazy { w(400) }
    val medium: Typeface by lazy { w(500) }
    val semibold: Typeface by lazy { w(600) }
    val bold: Typeface by lazy { w(700) }
    val heavy: Typeface by lazy { w(800) }
}

fun overlayParams(w: Int, h: Int, extraFlags: Int = 0, focusable: Boolean = false): WindowManager.LayoutParams {
    var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or extraFlags
    if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    return WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setFitInsetsTypes(0)
    }
}

fun Context.text(sizeSp: Float, color: Int, face: Typeface = Fonts.regular, s: CharSequence = ""): TextView =
    TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = face
        text = s
        includeFontPadding = false
    }

/** Sends a PendingIntent coming from another app, allowing it to open its activity. */
fun sendPending(ctx: Context, pi: PendingIntent?, fill: Intent? = null): Boolean {
    if (pi == null) return false
    return try {
        val opts = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 36) {
            opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
        } else if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")
            opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        pi.send(ctx, 0, fill, null, null, null, opts.toBundle())
        true
    } catch (e: Exception) {
        false
    }
}

fun startSafe(ctx: Context, vararg intents: Intent): Boolean {
    for (i in intents) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            return true
        } catch (_: Exception) {
        }
    }
    return false
}

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
fun clamp01(v: Float) = v.coerceIn(0f, 1f)
