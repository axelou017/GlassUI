package com.glassui.app

import android.app.Notification
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.service.notification.StatusBarNotification

object Prefs {
    // general
    const val ANIM = "anim"
    const val FX = "fx"
    const val CASCADE = "cascade"

    // volume
    const val VOLUME = "volume"
    const val V_SIDE = "v_side"
    const val V_Y = "v_y"
    const val V_LEN = "v_len"
    const val V_WIDTH = "v_width"
    const val V_STYLE = "v_style"
    const val V_COLOR = "v_color"
    const val V_BLUR = "v_blur"
    const val V_TIMEOUT = "v_timeout"
    const val V_PERCENT = "v_percent"
    const val V_TICKS = "v_ticks"

    // features
    const val BACKTAP = "f_backtap"
    const val BT_DOUBLE = "f_bt_double"
    const val BT_TRIPLE = "f_bt_triple"
    const val BT_SENS = "f_bt_sens"
    const val FLIP = "f_flip"
    const val SIDEBAR = "f_sidebar"
    const val SB_APPS = "f_sb_apps"
    const val SB_SIDE = "f_sb_side"
    const val SB_Y = "f_sb_y"
    const val SHAKE_TORCH = "f_shake_torch"

    private val defaults: Map<String, Any> = mapOf(
        ANIM to 0, FX to 0, CASCADE to true,
        VOLUME to true, V_SIDE to 0, V_Y to 24, V_LEN to 180, V_WIDTH to 54, V_STYLE to 0,
        V_COLOR to 0xF2FFFFFF.toInt(), V_BLUR to 30, V_TIMEOUT to 18, V_PERCENT to false, V_TICKS to true,
        BACKTAP to false, BT_DOUBLE to 1, BT_TRIPLE to 3, BT_SENS to 50, FLIP to false,
        SIDEBAR to false, SB_SIDE to 0, SB_Y to 40, SHAKE_TORCH to false
    )

    private val extra = HashMap<String, Any>()

    /** Lets every feature declare its own defaults. */
    fun register(map: Map<String, Any>) = extra.putAll(map)

    fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences("glassui", Context.MODE_PRIVATE)

    private fun def(key: String): Any? = defaults[key] ?: extra[key]

    fun on(ctx: Context, key: String): Boolean = sp(ctx).getBoolean(key, def(key) as? Boolean ?: false)
    fun set(ctx: Context, key: String, v: Boolean) = sp(ctx).edit().putBoolean(key, v).apply()
    fun int(ctx: Context, key: String): Int = sp(ctx).getInt(key, def(key) as? Int ?: 0)
    fun setInt(ctx: Context, key: String, v: Int) = sp(ctx).edit().putInt(key, v).apply()
    fun str(ctx: Context, key: String): String = sp(ctx).getString(key, def(key) as? String ?: "") ?: ""
    fun setStr(ctx: Context, key: String, v: String) = sp(ctx).edit().putString(key, v).apply()
    fun list(ctx: Context, key: String): List<String> = str(ctx, key).split('|').filter { it.isNotBlank() }
    fun setList(ctx: Context, key: String, v: List<String>) = setStr(ctx, key, v.joinToString("|"))
}

/** In-process state shared by the accessibility service, the listener and the UI. */
object Hub {
    var service: GlassService? = null
    var listener: NotifListener? = null

    var notifications: List<StatusBarNotification> = emptyList()
        private set
    private val notifObservers = LinkedHashSet<() -> Unit>()

    var media: MediaController? = null
        private set
    private val mediaObservers = LinkedHashSet<() -> Unit>()
    var lastPlayingAt = 0L

