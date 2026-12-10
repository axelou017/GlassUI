package com.glassui.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.BatteryManager
import android.provider.OpenableColumns
import android.text.format.DateFormat
import com.glassui.app.widgets.Widgets
import java.io.File
import java.util.Date
import java.util.Locale

// =====================================================================================  FONTS

object LockFonts {
    class F(val name: String, val family: String)

    val builtins = listOf(
        F("Pro", "sans-serif"),
        F("Serif", "serif"),
        F("Condensée", "sans-serif-condensed"),
        F("Mono", "monospace"),
        F("Machine", "serif-monospace"),
        F("Manuscrite", "cursive"),
        F("Fun", "casual"),
        F("Capitales", "sans-serif-smallcaps")
    )
    const val CUSTOM = 100

    private val cache = HashMap<String, Typeface>()

    fun dir(ctx: Context) = File(ctx.filesDir, "fonts").apply { mkdirs() }

    fun customs(ctx: Context): List<File> =
        dir(ctx).listFiles()?.filter { it.extension.lowercase() in setOf("ttf", "otf") }?.sortedBy { it.name.lowercase() } ?: emptyList()

    /** All fonts as (index, name): built-ins, then the imported files. */
    fun all(ctx: Context): List<Pair<Int, String>> =
        builtins.mapIndexed { i, f -> i to f.name } + customs(ctx).mapIndexed { i, f -> (CUSTOM + i) to f.nameWithoutExtension.take(14) }

    fun typeface(ctx: Context, font: Int, weight: Int): Typeface {
        val w = weight.coerceIn(100, 900)
        val file = if (font >= CUSTOM) customs(ctx).getOrNull(font - CUSTOM) else null
        val key = "$font:$w:${file?.lastModified() ?: 0}"
        cache[key]?.let { return it }
        val tf = if (file != null) {
            try {
                Typeface.Builder(file).setFontVariationSettings("'wght' $w").setWeight(w).build()
            } catch (_: Exception) {
                try {
                    Typeface.createFromFile(file)
                } catch (_: Exception) {
                    Typeface.DEFAULT
                }
            }
        } else {
            val fam = builtins.getOrNull(font) ?: builtins[0]
            Typeface.create(Typeface.create(fam.family, Typeface.NORMAL), w, false)
        }
        cache[key] = tf
        return tf
    }

    /** Copies a .ttf/.otf picked by the user. Returns the new font index or -1. */
    fun import(ctx: Context, uri: Uri): Int {
        return try {
            var name = "police"
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0) ?: name
            }
            var ext = name.substringAfterLast('.', "ttf").lowercase()
            if (ext != "ttf" && ext != "otf") ext = "ttf"
            val base = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "police" }
            val out = File(dir(ctx), "$base.$ext")
            ctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            // reject files Android cannot read
            Typeface.Builder(out).build() ?: run { out.delete(); return -1 }
            cache.clear()
            CUSTOM + customs(ctx).indexOfFirst { it.name == out.name }
        } catch (_: Exception) {
            -1
        }
    }
}

// =====================================================================================  STYLE

/** One text element of the lock screen (clock, date, custom text, info line). */
class TextEl(
    val id: String,
    val visible: Boolean,
    val font: Int,
    val weight: Int,
    val size: Int,
    val color: Int,
    val color2: Int,
    val look: Int,
    val x: Int,
    val y: Int,
    val spacing: Int,
    val shadow: Int,
    val stretch: Int = 100
) {
    val st get() = stretch / 100f
    val cx get() = x / 1000f
    val top get() = y / 1000f
}

object LockConfig {
    const val CLOCK = "clk"
    const val DATE = "dat"
    const val TEXT = "txt"
    const val INFO = "inf"
    val ids = listOf(CLOCK, DATE, TEXT, INFO)

    val clockLooks = listOf("Liquid Glass", "Givré", "Plein", "Dégradé")
    val textLooks = listOf("Plein", "Verre", "Lueur", "Contour", "Dégradé")
    val dateFormats = listOf("EEEE d MMMM", "EEE d MMM", "d MMMM", "EEEE", "EEEE d", "dd/MM/yyyy", "d MMMM yyyy", "MMMM yyyy")
    val separators = listOf(":", ".", "h", " ", "")
    val scenes = listOf("Sphères", "Liquide")
    val unlockFx = listOf("Liquide", "Zoom iOS", "Fondu")

    // global keys
    const val SCENE = "scene"
    const val PHOTO_ON = "photo_on"
    const val PHOTO_HOME = "photo_home"
    const val PHOTO_DIM = "photo_dim"
    const val PHOTO_BLUR = "photo_blur"
    const val PHOTO_VER = "photo_ver"

