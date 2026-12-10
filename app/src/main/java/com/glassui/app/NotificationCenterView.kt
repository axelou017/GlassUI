package com.glassui.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.graphics.Outline
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class NotificationCenterView(private val s: GlassService, private val ctrl: PanelController) : FrameLayout(s), PanelContent {
    private val scroll = ScrollView(s)
    private val list = LinearLayout(s)
    private val dateTv = s.text(19f, 0xE6FFFFFF.toInt(), Fonts.semibold)
    private val timeTv = s.text(92f, 0xF2FFFFFF.toInt(), Fonts.heavy)
    private val cards = LinearLayout(s)
    private var replying = false
    private val observer: () -> Unit = { if (!replying) rebuild() }
    private var hadMedia = Hub.media != null
    private val mediaObserver: () -> Unit = {
        val has = Hub.media != null
        if (has != hadMedia && !replying) rebuild()
    }
    private val clock = object : Runnable {
        override fun run() {
            updateClock(); mainHandler.postDelayed(this, 1000L * (60 - (System.currentTimeMillis() / 1000) % 60))
        }
    }

    init {
        list.orientation = LinearLayout.VERTICAL
        val side = dpi(12f)
        list.setPadding(side, Screen.statusBar(s) + dpi(26f), side, dpi(120f))
        list.clipChildren = false
        list.clipToPadding = false

        // lock-screen style header
        dateTv.gravity = Gravity.CENTER_HORIZONTAL
        timeTv.gravity = Gravity.CENTER_HORIZONTAL
        timeTv.setShadowLayer(dp(14f), 0f, dp(2f), 0x33000000)
        timeTv.letterSpacing = -0.02f
        list.addView(dateTv, LinearLayout.LayoutParams(-1, -2))
        list.addView(timeTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(2f); bottomMargin = dpi(22f) })
        list.setOnClickListener { ctrl.close() }
        dateTv.setOnClickListener { ctrl.close() }
        timeTv.setOnClickListener { ctrl.close() }

        cards.orientation = LinearLayout.VERTICAL
        list.addView(cards, LinearLayout.LayoutParams(-1, -2))

        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_ALWAYS
        scroll.isFillViewport = true
        scroll.clipChildren = false
        scroll.addView(list, LayoutParams(-1, -2))
        addView(scroll, LayoutParams(-1, -1))

        // home-indicator style handle (swipe up from here closes)
        val handle = View(s)
        handle.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(3f); setColor(0xCCFFFFFF.toInt())
        }
        addView(handle, LayoutParams(dpi(134f), dpi(5f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dpi(10f) })

        Hub.observeNotifs(observer)
        Hub.observeMedia(mediaObserver)
        mainHandler.post(clock)
        rebuild()
    }

    override fun cascadeTargets(): List<View> {
        val out = arrayListOf<View>(dateTv, timeTv)
        for (i in 0 until minOf(cards.childCount, 10)) out.add(cards.getChildAt(i))
        return out
    }

    private fun updateClock() {
        val now = Date()
        val is24 = DateFormat.is24HourFormat(s)
        timeTv.text = DateFormat.format(if (is24) "HH:mm" else "h:mm", now)
        dateTv.text = DateFormat.format("EEEE d MMMM", now).toString().replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

    override fun dispose() {
        Hub.unobserveNotifs(observer)
        Hub.unobserveMedia(mediaObserver)
        mainHandler.removeCallbacks(clock)
        disposeTiles()
    }

    private fun disposeTiles() {
        for (i in 0 until cards.childCount) (cards.getChildAt(i) as? MediaTile)?.dispose()
    }

    private fun rebuild() {
        disposeTiles()
        cards.removeAllViews()
        hadMedia = Hub.media != null
        val gap = dpi(10f)
        if (Hub.media != null) {
            val mt = MediaTile(s) { ctrl.close() }
            cards.addView(mt, LinearLayout.LayoutParams(-1, dpi(132f)).apply { bottomMargin = gap })
            mt.tag = "media"
        }
        val ns = Hub.notifications
        if (ns.isNotEmpty()) {
            val header = LinearLayout(s).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val t = s.text(20f, 0xFFFFFFFF.toInt(), Fonts.bold, "Notifications")
            header.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            val clear = CircleButton(s, Ico.CLOSE, 0xFFFFFFFF.toInt(), true)
            clear.onTap {
                Hub.clearAll()
                for (i in 0 until cards.childCount) {
                    val v = cards.getChildAt(i)
                    if (v is NotifCard) v.animate().translationX(width.toFloat()).alpha(0f).setStartDelay(i * 30L).setDuration(220).start()
                }
            }
            header.addView(clear, LinearLayout.LayoutParams(dpi(32f), dpi(32f)))
            cards.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap; leftMargin = dpi(6f); rightMargin = dpi(2f) })
            for (sbn in ns.take(60)) {
                cards.addView(NotifCard(s, sbn, ctrl) { r -> replying = r; if (!r) rebuild() }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap })
            }
        } else {
            val empty = s.text(16f, 0x99FFFFFF.toInt(), Fonts.medium, if (Hub.listener == null) "Active « Accès aux notifications » dans GlassUI" else "Aucune notification")
            empty.gravity = Gravity.CENTER
            empty.setPadding(0, dpi(40f), 0, 0)
            empty.setOnClickListener {
                if (Hub.listener == null) {
                    ctrl.close(true)
                    startSafe(s, Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } else ctrl.close()
            }
            cards.addView(empty, LinearLayout.LayoutParams(-1, -2))
        }
    }
}