    private val mediaCb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = fireMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (state?.state == PlaybackState.STATE_PLAYING) lastPlayingAt = System.currentTimeMillis()
            fireMedia()
        }

        override fun onSessionDestroyed() {
            setMedia(null)
        }
    }

    fun observeNotifs(f: () -> Unit) = notifObservers.add(f)
    fun unobserveNotifs(f: () -> Unit) = notifObservers.remove(f)
    fun observeMedia(f: () -> Unit) = mediaObservers.add(f)
    fun unobserveMedia(f: () -> Unit) = mediaObservers.remove(f)

    fun setNotifications(list: List<StatusBarNotification>) {
        notifications = list
        notifObservers.toList().forEach { it() }
    }

    fun setMedia(mc: MediaController?) {
        if (media?.sessionToken == mc?.sessionToken && mc != null) return
        try {
            media?.unregisterCallback(mediaCb)
        } catch (_: Exception) {
        }
        media = mc
        try {
            mc?.registerCallback(mediaCb, mainHandler)
        } catch (_: Exception) {
        }
        if (mc?.playbackState?.state == PlaybackState.STATE_PLAYING) lastPlayingAt = System.currentTimeMillis()
        fireMedia()
    }

    fun fireMedia() = mediaObservers.toList().forEach { it() }

    val isPlaying: Boolean get() = media?.playbackState?.state == PlaybackState.STATE_PLAYING

    fun mediaTitle(): String = media?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
    fun mediaArtist(): String = media?.metadata?.let {
        it.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM)
    } ?: ""

    fun mediaArt(): Bitmap? = media?.metadata?.let {
        it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
        ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }

    fun mediaDuration(): Long = media?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
    fun mediaPosition(): Long {
        val st = media?.playbackState ?: return 0L
        var pos = st.position
        if (st.state == PlaybackState.STATE_PLAYING) {
            pos += ((android.os.SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        return pos.coerceAtLeast(0L)
    }

    fun togglePlay() {
        val m = media ?: return
        if (isPlaying) m.transportControls.pause() else m.transportControls.play()
    }

    fun next() = media?.transportControls?.skipToNext()
    fun seekTo(ms: Long) = try {
        media?.transportControls?.seekTo(ms)
    } catch (_: Exception) {
    }
    fun prev() = media?.transportControls?.skipToPrevious()

    fun openMediaApp(ctx: Context) {
        val m = media ?: return
        if (!sendPending(ctx, m.sessionActivity)) {
            ctx.packageManager.getLaunchIntentForPackage(m.packageName)?.let { startSafe(ctx, it) }
        }
    }

    // --- notification helpers ---
    fun appName(ctx: Context, sbn: StatusBarNotification): String {
        return try {
            val ai = sbn.notification.extras.getParcelable("android.appInfo", android.content.pm.ApplicationInfo::class.java)
                ?: ctx.packageManager.getApplicationInfo(sbn.packageName, 0)
            ctx.packageManager.getApplicationLabel(ai).toString()
        } catch (e: Exception) {
            sbn.packageName
        }
    }

    fun appIcon(ctx: Context, pkg: String): Drawable? = try {
        ctx.packageManager.getApplicationIcon(pkg)
    } catch (e: Exception) {
        null
    }

    fun title(sbn: StatusBarNotification): String {
        val e = sbn.notification.extras
        return (e.getCharSequence(Notification.EXTRA_TITLE_BIG) ?: e.getCharSequence(Notification.EXTRA_TITLE))?.toString() ?: ""
    }

    fun body(sbn: StatusBarNotification): String {
        val e = sbn.notification.extras
        val msgs = try {
            e.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
        } catch (_: Exception) {
            null
        }
        if (msgs != null && msgs.isNotEmpty()) {
            val last = msgs.last() as? android.os.Bundle
            val t = last?.getCharSequence("text")
            if (t != null) return t.toString()
        }
        return (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT)
        ?: e.getCharSequence(Notification.EXTRA_SUB_TEXT))?.toString() ?: ""
    }

    fun largeIcon(ctx: Context, sbn: StatusBarNotification): Bitmap? = try {
        val ic = sbn.notification.getLargeIcon() ?: null
        val d = ic?.loadDrawable(ctx)
        d?.let { drawableToBitmap(it, ctx.dpi(48f)) }
    } catch (_: Exception) {
        null
    }

    fun isMedia(sbn: StatusBarNotification): Boolean {
        val t = sbn.notification.extras.getString(Notification.EXTRA_TEMPLATE) ?: ""
        return t.contains("MediaStyle")
    }

    fun isSummary(sbn: StatusBarNotification) = (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0

    fun open(ctx: Context, sbn: StatusBarNotification) {
        val ok = sendPending(ctx, sbn.notification.contentIntent)
        if (!ok) ctx.packageManager.getLaunchIntentForPackage(sbn.packageName)?.let { startSafe(ctx, it) }
        if ((sbn.notification.flags and Notification.FLAG_AUTO_CANCEL) != 0) dismiss(sbn)
    }

    fun dismiss(sbn: StatusBarNotification) {
        try {
            listener?.cancelNotification(sbn.key)
        } catch (_: Exception) {
        }
    }

    fun clearAll() {
        try {
            listener?.cancelAllNotifications()
        } catch (_: Exception) {
        }
    }
}

fun drawableToBitmap(d: Drawable, size: Int): Bitmap {
    if (d is android.graphics.drawable.BitmapDrawable && d.bitmap != null) return d.bitmap
    val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else size
    val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else size
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = android.graphics.Canvas(b)
    d.setBounds(0, 0, w, h)
    d.draw(cv)
    return b
}

fun averageColor(b: Bitmap?): Int {
    if (b == null) return 0xFFFFFFFF.toInt()
    return try {
        val sw = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        val one = Bitmap.createScaledBitmap(sw, 1, 1, true)
        val px = one.getPixel(0, 0)
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(px, hsv)
        hsv[1] = (hsv[1] * 1.4f).coerceAtMost(1f)
        hsv[2] = hsv[2].coerceAtLeast(0.75f)
        android.graphics.Color.HSVToColor(hsv)
    } catch (_: Exception) {
        0xFFFFFFFF.toInt()
    }
}
