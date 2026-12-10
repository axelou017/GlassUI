package com.glassui.app.wallpaper

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.glassui.app.Prefs
import com.glassui.app.Screen
import kotlin.math.min

class GlassWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = LiquidEngine()

    inner class LiquidEngine : Engine(), Choreographer.FrameCallback, SharedPreferences.OnSharedPreferenceChangeListener {
        private lateinit var renderer: WallpaperRenderer
        private var visible = false
        private var w = 0
        private var h = 0
        private var scale = 1f
        private val t0 = SystemClock.elapsedRealtime()
        private var frame = 0L

        private var clock = 0f
        private var clockTarget = 0f
        private var unlockStart = -1L
        private var touchX = 0f
        private var touchY = 0f
        private var touchAt = -100000L
        private var parallax = 0f
        private var lastLockCheck = 0L
        private var running = false

        private var depth = true
        private var touch = true
        private var showClock = true

        private val km by lazy { getSystemService(KeyguardManager::class.java) }

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_USER_PRESENT -> {
                        if (clock > 0.05f || isPreview) unlockStart = SystemClock.elapsedRealtime()
                        clockTarget = 0f
                        kick()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        if (km.isKeyguardLocked) {
                            clockTarget = 1f; unlockStart = -1
                        }
                        kick()
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        clock = 1f; clockTarget = 1f; unlockStart = -1
                    }
                    Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> kick()
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            renderer = WallpaperRenderer(this@GlassWallpaperService)
            loadPrefs()
            Prefs.sp(this@GlassWallpaperService).registerOnSharedPreferenceChangeListener(this)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            // render the liquid at ~720px wide: smooth on every Galaxy and light on the battery
            val real = Screen.size(this@GlassWallpaperService)
            scale = (760f / min(real.x, real.y)).coerceIn(0.4f, 1f)
            surfaceHolder.setFixedSize((real.x * scale).toInt(), (real.y * scale).toInt())
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
            clock = if (km.isKeyguardLocked || isPreview) 1f else 0f
            clockTarget = clock
        }

        private fun loadPrefs() {
            val ctx = this@GlassWallpaperService
            renderer.palette = Palettes.all[Prefs.style(ctx).coerceIn(0, Palettes.all.size - 1)]
            depth = Prefs.on(ctx, Prefs.WALL_DEPTH)
            touch = Prefs.on(ctx, Prefs.WALL_TOUCH)
            showClock = Prefs.on(ctx, Prefs.WALL_CLOCK)
        }

        override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
            loadPrefs(); kick()
        }

        override fun onDestroy() {
            stop()
            try {
                unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            Prefs.sp(this@GlassWallpaperService).unregisterOnSharedPreferenceChangeListener(this)
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width; h = height
            kick()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stop()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            if (v) {
                val locked = km.isKeyguardLocked || isPreview
                if (locked) {
                    clockTarget = 1f
                    if (clock < 0.5f && unlockStart < 0) clock = 0f
                } else if (unlockStart < 0) {
                    clock = 0f; clockTarget = 0f
                }
                kick()
            } else stop()
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            parallax = (xOffset - 0.5f) * w * 0.10f
            kick()
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (!touch) return
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !km.isKeyguardLocked) {
                touchX = event.x * scale; touchY = event.y * scale
                touchAt = SystemClock.elapsedRealtime()
                kick()
            }
        }

        private fun kick() {
            if (!visible || w == 0) return
            if (!running) {
                running = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

        private fun stop() {
            running = false
            Choreographer.getInstance().removeFrameCallback(this)
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!running || !visible) {
                running = false; return
            }
            val now = SystemClock.elapsedRealtime()
            if (now - lastLockCheck > 400) {
                lastLockCheck = now
                val locked = km.isKeyguardLocked || isPreview
                if (locked && unlockStart < 0) clockTarget = 1f
                if (!locked && unlockStart < 0 && clock > 0f && clockTarget > 0f) clockTarget = 0f
            }
            val unlock = if (unlockStart >= 0) ((now - unlockStart) / 1150f).coerceIn(0f, 1f) else 0f
            if (unlockStart >= 0 && unlock >= 1f) {
                unlockStart = -1; clock = 0f; clockTarget = 0f
            }
            clock += (clockTarget - clock) * 0.14f
            if (kotlin.math.abs(clockTarget - clock) < 0.003f) clock = clockTarget
            val touchT = (now - touchAt) / 1000f
            val animating = unlockStart >= 0 || touchT < 2.5f || kotlin.math.abs(clockTarget - clock) > 0.003f

            // 60 fps while something moves, ~30 fps for the slow drift
            frame++
            if (animating || frame % 2 == 0L) draw((now - t0) / 1000f, unlock, touchT)
            Choreographer.getInstance().postFrameCallback(this)
        }

        private fun draw(time: Float, unlock: Float, touchT: Float) {
            val holder = surfaceHolder
            val canvas = try {
                holder.lockHardwareCanvas()
            } catch (_: Exception) {
                null
            } ?: return
            try {
                renderer.render(
                    canvas, w, h, time, clock, unlock,
                    touchX, touchY, touchT, parallax, depth, showClock
                )
            } catch (_: Exception) {
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (_: Exception) {
                }
            }
        }
    }
}
