package com.glassui.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** One UI colours, following the phone's light / dark mode. */
object T {
    var dark = true
    var bg = 0; var card = 0; var text = 0; var sub = 0; var accent = 0; var divider = 0; var chip = 0; var track = 0; var header = 0

    fun init(ctx: Context) {
        dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (dark) {
            bg = c(0xFF000000); card = c(0xFF171717); text = c(0xFFFAFAFA); sub = c(0xFF9A9A9A); accent = c(0xFF3E91FF)
            divider = c(0xFF2C2C2C); chip = c(0xFF262626); track = c(0xFF3A3A3A); header = c(0xFF8E8E8E)
        } else {
            bg = c(0xFFF2F2F2); card = c(0xFFFFFFFF); text = c(0xFF000000); sub = c(0xFF737373); accent = c(0xFF387AFF)
            divider = c(0xFFE6E6E6); chip = c(0xFFEDEDED); track = c(0xFFDADADA); header = c(0xFF6E6E6E)
        }
    }
}

/** Simple round icons for the main list (One UI style coloured circles). */
enum class Glyph { IMAGE, CLOCK, DOCK, KEYBOARD, VOLUME, TAP, GOODLOCK, MOTION, SHIELD, UPDATE, INFO, SIDEBAR }

@SuppressLint("ViewConstructor")
class GlyphView(ctx: Context, private val g: Glyph, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = RectF()

    override fun onDraw(c: Canvas) = guard("OneUi.draw") { drawSafe(c) }
    private fun drawSafe(c: Canvas) {
        val w = width.toFloat()
        val cx = w / 2
        val cy = height / 2f
        p.style = Paint.Style.FILL; p.color = color
        c.drawCircle(cx, cy, w / 2, p)
        val s = w * 0.26f
        p.color = 0xFFFFFFFF.toInt()
        fun stroke(k: Float = 0.11f) {
            p.style = Paint.Style.STROKE; p.strokeWidth = s * k * 2; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        }
        fun fill() { p.style = Paint.Style.FILL }
        when (g) {
            Glyph.IMAGE -> {
                stroke(); r.set(cx - s, cy - s * 0.8f, cx + s, cy + s * 0.8f); c.drawRoundRect(r, s * 0.25f, s * 0.25f, p)
                fill(); path.reset(); path.moveTo(cx - s * 0.75f, cy + s * 0.55f); path.lineTo(cx - s * 0.2f, cy - s * 0.1f); path.lineTo(cx + s * 0.15f, cy + s * 0.25f)
                path.lineTo(cx + s * 0.4f, cy + s * 0.05f); path.lineTo(cx + s * 0.75f, cy + s * 0.55f); path.close(); c.drawPath(path, p)
                c.drawCircle(cx + s * 0.4f, cy - s * 0.35f, s * 0.15f, p)
            }
            Glyph.CLOCK -> {
                stroke(); c.drawCircle(cx, cy, s, p)
                c.drawLine(cx, cy, cx, cy - s * 0.6f, p); c.drawLine(cx, cy, cx + s * 0.45f, cy + s * 0.2f, p)
            }
            Glyph.DOCK -> {
                stroke(0.09f); r.set(cx - s * 1.1f, cy + s * 0.15f, cx + s * 1.1f, cy + s * 0.9f); c.drawRoundRect(r, s * 0.35f, s * 0.35f, p)
                fill(); for (k in -1..1) { r.set(cx + k * s * 0.62f - s * 0.22f, cy - s * 0.7f, cx + k * s * 0.62f + s * 0.22f, cy - s * 0.26f); c.drawRoundRect(r, s * 0.1f, s * 0.1f, p) }
            }
            Glyph.KEYBOARD -> {
                stroke(0.09f); r.set(cx - s * 1.1f, cy - s * 0.7f, cx + s * 1.1f, cy + s * 0.7f); c.drawRoundRect(r, s * 0.2f, s * 0.2f, p)
                fill(); for (row in 0..1) for (k in 0..3) c.drawCircle(cx - s * 0.6f + k * s * 0.4f, cy - s * 0.3f + row * s * 0.32f, s * 0.08f, p)
                r.set(cx - s * 0.5f, cy + s * 0.28f, cx + s * 0.5f, cy + s * 0.42f); c.drawRoundRect(r, s * 0.07f, s * 0.07f, p)
            }
            Glyph.VOLUME -> Icons.draw(c, Ico.SPEAKER, cx, cy, s * 2f, 0xFFFFFFFF.toInt(), 1f)
            Glyph.TAP -> {
                stroke(0.09f); c.drawCircle(cx, cy - s * 0.25f, s * 0.35f, p)
                c.drawArc(RectF(cx - s * 0.8f, cy - s * 1.05f, cx + s * 0.8f, cy + s * 0.55f), 200f, 140f, false, p)
                stroke(); c.drawLine(cx, cy - s * 0.25f, cx, cy + s * 0.95f, p)
            }
            Glyph.GOODLOCK -> {
                stroke(); path.reset()
                path.moveTo(cx - s * 0.6f, cy - s * 0.05f); path.lineTo(cx - s * 0.6f, cy - s * 0.35f)
                path.arcTo(RectF(cx - s * 0.6f, cy - s * 0.95f, cx + s * 0.6f, cy + s * 0.25f), 180f, 180f); path.lineTo(cx + s * 0.6f, cy - s * 0.05f)
                c.drawPath(path, p); fill(); r.set(cx - s * 0.8f, cy - s * 0.1f, cx + s * 0.8f, cy + s * 0.9f); c.drawRoundRect(r, s * 0.2f, s * 0.2f, p)
            }
            Glyph.MOTION -> {
                stroke(); path.reset(); path.moveTo(cx - s, cy + s * 0.2f)
                path.cubicTo(cx - s * 0.4f, cy - s * 1.1f, cx + s * 0.2f, cy + s * 1.1f, cx + s, cy - s * 0.3f); c.drawPath(path, p)
            }
            Glyph.SHIELD -> {
                stroke(0.09f); path.reset(); path.moveTo(cx, cy - s); path.lineTo(cx + s * 0.8f, cy - s * 0.65f); path.lineTo(cx + s * 0.7f, cy + s * 0.2f)
                path.quadTo(cx + s * 0.5f, cy + s * 0.8f, cx, cy + s); path.quadTo(cx - s * 0.5f, cy + s * 0.8f, cx - s * 0.7f, cy + s * 0.2f)
                path.lineTo(cx - s * 0.8f, cy - s * 0.65f); path.close(); c.drawPath(path, p)
                c.drawLine(cx - s * 0.3f, cy, cx - s * 0.05f, cy + s * 0.3f, p); c.drawLine(cx - s * 0.05f, cy + s * 0.3f, cx + s * 0.35f, cy - s * 0.2f, p)
            }
            Glyph.UPDATE -> {
                stroke(); c.drawArc(RectF(cx - s * 0.85f, cy - s * 0.85f, cx + s * 0.85f, cy + s * 0.85f), -60f, 300f, false, p)
                fill(); path.reset(); path.moveTo(cx + s * 0.75f, cy - s * 1.05f); path.lineTo(cx + s * 0.85f, cy - s * 0.35f); path.lineTo(cx + s * 0.2f, cy - s * 0.55f); path.close(); c.drawPath(path, p)
            }
            Glyph.INFO -> {
                fill(); c.drawCircle(cx, cy - s * 0.6f, s * 0.15f, p)
                stroke(0.12f); c.drawLine(cx, cy - s * 0.15f, cx, cy + s * 0.75f, p)
            }
            Glyph.SIDEBAR -> {
                stroke(0.09f); r.set(cx - s * 0.9f, cy - s, cx + s * 0.9f, cy + s); c.drawRoundRect(r, s * 0.25f, s * 0.25f, p)
                fill(); r.set(cx + s * 0.25f, cy - s * 0.75f, cx + s * 0.65f, cy + s * 0.75f); c.drawRoundRect(r, s * 0.12f, s * 0.12f, p)
            }
        }
    }
}

