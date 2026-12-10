package com.glassui.app.widgets

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.widget.RemoteViews
import com.glassui.app.Fonts
import com.glassui.app.Icons
import com.glassui.app.Ico
import com.glassui.app.R
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread

class ClockWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = Widgets.clock(ctx)
}

class BatteryWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = Widgets.batteryFromSticky(ctx)
}

class CalendarWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = Widgets.calendar(ctx)
}

class WeatherWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        Widgets.weather(ctx)
        val pr = goAsync()
        Widgets.fetchWeather(ctx) { pr.finish() }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == Widgets.ACTION_REFRESH) {
            val pr = goAsync()
            Widgets.fetchWeather(ctx) { pr.finish() }
        }
    }
}

object Widgets {
    const val ACTION_REFRESH = "com.glassui.app.WEATHER_REFRESH"

    private fun ids(ctx: Context, cls: Class<*>): IntArray =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, cls))

    private fun pi(ctx: Context, req: Int, i: Intent): PendingIntent =
        PendingIntent.getActivity(ctx, req, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun updateAll(ctx: Context) {
        clock(ctx); batteryFromSticky(ctx); calendar(ctx); weather(ctx)
    }

    fun clock(ctx: Context) {
        val ids = ids(ctx, ClockWidget::class.java)
        if (ids.isEmpty()) return
        val rv = RemoteViews(ctx.packageName, R.layout.widget_clock)
        rv.setOnClickPendingIntent(R.id.root, pi(ctx, 1, Intent(AlarmClock.ACTION_SHOW_ALARMS)))
        AppWidgetManager.getInstance(ctx).updateAppWidget(ids, rv)
    }

    fun batteryFromSticky(ctx: Context) {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        battery(ctx, lvl, st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
    }

    /** iOS "Batteries" widget: a ring around the phone glyph with the percentage underneath. */
    fun battery(ctx: Context, level: Int, charging: Boolean) {
        val ids = ids(ctx, BatteryWidget::class.java)
        if (ids.isEmpty()) return
        val size = 420
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f
        val cy = size * 0.42f
        val r = size * 0.29f
        val color = when {
            level <= 20 && !charging -> 0xFFFF453A.toInt()
            charging || level > 20 -> 0xFF30D158.toInt()
            else -> 0xFFFFFFFF.toInt()
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = size * 0.07f; p.strokeCap = Paint.Cap.ROUND
        p.color = 0x33FFFFFF; c.drawCircle(cx, cy, r, p)
        p.color = color
        c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 360f * level / 100f, false, p)
        // phone glyph
        p.style = Paint.Style.STROKE; p.strokeWidth = size * 0.022f; p.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(RectF(cx - r * 0.3f, cy - r * 0.5f, cx + r * 0.3f, cy + r * 0.5f), r * 0.1f, r * 0.1f, p)
        if (charging) Icons.draw(c, Ico.BOLT, cx + r * 0.62f, cy - r * 0.62f, r * 0.6f, color)
        p.style = Paint.Style.FILL; p.typeface = Fonts.bold; p.textAlign = Paint.Align.CENTER
        p.textSize = size * 0.17f; p.color = 0xFFFFFFFF.toInt()
        c.drawText("$level %", cx, size * 0.94f, p)
        val rv = RemoteViews(ctx.packageName, R.layout.widget_battery)
        rv.setImageViewBitmap(R.id.img, b)
        rv.setOnClickPendingIntent(R.id.root, pi(ctx, 2, Intent(Intent.ACTION_POWER_USAGE_SUMMARY)))
        AppWidgetManager.getInstance(ctx).updateAppWidget(ids, rv)
    }

    fun calendar(ctx: Context) {
        val ids = ids(ctx, CalendarWidget::class.java)
        if (ids.isEmpty()) return
        val rv = RemoteViews(ctx.packageName, R.layout.widget_calendar)
        rv.setTextViewText(R.id.events, events(ctx))
        val uri = Uri.parse("content://com.android.calendar/time/" + System.currentTimeMillis())
        rv.setOnClickPendingIntent(R.id.root, pi(ctx, 3, Intent(Intent.ACTION_VIEW, uri)))
        AppWidgetManager.getInstance(ctx).updateAppWidget(ids, rv)
    }

    private fun events(ctx: Context): String {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return "Aucun événement aujourd'hui"
        }
        return try {
            val start = System.currentTimeMillis()
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59)
            }
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                android.content.ContentUris.appendId(it, start)
                android.content.ContentUris.appendId(it, cal.timeInMillis)
            }.build()
            val out = StringBuilder()
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            ctx.contentResolver.query(
                uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY),
                null, null, CalendarContract.Instances.BEGIN + " ASC"
            )?.use { cur ->
                var n = 0
                while (cur.moveToNext() && n < 3) {
                    val title = cur.getString(0) ?: continue
                    val allDay = cur.getInt(2) == 1
                    out.append(if (allDay) "● " else "● " + fmt.format(cur.getLong(1)) + " ").append(title).append('\n')
                    n++
                }
            }
            out.toString().trim().ifBlank { "Aucun événement aujourd'hui" }
        } catch (_: Exception) {
            "Aucun événement aujourd'hui"
        }
    }

    // ------------------------------------------------------------------ weather (Open-Meteo, no key)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE)

    fun weather(ctx: Context) {
        val ids = ids(ctx, WeatherWidget::class.java)
        if (ids.isEmpty()) return
        val s = sp(ctx)
        val rv = RemoteViews(ctx.packageName, R.layout.widget_weather)
        val code = s.getInt("code", -1)
        val day = s.getBoolean("day", true)
        if (code >= 0) {
            rv.setTextViewText(R.id.city, (s.getString("city", null) ?: "Ma position") + " ➤")
            rv.setTextViewText(R.id.temp, "${s.getInt("t", 0)}°")
            rv.setTextViewText(R.id.icon, emoji(code, day))
            rv.setTextViewText(R.id.cond, label(code))
            rv.setTextViewText(R.id.hilo, "H:${s.getInt("hi", 0)}°  B:${s.getInt("lo", 0)}°")
        } else {
            val hasLoc = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            rv.setTextViewText(R.id.cond, if (hasLoc) "Touchez pour charger" else "Autorise la position dans GlassUI")
        }
        val bg = when {
            code in 51..99 -> R.drawable.weather_rain
            code in 2..48 -> R.drawable.weather_cloud
            !day -> R.drawable.weather_night
            else -> R.drawable.weather_day
        }
        rv.setInt(R.id.root, "setBackgroundResource", bg)
        val refresh = Intent(ctx, WeatherWidget::class.java).setAction(ACTION_REFRESH)
        rv.setOnClickPendingIntent(R.id.root, PendingIntent.getBroadcast(ctx, 9, refresh, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        AppWidgetManager.getInstance(ctx).updateAppWidget(ids, rv)
    }

    private fun lastLocation(ctx: Context): Location? {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = ctx.getSystemService(LocationManager::class.java)
        var best: Location? = null
        for (prov in listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)) {
            try {
                val l = lm.getLastKnownLocation(prov) ?: continue
                if (best == null || l.time > best.time) best = l
            } catch (_: Exception) {
            }
        }
        return best
    }

    fun fetchWeather(ctx: Context, done: () -> Unit) {
        val app = ctx.applicationContext
        thread {
            try {
                var loc = lastLocation(app)
                if (loc == null && app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    val lock = Object()
                    try {
                        val lm = app.getSystemService(LocationManager::class.java)
                        lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, app.mainExecutor) { l ->
                            loc = l; synchronized(lock) { lock.notifyAll() }
                        }
                        synchronized(lock) { lock.wait(6000) }
                    } catch (_: Exception) {
                    }
                }
                val l = loc
                if (l != null) {
                    val url = URL(
                        "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
                            .format(Locale.US, l.latitude, l.longitude)
                    )
                    val con = url.openConnection() as HttpURLConnection
                    con.connectTimeout = 7000; con.readTimeout = 7000
                    val body = con.inputStream.bufferedReader().use { it.readText() }
                    val j = JSONObject(body)
                    val cur = j.getJSONObject("current")
                    val daily = j.getJSONObject("daily")
                    val e = sp(app).edit()
                    e.putInt("t", Math.round(cur.getDouble("temperature_2m")).toInt())
                    e.putInt("code", cur.getInt("weather_code"))
                    e.putBoolean("day", cur.optInt("is_day", 1) == 1)
                    e.putInt("hi", Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)).toInt())
                    e.putInt("lo", Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)).toInt())
                    try {
                        @Suppress("DEPRECATION")
                        val a = Geocoder(app, Locale.getDefault()).getFromLocation(l.latitude, l.longitude, 1)
                        val city = a?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
                        if (city != null) e.putString("city", city)
                    } catch (_: Exception) {
                    }
                    e.apply()
                }
            } catch (_: Exception) {
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                weather(app); done()
            }
        }
    }

    private fun label(code: Int) = when (code) {
        0 -> "Ensoleillé"
        1 -> "Plutôt dégagé"
        2 -> "Partiellement nuageux"
        3 -> "Couvert"
        45, 48 -> "Brouillard"
        51, 53, 55, 56, 57 -> "Bruine"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Pluie"
        71, 73, 75, 77, 85, 86 -> "Neige"
        95, 96, 99 -> "Orages"
        else -> "—"
    }

    fun emoji(code: Int, day: Boolean) = when (code) {
        0 -> if (day) "☀️" else "🌙"
        1, 2 -> if (day) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> "🌧️"
        71, 73, 75, 77, 85, 86 -> "❄️"
        95, 96, 99 -> "⛈️"
        else -> "🌡️"
    }
}