    private val defInt = mapOf(
        "clk_font" to 0, "clk_weight" to 800, "clk_size" to 100, "clk_color" to 0xFFFFFFFF.toInt(), "clk_color2" to 0xFFB9A0F5.toInt(),
        "clk_look" to 0, "clk_x" to 500, "clk_y" to 112, "clk_spacing" to 0, "clk_shadow" to 35,
        "clk_fmt" to 0, "clk_sep" to 0, "clk_stretch" to 100, "dat_stretch" to 100, "txt_stretch" to 100, "inf_stretch" to 100,
        "dat_font" to 0, "dat_weight" to 600, "dat_size" to 100, "dat_color" to 0xEBFFFFFF.toInt(), "dat_color2" to 0xFFB9A0F5.toInt(),
        "dat_look" to 0, "dat_x" to 500, "dat_y" to 92, "dat_spacing" to 0, "dat_shadow" to 30, "dat_fmt" to 0,
        "txt_font" to 5, "txt_weight" to 500, "txt_size" to 100, "txt_color" to 0xFFFFFFFF.toInt(), "txt_color2" to 0xFFFF5FA2.toInt(),
        "txt_look" to 2, "txt_x" to 500, "txt_y" to 780, "txt_spacing" to 0, "txt_shadow" to 30,
        "inf_font" to 0, "inf_weight" to 500, "inf_size" to 100, "inf_color" to 0xD9FFFFFF.toInt(), "inf_color2" to 0xFFB9A0F5.toInt(),
        "inf_look" to 0, "inf_x" to 500, "inf_y" to 315, "inf_spacing" to 0, "inf_shadow" to 30,
        SCENE to 0, PHOTO_DIM to 15, PHOTO_BLUR to 0, PHOTO_VER to 0
    )
    private val defBool = mapOf(
        "clk_vis" to true, "dat_vis" to true, "txt_vis" to false, "inf_vis" to false,
        "clk_stack" to false, "clk_zero" to true, "dat_upper" to false, "inf_bat" to true, "inf_wea" to true,
        PHOTO_ON to false, PHOTO_HOME to false
    )

    fun int(ctx: Context, k: String) = Prefs.sp(ctx).getInt(k, defInt[k] ?: 0)
    fun bool(ctx: Context, k: String) = Prefs.sp(ctx).getBoolean(k, defBool[k] ?: false)
    fun str(ctx: Context, k: String, def: String) = Prefs.sp(ctx).getString(k, def) ?: def
    fun setInt(ctx: Context, k: String, v: Int) = Prefs.sp(ctx).edit().putInt(k, v).apply()
    fun setBool(ctx: Context, k: String, v: Boolean) = Prefs.sp(ctx).edit().putBoolean(k, v).apply()
    fun setStr(ctx: Context, k: String, v: String) = Prefs.sp(ctx).edit().putString(k, v).apply()
    fun defaultInt(k: String) = defInt[k] ?: 0

    fun resetPosition(ctx: Context, id: String) {
        Prefs.sp(ctx).edit().remove("${id}_x").remove("${id}_y").apply()
    }

    fun resetAll(ctx: Context) {
        val e = Prefs.sp(ctx).edit()
        for (k in defInt.keys + defBool.keys) if (k.length > 3 && k[3] == '_' && k.substring(0, 3) in ids) e.remove(k)
        e.remove("txt_text").apply()
    }

    fun el(ctx: Context, id: String) = TextEl(
        id, bool(ctx, "${id}_vis"), int(ctx, "${id}_font"), int(ctx, "${id}_weight"), int(ctx, "${id}_size"),
        int(ctx, "${id}_color"), int(ctx, "${id}_color2"), int(ctx, "${id}_look"), int(ctx, "${id}_x"), int(ctx, "${id}_y"),
        int(ctx, "${id}_spacing"), int(ctx, "${id}_shadow"), int(ctx, "${id}_stretch")
    )

    /** One-tap looks for the clock (and date), all still editable afterwards. */
    val presets = listOf("iOS 26 Grande", "Classique", "Empilée", "Fine XL", "Néon", "Serif")

