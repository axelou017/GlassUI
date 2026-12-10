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
    const val CC = "cc"
    const val NC = "nc"
    const val BANNERS = "banners"
    const val ISLAND = "island"
    const val ISLAND_ALWAYS = "island_always"
    const val VOLUME = "volume"
    const val STANDBY = "standby"
    const val LOCK_CLOCK = "lock_clock"
    const val WALL_STYLE = "wall_style"
    const val WALL_DEPTH = "wall_depth"
    const val WALL_TOUCH = "wall_touch"
    const val WALL_CLOCK = "wall_clock"

    // v2: animations
    const val ANIM = "anim"
    const val FX = "fx"
    const val CASCADE = "cascade"
    // v2: island
    const val ISLAND_Y = "island_y"
    const val ISLAND_NOTIF = "island_notif"
    const val ISLAND_TINT = "island_tint"
    // v2: lock screen
    const val LOCK_FONT = "lock_font"
    const val LOCK_LOOK = "lock_look"
    const val LOCK_COLOR = "lock_color"
    const val LOCK_SIZE = "lock_size"
    const val LOCK_POS = "lock_pos"
    const val LOCK_DATE = "lock_date"
    const val LOCK_STACK = "lock_stack"
    const val LOCK_INFO = "lock_info"
    const val WALL_SPEED = "wall_speed"
    const val UNLOCK_FX = "unlock_fx"

    private val defaults = mapOf(
        CC to true, NC to true, BANNERS to true, ISLAND to true, ISLAND_ALWAYS to false,
        VOLUME to true, STANDBY to true, LOCK_CLOCK to false,
        WALL_DEPTH to true, WALL_TOUCH to true, WALL_CLOCK to true,
        CASCADE to true, ISLAND_NOTIF to false, ISLAND_TINT to true, LOCK_STACK to false, LOCK_INFO to true
    )
    private val intDefaults = mapOf(
        ANIM to 0, FX to 0, ISLAND_Y to -4,
        LOCK_FONT to 0, LOCK_LOOK to 0, LOCK_COLOR to 0, LOCK_SIZE to 100, LOCK_POS to 125, LOCK_DATE to 0,
        WALL_SPEED to 100, UNLOCK_FX to 0
    )

    fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences("glassui", Context.MODE_PRIVATE)

    fun on(ctx: Context, key: String): Boolean = sp(ctx).getBoolean(key, defaults[key] ?: false)
    fun set(ctx: Context, key: String, v: Boolean) = sp(ctx).edit().putBoolean(key, v).apply()
    fun style(ctx: Context): Int = sp(ctx).getInt(WALL_STYLE, 0)
    fun setStyle(ctx: Context, v: Int) = sp(ctx).edit().putInt(WALL_STYLE, v).apply()
    fun int(ctx: Context, key: String): Int = sp(ctx).getInt(key, intDefaults[key] ?: 0)
    fun setInt(ctx: Context, key: String, v: Int) = sp(ctx).edit().putInt(key, v).apply()
}

/** Banner payload, either from a real notification or a demo. */
data class BannerData(
    val key: String,
    val icon: Drawable?,
    val app: String,
    val title: String,
    val text: String,
    val large: Bitmap?,
    val sbn: StatusBarNotification?,
    val action: (() -> Unit)? = null
)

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
