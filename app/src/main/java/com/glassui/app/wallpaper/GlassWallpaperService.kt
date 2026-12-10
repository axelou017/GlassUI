package com.glassui.app.wallpaper

import com.glassui.app.guard
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import android.view.animation.PathInterpolator
import com.glassui.app.Prefs
import com.glassui.app.SpringInterpolator
import kotlin.math.abs

/** "GlassUI Profondeur": photo wallpaper with depth, tilt, and the lock clock that flies to the home screen. */
class GlassWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = DepthEngine()

    inner class DepthEngine : Engine(), SensorEventListener, SharedPreferences.OnSharedPreferenceChangeListener {
        private val ctx: Context get() = this@GlassWallpaperService
        private val renderer = DepthRenderer(this@GlassWallpaperService)
        private val handler = Handler(Looper.getMainLooper())
        private var w = 0
        private var h = 0
        private var visible = false
        private val km by lazy { getSystemService(KeyguardManager::class.java) }
        private val sm by lazy { getSystemService(SensorManager::class.java) }
        private var sensorOn = false
        private var anim: ValueAnimator? = null

        // tilt filtering
        private var gx = 0f
        private var gy = 0f
        private var baseX = Float.NaN
        private var baseY = Float.NaN
        private var lastDrawTilt = Pair(0f, 0f)

        private val tick = object : Runnable {
            override fun run() {
                draw()
                val now = System.currentTimeMillis()
                handler.postDelayed(this, 60_000L - now % 60_000L + 50)
            }
        }

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = guard("wall.receiver") { receive(i) }

            private fun receive(i: Intent) {
                when (i.action) {
                    Intent.ACTION_USER_PRESENT -> unlock()
                    Intent.ACTION_SCREEN_OFF -> {
                        anim?.cancel(); renderer.lock = 1f; renderer.unlockT = 1f; draw()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        if (km.isKeyguardLocked) {
                            anim?.cancel(); renderer.lock = 1f
                        }
                        baseX = Float.NaN; draw()
                    }
                    Intent.ACTION_BATTERY_CHANGED -> {
                        renderer.readBattery(); if (visible) draw()
                    }
                    Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> draw()
                }
            }
        }

        private fun lockOnly(): Boolean = try {
            wallpaperFlags == android.app.WallpaperManager.FLAG_LOCK
        } catch (_: Throwable) {
            false
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)
            renderer.lock = if (isPreview) 1f else if (km.isKeyguardLocked) 1f else 0f
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
            Prefs.sp(ctx).registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
            Prefs.sp(ctx).unregisterOnSharedPreferenceChangeListener(this)
            sensors(false); handler.removeCallbacksAndMessages(null)
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) = guard("wall.pref") { pref(key) }

        private fun pref(key: String?) {
            if (key == null || key.startsWith("w_") || key.startsWith("c_")) {
                sensors(visible); draw()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width; h = height; draw()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            draw()
        }

        override fun onVisibilityChanged(v: Boolean) = guard("wall.visibility") { visibility(v) }

        private fun visibility(v: Boolean) {
            visible = v
            if (v) {
                if (lockOnly() || (km.isKeyguardLocked && anim?.isRunning != true)) renderer.lock = 1f
                baseX = Float.NaN
                draw(); handler.removeCallbacks(tick); handler.post(tick)
            } else handler.removeCallbacks(tick)
            sensors(v)
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            renderer.page = xOffset
            guard("wall.offsets") { draw() }
        }

        private fun unlock() {
            if (lockOnly()) return
            anim?.cancel()
            val style = Prefs.int(ctx, WallCfg.ANIM)
            val from = renderer.lock
            if (style == 4) {
                renderer.lock = 0f; renderer.unlockT = 1f; draw(); return
            }
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Prefs.int(ctx, WallCfg.ANIM_MS).coerceIn(250, 2000).toLong()
                interpolator = when (style) {
                    1 -> SpringInterpolator(0.45f)
                    2, 3 -> PathInterpolator(0.3f, 0f, 0.2f, 1f)
                    else -> SpringInterpolator(0.82f)
                }
                startDelay = 80
                addUpdateListener {
                    val t = it.animatedValue as Float
                    renderer.lock = from * (1f - t)
                    renderer.unlockT = t
                    draw()
                }
                start()
            }
        }

        private fun sensors(on: Boolean) {
            val want = on && Prefs.on(ctx, WallCfg.TILT)
            if (want && !sensorOn) {
                val s = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (s != null) {
                    sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME); sensorOn = true
                }
            } else if (!want && sensorOn) {
                sm.unregisterListener(this); sensorOn = false
                renderer.tiltX = 0f; renderer.tiltY = 0f
            }
        }

        private val rot = FloatArray(9)
        private val ori = FloatArray(3)

        override fun onSensorChanged(e: SensorEvent) = guard("GlassWallpaperService.sensor") { sensorSafe(e) }
        private fun sensorSafe(e: SensorEvent) {
            val rx: Float
            val ry: Float
            if (e.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                SensorManager.getOrientation(rot, ori)
                rx = ori[2] // roll: left / right
                ry = ori[1] // pitch: forward / back
            } else {
                rx = -e.values[0] / 9.81f; ry = e.values[1] / 9.81f
            }
            if (baseX.isNaN()) {
                baseX = rx; baseY = ry
            }
            // the neutral position follows how you hold the phone, slowly
            baseX += (rx - baseX) * 0.012f
            baseY += (ry - baseY) * 0.012f
            val tx = ((rx - baseX) / 0.35f).coerceIn(-1f, 1f)
            val ty = ((ry - baseY) / 0.35f).coerceIn(-1f, 1f)
            gx += (tx - gx) * 0.18f
            gy += (ty - gy) * 0.18f
            renderer.tiltX = -gx
            renderer.tiltY = gy
            if (abs(gx - lastDrawTilt.first) > 0.004f || abs(gy - lastDrawTilt.second) > 0.004f) {
                lastDrawTilt = Pair(gx, gy); draw()
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

        private fun draw() {
            if (w == 0 || h == 0) return
            val holder = surfaceHolder ?: return
            val c = try {
                holder.lockHardwareCanvas()
            } catch (_: Exception) {
                null
            } ?: return
            try {
                renderer.draw(c, w, h)
            } catch (_: Throwable) {
            } finally {
                try { holder.unlockCanvasAndPost(c) } catch (_: Exception) {}
            }
        }
    }
}