    fun applyPreset(ctx: Context, i: Int) {
        val e = Prefs.sp(ctx).edit()
        fun clk(font: Int, weight: Int, size: Int, look: Int, stretch: Int, y: Int, stack: Boolean, spacing: Int = 0) {
            e.putInt("clk_font", font).putInt("clk_weight", weight).putInt("clk_size", size).putInt("clk_look", look)
                .putInt("clk_stretch", stretch).putInt("clk_y", y).putInt("clk_x", 500).putBoolean("clk_stack", stack)
                .putInt("clk_spacing", spacing).putBoolean("clk_vis", true)
        }
        when (i) {
            0 -> { // iOS 26: very tall condensed glass digits, date on top
                clk(2, 300, 96, 0, 300, 80, false, -2)
                e.putInt("dat_y", 52).putInt("dat_x", 500).putInt("dat_font", 0).putInt("dat_weight", 600).putInt("dat_look", 0)
                    .putInt("dat_fmt", 1).putInt("dat_size", 100)
            }
            1 -> {
                clk(0, 800, 100, 0, 100, 112, false)
                e.putInt("dat_y", 92).putInt("dat_fmt", 0).putInt("dat_font", 0).putInt("dat_look", 0)
            }
            2 -> {
                clk(0, 800, 100, 0, 110, 100, true)
                e.putInt("dat_y", 78).putInt("dat_fmt", 0)
            }
            3 -> {
                clk(0, 100, 110, 1, 160, 95, false, -3)
                e.putInt("dat_y", 70).putInt("dat_fmt", 0)
            }
            4 -> {
                clk(3, 600, 95, 2, 130, 110, false)
                e.putInt("clk_color", 0xFFFF5FA2.toInt()).putInt("dat_look", 2).putInt("dat_color", 0xFF64D2FF.toInt()).putInt("dat_y", 88)
            }
            5 -> {
                clk(1, 500, 100, 0, 120, 105, false)
                e.putInt("dat_font", 1).putInt("dat_y", 82).putInt("dat_fmt", 0)
            }
        }
        e.apply()
    }

    fun timeText(ctx: Context, now: Date = Date()): String {
        val fmt = int(ctx, "clk_fmt")
        val h24 = when (fmt) {
            1 -> true
            2 -> false
            else -> DateFormat.is24HourFormat(ctx)
        }
        val zero = bool(ctx, "clk_zero")
        val hp = if (h24) (if (zero) "HH" else "H") else (if (zero) "hh" else "h")
        val hh = DateFormat.format(hp, now).toString()
        val mm = DateFormat.format("mm", now).toString()
        if (bool(ctx, "clk_stack")) return "$hh\n$mm"
        val sep = separators.getOrElse(int(ctx, "clk_sep")) { ":" }
        return hh + sep + mm
    }

    fun dateText(ctx: Context, now: Date = Date()): String {
        val f = dateFormats.getOrElse(int(ctx, "dat_fmt")) { dateFormats[0] }
        val s = DateFormat.format(f, now).toString().replaceFirstChar { it.titlecase(Locale.getDefault()) }
        return if (bool(ctx, "dat_upper")) s.uppercase(Locale.getDefault()) else s
    }

    fun customText(ctx: Context) = str(ctx, "txt_text", "Bonjour ✨")

    private var batAt = 0L
    private var bat = ""

    fun infoText(ctx: Context): String {
        val parts = ArrayList<String>()
        if (bool(ctx, "inf_bat")) {
            val now = System.currentTimeMillis()
            if (now - batAt > 30_000) {
                batAt = now
                val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                bat = if (lvl >= 0) (if (ch) "⚡ " else "") + "${lvl * 100 / sc.coerceAtLeast(1)} %" else ""
            }
            if (bat.isNotEmpty()) parts.add(bat)
        }
        if (bool(ctx, "inf_wea")) {
            val w = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE)
            val code = w.getInt("code", -1)
            if (code >= 0) {
                val city = w.getString("city", null)
                parts.add(Widgets.emoji(code, w.getBoolean("day", true)) + " ${w.getInt("t", 0)}°" + (city?.let { " $it" } ?: ""))
            }
        }
        return parts.joinToString("   ·   ")
    }

    fun textFor(ctx: Context, id: String): String = when (id) {
        CLOCK -> timeText(ctx)
        DATE -> dateText(ctx)
        TEXT -> customText(ctx)
        else -> infoText(ctx)
    }

    fun label(id: String) = when (id) {
        CLOCK -> "Heure"
        DATE -> "Date"
        TEXT -> "Texte"
        else -> "Infos"
    }

    /** Base text size in px for an element at 100 %, for a canvas w x h. */
    fun baseSize(id: String, w: Int): Float = when (id) {
        DATE -> w * 0.050f
        TEXT -> w * 0.075f
        INFO -> w * 0.040f
        else -> w * 0.30f
    }
}

