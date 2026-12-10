package com.glassui.app

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.PowerManager
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.glassui.app.widgets.Widgets
import kotlin.math.abs

class GlassService : AccessibilityService() {
    lateinit var wm: WindowManager
    lateinit var panels: PanelController
    var island: IslandController? = null
    var banners: BannerController? = null
        private set
    private var volume: VolumeHud? = null
    private var triggers: EdgeTriggers? = null
    private var standby: StandbyWatcher? = null
    var lockClock: LockClockOverlay? = null

    var overlayToken: android.os.IBinder? = null
    private var anchor: View? = null

    var batteryLevel = 100
    var charging = false
    private var receiverOn = false

    private val serviceKeys = setOf(Prefs.CC, Prefs.NC, Prefs.ISLAND, Prefs.ISLAND_ALWAYS, Prefs.ISLAND_Y, Prefs.VOLUME, Prefs.STANDBY, Prefs.LOCK_CLOCK)
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in serviceKeys) applyPrefs() else lockClock?.invalidate()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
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
                Intent.ACTION_POWER_CONNECTED -> {
                    charging = true
                    island?.flashCharging()
                    standby?.update()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    charging = false
                    standby?.update()
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> island?.flashRinger()
                "android.media.VOLUME_CHANGED_ACTION" -> {
                    val type = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
                    if (type == AudioManager.STREAM_MUSIC && isScreenOn) volume?.onVolumeChanged()
                }
                Intent.ACTION_USER_PRESENT -> {
                    Updater.autoCheck(this@GlassService)
                    island?.flashUnlock()
                    lockClock?.update()
                }
                Intent.ACTION_SCREEN_ON -> {
                    lockClock?.update(); standby?.update()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    panels.close(true); lockClock?.update(); island?.collapse()
                }
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> {
                    val reason = i.getStringExtra("reason")
                    if (reason != null && !panels.busyAutomating) panels.close()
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
        panels = PanelController(this)
        banners = BannerController(this)
        Prefs.sp(this).registerOnSharedPreferenceChangeListener(prefListener)
        if (!receiverOn) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
            receiverOn = true
        }
        applyPrefs()
        Updater.announceIfUpdated(this)
        later(8000) { Updater.autoCheck(this) }
        try {
            accessibilityButtonController.registerAccessibilityButtonCallback(object : android.accessibilityservice.AccessibilityButtonController.AccessibilityButtonCallback() {
                override fun onClicked(controller: android.accessibilityservice.AccessibilityButtonController) {
                    if (panels.isOpen) panels.close() else panels.open(PanelController.Kind.CC)
                }
            })
        } catch (_: Exception) {
        }
        Hub.listener?.refresh()
        Widgets.updateAll(this)
    }

    fun applyPrefs() {
        val land = Screen.isLandscape(this)
        val wantTriggers = (Prefs.on(this, Prefs.CC) || Prefs.on(this, Prefs.NC)) && !land
        triggers?.detach(); triggers = null
        if (wantTriggers) triggers = EdgeTriggers(this).also { it.attach() }

        val wantIsland = Prefs.on(this, Prefs.ISLAND) && !land
        if (wantIsland && island == null) island = IslandController(this).also { it.attach() }
        if (!wantIsland) {
            island?.detach(); island = null
        }
        island?.refresh()

        if (Prefs.on(this, Prefs.VOLUME)) {
            if (volume == null) volume = VolumeHud(this)
        } else {
            volume?.hide(); volume = null
        }

        if (Prefs.on(this, Prefs.STANDBY)) {
            if (standby == null) standby = StandbyWatcher(this)
            standby?.update()
        } else {
            standby?.stop(); standby = null
        }

        if (Prefs.on(this, Prefs.LOCK_CLOCK)) {
            if (lockClock == null) lockClock = LockClockOverlay(this)
            lockClock?.update()
        } else {
            lockClock?.hide(); lockClock = null
        }
    }

    fun showBanner(sbn: StatusBarNotification) {
        if (panels.isOpen) return
        val d = BannerData(
            sbn.key, Hub.appIcon(this, sbn.packageName), Hub.appName(this, sbn),
            Hub.title(sbn), Hub.body(sbn), Hub.largeIcon(this, sbn), sbn
        )
        val isl = island
        if (isl != null && Prefs.on(this, Prefs.ISLAND_NOTIF)) isl.flashNotif(d) else banners?.show(d)
    }

    fun showDemoIslandNotif() {
        island?.flashNotif(
            BannerData("demo", Hub.appIcon(this, packageName), "GlassUI", "Notification dans l'Island", "Touche pour ouvrir, glisse vers le haut pour fermer.", null, null)
        )
    }

    fun showDemoBanner() {
        banners?.show(
            BannerData(
                "demo", Hub.appIcon(this, packageName), "GlassUI", "Liquid Glass activé ✨",
                "Les bannières, le Control Center et la Dynamic Island sont prêts.", null, null
            )
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (panels.isOpen && !panels.busyAutomating && pkg != "com.android.systemui" && !isKeyboard(pkg)) panels.close()
        lockClock?.onForeground(pkg)
    }

    private var imePkgs: Set<String>? = null
    private fun isKeyboard(pkg: String): Boolean {
        if (imePkgs == null) imePkgs = try {
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        return imePkgs!!.contains(pkg) || pkg.contains("keyboard") || pkg.contains("inputmethod") || pkg.contains("honeyboard")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        return volume?.handleKey(event) ?: false
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        panels.close(true)
        island?.detach(); island = null
        triggers?.detach(); triggers = null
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
        if (::panels.isInitialized) panels.close(true)
        triggers?.detach(); triggers = null
        island?.detach(); island = null
        volume?.hide(); volume = null
        standby?.stop(); standby = null
        lockClock?.hide(); lockClock = null
        anchor?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        anchor = null; overlayToken = null
    }

    val isLocked: Boolean get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    val isScreenOn: Boolean get() = getSystemService(PowerManager::class.java).isInteractive

    // ---------------------------------------------------------------- Samsung quick settings automation
    /**
     * Wi-Fi / Bluetooth / mobile data / airplane cannot be toggled by normal apps.
     * We open the One UI quick panel underneath our blurred Control Center, press the
     * matching tile through accessibility, then close the panel again.
     */
    fun toggleSystemTile(keywords: List<String>, fallback: Intent, done: () -> Unit) {
        panels.busyAutomating = true
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        later(550) {
            var clicked = false
            try {
                for (w in windows) {
                    val root = w.root ?: continue
                    if (root.packageName?.toString() != "com.android.systemui") continue
                    val node = findTile(root, keywords)
                    if (node != null) {
                        var n: AccessibilityNodeInfo? = node
                        while (n != null && !n.isClickable) n = n.parent
                        if (n != null) clicked = n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        break
                    }
                }
            } catch (_: Exception) {
            }
            later(250) {
                performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                later(300) {
                    panels.busyAutomating = false
                    if (!clicked) {
                        panels.close(true)
                        startSafe(this, fallback)
                    }
                    done()
                }
            }
        }
    }

    private fun findTile(root: AccessibilityNodeInfo, keys: List<String>): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var guard = 0
        while (queue.isNotEmpty() && guard++ < 1500) {
            val n = queue.removeFirst()
            val label = ((n.contentDescription ?: "").toString() + " " + (n.text ?: "").toString()).lowercase()
            if (label.isNotBlank() && keys.any { label.startsWith(it) || label.contains(" $it") || label.contains(",$it") || label == it }) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }
}

/** Invisible strips over the status bar: left half opens notifications, right half the Control Center. */
class EdgeTriggers(private val s: GlassService) {
    private val views = ArrayList<View>()

    @SuppressLint("ClickableViewAccessibility")
    fun attach() {
        val size = Screen.size(s)
        val h = (Screen.statusBar(s) * 1.1f).toInt().coerceAtLeast(s.dpi(26f))
        val zoneW = (size.x * 0.40f).toInt()
        for (side in 0..1) {
            val isRight = side == 1
            if (isRight && !Prefs.on(s, Prefs.CC)) continue
            if (!isRight && !Prefs.on(s, Prefs.NC)) continue
            val v = View(s)
            val lp = overlayParams(zoneW, h)
            lp.x = if (isRight) size.x - zoneW else 0
            lp.y = 0
            v.tag = if (isRight) PanelController.Kind.CC else PanelController.Kind.NC
            var y0 = 0f
            var x0 = 0f
            var dragging = false
            var vt: VelocityTracker? = null
            val slop = s.dp(10f)
            v.setOnTouchListener { _, e ->
                val kind = v.tag as PanelController.Kind
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        y0 = e.rawY; x0 = e.rawX; dragging = false
                        vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        vt?.addMovement(e)
                        val dy = e.rawY - y0
                        if (!dragging && dy > slop && abs(e.rawX - x0) < dy * 1.5f) {
                            dragging = true
                            s.panels.beginDrag(kind)
                        }
                        if (dragging) s.panels.drag(dy)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        vt?.addMovement(e)
                        vt?.computeCurrentVelocity(1000)
                        val vy = vt?.yVelocity ?: 0f
                        vt?.recycle(); vt = null
                        if (dragging) s.panels.endDrag(vy)
                        dragging = false
                    }
                }
                true
            }
            try {
                s.wm.addView(v, lp)
                views.add(v)
            } catch (_: Exception) {
            }
        }
    }

    fun detach() {
        for (v in views) try {
            s.wm.removeView(v)
        } catch (_: Exception) {
        }
        views.clear()
    }
}