/** Builders for One UI settings screens. */
class OneUi(private val ctx: Context) {
    fun dp(v: Float) = ctx.dp(v)
    fun dpi(v: Float) = ctx.dpi(v)

    private fun ripple(radius: Float, base: Int): android.graphics.drawable.Drawable {
        val shape = GradientDrawable().apply { cornerRadius = radius; setColor(base) }
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(0xFFFFFFFF.toInt()) }
        return RippleDrawable(ColorStateList.valueOf(if (T.dark) 0x22FFFFFF else 0x14000000), shape, mask)
    }

    /** A rounded card that groups rows, with inset dividers between them. */
    fun group(vararg rows: View?): LinearLayout = group(rows.filterNotNull())

    fun group(rows: List<View>): LinearLayout {
        val g = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(26f); setColor(T.card) }
            clipToOutline = true
        }
        for ((i, r) in rows.withIndex()) {
            if (i > 0 && r.tag != "nodiv") g.addView(View(ctx).apply { setBackgroundColor(T.divider) }, LinearLayout.LayoutParams(-1, dpi(0.8f).coerceAtLeast(1)).apply {
                leftMargin = dpi(20f); rightMargin = dpi(20f)
            })
            g.addView(r)
        }
        g.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(14f) }
        return g
    }

    fun header(t: String) = ctx.text(14f, T.header, Fonts.semibold, t).apply {
        setPadding(dpi(24f), dpi(14f), dpi(24f), dpi(8f))
    }

    fun note(t: String) = ctx.text(13.5f, T.sub, Fonts.regular, t).apply {
        setPadding(dpi(24f), dpi(2f), dpi(24f), dpi(14f)); setLineSpacing(dp(2f), 1f)
    }

    /** List row: optional icon, title, summary, chevron or custom end view. */
    fun row(title: String, summary: String? = null, glyph: Glyph? = null, color: Int = 0, accentSummary: Boolean = false, end: View? = null, onClick: (() -> Unit)? = null): LinearLayout {
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(20f), dpi(15f), dpi(18f), dpi(15f))
            minimumHeight = dpi(62f)
        }
        if (glyph != null) r.addView(GlyphView(ctx, glyph, color), LinearLayout.LayoutParams(dpi(38f), dpi(38f)).apply { rightMargin = dpi(16f) })
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(ctx.text(17f, T.text, Fonts.regular, title).apply { setLineSpacing(dp(1f), 1f) })
        if (!summary.isNullOrEmpty()) col.addView(ctx.text(13.5f, if (accentSummary) T.accent else T.sub, Fonts.regular, summary).apply {
            setPadding(0, dpi(3f), 0, 0); maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(dp(1f), 1f)
        })
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (end != null) r.addView(end)
        if (onClick != null) {
            r.background = ripple(0f, 0)
            r.setOnClickListener { onClick() }
        }
        return r
    }

    fun toggle(title: String, summary: String? = null, value: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val sw = Switch(ctx).apply {
            isChecked = value
            thumbTintList = null
        }
        sw.setOnCheckedChangeListener { v, b -> v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); onChange(b) }
        val r = row(title, summary, end = sw) { sw.toggle() }
        return r
    }

    fun pref(title: String, key: String, summary: String? = null, after: ((Boolean) -> Unit)? = null) =
        toggle(title, summary, Prefs.on(ctx, key)) { Prefs.set(ctx, key, it); after?.invoke(it) }

    /** One UI "master switch": a big rounded bar at the top of a feature page. */
    fun mainSwitch(key: String, onChange: ((Boolean) -> Unit)? = null): View {
        val on = Prefs.on(ctx, key)
        val label = ctx.text(18f, T.text, Fonts.semibold, if (on) "Activé" else "Désactivé")
        val sw = Switch(ctx).apply { isChecked = on }
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(24f), dpi(20f), dpi(18f), dpi(20f))
        }
        fun paint(b: Boolean) {
            bar.background = ripple(dp(30f), if (b) (T.accent and 0x00FFFFFF) or (if (T.dark) 0x40000000 else 0x26000000) else T.card)
            label.text = if (b) "Activé" else "Désactivé"
        }
        paint(on)
        bar.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(sw)
        sw.setOnCheckedChangeListener { v, b ->
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            Prefs.set(ctx, key, b); paint(b); onChange?.invoke(b)
        }
        bar.setOnClickListener { sw.toggle() }
        bar.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(14f) }
        return bar
    }

    /** A padded block inside a group (sliders, chips, previews). */
    fun block(vararg v: View, title: String? = null): LinearLayout {
        val b = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(20f), dpi(12f), dpi(20f), dpi(12f)) }
        if (title != null) b.addView(ctx.text(17f, T.text, Fonts.regular, title).apply { setPadding(0, 0, 0, dpi(10f)) })
        for (x in v) b.addView(x)
        return b
    }

    fun slider(title: String, key: String, min: Int, max: Int, fmt: (Int) -> String = { "$it" }, step: Int = 1, after: ((Int) -> Unit)? = null) =
        block(GSlider(ctx, title, min, max, Prefs.int(ctx, key), fmt, step) { Prefs.setInt(ctx, key, it); after?.invoke(it) })

    fun chips(title: String?, labels: List<String>, key: String, after: ((Int) -> Unit)? = null): LinearLayout =
        block(ChipRow(ctx, labels, Prefs.int(ctx, key).coerceIn(0, labels.size - 1)) { Prefs.setInt(ctx, key, it); after?.invoke(it) }, title = title)

    /** Colour dots plus a full editor (hue, saturation, brightness, opacity). */
    fun color(title: String, key: String, palette: List<Int>, after: ((Int) -> Unit)? = null): LinearLayout {
        val b = block(title = title)
        val cur = Prefs.int(ctx, key)
        lateinit var editor: ColorEditor
        val dots = ColorRow(ctx, palette, palette.indexOfFirst { (it or 0xFF000000.toInt()) == (cur or 0xFF000000.toInt()) }) { col ->
            val keepAlpha = (col and 0x00FFFFFF) or (editor.color and 0xFF000000.toInt())
            editor.setColor(keepAlpha); Prefs.setInt(ctx, key, keepAlpha); after?.invoke(keepAlpha)
        }
        editor = ColorEditor(ctx, cur) { Prefs.setInt(ctx, key, it); after?.invoke(it) }
        editor.visibility = View.GONE
        b.addView(dots)
        val more = ctx.text(14.5f, T.accent, Fonts.semibold, "Personnaliser (teinte, opacité…)").apply { setPadding(0, dpi(10f), 0, dpi(4f)) }
        more.setOnClickListener { editor.visibility = if (editor.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        b.addView(more); b.addView(editor)
        return b
    }

    fun button(label: String, primary: Boolean = false, onClick: () -> Unit): TextView {
        val t = ctx.text(16f, if (primary) c(0xFFFFFFFF) else T.accent, Fonts.semibold, label)
        t.gravity = Gravity.CENTER
        t.setPadding(dpi(20f), dpi(14f), dpi(20f), dpi(14f))
        t.background = ripple(dp(26f), if (primary) T.accent else T.card)
        t.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onClick() }
        t.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(14f) }
        return t
    }

    fun chevron() = ctx.text(20f, T.sub, Fonts.regular, "›")

    fun status(ok: Boolean, yes: String = "Activé", no: String = "Activer") = ctx.text(14f, if (ok) T.sub else T.accent, Fonts.semibold, if (ok) yes else no)

    fun card(v: View): FrameLayout = FrameLayout(ctx).apply {
        background = GradientDrawable().apply { cornerRadius = dp(26f); setColor(T.card) }
        clipToOutline = true
        addView(v)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(14f) }
    }
}

@Suppress("unused")
private fun ViewGroup.keep() = Unit