// =====================================================================================  PHOTO

object LockPhoto {
    private var key = ""
    private var bmp: Bitmap? = null

    fun file(ctx: Context) = File(ctx.filesDir, "lock_photo.jpg")

    fun import(ctx: Context, uri: Uri): Boolean = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 2600) sample *= 2
        val b = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IllegalStateException()
        file(ctx).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        b.recycle()
        LockConfig.setInt(ctx, LockConfig.PHOTO_VER, LockConfig.int(ctx, LockConfig.PHOTO_VER) + 1)
        LockConfig.setBool(ctx, LockConfig.PHOTO_ON, true)
        true
    } catch (_: Exception) {
        false
    }

    /** The photo sized for a canvas of the given height, blurred if asked. Cached. */
    fun get(ctx: Context, maxH: Int): Bitmap? {
        val f = file(ctx)
        if (!f.exists()) return null
        val blur = LockConfig.int(ctx, LockConfig.PHOTO_BLUR)
        val k = "${LockConfig.int(ctx, LockConfig.PHOTO_VER)}:$maxH:$blur:${f.lastModified()}"
        if (k == key) return bmp
        key = k
        bmp = try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (o.outHeight / (sample * 2) >= maxH) sample *= 2
            var b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            if (blur > 0 && b != null) {
                // cheap, smooth blur: shrink a lot, then scale back up with filtering (twice)
                val div = when (blur) { 1 -> 10; 2 -> 22; else -> 40 }
                val sw = (b.width / div).coerceAtLeast(2)
                val sh = (b.height / div).coerceAtLeast(2)
                val small = Bitmap.createScaledBitmap(b, sw, sh, true)
                val mid = Bitmap.createScaledBitmap(small, sw * 3, sh * 3, true)
                val big = Bitmap.createScaledBitmap(mid, b.width, b.height, true)
                small.recycle(); mid.recycle(); b.recycle()
                b = big
            }
            b
        } catch (_: Exception) {
            null
        }
        return bmp
    }
}

// =====================================================================================  PAINTER