/** Opens StandBy when the phone is charging, locked and lying in landscape. */
class StandbyWatcher(private val s: GlassService) : SensorEventListener {
    private val sm = s.getSystemService(SensorManager::class.java)
    private var listening = false
    private var landSince = 0L
    private var cooldownUntil = 0L
    private var portraitSeen = true

    fun update() {
        val want = s.charging && s.isScreenOn
        if (want && !listening) {
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
                listening = true
            }
        } else if (!want && listening) stop()
    }

    fun stop() {
        if (listening) sm.unregisterListener(this)
        listening = false
        landSince = 0
    }

    override fun onSensorChanged(e: SensorEvent) {
        val x = e.values[0]
        val y = e.values[1]
        val z = e.values[2]
        val landscape = abs(x) > 7.5f && abs(y) < 3.5f && abs(z) < 6.5f
        if (abs(y) > 7.5f) portraitSeen = true
        val now = System.currentTimeMillis()
        if (landscape && s.isLocked && portraitSeen && now > cooldownUntil && !StandbyActivity.visible) {
            if (landSince == 0L) landSince = now
            if (now - landSince > 1500) {
                landSince = 0
                portraitSeen = false
                cooldownUntil = now + 20000
                StandbyActivity.launch(s)
            }
        } else if (!landscape) landSince = 0
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
