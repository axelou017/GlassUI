package com.glassui.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Path
import android.media.AudioManager
import android.os.BatteryManager
import android.os.PowerManager
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.glassui.app.widgets.Widgets

class GlassService : AccessibilityService() {
    lateinit var wm: WindowManager
    private var volume: VolumeHud? = null
    var dock: DockController? = null
        private set
    var sidebar: Sidebar? = null
        private set
    private var sensors: MotionWatcher? = null

    var overlayToken: android.os.IBinder? = null
    private var anchor: View? = null

    var batteryLevel = 100
    var charging = false
    private var receiverOn = false

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> guard("service.pref.$key") { onPref(key) } }

    private fun onPref(key: String?) {
        if (key == null) applyPrefs() else when {
            key.startsWith("d_") -> dock?.rebuild()
            key.startsWith("f_sb") -> applySidebar()
            key == Prefs.VOLUME -> applyPrefs()
            key.startsWith("f_") -> applySensors()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) = guard("service.receiver.${i.action}") { receive(ctx, i) }

        private fun receive(ctx: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val newLevel = if (lvl >= 0) lvl * 100 / scale else batteryLevel
                    val ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                    val changed = newLevel != batteryLevel || ch != charging
                    batteryLevel = newLevel; charging = ch
                    if (changed) Widgets.battery(ctx, batteryLevel, charging)
                }
                "android.media.VOLUME_CHANGED_ACTION" -> {
                    val type = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
                    if (type == AudioManager.STREAM_MUSIC && isScreenOn) volume?.onVolumeChanged()
                }
                Intent.ACTION_USER_PRESENT -> {
                    Updater.autoCheck(this@GlassService)
                    dock?.evaluateSoon(); sensors?.update()
                }
                Intent.ACTION_SCREEN_ON -> {
                    sensors?.update(); dock?.evaluateSoon()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    dock?.hide(true); sidebar?.close(); sensors?.update()
                }
                Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Widgets.updateAll(ctx)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Hub.service = this
        wm = getSystemService(WindowManager::class.java)
        // a 1px invisible anchor: adding it makes the system hand us the overlay token
        if (anchor == null) {
            val v = View(this)
            val lp = overlayParams(1, 1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            try {
                wm.addView(v, lp); anchor = v; overlayToken = lp.token
            } catch (_: Exception) {
            }
        }
        Prefs.sp(this).registerOnSharedPreferenceChangeListener(prefListener)
        if (!receiverOn) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
            receiverOn = true
        }
        guard("service.applyPrefs") { applyPrefs() }
        guard("service.announce") { Updater.announceIfUpdated(this) }
        later(8000) { Updater.autoCheck(this) }
        guard("service.widgets") { Widgets.updateAll(this) }
    }

    fun applyPrefs() {
        if (Prefs.on(this, Prefs.VOLUME)) {
            if (volume == null) volume = VolumeHud(this)
        } else {
            volume?.hide(); volume = null
        }
        guard("dock.rebuild") {
            if (dock == null) dock = DockController(this)
            dock?.rebuild()
        }
        guard("sidebar") { applySidebar() }
        guard("sensors") { applySensors() }
    }

    private fun applySidebar() {
        sidebar?.detach(); sidebar = null
        if (Prefs.on(this, Prefs.SIDEBAR) && !Screen.isLandscape(this)) sidebar = Sidebar(this).also { it.attach() }
    }

    private fun applySensors() {
        val want = Prefs.on(this, Prefs.BACKTAP) || Prefs.on(this, Prefs.FLIP) || Prefs.on(this, Prefs.SHAKE_TORCH)
        if (want && sensors == null) sensors = MotionWatcher(this)
        if (!want) {
            sensors?.stop(); sensors = null
        }
        sensors?.update()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        guard("dock.event") { dock?.onEvent(event) }
        guard("sidebar.event") {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.packageName?.toString() != packageName) sidebar?.close()
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = guard("volume.key", false) { volume?.handleKey(event) ?: false }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        guard("service.config") { dock?.hide(true) }
        later(300) { applyPrefs() }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        if (Hub.service === this) Hub.service = null
        try {
            Prefs.sp(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        } catch (_: Exception) {
        }
        if (receiverOn) {
            try {
                unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            receiverOn = false
        }
        volume?.hide(); volume = null
        dock?.hide(true); dock = null
        sidebar?.detach(); sidebar = null
        sensors?.stop(); sensors = null
        anchor?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        anchor = null; overlayToken = null
    }

    val isLocked: Boolean get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    val isScreenOn: Boolean get() = getSystemService(PowerManager::class.java).isInteractive

    /** Replays a swipe on whatever is under our overlay (e.g. open the app drawer from the dock). */
    fun swipe(x: Float, y0: Float, y1: Float, ms: Long = 220) {
        try {
            val p = Path().apply { moveTo(x, y0); lineTo(x, y1.coerceAtLeast(1f)) }
            dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, ms)).build(), null, null)
        } catch (_: Exception) {
        }
    }

    /** Actions shared by Back Tap and the sidebar. */
    fun runAction(a: Int) {
        Actions.run(this, a)
    }
}