/** Draws the canvas text elements (date, custom text, info, and the clock for overlays). */
class LockPainter(private val ctx: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val tmp = RectF()

    private fun withAlpha(c: Int, a: Float): Int {
        val al = ((c ushr 24) * a).toInt().coerceIn(0, 255)
        return (c and 0x00FFFFFF) or (al shl 24)
    }

    /**
     * Draws [text] for [el] centred on el.x, top at el.y (+[dy]). Returns its bounds in [out].
     * [look] uses LockConfig.textLooks indices. [sizePx] is the final text size.
     */
    fun draw(canvas: Canvas, el: TextEl, text: String, look: Int, sizePx: Float, w: Int, h: Int, alpha: Float, dy: Float, out: RectF) {
        if (text.isBlank()) {
            out.setEmpty(); return
        }
        val tf = LockFonts.typeface(ctx, el.font, el.weight)
        paint.reset(); paint.isAntiAlias = true
        paint.typeface = tf
        paint.textSize = sizePx
        paint.letterSpacing = el.spacing / 100f
        paint.textAlign = Paint.Align.LEFT
        val fm = paint.fontMetrics
        val lineH = (fm.descent - fm.ascent) * 0.98f
        val lines = text.split('\n')
        val cx = el.cx * w
        val st = el.st
        val topY = el.top * h + dy
        var y = el.top * h + dy - fm.ascent
        val sh = el.shadow / 100f
        out.setEmpty()
        val drawn = ArrayList<Triple<String, Float, Float>>()
        for (ln in lines) {
            val tw = paint.measureText(ln)
            val x = cx - tw / 2f
            drawn.add(Triple(ln, x, y))
            tmp.set(x, y + fm.ascent, x + tw, y + fm.descent)
            if (out.isEmpty) out.set(tmp) else out.union(tmp)
            y += lineH
        }
        if (st != 1f) {
            out.top = topY + (out.top - topY) * st; out.bottom = topY + (out.bottom - topY) * st
        }
        if (alpha <= 0.01f) return
        val a = alpha
        canvas.save()
        if (st != 1f) canvas.scale(1f, st, cx, topY)
        when (look) {
            1, 4 -> { // verre / dégradé: text paths
                path.reset()
                val p2 = Path()
                for ((ln, x, yy) in drawn) {
                    paint.getTextPath(ln, 0, ln.length, x, yy, p2); path.addPath(p2)
                }
                if (sh > 0f) {
                    shadowP.reset(); shadowP.isAntiAlias = true
                    shadowP.color = withAlpha(0x66000000, sh * a)
                    shadowP.maskFilter = BlurMaskFilter((sizePx * 0.08f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
                    canvas.save(); canvas.translate(0f, sizePx * 0.03f); canvas.drawPath(path, shadowP); canvas.restore()
                }
                paint.style = Paint.Style.FILL
                if (look == 4) {
                    paint.shader = LinearGradient(out.left, out.top, out.right, out.bottom, withAlpha(el.color, a), withAlpha(el.color2, a), Shader.TileMode.CLAMP)
                    canvas.drawPath(path, paint)
                } else {
                    paint.shader = LinearGradient(0f, out.top, 0f, out.bottom, withAlpha(el.color, 0.55f * a), withAlpha(el.color, 0.16f * a), Shader.TileMode.CLAMP)
                    canvas.drawPath(path, paint)
                    rim.strokeWidth = (sizePx * 0.012f).coerceAtLeast(1f)
                    rim.shader = LinearGradient(out.left, out.top, out.right, out.bottom,
                        intArrayOf(withAlpha(0xF2FFFFFF.toInt(), a), withAlpha(el.color, 0.3f * a), withAlpha(0x99FFFFFF.toInt(), a)), null, Shader.TileMode.CLAMP)
                    canvas.drawPath(path, rim)
                }
                paint.shader = null
            }
            2 -> { // lueur
                paint.color = withAlpha(el.color, a)
                paint.setShadowLayer(sizePx * (0.18f + 0.35f * sh), 0f, 0f, withAlpha(el.color, 0.9f * a))
                for ((ln, x, yy) in drawn) canvas.drawText(ln, x, yy, paint)
                paint.setShadowLayer(sizePx * 0.06f, 0f, 0f, withAlpha(el.color, 0.8f * a))
                for ((ln, x, yy) in drawn) canvas.drawText(ln, x, yy, paint)
                paint.clearShadowLayer()
            }
            3 -> { // contour
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (sizePx * 0.03f).coerceAtLeast(1.2f)
                paint.color = withAlpha(el.color, a)
                if (sh > 0f) paint.setShadowLayer(sizePx * 0.06f, 0f, sizePx * 0.02f, withAlpha(0x80000000.toInt(), sh * a))
                for ((ln, x, yy) in drawn) canvas.drawText(ln, x, yy, paint)
                paint.clearShadowLayer()
            }
            else -> { // plein
                paint.color = withAlpha(el.color, a)
                if (sh > 0f) paint.setShadowLayer(sizePx * 0.07f, 0f, sizePx * 0.02f, withAlpha(0x80000000.toInt(), sh * a))
                for ((ln, x, yy) in drawn) canvas.drawText(ln, x, yy, paint)
                paint.clearShadowLayer()
            }
        }
        canvas.restore()
    }

    /** Text size for an element so that the clock never overflows the screen width. */
    fun sizeFor(el: TextEl, text: String, w: Int, h: Int): Float {
        var s = LockConfig.baseSize(el.id, w) * el.size / 100f
        if (el.id == LockConfig.CLOCK) {
            paint.reset(); paint.typeface = LockFonts.typeface(ctx, el.font, el.weight); paint.letterSpacing = el.spacing / 100f
            paint.textSize = 100f
            val widest = text.split('\n').maxOf { paint.measureText(it) }.coerceAtLeast(1f)
            // 100 % = about 80 % of the screen width for "12:34", capped at 98 %
            val fit = 100f * w * 0.80f / widest
            val stack = text.contains('\n')
            s = (if (stack) minOf(fit * 0.75f, h * 0.20f / el.st.coerceAtLeast(1f)) else minOf(fit, h * 0.40f / el.st.coerceAtLeast(1f))) * el.size / 100f
            s = minOf(s, 100f * w * 0.98f / widest)
        }
        return s
    }
}

/** Keeps a cache-busting counter for anything that depends on the lock prefs. */
object LockWatch : SharedPreferences.OnSharedPreferenceChangeListener {
    @Volatile
    var epoch = 0
        private set
    private var registered = false
    private val listeners = LinkedHashSet<() -> Unit>()

    fun init(ctx: Context) {
        if (registered) return
        registered = true
        Prefs.sp(ctx).registerOnSharedPreferenceChangeListener(this)
    }

    fun listen(f: () -> Unit) = listeners.add(f)
    fun unlisten(f: () -> Unit) = listeners.remove(f)

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        epoch++
        listeners.toList().forEach { it() }
    }
}