/** One notification: glass card, tap to open, swipe sideways to dismiss, inline reply. */
@SuppressLint("ViewConstructor")
class NotifCard(
    private val s: GlassService,
    private val sbn: StatusBarNotification,
    private val ctrl: PanelController,
    private val onReplyState: (Boolean) -> Unit
) : LinearLayout(s) {
    private val slop = ViewConfiguration.get(s).scaledTouchSlop.toFloat()
    private var x0 = 0f
    private var y0 = 0f
    private var swiping = false
    private var downInside = false
    private val clearable = sbn.isClearable

    init {
        orientation = VERTICAL
        background = GlassDrawable(dp(22f), 0x38FFFFFF, dp(1.1f))
        setPadding(dpi(14f), dpi(12f), dpi(14f), dpi(12f))
        clipToOutline = false

        val row = LinearLayout(s).apply { orientation = HORIZONTAL; gravity = Gravity.TOP }
        val icon = ImageView(s).apply {
            setImageDrawable(Hub.appIcon(s, sbn.packageName))
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = roundOutline(dp(9f))
            clipToOutline = true
        }
        row.addView(icon, LayoutParams(dpi(38f), dpi(38f)).apply { rightMargin = dpi(11f); topMargin = dpi(1f) })

        val col = LinearLayout(s).apply { orientation = VERTICAL }
        val head = LinearLayout(s).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = Hub.title(sbn).ifBlank { Hub.appName(s, sbn) }
        head.addView(s.text(15f, 0xFFFFFFFF.toInt(), Fonts.semibold, title).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(0, -2, 1f))
        val ago = DateUtils.getRelativeTimeSpanString(sbn.postTime, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
        head.addView(s.text(12f, 0x99FFFFFF.toInt(), Fonts.regular, if (System.currentTimeMillis() - sbn.postTime < 60000) "maintenant" else ago).apply {
            setPadding(dpi(8f), 0, 0, 0)
        })
        col.addView(head)
        val body = Hub.body(sbn)
        if (body.isNotBlank()) {
            col.addView(s.text(14.5f, 0xE6FFFFFF.toInt(), Fonts.regular, body).apply {
                maxLines = 4; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(dp(2f), 1f)
            }, LayoutParams(-1, -2).apply { topMargin = dpi(3f) })
        }
        row.addView(col, LayoutParams(0, -2, 1f))
        Hub.largeIcon(s, sbn)?.let { b ->
            if (sbn.notification.extras.getCharSequence(Notification.EXTRA_TEMPLATE)?.contains("Messaging") != true) {
                val iv = ImageView(s).apply {
                    setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP
                    outlineProvider = roundOutline(dp(8f)); clipToOutline = true
                }
                row.addView(iv, LayoutParams(dpi(40f), dpi(40f)).apply { leftMargin = dpi(10f) })
            }
        }
        addView(row)

        val actions = sbn.notification.actions
        if (actions != null && actions.isNotEmpty()) {
            val ar = LinearLayout(s).apply { orientation = HORIZONTAL }
            for (a in actions.take(3)) {
                val isReply = a.remoteInputs?.isNotEmpty() == true
                val pill = s.text(13.5f, 0xFFFFFFFF.toInt(), Fonts.semibold, (a.title ?: "").toString()).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    background = GlassDrawable(dp(15f), 0x26FFFFFF, dp(1f))
                    setPadding(dpi(10f), 0, dpi(10f), 0)
                }
                pill.setOnClickListener {
                    if (isReply) showReply(a) else {
                        sendPending(s, a.actionIntent)
                        if (a.title?.toString()?.isNotBlank() == true) animate().alpha(0.5f).setDuration(150).start()
                    }
                }
                ar.addView(pill, LayoutParams(0, dpi(32f), 1f).apply { rightMargin = dpi(6f) })
            }
            addView(ar, LayoutParams(-1, -2).apply { topMargin = dpi(10f) })
        }
    }

    private fun showReply(a: Notification.Action) {
        onReplyState(true)
        val box = LinearLayout(s).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val et = EditText(s).apply {
            hint = "Répondre…"
            setHintTextColor(0x80FFFFFF.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            background = GlassDrawable(dp(18f), 0x26FFFFFF, dp(1f))
            setPadding(dpi(14f), dpi(8f), dpi(14f), dpi(8f))
            imeOptions = EditorInfo.IME_ACTION_SEND
            isSingleLine = true
        }
        val send = CircleButton(s, Ico.PLAY, 0xFF0A84FF.toInt(), false).apply { active = true }
        fun doSend() {
            val txt = et.text.toString()
            if (txt.isBlank()) return
            val ri = a.remoteInputs
            val intent = Intent()
            val bundle = Bundle()
            for (r in ri) bundle.putCharSequence(r.resultKey, txt)
            RemoteInput.addResultsToIntent(ri, intent, bundle)
            sendPending(s, a.actionIntent, intent)
            s.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(et.windowToken, 0)
            onReplyState(false)
        }
        send.onTap { doSend() }
        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) {
                doSend(); true
            } else false
        }
        box.addView(et, LayoutParams(0, -2, 1f))
        box.addView(send, LayoutParams(dpi(36f), dpi(36f)).apply { leftMargin = dpi(8f) })
        addView(box, LayoutParams(-1, -2).apply { topMargin = dpi(10f) })
        et.requestFocus()
        et.postDelayed({ s.getSystemService(InputMethodManager::class.java).showSoftInput(et, 0) }, 150)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX; y0 = e.rawY; swiping = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - x0
                if (abs(dx) > slop && abs(dx) > abs(e.rawY - y0) * 1.3f) {
                    swiping = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX; y0 = e.rawY; swiping = false; downInside = true
                isPressed = true
                animate().scaleX(0.98f).scaleY(0.98f).setDuration(90).start()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - x0
                if (!swiping && abs(dx) > slop && abs(dx) > abs(e.rawY - y0)) {
                    swiping = true; parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (abs(e.rawY - y0) > slop && !swiping) downInside = false
                if (swiping) {
                    translationX = if (clearable) dx else dx * 0.25f
                    alpha = 1f - (abs(translationX) / width).coerceIn(0f, 0.7f)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                animate().scaleX(1f).scaleY(1f).setDuration(200).start()
                if (swiping) {
                    if (clearable && abs(translationX) > width * 0.33f) {
                        val dir = if (translationX > 0) 1 else -1
                        animate().translationX(dir * width * 1.1f).alpha(0f).setDuration(180).withEndAction {
                            Hub.dismiss(sbn)
                        }.start()
                    } else animate().translationX(0f).alpha(1f).setDuration(250).start()
                } else if (downInside && e.actionMasked == MotionEvent.ACTION_UP) {
                    ctrl.close()
                    Hub.open(s, sbn)
                }
                swiping = false
            }
        }
        return true
    }
}

fun roundOutline(r: Float): ViewOutlineProvider = object : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
        outline.setRoundRect(0, 0, view.width, view.height, r)
    }
}

@Suppress("unused")
private fun ViewGroup.noop() = Unit

@Suppress("unused")
private fun TextView.noop() = Unit
