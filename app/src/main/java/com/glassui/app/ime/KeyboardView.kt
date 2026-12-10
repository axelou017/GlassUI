package com.glassui.app.ime

import com.glassui.app.guard
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.SystemClock
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import com.glassui.app.Ico
import com.glassui.app.Icons
import com.glassui.app.MainActivity
import com.glassui.app.Prefs
import com.glassui.app.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class KeyboardView(private val ime: GlassKeyboard) : View(ime) {

    enum class T { CHAR, SHIFT, DEL, SYM, SYM2, ABC, SPACE, ENTER, EMOJI }

    class Key(val t: T, val text: String = "", val w: Float = 1f, val hint: String = "", val alts: List<String> = emptyList()) {
        val r = RectF()
    }

    enum class Mode { LETTERS, SYM1, SYM2, EMOJI, CLIP }

    // ---------------------------------------------------------------- settings
    private var bgColor = 0
    private var keyColor = 0
    private var specialColor = 0
    private var textColor = 0
    private var accent = 0
    private var radius = 0f
    private var gap = 0f
    private var rowH = 0f
    private var rim = true
    private var shadow = false
    private var haptic = true
    private var sound = false
    private var popupOn = true
    private var hints = true
    private var spaceCursor = true
    private var suggestOn = true
    private var autoCap = true
    private var doubleSpace = true
    private var numRow = false
    private var emojiKey = true
    private var weight = 400
    var blurOk = false

    // ---------------------------------------------------------------- state
    private var mode = Mode.LETTERS
    private var shift = 0 // 0 off, 1 once, 2 lock
    private var lastShiftTap = 0L
    private var rows: List<List<Key>> = emptyList()
    private var info: EditorInfo? = null
    private var password = false
    private var suggestions: List<String> = emptyList()
    private var lastSpaceAt = 0L

    private val barH = dp(46f)
    private val bottomPad = dp(14f) // lifts the keys a little above the system bar
    private var navInset = systemNavHeight()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rimP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val tmp = RectF()
    private val audio = ime.getSystemService(AudioManager::class.java)


    fun reload() {
        val c = context
        bgColor = Prefs.int(c, KbCfg.BG)
        keyColor = Prefs.int(c, KbCfg.KEY)
        specialColor = Prefs.int(c, KbCfg.SPECIAL)
        textColor = Prefs.int(c, KbCfg.TEXT)
        accent = Prefs.int(c, KbCfg.ACCENT)
        radius = dp(Prefs.int(c, KbCfg.RADIUS).toFloat())
        gap = dp(Prefs.int(c, KbCfg.GAP).toFloat())
        rowH = dp(54f) * Prefs.int(c, KbCfg.HEIGHT) / 100f
        rim = Prefs.on(c, KbCfg.RIM)
        shadow = Prefs.on(c, KbCfg.SHADOW)
        haptic = Prefs.on(c, KbCfg.HAPTIC)
        sound = Prefs.on(c, KbCfg.SOUND)
        popupOn = Prefs.on(c, KbCfg.POPUP)
        hints = Prefs.on(c, KbCfg.HINTS)
        spaceCursor = Prefs.on(c, KbCfg.SPACE_CURSOR)
        suggestOn = Prefs.on(c, KbCfg.SUGGEST)
        autoCap = Prefs.on(c, KbCfg.AUTOCAP)
        doubleSpace = Prefs.on(c, KbCfg.DOUBLE_SPACE)
        numRow = Prefs.on(c, KbCfg.NUMROW)
        emojiKey = Prefs.on(c, KbCfg.EMOJI_ROW)
        weight = Prefs.int(c, KbCfg.WEIGHT)
        build()
    }

    fun start(ei: EditorInfo) {
        info = ei
        reload()
        password = ime.isPassword(ei)
        val cls = ei.inputType and android.text.InputType.TYPE_MASK_CLASS
        mode = if (cls == android.text.InputType.TYPE_CLASS_NUMBER || cls == android.text.InputType.TYPE_CLASS_PHONE) Mode.SYM1 else Mode.LETTERS
        shift = 0
        build()
        updateCaps()
        refreshSuggestions()
        requestLayout(); invalidate()
    }

    fun finish() {
        cancelRepeat()
        pressed.clear(); altKey = null
    }

    fun onSelection() {
        if (shift != 2) updateCaps()
        refreshSuggestions()
        invalidate()
    }

    // ---------------------------------------------------------------- layouts
    private val accents = mapOf(
        "a" to listOf("à", "â", "æ", "á", "ä", "ã", "å"), "e" to listOf("é", "è", "ê", "ë", "ē", "ę"),
        "i" to listOf("î", "ï", "í", "ì"), "o" to listOf("ô", "ö", "œ", "ò", "ó", "õ", "ø"), "u" to listOf("ù", "û", "ü", "ú"),
        "c" to listOf("ç", "ć", "č"), "y" to listOf("ÿ", "ý"), "n" to listOf("ñ", "ń"), "s" to listOf("ß", "ś", "š"),
        "z" to listOf("ž", "ź", "ż"), "'" to listOf("’", "\"", "«", "»", "‘"), "." to listOf("…", "!", "?", ";", ":"),
        "," to listOf(";", ":", "!", "?"), "-" to listOf("–", "—", "_"), "€" to listOf("$", "£", "¥", "¢"),
        "(" to listOf("[", "{", "<"), ")" to listOf("]", "}", ">"), "?" to listOf("¿"), "!" to listOf("¡"), "0" to listOf("°")
    )

    private fun ch(s: String, w: Float = 1f, hint: String = ""): Key {
        val a = ArrayList<String>()
        if (hint.isNotEmpty()) a.add(hint)
        accents[s]?.let { a.addAll(it) }
        return Key(T.CHAR, s, w, hint, a)
    }

    private fun build() {
        val l = ArrayList<List<Key>>()
        val layout = Prefs.int(context, KbCfg.LAYOUT)
        val digits = "1234567890"
        fun letters(s: String, hint: Boolean = false) = s.mapIndexed { i, c -> ch(c.toString(), 1f, if (hint && hints && !numRow) digits[i].toString() else "") }
        val bottom = { sym: T, symLabel: String ->
            val r = ArrayList<Key>()
            r.add(Key(sym, symLabel, 1.4f))
            if (emojiKey) {
                r.add(ch(",")); r.add(Key(T.EMOJI, "", 1f)); r.add(Key(T.SPACE, "", 3.8f))
            } else {
                r.add(ch(",")); r.add(Key(T.SPACE, "", 4.8f))
            }
            r.add(ch(".")); r.add(Key(T.ENTER, "", 1.8f))
            r
        }
        when (mode) {
            Mode.LETTERS, Mode.EMOJI, Mode.CLIP -> {
                if (numRow) l.add(digits.map { ch(it.toString()) })
                when (layout) {
                    1 -> {
                        l.add(letters("qwertyuiop", true)); l.add(letters("asdfghjkl"))
                        l.add(listOf(Key(T.SHIFT, "", 1.5f)) + letters("zxcvbnm") + Key(T.DEL, "", 1.5f))
                    }
                    2 -> {
                        l.add(letters("qwertzuiop", true)); l.add(letters("asdfghjkl"))
                        l.add(listOf(Key(T.SHIFT, "", 1.5f)) + letters("yxcvbnm") + Key(T.DEL, "", 1.5f))
                    }
                    else -> {
                        l.add(letters("azertyuiop", true)); l.add(letters("qsdfghjklm"))
                        l.add(listOf(Key(T.SHIFT, "", 1.4f)) + letters("wxcvbn") + ch("'") + Key(T.DEL, "", 1.6f))
                    }
                }
                l.add(bottom(T.SYM, "?123"))
            }
            Mode.SYM1 -> {
                l.add(digits.map { ch(it.toString()) })
                l.add("@#€_&-+()/".map { ch(it.toString()) })
                l.add(listOf(Key(T.SYM2, "=\\<", 1.4f)) + "*\"':;!?".map { ch(it.toString()) } + Key(T.DEL, "", 1.6f))
                l.add(bottom(T.ABC, "ABC"))
            }
            Mode.SYM2 -> {
                l.add("~`|•√π÷×§∆".map { ch(it.toString()) })
                l.add("£$¥¢^°={}\\".map { ch(it.toString()) })
                l.add(listOf(Key(T.SYM, "?123", 1.4f)) + "%©®™✓[]".map { ch(it.toString()) } + Key(T.DEL, "", 1.6f))
                l.add(bottom(T.ABC, "ABC"))
            }
        }
        rows = l
        layoutKeys()
    }

    private val tb = android.graphics.Rect()

    /** Draws [t] centred on (cx, cy) using the real glyph bounds, so every label sits in the middle. */
    private fun centerText(c: Canvas, t: String, cx: Float, cy: Float) {
        if (t.isEmpty()) return
        // capitals and lowercase share one baseline per size: centre on cap height, not on each glyph
        tp.getTextBounds("H", 0, 1, tb)
        val y = if (t.any { it.isLetterOrDigit() }) cy - tb.exactCenterY() else {
            tp.getTextBounds(t, 0, t.length, tb); cy - tb.exactCenterY()
        }
        c.drawText(t, cx, y, tp)
    }

    /** Height of the bar Android draws under the keyboard (back / switch buttons), even with gestures. */
    private fun systemNavHeight(): Int {
        val r = context.resources
        for (n in arrayOf("navigation_bar_frame_height", "navigation_bar_height")) {
            val id = r.getIdentifier(n, "dimen", "android")
            if (id > 0) {
                val v = r.getDimensionPixelSize(id)
                if (v > 0) return v
            }
        }
        return 0
    }

    private fun rowsHeight(): Float = rows.size * rowH

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = barH + rowsHeight() + bottomPad + navInset
        setMeasuredDimension(w, h.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutKeys()
    }

    private fun layoutKeys() {
        val w = width.toFloat()
        if (w <= 0) return
        val side = dp(3f)
        val unit = (w - side * 2) / 10f
        var y = barH
        for (row in rows) {
            val total = row.sumOf { it.w.toDouble() }.toFloat()
            var x = side + (10f - total) * unit / 2f
            for (k in row) {
                k.r.set(x + gap / 2, y + gap / 2, x + k.w * unit - gap / 2, y + rowH - gap / 2)
                x += k.w * unit
            }
            y += rowH
        }
    }

    // ---------------------------------------------------------------- drawing
    override fun onDraw(c: Canvas) = guard("KeyboardView.draw") { drawSafe(c) }
    private fun drawSafe(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        // background (translucent when the window blur is on)
        p.style = Paint.Style.FILL; p.shader = null
        p.color = if (blurOk) bgColor else opaque(bgColor)
        tmp.set(0f, 0f, w, h)
        c.drawRect(tmp, p)
        if (rim) {
            rimP.strokeWidth = dp(1f); rimP.shader = null; rimP.color = 0x33FFFFFF
            c.drawLine(0f, dp(0.5f), w, dp(0.5f), rimP)
        }
        drawBar(c, w)
        when (mode) {
            Mode.EMOJI -> drawEmoji(c, w)
            Mode.CLIP -> drawClips(c, w)
            else -> for (row in rows) for (k in row) drawKey(c, k)
        }
        // previews on top
        if (popupOn) for ((_, k) in pressed) if (k.t == T.CHAR && altKey == null) drawPopup(c, k)
        altKey?.let { drawAlts(c, it) }
    }

    private fun opaque(col: Int): Int {
        val a = android.graphics.Color.alpha(col)
        return if (a > 0xE0) col else (col and 0x00FFFFFF) or (max(a, 0xF0) shl 24)
    }

    private fun isSpecial(k: Key) = k.t != T.CHAR && k.t != T.SPACE

    private fun drawKey(c: Canvas, k: Key) {
        val down = pressed.values.contains(k)
        var col = if (isSpecial(k)) specialColor else keyColor
        if (k.t == T.SHIFT && shift > 0) col = if (shift == 2) accent else keyColor
        if (k.t == T.ENTER && hasAction()) col = accent
        if (down) col = if (isSpecial(k)) keyColor else specialColor
        if (shadow) {
            p.color = 0x40000000; tmp.set(k.r); tmp.offset(0f, dp(1f))
            c.drawRoundRect(tmp, radius, radius, p)
        }
        p.color = col
        c.drawRoundRect(k.r, radius, radius, p)
        if (rim) {
            rimP.strokeWidth = dp(0.8f)
            rimP.shader = LinearGradient(k.r.left, k.r.top, k.r.right, k.r.bottom, 0x66FFFFFF, 0x0DFFFFFF, Shader.TileMode.CLAMP)
            c.drawRoundRect(k.r, radius, radius, rimP)
        }
        val cx = k.r.centerX()
        val cy = k.r.centerY()
        val fg = if ((k.t == T.ENTER && hasAction()) || (k.t == T.SHIFT && shift == 2)) 0xFFFFFFFF.toInt() else textColor
        tp.color = fg
        tp.typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        when (k.t) {
            T.CHAR -> {
                val label = if (upper()) k.text.uppercase() else k.text
                tp.textSize = if (k.text.length > 1) dp(16f) else dp(23f)
                centerText(c, label, cx, cy)
                if (k.hint.isNotEmpty()) {
                    tp.textSize = dp(10f); tp.alpha = 150
                    c.drawText(k.hint, k.r.right - dp(7f), k.r.top + dp(12f), tp)
                    tp.alpha = 255
                }
            }
            T.SPACE -> {
                tp.textSize = dp(14f); tp.alpha = 160
                centerText(c, if (spaceDrag) "◀  ▶" else "GlassUI", cx, cy)
                tp.alpha = 255
            }
            T.SYM, T.SYM2, T.ABC -> {
                tp.textSize = dp(15f)
                centerText(c, k.text, cx, cy)
            }
            T.ENTER -> drawEnter(c, cx, cy, fg)
            T.SHIFT -> drawShift(c, cx, cy, fg)
            T.DEL -> drawDel(c, cx, cy, fg)
            T.EMOJI -> drawSmiley(c, cx, cy, dp(10f), fg)
        }
    }

    private fun stroke(col: Int, w: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = col; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
    }

    private fun fill(col: Int) {
        p.style = Paint.Style.FILL; p.color = col
    }

    private fun drawShift(c: Canvas, cx: Float, cy: Float, col: Int) {
        val s = dp(10f)
        path.reset()
        path.moveTo(cx, cy - s); path.lineTo(cx + s, cy + s * 0.05f); path.lineTo(cx + s * 0.45f, cy + s * 0.05f)
        path.lineTo(cx + s * 0.45f, cy + s * 0.75f); path.lineTo(cx - s * 0.45f, cy + s * 0.75f); path.lineTo(cx - s * 0.45f, cy + s * 0.05f)
        path.lineTo(cx - s, cy + s * 0.05f); path.close()
        if (shift > 0) fill(col) else stroke(col, dp(1.6f))
        c.drawPath(path, p)
        if (shift == 2) {
            fill(col); c.drawRect(cx - s * 0.45f, cy + s * 0.95f, cx + s * 0.45f, cy + s * 1.15f, p)
        }
        fill(col)
    }

    private fun drawDel(c: Canvas, cx: Float, cy: Float, col: Int) {
        val s = dp(9f)
        path.reset()
        path.moveTo(cx - s * 1.3f, cy); path.lineTo(cx - s * 0.55f, cy - s * 0.8f); path.lineTo(cx + s * 1.2f, cy - s * 0.8f)
        path.lineTo(cx + s * 1.2f, cy + s * 0.8f); path.lineTo(cx - s * 0.55f, cy + s * 0.8f); path.close()
        stroke(col, dp(1.6f)); c.drawPath(path, p)
        c.drawLine(cx - s * 0.05f, cy - s * 0.35f, cx + s * 0.65f, cy + s * 0.35f, p)
        c.drawLine(cx - s * 0.05f, cy + s * 0.35f, cx + s * 0.65f, cy - s * 0.35f, p)
        fill(col)
    }

    private fun drawSmiley(c: Canvas, cx: Float, cy: Float, r: Float, col: Int) {
        stroke(col, dp(1.6f)); c.drawCircle(cx, cy, r, p)
        tmp.set(cx - r * 0.55f, cy - r * 0.45f, cx + r * 0.55f, cy + r * 0.55f)
        c.drawArc(tmp, 20f, 140f, false, p)
        fill(col); c.drawCircle(cx - r * 0.35f, cy - r * 0.25f, r * 0.12f, p); c.drawCircle(cx + r * 0.35f, cy - r * 0.25f, r * 0.12f, p)
    }

    private fun hasAction(): Boolean {
        val ei = info ?: return false
        if (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return false
        val a = ei.imeOptions and EditorInfo.IME_MASK_ACTION
        return a == EditorInfo.IME_ACTION_SEARCH || a == EditorInfo.IME_ACTION_SEND || a == EditorInfo.IME_ACTION_GO || a == EditorInfo.IME_ACTION_DONE
    }

    private fun drawEnter(c: Canvas, cx: Float, cy: Float, col: Int) {
        val a = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (hasAction()) {
            tp.textSize = dp(14.5f); tp.color = col
            val label = when (a) {
                EditorInfo.IME_ACTION_SEARCH -> "Rechercher"
                EditorInfo.IME_ACTION_SEND -> "Envoyer"
                EditorInfo.IME_ACTION_GO -> "OK"
                else -> "OK"
            }
            c.drawText(label, cx, cy + dp(5f), tp)
            return
        }
        val s = dp(8f)
        stroke(col, dp(1.6f))
        path.reset(); path.moveTo(cx + s, cy - s); path.lineTo(cx + s, cy + s * 0.2f); path.lineTo(cx - s, cy + s * 0.2f)
        c.drawPath(path, p)
        path.reset(); path.moveTo(cx - s * 0.5f, cy - s * 0.3f); path.lineTo(cx - s, cy + s * 0.2f); path.lineTo(cx - s * 0.5f, cy + s * 0.7f)
        c.drawPath(path, p)
        fill(col)
    }

    private fun drawPopup(c: Canvas, k: Key) {
        val pw = k.r.width() * 1.35f
        val ph = rowH * 1.15f
        val cx = k.r.centerX().coerceIn(pw / 2 + dp(2f), width - pw / 2 - dp(2f))
        tmp.set(cx - pw / 2, k.r.top - ph - dp(4f), cx + pw / 2, k.r.top - dp(4f))
        p.style = Paint.Style.FILL
        p.color = 0x40000000
        tmp.offset(0f, dp(2f)); c.drawRoundRect(tmp, radius * 1.4f, radius * 1.4f, p); tmp.offset(0f, -dp(2f))
        p.color = opaque(if (android.graphics.Color.alpha(keyColor) < 0xC0) blend(bgColor, keyColor) else keyColor)
        c.drawRoundRect(tmp, radius * 1.4f, radius * 1.4f, p)
        tp.color = textColor; tp.textSize = dp(32f)
        centerText(c, if (upper()) k.text.uppercase() else k.text, cx, tmp.centerY())
    }

    private fun blend(a: Int, b: Int): Int {
        val ba = android.graphics.Color.alpha(b) / 255f
        fun ch(x: Int, y: Int) = (x * (1 - ba) + y * ba).toInt().coerceIn(0, 255)
        val base = if (android.graphics.Color.luminance(a or 0xFF000000.toInt()) > 0.5f) a else 0xFF3A3A3C.toInt()
        return android.graphics.Color.rgb(
            ch(android.graphics.Color.red(base), android.graphics.Color.red(b)),
            ch(android.graphics.Color.green(base), android.graphics.Color.green(b)),
            ch(android.graphics.Color.blue(base), android.graphics.Color.blue(b))
        )
    }

    // ---------------------------------------------------------------- suggestion bar / toolbar
    private val barItems = ArrayList<Pair<RectF, () -> Unit>>()

    private fun drawBar(c: Canvas, w: Float) {
        barItems.clear()
        val cy = barH / 2
        tp.color = textColor
        if (mode == Mode.EMOJI || mode == Mode.CLIP) {
            tp.textSize = dp(15f); tp.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            c.drawText(if (mode == Mode.EMOJI) "Emoji" else "Presse-papiers", w / 2, cy + dp(5f), tp)
            tp.textSize = dp(15f)
            val r = RectF(dp(4f), 0f, dp(80f), barH)
            c.drawText("ABC", r.centerX(), cy + dp(5f), tp)
            barItems.add(r to { mode = Mode.LETTERS; build(); invalidate() })
            if (mode == Mode.CLIP && ime.clips().isNotEmpty()) {
                val r2 = RectF(w - dp(90f), 0f, w - dp(4f), barH)
                tp.color = accent; c.drawText("Effacer", r2.centerX(), cy + dp(5f), tp); tp.color = textColor
                barItems.add(r2 to { ime.clearClips(); invalidate() })
            }
            return
        }
        if (suggestions.isNotEmpty()) {
            val cw = w / 3
            for ((i, s) in suggestions.withIndex()) {
                val r = RectF(i * cw, 0f, (i + 1) * cw, barH)
                tp.textSize = dp(16f)
                tp.typeface = Typeface.create(Typeface.DEFAULT, if (i == 1) 600 else 400, false)
                c.drawText(TextUtils.ellipsize(s, android.text.TextPaint(tp), cw - dp(12f), TextUtils.TruncateAt.END).toString(), r.centerX(), cy + dp(6f), tp)
                if (i > 0) {
                    fill(0x33FFFFFF and 0x00FFFFFF or (0x33 shl 24)); p.color = (textColor and 0x00FFFFFF) or 0x33000000
                    c.drawRect(r.left, cy - dp(10f), r.left + dp(1f), cy + dp(10f), p)
                }
                barItems.add(r to { pickSuggestion(s) })
            }
            return
        }
        // toolbar
        val icons = ArrayList<Pair<Int, () -> Unit>>()
        if (Prefs.on(context, KbCfg.CLIP)) icons.add(0 to { mode = Mode.CLIP; invalidate() })
        icons.add(1 to { mode = Mode.EMOJI; emojiScroll = 0f; invalidate() })
        icons.add(2 to { openSettings() })
        icons.add(3 to { ime.requestHideSelf(0) })
        val iw = dp(52f)
        for ((i, pair) in icons.withIndex()) {
            val r = if (pair.first == 3) RectF(w - iw, 0f, w, barH) else RectF(dp(6f) + i * iw, 0f, dp(6f) + (i + 1) * iw, barH)
            val x = r.centerX()
            val col = (textColor and 0x00FFFFFF) or 0xB0000000.toInt()
            when (pair.first) {
                0 -> {
                    stroke(col, dp(1.6f))
                    tmp.set(x - dp(7f), cy - dp(8f), x + dp(7f), cy + dp(9f)); c.drawRoundRect(tmp, dp(2.5f), dp(2.5f), p)
                    fill(col); tmp.set(x - dp(3.5f), cy - dp(10f), x + dp(3.5f), cy - dp(6f)); c.drawRoundRect(tmp, dp(1.5f), dp(1.5f), p)
                }
                1 -> drawSmiley(c, x, cy, dp(9f), col)
                2 -> Icons.draw(c, Ico.GEAR, x, cy, dp(22f), col)
                3 -> {
                    stroke(col, dp(1.8f))
                    path.reset(); path.moveTo(x - dp(7f), cy - dp(3f)); path.lineTo(x, cy + dp(4f)); path.lineTo(x + dp(7f), cy - dp(3f))
                    c.drawPath(path, p); fill(col)
                }
            }
            barItems.add(r to pair.second)
        }
    }

    private fun openSettings() {
        try {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("page", "keyboard"))
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------- emoji & clipboard panels
    private val emojis: List<String> by lazy {
        ("😀 😃 😄 😁 😆 😅 😂 🤣 🥲 ☺️ 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 😏 😒 " +
                "😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🫡 🤭 🫢 🤫 🤥 😶 😐 😑 😬 🙄 😯 " +
                "😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 👹 👺 🤡 💩 👻 💀 ☠️ 👽 🤖 🎃 😺 😸 😹 😻 😼 😽 🙀 😿 😾 " +
                "👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 🤲 🤝 🙏 ✍️ 💪 🦾 " +
                "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💯 💢 💥 💫 💦 💨 🔥 ✨ ⭐ 🌟 ⚡ 🌈 ☀️ 🌙 ☁️ ❄️ 🌊 " +
                "🎉 🎊 🎁 🎂 🍾 🥂 🍻 🍕 🍔 🍟 🌮 🍣 🍜 🍩 🍪 🍫 ☕ 🧋 🍷 🍹 ⚽ 🏀 🎮 🎧 🎵 🎬 📸 📱 💻 ⌚ 💡 💰 📈 📌 ✅ ❌ ⚠️ ❓ ❗ " +
                "🚗 ✈️ 🚀 🏠 🏖️ 🌍 🐶 🐱 🦊 🐻 🐼 🐨 🦁 🐸 🐵 🦄 🐝 🦋 🌸 🌹 🌻 🌴 🍀").split(' ').filter { it.isNotBlank() }
    }
    private var emojiScroll = 0f
    private val scroller = OverScroller(context)

    private fun emojiCell() = width / 8f
    private fun recentEmoji(): List<String> = Prefs.str(context, KbCfg.RECENT_EMOJI).split(' ').filter { it.isNotBlank() }.take(8)
    private fun emojiList(): List<String> = recentEmoji() + emojis
    private fun panelH() = rowsHeight()

    private fun drawEmoji(c: Canvas, w: Float) {
        if (scroller.computeScrollOffset()) {
            emojiScroll = scroller.currY.toFloat(); postInvalidateOnAnimation()
        }
        val cell = emojiCell()
        val list = emojiList()
        c.save()
        c.clipRect(0f, barH, w, barH + panelH())
        tp.textSize = cell * 0.56f; tp.color = 0xFFFFFFFF.toInt()
        for ((i, e) in list.withIndex()) {
            val col = i % 8
            val row = i / 8
            val y = barH + row * cell - emojiScroll
            if (y + cell < barH || y > barH + panelH()) continue
            c.drawText(e, col * cell + cell / 2, y + cell * 0.7f, tp)
        }
        c.restore()
        // delete key over the corner
        val r = RectF(w - dp(64f), barH + panelH() - rowH + gap / 2, w - dp(6f), barH + panelH() - gap / 2)
        p.color = specialColor; c.drawRoundRect(r, radius, radius, p)
        drawDel(c, r.centerX(), r.centerY(), textColor)
        emojiDel.set(r)
    }

    private val emojiDel = RectF()
    private fun maxEmojiScroll(): Int = max(0, ((emojiList().size + 7) / 8 * emojiCell() - panelH() + rowH).toInt())

    private val clipRects = ArrayList<Pair<RectF, String>>()

    private fun drawClips(c: Canvas, w: Float) {
        clipRects.clear()
        val list = ime.clips()
        if (list.isEmpty()) {
            tp.textSize = dp(15f); tp.color = (textColor and 0x00FFFFFF) or 0x99000000.toInt()
            c.drawText("Copie un texte : il apparaîtra ici", w / 2, barH + panelH() / 2, tp)
            return
        }
        val ih = rowH * 0.95f
        var y = barH + gap
        val tpl = android.text.TextPaint(tp).apply { textAlign = Paint.Align.LEFT; textSize = dp(14.5f); color = textColor }
        for (s in list) {
            if (y + ih > barH + panelH()) break
            val r = RectF(dp(8f), y, w - dp(8f), y + ih - gap)
            p.color = keyColor; c.drawRoundRect(r, radius, radius, p)
            val one = s.replace('\n', ' ')
            c.drawText(TextUtils.ellipsize(one, tpl, r.width() - dp(24f), TextUtils.TruncateAt.END).toString(), r.left + dp(12f), r.centerY() + dp(5f), tpl)
            clipRects.add(r to s)
            y += ih
        }
    }

    // ---------------------------------------------------------------- alternatives (long press)
    private var altKey: Key? = null
    private var altSel = 0
    private val altRect = RectF()

    private fun altCells(k: Key): Pair<Float, Float> {
        val cw = max(k.r.width(), dp(34f))
        val total = cw * k.alts.size
        val left = (k.r.centerX() - cw / 2).coerceIn(dp(2f), width - total - dp(2f))
        return left to cw
    }

    private fun drawAlts(c: Canvas, k: Key) {
        val (left, cw) = altCells(k)
        val top = k.r.top - rowH - dp(6f)
        altRect.set(left, top, left + cw * k.alts.size, top + rowH)
        p.color = 0x55000000; tmp.set(altRect); tmp.offset(0f, dp(2f)); c.drawRoundRect(tmp, radius * 1.3f, radius * 1.3f, p)
        p.color = opaque(blend(bgColor, keyColor)); c.drawRoundRect(altRect, radius * 1.3f, radius * 1.3f, p)
        for ((i, a) in k.alts.withIndex()) {
            val l = left + i * cw
            if (i == altSel) {
                p.color = accent; tmp.set(l + dp(3f), top + dp(3f), l + cw - dp(3f), top + rowH - dp(3f)); c.drawRoundRect(tmp, radius, radius, p)
            }
            tp.textSize = dp(22f); tp.color = if (i == altSel) 0xFFFFFFFF.toInt() else textColor
            centerText(c, if (upper()) a.uppercase() else a, l + cw / 2, top + rowH / 2)
        }
    }

    // ---------------------------------------------------------------- touch
    private val pressed = HashMap<Int, Key>()
    private var downX = 0f
    private var downY = 0f
    private var spaceDrag = false
    private var spaceAnchor = 0f
    private var delSwipe = false
    private var delWords = 0
    private var panelDrag = false
    private var vt: android.view.VelocityTracker? = null

    private val longPress = Runnable {
        val k = pressed.values.firstOrNull() ?: return@Runnable
        when {
            k.t == T.CHAR && k.alts.isNotEmpty() -> {
                altKey = k; altSel = 0; feedback(); invalidate()
            }
            k.t == T.SPACE && !spaceDrag -> {
                pressed.clear(); invalidate()
                ime.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            }
            k.t == T.SYM || k.t == T.ABC -> {}
        }
    }
    private var repeating = false
    private val repeat = object : Runnable {
        override fun run() {
            repeating = true
            deleteOne(); feedback(light = true)
            postDelayed(this, 55)
        }
    }

    private fun cancelRepeat() {
        removeCallbacks(repeat); removeCallbacks(longPress); repeating = false
    }

    private fun keyAt(x: Float, y: Float): Key? {
        var best: Key? = null
        var bd = Float.MAX_VALUE
        for (row in rows) for (k in row) {
            if (y < k.r.top - gap / 2 - 1 || y > k.r.bottom + gap / 2 + 1) continue
            val d = if (x < k.r.left) k.r.left - x else if (x > k.r.right) x - k.r.right else 0f
            if (d < bd) { bd = d; best = k }
        }
        return if (bd < gap * 2 + 1) best else null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean = guard("KeyboardView.touch", true) { touchSafe(e) }
    private fun touchSafe(e: MotionEvent): Boolean {
        val i = e.actionIndex
        val id = e.getPointerId(i)
        val x = e.getX(i)
        val y = e.getY(i)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (y < barH) {
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                        barItems.firstOrNull { it.first.contains(x, y) }?.let { feedback(); it.second() }
                    }
                    return true
                }
                if (mode == Mode.EMOJI || mode == Mode.CLIP) {
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                        downX = x; downY = y; panelDrag = false; scroller.forceFinished(true)
                        vt?.recycle(); vt = android.view.VelocityTracker.obtain(); vt?.addMovement(e)
                    }
                    return true
                }
                // a second finger commits the first key immediately (fast typing)
                if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    for ((pid, k) in pressed.toMap()) if (k.t == T.CHAR && altKey == null) {
                        commitKey(k); pressed.remove(pid)
                    }
                }
                val k = keyAt(x, y) ?: return true
                pressed[id] = k
                downX = x; downY = y
                spaceDrag = false; delSwipe = false; delWords = 0
                feedback(k = k)
                cancelRepeat()
                when (k.t) {
                    T.DEL -> postDelayed(repeat, 420)
                    T.SHIFT -> onShift()
                    else -> postDelayed(longPress, if (k.t == T.SPACE) 650 else 380)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.EMOJI || mode == Mode.CLIP) {
                    vt?.addMovement(e)
                    if (mode == Mode.EMOJI) {
                        val dy = e.y - downY
                        if (abs(dy) > dp(8f)) panelDrag = true
                        if (panelDrag) {
                            emojiScroll = (emojiScroll - dy).coerceIn(0f, maxEmojiScroll().toFloat()); downY = e.y; invalidate()
                        }
                    }
                    return true
                }
                for (pi in 0 until e.pointerCount) {
                    val pid = e.getPointerId(pi)
                    val k = pressed[pid] ?: continue
                    val px = e.getX(pi)
                    val py = e.getY(pi)
                    if (altKey === k) {
                        val (left, cw) = altCells(k)
                        val s = ((px - left) / cw).toInt().coerceIn(0, k.alts.size - 1)
                        if (s != altSel) { altSel = s; feedback(light = true); invalidate() }
                        continue
                    }
                    when (k.t) {
                        T.SPACE -> if (spaceCursor) {
                            if (!spaceDrag && abs(px - downX) > dp(14f)) {
                                spaceDrag = true; spaceAnchor = px; removeCallbacks(longPress); invalidate()
                            }
                            if (spaceDrag) {
                                val step = dp(11f)
                                while (px - spaceAnchor > step) { moveCursor(1); spaceAnchor += step }
                                while (spaceAnchor - px > step) { moveCursor(-1); spaceAnchor -= step }
                            }
                        }
                        T.DEL -> if (!repeating) {
                            if (!delSwipe && downX - px > dp(24f)) {
                                delSwipe = true; removeCallbacks(repeat)
                            }
                            if (delSwipe) {
                                val n = ((downX - px) / dp(28f)).toInt().coerceAtLeast(1)
                                if (n != delWords) { delWords = n; selectWordsBack(n); feedback(light = true) }
                            }
                        }
                        T.CHAR -> {
                            // slide to a neighbour before release (iOS behaviour)
                            val nk = keyAt(px, py)
                            if (nk != null && nk !== k && nk.t == T.CHAR) {
                                pressed[pid] = nk; removeCallbacks(longPress); postDelayed(longPress, 380); invalidate()
                            }
                        }
                        else -> {}
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.EMOJI || mode == Mode.CLIP) {
                    if (e.actionMasked == MotionEvent.ACTION_UP) {
                        vt?.addMovement(e); vt?.computeCurrentVelocity(1000)
                        if (panelDrag && mode == Mode.EMOJI) {
                            scroller.fling(0, emojiScroll.toInt(), 0, -(vt?.yVelocity ?: 0f).toInt(), 0, 0, 0, maxEmojiScroll())
                            postInvalidateOnAnimation()
                        } else if (!panelDrag) tapPanel(x, y)
                        vt?.recycle(); vt = null
                    }
                    return true
                }
                val k = pressed.remove(id)
                cancelRepeat()
                if (k != null) release(k, x)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed.clear(); altKey = null; cancelRepeat(); invalidate()
            }
        }
        return true
    }

    private fun tapPanel(x: Float, y: Float) {
        if (mode == Mode.EMOJI) {
            if (emojiDel.contains(x, y)) {
                deleteOne(); feedback(); return
            }
            val cell = emojiCell()
            val idx = ((y - barH + emojiScroll) / cell).toInt() * 8 + (x / cell).toInt()
            val list = emojiList()
            if (idx in list.indices) {
                val em = list[idx]
                commit(em); feedback()
                val rec = (listOf(em) + recentEmoji().filter { it != em }).take(8)
                Prefs.setStr(context, KbCfg.RECENT_EMOJI, rec.joinToString(" "))
            }
        } else {
            clipRects.firstOrNull { it.first.contains(x, y) }?.let {
                commit(it.second); feedback(); mode = Mode.LETTERS; build(); invalidate()
            }
        }
    }

    private fun release(k: Key, x: Float) {
        val alt = altKey
        if (alt != null && alt === k) {
            commit(applyCase(k.alts[altSel])); afterChar()
            altKey = null; return
        }
        altKey = null
        when (k.t) {
            T.CHAR -> commitKey(k)
            T.SPACE -> if (!spaceDrag) onSpace()
            T.DEL -> if (delSwipe) {
                ime.currentInputConnection?.commitText("", 1); delSwipe = false
            } else if (!repeating) deleteOne()
            T.ENTER -> onEnter()
            T.SYM -> { mode = Mode.SYM1; build(); requestLayout() }
            T.SYM2 -> { mode = Mode.SYM2; build() }
            T.ABC -> { mode = Mode.LETTERS; build(); requestLayout(); updateCaps() }
            T.EMOJI -> { mode = Mode.EMOJI; emojiScroll = 0f }
            T.SHIFT -> {}
        }
        spaceDrag = false
        refreshSuggestions()
    }

    // ---------------------------------------------------------------- editing
    private fun upper() = mode == Mode.LETTERS && shift > 0

    private fun applyCase(s: String) = if (upper()) s.uppercase() else s

    private fun commitKey(k: Key) {
        val s = applyCase(k.text)
        // learn the word before punctuation
        if (!s[0].isLetterOrDigit() && s != "'" && s != "-") learnCurrent()
        // "word ." -> "word." for punctuation after an auto space
        val ic = ime.currentInputConnection
        if (s in listOf(".", ",", "!", "?", ":", ";", ")") && ic?.getTextBeforeCursor(1, 0) == " " && lastWasSuggestion) {
            ic.deleteSurroundingText(1, 0)
        }
        lastWasSuggestion = false
        commit(s)
        afterChar()
    }

    private fun afterChar() {
        if (shift == 1) shift = 0
        if (mode == Mode.SYM1 || mode == Mode.SYM2) {
            // iOS: after a quote / apostrophe go back to letters
        }
        updateCaps()
    }

    private fun commit(s: String) {
        ime.currentInputConnection?.commitText(s, 1)
    }

    private var lastWasSuggestion = false

    private fun onSpace() {
        val ic = ime.currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
        learnCurrent()
        if (doubleSpace && now - lastSpaceAt < 650 && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            lastSpaceAt = 0
        } else {
            ic.commitText(" ", 1)
            lastSpaceAt = now
        }
        lastWasSuggestion = false
        if (mode != Mode.LETTERS) { mode = Mode.LETTERS; build(); requestLayout() }
        updateCaps()
    }

    private fun onEnter() {
        val ic = ime.currentInputConnection ?: return
        learnCurrent()
        val ei = info
        if (hasAction() && ei != null) ic.performEditorAction(ei.imeOptions and EditorInfo.IME_MASK_ACTION)
        else ic.commitText("\n", 1)
        updateCaps()
    }

    private fun deleteOne() {
        val ic = ime.currentInputConnection ?: return
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) ic.commitText("", 1)
        else {
            val b = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            // keep emoji and surrogate pairs whole
            val n = if (b.length == 2 && Character.isSurrogatePair(b[0], b[1])) 2 else 1
            if (b.isEmpty()) ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)).also {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
            } else ic.deleteSurroundingText(n, 0)
        }
        lastWasSuggestion = false
        updateCaps()
    }

    /** Gboard: slide left from backspace to select whole words, release to delete them. */
    private fun selectWordsBack(n: Int) {
        val ic = ime.currentInputConnection ?: return
        val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return
        val end = max(et.selectionStart, et.selectionEnd) + et.startOffset
        val before = ic.getTextBeforeCursor(2000, 0)?.toString() ?: return
        var pos = before.length
        repeat(n) {
            while (pos > 0 && before[pos - 1] == ' ') pos--
            while (pos > 0 && before[pos - 1] != ' ') pos--
        }
        val start = end - (before.length - pos)
        ic.setSelection(start, end)
    }

    private fun moveCursor(d: Int) {
        val ic = ime.currentInputConnection ?: return
        val code = if (d > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        if (haptic) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun onShift() {
        val now = SystemClock.uptimeMillis()
        shift = when {
            shift == 2 -> 0
            now - lastShiftTap < 320 -> 2
            shift == 1 -> 0
            else -> 1
        }
        lastShiftTap = now
        invalidate()
    }

    private fun updateCaps() {
        if (shift == 2 || mode != Mode.LETTERS) return
        val ic = ime.currentInputConnection ?: return
        val ei = info ?: return
        shift = if (autoCap && ei.inputType != 0 && ic.getCursorCapsMode(ei.inputType) != 0) 1 else 0
        invalidate()
    }

    private fun currentWord(): String {
        val b = ime.currentInputConnection?.getTextBeforeCursor(40, 0)?.toString() ?: return ""
        var i = b.length
        while (i > 0 && (b[i - 1].isLetter() || b[i - 1] == '\'' || b[i - 1] == '-')) i--
        return b.substring(i)
    }

    private fun learnCurrent() {
        if (password || !suggestOn) return
        val w = currentWord()
        if (w.isNotEmpty()) Words.learn(context, w)
    }

    private fun refreshSuggestions() {
        suggestions = if (!suggestOn || password || mode != Mode.LETTERS) emptyList() else Words.suggest(context, currentWord())
        invalidate()
    }

    private fun pickSuggestion(s: String) {
        val ic = ime.currentInputConnection ?: return
        val w = currentWord()
        ic.beginBatchEdit()
        ic.deleteSurroundingText(w.length, 0)
        ic.commitText("$s ", 1)
        ic.endBatchEdit()
        Words.learn(context, s)
        lastWasSuggestion = true
        updateCaps()
        refreshSuggestions()
    }

    private fun feedback(k: Key? = null, light: Boolean = false) {
        if (haptic) performHapticFeedback(if (light) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.KEYBOARD_TAP)
        if (sound && !light) {
            val fx = when (k?.t) {
                T.DEL -> AudioManager.FX_KEYPRESS_DELETE
                T.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                T.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            audio.playSoundEffect(fx, -1f)
        }
    }

    @Suppress("unused")
    private fun keep() = min(0, 0)

    // last: every property above must exist before the keyboard is built
    init {
        reload()
        setOnApplyWindowInsetsListener { _, ins ->
            val t = android.view.WindowInsets.Type.navigationBars() or android.view.WindowInsets.Type.tappableElement()
            navInset = maxOf(ins.getInsets(t).bottom, systemNavHeight())
            requestLayout(); ins
        }
    }
}
